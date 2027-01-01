package com.nstut.simplyspeakers.permissions;

import java.lang.reflect.Method;
import java.util.*;

/** Optional server bridge. Cache API signatures only, never managers, teams or membership. */
public final class FtbParties {
    private static final String API = "dev.ftb.mods.ftbteams.api.";
    private static final Adapter ADAPTER = discover();

    private FtbParties() {}

    private static final class Adapter {
        final Method api, loaded, manager, byPlayer, byId, party, id, name, members;

        Adapter() throws ReflectiveOperationException {
            ClassLoader loader = FtbParties.class.getClassLoader();
            api = Class.forName(API + "FTBTeamsAPI", false, loader).getMethod("api");
            loaded = api.getReturnType().getMethod("isManagerLoaded");
            manager = api.getReturnType().getMethod("getManager");
            Class<?> registry = Class.forName(API + "TeamManager", false, loader);
            byPlayer = registry.getMethod("getTeamForPlayerID", UUID.class);
            byId = registry.getMethod("getTeamByID", UUID.class);
            Class<?> team = Class.forName(API + "Team", false, loader);
            party = team.getMethod("isPartyTeam");
            id = team.getMethod("getId");
            name = team.getMethod("getShortName");
            members = team.getMethod("getMembers");
        }

        Object resolve(UUID key, boolean player) throws ReflectiveOperationException {
            Object instance = api.invoke(null);
            if (!Boolean.TRUE.equals(loaded.invoke(instance))) return null;
            Object team = ((Optional<?>) (player ? byPlayer : byId).invoke(manager.invoke(instance), key)).orElse(null);
            return team != null && Boolean.TRUE.equals(party.invoke(team)) ? team : null;
        }
    }

    private static Adapter discover() {
        try { return new Adapter(); }
        catch (ReflectiveOperationException | LinkageError | RuntimeException unavailable) { return null; }
    }

    public static String forPlayer(UUID player) {
        if (ADAPTER == null || player == null) return "";
        try {
            Object team = ADAPTER.resolve(player, true);
            if (team != null) return "FTB/" + (UUID) ADAPTER.id.invoke(team);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException unavailable) { }
        return "";
    }

    public static String name(String key) {
        if (ADAPTER == null || !key.startsWith("FTB/")) return "";
        try {
            Object team = ADAPTER.resolve(UUID.fromString(key.substring(4)), false);
            if (team != null) {
                String value = ((String) ADAPTER.name.invoke(team)).replaceAll("[\\p{Cntrl}§]", "").trim();
                return value.substring(0, Math.min(48, value.length()));
            }
        } catch (ReflectiveOperationException | LinkageError | RuntimeException unavailable) { }
        return "";
    }

    public static Set<UUID> members(String key) {
        if (ADAPTER != null && key.startsWith("FTB/")) try {
            Object team = ADAPTER.resolve(UUID.fromString(key.substring(4)), false);
            if (team != null) {
                Set<UUID> result = new HashSet<>();
                for (Object id : (Collection<?>) ADAPTER.members.invoke(team))
                    if (id instanceof UUID) result.add((UUID) id);
                return result;
            }
        } catch (ReflectiveOperationException | LinkageError | RuntimeException unavailable) { }
        return Collections.emptySet();
    }
}
