package com.nstut.simplyspeakers.compat;
import java.io.*;
import javax.sound.sampled.*;
/** Normalize Java8's truncated RIFF failure to the maintained decoder contract. */
public final class LegacyAudioFormats {
    private LegacyAudioFormats() {}
    public static AudioInputStream open(File file) throws IOException,UnsupportedAudioFileException {
        // Some Java 8 audio providers leave file handles open while probing the
        // File overload. Own one stream until a decoder accepts responsibility.
        InputStream input = new BufferedInputStream(new FileInputStream(file)) {
            // Java 8 AudioInputStream delegates a seek to a single skip call.
            // Drain the header probe buffer and continue into the underlying file.
            @Override public synchronized long skip(long bytes) throws IOException {
                long skipped = 0;
                while (skipped < bytes) {
                    long count = super.skip(bytes - skipped);
                    if (count <= 0) break;
                    skipped += count;
                }
                return skipped;
            }
        };
        try {
            return open(input);
        } catch (UnsupportedAudioFileException | IOException | RuntimeException | Error failure) {
            try { input.close(); } catch (IOException close) { failure.addSuppressed(close); }
            throw failure;
        }
    }
    public static AudioInputStream open(InputStream input) throws IOException,UnsupportedAudioFileException {
        try { return AudioSystem.getAudioInputStream(input); }
        catch(EOFException error) { throw invalid(error); }
    }
    private static UnsupportedAudioFileException invalid(EOFException cause) {
        UnsupportedAudioFileException error=new UnsupportedAudioFileException("Truncated audio header");
        error.initCause(cause);return error;
    }
}
