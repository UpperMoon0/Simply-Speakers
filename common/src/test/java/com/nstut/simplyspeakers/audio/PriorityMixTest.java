package com.nstut.simplyspeakers.audio;

import com.nstut.simplyspeakers.SpeakerSettings;
import com.nstut.simplyspeakers.SpeakerSettingsSnapshot;
import com.nstut.simplyspeakers.SpeakerState;
import org.junit.jupiter.api.Test;
import java.util.HashMap;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

class PriorityMixTest {
    @Test void independentListenersMixTiesAndIgnoreSilentOrStoppedZones() {
        for (boolean indoors : new boolean[]{false, true}) {
            Map<String, Boolean> output = new HashMap<>();
            PriorityMix frame = new PriorityMix();
            frame.offer(0, true, 1, on -> output.put("town", on));
            frame.offer(4, indoors, .2f, on -> output.put("building", on));
            frame.offer(4, indoors, .3f, on -> output.put("shop", on));
            frame.offer(-1, true, 1, on -> output.put("bells", on));
            frame.offer(10, false, 1, on -> output.put("stopped", on));
            frame.offer(10, true, 0, on -> output.put("muted", on));
            frame.apply();
            assertEquals(!indoors, output.get("town"));
            assertEquals(indoors, output.get("building"));
            assertEquals(indoors, output.get("shop"));
            assertTrue(output.get("bells"));
            assertFalse(output.get("stopped"));
        }
    }

    @Test void fadesOutAndBackInWithoutChangingTheSource() {
        BoundaryFade fade = new BoundaryFade();
        float[] level = new float[1];
        for (int i = 0; i < 6; i++) {
            long now = i * 100_000_000L;
            PriorityMix frame = new PriorityMix();
            frame.offer(1, i >= 1 && i < 3, 1, on -> {});
            frame.offer(0, true, 1, on -> level[0] = fade.gain(on, 1, now, 100, 200));
            frame.apply();
            assertEquals(new float[]{0,1,.5f,0,1,1}[i], level[0], .001f);
        }
    }

    @Test void defaultsClampCopyAndRoundTripThroughBothSettingsCodecs() {
        SpeakerState state = new SpeakerState();
        assertEquals(0, state.getPlaybackPriority());
        for (int value : new int[]{88,-42,5,0}) {
            state.setPlaybackPriority(value);
            int expected = Math.min(10, Math.max(-1, value));
            assertEquals(expected, state.copy().getPlaybackPriority());
            Map<String, Integer> ints = new HashMap<>();
            SpeakerSettings.from(state).write((key, v) -> {}, ints::put);
            assertEquals(expected, SpeakerSettings.read((key, v) -> v, ints::getOrDefault, new SpeakerSettings(1, 1, 1)).priority());
            SpeakerState replica = new SpeakerState();
            SpeakerSettingsSnapshot.decode(SpeakerSettingsSnapshot.capture(state).encode()).apply(replica);
            assertEquals(expected, replica.getPlaybackPriority());
        }
    }
}
