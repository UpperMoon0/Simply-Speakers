package com.nstut.simplyspeakers.testing;

/** Minecraft can run several catch-up ticks in one frame after loading terrain.
 * Count distinct opportunities to process packets, not just logical ticks. */
public final class LiveTickReadiness {
    private static final long MS = 1_000_000L;
    private long start, sampled;
    private int samples;

    public void reset() { samples = 0; }

    public boolean observe(long now) {
        if (samples == 0 || now - sampled > 500 * MS) {
            start = sampled = now;
            samples = 1;
            return false;
        }
        if (now - sampled < 25 * MS) return false;
        sampled = now;
        samples++;
        if (now - start < 5_000 * MS) return false;
        // At least eight independent turns per second on each endpoint.
        // The 118 serial receipts need about four complete round trips/s.
        if (samples - 1 < 40) {
            reset();
            return false;
        }
        System.out.println("SIMPLYSPEAKERS_TICK_READY samples=" + samples
                + " elapsed-ms=" + (now - start) / MS);
        return true;
    }
}
