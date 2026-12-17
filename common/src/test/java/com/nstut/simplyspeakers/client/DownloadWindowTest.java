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
        for (int i = 0; i < 4; i++) {
            int chunk = i;
            assertEquals(i == 3 ? 0 : (i + 1) * 4096,
                    window.submit(i, 4096, 4096, 16385, false, disk::add,
                            () -> events.append(chunk), () -> events.append('R')));
        }
        assertEquals("", events.toString());
        assertThrows(IllegalArgumentException.class, () ->
                window.submit(4, 1, 4096, 16385, true, disk::add, () -> {}, () -> {}));
        while (!disk.isEmpty()) disk.remove().run();
        assertEquals("0123R", events.toString());
        assertEquals(0, window.submit(4, 1, 4096, 16385, true, disk::add,
                () -> events.append('P'), () -> events.append('F')));
        assertEquals("0123R", events.toString());
        disk.remove().run();
        assertEquals("0123RPF", events.toString());
        assertThrows(IllegalArgumentException.class, () ->
                window.submit(5, 1, 4096, 20000, false, disk::add, () -> {}, () -> {}));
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
        assertEquals(4, window.submit(0, 4, 4, 5, false, Runnable::run, () -> {}, forbidden));
        assertThrows(IllegalArgumentException.class, () ->
                window.submit(1, 2, 4, 5, true, Runnable::run, forbidden, forbidden));
    }
}
