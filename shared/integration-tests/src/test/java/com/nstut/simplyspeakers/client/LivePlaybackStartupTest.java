package com.nstut.simplyspeakers.client;

import org.junit.jupiter.api.Test;
import java.lang.reflect.Field;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class LivePlaybackStartupTest {
    private static Field field(Class<?> type, String name) throws Exception {
        Field f = type.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    @Test void slowPeerDoesNotSpendPlaybackBudgetOrExtendDownloadDeadline() throws Exception {
        String key = "simplyspeakers.livePlaybackTest";
        String previous = System.getProperty(key);
        Field ticks = field(LivePlaybackClientProbe.class, "ticks");
        Field requested = field(LiveDownloadClientProbe.class, "requested");
        Field audioId = field(LiveDownloadClientProbe.class, "audioId");
        int priorTicks = ticks.getInt(null);
        long priorRequest = requested.getLong(null);
        Object priorId = audioId.get(null);
        try {
            System.setProperty(key, "true");
            requested.setLong(null, 0);
            LiveDownloadClientProbe.requested("other", "unrelated.wav");
            for (int i = 0; i < 6600; ++i) LivePlaybackClientProbe.tick(null);
            assertEquals(priorTicks, ticks.getInt(null));
            LiveDownloadClientProbe.requested("fixture", "verification.wav");
            assertTrue(LiveDownloadClientProbe.fixtureStarted());
            requested.setLong(null, System.nanoTime() - TimeUnit.SECONDS.toNanos(31));
            LiveDownloadClientProbe.requested("duplicate", "verification.wav");
            IllegalStateException failure = assertThrows(IllegalStateException.class, LiveDownloadClientProbe::tick);
            assertTrue(failure.getMessage().contains("exceeded 30 seconds"));
        } finally {
            if (previous == null) System.clearProperty(key);
            else System.setProperty(key, previous);
            ticks.setInt(null, priorTicks);
            requested.setLong(null, priorRequest);
            audioId.set(null, priorId);
        }
    }
}
