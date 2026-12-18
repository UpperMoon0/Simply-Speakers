package com.nstut.simplyspeakers.audio;

import java.util.UUID;

/** Sample both sides of the live verification transfer without logging filenames. */
public final class DownloadTrace {
    private static final boolean LIVE = Boolean.getBoolean("simplyspeakers.livePlaybackTest");
    private DownloadTrace() {}

    public static void chunk(String stage, UUID id, int index, boolean last) {
        if (LIVE && (index % 32 == 0 || last))
            System.out.println("SS_DOWNLOAD " + stage + " " + id + " index=" + index);
    }

    public static void receipt(String stage, UUID id, long bytes) {
        if (!LIVE) return;
        int size = com.nstut.packetweave.api.OutboundTransfers.CHUNK_BYTES;
        if (bytes <= 0 || bytes % size != 0 || (bytes / size - 1) % 32 == 0)
            System.out.println("SS_DOWNLOAD " + stage + " " + id + " bytes=" + bytes);
    }
}
