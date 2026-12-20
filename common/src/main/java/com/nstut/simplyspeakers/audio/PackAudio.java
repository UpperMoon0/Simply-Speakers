package com.nstut.simplyspeakers.audio;

import com.nstut.simplyspeakers.Config;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Predicate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Local administrator provisioning. File identity is stable across copies of a map. */
public final class PackAudio {
    private static final Logger LOG = LoggerFactory.getLogger("simplyspeakers");
    private PackAudio() {}

    public interface Installer {
        void install(String id, String filename, Path file, float seconds) throws IOException;
    }

    public static void seed(Path pack, Path library, Predicate<String> known, Installer installer) throws IOException {
        if (!Files.isDirectory(pack, LinkOption.NOFOLLOW_LINKS)) return;
        try (var entries = Files.newDirectoryStream(pack)) {
            for (Path source : entries) {
                String name = source.getFileName().toString().toLowerCase(Locale.ROOT);
                if (!name.matches("[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}[.](wav|mp3|m4a)")) continue;
                String id = UUID.fromString(name.substring(0, 36)).toString();
                if (known.test(id) || !Files.isRegularFile(source, LinkOption.NOFOLLOW_LINKS)) continue;
                Path target = library.resolve(name);
                if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) continue;
                try {
                    if (Files.size(source) > Config.MAX_FILE_SIZE) continue;
                    float duration = AudioDurationCalculator.calculateDurationSeconds(source);
                    if (!(duration > 0)) {
                        LOG.warn("Ignoring invalid pack audio {}", name);
                        continue;
                    }
                    Files.copy(source, target);
                    try {
                        installer.install(id, name, target, duration);
                    } catch (IOException | RuntimeException error) {
                        Files.deleteIfExists(target);
                        throw error;
                    }
                } catch (IOException error) {
                    LOG.warn("Could not provision pack audio {}", name, error);
                }
            }
        }
    }
}
