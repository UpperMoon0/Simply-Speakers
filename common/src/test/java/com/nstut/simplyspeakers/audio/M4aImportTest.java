package com.nstut.simplyspeakers.audio;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class M4aImportTest {
    @Test void neverSearchesPathForConverters() {
        String previous = System.setProperty("simplyspeakers.ffmpeg", "ffmpeg");
        try { assertFalse(M4aImport.available()); }
        finally { restore(previous); }
    }

    @Test void convertsRealAacAndHonorsUploadLimit(@TempDir Path dir) throws Exception {
        String binary = System.getenv("SIMPLYSPEAKERS_TEST_FFMPEG");
        org.junit.jupiter.api.Assumptions.assumeTrue(binary != null);
        String previous = System.setProperty("simplyspeakers.ffmpeg", binary);
        try {
            Path input = dir.resolve("music sample.m4a");
            try (var data = getClass().getResourceAsStream("/audio/tone.m4a")) {
                assertNotNull(data);
                Files.copy(data, input);
            }
            assertThrows(java.io.IOException.class, () -> M4aImport.convert(input.toFile(), 100));
            var mp3 = M4aImport.convert(input.toFile(), 100000);
            try {
                assertEquals(.5, AudioDurationCalculator.calculateMp3Duration(mp3), .15);
                try (var pcm = IncrementalAudioDecoders.openPcmStream(mp3)) {
                    assertTrue(pcm.read(new byte[4096]) > 0);
                }
            } finally { M4aImport.discard(mp3); }
            assertFalse(mp3.exists());
            assertTrue(Files.exists(input));
        } finally { restore(previous); }
    }

    private static void restore(String previous) {
        if (previous == null) System.clearProperty("simplyspeakers.ffmpeg");
        else System.setProperty("simplyspeakers.ffmpeg", previous);
    }
}
