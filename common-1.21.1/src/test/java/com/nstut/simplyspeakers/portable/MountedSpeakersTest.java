package com.nstut.simplyspeakers.portable;

import com.nstut.simplyspeakers.SpeakerState;
import com.nstut.simplyspeakers.blocks.entities.ControllerCoordinator;
import com.nstut.simplyspeakers.blocks.entities.ProxySpeakerBlockEntity;
import com.nstut.simplyspeakers.blocks.entities.RedstoneControllerBlockEntity;
import com.nstut.simplyspeakers.control.ControllerAction;
import com.nstut.simplyspeakers.network.OpenPortableSpeakerPacketS2C;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.core.RegistryAccess;
import io.netty.buffer.Unpooled;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import com.nstut.simplyspeakers.network.SpeakerPacketSecurity;
import com.nstut.simplyspeakers.speakers.ServerPlaybackManager;
import com.nstut.simplyspeakers.speakers.ServerSpeakerRegistry;
import net.minecraft.SharedConstants;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.*;
import java.util.List;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class MountedSpeakersTest {
    private final UUID actor = UUID.randomUUID(), train = UUID.randomUUID();
    private final Vec3 center = new Vec3(32.25, 64, 16.75);
    private final CompoundTag data = new CompoundTag();
    private ServerLevel level;
    private MinecraftServer server;

    @BeforeAll static void bootstrap() { SharedConstants.tryDetectVersion(); Bootstrap.bootStrap(); }

    @BeforeEach void setup() {
        reset();
        server = mock(MinecraftServer.class);
        level = mock(ServerLevel.class);
        PlayerList players = mock(PlayerList.class);
        when(level.getServer()).thenReturn(server);
        when(level.dimension()).thenReturn(Level.OVERWORLD);
        when(server.getAllLevels()).thenReturn(List.of(level));
        when(server.getPlayerList()).thenReturn(players);
        when(players.getPlayers()).thenReturn(List.of());
        PortableSpeakerManager.setEndpointFactoryForTests((id, pos, link) -> {
            BlockEntityType<?> type = mock(BlockEntityType.class);
            when(type.isValid(any())).thenReturn(true);
            return new PortableSpeakerEndpoint(id, pos, link, type, Blocks.IRON_BLOCK.defaultBlockState());
        });
    }

    @AfterEach void reset() {
        ServerSpeakerRegistry.resetForWorld();
        ServerPlaybackManager.resetForWorld();
    }

    @Test void standaloneKeepsPlayingAndDisassemblyKeepsStateWithoutLeavingPhantomAudio() {
        String key = "internal_" + actor;
        var original = new BlockPos(4, 64, 5);
        var state = new SpeakerState();
        state.setAudioId("track");
        state.startPlaybackAt(0, 12);
        ServerSpeakerRegistry.updateSpeakerState(level, key, state);
        state = ServerSpeakerRegistry.getSpeakerState(level, key);
        ServerSpeakerRegistry.registerSpeaker(level, original, key);
        ServerSpeakerRegistry.unregisterSpeaker(level, original);
        var token = MountedSpeakers.update(level, null, train, actor, data, center, 45);
        assertTrue(MountedSpeakers.isMounted(token));
        assertEquals(center, PortableSpeakerManager.emitterPosition(level, token));
        assertEquals(12, state.getPlaybackPositionSeconds(0));
        assertTrue(state.isPlaying());
        assertEquals(token, MountedSpeakers.update(level, token, train, actor, data, center.add(2, 0, 0), 90));
        assertEquals(34.25, PortableSpeakerManager.snapshot(level, token).x());
        assertNull(MountedSpeakers.update(level, token, UUID.randomUUID(), actor, data, center, 45));
        MountedSpeakers.remove(token);
        assertNull(PortableSpeakerManager.snapshot(level, token));
        assertTrue(ServerSpeakerRegistry.getSpeakerPositions(level, key).isEmpty());
        assertSame(state, ServerSpeakerRegistry.getSpeakerState(level, key));
    }

    @Test void onlyNearbyPermittedPlayersCanUseLiveCarriageAndTokensExpire() {
        data.putString("SpeakerID", "station");
        for (int tick = 0; tick < 10; tick++)
            assertNull(MountedSpeakers.update(level, null, train, actor, data, center, 0));
        ServerSpeakerRegistry.updateSpeakerState(level, "net_station", new SpeakerState());
        var token = MountedSpeakers.update(level, null, train, actor, data, center, 0);
        assertEquals(-1, token.getX(), "Retries must not consume session tokens");
        var player = mock(ServerPlayer.class);
        when(player.level()).thenReturn(level);
        when(player.isAlive()).thenReturn(true);
        when(player.distanceToSqr(center)).thenReturn(4d);
        assertFalse(SpeakerPacketSecurity.canModify(player, token));
        when(level.mayInteract(player, BlockPos.containing(center))).thenReturn(true);
        assertTrue(SpeakerPacketSecurity.canModify(player, token));
        when(player.getUUID()).thenReturn(UUID.randomUUID());
        var destination = new SpeakerState();
        destination.setOwnerUuid(UUID.randomUUID());
        ServerSpeakerRegistry.updateSpeakerState(level, "net_other", destination);
        assertFalse(SpeakerPacketSecurity.canRelinkSpeaker(player, token, "other"));
        assertTrue(SpeakerPacketSecurity.canRelinkSpeaker(player, token, "mine"));
        var endpoint = PortableSpeakerManager.resolve(player, token);
        endpoint.setSpeakerId("mine");
        assertEquals("mine", data.getString("SpeakerID"));
        assertEquals("net_mine", endpoint.getStateKey());
        assertTrue(ServerSpeakerRegistry.getSpeakerPositions(level, "net_station").isEmpty());
        endpoint.setSpeakerId("");
        assertEquals("", data.getString("SpeakerID"));
        assertEquals("internal_" + actor, endpoint.getStateKey());
        when(player.distanceToSqr(center)).thenReturn(65d);
        assertFalse(SpeakerPacketSecurity.canModify(player, token));
        MountedSpeakers.expire(3);
        assertNull(PortableSpeakerManager.snapshot(level, token));
    }

    private <T extends BlockEntity> T endpoint(Class<T> type, int id) throws Exception {
        var ctor = type.getDeclaredConstructor(BlockEntityType.class, BlockPos.class, BlockState.class);
        ctor.setAccessible(true);
        var valid = mock(BlockEntityType.class);
        when(valid.isValid(any())).thenReturn(true);
        var result = ctor.newInstance(valid, new BlockPos(-id, PortableSpeakerManager.TOKEN_Y, 0),
                Blocks.IRON_BLOCK.defaultBlockState());
        result.setLevel(level);
        return result;
    }

    @Test void movingControllerDrivesCarriageProxyAndWritesAssemblyCoordinatesBackToCreate() throws Exception {
        var player = mock(ServerPlayer.class);
        when(player.level()).thenReturn(level);
        when(player.isAlive()).thenReturn(true);
        when(player.getUUID()).thenReturn(UUID.randomUUID());
        when(level.mayInteract(player, BlockPos.containing(center))).thenReturn(true);
        var proxy = endpoint(ProxySpeakerBlockEntity.class, 7);
        var controller = endpoint(RedstoneControllerBlockEntity.class, 8);
        var origin = new BlockPos(100, 64, 100);
        var controls = new CompoundTag();
        ServerSpeakerRegistry.updateSpeakerState(level, "net_train", new SpeakerState());
        MountedSpeakers.publish(level, proxy, train, actor, data, center, 45, origin, 0, true);
        MountedSpeakers.publish(level, controller, train, actor, controls, center, 45, origin.above(), 0, true);
        assertSame(proxy, SpeakerPacketSecurity.resolveTarget(player, proxy.getBlockPos()));
        assertTrue(SpeakerPacketSecurity.canRelinkSpeaker(player, proxy.getBlockPos(), "train"));
        proxy.setSpeakerId("train");
        proxy.setMaxVolume(.75f);
        assertEquals("train", data.getString("SpeakerID"));
        assertTrue(controller.configure(player, "train", true, origin, ControllerAction.ENABLED, "", false, 1));
        assertEquals(origin.getX(), controls.getInt("TargetX"));
        assertEquals("train", controls.getString("Network"));
        ControllerCoordinator.flush(server);
        assertFalse(proxy.isProxyPlaying());
        controller.observeSignal(15);
        ControllerCoordinator.flush(server);
        assertTrue(proxy.isProxyPlaying());
        assertEquals(15, controls.getInt("Signal"));
        when(player.distanceToSqr(center)).thenReturn(100d);
        assertFalse(controller.canConfigure(player));
        assertFalse(SpeakerPacketSecurity.canModify(player, proxy.getBlockPos()));
        verify(level, never()).getBlockEntity(proxy.getBlockPos());
        verify(level, never()).getBestNeighborSignal(controller.getBlockPos());
        MountedSpeakers.remove(controller.getBlockPos());
        MountedSpeakers.remove(proxy.getBlockPos());
        ControllerCoordinator.flush(server);
        assertNull(MountedSpeakers.lookup(level, proxy.getBlockPos()));
        assertNull(MountedSpeakers.snapshot(level, controller.getBlockPos()));
    }

    @Test void longLegacyNamesSurviveMountedScreenPacketsWithoutTruncation() {
        String prefix = "x".repeat(32766);
        for (String link : List.of(prefix + "A", prefix + "B")) {
            var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
            try {
                String key = "minecraft:overworld/net_" + link;
                var packet = new OpenPortableSpeakerPacketS2C(new BlockPos(-1, -2048, 0), actor, link, key);
                OpenPortableSpeakerPacketS2C.encode(buffer, packet);
                var decoded = OpenPortableSpeakerPacketS2C.decode(buffer);
                assertEquals(link, decoded.getSpeakerId());
                assertEquals(key, decoded.getFullStateKey());
            } finally { buffer.release(); }
        }
    }

    @Test void mountedScreenWireCarriesTypeAndSettings() {
        data.putString("Network", "music");
        for (int kind : new int[]{OpenPortableSpeakerPacketS2C.PROXY, OpenPortableSpeakerPacketS2C.CONTROLLER}) {
            var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
            try {
                var token = new BlockPos(-3, PortableSpeakerManager.TOKEN_Y, 0);
                var packet = new OpenPortableSpeakerPacketS2C(token, actor, "", "minecraft:overworld", kind, data);
                OpenPortableSpeakerPacketS2C.encode(buffer, packet);
                var decoded = OpenPortableSpeakerPacketS2C.decode(buffer);
                assertEquals(kind, decoded.getKind());
                assertEquals(token, decoded.getPos());
                assertEquals(data, decoded.getData());
                assertEquals(0, buffer.readableBytes());
            } finally { buffer.release(); }
        }
    }

    @Test void createRemovalAfterBlockEntityDisappearsClearsStationaryProxy() {
        var pos = new BlockPos(5, 64, 7);
        ServerSpeakerRegistry.registerProxySpeaker(level, pos, "station");
        var block = mock(com.nstut.simplyspeakers.blocks.ProxySpeakerBlock.class, CALLS_REAL_METHODS);
        block.onRemove(Blocks.IRON_BLOCK.defaultBlockState(), level, pos, Blocks.AIR.defaultBlockState(), true);
        assertTrue(ServerSpeakerRegistry.getProxySpeakerPositions(level, "station").isEmpty());
    }

    @Test void portalDetachesDimensionScopedLinksAndPreservesStandalonePlayback() {
        var source = new SpeakerState();
        source.setOwnerUuid(actor);
        source.setAudioId("original");
        source.startPlaybackAt(0, 9);
        ServerSpeakerRegistry.updateSpeakerState(level, "net_music", source);
        data.putString("SpeakerID", "music");
        var token = MountedSpeakers.update(level, null, train, actor, data, center, 0);
        var destination = mock(ServerLevel.class);
        when(destination.dimension()).thenReturn(Level.NETHER);
        when(destination.getServer()).thenReturn(server);
        when(server.getAllLevels()).thenReturn(List.of(level, destination));
        var other = new SpeakerState();
        other.setAudioId("unrelated");
        ServerSpeakerRegistry.updateSpeakerState(destination, "net_music", other);
        var moved = MountedSpeakers.update(destination, token, train, actor, data, center, 0);
        assertNotNull(moved);
        assertNotEquals(token, moved);
        assertNull(MountedSpeakers.snapshot(level, token));
        assertEquals("", data.getString("SpeakerID"));
        var standalone = ServerSpeakerRegistry.getSpeakerState(destination, "internal_" + actor);
        assertEquals(actor, standalone.getOwnerUuid());
        assertEquals(9, standalone.getPlaybackPositionSeconds(0));
        assertEquals("original", standalone.getAudioId());
        assertEquals("unrelated", ServerSpeakerRegistry.getSpeakerState(destination, "net_music").getAudioId());
        for (var kind : List.of(MountedSpeakers.Kind.PROXY, MountedSpeakers.Kind.CONTROLLER)) {
            var saved = new CompoundTag();
            saved.putString(MountedSpeakers.DIMENSION, "minecraft:overworld");
            saved.putString("Network", "music");
            saved.putString("SpeakerID", "music");
            MountedSpeakers.prepareDimension(destination, saved, kind, actor);
            assertFalse(saved.contains("SpeakerID"));
            if (kind == MountedSpeakers.Kind.CONTROLLER) assertFalse(saved.contains("Network"));
        }
    }
}
