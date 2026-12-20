package com.nstut.simplyspeakers.client;

import com.nstut.simplyspeakers.SimplySpeakers;
import com.nstut.simplyspeakers.audio.AudioContextGate;
import net.minecraft.sounds.SoundSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.*;

class SoundPhysicsBridgeTest {
    private static final List<String> events = new ArrayList<>();

    private static boolean redirect;
    public static FakeConfig CONFIG;
    public static class FakeConfig {
        public final java.util.concurrent.atomic.AtomicBoolean enabled = new java.util.concurrent.atomic.AtomicBoolean(true);
    }

    @BeforeEach void clear() {
        events.clear();
        redirect = false;
        CONFIG = new FakeConfig();
    }

    public static Object processSound(int id, double x, double y, double z, SoundSource category, String name) {
        // Sound Physics Remastered 1.5.5 resets the filter for records by default.
        if (category == SoundSource.RECORDS) return null;
        assertEquals(SoundSource.BLOCKS, category);
        assertEquals("simplyspeakers:speaker", name);
        events.add(id + "/" + x + "/" + y + "/" + z);
        return redirect ? new Object() : null;
    }

    private static final SoundPhysicsBridge.Effects EFFECTS = new SoundPhysicsBridge.Effects() {
        @Override public void clear(int id) { events.add("clear/" + id); }
        @Override public void position(int id, double x, double y, double z) {
            events.add("restore/" + id + "/" + x + "/" + y + "/" + z);
        }
    };

    private static SoundPhysicsBridge bridge(String... entries) {
        Properties p = new Properties();
        for (String entry : entries) {
            String[] pair = entry.split("=");
            p.setProperty("soundPhysics." + pair[0], pair[1]);
        }
        var actual = ClientAudioPlayer.PHYSICS;
        return new SoundPhysicsBridge(SoundPhysicsBridgeTest.class, SoundPhysicsBridgeTest.class, actual.category,
                actual.sound.toString(), new SoundPhysicsSettings(p), EFFECTS);
    }

    @Test void positionalUpdatesReachDefaultPhysicsWithThrottledWorldCoordinates() throws NoSuchFieldException {
        var actual = ClientAudioPlayer.PHYSICS;
        assertSame(SimplySpeakers.class.getDeclaredField("MUSIC_SOUND_ID").getType(), actual.sound.getClass());
        var api = bridge();
        var emitter = api.new Emitter(3, Runnable::run);
        var frame = api.new Frame(0, 0, 0);
        frame.offer(emitter, true, true, 1, 1, 2, 3);
        frame.offer(api.new Emitter(0, Runnable::run), false, true, 1, 1, 2, 3);
        frame.apply(0);
        assertTrue(events.isEmpty());
        frame = api.new Frame(0, 0, 0);
        frame.offer(emitter, false, true, 1, 1, 2, 3);
        frame.apply(0);
        frame = api.new Frame(0, 0, 0);
        frame.offer(emitter, false, true, 1, 4, 5, 6);
        frame.apply(249999999);
        assertEquals(List.of("3/1.0/2.0/3.0"), events);
        frame.apply(250000000);
        assertEquals(List.of("3/1.0/2.0/3.0", "3/4.0/5.0/6.0"), events);
    }

    @Test void nearestAudibleSourcesWinAndDisplacedFiltersClearImmediately() {
        var api = bridge("maxActiveSources=1", "maxProcessingDistance=5", "updateIntervalMs=100");
        var far = api.new Emitter(7, Runnable::run);
        var near = api.new Emitter(3, Runnable::run);
        var muted = api.new Emitter(1, Runnable::run);
        var frame = api.new Frame(10, 0, 0);
        frame.offer(far, false, true, 1, 15, 0, 0);
        frame.offer(muted, false, true, 0, 10, 0, 0);
        frame.apply(0);
        frame = api.new Frame(10, 0, 0);
        frame.offer(far, false, true, 1, 15, 0, 0);
        frame.offer(near, false, true, 1, 11, 0, 0);
        frame.apply(1);
        assertEquals(List.of("7/15.0/0.0/0.0", "clear/7", "3/11.0/0.0/0.0"), events);
        frame = api.new Frame(10, 0, 0);
        frame.offer(far, false, true, 1, 15, 0, 0);
        frame.offer(near, false, true, 1, 15.01, 0, 0);
        frame.apply(100000000);
        assertEquals(List.of("clear/3", "7/15.0/0.0/0.0"), events.subList(3, events.size()));
        frame = api.new Frame(10, 0, 0);
        frame.exclude(far);
        frame.apply(100000001);
        frame.apply(100000002);
        assertEquals(List.of("clear/7"), events.subList(5, events.size()));
    }

    @Test void redirectsCannotMoveTheSpeakerForOneFrameBetweenUpdates() {
        redirect = true;
        var api = bridge();
        var emitter = api.new Emitter(2, Runnable::run);
        var frame = api.new Frame(0, 0, 0);
        frame.offer(emitter, false, true, 1, 3, 4, 5);
        frame.apply(0);
        frame.apply(1000000);
        assertEquals(List.of("2/3.0/4.0/5.0", "restore/2/3.0/4.0/5.0"), events);
    }

    @Test void turningOffSoundPhysicsClearsAnEligibleSourceAndReenableRestoresIt() {
        var api = bridge();
        var emitter = api.new Emitter(1, Runnable::run);
        for (int i = 0; i < 4; i++) {
            if (i == 1) CONFIG.enabled.set(false);
            if (i == 3) CONFIG = new FakeConfig();
            var frame = api.new Frame(0, 0, 0);
            frame.offer(emitter, false, true, 1, 2, 0, 0);
            frame.apply(i * 100000000L);
        }
        assertEquals(List.of("1/2.0/0.0/0.0", "clear/1", "1/2.0/0.0/0.0"), events);
    }

    @Test void disabledSourceTypesAndStereoCannotConsumeSlots() {
        for (String entry : List.of("enabled=false", "maxActiveSources=0", "portableSpeakers=false", "placedSpeakers=false")) {
            var api = bridge(entry);
            assertEquals(entry.startsWith("portable"), api.settings.allows(false));
            assertEquals(entry.startsWith("placed"), api.settings.allows(true));
            var frame = api.new Frame(0, 0, 0);
            frame.offer(api.new Emitter(1, Runnable::run), false,
                    api.settings.allows(true) && api.settings.allows(false), 1, 1, 0, 0);
            frame.apply(0);
        }
        assertTrue(events.isEmpty());
    }

    @Test void replacedContextAndIncompleteApisLeavePlaybackAlone() {
        var api = bridge();
        var frame = api.new Frame(0, 0, 0);
        frame.offer(api.new Emitter(1, r -> { throw new AudioContextGate.StaleContextException(); }),
                false, true, 1, 0, 0, 0);
        frame.offer(api.new Emitter(2, Runnable::run), false, true, 1, 1, 0, 0);
        frame.apply(0);
        assertEquals(List.of("2/1.0/0.0/0.0"), events);
        var missing = new SoundPhysicsBridge(Object.class, SoundPhysicsBridgeTest.class, api.category, api.sound, api.settings, EFFECTS);
        var inert = missing.new Frame(0, 0, 0);
        inert.offer(missing.new Emitter(3, Runnable::run), false, true, 1, 1, 0, 0);
        assertTrue(inert.empty());
    }

    @Test void createsDefaultsPreservesPackEditsAndBoundsInvalidValues(@TempDir Path dir) throws Exception {
        var defaults = SoundPhysicsSettings.load(dir);
        var file = dir.resolve(SoundPhysicsSettings.FILE);
        assertTrue(Files.isRegularFile(file));
        assertTrue(defaults.allows(true) && defaults.allows(false));
        assertEquals(250, defaults.intervalMs);
        assertEquals(16, defaults.maxSources);
        assertEquals(64, defaults.maxDistance);
        String pack = "# personal pack\nsoundPhysics.updateIntervalMs=1\nsoundPhysics.maxProcessingDistance=9999\n"
                + "soundPhysics.maxActiveSources=bad\nsoundPhysics.portableSpeakers=FALSE \n";
        Files.writeString(file, pack);
        var settings = SoundPhysicsSettings.load(dir);
        assertEquals(50, settings.intervalMs);
        assertEquals(512, settings.maxDistance);
        assertEquals(16, settings.maxSources);
        assertTrue(settings.allows(false));
        assertFalse(settings.allows(true));
        assertEquals(pack, Files.readString(file));
    }
}
