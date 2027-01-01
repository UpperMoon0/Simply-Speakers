package com.nstut.simplyspeakers;

import java.util.Properties;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ImportRosterTest {
    @Test void explicitListsAreSeparateAndDenyWins() throws Exception {
        UUID player = UUID.randomUUID(), other = UUID.randomUUID();
        Properties rules = new Properties();
        rules.setProperty("uploadPolicy", "allowlist");
        rules.setProperty("uploadAllowedUuids", " " + player + ", " + other);
        rules.setProperty("uploadDeniedUuids", other.toString());
        rules.setProperty("remoteStreamPolicy", "operators");
        rules.setProperty("remoteStreamAllowedUuids", other.toString());
        apply(rules);
        assertTrue(files(player, false));
        assertFalse(files(other, true));
        assertFalse(files(UUID.randomUUID(), true));
        assertFalse(urls(player, false));
        assertTrue(urls(other, false));
        assertTrue(urls(player, true));
        rules.setProperty("uploadPolicy", "everyone");
        rules.setProperty("remoteStreamPolicy", "disabled");
        apply(rules);
        assertFalse(files(other, false));
        assertTrue(files(player, false));
        assertFalse(urls(other, true));
        rules.setProperty("uploadDeniedUuids", "1-2-3-4-5");
        rules.setProperty("remoteStreamPolicy", "everyone");
        rules.setProperty("remoteStreamDeniedUuids", player.toString());
        apply(rules);
        assertFalse(files(player, true));
        assertFalse(urls(player, true));
        assertTrue(urls(other, false));
    }

    @org.junit.jupiter.api.io.TempDir java.nio.file.Path dir;
    private MediaPolicy policy;
    private void apply(Properties values) throws Exception {
        var path = dir.resolve("media.properties");
        try (var out = java.nio.file.Files.newOutputStream(path)) { values.store(out, null); }
        policy = MediaPolicy.load(path);
    }
    private boolean files(UUID id, boolean op) { return policy.uploads(id, op); }
    private boolean urls(UUID id, boolean op) { return policy.links(id, op); }
}
