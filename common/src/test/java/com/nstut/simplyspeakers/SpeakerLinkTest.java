package com.nstut.simplyspeakers;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SpeakerLinkTest {
    @Test
    void emptyIdsAreUnlinked() {
        assertFalse(SpeakerLink.isLinkableId(null));
        assertFalse(SpeakerLink.isLinkableId(""));
        assertFalse(SpeakerLink.isLinkableId("   "));
    }

    @Test
    void newNamesFitBothTheIdAndDimensionPrefixedKey() {
        String id = "x".repeat(256);
        assertTrue(SpeakerLink.fitsNewLink("d".repeat(251), id));
        assertFalse(SpeakerLink.fitsNewLink("d".repeat(252), id));
        assertFalse(SpeakerLink.fitsNewLink("minecraft:overworld", id + "x"));
        assertFalse(SpeakerLink.reportKey(id + id + "a").equals(SpeakerLink.reportKey(id + id + "b")));
    }

    @Test
    void nonEmptyIdsCanLink() {
        assertTrue(SpeakerLink.isLinkableId("stage-left"));
    }
}
