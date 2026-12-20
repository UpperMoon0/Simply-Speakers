package com.nstut.simplyspeakers.speakers;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class EmitterProfileTest {
    @Test void invalidRowsNeverAliasValidLocations(@TempDir Path dir) throws Exception {
        Path csv = dir.resolve("profiles.csv");
        Files.writeString(csv, "overworld,0,60,1,8,9,10,true\n"
                + "overworld,0,4156,1,,,,false\n"
                + "overworld,0,60,1,,,,invalid\n"
                + "nether,0,60,1,,,,false\n");
        var profiles = EmitterProfile.load(csv);
        assertEquals(2, profiles.size());
        var profile = profiles.get(new SpeakerLocation("overworld", 0, 60, 1));
        assertEquals(new SpeakerLocation("overworld", 8, 9, 10), profile.origin());
        assertTrue(profile.restartLoop());
        assertNull(profiles.get(new SpeakerLocation("nether", 0, 60, 1)).origin());
    }
}
