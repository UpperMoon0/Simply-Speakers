package com.nstut.simplyspeakers.portable;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;

final class MountedBlockData {
    private MountedBlockData() {}

    static void load(BlockEntity endpoint, CompoundTag data, ServerLevel level) {
        endpoint.loadWithComponents(data, level.registryAccess());
    }

    static CompoundTag save(BlockEntity endpoint) {
        return endpoint.getUpdateTag(endpoint.getLevel().registryAccess());
    }
}
