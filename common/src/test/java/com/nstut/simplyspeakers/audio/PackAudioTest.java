package com.nstut.simplyspeakers.audio;

import com.nstut.simplyspeakers.testing.WaveFixture;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class PackAudioTest {
    @Test void prelinkedMapsKeepIdsAndPrivateFilesAreNeverReplaced(@TempDir Path dir) throws Exception {
        Path pack = Files.createDirectory(dir.resolve("pack"));
        Path library = Files.createDirectory(dir.resolve("world"));
        String id = UUID.randomUUID().toString();
        String existing = UUID.randomUUID().toString();
        Files.write(pack.resolve(id + ".wav"), WaveFixture.tone(1));
        Files.write(pack.resolve(existing + ".wav"), WaveFixture.tone(1));
        Files.write(pack.resolve("unrelated.wav"), WaveFixture.tone(1));
        Files.write(pack.resolve(UUID.randomUUID() + ".wav"), new byte[]{1});
        PackAudio.seed(pack, library, existing::equals, (key, name, path, duration) -> {
            assertEquals(id, key);
            assertEquals(1, duration, .001);
            assertEquals(library.resolve(id + ".wav"), path);
        });
        assertTrue(Files.exists(library.resolve(id + ".wav")));
        assertFalse(Files.exists(library.resolve(existing + ".wav")));
        PackAudio.seed(pack, library, existing::equals, (key, name, path, duration) -> fail("duplicate"));
    }
}
