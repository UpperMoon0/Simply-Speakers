package com.nstut.simplyspeakers.client;

import com.nstut.simplyspeakers.testing.LiveTickReadiness;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class LiveTickReadinessTest {
    @Test void catchUpBurstsAndStallsDoNotDeclareTheWorldReady() {
        LiveTickReadiness clock = new LiveTickReadiness();
        for (long frame = 0; frame <= 20; frame++)
            for (long tick = 0; tick < 5; tick++)
                assertFalse(clock.observe(frame * 250_000_000L + tick * 1_000_000L));
        for (long tick = 0; tick < 99; tick++)
            assertFalse(clock.observe(6_000_000_000L + tick * 50_000_000L));
        for (long tick = 0; tick < 100; tick++)
            assertFalse(clock.observe(12_000_000_000L + tick * 50_000_000L));
        assertTrue(clock.observe(17_000_000_000L));
        clock.reset();
        assertFalse(clock.observe(17_050_000_000L));
    }
}
