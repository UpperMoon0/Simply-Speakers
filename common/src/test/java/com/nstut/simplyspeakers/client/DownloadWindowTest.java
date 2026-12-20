package com.nstut.simplyspeakers.client;

import java.util.ArrayDeque;
import java.util.concurrent.RejectedExecutionException;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DownloadWindowTest {
    @Test void slowDiskStopsCreditAtFourAndPublicationPrecedesFinalReceipt() {
        DownloadWindow window = new DownloadWindow();
        ArrayDeque<Runnable> disk = new ArrayDeque<>();
        StringBuilder events = new StringBuilder();
        assertEquals(0, window.submit(0, 4096, 4096, 20481, false, disk::add,
                () -> events.append('W'), () -> events.append('R')));
        assertEquals("", events.toString());
        assertThrows(IllegalArgumentException.class, () ->
                window.submit(1, 4096, 4096, 20481, false, disk::add, () -> {}, () -> {}));
        disk.remove().run();
        assertEquals("WR", events.toString());
        events.setLength(0);
        for (int i = 0; i < 4; i++) {
            int chunk = i;
            assertEquals(i == 3 ? 0 : (i + 2) * 4096,
                    window.submit(i + 1, 4096, 4096, 20481, false, disk::add,
                            () -> events.append(chunk), () -> events.append('R')));
        }
        assertEquals("", events.toString());
        assertThrows(IllegalArgumentException.class, () ->
                window.submit(5, 1, 4096, 20481, true, disk::add, () -> {}, () -> {}));
        while (!disk.isEmpty()) disk.remove().run();
        assertEquals("0123R", events.toString());
        assertEquals(0, window.submit(5, 1, 4096, 20481, true, disk::add,
                () -> events.append('P'), () -> events.append('F')));
        assertEquals("0123R", events.toString());
        disk.remove().run();
        assertEquals("0123RPF", events.toString());
        assertThrows(IllegalArgumentException.class, () ->
                window.submit(6, 1, 4096, 22000, false, disk::add, () -> {}, () -> {}));
    }

    @Test void invalidOrRejectedWorkNeverGetsCredit() {
        DownloadWindow window = new DownloadWindow();
        Runnable forbidden = () -> fail("Unexpected write or receipt");
        assertThrows(RejectedExecutionException.class, () -> window.submit(0, 1, 4, 5, false,
                task -> { throw new RejectedExecutionException(); }, forbidden, forbidden));
        assertThrows(IllegalArgumentException.class, () ->
                window.submit(1, 1, 4, 5, false, Runnable::run, forbidden, forbidden));
        assertThrows(IllegalArgumentException.class, () ->
                window.submit(0, 5, 4, 5, false, Runnable::run, forbidden, forbidden));
        assertEquals(0, window.submit(0, 4, 4, 5, false, Runnable::run, () -> {}, () -> {}));
        assertThrows(IllegalArgumentException.class, () ->
                window.submit(1, 2, 4, 5, true, Runnable::run, forbidden, forbidden));
    }

    @Test void repeatedSlowReceiverCyclesStayBoundedAndDeliverEveryByteOnce() {
        DownloadWindow window = new DownloadWindow();
        ArrayDeque<Runnable> disk = new ArrayDeque<>();
        int[] written = {0};
        long[] receipt = {0};
        int total = 4096 * 256 + 17;
        for (int i = 0; i <= 256; i++) {
            int start = i * 4096;
            int end = Math.min(start + 4096, total);
            assertEquals(start, receipt[0]);
            long credit = window.submit(i, end - start, 4096, total, end == total, disk::add,
                    () -> { assertEquals(start, written[0]); written[0] = end; },
                    () -> { assertEquals(end, written[0]); receipt[0] = end; });
            assertTrue(disk.size() <= 4);
            if (credit > 0) receipt[0] = credit;
            else while (!disk.isEmpty()) disk.remove().run();
        }
        assertEquals(total, receipt[0]);
        assertEquals(total, written[0]);
        assertTrue(disk.isEmpty());
    }
}
