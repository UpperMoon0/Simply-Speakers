package com.nstut.simplyspeakers.client;

import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicInteger;

/** One client-thread producer, one FIFO disk executor. PacketWeave permits a
 * receipt on bounded admission. Withhold credit at capacity and on publication. */
final class DownloadWindow {
    private static final int LIMIT = 4;
    private final AtomicInteger pending = new AtomicInteger();
    private int next;
    private long admitted;
    private boolean terminal;

    // A zero result means the worker owns the receipt. Any rejection is terminal.
    long submit(int index, int length, int chunkLimit, long fileLimit, boolean last,
                Executor disk, Runnable write, Runnable afterWrite) {
        if (terminal || index != next || length <= 0 || length > chunkLimit
                || admitted > fileLimit - length || pending.get() >= LIMIT)
            throw new IllegalArgumentException("Invalid audio download window");
        boolean defer = pending.incrementAndGet() == LIMIT || last;
        try {
            disk.execute(() -> {
                try { write.run(); }
                finally { pending.decrementAndGet(); }
                if (defer) afterWrite.run();
            });
        } catch (java.util.concurrent.RejectedExecutionException rejected) {
            pending.decrementAndGet();
            throw rejected;
        }
        next++;
        admitted += length;
        terminal = last;
        return defer ? 0 : admitted;
    }
}
