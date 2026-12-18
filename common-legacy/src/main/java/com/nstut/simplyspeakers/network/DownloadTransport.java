package com.nstut.simplyspeakers.network;

import java.util.function.Consumer;

/** Legacy channels only expose the game-thread send APIs. */
public final class DownloadTransport {
    private DownloadTransport() {}
    public static boolean direct(Object context) { return false; }
    public static Consumer<SendAudioFilePacketS2C> serverSender(Object player) { return null; }
    public static Consumer<AudioDownloadReceiptPacketC2S> receiptSender(Object peer) { return null; }
}
