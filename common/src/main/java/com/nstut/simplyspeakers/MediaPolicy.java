package com.nstut.simplyspeakers;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Properties;

/** Server-side restrictions on introducing audio. Existing playback has separate controls. */
public final class MediaPolicy {
    public static final MediaPolicy SERVER = load(java.nio.file.Paths.get("config", "simplyspeakers-media.properties"));

    enum Access {
        INHERIT, EVERYONE, OPERATORS, DISABLED;

        static Access read(Properties values, String key) {
            try {
                if (!values.containsKey(key)) return INHERIT;
                Access access = valueOf(values.getProperty(key).trim().toUpperCase(Locale.ROOT));
                if (access == INHERIT) throw new IllegalArgumentException();
                return access;
            } catch (IllegalArgumentException invalid) {
                org.slf4j.LoggerFactory.getLogger("simplyspeakers").warn("Invalid {}. Disabling it.", key);
                return DISABLED;
            }
        }

        boolean allows(boolean operator) {
            return this == EVERYONE || (this == OPERATORS && operator);
        }
    }

    private final Access uploads;
    private final Access links;

    private MediaPolicy(Properties values) {
        uploads = Access.read(values, "uploadPolicy");
        links = Access.read(values, "remoteStreamPolicy");
    }

    static MediaPolicy load(Path path) {
        Properties values = new Properties();
        if (!Files.notExists(path)) {
            try (InputStream in = Files.newInputStream(path)) {
                values.load(in);
            } catch (IOException | IllegalArgumentException failure) {
                org.slf4j.LoggerFactory.getLogger("simplyspeakers").error(
                        "Cannot read media policy. Denying imports until restart.", failure);
                values.setProperty("uploadPolicy", "DISABLED");
                values.setProperty("remoteStreamPolicy", "DISABLED");
            }
        }
        return new MediaPolicy(values);
    }

    boolean uploadDisabled(boolean legacy) {
        return uploads == Access.INHERIT ? legacy : uploads == Access.DISABLED;
    }

    boolean streamingEnabled(boolean legacy) {
        return links == Access.INHERIT ? legacy : links != Access.DISABLED;
    }

    public boolean uploads(boolean operator) {
        return uploads == Access.INHERIT ? !Config.disableUpload : uploads.allows(operator);
    }

    public boolean links(boolean operator) {
        return links == Access.INHERIT ? Config.isRemoteStreamingAllowed() : links.allows(operator);
    }
}
