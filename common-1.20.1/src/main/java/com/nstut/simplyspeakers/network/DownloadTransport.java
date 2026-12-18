package com.nstut.simplyspeakers.network;

import dev.architectury.networking.NetworkManager;
import dev.architectury.utils.Env;
import net.minecraft.server.level.ServerPlayer;
import java.util.function.Consumer;

/** Bind the authenticated connections on the game threads. Workers only encode
 * registered payloads and enqueue them on those connections, never a new session. */
public final class DownloadTransport {
    private DownloadTransport() {}

    public static boolean direct(NetworkManager.PacketContext context) {
        if (context.getEnvironment() != Env.CLIENT) throw new IllegalArgumentException("Expected client receiver");
        return true;
    }

    public static Consumer<SendAudioFilePacketS2C> serverSender(ServerPlayer player) {
        var listener = player.connection;
        return packet -> listener.send(PacketRegistries.CHANNEL.toPacket(NetworkManager.s2c(), packet));
    }

    public static Consumer<AudioDownloadReceiptPacketC2S> receiptSender(Object peer) {
        return peer == null ? null : Client.bind(peer);
    }

    private static final class Client {
        static Consumer<AudioDownloadReceiptPacketC2S> bind(Object peer) {
            var connection = ((net.minecraft.client.multiplayer.ClientPacketListener) peer).getConnection();
            return packet -> {
                if (connection.isConnected())
                    connection.send(PacketRegistries.CHANNEL.toPacket(NetworkManager.c2s(), packet));
            };
        }
    }
}
