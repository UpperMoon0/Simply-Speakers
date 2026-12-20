package com.nstut.simplyspeakers.client;

import com.nstut.simplyspeakers.SimplySpeakers;
import net.minecraft.sounds.SoundSource;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SoundPhysicsBridgeTest {
    private static int calls;
    private static String args;

    public static void processSound(int id, double x, double y, double z, SoundSource category, String name) {
        // Sound Physics Remastered 1.5.5 resets the filter for records by default.
        if (category == SoundSource.RECORDS) return;
        calls++;
        args = id + "/" + x + "/" + y + "/" + z + "/" + category.name() + "/" + name;
    }

    @Test void positionalUpdatesReachDefaultPhysicsWithThrottledWorldCoordinates() throws NoSuchFieldException {
        calls = 0;
        var actual = ClientAudioPlayer.PHYSICS;
        assertEquals(SoundSource.BLOCKS, actual.category);
        // The exact runtime type is part of the reflected signature on each loader.
        assertSame(SimplySpeakers.class.getDeclaredField("MUSIC_SOUND_ID").getType(), actual.sound.getClass());
        assertEquals("simplyspeakers:speaker", actual.sound.toString());
        var missing = SoundPhysicsBridge.bind(Object.class, actual.category, actual.sound);
        missing.new Emitter().update(0, false, 3, 1, 2, 3);
        var api = SoundPhysicsBridge.bind(getClass(), actual.category, actual.sound.toString());
        var emitter = api.new Emitter();
        emitter.update(0, true, 3, 1, 2, 3);
        emitter.update(0, false, 0, 1, 2, 3);
        assertEquals(0, calls);
        emitter.update(0, false, 3, 1, 2, 3);
        emitter.update(249999999, false, 3, 4, 5, 6);
        assertEquals(1, calls);
        assertEquals("3/1.0/2.0/3.0/BLOCKS/simplyspeakers:speaker", args);
        emitter.update(250000000, false, 3, 4, 5, 6);
        assertEquals(2, calls);
        assertEquals("3/4.0/5.0/6.0/BLOCKS/simplyspeakers:speaker", args);
    }
}
