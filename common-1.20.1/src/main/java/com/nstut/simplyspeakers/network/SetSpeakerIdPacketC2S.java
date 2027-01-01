package com.nstut.simplyspeakers.network;

import com.nstut.simplyspeakers.blocks.entities.SpeakerBlockEntity;
import com.nstut.simplyspeakers.blocks.entities.ProxySpeakerBlockEntity;
import dev.architectury.networking.NetworkManager;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.function.Supplier;

public class SetSpeakerIdPacketC2S {
    private final BlockPos blockPos;
    private final String speakerId;

    public SetSpeakerIdPacketC2S(BlockPos blockPos, String speakerId) {
        this.blockPos = blockPos;
        this.speakerId = speakerId;
    }

    public SetSpeakerIdPacketC2S(FriendlyByteBuf buf) {
        this.blockPos = buf.readBlockPos();
        this.speakerId = buf.readUtf();
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeBlockPos(blockPos);
        buf.writeUtf(speakerId);
    }

    public static void handle(SetSpeakerIdPacketC2S pkt, Supplier<NetworkManager.PacketContext> ctxSupplier) {
        NetworkManager.PacketContext context = ctxSupplier.get();
        ServerPlayer player = (ServerPlayer) context.getPlayer();
        context.queue(() -> {
            if (!SpeakerPacketSecurity.canRelinkSpeaker(player, pkt.blockPos, pkt.speakerId)) {
                return;
            }

            ServerLevel level = player.serverLevel();
            // Handle both speaker block entity types
            if (SpeakerPacketSecurity.resolveTarget(player, pkt.blockPos) instanceof SpeakerBlockEntity speaker) {
                speaker.setSpeakerId(pkt.speakerId);
                // A relink can change settings without changing the open screen's position.
                com.nstut.simplyspeakers.SpeakerState state = speaker.getSpeakerState();
                if (state != null) {
                    SpeakerStateUpdatePacketS2C update = new SpeakerStateUpdatePacketS2C(
                            speaker.getBlockPos(), speaker.getSpeakerId(), "update", state.getAudioId(),
                            state.getAudioFilename(), state.getPlaybackStartTick(), state.isPlaybackLooping(),
                            speaker.getFullStateKey()).withSettings(state);
                    PacketRegistries.CHANNEL.sendToPlayer(player, update);
                }
                if (com.nstut.simplyspeakers.portable.MountedSpeakers.isMounted(pkt.blockPos))
                    com.nstut.simplyspeakers.portable.MountedSpeakers.open(player, pkt.blockPos);
            } else if (SpeakerPacketSecurity.resolveTarget(player, pkt.blockPos) instanceof ProxySpeakerBlockEntity proxySpeaker) {
                proxySpeaker.setSpeakerId(pkt.speakerId);
            }
        });
    }
}