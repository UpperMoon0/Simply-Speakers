package com.nstut.simplyspeakers.speakers;

import com.nstut.simplyspeakers.blocks.SpeakerBlock;
import com.nstut.simplyspeakers.blocks.ProxySpeakerBlock;
import com.nstut.simplyspeakers.blocks.entities.SpeakerBlockEntity;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntityType;
import org.junit.jupiter.api.*;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ValkyrienAssemblyTest {
    @BeforeAll static void bootstrap() { SharedConstants.tryDetectVersion(); Bootstrap.bootStrap(); }
    @AfterEach void reset() { ServerSpeakerRegistry.resetForWorld(); }

    private static class Speaker extends SpeakerBlockEntity {
        Speaker(BlockEntityType<?> type, BlockPos pos) {
            super(type, pos, Blocks.STONE.defaultBlockState());
        }
        CompoundTag copyTag() {
            CompoundTag tag = new CompoundTag();
            saveAdditional(tag);
            return tag;
        }
    }

    @Test void missingProxyEntityStillDropsOnlyItsOwnPosition() {
        Level level = mock(Level.class);
        when(level.dimension()).thenReturn(Level.OVERWORLD);
        BlockPos source = new BlockPos(1, 65, -2);
        BlockPos other = new BlockPos(5, 65, -2);
        var state = ServerSpeakerRegistry.getOrCreateSpeakerState(level, "net_music");
        state.setPlaying(true);
        for (var pos : Set.of(source, other)) {
            ServerSpeakerRegistry.registerProxySpeaker(level, pos, "music");
            var location = new SpeakerLocation("minecraft:overworld", pos.getX(), pos.getY(), pos.getZ());
            ServerSpeakerRegistry.upsertEmitter(new ServerEmitter(location, "net_music", 16, 1, 1, true, true));
        }
        mock(ProxySpeakerBlock.class, CALLS_REAL_METHODS).onRemove(
                Blocks.STONE.defaultBlockState(), level, source, Blocks.AIR.defaultBlockState(), false);
        assertEquals(Set.of(other), ServerSpeakerRegistry.getProxySpeakerPositions(level, "music"));
        assertNull(ServerSpeakerRegistry.getFullStateKeyAt(level, source));
        assertEquals(1, ServerSpeakerRegistry.getEmitters().size());
        assertTrue(ServerSpeakerRegistry.getSpeakerState(level, "net_music").isPlaying());
    }

    @Test void emptySourceTagThenRemovalKeepsTransportForPaste() {
        Level level = mock(Level.class);
        when(level.dimension()).thenReturn(Level.OVERWORLD);
        BlockEntityType<?> type = mock(BlockEntityType.class);
        when(type.isValid(any())).thenReturn(true);
        BlockPos source = new BlockPos(1, 65, -2);
        BlockPos ship = new BlockPos(-28669951, 126, 12290045);
        Speaker original = new Speaker(type, source);
        original.setLevel(level);
        original.ensureServerRegistration();
        String key = original.getStateKey();
        var state = original.getSpeakerState();
        state.setAudioId("track");
        state.setPlaying(true);
        state.setPlaybackStartTick(1234L);
        state.setMaxVolume(0.4f);
        CompoundTag tag = original.copyTag();
        Speaker moved = new Speaker(type, ship);
        moved.setLevel(level);
        SpeakerBlock block = mock(SpeakerBlock.class, CALLS_REAL_METHODS);
        // ShipAssembler clears NBT, removes the entity, then replaces the source without isMoving.
        original.load(new CompoundTag());
        block.onRemove(Blocks.STONE.defaultBlockState(), level, source, Blocks.AIR.defaultBlockState(), false);
        moved.load(tag);
        assertEquals(key, moved.getStateKey());
        assertSame(state, moved.getSpeakerState());
        assertTrue(state.isPlaying());
        assertEquals(1234L, state.getPlaybackStartTick());
        assertEquals("track", state.getAudioId());
        assertEquals(0.4f, state.getMaxVolume());
        assertNull(ServerSpeakerRegistry.getFullStateKeyAt(level, source));
        assertEquals(Set.of(ship), ServerSpeakerRegistry.getSpeakerPositions(level, key));
        assertEquals(1, ServerSpeakerRegistry.getEmitters().size());
        assertEquals(ship.getX(), ServerSpeakerRegistry.getEmitters().iterator().next().location().getX());
        assertEquals(1, ServerSpeakerRegistry.getAllSpeakerStates().size());

        // A normal break of the last physical speaker must still release its state.
        when(level.getBlockEntity(ship)).thenReturn(moved);
        block.onRemove(Blocks.STONE.defaultBlockState(), level, ship, Blocks.AIR.defaultBlockState(), false);
        assertTrue(ServerSpeakerRegistry.getEmitters().isEmpty());
        assertNull(ServerSpeakerRegistry.getSpeakerState(level, key));
    }
}
