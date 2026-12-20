package com.nstut.simplyspeakers.compat.create;

import com.nstut.simplyspeakers.blocks.BlockRegistries;
import com.nstut.simplyspeakers.portable.MountedSpeakers;
import com.simibubi.create.api.behaviour.interaction.MovingInteractionBehaviour;
import com.simibubi.create.api.behaviour.movement.MovementBehaviour;
import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import com.simibubi.create.content.contraptions.behaviour.MovementContext;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import com.nstut.simplyspeakers.portable.MountedSpeakers.Kind;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/** Loaded only when Create is installed. The server owns all actor positions and session tokens. */
final class TrainSpeakers implements MovementBehaviour {
    static void register() {
        register(BlockRegistries.SPEAKER.get(), Kind.MAIN);
        register(BlockRegistries.PROXY_SPEAKER.get(), Kind.PROXY);
        register(BlockRegistries.REDSTONE_CONTROLLER.get(), Kind.CONTROLLER);
    }

    private final Kind kind;

    private TrainSpeakers(Kind kind) { this.kind = kind; }

    private static void register(Block block, Kind kind) {
        MovementBehaviour.REGISTRY.register(block, new TrainSpeakers(kind));
        MovingInteractionBehaviour.REGISTRY.register(block, new MovingInteractionBehaviour() {
            @Override public boolean handlePlayerInteraction(Player player, InteractionHand hand, BlockPos local,
                                                              AbstractContraptionEntity entity) {
                if (!(entity instanceof CarriageContraptionEntity)) return false;
                if (player instanceof ServerPlayer serverPlayer) {
                    var actor = entity.getContraption().getActorAt(local);
                    if (actor != null && actor.getRight().temporaryData instanceof BlockPos token)
                        MountedSpeakers.open(serverPlayer, token);
                }
                return true;
            }
        });
    }

    @Override public void tick(MovementContext context) {
        // Separate guards keep javac from sharing a temporary local for Level and
        // AbstractContraptionEntity. Architectury computes frames without Create installed.
        if (!(context.world instanceof ServerLevel level) || context.position == null) return;
        net.minecraft.world.entity.Entity carriage = context.contraption.entity;
        if (!(carriage instanceof CarriageContraptionEntity)) return;
        var data = context.blockEntityData;
        if (data == null) return;
        if (kind == Kind.MAIN && !data.hasUUID("InternalStateId")) return;
        if (!context.data.hasUUID("SpeakerActor")) context.data.putUUID("SpeakerActor", java.util.UUID.randomUUID());
        var identity = kind == Kind.MAIN ? data.getUUID("InternalStateId") : context.data.getUUID("SpeakerActor");
        int signal = 0;
        if (kind == Kind.CONTROLLER) {
            var pos = BlockPos.containing(context.position);
            if (level.hasChunkAt(pos)) signal = level.getBestNeighborSignal(pos);
            net.minecraft.world.level.Level carriageWorld = context.contraption.getContraptionWorld();
            signal = Math.max(signal, carriageWorld.getBestNeighborSignal(context.localPos));
        }
        var facing = context.state.getOptionalValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING)
                .orElse(net.minecraft.core.Direction.NORTH);
        Vec3 vector = context.rotation.apply(Vec3.atLowerCornerOf(facing.getNormal()));
        float yaw = (float) Math.toDegrees(Math.atan2(-vector.x, vector.z));
        context.temporaryData = MountedSpeakers.tick(level,
                context.temporaryData instanceof BlockPos token ? token : null,
                carriage.getUUID(), identity, data, context.position, yaw, context.state,
                context.contraption.anchor.offset(context.localPos), kind, signal);
    }

    @Override public void stopMoving(MovementContext context) {
        if (context.world instanceof ServerLevel && context.temporaryData instanceof BlockPos token)
            MountedSpeakers.remove(token);
        context.temporaryData = null;
    }
}
