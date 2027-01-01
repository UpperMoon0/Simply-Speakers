package com.nstut.simplyspeakers.permissions;

import java.util.*;

/** Server-side lookup only. Persist the original party id, never a copy of its members. */
public final class SpeakerTeams {
    private SpeakerTeams() {}
    private static volatile Map<UUID,String> minecraft = Map.of();

    public static void update(Map<UUID,String> teams) {
        minecraft = Map.copyOf(teams);
    }

    public static List<String> choices(UUID player) {
        List<String> keys = new ArrayList<>();
        if (player == null) return keys;
        String team = minecraft.get(player);
        if (team != null && team.length() <= 64) keys.add("Minecraft/" + team);
        String party = FtbParties.forPlayer(player);
        if (!party.isEmpty()) keys.add(party);
        return keys;
    }

    public static boolean includes(String key, UUID player) {
        if (player == null) return false;
        if (key.startsWith("Minecraft/")) return key.substring(10).equals(minecraft.get(player));
        return key.startsWith("FTB/") && FtbParties.members(key).contains(player);
    }

    public static String label(String key) {
        return key.startsWith("FTB/") ? FtbParties.name(key) : key.substring(10);
    }
}
