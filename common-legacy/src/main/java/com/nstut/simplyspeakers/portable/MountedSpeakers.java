package com.nstut.simplyspeakers.portable;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * 1.12.2 and 1.16.5 have no Create trains. Resolve controller targets only in
 * loaded world chunks. Handheld sessions stay with PortableSpeakerManager.
 */
public final class MountedSpeakers {
    public static final String DIMENSION = "SimplySpeakersDimension";

    private MountedSpeakers() {}

    public static BlockPos target(BlockPos controller, BlockPos original) { return original; }

    public static BlockEntity lookup(Level level, BlockPos pos) {
        return level != null && pos != null && level.hasChunkAt(pos) ? level.getBlockEntity(pos) : null;
    }

    public static boolean isMounted(BlockPos pos) { return false; }
    public static BlockEntity resolve(ServerPlayer player, BlockPos pos) { return null; }
    public static PortableEmitterSnapshot snapshot(Level level, BlockPos pos) { return null; }
    public static void save(BlockEntity endpoint) { throw new IllegalStateException("No mounted endpoints"); }
    public static void open(ServerPlayer player, BlockPos pos) { throw new IllegalStateException("No mounted endpoints"); }
    static void reset() {}
    static void expire(int tick) {}
}
