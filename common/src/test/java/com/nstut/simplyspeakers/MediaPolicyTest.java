package com.nstut.simplyspeakers;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class MediaPolicyTest {
    @Test void integratedServerReappliesPolicyBeforeBroadcast(@TempDir Path dir) throws Exception {
        var saved = MediaPolicy.SERVER;
        try {
            Config.applyServerConfig(64, false, 5242880, false);
            MediaPolicy.SERVER = MediaPolicy.load(Files.writeString(dir.resolve("rules"),
                    "uploadPolicy=DISABLED\nremoteStreamPolicy=EVERYONE"));
            Config.reapplyMediaPolicy();
            assertTrue(Config.disableUpload);
            assertTrue(Config.allowRemoteStreams);
        } finally {
            MediaPolicy.SERVER = saved;
            Config.reapplyMediaPolicy();
            Config.restoreLocalConfig();
        }
    }
    @Test void explicitPolicyOverridesLegacySwitchesAndMissingValuesInherit(@TempDir Path dir) throws Exception {
        Path path = dir.resolve("media.properties");
        boolean disabled = Config.disableUpload, streaming = Config.allowRemoteStreams;
        try {
            Config.disableUpload = false;
            Config.allowRemoteStreams = true;
            MediaPolicy defaults = MediaPolicy.load(path);
            assertTrue(defaults.uploads(false));
            assertTrue(defaults.links(false));
            Files.writeString(path, "uploadPolicy=operators\nremoteStreamPolicy=disabled");
            MediaPolicy local = MediaPolicy.load(path);
            assertFalse(local.uploads(false));
            assertTrue(local.uploads(true));
            assertFalse(local.links(true));
            Files.writeString(path, "uploadPolicy=typo\nremoteStreamPolicy=OPERATORS");
            MediaPolicy remote = MediaPolicy.load(path);
            assertFalse(remote.uploads(true));
            assertFalse(remote.links(false));
            assertTrue(remote.links(true));
            Config.disableUpload = true;
            Config.allowRemoteStreams = false;
            assertFalse(defaults.uploads(true));
            assertFalse(defaults.links(true));
            assertTrue(local.uploads(true));
            assertTrue(remote.links(true));
            assertFalse(local.uploadDisabled(true));
            assertFalse(local.streamingEnabled(true));
            assertTrue(remote.streamingEnabled(false));
            assertTrue(remote.uploadDisabled(false));
        } finally {
            Config.disableUpload = disabled;
            Config.allowRemoteStreams = streaming;
        }
    }
}
