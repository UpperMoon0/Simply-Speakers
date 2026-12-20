package com.nstut.simplyspeakers.client;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Properties;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Local pack defaults. Never synchronized by the server or rewritten by the listening UI. */
final class SoundPhysicsSettings {
    static final String FILE = "simplyspeakers-sound-physics.properties";
    final boolean enabled, placed, portable;
    final int intervalMs, maxSources, maxDistance;

    SoundPhysicsSettings(Properties values) {
        enabled = flag(values, "enabled");
        placed = flag(values, "placedSpeakers");
        portable = flag(values, "portableSpeakers");
        intervalMs = number(values, "updateIntervalMs", 250, 50, 5000);
        maxSources = number(values, "maxActiveSources", 16, 0, 256);
        maxDistance = number(values, "maxProcessingDistance", 64, 1, 512);
    }

    boolean allows(boolean handheld) {
        return enabled && maxSources > 0 && (handheld ? portable : placed);
    }

    private static boolean flag(Properties values, String name) {
        return !"false".equalsIgnoreCase(values.getProperty("soundPhysics." + name, "true").trim());
    }

    private static int number(Properties values, String name, int fallback, int min, int max) {
        try {
            int value = Integer.parseInt(values.getProperty("soundPhysics." + name, "").trim());
            return Math.max(min, Math.min(max, value));
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    static SoundPhysicsSettings load(Path directory) {
        Path file = directory.resolve(FILE);
        Properties values = new Properties();
        try {
            if (Files.notExists(file)) {
                Files.createDirectories(directory);
                SoundPhysicsSettings defaults = new SoundPhysicsSettings(values);
                values.setProperty("soundPhysics.enabled", Boolean.toString(defaults.enabled));
                values.setProperty("soundPhysics.placedSpeakers", Boolean.toString(defaults.placed));
                values.setProperty("soundPhysics.portableSpeakers", Boolean.toString(defaults.portable));
                values.setProperty("soundPhysics.updateIntervalMs", Integer.toString(defaults.intervalMs));
                values.setProperty("soundPhysics.maxActiveSources", Integer.toString(defaults.maxSources));
                values.setProperty("soundPhysics.maxProcessingDistance", Integer.toString(defaults.maxDistance));
                try (OutputStream output = Files.newOutputStream(file, StandardOpenOption.CREATE_NEW)) {
                    values.store(output, "Client only. Restart after changes. Interval 50-5000 ms, sources 0-256, distance 1-512 blocks.");
                }
                return defaults;
            }
            try (InputStream input = Files.newInputStream(file)) {
                values.load(input);
            }
            return new SoundPhysicsSettings(values);
        } catch (IOException | IllegalArgumentException | SecurityException ex) {
            Logger.getLogger("simplyspeakers").log(Level.WARNING, "Using Sound Physics defaults for " + file, ex);
            return new SoundPhysicsSettings(new Properties());
        }
    }
}
