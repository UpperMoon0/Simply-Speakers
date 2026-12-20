package com.nstut.simplyspeakers.audio;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class M4aAudioTest {
    @TempDir Path dir;

    private byte[] readAll(java.io.InputStream stream) throws IOException {
        var output = new java.io.ByteArrayOutputStream();
        byte[] buffer = new byte[1024];
        int count;
        while ((count = stream.read(buffer)) >= 0) output.write(buffer, 0, count);
        return output.toByteArray();
    }

    private Path fixture(String name) throws IOException {
        Path file = dir.resolve(name + ".M4A");
        try (var source = getClass().getResourceAsStream("/audio/" + name + ".m4a")) {
            assertNotNull(source);
            Files.copy(source, file);
        }
        return file;
    }

    @Test void monoTrimsEncoderDelayAndReadsToDeclaredEnd() throws Exception {
        Path file = fixture("tone");
        assertEquals(.5, AudioDurationCalculator.calculateDurationSeconds(file), .001);
        try (var stream = IncrementalAudioDecoders.createMonoPcmStream(file.toFile())) {
            assertEquals(44100, stream.getFormat().getSampleRate());
            assertEquals(1, stream.getFormat().getChannels());
            assertEquals(44100, readAll(stream).length);
            assertEquals(-1, stream.read(new byte[16]));
        }
        try (var seek = IncrementalAudioDecoders.openPcmStream(file.toFile())) {
            assertEquals(22050, seek.skip(22050));
            assertEquals(22050, readAll(seek).length);
        }
        Files.delete(file);
    }

    @Test void fastStartStereoPreservesLeftAndDownmixesForPositionalPlayback() throws Exception {
        var file = fixture("stereo").toFile();
        try (var stereo = IncrementalAudioDecoders.openPcmStream(file, true);
             var mono = IncrementalAudioDecoders.openPcmStream(file, false)) {
            assertEquals(2, stereo.getFormat().getChannels());
            assertEquals(48000, stereo.getFormat().getSampleRate());
            var pair = ByteBuffer.wrap(readAll(stereo)).order(ByteOrder.LITTLE_ENDIAN);
            var mix = ByteBuffer.wrap(readAll(mono)).order(ByteOrder.LITTLE_ENDIAN);
            assertEquals(19200 * 4, pair.remaining());
            int peak = 0;
            long residual = 0;
            while (pair.hasRemaining()) {
                int left = pair.getShort(), right = pair.getShort();
                peak = Math.max(peak, Math.abs(left));
                assertEquals(0, right, 2);
                residual += Math.abs(left + right - 2 * mix.getShort());
            }
            assertTrue(peak > 1000);
            // AAC perceptual noise substitution varies slightly between decoder instances.
            assertTrue(residual < 19200 * 10L, "Downmix residual " + residual);
            assertFalse(mix.hasRemaining());
        }
    }

    @Test void rejectsTruncationUnsupportedCodecAndOversizedTables() throws Exception {
        Path file = fixture("tone");
        byte[] data = Files.readAllBytes(file);
        for (String name : new String[]{"mp4a", "stsz", "stco", "esds"}) {
            int index = new String(data, java.nio.charset.StandardCharsets.ISO_8859_1).indexOf(name);
            assertTrue(index > 0);
            byte[] broken = data.clone();
            ByteBuffer.wrap(broken).putInt(index + (name.equals("stsz") || name.equals("stco") ? 12 : 0), Integer.MAX_VALUE);
            Files.write(file, broken);
            assertEquals(0, M4aAudio.duration(file.toFile()));
            assertThrows(IOException.class, () -> IncrementalAudioDecoders.openPcmStream(file.toFile()));
        }
        Files.write(file, java.util.Arrays.copyOf(data, data.length - 1));
        assertEquals(0, M4aAudio.duration(file.toFile()));
    }
}
