package com.nstut.simplyspeakers.audio;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.file.NoSuchFileException;

/** Empty download chunks use negative indices to signal a transfer result. */
public final class AudioDownloadStatus {
    public static final int BUSY = -1;
    public static final int UNAVAILABLE = -2;

    private AudioDownloadStatus() {}

    public static int forFailure(IOException failure) {
        // PacketWeave opens the file asynchronously, after accepting the request.
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof NoSuchFileException || cause instanceof FileNotFoundException) {
                return UNAVAILABLE;
            }
        }
        return BUSY;
    }
}
