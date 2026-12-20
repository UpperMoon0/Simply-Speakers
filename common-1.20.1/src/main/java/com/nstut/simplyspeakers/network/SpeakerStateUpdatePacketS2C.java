package com.nstut.simplyspeakers.network;

import com.nstut.simplyspeakers.SpeakerLink;
import com.nstut.simplyspeakers.SpeakerLink;
import com.nstut.simplyspeakers.SpeakerState;
import com.nstut.simplyspeakers.blocks.entities.SpeakerBlockEntity;
import com.nstut.simplyspeakers.client.ClientAudioPlayer;
import com.nstut.simplyspeakers.client.ClientSpeakerRegistry;
import com.nstut.simplyspeakers.client.screens.SpeakerScreen;
import dev.architectury.networking.NetworkManager;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;

import java.util.function.Supplier;

/**
 * Packet sent from server to client to update speaker state information.
 * This is used to notify clients about changes to speaker networks and standalone speakers.
 */
public class SpeakerStateUpdatePacketS2C {
    private final BlockPos blockPos;
    private final boolean hasBlockPos;
    private final String speakerId;
    private final String action; // "play", "pause", "stop", "update"
    private final String audioId;
    private final String audioFilename;
    private final long playbackStartTick;
    private final boolean isLooping;
    /** Dimension-qualified registry key of the authoritative state; may be empty. */
    private final String fullStateKey;
    private com.nstut.simplyspeakers.SpeakerSettingsSnapshot settings;
    public SpeakerStateUpdatePacketS2C withSettings(SpeakerState state) {
        settings=com.nstut.simplyspeakers.SpeakerSettingsSnapshot.capture(state);return this;
    }
    public com.nstut.simplyspeakers.SpeakerSettingsSnapshot getSettings() { return settings; }


    public SpeakerStateUpdatePacketS2C(BlockPos blockPos, String speakerId, String action, String audioId, String audioFilename, long playbackStartTick, boolean isLooping) {
        this(blockPos, speakerId, action, audioId, audioFilename, playbackStartTick, isLooping, "");
    }

    public SpeakerStateUpdatePacketS2C(BlockPos blockPos, String speakerId, String action, String audioId, String audioFilename, long playbackStartTick, boolean isLooping, String fullStateKey) {
        this(blockPos != null ? blockPos : BlockPos.ZERO, blockPos != null, speakerId, action, audioId, audioFilename, playbackStartTick, isLooping, fullStateKey);
    }

    private SpeakerStateUpdatePacketS2C(BlockPos blockPos, boolean hasBlockPos, String speakerId, String action, String audioId, String audioFilename, long playbackStartTick, boolean isLooping, String fullStateKey) {
        this.blockPos = blockPos;
        this.hasBlockPos = hasBlockPos;
        this.speakerId = speakerId != null ? speakerId : "";
        this.action = action != null ? action : "update";
        this.audioId = audioId != null ? audioId : "";
        this.audioFilename = audioFilename != null ? audioFilename : "";
        this.playbackStartTick = playbackStartTick;
        this.isLooping = isLooping;
        this.fullStateKey = fullStateKey != null ? fullStateKey : "";
    }

    public SpeakerStateUpdatePacketS2C(String speakerId, String action, String audioId, String audioFilename, long playbackStartTick, boolean isLooping) {
        this(BlockPos.ZERO, false, speakerId, action, audioId, audioFilename, playbackStartTick, isLooping, "");
    }

    public SpeakerStateUpdatePacketS2C(FriendlyByteBuf buf) {
        this.blockPos = buf.readBlockPos();
        this.hasBlockPos = buf.readBoolean();
        this.speakerId = buf.readUtf();
        this.action = buf.readUtf();
        this.audioId = buf.readUtf();
        this.audioFilename = buf.readUtf();
        this.playbackStartTick = buf.readLong();
        this.isLooping = buf.readBoolean();
        this.fullStateKey = buf.readUtf(SpeakerLink.SAVED_KEY_LIMIT);
        if(buf.readBoolean())settings=com.nstut.simplyspeakers.SpeakerSettingsSnapshot.decode(
            buf.readByteArray(com.nstut.simplyspeakers.SpeakerSettingsSnapshot.MAX_BYTES));
    }

    public static void encode(SpeakerStateUpdatePacketS2C pkt, FriendlyByteBuf buf) {
        buf.writeBlockPos(pkt.blockPos);
        buf.writeBoolean(pkt.hasBlockPos);
        buf.writeUtf(pkt.speakerId);
        buf.writeUtf(pkt.action);
        buf.writeUtf(pkt.audioId);
        buf.writeUtf(pkt.audioFilename);
        buf.writeLong(pkt.playbackStartTick);
        buf.writeBoolean(pkt.isLooping);
        buf.writeUtf(pkt.fullStateKey, SpeakerLink.SAVED_KEY_LIMIT);
        buf.writeBoolean(pkt.settings!=null);if(pkt.settings!=null)buf.writeByteArray(pkt.settings.encode());
    }

    public static void handle(SpeakerStateUpdatePacketS2C pkt, Supplier<NetworkManager.PacketContext> ctxSupplier) {
        NetworkManager.PacketContext context = ctxSupplier.get();
        context.queue(() -> {
            if (Minecraft.getInstance().level != null && Minecraft.getInstance().level.isClientSide) {
                handleSpeakerStateUpdate(pkt);
            }
        });
    }

    private static void handleSpeakerStateUpdate(SpeakerStateUpdatePacketS2C pkt) {
        boolean linked = SpeakerLink.isLinkableId(pkt.speakerId);
        String audioKey = linked ? "net_" + pkt.speakerId.trim() : "pos_" + pkt.blockPos.asLong();
        ClientAudioPlayer.setLooping(audioKey, pkt.isLooping);
        ClientSpeakerRegistry.setLooping(audioKey, pkt.isLooping);

        if (linked) {
            String linkKey = "net_" + pkt.speakerId.trim();
            SpeakerState state = ClientSpeakerRegistry.getOrCreateState(linkKey);
            if(pkt.settings!=null)pkt.settings.apply(state);
            state.setAudioId(pkt.audioId);
            state.setAudioFilename(pkt.audioFilename);
            state.setPlaybackStartTick(pkt.playbackStartTick);
            // Repeat preference arrives through PlaylistSync; this flag is decoder state only.

            if ("play".equals(pkt.action)) {
                state.setPlaying(true);
                state.setPaused(false);
            } else if ("pause".equals(pkt.action)) {
                state.setPlaying(true);
                state.setPaused(true);
                ClientAudioPlayer.stopNetwork(linkKey);
            } else if ("stop".equals(pkt.action)) {
                state.setPlaying(false);
                state.setPaused(false);
                state.setPlaybackStartTick(-1);
                ClientAudioPlayer.stopNetwork(linkKey);
            }
            ClientSpeakerRegistry.updateState(linkKey, state);
        } else if (pkt.hasBlockPos && Minecraft.getInstance().level != null) {
            if ("stop".equals(pkt.action) || "pause".equals(pkt.action)) ClientAudioPlayer.stop(pkt.blockPos);
            String stateKey = "";
            if (!pkt.fullStateKey.isEmpty()) {
                String prefix = Minecraft.getInstance().level.dimension().location().toString() + "/";
                if (pkt.fullStateKey.startsWith(prefix)) stateKey = pkt.fullStateKey.substring(prefix.length());
            }
            if (stateKey.isEmpty() && !com.nstut.simplyspeakers.client.ClientPortableSpeakers.isPortableToken(pkt.blockPos)) {
                var be = Minecraft.getInstance().level.getBlockEntity(pkt.blockPos);
                if (be instanceof SpeakerBlockEntity speakerBE) stateKey = speakerBE.getStateKey();
            }
            if (!stateKey.isEmpty()) {
                SpeakerState state = ClientSpeakerRegistry.getOrCreateState(stateKey);
                if (pkt.settings != null) pkt.settings.apply(state);
                state.setAudioId(pkt.audioId);
                state.setAudioFilename(pkt.audioFilename);
                state.setPlaybackStartTick(pkt.playbackStartTick);
                if ("play".equals(pkt.action)) {
                    state.setPlaying(true);
                    state.setPaused(false);
                } else if ("pause".equals(pkt.action)) {
                    state.setPlaying(true);
                    state.setPaused(true);
                } else if ("stop".equals(pkt.action)) {
                    state.setPlaying(false);
                    state.setPaused(false);
                    state.setPlaybackStartTick(-1);
                }
                ClientSpeakerRegistry.updateState(stateKey, state);
            }
        }

        if (Minecraft.getInstance().screen instanceof SpeakerScreen screen) {
            // Match by full state key first so network-wide broadcasts (which may carry a
            // physical position of any linked speaker, or none) still reach the open GUI.
            boolean matchesScreen = (pkt.hasBlockPos && pkt.blockPos.equals(screen.getBlockEntityPos()))
                    || (!pkt.fullStateKey.isEmpty() && pkt.fullStateKey.equals(screen.getFullStateKey()))
                    || (linked && pkt.speakerId.trim().equals(screen.getSpeakerId().trim()));
            if (matchesScreen) {
                screen.refreshFromState(pkt);
            }
        }
    }

    public BlockPos getBlockPos() {
        return blockPos;
    }

    public boolean hasBlockPos() {
        return hasBlockPos;
    }

    public String getFullStateKey() {
        return fullStateKey;
    }

    public String getSpeakerId() {
        return speakerId;
    }

    public String getAction() {
        return action;
    }

    public String getAudioId() {
        return audioId;
    }

    public String getAudioFilename() {
        return audioFilename;
    }

    public long getPlaybackStartTick() {
        return playbackStartTick;
    }

    public boolean isLooping() {
        return isLooping;
    }
}
