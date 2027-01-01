package com.nstut.simplyspeakers;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Properties;

/** Server-side restrictions on introducing audio. Existing playback has separate controls. */
public final class MediaPolicy {
    private static final Path PATH = java.nio.file.Paths.get("config", "simplyspeakers-media.properties");
    public static volatile MediaPolicy SERVER = load(PATH);

    public static boolean reload() {
        SERVER = load(PATH, true);
        Config.reapplyMediaPolicy();
        return SERVER.valid;
    }

    enum Access {
        INHERIT, EVERYONE, OPERATORS, ALLOWLIST, DISABLED;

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

    private final ImportRoster files, streams;
    private final boolean valid;

    private MediaPolicy(Properties values) {
        files = new ImportRoster(values, "upload");
        streams = new ImportRoster(values, "remoteStream");
        uploads = Access.read(values, "uploadPolicy");
        links = Access.read(values, "remoteStreamPolicy");
        valid = files.valid && streams.valid && !values.containsKey("internal.readFailure")
                && (uploads != Access.DISABLED || "DISABLED".equalsIgnoreCase(values.getProperty("uploadPolicy", "").trim()))
                && (links != Access.DISABLED || "DISABLED".equalsIgnoreCase(values.getProperty("remoteStreamPolicy", "").trim()));
    }

    static MediaPolicy load(Path path) {
        return load(path, false);
    }

    private static MediaPolicy load(Path path, boolean reload) {
        Properties values = new Properties();
        if (reload || !Files.notExists(path, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
            try (InputStream in = Files.newInputStream(path)) {
                values.load(in);
            } catch (IOException | IllegalArgumentException | SecurityException failure) {
                org.slf4j.LoggerFactory.getLogger("simplyspeakers").error(
                        "Cannot read media policy. Denying imports until a successful reload or restart.", failure);
                values.setProperty("internal.readFailure", "true");
                values.setProperty("uploadPolicy", "DISABLED");
                values.setProperty("remoteStreamPolicy", "DISABLED");
            }
        }
        return new MediaPolicy(values);
    }

    boolean uploadDisabled(boolean legacy) {
        return !files.valid || (uploads == Access.INHERIT ? legacy : uploads == Access.DISABLED);
    }

    boolean streamingEnabled(boolean legacy) {
        return streams.valid && (links == Access.INHERIT ? legacy : links != Access.DISABLED);
    }

    public boolean uploads(boolean operator) { return uploads(null, operator); }
    public boolean links(boolean operator) { return links(null, operator); }

    public boolean uploads(java.util.UUID player, boolean operator) {
        boolean baseline = uploads == Access.INHERIT ? !Config.disableUpload : uploads.allows(operator);
        return files.permits(player, baseline, uploads == Access.ALLOWLIST || uploads == Access.OPERATORS);
    }

    public boolean links(java.util.UUID player, boolean operator) {
        boolean baseline = links == Access.INHERIT ? Config.isRemoteStreamingAllowed() : links.allows(operator);
        return streams.permits(player, baseline, links == Access.ALLOWLIST || links == Access.OPERATORS);
    }

    public String summary() {
        return "Files " + (uploads == Access.INHERIT ? (Config.disableUpload ? "DISABLED" : "EVERYONE") : uploads)
                + files.summary() + ", streams " + (links == Access.INHERIT ?
                (Config.isRemoteStreamingAllowed() ? "EVERYONE" : "DISABLED") : links) + streams.summary();
    }
}
