package com.nstut.simplyspeakers.portable;

import com.nstut.simplyspeakers.SpeakerState;
import com.nstut.simplyspeakers.network.SpeakerPacketSecurity;
import com.nstut.simplyspeakers.speakers.ServerPlaybackManager;
import com.nstut.simplyspeakers.speakers.ServerSpeakerRegistry;
import net.minecraft.SharedConstants;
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
        var token = MountedSpeakers.update(level, null, train, actor, "", center, 45);
        assertTrue(MountedSpeakers.isMounted(token));
        assertEquals(center, PortableSpeakerManager.emitterPosition(level, token));
        assertEquals(12, state.getPlaybackPositionSeconds(0));
        assertTrue(state.isPlaying());
        assertEquals(token, MountedSpeakers.update(level, token, train, actor, "", center.add(2, 0, 0), 90));
        assertEquals(34.25, PortableSpeakerManager.snapshot(level, token).x());
        assertNull(MountedSpeakers.update(level, token, UUID.randomUUID(), actor, "", center, 45));
        MountedSpeakers.remove(token);
        assertNull(PortableSpeakerManager.snapshot(level, token));
        assertTrue(ServerSpeakerRegistry.getSpeakerPositions(level, key).isEmpty());
        assertSame(state, ServerSpeakerRegistry.getSpeakerState(level, key));
    }

    @Test void onlyNearbyPermittedPlayersCanUseLiveCarriageAndTokensExpire() {
        assertNull(MountedSpeakers.update(level, null, train, actor, "station", center, 0));
        ServerSpeakerRegistry.updateSpeakerState(level, "net_station", new SpeakerState());
        var token = MountedSpeakers.update(level, null, train, actor, "station", center, 0);
        var player = mock(ServerPlayer.class);
        when(player.level()).thenReturn(level);
        when(player.isAlive()).thenReturn(true);
        when(player.distanceToSqr(center)).thenReturn(4d);
        assertFalse(SpeakerPacketSecurity.canModify(player, token));
        when(level.mayInteract(player, BlockPos.containing(center))).thenReturn(true);
        assertTrue(SpeakerPacketSecurity.canModify(player, token));
        assertFalse(SpeakerPacketSecurity.canRelinkSpeaker(player, token, "other"));
        when(player.distanceToSqr(center)).thenReturn(65d);
        assertFalse(SpeakerPacketSecurity.canModify(player, token));
        MountedSpeakers.expire(3);
        assertNull(PortableSpeakerManager.snapshot(level, token));
    }
}
