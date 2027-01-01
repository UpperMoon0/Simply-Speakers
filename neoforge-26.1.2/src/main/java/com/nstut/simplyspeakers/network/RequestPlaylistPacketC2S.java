package com.nstut.simplyspeakers.network;

import com.nstut.simplyspeakers.SimplySpeakers;
import com.nstut.simplyspeakers.SpeakerState;
import com.nstut.simplyspeakers.blocks.entities.SpeakerBlockEntity;
import com.nstut.simplyspeakers.playlist.Playlist;
import com.nstut.simplyspeakers.playlist.PlaylistTrack;
import dev.architectury.networking.NetworkManager;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.List;

/** Client -> server request to fetch a speaker block's current playlist. */
public class RequestPlaylistPacketC2S implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<RequestPlaylistPacketC2S> TYPE =
        new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(SimplySpeakers.MOD_ID, "request_playlist"));

    public static final StreamCodec<RegistryFriendlyByteBuf, RequestPlaylistPacketC2S> STREAM_CODEC =
        StreamCodec.of(RequestPlaylistPacketC2S::encode, RequestPlaylistPacketC2S::decode);

    private final BlockPos pos;

    public RequestPlaylistPacketC2S(BlockPos pos) {
        this.pos = pos;
    }

    public static void encode(RegistryFriendlyByteBuf buffer, RequestPlaylistPacketC2S packet) {
        buffer.writeBlockPos(packet.pos);
    }

    public static RequestPlaylistPacketC2S decode(RegistryFriendlyByteBuf buffer) {
        return new RequestPlaylistPacketC2S(buffer.readBlockPos());
    }

    public static void handle(RequestPlaylistPacketC2S packet, NetworkManager.PacketContext context) {
        ServerPlayer player = (ServerPlayer) context.getPlayer();
        context.queue(() -> {
            if (!SpeakerPacketSecurity.canModify(player, packet.pos)) return;
            var target = SpeakerPacketSecurity.resolveTarget(player, packet.pos);
            if (target instanceof com.nstut.simplyspeakers.blocks.entities.ProxySpeakerBlockEntity proxy) {
                PlaylistSyncPacketS2C.sendProxyRights(player, packet.pos, proxy.getSpeakerState());
                return;
            }
            if (!(target instanceof SpeakerBlockEntity speaker)) return;
            if(!SpeakerPacketSecurity.canControlSpeaker(player,packet.pos)
                    && !com.nstut.simplyspeakers.SpeakerPermissions.canManage(speaker.getSpeakerState(),player.getUUID(),player.level().getServer().getPlayerList().isOp(player.nameAndId()))) {
                // A listener only needs the current policy. Do not assemble private playlist data.
                PlaylistSyncPacketS2C.sendToPlayer(player, new PlaylistSyncPacketS2C(packet.pos,
                        speaker.getFullStateKey(), java.util.List.of(), java.util.List.of(), -1, false, 0, -1, false));
                return;
            }
            sendSnapshot(player, speaker, packet.pos);
        });
    }

    private static void sendSnapshot(ServerPlayer player, SpeakerBlockEntity speaker, BlockPos pos) {
        SpeakerState state = speaker.getSpeakerState();
        if (state == null) return;
        PlaylistSyncPacketS2C.sendToPlayer(player, PlaylistSyncPacketS2C.fromState(pos, speaker.getFullStateKey(), state, player.level().getGameTime(), com.nstut.simplyspeakers.SimplySpeakers.getAudioFileManager()));
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}