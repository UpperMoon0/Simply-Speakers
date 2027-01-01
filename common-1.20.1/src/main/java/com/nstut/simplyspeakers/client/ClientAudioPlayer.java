package com.nstut.simplyspeakers.client;

import com.nstut.simplyspeakers.Config;
import com.nstut.simplyspeakers.SimplySpeakers;
import com.nstut.simplyspeakers.audio.AudioFileMetadata;
import com.nstut.simplyspeakers.audio.AudioContextGate;
import com.nstut.simplyspeakers.audio.AudioGain;
import com.nstut.simplyspeakers.audio.IncrementalAudioDecoders;
import com.nstut.simplyspeakers.audio.PlaybackOffset;
import com.nstut.simplyspeakers.audio.PlaybackTimeline;
import com.nstut.simplyspeakers.audio.LoopingSeekRecovery;
import com.nstut.simplyspeakers.audio.SpatialAudioCalculator;
import com.nstut.simplyspeakers.audio.UploadProgressLogger;
import com.nstut.packetweave.api.ChunkedTransfer;
import com.nstut.simplyspeakers.client.screens.SpeakerScreen;
import com.nstut.simplyspeakers.network.PacketRegistries;
import com.nstut.simplyspeakers.network.RequestAudioFilePacketC2S;
import com.nstut.simplyspeakers.network.SendAudioFilePacketS2C;
import com.nstut.simplyspeakers.network.RemoteStreamEofPacketC2S;
import com.nstut.simplyspeakers.network.RequestAudioListPacketC2S;
import com.nstut.simplyspeakers.network.UploadAudioDataPacketC2S;
import net.minecraft.client.Minecraft;
import com.nstut.simplyspeakers.speakers.ShipCoordinates;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.openal.AL10;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.UnsupportedAudioFileException;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

public class ClientAudioPlayer {
    static final SoundPhysicsBridge PHYSICS = SoundPhysicsBridge.discover(
            net.minecraft.sounds.SoundSource.BLOCKS,
            new net.minecraft.resources.ResourceLocation("simplyspeakers", "speaker"),
            new File(Minecraft.getInstance().gameDirectory, "config").toPath(), SoundPhysicsEffects.INSTANCE);

    private static final PlaybackMembership<BlockPos> membership = new PlaybackMembership<>();
    private static final AudioContextGate audioContext = new AudioContextGate();
    private static volatile boolean gamePaused;
    private static final Map<String, PlaybackIntent> playbackIntents = new ConcurrentHashMap<>();

    /** Logical playback survives device changes; numeric OpenAL resources do not. */
    private static final class PlaybackIntent {
        final AudioFileMetadata metadata;
        final Object world;
        final PlaybackTimeline timeline;
        final String fullStateKey;
        final int generation;
        volatile boolean looping;
        volatile long frameLengthHint = -1;
        volatile StreamingAudioResource pendingEof;

        PlaybackIntent(AudioFileMetadata metadata, float offset, boolean looping, String key, int generation) {
            this.metadata = metadata;
            this.world = Minecraft.getInstance().level;
            this.timeline = new PlaybackTimeline(offset);
            this.looping = looping;
            this.fullStateKey = key;
            this.generation = generation;
        }

        float offsetSeconds() {
            return timeline.offsetSeconds();
        }

        boolean matches(AudioFileMetadata other, String key, int generation) {
            return metadata.getUuid().equals(other.getUuid())
                    && java.util.Objects.equals(fullStateKey, key) && this.generation == generation;
        }
    }

    /** The native client pause predicate, not the presence of a GUI. */
    public static void setGamePaused(boolean paused) {
        List<StreamingAudioResource> deferredEof = new ArrayList<>();
        synchronized (audioContext) {
            if (gamePaused == paused) return;
            gamePaused = paused;
            for (PlaybackIntent intent : playbackIntents.values()) {
                intent.timeline.setPaused(paused);
                if (!paused && intent.pendingEof != null) deferredEof.add(intent.pendingEof);
            }
            for (StreamingAudioResource resource : networkResources.values()) {
                try { resource.applyGamePause(paused); }
                catch (AudioContextGate.StaleContextException ignored) {
                    // Context loss, explicit stop, or replacement wins over resume.
                }
            }
        }
        // This callback is on the client thread; do not send a packet under the audio gate.
        for (StreamingAudioResource resource : deferredEof) deliverRemoteEof(resource);
    }

    public static long contextEpoch() { return audioContext.epoch(); }
    public static boolean contextAvailable() { return audioContext.isAvailable(); }

    /** Called before vanilla touches the old context, including device-loss reloads. */
    public static void soundContextDestroying() {
        audioContext.suspend(); // Wait only for in-flight AL operations, never decoder/network reads.
        for (StreamingAudioResource resource : new ArrayList<>(networkResources.values())) {
            if (networkResources.remove(resource.networkKey, resource)) resource.stopAndCleanup();
        }
    }

    /** Called only after vanilla successfully initialized its replacement context. */
    public static void soundContextReady() {
        audioContext.resume();
        long epoch = audioContext.epoch();
        Minecraft.getInstance().tell(() -> {
            if (!audioContext.isCurrent(epoch)) return;
            for (var entry : new ArrayList<>(playbackIntents.entrySet())) {
                Set<BlockPos> positions = membership.getPositions(entry.getKey());
                if (!positions.isEmpty()) startIntent(entry.getKey(), positions.iterator().next(), entry.getValue());
                else playbackIntents.remove(entry.getKey(), entry.getValue());
            }
        });
    }

    private static final File CACHE_DIR = new File(Minecraft.getInstance().gameDirectory, "simply_speakers_cache");
    private static final Map<String, StreamingAudioResource> networkResources = new ConcurrentHashMap<>();
    private static final Map<UUID, UploadProcess> activeUploads = new ConcurrentHashMap<>();
    private static final java.util.concurrent.ExecutorService DOWNLOAD_IO = new java.util.concurrent.ThreadPoolExecutor(
            1, 1, 0L, java.util.concurrent.TimeUnit.MILLISECONDS, new java.util.concurrent.ArrayBlockingQueue<>(32),
            task -> { Thread thread = new Thread(task, "Simply Speakers Download IO"); thread.setDaemon(true); return thread; });
    private static final Map<String, DownloadProcess> activeDownloads = new ConcurrentHashMap<>();
    // Disconnect must free request slots immediately. Old partial files are
    // retired for asynchronous cleanup instead of blocking the game thread.
    private static final java.util.Set<DownloadProcess> retiredDownloads =
            java.util.concurrent.ConcurrentHashMap.newKeySet();
    // PacketWeave permits two outbound transfers per authenticated peer across integrations.
    private static final int MAX_ACTIVE_DOWNLOADS = 2;
    private static final Map<String, Integer> busyRetryCounts = new ConcurrentHashMap<>();
    // FIFO backlog independent from active transfer slots.
    private static final BoundedAudioDownloadQueue deferredDownloads = new BoundedAudioDownloadQueue(64);
    private static final java.util.concurrent.ScheduledExecutorService DOWNLOAD_REAPER =
            java.util.concurrent.Executors.newSingleThreadScheduledExecutor(task -> {
                Thread thread = new Thread(task, "Simply Speakers Download Cleanup"); thread.setDaemon(true); return thread;
            });
    static {
        DOWNLOAD_REAPER.scheduleWithFixedDelay(() -> {
            for (var entry : activeUploads.entrySet()) {
                UploadProcess process = entry.getValue();
                if (System.nanoTime() - process.activity < 60_000_000_000L) continue;
                if (activeUploads.remove(entry.getKey(), process))
                    com.nstut.packetweave.api.OutboundTransfers.shared().cancel(process.peer, entry.getKey());
            }
            for (DownloadProcess process : activeDownloads.values()) {
                if (!process.cancelled && System.nanoTime() - process.activity < 60_000_000_000L) continue;
                process.cancelled = true;
                if (!process.cleanup()) continue; // Keep failed deletions bounded and retry them.
                if (activeDownloads.remove(process.audioId, process)) process.releasePublished();
                process.client.execute(() -> {
                    if (process.client.getConnection() != process.peer) return;
                    if (activeDownloads.containsKey(process.audioId)) return;
                    List<PlayRequest> waiting = ClientAudioPlayer.pendingPlays.get(process.audioId);
                    if (process.busyRejected && waiting != null && !waiting.isEmpty()) {
                        int failures = busyRetryCounts.merge(process.audioId, 1, Integer::sum);
                        long delay = BoundedAudioDownloadQueue.retryDelayMillis(failures);
                        if (delay >= 0) {
                            DOWNLOAD_REAPER.schedule(() -> process.client.execute(() -> {
                                if (process.client.getConnection() != process.peer || activeDownloads.containsKey(process.audioId)) return;
                                List<PlayRequest> pending = ClientAudioPlayer.pendingPlays.get(process.audioId);
                                if (pending == null || pending.isEmpty()) {
                                    busyRetryCounts.remove(process.audioId);
                                    return;
                                }
                                if (!deferredDownloads.offer(process.audioId, process.filename)) {
                                    ClientAudioPlayer.pendingPlays.remove(process.audioId);
                                    busyRetryCounts.remove(process.audioId);
                                    SimplySpeakers.LOGGER.warn("Audio retry queue full for {}", process.audioId);
                                }
                                drainDownloads();
                            }), delay, java.util.concurrent.TimeUnit.MILLISECONDS);
                        } else {
                            ClientAudioPlayer.pendingPlays.remove(process.audioId);
                            busyRetryCounts.remove(process.audioId);
                            SimplySpeakers.LOGGER.warn("Audio download repeatedly rejected for {}; replay to retry", process.audioId);
                        }
                    } else {
                        ClientAudioPlayer.pendingPlays.remove(process.audioId);
                        busyRetryCounts.remove(process.audioId);
                    }
                    drainDownloads();
                    PacketRegistries.CHANNEL.sendToServer(new com.nstut.simplyspeakers.network.AudioDownloadReceiptPacketC2S(-1, process.transferId));
                });
            }
            for (DownloadProcess process : retiredDownloads) {
                if (process.cleanup()) {
                    retiredDownloads.remove(process);
                } else if (System.nanoTime() - process.retiredAt > 120_000_000_000L) {
                    retiredDownloads.remove(process);
                    SimplySpeakers.LOGGER.warn("Could not delete retired audio partial file for {}", process.audioId);
                }
            }
        }, 1, 1, java.util.concurrent.TimeUnit.SECONDS);
    }

    private static final Map<String, List<PlayRequest>> pendingPlays = new ConcurrentHashMap<>();
    private static final Map<String, AudioFileMetadata> audioList = new ConcurrentHashMap<>();
    private static final int NUM_BUFFERS = 3;
    private static final int BUFFER_SIZE_SECONDS = 1;
    private static final int MAX_REDIRECTS = 3;

    private static final Map<BlockPos, com.nstut.simplyspeakers.audio.DirectionalAudio.Extras> directionalExtras = new ConcurrentHashMap<>();

    private static class StreamingAudioResource {
        final String networkKey;
        final boolean stereo = Config.stereoPlayback;
        final com.nstut.simplyspeakers.audio.BoundaryFade boundaryFade = new com.nstut.simplyspeakers.audio.BoundaryFade();
        volatile boolean playbackStarted;
        boolean rangeStopping;
        final Set<BlockPos> fadingPositions = new java.util.HashSet<>();
        final long contextEpoch = audioContext.epoch();
        final PlaybackIntent intent;
        final int sourceID;
        volatile long decodedBytes;
        volatile float startOffsetSeconds;
        final LoopingSeekRecovery loopingSeekRecovery = new LoopingSeekRecovery();
        long seekKnownFrameLength, seekRequestedFrames, seekSkippedFrames;
        long discoveredFrameLength = -1;
        final int[] bufferIDs;
        Thread streamingThread;
        final AtomicBoolean stopFlag = new AtomicBoolean(false);
        final AtomicBoolean cleanupScheduled = new AtomicBoolean(false);
        // Belongs to this resource, never to a numeric OpenAL name which may be reused.
        volatile boolean cleanupComplete;
        final AtomicBoolean isLooping = new AtomicBoolean(false);
        /** Server-provided state identity reported back on remote stream EOF; null for local files. */
        final String eofFullStateKey;
        final int playbackGeneration;

        StreamingAudioResource(String networkKey, int sourceID, int[] bufferIDs, Thread streamingThread, boolean initialLooping) {
            this(networkKey, sourceID, bufferIDs, streamingThread, initialLooping, null, 0);
        }

        StreamingAudioResource(String networkKey, int sourceID, int[] bufferIDs, Thread streamingThread, boolean initialLooping,
                String eofFullStateKey, int playbackGeneration) {
            this.networkKey = networkKey;
            this.intent = playbackIntents.get(networkKey);
            this.sourceID = sourceID;
            this.acoustics = PHYSICS.new Emitter(sourceID, this::al);
            this.bufferIDs = bufferIDs;
            this.streamingThread = streamingThread;
            this.isLooping.set(initialLooping);
            this.eofFullStateKey = eofFullStateKey;
            this.playbackGeneration = playbackGeneration;
        }

        private final java.util.List<java.io.Closeable> inputs = new java.util.ArrayList<>();

        void checkActive() throws IOException {
            if (!audioContext.isCurrent(contextEpoch) || stopFlag.get() || Thread.currentThread().isInterrupted() || networkResources.get(networkKey) != this)
                throw new java.io.InterruptedIOException("Playback cancelled");
        }

        private <T> T al(java.util.function.Supplier<T> operation) {
            return audioContext.call(contextEpoch, () -> {
                if (stopFlag.get() || networkResources.get(networkKey) != this
                        || (intent != null && playbackIntents.get(networkKey) != intent))
                    throw new AudioContextGate.StaleContextException();
                return operation.get();
            });
        }

        private void al(Runnable operation) { al(() -> { operation.run(); return null; }); }
        int sourceInt(int parameter) { return al(() -> AL10.alGetSourcei(sourceID, parameter)); }
        boolean isSource() { return al(() -> AL10.alIsSource(sourceID)); }
        void playSource() { al(() -> {
            // Serialized against setGamePaused by the same context gate.
            if (gamePaused) return;
            // A worker may have sampled PAUSED/STOPPED before the client resumed.
            // OpenAL play on an already playing source rewinds it, so recheck
            // here under the same gate as the native resume operation.
            if (AL10.alGetSourcei(sourceID, AL10.AL_SOURCE_STATE) != AL10.AL_PLAYING)
                AL10.alSourcePlay(sourceID);
            playbackStarted = true;
        }); }
        void applyGamePause(boolean paused) { al(() -> {
            int state = AL10.alGetSourcei(sourceID, AL10.AL_SOURCE_STATE);
            if (paused && state == AL10.AL_PLAYING) AL10.alSourcePause(sourceID);
            else if (!paused && state == AL10.AL_PAUSED) AL10.alSourcePlay(sourceID);
        }); }
        void awaitGameResume() throws IOException {
            while (gamePaused) {
                checkActive();
                try { Thread.sleep(20); }
                catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new java.io.InterruptedIOException("Playback cancelled while game paused");
                }
            }
            checkActive();
        }
        void stopSource() { al(() -> AL10.alSourceStop(sourceID)); }
        void bufferData(int buffer, int format, ByteBuffer data, int rate) { al(() -> AL10.alBufferData(buffer, format, data, rate)); }
        void queueBuffer(int buffer) { al(() -> AL10.alSourceQueueBuffers(sourceID, buffer)); }
        Integer unqueueBuffer() { return al(() -> gamePaused ? null : AL10.alSourceUnqueueBuffers(sourceID)); }
        void unqueueBuffers(int[] buffers) { al(() -> AL10.alSourceUnqueueBuffers(sourceID, buffers)); }
        private final SoundPhysicsBridge.Emitter acoustics;

        void position(float x, float y, float z) {
            al(() -> {
                AL10.alSource3f(sourceID, AL10.AL_POSITION, stereo ? 0f : x, stereo ? 0f : y, stereo ? 0f : z);
            });
        }
        void gain(float gain) { al(() -> AL10.alSourcef(sourceID, AL10.AL_GAIN, gain)); }
        void restartLoopTimeline() {
            al(() -> { if (intent != null) intent.timeline.restartLoop(); });
        }

        /** Decode/skip outside the context lock. A true result requests one bounded reopen. */
        boolean seek(AudioInputStream stream, float offset) throws IOException {
            AudioFormat format = stream.getFormat();
            int frameSize = format.getFrameSize();
            seekKnownFrameLength = stream.getFrameLength();
            if (seekKnownFrameLength <= 0) seekKnownFrameLength = intent == null ? discoveredFrameLength : intent.frameLengthHint;
            seekRequestedFrames = PlaybackOffset.frameOffset(offset, isLooping.get(), seekKnownFrameLength, format.getFrameRate());
            seekSkippedFrames = 0;
            if (frameSize <= 0 || seekRequestedFrames <= 0) return false;
            seekRequestedFrames = Math.min(seekRequestedFrames, Long.MAX_VALUE / frameSize);
            long bytesRequested = seekRequestedFrames * frameSize;
            long skipped = skipFully(stream, bytesRequested);
            checkActive();
            seekSkippedFrames = skipped / frameSize;
            return skipped < bytesRequested && recoverSeekAtEof();
        }

        boolean recoverSeekAtEof() {
            long learned = loopingSeekRecovery.discoverFrameLength(isLooping.get(), seekKnownFrameLength,
                    seekRequestedFrames, seekSkippedFrames, true);
            if (learned <= 0) return false;
            al(() -> {
                discoveredFrameLength = learned;
                if (intent != null) intent.frameLengthHint = learned;
            });
            return true;
        }

        void trackInput(java.io.Closeable input) throws IOException {
            synchronized (inputs) {
                if (!stopFlag.get()) { inputs.add(input); return; }
            }
            input.close();
            throw new java.io.InterruptedIOException("Playback cancelled");
        }

        void closeInputs() {
            java.util.List<java.io.Closeable> closing;
            synchronized (inputs) { closing = new java.util.ArrayList<>(inputs); inputs.clear(); }
            for (var input : closing) {
                try { input.close(); } catch (IOException ignored) {}
            }
        }

        void stopAndCleanup() {
            if (!cleanupScheduled.compareAndSet(false, true)) return;
            stopFlag.set(true);
            var client = Minecraft.getInstance();
            if (streamingThread != null && streamingThread.isAlive()) {
                streamingThread.interrupt();
                // Closing a blocked input and joining must never block the client thread.
                Thread cleanupThread = new Thread(() -> {
                    closeInputs();
                    boolean interrupted = false;
                    while (streamingThread.isAlive()) {
                        try { streamingThread.join(); }
                        catch (InterruptedException e) { interrupted = true; }
                    }
                    // No timeout: numeric OpenAL IDs cannot be reused while the worker can access them.
                    client.tell(this::cleanupOpenALResources);
                    if (interrupted) Thread.currentThread().interrupt();
                }, SimplySpeakers.MOD_ID + "-cleanup-" + networkKey);
                cleanupThread.setDaemon(true);
                cleanupThread.start();
            } else {
                closeInputs();
                client.tell(this::cleanupOpenALResources);
            }
        }

        private void cleanupOpenALResources() {
            try {
                audioContext.run(contextEpoch, () -> {
                    AL10.alGetError(); // Isolate errors from this deletion group.
                    if (AL10.alIsSource(sourceID)) {
                        AL10.alSourceStop(sourceID);
                        AL10.alSourcei(sourceID, AL10.AL_BUFFER, 0);
                        AL10.alDeleteSources(sourceID);
                        AL10.alDeleteBuffers(bufferIDs);
                    }
                    int error = AL10.alGetError();
                    if (error != AL10.AL_NO_ERROR)
                        throw new IllegalStateException("OpenAL cleanup error " + error);
                    cleanupComplete = true;
                });
            } catch (AudioContextGate.StaleContextException ignored) {
                // Vanilla retired this epoch. Once the replacement context is ready,
                // its numeric IDs may belong to entirely different sources.
                cleanupComplete = true;
            } catch (Exception e) {
                SimplySpeakers.LOGGER.error("Error during OpenAL cleanup for source {} (network {})", sourceID, networkKey, e);
            }
        }
    }

    record VerificationSnapshot(int sources, int emitters, long decodedBytes, float offset, boolean playing) {}
    /** Read-only diagnostic used by the opt-in playback verification fixture. */
    static VerificationSnapshot verificationSnapshot(String key) {
        StreamingAudioResource resource = networkResources.get(key);
        if (resource == null) return new VerificationSnapshot(0, membership.getPositions(key).size(), 0, 0, false);
        boolean playing = false;
        try { playing = !resource.stopFlag.get() && resource.sourceInt(AL10.AL_SOURCE_STATE) == AL10.AL_PLAYING; }
        catch (AudioContextGate.StaleContextException ignored) {}
        return new VerificationSnapshot(1, membership.getPositions(key).size(), resource.decodedBytes,
                resource.startOffsetSeconds, playing);
    }

    public static String resolveNetworkKey(BlockPos pos) {
        String activeKey = membership.getNetworkKey(pos);
        if (activeKey != null) return activeKey;
        if (ClientPortableSpeakers.isPortableToken(pos)) return "pos_" + pos.asLong();
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != null) {
            net.minecraft.world.level.block.entity.BlockEntity blockEntity = mc.level.getBlockEntity(pos);
            if (blockEntity instanceof com.nstut.simplyspeakers.blocks.entities.SpeakerBlockEntity speaker) {
                String id = speaker.getSpeakerId();
                if (id != null && !id.trim().isEmpty()) {
                    return "net_" + id.trim();
                }
            } else if (blockEntity instanceof com.nstut.simplyspeakers.blocks.entities.ProxySpeakerBlockEntity proxy) {
                String id = proxy.getSpeakerId();
                if (id != null && !id.trim().isEmpty()) {
                    return "net_" + id.trim();
                }
            }
        }
        return "pos_" + pos.asLong();
    }

    public static void play(BlockPos pos, String speakerId, AudioFileMetadata metadata, float startPositionSeconds, boolean isLooping, int maxRange, float maxVolume, float audioDropoff) {
        play(pos, speakerId, metadata, startPositionSeconds, isLooping, maxRange, maxVolume, audioDropoff, null);
    }

    public static void play(BlockPos pos, String speakerId, AudioFileMetadata metadata, float startPositionSeconds, boolean isLooping, int maxRange, float maxVolume, float audioDropoff,
            com.nstut.simplyspeakers.audio.DirectionalAudio.Extras directional) {
        play(pos, speakerId, metadata, startPositionSeconds, isLooping, maxRange, maxVolume, audioDropoff, directional, null, 0);
    }

    /**
     * Full play entry point. {@code remoteFullStateKey} and {@code remotePlaybackGeneration}
     * are the server-assigned playback identity from {@code PlayAudioPacketS2C}; they are
     * carried by the active URL stream and echoed back in the remote stream EOF report.
     */
    public static void play(BlockPos pos, String speakerId, AudioFileMetadata metadata, float startPositionSeconds, boolean isLooping, int maxRange, float maxVolume, float audioDropoff,
            com.nstut.simplyspeakers.audio.DirectionalAudio.Extras directional, String remoteFullStateKey, int remotePlaybackGeneration) {
        play(pos, speakerId, metadata, startPositionSeconds, isLooping, maxRange, maxVolume, audioDropoff,
                directional, remoteFullStateKey, remotePlaybackGeneration, 0);
    }

    public static void play(BlockPos pos, String speakerId, AudioFileMetadata metadata, float startPositionSeconds, boolean isLooping, int maxRange, float maxVolume, float audioDropoff,
            com.nstut.simplyspeakers.audio.DirectionalAudio.Extras directional, String remoteFullStateKey, int remotePlaybackGeneration, int priority) {
        String networkKey = (speakerId != null && !speakerId.trim().isEmpty())
                ? "net_" + speakerId.trim()
                : "pos_" + pos.asLong();

        SimplySpeakers.LOGGER.debug("CLIENT: play called for pos: {}, speakerId: '{}', networkKey: {}, audioId: {}, start: {}s, looping: {}, range: {}, volume: {}, dropoff: {}",
                pos, speakerId, networkKey, metadata.getUuid(), startPositionSeconds, isLooping, maxRange, maxVolume, audioDropoff);

        // A detached range tail still owns its old network until it reaches silence.
        for (StreamingAudioResource tail : new ArrayList<>(networkResources.values())) {
            if (!tail.networkKey.equals(networkKey) && tail.fadingPositions.remove(pos)) {
                if (membership.getPositions(tail.networkKey).isEmpty()) stopNetwork(tail.networkKey);
                else {
                    tail.boundaryFade.clearSpatialGain();
                    updateSpeakerVolumes();
                }
            }
        }
        String oldKey = membership.getNetworkKey(pos);
        membership.track(pos, networkKey, new com.nstut.simplyspeakers.SpeakerSettings(maxVolume, Math.min(maxRange, Config.speakerRange), audioDropoff, priority));
        if (directional != null) {
            directionalExtras.put(pos, directional);
        } else {
            directionalExtras.remove(pos);
        }

        if (oldKey != null && !oldKey.equals(networkKey)) {
            StreamingAudioResource oldResource = networkResources.get(oldKey);
            if (oldResource != null) oldResource.boundaryFade.clearSpatialGain();
            if (membership.getPositions(oldKey).isEmpty()) {
                playbackIntents.remove(oldKey);
                StreamingAudioResource oldRes = networkResources.remove(oldKey);
                if (oldRes != null) {
                    oldRes.stopAndCleanup();
                }
            }
        }

        if (oldKey != null && !oldKey.equals(networkKey)) updateSpeakerVolumes();

        PlaybackIntent intent = playbackIntents.get(networkKey);
        if (intent == null || !intent.matches(metadata, remoteFullStateKey, remotePlaybackGeneration)) {
            synchronized (audioContext) {
                intent = new PlaybackIntent(metadata, startPositionSeconds, isLooping, remoteFullStateKey, remotePlaybackGeneration);
                intent.timeline.setPaused(gamePaused);
                playbackIntents.put(networkKey, intent);
            }
            StreamingAudioResource previous = networkResources.remove(networkKey);
            if (previous != null) previous.stopAndCleanup();
        }
        startIntent(networkKey, pos, intent);
    }

    private static void startIntent(String networkKey, BlockPos pos, PlaybackIntent intent) {
        if (playbackIntents.get(networkKey) != intent || !networkKey.equals(membership.getNetworkKey(pos))) return;
        synchronized (audioContext) {
            if (intent.pendingEof != null) {
                if (audioContext.isCurrent(intent.pendingEof.contextEpoch)) return;
                intent.pendingEof = null; // Replacement audio context may rebuild the retained intent.
            }
        }
        StreamingAudioResource existing = networkResources.get(networkKey);
        if (existing != null) {
            if (existing.intent == intent && audioContext.isCurrent(existing.contextEpoch)
                    && !existing.stopFlag.get() && existing.streamingThread != null && existing.streamingThread.isAlive()) {
                existing.rangeStopping = false;
                existing.fadingPositions.remove(pos);
                updateSpeakerVolumes();
                return;
            }
            if (networkResources.remove(networkKey, existing)) existing.stopAndCleanup();
        }
        AudioFileMetadata metadata = intent.metadata;
        if (com.nstut.simplyspeakers.audio.StreamTracks.isHttpAudioUrl(metadata.getUuid())) {
            if (!Config.isRemoteStreamingAllowed()
                    || !com.nstut.simplyspeakers.audio.StreamTracks.isRemoteStreamUrlAllowed(metadata.getUuid(), false)) {
                playbackIntents.remove(networkKey, intent);
                return;
            }
            playFromUrl(networkKey, pos, metadata.getUuid(), intent);
            return;
        }
        if (!CACHE_DIR.exists()) CACHE_DIR.mkdirs();
        File cachedFile;
        try { cachedFile = cacheFile(metadata.getUuid(), metadata.getOriginalFilename()); }
        catch (IOException invalid) { playbackIntents.remove(networkKey, intent); return; }
        if (cachedFile.exists()) {
            ClientCacheManager.recordAccess(cachedFile);
            playFromFile(networkKey, pos, cachedFile.getAbsolutePath(), intent);
        } else {
            List<PlayRequest> requests = pendingPlays.computeIfAbsent(metadata.getUuid(), k -> Collections.synchronizedList(new ArrayList<>()));
            synchronized (requests) {
                if (requests.stream().noneMatch(request -> request.intent == intent && request.pos.equals(pos)))
                    requests.add(new PlayRequest(pos, networkKey, intent));
            }
            requestFileFromServer(metadata.getUuid(), metadata.getOriginalFilename());
        }
    }

    public static void setLooping(String networkKey, boolean looping) {
        PlaybackIntent intent = playbackIntents.get(networkKey);
        if (intent != null) intent.looping = looping;
        StreamingAudioResource res = networkResources.get(networkKey);
        if (res != null) {
            res.isLooping.set(looping);
            SimplySpeakers.LOGGER.debug("CLIENT: Updated live loop state for network {} to {}", networkKey, looping);
        }
    }

    public static void play(BlockPos pos, String speakerId, AudioFileMetadata metadata, float startPositionSeconds, boolean isLooping) {
        play(pos, speakerId, metadata, startPositionSeconds, isLooping, Config.speakerRange, 1.0f, 1.0f);
    }

    public static void play(BlockPos pos, AudioFileMetadata metadata, float startPositionSeconds, boolean isLooping) {
        play(pos, null, metadata, startPositionSeconds, isLooping, Config.speakerRange, 1.0f, 1.0f);
    }

    private static void playFromFile(String networkKey, BlockPos pos, String filePath, PlaybackIntent intent) {
        queueSource(networkKey, pos, intent, false, filePath);
    }

    private static void queueSource(String networkKey, BlockPos pos, PlaybackIntent intent, boolean remote, String input) {
        File playbackFile = remote ? null : new File(input);
        if (playbackFile != null) ClientCacheManager.retain(playbackFile);
        java.util.concurrent.atomic.AtomicBoolean workerOwnsLease = new java.util.concurrent.atomic.AtomicBoolean();
        long epoch = audioContext.epoch();
        try {
        Minecraft.getInstance().tell(() -> {
            try {
                audioContext.run(epoch, () -> {
                    if (playbackIntents.get(networkKey) != intent || intent.pendingEof != null) return;
                    // The restore/download scan and this allocation are separate client tasks.
                    // Its chosen emitter may have detached while the same network is still active.
                    BlockPos activePos = networkKey.equals(membership.getNetworkKey(pos)) ? pos
                            : membership.getPositions(networkKey).stream()
                                    .filter(candidate -> networkKey.equals(membership.getNetworkKey(candidate)))
                                    .findFirst().orElse(null);
                    if (activePos == null) return;
                    StreamingAudioResource existing = networkResources.get(networkKey);
                    if (existing != null && existing.intent == intent && !existing.stopFlag.get()
                            && existing.streamingThread != null && existing.streamingThread.isAlive()) return;
                    int sourceID = AL10.alGenSources();
                    int[] bufferIDs = new int[NUM_BUFFERS];
                    AL10.alGenBuffers(bufferIDs);
                    AL10.alSource3f(sourceID, AL10.AL_POSITION, activePos.getX() + 0.5f, activePos.getY() + 0.5f, activePos.getZ() + 0.5f);
                    AL10.alSourcef(sourceID, AL10.AL_ROLLOFF_FACTOR, 0.0f);
                    AL10.alSourcef(sourceID, AL10.AL_GAIN, 0.0f);
                    AL10.alSourcei(sourceID, AL10.AL_SOURCE_RELATIVE, Config.stereoPlayback ? AL10.AL_TRUE : AL10.AL_FALSE);
                    if (Config.stereoPlayback) AL10.alSource3f(sourceID, AL10.AL_POSITION, 0f, 0f, 0f);
                    StreamingAudioResource resource = new StreamingAudioResource(networkKey, sourceID, bufferIDs, null,
                            intent.looping, remote ? intent.fullStateKey : null, intent.generation);
                    resource.startOffsetSeconds = intent.offsetSeconds();
                    Thread worker = new Thread(() -> {
                        try {
                            if (remote) streamUrlAudioData(resource, input, resource.startOffsetSeconds);
                            else streamAudioData(resource, input, resource.startOffsetSeconds);
                        } finally {
                            if (playbackFile != null) ClientCacheManager.release(playbackFile);
                        }
                    }, SimplySpeakers.MOD_ID + (remote ? "-url-stream-" : "-stream-") + networkKey);
                    worker.setDaemon(true);
                    resource.streamingThread = worker;
                    networkResources.put(networkKey, resource);
                    worker.start();
                    workerOwnsLease.set(true);
                });
                updateSpeakerVolumes();
            } catch (AudioContextGate.StaleContextException ignored) {
                // A queued start from an old epoch cannot resurrect or touch new IDs.
            } catch (Exception e) {
                SimplySpeakers.LOGGER.error("CLIENT: Failed to start audio playback for network {}", networkKey, e);
            } finally {
                if (!workerOwnsLease.get() && playbackFile != null) ClientCacheManager.release(playbackFile);
            }
        });
        } catch (RuntimeException launchFailed) {
            if (playbackFile != null) ClientCacheManager.release(playbackFile);
            throw launchFailed;
        }
    }

    private static long skipFully(InputStream in, long n) throws IOException {
        long remaining = n;
        byte[] discard = new byte[8192];
        while (remaining > 0) {
            long skipped = in.skip(remaining);
            if (skipped <= 0) {
                int read = in.read(discard, 0, (int) Math.min(discard.length, remaining));
                if (read < 0) break;
                if (read == 0) throw new IOException("Audio decoder made no progress while seeking");
                skipped = read;
            }
            remaining -= skipped;
        }
        return n - remaining;
    }

    private static void streamAudioData(StreamingAudioResource resource, String filePath, float startPositionSeconds) {
        boolean isLooping = resource.isLooping.get();
        String networkKey = resource.networkKey;
        int sourceID = resource.sourceID;
        int[] bufferIDs = resource.bufferIDs;
        boolean continueStreaming = true;

        while (continueStreaming) {
            if (networkResources.get(networkKey) != resource || resource.stopFlag.get() || Thread.currentThread().isInterrupted()) {
                break;
            }

            AudioInputStream pcmAudioStream = null;
            boolean initialDataLoaded = false;
            boolean playbackCompletedSuccessfully = false;

            try {
                File audioFile = new File(filePath);
                if (!audioFile.exists()) {
                    SimplySpeakers.LOGGER.error("Streaming thread ERROR: Audio file not found: {} for network {}", filePath, networkKey);
                    resource.stopFlag.set(true);
                    break;
                }

                pcmAudioStream = IncrementalAudioDecoders.openPcmStream(audioFile, resource.stereo);
                if (pcmAudioStream == null) {
                    resource.stopFlag.set(true);
                    break;
                }

                resource.trackInput(pcmAudioStream);
                resource.awaitGameResume();
                AudioFormat format = pcmAudioStream.getFormat();
                // Decoder/open delay belongs to the authoritative timeline too.
                if (resource.intent != null) startPositionSeconds = resource.intent.offsetSeconds();
                resource.startOffsetSeconds = startPositionSeconds;
                if (resource.seek(pcmAudioStream, startPositionSeconds)) continue;
                startPositionSeconds = 0;

                boolean playbackAttempted = false;
                boolean endOfStream = false;

                int alFormat = format.getChannels() == 2 ? AL10.AL_FORMAT_STEREO16 : AL10.AL_FORMAT_MONO16;
                int bufferSizeBytes = (int) (format.getFrameRate() * format.getFrameSize() * BUFFER_SIZE_SECONDS);
                byte[] bufferData = new byte[bufferSizeBytes];

                for (int i = 0; i < NUM_BUFFERS; i++) {
                    if (resource.stopFlag.get() || Thread.currentThread().isInterrupted()) {
                        continueStreaming = false;
                        break;
                    }

                    resource.awaitGameResume();
                    int bytesRead = pcmAudioStream.read(bufferData, 0, bufferData.length);
                    resource.checkActive();
                    if (bytesRead <= 0) {
                        endOfStream = true;
                        break;
                    }

                    ByteBuffer alBuffer = ByteBuffer.allocateDirect(bytesRead).order(ByteOrder.nativeOrder());
                    alBuffer.put(bufferData, 0, bytesRead).flip();

                    resource.checkActive();
                    resource.bufferData(bufferIDs[i], alFormat, alBuffer, (int) format.getSampleRate());
                    resource.checkActive();
                    resource.queueBuffer(bufferIDs[i]);
                    resource.decodedBytes += bytesRead;
                    initialDataLoaded = true;

                    if (!playbackAttempted) {
                        resource.checkActive();
                        resource.playSource();
                        playbackAttempted = true;
                    }
                }
                if (!continueStreaming) break;

                if (!playbackAttempted && initialDataLoaded) {
                    if (!resource.stopFlag.get() && !Thread.currentThread().isInterrupted()) {
                        resource.checkActive();
                        int queued = resource.sourceInt(AL10.AL_BUFFERS_QUEUED);
                        resource.checkActive();
                        if (queued > 0 && resource.sourceInt(AL10.AL_SOURCE_STATE) != AL10.AL_PLAYING) {
                            resource.checkActive();
                            resource.playSource();
                            playbackAttempted = true;
                        }
                    }
                }

                if (!playbackAttempted) {
                    if (resource.recoverSeekAtEof()) continue;
                    // Empty input (or an unsuccessful bounded retry) cannot spin forever.
                    resource.stopFlag.set(true);
                    continueStreaming = false;
                    break;
                }

                while (playbackAttempted && !resource.stopFlag.get() && !Thread.currentThread().isInterrupted()) {
                    resource.awaitGameResume();
                    int buffersProcessed = resource.sourceInt(AL10.AL_BUFFERS_PROCESSED);

                    for (int i = 0; i < buffersProcessed; i++) {
                        resource.checkActive();
                        Integer bufferID = resource.unqueueBuffer();
                        if (bufferID == null) break; // Pause won the race with processed-buffer sampling.
                        if (!endOfStream) {
                            resource.awaitGameResume();
                            int bytesRead = pcmAudioStream.read(bufferData, 0, bufferData.length);
                            resource.checkActive();
                            if (bytesRead > 0) {
                                ByteBuffer alBuffer = ByteBuffer.allocateDirect(bytesRead).order(ByteOrder.nativeOrder());
                                alBuffer.put(bufferData, 0, bytesRead).flip();
                                resource.checkActive();
                                resource.bufferData(bufferID, alFormat, alBuffer, (int) format.getSampleRate());
                                resource.checkActive();
                                resource.queueBuffer(bufferID);
                            } else {
                                endOfStream = true;
                            }
                        }
                    }
                    if (resource.stopFlag.get() || Thread.currentThread().isInterrupted()) {
                        break;
                    }

                    resource.awaitGameResume();
                    int queuedBuffers = resource.sourceInt(AL10.AL_BUFFERS_QUEUED);
                    if (endOfStream) {
                        SimplySpeakers.LOGGER.debug("Draining queued audio before restart for source {}", sourceID);
                    }
                    if (endOfStream && queuedBuffers == 0) {
                        playbackCompletedSuccessfully = true;
                        break;
                    }

                    resource.checkActive();
                    if (resource.sourceInt(AL10.AL_SOURCE_STATE) != AL10.AL_PLAYING && initialDataLoaded) {
                        if (queuedBuffers > 0) {
                            resource.checkActive();
                            resource.playSource();
                        }
                    }

                    try {
                        Thread.sleep(50);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        resource.stopFlag.set(true);
                        break;
                    }
                }

                if (resource.stopFlag.get() || Thread.currentThread().isInterrupted()) {
                    continueStreaming = false;
                } else if (playbackCompletedSuccessfully) {
                    boolean currentlyLooping = resource != null ? resource.isLooping.get() : isLooping;
                    if (currentlyLooping) {
                        SimplySpeakers.LOGGER.debug("Audio track finished for {}. Looping enabled, restarting.", networkKey);
                        resource.checkActive();
                        if (resource.isSource()) {
                            resource.checkActive();
                            resource.stopSource();
                            resource.checkActive();
                            int queued = resource.sourceInt(AL10.AL_BUFFERS_QUEUED);
                            resource.checkActive();
                            if (queued > 0) resource.unqueueBuffers(new int[queued]);
                        }
                        resource.restartLoopTimeline();
                        playbackCompletedSuccessfully = false;
                        initialDataLoaded = false;
                        // The outer while loop will re-initialize
                    } else {
                        resource.stopFlag.set(true);
                        continueStreaming = false;
                    }
                } else {
                    boolean currentlyLooping = resource != null ? resource.isLooping.get() : isLooping;
                    if (!currentlyLooping) {
                        resource.stopFlag.set(true);
                    }
                    continueStreaming = currentlyLooping && !resource.stopFlag.get();
                }

            } catch (UnsupportedAudioFileException | IOException e) {
                if (!resource.stopFlag.get()) SimplySpeakers.LOGGER.error("Streaming thread error for network {} with file {}", networkKey, filePath, e);
                if (resource != null) resource.stopFlag.set(true);
                continueStreaming = false;
            } catch (AudioContextGate.StaleContextException ignored) {
                resource.stopFlag.set(true);
                continueStreaming = false;
            } catch (Exception e) {
                SimplySpeakers.LOGGER.error("Critical error in streaming thread for network {}", networkKey, e);
                if (resource != null) resource.stopFlag.set(true);
                continueStreaming = false;
            } finally {
                resource.closeInputs();
                if (!continueStreaming && resource != null && !resource.stopFlag.get()) {
                    resource.stopFlag.set(true);
                }
            }

            if (resource != null && resource.stopFlag.get()) {
                continueStreaming = false;
            }
            if (Thread.currentThread().isInterrupted()) {
                continueStreaming = false;
                if (resource != null) resource.stopFlag.set(true);
            }
        }

        // Clean up when thread finishes naturally (e.g. non-looping track reached EOF)
        finishResource(resource, false);
    }


    // ------------------------------------------------------------------
    // Internet streams (0.8.x): direct HTTP(S) audio only
    // ------------------------------------------------------------------

    private static void playFromUrl(String networkKey, BlockPos pos, String url, PlaybackIntent intent) {
        queueSource(networkKey, pos, intent, true, url);
    }

    /**
     * Opens the URL stream, revalidating every redirect target. Note: host
     * validation and connection are separate steps, so a hostile DNS server
     * could rebind the name between them (TOCTOU window); see
     * {@link com.nstut.simplyspeakers.audio.StreamTracks}.
     */
    private static AudioInputStream openUrlStream(StreamingAudioResource resource, String url) throws IOException {
        try {
            String currentUrl = url;
            int redirects = 0;
            while (true) {
                resource.checkActive();
                if (!com.nstut.simplyspeakers.audio.StreamTracks.isRemoteStreamUrlAllowed(currentUrl)) {
                    throw new IOException("Stream URL host is not allowed: " + currentUrl);
                }
                java.net.URLConnection connection = new java.net.URL(currentUrl).openConnection();
                connection.setConnectTimeout(8000);
                connection.setReadTimeout(15000);
                if (connection instanceof java.net.HttpURLConnection http) {
                    resource.trackInput(http::disconnect);
                    http.setRequestProperty("Icy-MetaData", "1");
                    http.setRequestProperty("User-Agent", SimplySpeakers.MOD_ID + "/0.8.2");
                    http.setInstanceFollowRedirects(false);
                    int code = http.getResponseCode();
                    if (code >= 300 && code < 400) {
                        String location = http.getHeaderField("Location");
                        http.disconnect();
                        if (location == null || location.isBlank()) {
                            throw new IOException("HTTP " + code + " redirect without Location for stream " + currentUrl);
                        }
                        if (redirects >= MAX_REDIRECTS) {
                            throw new IOException("Too many redirects for stream " + url);
                        }
                        redirects++;
                        java.net.URI base;
                        try {
                            base = new java.net.URI(currentUrl).resolve(location.trim());
                        } catch (Exception e) {
                            throw new IOException("Invalid redirect location for stream " + currentUrl, e);
                        }
                        currentUrl = base.toString();
                        continue;
                    }
                    if (code / 100 != 2) {
                        throw new IOException("HTTP " + code + " for stream " + currentUrl);
                    }
                    InputStream input = connection.getInputStream();
                    resource.trackInput(input);
                    resource.checkActive();
                    return IncrementalAudioDecoders.openPcmStreamFromUrl(input, currentUrl, resource.stereo);
                }
                InputStream input = connection.getInputStream();
                resource.trackInput(input);
                resource.checkActive();
                return IncrementalAudioDecoders.openPcmStreamFromUrl(input, currentUrl, resource.stereo);
            }
        } catch (javax.sound.sampled.UnsupportedAudioFileException e) {
            throw new IOException("Unsupported internet stream format: " + url, e);
        }
    }

    private static void sendRemoteStreamEofReport(String fullStateKey, int playbackGeneration, String audioId) {
        if (fullStateKey == null || fullStateKey.isEmpty()) {
            // Without the server-provided identity the report cannot be validated.
            SimplySpeakers.LOGGER.debug("CLIENT: Skipping remote stream EOF report without playback identity");
            return;
        }
        try {
            PacketRegistries.CHANNEL.sendToServer(new RemoteStreamEofPacketC2S(fullStateKey, playbackGeneration, audioId));
        } catch (Exception e) {
            SimplySpeakers.LOGGER.debug("CLIENT: Failed to report remote stream EOF", e);
        }
    }

    private static void streamUrlAudioData(StreamingAudioResource resource, String url, float startPositionSeconds) {
        String networkKey = resource.networkKey;
        int sourceID = resource.sourceID;
        int[] bufferIDs = resource.bufferIDs;
        boolean reportEof = false;

        while (networkResources.get(networkKey) == resource && !resource.stopFlag.get() && !Thread.currentThread().isInterrupted()) {
            AudioInputStream pcm = null;
            boolean completed = false;
            try {
                pcm = openUrlStream(resource, url);
                resource.trackInput(pcm);
                resource.awaitGameResume();
                AudioFormat format = pcm.getFormat();
                float startSeconds = resource.intent == null
                        ? com.nstut.simplyspeakers.audio.StreamTracks.sanitizeStartPosition(startPositionSeconds)
                        : resource.intent.offsetSeconds();
                resource.startOffsetSeconds = startSeconds;
                if (resource.seek(pcm, startSeconds)) continue;
                int alFormat = format.getChannels() == 2 ? AL10.AL_FORMAT_STEREO16 : AL10.AL_FORMAT_MONO16;
                int bufferSizeBytes = Math.max(4096, (int) (format.getFrameRate() * format.getFrameSize() * BUFFER_SIZE_SECONDS));
                byte[] bufferData = new byte[bufferSizeBytes];

                boolean playbackAttempted = false;
                int prefill = 0;
                while (prefill < NUM_BUFFERS && !resource.stopFlag.get()) {
                    resource.awaitGameResume();
                    int read = pcm.read(bufferData, 0, bufferData.length);
                    resource.checkActive();
                    if (read <= 0) break;
                    ByteBuffer alBuffer = ByteBuffer.allocateDirect(read).order(ByteOrder.nativeOrder());
                    alBuffer.put(bufferData, 0, read).flip();
                    resource.checkActive();
                    resource.bufferData(bufferIDs[prefill], alFormat, alBuffer, (int) format.getSampleRate());
                    resource.checkActive();
                    resource.queueBuffer(bufferIDs[prefill]);
                    resource.decodedBytes += read;
                    prefill++;
                    if (!playbackAttempted && prefill >= 2) {
                        resource.checkActive();
                        resource.playSource();
                        playbackAttempted = true;
                    }
                }
                if (!playbackAttempted && prefill > 0) {
                    resource.checkActive();
                    resource.playSource();
                    playbackAttempted = true;
                }

                if (!playbackAttempted) {
                    if (resource.recoverSeekAtEof()) continue;
                    if (resource.isLooping.get()) resource.stopFlag.set(true); // Empty looping URL: terminate, never busy-reopen.
                    completed = true;
                }
                boolean endOfStream = false;
                while (playbackAttempted && !resource.stopFlag.get() && !Thread.currentThread().isInterrupted()) {
                    resource.awaitGameResume();
                    int processed = resource.sourceInt(AL10.AL_BUFFERS_PROCESSED);
                    for (int i = 0; i < processed; i++) {
                        resource.checkActive();
                        Integer bufferID = resource.unqueueBuffer();
                        if (bufferID == null) break; // Pause won the race with processed-buffer sampling.
                        if (!endOfStream) {
                            resource.awaitGameResume();
                            int read = pcm.read(bufferData, 0, bufferData.length);
                            resource.checkActive();
                            if (read > 0) {
                                ByteBuffer alBuffer = ByteBuffer.allocateDirect(read).order(ByteOrder.nativeOrder());
                                alBuffer.put(bufferData, 0, read).flip();
                                resource.checkActive();
                                resource.bufferData(bufferID, alFormat, alBuffer, (int) format.getSampleRate());
                                resource.checkActive();
                                resource.queueBuffer(bufferID);
                            } else {
                                endOfStream = true;
                            }
                        }
                    }
                    resource.awaitGameResume();
                    if (endOfStream && resource.sourceInt(AL10.AL_BUFFERS_QUEUED) == 0) {
                        completed = true;
                        break;
                    }
                    resource.checkActive();
                    if (resource.sourceInt(AL10.AL_SOURCE_STATE) != AL10.AL_PLAYING
                            && resource.sourceInt(AL10.AL_BUFFERS_QUEUED) > 0) {
                        resource.checkActive();
                        resource.playSource();
                    }
                    Thread.sleep(50);
                }
                if (!playbackAttempted) completed = true;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                if (resource != null) resource.stopFlag.set(true);
            } catch (AudioContextGate.StaleContextException ignored) {
                resource.stopFlag.set(true);
            } catch (Exception e) {
                if (!resource.stopFlag.get()) SimplySpeakers.LOGGER.error("CLIENT: Internet stream error for {}: {}", networkKey, url, e);
                if (resource != null) resource.stopFlag.set(true);
            } finally {
                resource.closeInputs();
            }

            if (completed && !resource.stopFlag.get() && !resource.isLooping.get()) {
                reportEof = true;
            }
            if (completed && resource.isLooping.get() && !resource.stopFlag.get()) {
                try { resource.restartLoopTimeline(); }
                catch (AudioContextGate.StaleContextException ignored) { break; }
                startPositionSeconds = 0.0f;
                continue;
            }
            break;
        }

        finishResource(resource, reportEof);
    }

    private static void finishResource(StreamingAudioResource resource, boolean reportEof) {
        if (resource == null) return;
        while (!finishIfReady(resource, reportEof)) {
            try { resource.awaitGameResume(); }
            catch (IOException cancelled) { reportEof = false; }
        }
    }

    /** Commit terminal ownership atomically with pause; no blocking work under this gate. */
    private static boolean finishIfReady(StreamingAudioResource resource, boolean reportEof) {
        boolean notify = false;
        synchronized (audioContext) {
            boolean current = audioContext.isCurrent(resource.contextEpoch)
                    && !resource.stopFlag.get() && !Thread.currentThread().isInterrupted()
                    && networkResources.get(resource.networkKey) == resource
                    && resource.intent != null && playbackIntents.get(resource.networkKey) == resource.intent;
            if (reportEof && current && gamePaused) return false;
            if (networkResources.remove(resource.networkKey, resource) && resource.intent != null) {
                if (reportEof && current) {
                    resource.intent.pendingEof = resource;
                    notify = true;
                } else if (audioContext.isCurrent(resource.contextEpoch)) {
                    playbackIntents.remove(resource.networkKey, resource.intent);
                }
            }
        }
        if (notify) Minecraft.getInstance().tell(() -> deliverRemoteEof(resource));
        resource.stopAndCleanup();
        return true;
    }

    /** A queued client task may run after the game pauses or the occurrence changes. */
    private static void deliverRemoteEof(StreamingAudioResource resource) {
        PlaybackIntent intent = resource.intent;
        Minecraft client = Minecraft.getInstance();
        // Scheduled client work can precede the next END tick after vanilla
        // changes its pause flag. Only assert a new pause here; the lifecycle
        // tick owns resume, after old-world cancellation.
        if (intent != null && intent.world == client.level && client.isPaused()) setGamePaused(true);
        synchronized (audioContext) {
            if (intent == null || intent.pendingEof != resource) return;
            if (!audioContext.isCurrent(resource.contextEpoch)
                    || playbackIntents.get(resource.networkKey) != intent) {
                intent.pendingEof = null;
                return;
            }
            if (intent.world != client.level) {
                intent.pendingEof = null;
                playbackIntents.remove(resource.networkKey, intent);
                return;
            }
            if (membership.getPositions(resource.networkKey).isEmpty()) {
                intent.pendingEof = null;
                playbackIntents.remove(resource.networkKey, intent);
                return;
            }
            if (gamePaused) return;
            intent.pendingEof = null;
            if (!playbackIntents.remove(resource.networkKey, intent)) return;
        }
        // Only the client-thread task or client resume callback invokes this method.
        sendRemoteStreamEofReport(resource.eofFullStateKey, resource.playbackGeneration, intent.metadata.getUuid());
    }

    public static void stop(BlockPos pos) { stop(pos, false); }

    public static void stop(BlockPos pos, boolean rangeExit) {
        origins.remove(pos);
        ClientPortableSpeakers.remove(pos);
        directionalExtras.remove(pos);
        for (List<PlayRequest> requests : pendingPlays.values()) {
            requests.removeIf(req -> req.pos.equals(pos));
        }

        if (!rangeExit) {
            for (StreamingAudioResource tail : new ArrayList<>(networkResources.values())) {
                if (tail.fadingPositions.remove(pos)) {
                    if (membership.getPositions(tail.networkKey).isEmpty()) stopNetwork(tail.networkKey);
                    else {
                        tail.boundaryFade.clearSpatialGain();
                        updateSpeakerVolumes();
                    }
                }
            }
        }
        PlaybackMembership.DetachResult result = membership.detach(pos);
        if (result.wasTracked()) {
            StreamingAudioResource tracked = networkResources.get(result.networkKey());
            if (rangeExit && tracked != null && Config.rangeFadeOutMillis > 0 && tracked.playbackStarted) {
                tracked.fadingPositions.add(pos);
            }
            if (!rangeExit) {
                StreamingAudioResource remaining = networkResources.get(result.networkKey());
                if (remaining != null) remaining.boundaryFade.clearSpatialGain();
            }
            if (result.networkEmpty()) {
                StreamingAudioResource resource = networkResources.get(result.networkKey());
                if (rangeExit && resource != null && Config.rangeFadeOutMillis > 0 && resource.playbackStarted) {
                    resource.rangeStopping = true;
                    resource.fadingPositions.add(pos);
                } else {
                    playbackIntents.remove(result.networkKey());
                    if (resource != null && networkResources.remove(result.networkKey(), resource)) resource.stopAndCleanup();
                }
            } else {
                updateSpeakerVolumes();
            }
        }
    }

    public static void stopNetwork(String networkKey) {
        playbackIntents.remove(networkKey);
        for (List<PlayRequest> requests : pendingPlays.values()) {
            requests.removeIf(req -> networkKey.equals(req.networkKey));
        }
        for (BlockPos pos : membership.detachNetwork(networkKey)) {
            origins.remove(pos);
            ClientPortableSpeakers.remove(pos);
            directionalExtras.remove(pos);
        }
        StreamingAudioResource resource = networkResources.remove(networkKey);
        if (resource != null) resource.stopAndCleanup();
    }

    public static void stopAll() {
        playbackIntents.clear();
        ClientPortableSpeakers.clear();
        origins.clear();
        directionalExtras.clear();
        pendingPlays.clear();
        // Cleanup can wait for disk on its dedicated worker, never on this game thread.
        for (var entry : activeDownloads.entrySet()) {
            DownloadProcess download = entry.getValue();
            download.cancelled = true;
            if (activeDownloads.remove(entry.getKey(), download)) {
                download.releasePublished();
                download.retiredAt = System.nanoTime();
                retiredDownloads.add(download);
            }
        }
        deferredDownloads.clear();
        busyRetryCounts.clear();
        for (var upload : activeUploads.entrySet()) com.nstut.packetweave.api.OutboundTransfers.shared().cancel(upload.getValue().peer, upload.getKey());
        activeUploads.clear();

        List<StreamingAudioResource> resourcesToStop = new ArrayList<>(networkResources.values());
        membership.clear();
        networkResources.clear();

        if (!resourcesToStop.isEmpty()) {
            Thread batchCleanupThread = new Thread(() -> {
                for (StreamingAudioResource resource : resourcesToStop) {
                    try {
                        if (resource != null) {
                            resource.stopAndCleanup();
                        }
                    } catch (Exception ignored) {}
                }
            }, SimplySpeakers.MOD_ID + "-batch-cleanup");
            batchCleanupThread.setDaemon(true);
            batchCleanupThread.start();
        }
    }

    public static void updateSpeakerVolumes() {
        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        if (player == null || mc.level == null) {
            return;
        }
        if (networkResources.isEmpty()) {
            return;
        }

        Vec3 playerPos = ShipCoordinates.world(mc.level, player.position());
        float masterVolume = mc.options.getSoundSourceVolume(net.minecraft.sounds.SoundSource.MASTER);
        float recordVolume = mc.options.getSoundSourceVolume(net.minecraft.sounds.SoundSource.RECORDS);

        com.nstut.simplyspeakers.audio.PriorityMix mix = new com.nstut.simplyspeakers.audio.PriorityMix();
        final long frameTime = System.nanoTime();
        SoundPhysicsBridge.Frame physics = PHYSICS.new Frame(playerPos.x, playerPos.y, playerPos.z);
        for (Map.Entry<String, StreamingAudioResource> entry : new ArrayList<>(networkResources.entrySet())) {
            String networkKey = entry.getKey();
            StreamingAudioResource resource = entry.getValue();

            if (resource == null || resource.stopFlag.get()) {
                continue;
            }

            Set<BlockPos> positions = membership.getPositions(networkKey);
            if (positions.isEmpty()) {
                physics.exclude(resource.acoustics);
                if (resource.rangeStopping) {
                    float tailGain = resource.boundaryFade.gain(false, 0f, System.nanoTime(), Config.rangeFadeInMillis, Config.rangeFadeOutMillis);
                    try { resource.gain(AudioGain.applyGameVolume(tailGain, masterVolume, recordVolume)); }
                    catch (AudioContextGate.StaleContextException ignored) {}
                    if (!resource.boundaryFade.silent()) continue;
                }
                if (resource.intent != null) playbackIntents.remove(networkKey, resource.intent);
                resource.stopAndCleanup();
                networkResources.remove(networkKey);
                continue;
            }

            List<SpatialAudioCalculator.SpeakerEmitter> emitters = new ArrayList<>();
            // Linked speakers share a single OpenAL source. Respect a disabled
            // speaker type whenever it contributes to the audible mix.
            int priority = 0;
            boolean physicsAllowed = true;
            boolean inRange = false;
            boolean unresolvedEmitter = false;

            for (BlockPos speakerPos : positions) {
                // Play/settings packets are authoritative for loaded and unloaded emitters.
                // Block tags contain saved preferences and can lag transient controller gain.
                com.nstut.simplyspeakers.SpeakerSettings cached = membership.getSettings(speakerPos);
                if (cached != null) {
                    Vec3 renderPosition = resolveEmitterPosition(mc, speakerPos);
                    if (renderPosition == null) { unresolvedEmitter = true; continue; }
                    com.nstut.simplyspeakers.audio.DirectionalAudio.Extras cone = directionalExtras.get(speakerPos);
                    float effectiveVolume = cached.maxVolume();
                    if (cone != null && cone.directionality() > 0.0f) {
                        double[] facing = resolveEmitterFacing(mc, speakerPos, cone.facingOrdinal());
                        if (facing == null) { unresolvedEmitter = true; continue; }
                        double[] toListener = com.nstut.simplyspeakers.audio.DirectionalAudio.normalize(
                                playerPos.x - renderPosition.x, playerPos.z - renderPosition.z);
                        float adjusted = SpatialAudioCalculator.calculateDistanceGain(
                                0, 64, cached.maxVolume(), 0.0f,
                                facing[0], facing[1], toListener[0], toListener[1],
                                new SpatialAudioCalculator.ConeSettings(
                                        cone.directionality(), cone.coneAngleDegrees(), cone.rearAttenuation()));
                        effectiveVolume = cached.maxVolume() > 1.0E-6f ? adjusted : 0.0f;
                    }
                    if (playerPos.distanceToSqr(renderPosition) < (double) cached.maxRange() * cached.maxRange()) {
                        inRange = true;
                        if (effectiveVolume > 0) {
                            priority = cached.priority();
                            physicsAllowed &= PHYSICS.settings.allows(ClientPortableSpeakers.isHandheld(speakerPos));
                        }
                    }
                    emitters.add(new SpatialAudioCalculator.SpeakerEmitter(
                            renderPosition.x,
                            renderPosition.y,
                            renderPosition.z,
                            cached.maxRange(),
                            effectiveVolume,
                            cached.audioDropoff()
                    ));
                }
            }

            if (emitters.isEmpty()) {
                physics.exclude(resource.acoustics);
                resource.boundaryFade.reset();
                if (positions.isEmpty()) {
                    resource.stopAndCleanup();
                    networkResources.remove(networkKey);
                    continue;
                }
                mc.tell(() -> {
                    try { if (resource.isSource()) resource.gain(0.0f); }
                    catch (AudioContextGate.StaleContextException ignored) {}
                });
                continue;
            }

            SpatialAudioCalculator.VirtualEmitterResult result =
                    SpatialAudioCalculator.calculateVirtualEmitter(playerPos.x, playerPos.y, playerPos.z, emitters);

            // A missing transform is not a range exit. In particular, an out-of-range
            // linked emitter must not keep the unresolved emitter's cached gain audible.
            if (unresolvedEmitter && !inRange) resource.boundaryFade.reset();
            final boolean allowPhysics = physicsAllowed && inRange;
            final float peak = result.maxGain();
            boolean active = inRange && resource.playbackStarted && !resource.rangeStopping;
            // A stream can exhaust its buffers while its decoder waits for more data.
            // Only a positive priority can suppress another network.
            if (active && priority > 0 && peak > 0 && !gamePaused) {
                try {
                    active = resource.sourceInt(AL10.AL_SOURCE_STATE) == AL10.AL_PLAYING;
                } catch (AudioContextGate.StaleContextException ignored) {
                    continue;
                }
            }
            mix.offer(priority, active, peak, audible -> {
                float spatialGain = resource.playbackStarted
                        ? resource.boundaryFade.gain(audible, peak, frameTime, Config.rangeFadeInMillis, Config.rangeFadeOutMillis)
                        : 0f;
                final float finalGain = AudioGain.applyGameVolume(spatialGain, masterVolume, recordVolume);
                physics.offer(resource.acoustics, resource.stereo, allowPhysics && result.totalWeight() > 0,
                        finalGain, result.x(), result.y(), result.z());
                final float posX = (float) result.x();
                final float posY = (float) result.y();
                final float posZ = (float) result.z();

                mc.tell(() -> {
                    StreamingAudioResource currentResource = networkResources.get(networkKey);
                    if (currentResource == resource && !resource.stopFlag.get()) {
                        try {
                            if (resource.isSource()) {
                                resource.position(posX, posY, posZ);
                                resource.gain(finalGain);
                            }
                        } catch (AudioContextGate.StaleContextException ignored) {
                        } catch (Exception e) {
                            SimplySpeakers.LOGGER.error("Error setting spatial audio for source {}", resource.sourceID, e);
                        }
                    }
                });
            });
        }
        mix.apply();
        if (!physics.empty()) mc.tell(() -> physics.apply(System.nanoTime()));
    }

    private static final java.util.Map<BlockPos, BlockPos> origins = new java.util.concurrent.ConcurrentHashMap<>();

    public static void setOrigin(BlockPos source, BlockPos target) {
        if (target == null) origins.remove(source);
        else origins.put(source, target);
    }

    private static Vec3 resolveEmitterPosition(Minecraft mc, BlockPos pos) {
        BlockPos origin = origins.get(pos);
        if (origin != null) return Vec3.atCenterOf(origin);
        return ClientPortableSpeakers.isPortableToken(pos)
                ? ClientPortableSpeakers.resolvePosition(pos) : ShipCoordinates.world(mc.level, Vec3.atCenterOf(pos));
    }

    private static double[] resolveEmitterFacing(Minecraft mc, BlockPos pos, int ordinal) {
        if (ClientPortableSpeakers.isPortableToken(pos)) return ClientPortableSpeakers.resolveFacing(pos);
        double[] facing = com.nstut.simplyspeakers.audio.DirectionalAudio.facingFromOrdinal(ordinal);
        Vec3 center = Vec3.atCenterOf(pos);
        Vec3 from = ShipCoordinates.world(mc.level, center);
        if (from == center) return facing;
        Vec3 to = ShipCoordinates.world(mc.level, new Vec3(center.x + facing[0], center.y, center.z + facing[1]));
        return com.nstut.simplyspeakers.audio.DirectionalAudio.normalize(to.x - from.x, to.z - from.z);
    }

    public static UUID startUpload(File file) {
        UUID transactionId = UUID.randomUUID();
        SimplySpeakers.LOGGER.debug("Starting upload process for file: {} with transaction ID: {}", file.getName(), transactionId);
        activeUploads.put(transactionId, new UploadProcess(file));
        return transactionId;
    }

    public static void handleUploadResponse(UUID transactionId, boolean allowed, int maxChunkSize, Component message) {
        UploadProcess process = activeUploads.get(transactionId);
        if (process == null) return;
        if (process.peer != Minecraft.getInstance().getConnection()) {
            activeUploads.remove(transactionId, process);
            com.nstut.packetweave.api.OutboundTransfers.shared().cancel(process.peer, transactionId);
            return;
        }

        if (allowed) {
            process.start(transactionId, maxChunkSize);
        } else {
            LiveUploadClientProbe.acknowledged(transactionId, false);
            com.nstut.packetweave.api.OutboundTransfers.shared().cancel(process.peer, transactionId);
            activeUploads.remove(transactionId, process);
            Screen currentScreen = Minecraft.getInstance().screen;
            if (currentScreen instanceof SpeakerScreen) {
                ((SpeakerScreen) currentScreen).setStatusMessage(message);
            }
        }
    }

    public static void handleUploadReceipt(UUID transactionId, long committedBytes) {
        UploadProcess process = activeUploads.get(transactionId);
        if (process != null && process.peer == Minecraft.getInstance().getConnection()) {
            process.activity = System.nanoTime();
            com.nstut.packetweave.api.OutboundTransfers.shared().acknowledge(process.peer, transactionId, committedBytes);
        }
    }

    public static void handleUploadAcknowledgement(UUID transactionId, boolean success, Component message, BlockPos blockPos) {
        UploadProcess process = activeUploads.get(transactionId);
        if (process == null) return;
        if (process.peer != Minecraft.getInstance().getConnection()) {
            activeUploads.remove(transactionId, process);
            com.nstut.packetweave.api.OutboundTransfers.shared().cancel(process.peer, transactionId);
            return;
        }
        LiveUploadClientProbe.acknowledged(transactionId, success);
        if (!success) com.nstut.packetweave.api.OutboundTransfers.shared().cancel(process.peer, transactionId);
        if (success) {
            PacketRegistries.CHANNEL.sendToServer(new RequestAudioListPacketC2S(blockPos));
        }
        activeUploads.remove(transactionId, process);
        Screen currentScreen = Minecraft.getInstance().screen;
        if (currentScreen instanceof SpeakerScreen) {
            ((SpeakerScreen) currentScreen).setStatusMessage(message);
        }
    }

    private static void requestFileFromServer(String audioId, String filename) {
        if (activeDownloads.containsKey(audioId) || deferredDownloads.contains(audioId) || busyRetryCounts.containsKey(audioId)) return;
        if (!deferredDownloads.offer(audioId, filename)) {
            pendingPlays.remove(audioId);
            SimplySpeakers.LOGGER.warn("Audio download queue full; cannot schedule {}", audioId);
            return;
        }
        drainDownloads();
    }

    private static void drainDownloads() {
        while (activeDownloads.size() < MAX_ACTIVE_DOWNLOADS) {
            BoundedAudioDownloadQueue.Request next = deferredDownloads.poll();
            if (next == null) return;
            List<PlayRequest> waiting = pendingPlays.get(next.audioId());
            if (waiting == null || waiting.isEmpty()) {
                busyRetryCounts.remove(next.audioId());
                continue; // Stopped while queued. A later play starts with a fresh retry budget.
            }
            if (activeDownloads.containsKey(next.audioId())) continue;
            try {
                DownloadProcess process = new DownloadProcess(next.audioId(), next.filename());
                if (activeDownloads.putIfAbsent(next.audioId(), process) != null) continue;
                LiveDownloadClientProbe.requested(next.audioId(), next.filename());
                PacketRegistries.CHANNEL.sendToServer(new RequestAudioFilePacketC2S(next.audioId(), process.transferId));
            } catch (IOException | RuntimeException failure) {
                activeDownloads.remove(next.audioId());
                pendingPlays.remove(next.audioId());
                busyRetryCounts.remove(next.audioId());
                SimplySpeakers.LOGGER.warn("Unable to request queued audio {}", next.audioId(), failure);
            }
        }
    }

    public static void clearAudioList() {
        audioList.clear();
        pendingPlays.clear();
        deferredDownloads.clear();
        busyRetryCounts.clear();
    }

    public static void setAudioList(List<AudioFileMetadata> newAudioList) {
        audioList.clear();
        for (AudioFileMetadata audio : newAudioList) {
            audioList.put(audio.getUuid(), audio);
        }
    }

    public static void handleAudioFileChunk(String audioId, UUID transferId, int index, byte[] data, boolean isLast) {
        DownloadProcess process = activeDownloads.get(audioId);
        if (process == null || !process.transferId.equals(transferId) || process.peer != Minecraft.getInstance().getConnection()) return;
        acceptDownloadPacket(audioId, transferId, index, data, isLast);
    }

    // Each transfer has one ordered producer. UUID and map membership bind the
    // packet to the request. Disconnect removes it before another session starts.
    public static void acceptDownloadPacket(String audioId, UUID transferId, int index, byte[] data, boolean isLast) {
        DownloadProcess process = activeDownloads.get(audioId);
        if (process == null || !process.transferId.equals(transferId)) return;
        if (index == SendAudioFilePacketS2C.UNAVAILABLE && data.length == 0) {
            process.busyRejected = false;
            process.cancelled = true;
            SimplySpeakers.LOGGER.warn("Requested audio is unavailable: {}", audioId);
            return;
        }
        if (index == SendAudioFilePacketS2C.BUSY && data.length == 0) {
            process.busyRejected = true;
            process.cancelled = true;
            SimplySpeakers.LOGGER.warn("Audio download rejected or timed out; retrying with bounded backoff: {}", audioId);
            return;
        }
        try {
            if (process.cancelled) throw new IllegalArgumentException("Download cancelled");
            long admitted = process.window.submit(index, data.length,
                    com.nstut.packetweave.api.OutboundTransfers.CHUNK_BYTES, Config.MAX_FILE_SIZE,
                    isLast, DOWNLOAD_IO, () -> {
                try {
                    if (process.cancelled || activeDownloads.get(audioId) != process)
                        throw new IOException("Audio download invalidated");
                    process.addData(index, data);
                    if (isLast) process.complete();
                    com.nstut.simplyspeakers.audio.DownloadTrace.chunk("written", transferId, index, isLast);
                } catch (IOException | RuntimeException error) {
                    process.cancelled = true;
                    process.cleanup();
                    SimplySpeakers.LOGGER.warn("Audio download failed: {}", error.getMessage());
                }
            }, () -> {
                long written = process.received;
                process.afterWrite(written);
            });
            if (admitted > 0) process.receipt(admitted);
        } catch (IllegalArgumentException | java.util.concurrent.RejectedExecutionException rejected) {
            if (process.cancelled) return;
            process.cancelled = true;
            try {
                DOWNLOAD_IO.execute(() -> {
                    process.cleanup();
                    process.afterWrite(-1);
                });
            } catch (java.util.concurrent.RejectedExecutionException busy) {
                // The reaper owns failed deletions and cleanup under saturation.
                process.receipt(-1);
            }
        }
    }

    private static class UploadProcess {
        private final File file;
        private final Object peer = Minecraft.getInstance().getConnection();
        private boolean started;
        private volatile long activity = System.nanoTime();
        UploadProcess(File file) { this.file = file; }
        public synchronized void start(UUID transactionId, int chunkSize) {
            if (started) return;
            if (peer == null || chunkSize < com.nstut.packetweave.api.OutboundTransfers.CHUNK_BYTES) {
                activeUploads.remove(transactionId, this);
                if (Minecraft.getInstance().screen instanceof SpeakerScreen screen)
                    screen.setStatusMessage(Component.literal("Server offered an unsupported audio chunk size. Please retry."));
                return;
            }
            started = true;
            activity = System.nanoTime();
            boolean admitted = com.nstut.packetweave.api.OutboundTransfers.shared().start(peer, transactionId,
                    file.toPath(), Config.MAX_FILE_SIZE, Minecraft.getInstance()::execute, (index, total, chunk) -> {
                        if (Minecraft.getInstance().getConnection() != peer || activeUploads.get(transactionId) != this)
                            throw new IOException("Upload connection changed");
                        PacketRegistries.CHANNEL.sendToServer(new UploadAudioDataPacketC2S(transactionId, index, chunk));
                    }, error -> {
                        if (error != null) Minecraft.getInstance().execute(() -> {
                            if (activeUploads.remove(transactionId, this) && Minecraft.getInstance().getConnection() == peer && Minecraft.getInstance().screen instanceof SpeakerScreen screen)
                                screen.setStatusMessage(Component.literal("Upload failed or timed out. Please retry."));
                        });
                    });
            if (!admitted) {
                activeUploads.remove(transactionId, this);
                if (Minecraft.getInstance().screen instanceof SpeakerScreen screen)
                    screen.setStatusMessage(Component.literal("Other media transfers are busy. Please retry."));
            }
        }
    }

    // Both cache reads and writes cross the server metadata trust boundary.
    private static File cacheFile(String audioId, String filename) throws IOException {
        if (audioId == null || !audioId.matches("[A-Za-z0-9_-]{1,128}")
                || audioId.matches("(?i)(CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9])") || filename == null)
            throw new IOException("Invalid cached audio identity");
        String extension = com.google.common.io.Files.getFileExtension(filename);
        if (!extension.equalsIgnoreCase("wav") && !extension.equalsIgnoreCase("mp3") && !extension.equalsIgnoreCase("m4a"))
            throw new IOException("Invalid cached audio format");
        return new File(CACHE_DIR, audioId + "." + extension);
    }

    private static class DownloadProcess {
        private final String audioId;
        private final String filename;
        private final File partFile;
        private OutputStream dataStream;
        private final UUID transferId = UUID.randomUUID();
        private final Minecraft client = Minecraft.getInstance();
        private final Object peer = client.getConnection();
        private final DownloadWindow window = new DownloadWindow();
        private final java.util.function.Consumer<com.nstut.simplyspeakers.network.AudioDownloadReceiptPacketC2S>
                boundReceipt = com.nstut.simplyspeakers.network.DownloadTransport.receiptSender(peer);

        private void afterWrite(long bytes) {
            if (boundReceipt != null) receipt(bytes);
            else client.execute(() -> receipt(bytes));
        }

        private void receipt(long bytes) {
            long credit = cancelled ? -1 : bytes;
            if (boundReceipt != null) {
                boundReceipt.accept(new com.nstut.simplyspeakers.network.AudioDownloadReceiptPacketC2S(credit, transferId));
                com.nstut.simplyspeakers.audio.DownloadTrace.receipt("receipt", transferId, credit);
                return;
            }
            if (client.getConnection() != peer) return;
            PacketRegistries.CHANNEL.sendToServer(new com.nstut.simplyspeakers.network.AudioDownloadReceiptPacketC2S(credit, transferId));
            com.nstut.simplyspeakers.audio.DownloadTrace.receipt("receipt", transferId, credit);
        }

        private volatile boolean cancelled;
        private volatile boolean busyRejected;
        private volatile long activity = System.nanoTime();
        private volatile long retiredAt;
        private int nextIndex;
        private long received;
        private volatile File publishedFile;
        private final java.util.concurrent.atomic.AtomicBoolean publishedReleased = new java.util.concurrent.atomic.AtomicBoolean();

        void releasePublished() {
            File file = publishedFile;
            if (file != null && publishedReleased.compareAndSet(false, true))
                ClientCacheManager.release(file);
        }

        public DownloadProcess(String audioId, String filename) throws IOException {
            cacheFile(audioId, filename); // Validate before constructing even a temporary path.
            this.audioId = audioId;
            this.filename = filename;
            this.partFile = new File(CACHE_DIR, audioId + "." + transferId + ".part");
        }

        public synchronized void addData(int index, byte[] data) throws IOException {
            if (cancelled || index != nextIndex || data.length == 0 || data.length > com.nstut.packetweave.api.OutboundTransfers.CHUNK_BYTES
                    || received + data.length > Config.MAX_FILE_SIZE) throw new IOException("Invalid audio chunk");
            if (dataStream == null) { Files.createDirectories(CACHE_DIR.toPath()); dataStream = new FileOutputStream(partFile); }
            dataStream.write(data);
            nextIndex++; received += data.length; activity = System.nanoTime();
        }

        public synchronized boolean cleanup() {
            try {
                if (dataStream != null) { dataStream.close(); dataStream = null; }
                Files.deleteIfExists(partFile.toPath());
                return true;
            } catch (IOException ignored) { return false; }
        }

        public synchronized void complete() throws IOException {
                if (cancelled || activeDownloads.get(audioId) != this)
                    throw new IOException("Audio download cancelled before publication");
                dataStream.flush();
                if (dataStream != null) dataStream.close();

                File cachedFile = cacheFile(audioId, filename);
                if (cancelled) throw new IOException("Audio download cancelled during final write");

                ClientCacheManager.publishCompleted(partFile, cachedFile);
                publishedFile = cachedFile;
                if (cancelled) {
                    releasePublished();
                    throw new IOException("Download invalidated after publication");
                }
                LiveDownloadClientProbe.downloaded(audioId, cachedFile.length());
                ClientCacheManager.enforceBudget(CACHE_DIR);

                client.execute(() -> {
                try {
                if (cancelled || Minecraft.getInstance().getConnection() != peer || !activeDownloads.remove(audioId, this)) return;
                busyRetryCounts.remove(audioId);
                List<PlayRequest> requests = pendingPlays.remove(audioId);
                if (requests != null && !requests.isEmpty()) {
                    Map<String, PlayRequest> requestsByNetwork = new LinkedHashMap<>();
                    for (PlayRequest req : requests) {
                        String currentNetworkKey = membership.getNetworkKey(req.pos);
                        if (req.networkKey != null && req.networkKey.equals(currentNetworkKey)
                                && playbackIntents.get(req.networkKey) == req.intent) {
                            requestsByNetwork.putIfAbsent(req.networkKey, req);
                        }
                    }

                    for (Map.Entry<String, PlayRequest> entry : requestsByNetwork.entrySet()) {
                        String netKey = entry.getKey();
                        PlayRequest req = entry.getValue();
                        req.intent.looping = ClientSpeakerRegistry.getLooping(netKey, req.intent.looping);
                        LiveDownloadClientProbe.playing(audioId, netKey);
                        playFromFile(netKey, req.pos, cachedFile.getAbsolutePath(), req.intent);
                    }
                }
                } finally {
                    releasePublished();
                    if (client.getConnection() == peer) drainDownloads();
                }
                });
        }
    }

    private static class PlayRequest {
        final BlockPos pos;
        final String networkKey;
        final PlaybackIntent intent;

        PlayRequest(BlockPos pos, String networkKey, PlaybackIntent intent) {
            this.pos = pos;
            this.networkKey = networkKey;
            this.intent = intent;
        }
    }
}
