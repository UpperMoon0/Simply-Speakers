package com.nstut.simplyspeakers;

import java.util.HashSet;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;

/** One server-owned operation. Denials always take precedence over grants. */
final class ImportRoster {
    private final Set<UUID> allowed = new HashSet<>();
    private final Set<UUID> denied = new HashSet<>();
    final boolean valid;

    ImportRoster(Properties properties, String prefix) {
        boolean ok = true;
        try {
            read(properties, prefix + "AllowedUuids", allowed);
            read(properties, prefix + "DeniedUuids", denied);
        } catch (IllegalArgumentException invalid) {
            System.err.println("Invalid UUID list for " + prefix + ". Disabling this operation.");
            ok = false;
        }
        valid = ok;
    }

    private static void read(Properties p, String key, Set<UUID> ids) {
        String value = p.getProperty(key, "").trim();
        if (value.isEmpty()) return;
        for (String token : value.split(",", -1)) {
            String text = token.trim();
            UUID id = UUID.fromString(text);
            if (!id.toString().equalsIgnoreCase(text)) throw new IllegalArgumentException(key);
            ids.add(id);
        }
    }

    boolean permits(UUID player, boolean baseline, boolean grantsEnabled) {
        return valid && !denied.contains(player) && (baseline || grantsEnabled && allowed.contains(player));
    }

    String summary() {
        return valid ? " (allow " + allowed.size() + ", deny " + denied.size() + ")" : " (invalid list, disabled)";
    }
}
