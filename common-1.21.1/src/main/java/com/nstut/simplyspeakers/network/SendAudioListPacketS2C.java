package com.nstut.simplyspeakers.network;

import com.nstut.simplyspeakers.SimplySpeakers;
import com.nstut.simplyspeakers.audio.AudioFileMetadata;
import com.nstut.simplyspeakers.client.screens.SpeakerScreen;
import dev.architectury.networking.NetworkManager;
import net.minecraft.client.Minecraft;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.List;

public class SendAudioListPacketS2C implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<SendAudioListPacketS2C> TYPE = 
        new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(SimplySpeakers.MOD_ID, "send_audio_list"));
    
    public static final StreamCodec<RegistryFriendlyByteBuf, SendAudioListPacketS2C> STREAM_CODEC = 
        StreamCodec.of(SendAudioListPacketS2C::encode, SendAudioListPacketS2C::decode);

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

    public static void encode(RegistryFriendlyByteBuf buffer, SendAudioListPacketS2C packet) {
        buffer.writeCollection(packet.audioList, (b, data) -> data.encode(b));
        buffer.writeByte(packet.importFlags);
    }

    public static SendAudioListPacketS2C decode(RegistryFriendlyByteBuf buffer) {
        return new SendAudioListPacketS2C(buffer.readList(AudioFileMetadata::decode),
                buffer.readableBytes() > 0 ? buffer.readUnsignedByte() : 0);
    }

    public static void handle(SendAudioListPacketS2C packet, NetworkManager.PacketContext context) {
        context.queue(() -> {
            if (Minecraft.getInstance().screen instanceof SpeakerScreen screen) {
                screen.updateImportPermissions(packet.uploadsAllowed(), packet.linksAllowed());
                screen.updateAudioList(packet.audioList);
            } else if (Minecraft.getInstance().screen instanceof com.nstut.simplyspeakers.client.screens.RedstoneControllerScreen controller) {
                controller.updateAudioList(packet.audioList);
            }
        });
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
