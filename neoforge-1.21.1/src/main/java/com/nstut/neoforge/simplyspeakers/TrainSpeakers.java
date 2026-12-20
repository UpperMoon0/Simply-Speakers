package com.nstut.neoforge.simplyspeakers;

import com.nstut.simplyspeakers.blocks.BlockRegistries;
import com.nstut.simplyspeakers.portable.MountedSpeakers;
import com.simibubi.create.api.behaviour.interaction.MovingInteractionBehaviour;
import com.simibubi.create.api.behaviour.movement.MovementBehaviour;
import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import com.simibubi.create.content.contraptions.behaviour.MovementContext;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/** Loaded only when Create is installed. The server owns all actor positions and session tokens. */
final class TrainSpeakers implements MovementBehaviour {
    static void register() {
        MovementBehaviour.REGISTRY.register(BlockRegistries.SPEAKER.get(), new TrainSpeakers());
        MovingInteractionBehaviour.REGISTRY.register(BlockRegistries.SPEAKER.get(), new MovingInteractionBehaviour() {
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
        if (!(context.world instanceof ServerLevel level) || context.position == null
                || !(context.contraption.entity instanceof CarriageContraptionEntity train)) return;
        var data = context.blockEntityData;
        if (data == null || !data.hasUUID("InternalStateId")) return;
        var facing = context.state.getOptionalValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING)
                .orElse(net.minecraft.core.Direction.NORTH);
        Vec3 vector = context.rotation.apply(Vec3.atLowerCornerOf(facing.getNormal()));
        float yaw = (float) Math.toDegrees(Math.atan2(-vector.x, vector.z));
        context.temporaryData = MountedSpeakers.update(level,
                context.temporaryData instanceof BlockPos token ? token : null,
                train.getUUID(), data.getUUID("InternalStateId"), data.getString("SpeakerID"), context.position, yaw);
    }

    @Override public void stopMoving(MovementContext context) {
        if (context.world instanceof ServerLevel && context.temporaryData instanceof BlockPos token)
            MountedSpeakers.remove(token);
        context.temporaryData = null;
    }
}
