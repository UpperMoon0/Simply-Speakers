package com.nstut.simplyspeakers.client;

import com.nstut.simplyspeakers.network.OpenPortableSpeakerPacketS2C;
import com.nstut.simplyspeakers.network.PortableSpeakerPositionPacketS2C;
import com.nstut.simplyspeakers.portable.PortableSpeakerEndpoint;
import com.nstut.simplyspeakers.client.screens.SpeakerScreen;
import net.minecraft.client.Minecraft;
import com.nstut.simplyspeakers.blocks.BlockRegistries;
import com.nstut.simplyspeakers.blocks.entities.ProxySpeakerBlockEntity;
import com.nstut.simplyspeakers.blocks.entities.RedstoneControllerBlockEntity;
import com.nstut.simplyspeakers.client.screens.ProxySpeakerScreen;
import com.nstut.simplyspeakers.client.screens.RedstoneControllerScreen;

/**
 * Client-only packet application. Payload classes stay independently loadable
 * on dedicated servers, including during verifier/codec initialization.
 */
public final class ClientPortableSpeakerPackets {
    private ClientPortableSpeakerPackets() {}

    public static void position(PortableSpeakerPositionPacketS2C packet) {
        ClientPortableSpeakers.update(packet.getPos(), packet.getSnapshot());
    }

    public static void open(OpenPortableSpeakerPacketS2C packet) {
        var client = Minecraft.getInstance();
        if (client.level == null || client.player == null || !ClientPortableSpeakers.isPortableToken(packet.getPos())) return;
        if (packet.getKind() != OpenPortableSpeakerPacketS2C.MAIN) {
            if (packet.getData() == null || !client.level.dimension().location().toString().equals(packet.getFullStateKey())) return;
            if (packet.getKind() == OpenPortableSpeakerPacketS2C.PROXY) {
                var proxy = new ProxySpeakerBlockEntity(packet.getPos(), BlockRegistries.PROXY_SPEAKER.get().defaultBlockState());
                proxy.setLevel(client.level);
                proxy.loadWithComponents(packet.getData(), client.level.registryAccess());
                client.setScreen(new ProxySpeakerScreen(proxy));
            } else {
                var controller = new RedstoneControllerBlockEntity(packet.getPos(), BlockRegistries.REDSTONE_CONTROLLER.get().defaultBlockState());
                controller.setLevel(client.level);
                controller.loadWithComponents(packet.getData(), client.level.registryAccess());
                client.setScreen(new RedstoneControllerScreen(controller));
            }
            return;
        }
        var endpoint = new PortableSpeakerEndpoint(packet.getIdentity(), packet.getPos(), packet.getSpeakerId());
        endpoint.setLevel(client.level);
        // Ignore delayed opens after the client changed dimensions.
        if (!endpoint.getFullStateKey().equals(packet.getFullStateKey())) return;
        if (client.screen instanceof SpeakerScreen screen && screen.refreshPortableEndpoint(endpoint)) return;
        client.setScreen(new SpeakerScreen(endpoint));
    }
}
