package com.nstut.simplyspeakers.portable;

import com.nstut.simplyspeakers.SpeakerLink;
import com.nstut.simplyspeakers.blocks.entities.ProxySpeakerBlockEntity;
import com.nstut.simplyspeakers.blocks.entities.RedstoneControllerBlockEntity;
import com.nstut.simplyspeakers.network.OpenPortableSpeakerPacketS2C;
import com.nstut.simplyspeakers.speakers.ServerPlaybackManager;
import com.nstut.simplyspeakers.speakers.ServerSpeakerRegistry;
import com.nstut.simplyspeakers.speakers.SpeakerLocation;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Server-thread routing for carriage actors. Negative X keeps these distinct from inventory tokens. */
public final class MountedSpeakers {
    public enum Kind { MAIN, PROXY, CONTROLLER }
    private record Mount(BlockEntity endpoint, PortableEmitterSnapshot pose, int tick,
                         CompoundTag data, BlockPos assemblyPos) {}
    private static final Map<BlockPos, Mount> mounts = new HashMap<>();
    private static int next = 1;

    private MountedSpeakers() {}

    public static boolean isMounted(BlockPos pos) {
        return PortableSpeakerManager.isPortablePosition(pos) && pos.getX() < 0;
    }

    static void reset() { mounts.clear(); next = 1; }

    public static final String DIMENSION = "SimplySpeakersDimension";

    // Train actors can be recreated in a new dimension without a block-placement callback.
    // A saved link only identifies a network in its own dimension.
    static void prepareDimension(ServerLevel level, CompoundTag data, Kind kind, UUID identity) {
        String dimension = ServerSpeakerRegistry.getDimension(level);
        String source = data.getString(DIMENSION);
        if (!source.isEmpty() && !dimension.equals(source)) {
            if (kind == Kind.MAIN) {
                String link = data.getString("SpeakerID");
                String standalone = "internal_" + identity;
                String key = SpeakerLink.isLinkableId(link) ? "net_" + link.trim() : standalone;
                var previous = ServerSpeakerRegistry.getSpeakerStateByFullKey(
                        ServerSpeakerRegistry.getRegistryKey(source, key));
                if (previous != null) {
                    var snapshot = previous.copy();
                    snapshot.setControllerVolume(null);
                    ServerSpeakerRegistry.updateSpeakerState(level, standalone, snapshot);
                } else {
                    ServerSpeakerRegistry.getOrCreateSpeakerState(level, standalone);
                }
            }
            data.remove("SpeakerID");
            if (kind == Kind.CONTROLLER) {
                data.remove("Network");
                data.remove("Actor");
                data.putBoolean("Proxy", false);
                data.putString("Status", "unlinked");
            }
        }
        data.putString(DIMENSION, dimension);
    }

    public static BlockPos update(ServerLevel level, BlockPos previous, UUID carriage, UUID identity,
                                  CompoundTag data, Vec3 center, float yaw) {
        return tick(level, previous, carriage, identity, data, center, yaw, null, null, Kind.MAIN, 0);
    }

    public static BlockPos tick(ServerLevel level, BlockPos previous, UUID carriage, UUID identity,
                                CompoundTag data, Vec3 center, float yaw, BlockState state, BlockPos assemblyPos,
                                Kind kind, int signal) {
        Mount old = mounts.get(previous);
        if (old != null && (!old.pose.holderId().equals(carriage) || !old.pose.identity().equals(identity))) return null;
        if (old != null && old.endpoint.getLevel() != level) {
            remove(previous);
            old = null;
        }
        BlockEntity endpoint;
        if (old == null) {
            if (next > 0x1ffffff) return null;
            prepareDimension(level, data, kind, identity);
            BlockPos token = new BlockPos(-next, PortableSpeakerManager.TOKEN_Y, 0);
            if (kind == Kind.MAIN) {
                String link = data.getString("SpeakerID");
                String key = SpeakerLink.isLinkableId(link) ? "net_" + link.trim() : "internal_" + identity;
                if (ServerSpeakerRegistry.getSpeakerState(level, key) == null) return null;
                endpoint = PortableSpeakerManager.createEndpoint(identity, token, link);
            } else {
                endpoint = kind == Kind.CONTROLLER ? new RedstoneControllerBlockEntity(token, state)
                        : new ProxySpeakerBlockEntity(token, state);
                endpoint.loadWithComponents(data.copy(), level.registryAccess());
            }
            endpoint.setLevel(level);
            next++;
        } else endpoint = old.endpoint;
        return publish(level, endpoint, carriage, identity, data, center, yaw, assemblyPos, signal, old == null);
    }

    static BlockPos publish(ServerLevel level, BlockEntity endpoint, UUID carriage, UUID identity, CompoundTag data,
                            Vec3 center, float yaw, BlockPos assemblyPos, int signal, boolean added) {
        BlockPos token = endpoint.getBlockPos();
        int tick = level.getServer().getTickCount();
        String dimension = ServerSpeakerRegistry.getDimension(level);
        var pose = new PortableEmitterSnapshot(identity, carriage, dimension, center.x, center.y, center.z, yaw);
        mounts.put(token, new Mount(endpoint, pose, tick, data, assemblyPos));
        if (endpoint instanceof RedstoneControllerBlockEntity controller) {
            controller.observeSignal(signal);
            return token;
        }
        var location = new SpeakerLocation(dimension, token.getX(), token.getY(), token.getZ());
        if (added) {
            if (endpoint instanceof PortableSpeakerEndpoint main) main.ensureServerRegistration();
            else ((ProxySpeakerBlockEntity) endpoint).ensureServerRegistration();
            var emitter = ServerSpeakerRegistry.getEmitter(location);
            if (emitter != null) ServerPlaybackManager.onEmitterActivated(level.getServer(), emitter);
        } else if (tick % 2 == 0) {
            ServerPlaybackManager.sendPortablePosition(level.getServer(), location, pose);
        }
        return token;
    }

    /** A moving controller keeps coordinates from assembly, never a transient session token in NBT. */
    public static BlockPos target(BlockPos controller, BlockPos original) {
        Mount source = mounts.get(controller);
        if (source == null) return original;
        for (Mount candidate : mounts.values()) {
            if (candidate.endpoint instanceof ProxySpeakerBlockEntity && original.equals(candidate.assemblyPos)
                    && candidate.pose.holderId().equals(source.pose.holderId())
                    && candidate.endpoint.getLevel() == source.endpoint.getLevel()) return candidate.endpoint.getBlockPos();
        }
        return original;
    }

    public static BlockEntity lookup(Level level, BlockPos pos) {
        if (!isMounted(pos)) return level.hasChunkAt(pos) ? level.getBlockEntity(pos) : null;
        Mount mount = mounts.get(pos);
        return mount != null && mount.endpoint.getLevel() == level ? mount.endpoint : null;
    }

    /** MovementContext.blockEntityData aliases the contraption's StructureBlockInfo NBT. */
    public static void save(BlockEntity endpoint) {
        Mount mount = mounts.get(endpoint.getBlockPos());
        if (mount == null || mount.endpoint != endpoint) return;
        if (endpoint instanceof PortableSpeakerEndpoint main) {
            mount.data.putString("SpeakerID", main.getSpeakerId());
        } else {
            mount.data.remove("SpeakerID");
            mount.data.merge(endpoint.getUpdateTag(endpoint.getLevel().registryAccess()));
        }
    }

    static PortableEmitterSnapshot snapshot(Level level, BlockPos token) {
        Mount mount = mounts.get(token);
        return mount == null || mount.endpoint.getLevel() != level ? null : mount.pose;
    }

    public static BlockEntity resolve(ServerPlayer player, BlockPos token) {
        Mount mount = mounts.get(token);
        if (mount == null || player == null || !player.isAlive() || player.isRemoved() || player.isSpectator()
                || mount.endpoint.getLevel() != player.level()
                || player.level().getServer().getTickCount() - mount.tick > 2) return null;
        Vec3 pos = new Vec3(mount.pose.x(), mount.pose.y(), mount.pose.z());
        return player.distanceToSqr(pos) <= 64 && player.level().mayInteract(player, BlockPos.containing(pos))
                ? mount.endpoint : null;
    }

    public static void open(ServerPlayer player, BlockPos token) {
        BlockEntity endpoint = resolve(player, token);
        if (endpoint instanceof PortableSpeakerEndpoint main) {
            PortableSpeakerManager.sendOpen(player, main);
        } else if (endpoint != null) {
            var mount = mounts.get(token);
            var tag = endpoint.getUpdateTag(player.level().registryAccess());
            tag.remove("Owner");
            tag.remove("Actor");
            OpenPortableSpeakerPacketS2C.sendToPlayer(player, new OpenPortableSpeakerPacketS2C(token,
                    mount.pose.identity(), "", mount.pose.dimension(), endpoint instanceof RedstoneControllerBlockEntity
                    ? OpenPortableSpeakerPacketS2C.CONTROLLER : OpenPortableSpeakerPacketS2C.PROXY, tag));
        }
    }

    public static void remove(BlockPos token) {
        Mount mount = mounts.remove(token);
        if (mount == null) return;
        Level level = mount.endpoint.getLevel();
        if (mount.endpoint instanceof PortableSpeakerEndpoint) ServerSpeakerRegistry.unregisterSpeaker(level, token);
        if (mount.endpoint instanceof ProxySpeakerBlockEntity proxy)
            ServerSpeakerRegistry.unregisterProxySpeaker(level, token, proxy.getSpeakerId());
        mount.endpoint.setRemoved();
    }

    static void expire(int tick) {
        if (mounts.isEmpty()) return;
        for (var token : new java.util.ArrayList<>(mounts.keySet())) {
            if (tick - mounts.get(token).tick > 2) remove(token);
        }
    }
}
