package com.nstut.simplyspeakers.client;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SoundPhysicsBridgeTest {
    private static int calls;
    private static String args;

    public static void processSound(int id, double x, double y, double z, SoundSource category, ResourceLocation name) {
        // Sound Physics Remastered 1.5.5 resets the filter for records by default.
        if (category == SoundSource.RECORDS) return;
        calls++;
        args = id + "/" + x + "/" + y + "/" + z + "/" + category.name() + "/" + name;
    }

    @Test void positionalUpdatesReachDefaultPhysicsWithThrottledWorldCoordinates() {
        calls = 0;
        var emitter = new SoundPhysicsBridge.Emitter();
        var api = SoundPhysicsBridge.bind(getClass());
        emitter.update(SoundPhysicsBridge.bind(Object.class), 0, false, 3, 1, 2, 3);
        emitter.update(api, 0, true, 3, 1, 2, 3);
        emitter.update(api, 0, false, 0, 1, 2, 3);
        assertEquals(0, calls);
        emitter.update(api, 0, false, 3, 1, 2, 3);
        emitter.update(api, 249999999, false, 3, 4, 5, 6);
        assertEquals(1, calls);
        assertEquals("3/1.0/2.0/3.0/BLOCKS/simplyspeakers:speaker", args);
        emitter.update(api, 250000000, false, 3, 4, 5, 6);
        assertEquals(2, calls);
        assertEquals("3/4.0/5.0/6.0/BLOCKS/simplyspeakers:speaker", args);
    }
}
