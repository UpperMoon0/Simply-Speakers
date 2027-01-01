package com.nstut.simplyspeakers.network;

import com.nstut.simplyspeakers.RedstoneMode;
import com.nstut.simplyspeakers.SpeakerAccess;
import com.nstut.simplyspeakers.SpeakerPermissions;
import com.nstut.simplyspeakers.SpeakerState;
import com.nstut.simplyspeakers.blocks.entities.SpeakerBlockEntity;
import dev.architectury.networking.NetworkManager;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.function.Supplier;

public class SpeakerPolicyPacketC2S {

    public static final byte OP_NETWORK_NAME = 0;
    public static final byte OP_REDSTONE_MODE = 1;
    public static final byte OP_ACCESS_MODE = 2;
    public static final byte OP_TRUST_CHANGE = 3;
    public static final byte OP_DIRECTIONALITY = 4;
    public static final byte OP_CONE_ANGLE = 5;
    public static final byte OP_REAR_ATTENUATION = 6;
    public static final byte OP_CLAIM_OWNER = 7;
    public static final byte OP_TRANSFER_OWNER = 8;
    public static final byte OP_PRIORITY = 9;
    public static final byte OP_ROLE = 10;

    private final BlockPos pos;
    private final byte op;
    private final int intValue;
    private final boolean boolValue;
    private final String stringValue;

    public SpeakerPolicyPacketC2S(BlockPos pos, byte op, int intValue, boolean boolValue, String stringValue) {
        this.pos = pos;
        this.op = op;
        this.intValue = intValue;
        this.boolValue = boolValue;
        this.stringValue = stringValue != null ? stringValue : "";
    }

    public static SpeakerPolicyPacketC2S networkName(BlockPos pos, String name) {
        return new SpeakerPolicyPacketC2S(pos, OP_NETWORK_NAME, 0, false, name);
    }

    public static SpeakerPolicyPacketC2S redstoneMode(BlockPos pos, RedstoneMode mode) {
        return new SpeakerPolicyPacketC2S(pos, OP_REDSTONE_MODE, mode.ordinal(), false, "");
    }

    public static SpeakerPolicyPacketC2S accessMode(BlockPos pos, SpeakerAccess access) {
        return new SpeakerPolicyPacketC2S(pos, OP_ACCESS_MODE, access.ordinal(), false, "");
    }

    public static SpeakerPolicyPacketC2S trust(BlockPos pos, java.util.UUID player, boolean add) {
        return new SpeakerPolicyPacketC2S(pos, OP_TRUST_CHANGE, 0, add, player.toString());
    }

    public static SpeakerPolicyPacketC2S directionality(BlockPos pos, float value) {
        return new SpeakerPolicyPacketC2S(pos, OP_DIRECTIONALITY, Float.floatToIntBits(value), false, "");
    }

    public static SpeakerPolicyPacketC2S coneAngle(BlockPos pos, int degrees) {
        return new SpeakerPolicyPacketC2S(pos, OP_CONE_ANGLE, degrees, false, "");
    }

    public static SpeakerPolicyPacketC2S rearAttenuation(BlockPos pos, float value) {
        return new SpeakerPolicyPacketC2S(pos, OP_REAR_ATTENUATION, Float.floatToIntBits(value), false, "");
    }

    public SpeakerPolicyPacketC2S(FriendlyByteBuf buf) {
        this.pos = buf.readBlockPos();
        this.op = buf.readByte();
        this.intValue = buf.readVarInt();
        this.boolValue = buf.readBoolean();
        this.stringValue = buf.readUtf(128);
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeBlockPos(this.pos);
        buf.writeByte(this.op);
        buf.writeVarInt(this.intValue);
        buf.writeBoolean(this.boolValue);
        buf.writeUtf(this.stringValue, 128);
    }

    public static void handle(SpeakerPolicyPacketC2S pkt, Supplier<NetworkManager.PacketContext> ctxSupplier) {
        NetworkManager.PacketContext context = ctxSupplier.get();
        ServerPlayer player = (ServerPlayer) context.getPlayer();
        context.queue(() -> {
            if (!SpeakerPacketSecurity.canModify(player, pkt.pos)) return;
            ServerLevel level = player.serverLevel();
            if (SpeakerPacketSecurity.resolveTarget(player, pkt.pos) instanceof SpeakerBlockEntity speaker) {
                SpeakerState state = speaker.getSpeakerState();
                if (state == null || !SpeakerPermissions.canManage(state, player.getUUID(), player.hasPermissions(2))) { speaker.sendPlaylistSync(player); return; }
                boolean principal = SpeakerPermissions.principal(state, player.getUUID(), player.hasPermissions(2));
                if (pkt.op == OP_TRANSFER_OWNER && !principal) { speaker.sendPlaylistSync(player); return; }
                if (pkt.op == OP_ROLE) {
                    String subject = pkt.stringValue.trim();
                    boolean remove = pkt.intValue == 0;
                    boolean valid = principal && pkt.intValue >= 0 && pkt.intValue <= SpeakerState.Role.values().length;
                    if (subject.contains("/")) {
                        valid &= remove || com.nstut.simplyspeakers.permissions.SpeakerTeams.choices(player.getUUID()).contains(subject);
                    } else {
                        var online = player.level().getServer().getPlayerList().getPlayerByName(subject);
                        if (online != null) subject = online.getUUID().toString();
                    }
                    if (!valid || !com.nstut.simplyspeakers.speakers.ServerSpeakerControlService.policyControl(
                            player.level().getServer(),player.serverLevel(),speaker.getFullStateKey(),OP_ROLE,subject,pkt.intValue,0,null)) {
                        player.displayClientMessage(net.minecraft.network.chat.Component.translatable("gui.simplyspeakers.access.role_failed"), false);
                    }
                    speaker.sendPlaylistSync(player);
                    return;
                }
                if(pkt.op<OP_NETWORK_NAME || pkt.op>OP_PRIORITY) return;
                if (pkt.op == OP_PRIORITY && (pkt.intValue < -1 || pkt.intValue > 10
                        || state.getPlaybackPriority() == pkt.intValue)) return;
                if(pkt.op==OP_ACCESS_MODE && (pkt.intValue<0 || pkt.intValue>=SpeakerAccess.values().length)) return;
                java.util.UUID policyPlayer=null;
                if(pkt.op==OP_TRUST_CHANGE || pkt.op==OP_TRANSFER_OWNER) {
                    try { policyPlayer=java.util.UUID.fromString(pkt.stringValue.trim()); }
                    catch(IllegalArgumentException e) {
                        var online=player.level().getServer().getPlayerList().getPlayerByName(pkt.stringValue.trim());
                        if(online!=null)policyPlayer=online.getUUID();
                    }
                    if(policyPlayer==null) {player.displayClientMessage(net.minecraft.network.chat.Component.translatable("gui.simplyspeakers.access.invalid_player"),true);return;}
                    if (pkt.op == OP_TRANSFER_OWNER && policyPlayer.equals(state.getOwnerUuid())) {
                        player.displayClientMessage(net.minecraft.network.chat.Component.translatable("gui.simplyspeakers.access.same_owner"),true);
                        return;
                    }
                    if (pkt.op == OP_TRUST_CHANGE && pkt.boolValue && state.roles().containsKey(policyPlayer.toString())) {
                        player.displayClientMessage(net.minecraft.network.chat.Component.translatable("gui.simplyspeakers.access.already_role"),true);
                        return;
                    }
                    if(pkt.op==OP_TRUST_CHANGE && pkt.boolValue && !state.getTrustedPlayers().contains(policyPlayer)
                            && state.getTrustedPlayers().size()>=com.nstut.simplyspeakers.permissions.AccessViewSnapshot.MAX_TRUSTED) {
                        player.displayClientMessage(net.minecraft.network.chat.Component.translatable("gui.simplyspeakers.access.trust_limit"),true);return;
                    }
                }
                if (state.getOwnerUuid() == null && pkt.op != OP_DIRECTIONALITY
                        && pkt.op != OP_CONE_ANGLE && pkt.op != OP_REAR_ATTENUATION && pkt.op != OP_PRIORITY) {
                    speaker.claimOwnership(player.getUUID());
                }
                switch (pkt.op) {
                    case OP_NETWORK_NAME -> speaker.setNetworkName(pkt.stringValue);
                    case OP_REDSTONE_MODE -> speaker.setRedstoneMode(RedstoneMode.fromIndex(pkt.intValue));
                    case OP_ACCESS_MODE -> speaker.setAccessMode(SpeakerAccess.fromIndex(pkt.intValue));
                    case OP_TRUST_CHANGE -> speaker.modifyTrust(policyPlayer,pkt.boolValue);
                    case OP_TRANSFER_OWNER -> com.nstut.simplyspeakers.speakers.ServerSpeakerControlService.policyControl(
                        player.level().getServer(),player.serverLevel(),speaker.getFullStateKey(),OP_TRANSFER_OWNER,"",0,0,policyPlayer);
                    case OP_CLAIM_OWNER -> {}
                    case OP_DIRECTIONALITY -> speaker.setDirectionality(Float.intBitsToFloat(pkt.intValue));
                    case OP_PRIORITY -> speaker.setPlaybackPriority(pkt.intValue);
                    case OP_CONE_ANGLE -> speaker.setConeAngleDegrees(pkt.intValue);
                    case OP_REAR_ATTENUATION -> speaker.setRearAttenuation(Float.intBitsToFloat(pkt.intValue));
                    default -> {
                    }
                }
                speaker.sendPlaylistSync(player);
            }
        });
    }
}
