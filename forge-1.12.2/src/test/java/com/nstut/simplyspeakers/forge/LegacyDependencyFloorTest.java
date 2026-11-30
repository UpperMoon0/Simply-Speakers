package com.nstut.simplyspeakers.forge;

import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.versioning.DefaultArtifactVersion;
import net.minecraftforge.fml.common.versioning.VersionParser;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class LegacyDependencyFloorTest {
    @Test void nativeForgeRangesRejectOlderAndAcceptMinimumAndFutureVersions() {
        String declaration=SimplySpeakersForge.class.getAnnotation(Mod.class).dependencies();
        String[] entries=declaration.split(";");
        assertEquals(2,entries.length);
        for(String entry:entries) {
            assertTrue(entry.startsWith("required-after:"));
            String reference=entry.substring("required-after:".length());
            net.minecraftforge.fml.common.versioning.ArtifactVersion range=VersionParser.parseVersionReference(reference);
            assertTrue(range.getLabel().equals("openui_mc") || range.getLabel().equals("packetweave"));
            String minimum=reference.substring(reference.indexOf("@[")+2,reference.indexOf(','));
            assertTrue(reference.endsWith(",)"));
            assertFalse(range.containsVersion(new DefaultArtifactVersion(range.getLabel(),"0.0.0")));
            assertTrue(range.containsVersion(new DefaultArtifactVersion(range.getLabel(),minimum)));
            assertTrue(range.containsVersion(new DefaultArtifactVersion(range.getLabel(),"999.0.0")));
        }
    }
}
