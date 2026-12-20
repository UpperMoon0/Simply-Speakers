package com.nstut.simplyspeakers.network;

import com.nstut.simplyspeakers.SimplySpeakers;
import dev.architectury.networking.NetworkManager;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

/**
 * Client -> server report that a direct HTTP(S) audio stream reached natural EOF.
 * The report carries the server-assigned shared-state key and playback session
 * generation from the originating {@code PlayAudioPacketS2C}. The server honors
 * it only when the reporter is a subscribed player of the referenced state,
 * which must currently be playing the reported (non-looping) URL track with the
 * reported generation, before advancing its playlist or stopping playback.
 */
public class RemoteStreamEofPacketC2S implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<RemoteStreamEofPacketC2S> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(SimplySpeakers.MOD_ID, "remote_stream_eof"));

    public static final StreamCodec<RegistryFriendlyByteBuf, RemoteStreamEofPacketC2S> STREAM_CODEC =
            StreamCodec.of(RemoteStreamEofPacketC2S::encode, RemoteStreamEofPacketC2S::decode);

    private final String fullStateKey;
    private final int playbackGeneration;
    private final String audioId;

    public RemoteStreamEofPacketC2S(String fullStateKey, int playbackGeneration, String audioId) {
        this.fullStateKey = fullStateKey != null ? com.nstut.simplyspeakers.SpeakerLink.reportKey(fullStateKey) : "";
        this.playbackGeneration = playbackGeneration;
        this.audioId = audioId != null ? audioId : "";
    }

    public static void encode(RegistryFriendlyByteBuf buffer, RemoteStreamEofPacketC2S packet) {
        buffer.writeUtf(packet.fullStateKey, 512);
        buffer.writeVarInt(packet.playbackGeneration);
        buffer.writeUtf(packet.audioId);
    }

    public static RemoteStreamEofPacketC2S decode(RegistryFriendlyByteBuf buffer) {
        return new RemoteStreamEofPacketC2S(buffer.readUtf(512), buffer.readVarInt(), buffer.readUtf());
    }

    public static void handle(RemoteStreamEofPacketC2S packet, NetworkManager.PacketContext context) {
        ServerPlayer player = (ServerPlayer) context.getPlayer();
        context.queue(() -> {
            com.nstut.simplyspeakers.speakers.ServerPlaybackManager.handleRemoteStreamEofReport(player, packet.fullStateKey, packet.playbackGeneration, packet.audioId);
        });
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
