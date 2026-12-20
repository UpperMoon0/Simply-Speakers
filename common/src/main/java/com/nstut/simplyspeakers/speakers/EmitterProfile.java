package com.nstut.simplyspeakers.speakers;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import org.slf4j.LoggerFactory;

/** Operator-provisioned emitter overrides. Network identity remains at the physical block. */
public record EmitterProfile(SpeakerLocation origin, boolean restartLoop) {
    private static final EmitterProfile DEFAULT = new EmitterProfile(null, false);
    private static final Map<SpeakerLocation, EmitterProfile> PROFILES =
            load(java.nio.file.Paths.get("config", "simplyspeakers-emitters.csv"));

    public static EmitterProfile at(SpeakerLocation location) {
        return PROFILES.getOrDefault(location, DEFAULT);
    }

    static Map<SpeakerLocation, EmitterProfile> load(Path path) {
        Map<SpeakerLocation, EmitterProfile> profiles = new HashMap<>();
        if (!Files.isRegularFile(path)) return profiles;
        try (var lines = Files.newBufferedReader(path)) {
            String line;
            int number = 0;
            while ((line = lines.readLine()) != null) {
                number++;
                if (line.trim().isEmpty() || line.trim().startsWith("#")) continue;
                try {
                    String[] values = line.split(",", -1);
                    for (int i = 0; i < values.length; i++) values[i] = values[i].trim();
                    if (values.length != 8 || values[0].isEmpty()) throw new IllegalArgumentException();
                    SpeakerLocation source = location(values, 1);
                    SpeakerLocation target = values[4].isEmpty() && values[5].isEmpty() && values[6].isEmpty()
                            ? null : location(values, 4);
                    if (!values[7].equals("true") && !values[7].equals("false"))
                        throw new IllegalArgumentException();
                    profiles.put(source, new EmitterProfile(target, Boolean.parseBoolean(values[7])));
                } catch (IllegalArgumentException error) {
                    LoggerFactory.getLogger("simplyspeakers").warn("Ignoring invalid emitter profile at line {}", number);
                }
            }
        } catch (IOException error) {
            LoggerFactory.getLogger("simplyspeakers").warn("Cannot read emitter profiles", error);
            profiles.clear();
        }
        return profiles;
    }

    private static SpeakerLocation location(String[] row, int offset) {
        int x = Integer.parseInt(row[offset]);
        int y = Integer.parseInt(row[offset + 1]);
        int z = Integer.parseInt(row[offset + 2]);
        if (Math.abs((long) x) > 30000000 || Math.abs((long) z) > 30000000 || y < -2048 || y > 2047)
            throw new IllegalArgumentException();
        return new SpeakerLocation(row[0], x, y, z);
    }
}
