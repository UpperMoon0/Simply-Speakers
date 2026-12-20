package com.nstut.simplyspeakers.speakers;

import com.nstut.simplyspeakers.blocks.SpeakerBlock;
import com.nstut.simplyspeakers.blocks.entities.SpeakerBlockEntity;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntityType;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class SableAssemblyTest {
    @BeforeAll static void bootstrap() { SharedConstants.tryDetectVersion(); Bootstrap.bootStrap(); }
    @AfterEach void reset() { ServerSpeakerRegistry.resetForWorld(); }

    private static class Speaker extends SpeakerBlockEntity {
        Speaker(BlockEntityType<?> type, BlockPos pos) {
            super(type, pos, Blocks.STONE.defaultBlockState());
        }
        CompoundTag copyTag() {
            CompoundTag tag = new CompoundTag();
            saveAdditional(tag, null);
            return tag;
        }
    }

    // Sable sets moving in both modes. Also cover a silent removal without that hint.
    @ParameterizedTest
    @CsvSource({"false,true", "true,true", "true,false"})
    void destinationLoadedBeforeSourceRemoval(boolean silent, boolean moving) {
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
        // SubLevelAssemblyHelper pastes before clearing the old chunk, optionally without a BE.
        moved.loadAdditional(tag, null);
        if (!silent) when(level.getBlockEntity(source)).thenReturn(original);
        block.onRemove(Blocks.STONE.defaultBlockState(), level, source, Blocks.AIR.defaultBlockState(), moving);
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
