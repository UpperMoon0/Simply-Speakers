package com.nstut.simplyspeakers.network;

import com.nstut.simplyspeakers.SpeakerLink;
import com.nstut.simplyspeakers.SimplySpeakers;
import dev.architectury.networking.NetworkManager;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Opens the same player screen for a server-authorized inventory endpoint. */
public final class OpenPortableSpeakerPacketS2C implements CustomPacketPayload {
    public static final Type<OpenPortableSpeakerPacketS2C> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(SimplySpeakers.MOD_ID, "open_portable_speaker"));
    public static final StreamCodec<RegistryFriendlyByteBuf, OpenPortableSpeakerPacketS2C> STREAM_CODEC = StreamCodec.of(OpenPortableSpeakerPacketS2C::encode, OpenPortableSpeakerPacketS2C::decode);
    public static final int MAIN = 0, PROXY = 1, CONTROLLER = 2;
    private final int kind;
    private final CompoundTag data;
    public int getKind() { return kind; }
    public CompoundTag getData() { return data; }
    private final BlockPos pos;
    private final UUID identity;
    private final String speakerId;
    private final String fullStateKey;

    public OpenPortableSpeakerPacketS2C(BlockPos pos, UUID identity, String speakerId, String fullStateKey) {
        this(pos, identity, speakerId, fullStateKey, MAIN, null);
    }

    public OpenPortableSpeakerPacketS2C(BlockPos pos, UUID identity, String speakerId, String fullStateKey,
                                       int kind, CompoundTag data) {
        this.kind = kind;
        this.data = data;
        this.pos = pos.immutable();
        this.identity = identity;
        this.speakerId = speakerId == null ? "" : speakerId;
        this.fullStateKey = fullStateKey;
    }
    public static void encode(RegistryFriendlyByteBuf buffer, OpenPortableSpeakerPacketS2C packet) {
        buffer.writeBlockPos(packet.pos);
        buffer.writeUUID(packet.identity);
        buffer.writeUtf(packet.speakerId, SpeakerLink.SAVED_ID_LIMIT);
        buffer.writeUtf(packet.fullStateKey, SpeakerLink.SAVED_KEY_LIMIT);
        buffer.writeByte(packet.kind);
        if (packet.kind != MAIN) buffer.writeNbt(packet.data);
    }
    public static OpenPortableSpeakerPacketS2C decode(RegistryFriendlyByteBuf buffer) {
        var pos = buffer.readBlockPos();
        var id = buffer.readUUID();
        String link = buffer.readUtf(SpeakerLink.SAVED_ID_LIMIT), key = buffer.readUtf(SpeakerLink.SAVED_KEY_LIMIT);
        int kind = buffer.readUnsignedByte();
        if (kind > CONTROLLER) throw new IllegalArgumentException("Invalid mounted block");
        return new OpenPortableSpeakerPacketS2C(pos, id, link, key, kind, kind == MAIN ? null : buffer.readNbt());
    }
    public static void handle(OpenPortableSpeakerPacketS2C packet, NetworkManager.PacketContext context) {
        context.queue(() -> com.nstut.simplyspeakers.client.ClientPortableSpeakerPackets.open(packet));
    }
    public static void sendToPlayer(ServerPlayer player, OpenPortableSpeakerPacketS2C packet) { NetworkManager.sendToPlayer(player, packet); }
    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    public BlockPos getPos() { return pos; }
    public UUID getIdentity() { return identity; }
    public String getSpeakerId() { return speakerId; }
    public String getFullStateKey() { return fullStateKey; }
}
