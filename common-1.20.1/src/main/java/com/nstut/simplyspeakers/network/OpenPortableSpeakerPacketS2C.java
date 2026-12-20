package com.nstut.simplyspeakers.network;

import com.nstut.simplyspeakers.SpeakerLink;
import net.minecraft.nbt.CompoundTag;
import dev.architectury.networking.NetworkManager;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import java.util.UUID;
import net.minecraft.network.FriendlyByteBuf;
import java.util.function.Supplier;

/** Opens the same player screen for a server-authorized inventory endpoint. */
public final class OpenPortableSpeakerPacketS2C {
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
    public OpenPortableSpeakerPacketS2C(FriendlyByteBuf buffer) {
        pos = buffer.readBlockPos();
        identity = buffer.readUUID();
        speakerId = buffer.readUtf(SpeakerLink.SAVED_ID_LIMIT);
        fullStateKey = buffer.readUtf(SpeakerLink.SAVED_KEY_LIMIT);
        kind = buffer.isReadable() ? buffer.readUnsignedByte() : MAIN;
        if (kind > CONTROLLER) throw new IllegalArgumentException("Invalid mounted block");
        data = kind == MAIN ? null : buffer.readNbt();
    }
    public static void encode(OpenPortableSpeakerPacketS2C packet, FriendlyByteBuf buffer) {
        buffer.writeBlockPos(packet.pos);
        buffer.writeUUID(packet.identity);
        buffer.writeUtf(packet.speakerId, SpeakerLink.SAVED_ID_LIMIT);
        buffer.writeUtf(packet.fullStateKey, SpeakerLink.SAVED_KEY_LIMIT);
        // Keep the existing handheld screen payload byte-for-byte compatible.
        if (packet.kind != MAIN) {
            buffer.writeByte(packet.kind);
            buffer.writeNbt(packet.data);
        }
    }
    public static void handle(OpenPortableSpeakerPacketS2C packet, Supplier<NetworkManager.PacketContext> context) {
        context.get().queue(() -> com.nstut.simplyspeakers.client.ClientPortableSpeakerPackets.open(packet));
    }
    public static void sendToPlayer(ServerPlayer player, OpenPortableSpeakerPacketS2C packet) { PacketRegistries.CHANNEL.sendToPlayer(player, packet); }
    public BlockPos getPos() { return pos; }
    public UUID getIdentity() { return identity; }
    public String getSpeakerId() { return speakerId; }
    public String getFullStateKey() { return fullStateKey; }
}
