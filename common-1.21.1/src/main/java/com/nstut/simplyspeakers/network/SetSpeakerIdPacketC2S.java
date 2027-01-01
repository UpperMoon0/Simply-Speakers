package com.nstut.simplyspeakers.network;

import com.nstut.simplyspeakers.portable.MountedSpeakers;
import com.nstut.simplyspeakers.SimplySpeakers;
import com.nstut.simplyspeakers.blocks.entities.SpeakerBlockEntity;
import com.nstut.simplyspeakers.blocks.entities.ProxySpeakerBlockEntity;
import dev.architectury.networking.NetworkManager;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

public class SetSpeakerIdPacketC2S implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<SetSpeakerIdPacketC2S> TYPE = 
        new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(SimplySpeakers.MOD_ID, "set_speaker_id"));
    
    public static final StreamCodec<RegistryFriendlyByteBuf, SetSpeakerIdPacketC2S> STREAM_CODEC = 
        StreamCodec.of(SetSpeakerIdPacketC2S::encode, SetSpeakerIdPacketC2S::decode);

    private final BlockPos blockPos;
    private final String speakerId;

    public SetSpeakerIdPacketC2S(BlockPos blockPos, String speakerId) {
        this.blockPos = blockPos;
        this.speakerId = speakerId;
    }

    public static void encode(RegistryFriendlyByteBuf buffer, SetSpeakerIdPacketC2S packet) {
        buffer.writeBlockPos(packet.blockPos);
        buffer.writeUtf(packet.speakerId);
    }

    public static SetSpeakerIdPacketC2S decode(RegistryFriendlyByteBuf buffer) {
        return new SetSpeakerIdPacketC2S(buffer.readBlockPos(), buffer.readUtf());
    }

    public static void handle(SetSpeakerIdPacketC2S packet, NetworkManager.PacketContext context) {
        ServerPlayer player = (ServerPlayer) context.getPlayer();
        context.queue(() -> {
            if (!SpeakerPacketSecurity.canRelinkSpeaker(player, packet.blockPos, packet.speakerId)) {
                return;
            }

            ServerLevel level = player.serverLevel();
            // Handle both speaker block entity types
            if (SpeakerPacketSecurity.resolveTarget(player, packet.blockPos) instanceof SpeakerBlockEntity speaker) {
                speaker.setSpeakerId(packet.speakerId);
                // A relink can change settings without changing the open screen's position.
                com.nstut.simplyspeakers.SpeakerState state = speaker.getSpeakerState();
                if (state != null) {
                    SpeakerStateUpdatePacketS2C update = new SpeakerStateUpdatePacketS2C(
                            speaker.getBlockPos(), speaker.getSpeakerId(), "update", state.getAudioId(),
                            state.getAudioFilename(), state.getPlaybackStartTick(), state.isPlaybackLooping(),
                            speaker.getFullStateKey()).withSettings(state);
                    NetworkManager.sendToPlayer(player, update);
                }
                if (MountedSpeakers.isMounted(packet.blockPos)) MountedSpeakers.open(player, packet.blockPos);
            } else if (SpeakerPacketSecurity.resolveTarget(player, packet.blockPos) instanceof ProxySpeakerBlockEntity proxySpeaker) {
                proxySpeaker.setSpeakerId(packet.speakerId);
            }
        });
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
