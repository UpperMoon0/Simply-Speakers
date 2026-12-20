package com.nstut.simplyspeakers.client;

import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SpeakerPhysicsTypeTest {
    @Test void trainBlocksUsePlacedSettingsEvenThoughTheySendMovingPoses() {
        assertTrue(ClientPortableSpeakers.isHandheld(new BlockPos(1, -2048, 0)));
        assertFalse(ClientPortableSpeakers.isHandheld(new BlockPos(-1, -2048, 0)));
        assertFalse(ClientPortableSpeakers.isHandheld(new BlockPos(1, 64, 0)));
    }
}
