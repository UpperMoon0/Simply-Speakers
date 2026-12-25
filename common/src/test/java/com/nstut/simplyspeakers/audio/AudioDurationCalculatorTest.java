package com.nstut.simplyspeakers.audio;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;

class AudioDurationCalculatorTest {
    @TempDir Path dir;

    @Test void untaggedVbrDurationDoesNotDependOnFirstBitrate() throws Exception {
        Path track = dir.resolve("playlist.MP3");
        // MPEG-1 Layer III, 44.1 kHz. 32 and 128 kbps frames with zero side data.
        for (boolean lowFirst : new boolean[]{true, false}) {
            try (var out = Files.newOutputStream(track)) {
                for (int i = 0; i < 2400; i++) {
                    boolean low = (i == 0) == lowFirst;
                    out.write(new byte[]{-1, -5, (byte) (low ? 0x10 : 0x90), 0});
                    out.write(new byte[(low ? 104 : 417) - 4]);
                }
            }
            assertEquals(2400 * 1152.0 / 44100, AudioDurationCalculator.calculateDurationSeconds(track), .001);
        }
    }

    @Test void untaggedVbrNativePauseFixtureHasExactDecodedDuration() throws Exception {
        Path track=dir.resolve("pause-vbr.mp3");
        try(var fixture=getClass().getResourceAsStream("/audio/pause-vbr.mp3")){
            assertNotNull(fixture);Files.copy(fixture,track);
        }
        double expected=297216.0/22050;
        assertEquals(expected,AudioDurationCalculator.calculateDurationSeconds(track),.001);
        try(var pcm=IncrementalAudioDecoders.openPcmStream(track.toFile())){
            long bytes=0;byte[] buffer=new byte[8192];for(int read;(read=pcm.read(buffer))!=-1;)bytes+=read;
            assertEquals(297216,bytes/pcm.getFormat().getFrameSize());
            assertEquals(22050,pcm.getFormat().getSampleRate());
        }
    }

    @Test void invalidInputDoesNotInventTime() throws Exception {
        Path track = dir.resolve("empty.mp3");
        Files.write(track, new byte[]{1, 2, 3});
        assertEquals(0f, AudioDurationCalculator.calculateDurationSeconds(track));
        assertEquals(0f, AudioDurationCalculator.calculateDurationSeconds(dir.resolve("missing.mp3")));
    }
}
