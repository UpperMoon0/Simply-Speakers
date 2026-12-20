package com.nstut.simplyspeakers.portable;

import com.nstut.simplyspeakers.SpeakerLink;
import com.nstut.simplyspeakers.speakers.ServerPlaybackManager;
import com.nstut.simplyspeakers.speakers.ServerSpeakerRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Server-thread routing for carriage actors. Negative X keeps these distinct from inventory tokens. */
public final class MountedSpeakers {
    private record Mount(PortableSpeakerEndpoint endpoint, PortableEmitterSnapshot pose, int tick) {}
    private static final Map<BlockPos, Mount> mounts = new HashMap<>();
    private static int next = 1;

    private MountedSpeakers() {}

    public static boolean isMounted(BlockPos pos) {
        return PortableSpeakerManager.isPortablePosition(pos) && pos.getX() < 0;
    }

    static void reset() { mounts.clear(); next = 1; }

    public static BlockPos update(ServerLevel level, BlockPos previous, UUID carriage, UUID identity,
                                  String link, Vec3 center, float yaw) {
        int tick = level.getServer().getTickCount();
        Mount old = mounts.get(previous);
        if (old != null && (!old.pose.holderId().equals(carriage) || !old.pose.identity().equals(identity)
                || old.endpoint.getLevel() != level)) return null;
        PortableSpeakerEndpoint endpoint;
        if (old == null) {
            String key = SpeakerLink.isLinkableId(link) ? "net_" + link.trim() : "internal_" + identity;
            if (ServerSpeakerRegistry.getSpeakerState(level, key) == null || next > 0x1ffffff) return null;
            BlockPos token = new BlockPos(-next++, PortableSpeakerManager.TOKEN_Y, 0);
            endpoint = PortableSpeakerManager.createEndpoint(identity, token, link);
            endpoint.setLevel(level);
        } else endpoint = old.endpoint;
        var pose = new PortableEmitterSnapshot(identity, carriage, ServerSpeakerRegistry.getDimension(level),
                center.x, center.y, center.z, yaw);
        mounts.put(endpoint.getBlockPos(), new Mount(endpoint, pose, tick));
        if (old == null) {
            endpoint.ensureServerRegistration();
            ServerPlaybackManager.onEmitterActivated(level.getServer(), ServerSpeakerRegistry.getEmitter(endpoint.location()));
        } else if (tick % 2 == 0) {
            ServerPlaybackManager.sendPortablePosition(level.getServer(), endpoint.location(), pose);
        }
        return endpoint.getBlockPos();
    }

    static PortableEmitterSnapshot snapshot(Level level, BlockPos token) {
        Mount mount = mounts.get(token);
        return mount == null || mount.endpoint.getLevel() != level ? null : mount.pose;
    }

    static PortableSpeakerEndpoint resolve(ServerPlayer player, BlockPos token) {
        Mount mount = mounts.get(token);
        if (mount == null || mount.endpoint.getLevel() != player.level()
                || player.level().getServer().getTickCount() - mount.tick > 2) return null;
        Vec3 pos = new Vec3(mount.pose.x(), mount.pose.y(), mount.pose.z());
        return player.distanceToSqr(pos) <= 64 && player.level().mayInteract(player, BlockPos.containing(pos))
                ? mount.endpoint : null;
    }

    public static void open(ServerPlayer player, BlockPos token) {
        if (!isMounted(token)) return;
        var endpoint = PortableSpeakerManager.resolve(player, token);
        if (endpoint != null) PortableSpeakerManager.sendOpen(player, endpoint);
    }

    public static void remove(BlockPos token) {
        Mount mount = mounts.remove(token);
        if (mount != null) ServerSpeakerRegistry.unregisterSpeaker(mount.endpoint.getLevel(), token);
    }

    static void expire(int tick) {
        if (mounts.isEmpty()) return;
        for (var token : new java.util.ArrayList<>(mounts.keySet())) {
            if (tick - mounts.get(token).tick > 2) remove(token);
        }
    }
}
