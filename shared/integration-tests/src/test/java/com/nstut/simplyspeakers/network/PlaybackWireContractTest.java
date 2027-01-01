package com.nstut.simplyspeakers.network;

import com.nstut.packetweave.api.OutboundTransfers;
import com.nstut.simplyspeakers.audio.AudioDownloadStatus;
import com.nstut.simplyspeakers.audio.DirectionalAudio;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.io.TempDir;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

/** One wire contract compiled against each version's actual packet implementations. */
class PlaybackWireContractTest {
    private Object mediaField(Object packet, String name) throws Exception {
        var field = packet.getClass().getDeclaredField(name); field.setAccessible(true); return field.get(packet);
    }
    @Test void missingFileAfterAdmissionIsTerminal(@TempDir Path directory) throws Exception {
        Path track = Files.createFile(directory.resolve("removed.wav"));
        Files.delete(track);
        var id = UUID.randomUUID();
        var completion = new CompletableFuture<IOException>();
        var transfers = OutboundTransfers.shared();
        var peer = new Object();
        try {
            assertTrue(transfers.start(peer, id, track, 1024, Runnable::run,
                    (index, total, bytes) -> fail("Missing file emitted a chunk"), completion::complete));
            IOException failure = completion.get(5, TimeUnit.SECONDS);
            assertInstanceOf(NoSuchFileException.class, failure);
            var response = roundTrip(new SendAudioFilePacketS2C("removed", id,
                    AudioDownloadStatus.forFailure(failure), new byte[0], true));
            assertEquals(id, mediaField(response, "transferId"));
            assertEquals(SendAudioFilePacketS2C.UNAVAILABLE, mediaField(response, "index"));
        } finally {
            transfers.cancel(peer, id);
        }
    }

    @Test void onlyMissingFileFailuresSuppressRetries() {
        assertEquals(SendAudioFilePacketS2C.UNAVAILABLE,
                AudioDownloadStatus.forFailure(new IOException(new NoSuchFileException("gone.wav"))));
        assertEquals(SendAudioFilePacketS2C.UNAVAILABLE,
                AudioDownloadStatus.forFailure(new FileNotFoundException("gone.wav")));
        assertEquals(SendAudioFilePacketS2C.BUSY,
                AudioDownloadStatus.forFailure(new java.net.SocketTimeoutException("receipt timed out")));
        assertEquals(SendAudioFilePacketS2C.BUSY, AudioDownloadStatus.forFailure(new IOException("temporary")));
    }

    @Test void terminalDownloadDenialRoundTripsSeparatelyFromBusy() throws Exception {
        var id = java.util.UUID.randomUUID();
        var decoded = roundTrip(new SendAudioFilePacketS2C("track", id,
                SendAudioFilePacketS2C.UNAVAILABLE, new byte[0], true));
        assertEquals(id, mediaField(decoded, "transferId"));
        assertEquals(-2, mediaField(decoded, "index"));
        assertNotEquals(SendAudioFilePacketS2C.BUSY, mediaField(decoded, "index"));
    }

    @Test void acknowledgedDownloadsPreserveRequestIdentityAndRejectOversizedChunks() throws Exception {
        var request = java.util.UUID.randomUUID();
        byte[] bytes = new byte[com.nstut.packetweave.api.OutboundTransfers.CHUNK_BYTES];
        var decoded = roundTrip(new SendAudioFilePacketS2C("track", request, 7, bytes, false));
        assertEquals(request, mediaField(decoded, "transferId"));
        assertEquals(7, mediaField(decoded, "index"));
        assertArrayEquals(bytes, (byte[])mediaField(decoded, "data"));
        var rejected = roundTrip(new SendAudioFilePacketS2C("track", request, -1, new byte[0], true));
        assertEquals(-1, mediaField(rejected, "index"));
        assertThrows(java.lang.reflect.InvocationTargetException.class, () -> roundTrip(
                new SendAudioFilePacketS2C("track", request, 0, new byte[bytes.length+1], false)));
    }
    @Test void downloadRequestsAndReceiptsKeepTheirUniqueTransferIdentity() throws Exception {
        var id = java.util.UUID.randomUUID();
        assertEquals(id, mediaField(roundTrip(new RequestAudioFilePacketC2S("track", id)), "transferId"));
        var receipt = roundTrip(new AudioDownloadReceiptPacketC2S(4096, id));
        assertEquals(id, mediaField(receipt, "transferId"));
        assertEquals(4096L, mediaField(receipt, "committedBytes"));
    }
    @SuppressWarnings("unchecked")
    private <T> T roundTrip(T packet) throws Exception {
        FriendlyByteBuf buffer;
        Class<?> bufferType;
        try {
            bufferType = Class.forName("net.minecraft.network.RegistryFriendlyByteBuf");
            Class<?> access = Class.forName("net.minecraft.core.RegistryAccess");
            buffer = (FriendlyByteBuf) bufferType.getConstructor(io.netty.buffer.ByteBuf.class, access)
                    .newInstance(Unpooled.buffer(), access.getField("EMPTY").get(null));
        } catch (ClassNotFoundException legacy) {
            bufferType = FriendlyByteBuf.class; buffer = new FriendlyByteBuf(Unpooled.buffer());
        }
        try {
            Class<?> type = packet.getClass();
            T decoded;
            if (bufferType == FriendlyByteBuf.class) {
                if (packet instanceof StopAudioPacketS2C || packet instanceof PlayAudioPacketS2C || packet instanceof SpeakerStateUpdatePacketS2C
                        || packet instanceof PortableSpeakerPositionPacketS2C || packet instanceof OpenPortableSpeakerPacketS2C) {
                    type.getMethod("encode", type, bufferType).invoke(null, packet, buffer);
                } else { type.getMethod("encode", bufferType).invoke(packet, buffer); }
                decoded = (T) type.getConstructor(bufferType).newInstance(buffer);
            } else {
                type.getMethod("encode", bufferType, type).invoke(null, buffer, packet);
                decoded = (T) type.getMethod("decode", bufferType).invoke(null, buffer);
            }
            assertEquals(0, buffer.readableBytes(), "decoder must consume the full packet");
            return decoded;
        } finally { buffer.release(); }
    }

    @Test void emptyLibraryStillReportsIndependentImportCapabilities() throws Exception {
        for (int flags = 0; flags <= 3; flags++) {
            var decoded = roundTrip(new SendAudioListPacketS2C(java.util.Collections.emptyList(), flags));
            assertEquals((flags & 1) != 0, decoded.uploadsAllowed());
            assertEquals((flags & 2) != 0, decoded.linksAllowed());
        }
    }

    @Test void remoteLibraryImportRoundTripsItsBoundedFields() throws Exception {
        var source=new AddRemoteAudioPacketC2S(new BlockPos(2,3,4),"https://example.invalid/a.wav","Rain");
        var decoded=roundTrip(source);
        for(String name:List.of("pos","url","name")) {
            var field=source.getClass().getDeclaredField(name);field.setAccessible(true);
            assertEquals(field.get(source),field.get(decoded));
        }
        assertThrows(Exception.class,()->roundTrip(new AddRemoteAudioPacketC2S(BlockPos.ZERO,"x".repeat(257),"")));
        assertThrows(Exception.class,()->roundTrip(new AddRemoteAudioPacketC2S(BlockPos.ZERO,"https://example.invalid/a.wav","x".repeat(129))));
    }

    @Test void rangeExitAndImmediateStopRemainDistinctOnTheWire() throws Exception {
        assertTrue(roundTrip(new StopAudioPacketS2C(BlockPos.ZERO, true)).isRangeExit());
        assertFalse(roundTrip(new StopAudioPacketS2C(BlockPos.ZERO)).isRangeExit());
    }

    @Test void policySnapshotRoundTripsWithPlaybackWithoutDroppingViewerRights() throws Exception {
        var state=new com.nstut.simplyspeakers.SpeakerState();
        var owner=java.util.UUID.randomUUID();var friend=java.util.UUID.randomUUID();
        state.setOwnerUuid(owner);state.setAccessMode(com.nstut.simplyspeakers.SpeakerAccess.TRUSTED);state.trustPlayer(friend);
        var source=PlaylistSyncPacketS2C.fromState(BlockPos.ZERO,"minecraft:overworld/net_policy",state,0);
        var view=com.nstut.simplyspeakers.permissions.AccessViewSnapshot.capture(state,friend,false,true,java.util.UUID::toString);
        var field=PlaylistSyncPacketS2C.class.getDeclaredField("accessView");field.setAccessible(true);field.set(source,view);
        var decoded=roundTrip(source);assertEquals(view,decoded.getAccessView());
        assertTrue(decoded.getAccessView().canControl());assertFalse(decoded.getAccessView().canManage());
    }

    @Test void playPreservesDimensionIdentityOccurrenceFacingAndTransportOffset() throws Exception {
        var pos = new BlockPos(-123, 64, 567);
        var packet = new PlayAudioPacketS2C(pos, "station", "https://example.invalid/a.wav", "a.wav",
                12.25f, false, 32, 0.75f, 0.3f)
                .withOrigin(new BlockPos(44, -10, 77)).withPriority(8)
                .withRemoteIdentity("minecraft:the_nether/net_station", 17)
                .withExtras(new DirectionalAudio.Extras(0.8f, 120, 0.5f, (byte) 5));
        var decoded = roundTrip(packet);
        assertEquals(pos, decoded.getPos()); assertEquals(packet.getAudioId(), decoded.getAudioId());
        assertEquals(12.25f, decoded.getPlaybackPositionSeconds());
        assertEquals(32, decoded.getMaxRange()); assertEquals(0.75f, decoded.getMaxVolume());
        assertEquals(0.3f, decoded.getAudioDropoff()); assertEquals(packet.getExtras(), decoded.getExtras());
        assertEquals("minecraft:the_nether/net_station", decoded.getFullStateKey());
        assertEquals(17, decoded.getPlaybackGeneration());
        assertEquals(8, decoded.getPriority());
        assertEquals(new BlockPos(44, -10, 77), decoded.getOrigin());
    }

    @Test void portablePlayCarriesStableItemAndCarrierIdentityWithFractionalPose() throws Exception {
        var token = new BlockPos(178, -2048, -390);
        var snapshot = new com.nstut.simplyspeakers.portable.PortableEmitterSnapshot(
                java.util.UUID.randomUUID(), java.util.UUID.randomUUID(), "minecraft:overworld", 3.25, 68.75, -42.125, 137.5f);
        var packet = new PlayAudioPacketS2C(token, "station", "clip", "clip.wav", 1.5f, true, 32, .7f, .4f)
                .withPortableEmitter(snapshot).withPriority(-1);
        var decoded = roundTrip(packet);
        assertEquals(-1, decoded.getPriority());
        assertEquals(token, decoded.getPos());
        assertEquals(snapshot, decoded.getPortableEmitter());
        assertEquals(1.5f, decoded.getPlaybackPositionSeconds());
        assertTrue(decoded.isLooping());
    }

    @Test void portableMovementWirePreservesIdentityAndNeverUsesRoundedCarrierBlockPosition() throws Exception {
        var token = new BlockPos(178, -2048, -390);
        var snapshot = new com.nstut.simplyspeakers.portable.PortableEmitterSnapshot(
                java.util.UUID.randomUUID(), java.util.UUID.randomUUID(), "minecraft:the_nether", -88.125, 125.875, 43.625, -70.5f);
        var decoded = roundTrip(new PortableSpeakerPositionPacketS2C(token, snapshot));
        assertEquals(token, decoded.getPos());
        assertEquals(snapshot, decoded.getSnapshot());
    }

    @Test void portableOpenWireBindsTheScreenToItsExactItemAndDimension() throws Exception {
        var token = new BlockPos(99, -2048, 1); var id = java.util.UUID.randomUUID();
        var key = "test:" + "d".repeat(240) + "/net_" + "n".repeat(128);
        var decoded = roundTrip(new OpenPortableSpeakerPacketS2C(token, id, "", key));
        assertEquals(token, decoded.getPos()); assertEquals(id, decoded.getIdentity());
        assertEquals("", decoded.getSpeakerId()); assertEquals(key, decoded.getFullStateKey());
    }

    @Test void malformedPortableWirePosesAreRejectedBeforeReachingClientAudio() {
        var buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            buffer.writeUUID(java.util.UUID.randomUUID()); buffer.writeUUID(java.util.UUID.randomUUID());
            buffer.writeUtf("minecraft:overworld"); buffer.writeDouble(Double.NaN);
            buffer.writeDouble(64); buffer.writeDouble(0); buffer.writeFloat(0);
            assertThrows(IllegalArgumentException.class, () -> PortableEmitterCodec.read(buffer));
            buffer.clear(); buffer.writeUUID(java.util.UUID.randomUUID());
            assertThrows(IndexOutOfBoundsException.class, () -> PortableEmitterCodec.read(buffer));
        } finally { buffer.release(); }
    }

    @Test void longSavedNetworkNamesKeepTheirExactIdentityOnLocalPlaybackAndPlaylistSync() throws Exception {
        String link = "l".repeat(1024);
        String key = "minecraft:overworld/net_" + link;
        var play = roundTrip(new PlayAudioPacketS2C(BlockPos.ZERO, link, "local", "local.wav", 0, false, 16, 1, 1)
                .withRemoteIdentity(key, 2));
        assertEquals(key, play.getFullStateKey());
        var playlist = roundTrip(new PlaylistSyncPacketS2C(BlockPos.ZERO, key, List.of(), List.of(), -1, false, 0, -1, false));
        assertEquals(key, playlist.getFullStateKey());
    }

    @Test void ordinaryBlockPlaybackDoesNotAcquirePortableIdentity() throws Exception {
        var decoded = roundTrip(new PlayAudioPacketS2C(BlockPos.ZERO, "station", "clip", "clip.wav", 0, false, 16, 1, 1));
        assertNull(decoded.getPortableEmitter());
    }

    @Test void emptyPlaylistIsARealWireSnapshotWithPausedAndPlayingIndex() throws Exception {
        var decoded = roundTrip(new PlaylistSyncPacketS2C(new BlockPos(1, 2, 3),
                "minecraft:overworld/net_station", List.of(), List.of(), -1, true, 2, -1, true));
        assertEquals("minecraft:overworld/net_station", decoded.getFullStateKey());
        assertTrue(decoded.getAudioIds().isEmpty());
    }

    @Test void playerSnapshotCarriesTemporaryQueueAndCurrentPlayback() throws Exception {
        var state = new com.nstut.simplyspeakers.SpeakerState("a", "A.wav", false, false, -1);
        state.getPlaylist().add("a", "A.wav"); state.getPlaylist().add("b", "B.wav");
        state.getPlaylist().playFromStart(); state.getPlaylist().queueLast("x");
        state.startPlaybackAt(100, 15); state.pauseAt(140);
        var packet = PlaylistSyncPacketS2C.fromState(new BlockPos(1,2,3), "minecraft:overworld/net_station", state, 160);
        var decoded = roundTrip(packet);
        assertEquals(packet.getPlayerView(), decoded.getPlayerView());
        assertEquals(List.of("x"), decoded.getPlayerView().queue());
        assertEquals(List.of(1), decoded.getPlayerView().upcoming());
        assertEquals(17, decoded.getPlayerView().positionSeconds());
        assertTrue(decoded.isPaused());
        assertTrue(decoded.getPlayerView().playing());
    }

    @Test void namedCatalogAndPlayingSourceSurviveTheActualVersionWireCodec() throws Exception {
        var state=new com.nstut.simplyspeakers.SpeakerState();state.getPlaylist().add("a","A.wav");String id=state.createSavedPlaylist("Evening");state.findSavedPlaylist(id).getPlaylist().add("b","B.wav");state.activateSavedPlaylist(id);
        var decoded=roundTrip(PlaylistSyncPacketS2C.fromState(BlockPos.ZERO,"network",state,0));
        assertEquals(id,decoded.getLibrary().activeId());assertEquals(2,decoded.getLibrary().entries().size());assertEquals(List.of("b"),decoded.getAudioIds());assertEquals(List.of("a"),decoded.getLibrary().find("default").audioIds());
    }
    @Test void playlistMutationsCarryAnExplicitTargetThroughTheActualVersionWireCodec() throws Exception {
        var decoded=roundTrip(new PlaylistControlPacketC2S(BlockPos.ZERO,PlaylistControlPacketC2S.OP_RENAME_PLAYLIST,-1,false,"","New name","target-list"));
        assertEquals("target-list",decoded.getPlaylistId());
    }

    @Test void recipientCatalogNeverLeaksAnotherPlayersListAndEmptyCatalogKeepsSpeakerPlayback()throws Exception {
        var registry=com.nstut.simplyspeakers.speakers.ServerSpeakerRegistry.class;
        com.nstut.simplyspeakers.speakers.ServerSpeakerRegistry.resetForWorld();
        try {
            var owner=java.util.UUID.randomUUID();var other=java.util.UUID.randomUUID();
            var catalog=com.nstut.simplyspeakers.playlist.PlayerPlaylistStore.library(owner);String id=catalog.createSavedPlaylist("Private clips");
            catalog.findSavedPlaylist(id).getPlaylist().add("a","A.wav");
            var state=new com.nstut.simplyspeakers.SpeakerState();state.usePlayerPlaylist(owner,id,catalog.findSavedPlaylist(id).getPlaylist());state.getPlaylist().queueLast("queued");
            com.nstut.simplyspeakers.speakers.ServerSpeakerRegistry.updateSpeakerStateByFullKey("minecraft:overworld/personal",state);
            var packet=PlaylistSyncPacketS2C.fromState(BlockPos.ZERO,"minecraft:overworld/personal",state,0);
            var personal=roundTrip(packet.forPlayer(owner));assertEquals("Private clips",personal.getLibrary().find(id).name());
            var visitor=roundTrip(packet.forPlayer(other));assertTrue(visitor.getLibrary().entries().isEmpty());assertEquals("",visitor.getLibrary().activeId());
            assertEquals(List.of("a"),visitor.getAudioIds());assertEquals(List.of("queued"),visitor.getPlayerView().queue());
            assertEquals(1,packet.forPlayer(owner).getLibrary().entries().size(),"Personalizing must not mutate the shared snapshot");
        } finally { com.nstut.simplyspeakers.speakers.ServerSpeakerRegistry.resetForWorld(); }
    }

    @Test void maximumPersonalLibraryAndIndependentRuntimeQueueUseSeparateBoundedPayloads()throws Exception {
        com.nstut.simplyspeakers.speakers.ServerSpeakerRegistry.resetForWorld();
        try {
            var owner=java.util.UUID.randomUUID();var catalog=com.nstut.simplyspeakers.playlist.PlayerPlaylistStore.library(owner);String text="\u4e00".repeat(256);
            for(int n=0;n<2;n++){String id=catalog.createSavedPlaylist("List "+n);for(int i=0;i<256;i++)catalog.findSavedPlaylist(id).getPlaylist().add(text,text);}
            var state=new com.nstut.simplyspeakers.SpeakerState();for(int i=0;i<256;i++){state.getPlaylist().add(text,text);state.getPlaylist().queueLast(text);}
            com.nstut.simplyspeakers.speakers.ServerSpeakerRegistry.updateSpeakerStateByFullKey("minecraft:overworld/large",state);
            var split=PlaylistSyncPacketS2C.fromState(BlockPos.ZERO,"minecraft:overworld/large",state,0).splitForPlayer(owner);
            assertTrue(split.get(0).isCatalogOnly());assertEquals(2,roundTrip(split.get(0)).getLibrary().entries().size());
            var runtime=roundTrip(split.get(1));assertFalse(runtime.hasLibrary());assertEquals(256,runtime.getAudioIds().size());assertEquals(256,runtime.getPlayerView().queue().size());
            assertTrue(split.get(0).getLibrary().encode().length+2000<1_048_576);
            assertTrue(256*2*256*3+runtime.getPlayerView().encode().length+2000<1_048_576);
        }finally{com.nstut.simplyspeakers.speakers.ServerSpeakerRegistry.resetForWorld();}
    }
    @Test void authoritativeSettingsSurviveTheStatePacketWire() throws Exception {
        var server=new com.nstut.simplyspeakers.SpeakerState();server.setNetworkName("Hall");
        server.setMaxVolume(.7f);server.setControllerVolume(0f);server.setMaxRange(32);server.setDirectionality(.8f);
        server.setConeAngleDegrees(120);server.setRearAttenuation(.2f);server.setAudioDropoff(.4f);
        var packet=new SpeakerStateUpdatePacketS2C(BlockPos.ZERO,"station","update","","",-1,false,"minecraft:overworld/net_station").withSettings(server);
        var decoded=roundTrip(packet);var client=new com.nstut.simplyspeakers.SpeakerState();decoded.getSettings().apply(client);
        assertEquals("Hall",client.getNetworkName());assertEquals(.7f,client.getConfiguredMaxVolume());
        assertEquals(0f,client.getMaxVolume());assertEquals(32,client.getMaxRange());assertEquals(.8f,client.getDirectionality());
        assertEquals(120,client.getConeAngleDegrees());assertEquals(.2f,client.getRearAttenuation());assertEquals(.4f,client.getAudioDropoff());
    }
}
