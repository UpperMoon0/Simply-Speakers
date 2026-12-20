package com.nstut.simplyspeakers.audio;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/** Local file picker only. Never resolve an executable from the pack, server or PATH. */
public final class M4aImport {
    private static final AtomicBoolean BUSY = new AtomicBoolean();
    private M4aImport() {}

    public static boolean available() {
        File tool = new File(System.getProperty("simplyspeakers.ffmpeg", ""));
        return tool.isAbsolute() && tool.isFile() && tool.canExecute();
    }

    public static File convert(File input, long limit) throws IOException {
        if (!available() || !input.isFile() || limit <= 0 || !BUSY.compareAndSet(false, true))
            throw new IOException("M4A converter unavailable or busy");
        File output = null;
        Process process = null;
        boolean success = false;
        try {
            output = Files.createTempFile("simplyspeakers-", ".mp3").toFile();
            process = new ProcessBuilder(System.getProperty("simplyspeakers.ffmpeg"),
                    "-nostdin", "-loglevel", "quiet", "-y", "-protocol_whitelist", "file",
                    "-f", "mov", "-i", input.getAbsolutePath(), "-map", "0:a:0", "-map_metadata", "-1",
                    "-vn", "-ac", "2", "-ar", "44100", "-c:a", "libmp3lame", "-b:a", "128k",
                    "-fs", Long.toString(limit + 65536L), output.getAbsolutePath()).start();
            if (!process.waitFor(120, TimeUnit.SECONDS) || process.exitValue() != 0
                    || output.length() > limit || AudioDurationCalculator.calculateMp3Duration(output) <= 0)
                throw new IOException("Conversion failed or exceeds upload limit");
            success = true;
            return output;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IOException("Conversion interrupted", interrupted);
        } finally {
            if (process != null && process.isAlive()) process.destroyForcibly();
            if (!success && output != null) discard(output);
            BUSY.set(false);
        }
    }

    public static void discard(File temporary) {
        if (!temporary.delete() && temporary.exists()) temporary.deleteOnExit();
    }
}
