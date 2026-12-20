package com.nstut.simplyspeakers.portable;

import com.nstut.simplyspeakers.network.OpenPortableSpeakerPacketS2C;
import net.minecraft.network.FriendlyByteBuf;
import io.netty.buffer.Unpooled;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class MountedScreenPacketTest {
    private final UUID actor = UUID.randomUUID();
    private final CompoundTag data = new CompoundTag();

    @Test void handheldOpensKeepTheirOriginalWireLayoutAndRejectUnknownExtensions() {
        var buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            var token = new BlockPos(1, PortableSpeakerManager.TOKEN_Y, 0);
            var key = "minecraft:overworld/net_station";
            var packet = new OpenPortableSpeakerPacketS2C(token, actor, "station", key);
            OpenPortableSpeakerPacketS2C.encode(packet, buffer);
            assertEquals(token, buffer.readBlockPos());
            assertEquals(actor, buffer.readUUID());
            assertEquals("station", buffer.readUtf(256));
            assertEquals(key, buffer.readUtf(512));
            assertFalse(buffer.isReadable());
            buffer.writeByte(3);
            buffer.readerIndex(0);
            assertThrows(IllegalArgumentException.class, () -> new OpenPortableSpeakerPacketS2C(buffer));
        } finally { buffer.release(); }
    }

    @Test void longLegacyNamesSurviveMountedScreenPacketsWithoutTruncation() {
        String prefix = "x".repeat(32766);
        for (String link : List.of(prefix + "A", prefix + "B")) {
            var buffer = new FriendlyByteBuf(Unpooled.buffer());
            try {
                String key = "minecraft:overworld/net_" + link;
                var packet = new OpenPortableSpeakerPacketS2C(new BlockPos(-1, -2048, 0), actor, link, key);
                OpenPortableSpeakerPacketS2C.encode(packet, buffer);
                var decoded = new OpenPortableSpeakerPacketS2C(buffer);
                assertEquals(link, decoded.getSpeakerId());
                assertEquals(key, decoded.getFullStateKey());
            } finally { buffer.release(); }
        }
    }

    @Test void mountedScreenWireCarriesTypeAndSettings() {
        data.putString("Network", "music");
        for (int kind : new int[]{OpenPortableSpeakerPacketS2C.PROXY, OpenPortableSpeakerPacketS2C.CONTROLLER}) {
            var buffer = new FriendlyByteBuf(Unpooled.buffer());
            try {
                var token = new BlockPos(-3, PortableSpeakerManager.TOKEN_Y, 0);
                var packet = new OpenPortableSpeakerPacketS2C(token, actor, "", "minecraft:overworld", kind, data);
                OpenPortableSpeakerPacketS2C.encode(packet, buffer);
                var decoded = new OpenPortableSpeakerPacketS2C(buffer);
                assertEquals(kind, decoded.getKind());
                assertEquals(token, decoded.getPos());
                assertEquals(data, decoded.getData());
                assertEquals(0, buffer.readableBytes());
            } finally { buffer.release(); }
        }
    }
}
