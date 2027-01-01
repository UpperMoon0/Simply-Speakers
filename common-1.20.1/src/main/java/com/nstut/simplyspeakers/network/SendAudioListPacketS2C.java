package com.nstut.simplyspeakers.network;

import com.nstut.simplyspeakers.audio.AudioFileMetadata;
import com.nstut.simplyspeakers.client.screens.SpeakerScreen;
import dev.architectury.networking.NetworkManager;
import net.minecraft.client.Minecraft;
import net.minecraft.network.FriendlyByteBuf;

import java.util.List;
import java.util.function.Supplier;

public class SendAudioListPacketS2C {
    private final List<AudioFileMetadata> audioList;

    private final int importFlags;

    public SendAudioListPacketS2C(List<AudioFileMetadata> audioList, net.minecraft.server.level.ServerPlayer player) {
        this(audioList, capabilities(player.getUUID(), SpeakerPacketSecurity.isOperator(player)));
    }

    static int capabilities(java.util.UUID player, boolean operator) {
        var policy = com.nstut.simplyspeakers.MediaPolicy.SERVER;
        return (policy.uploads(player, operator) ? 1 : 0) | (policy.links(player, operator) ? 2 : 0);
    }

    SendAudioListPacketS2C(List<AudioFileMetadata> audioList, int flags) {
        this.audioList = audioList;
        this.importFlags = flags;
    }

    public boolean uploadsAllowed() { return (importFlags & 1) != 0; }
    public boolean linksAllowed() { return (importFlags & 2) != 0; }

    public SendAudioListPacketS2C(FriendlyByteBuf buf) {
        this.audioList = buf.readList(AudioFileMetadata::decode);
        this.importFlags = buf.readableBytes() > 0 ? buf.readUnsignedByte() : 0;
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeCollection(audioList, (b, data) -> data.encode(b));
        buf.writeByte(importFlags);
    }

    public static void handle(SendAudioListPacketS2C pkt, Supplier<NetworkManager.PacketContext> ctxSupplier) {
        NetworkManager.PacketContext context = ctxSupplier.get();
        context.queue(() -> {
            if (Minecraft.getInstance().screen instanceof SpeakerScreen screen) {
                screen.updateImportPermissions(pkt.uploadsAllowed(), pkt.linksAllowed());
                screen.updateAudioList(pkt.audioList);
            } else if (Minecraft.getInstance().screen instanceof com.nstut.simplyspeakers.client.screens.RedstoneControllerScreen controller) {
                controller.updateAudioList(pkt.audioList);
            }
        });
    }
}
