package com.nstut.simplyspeakers.permissions;

import com.nstut.simplyspeakers.SpeakerAccess;
import com.nstut.simplyspeakers.SpeakerPermissions;
import com.nstut.simplyspeakers.SpeakerState;
import java.io.*;
import java.util.*;
import java.util.function.Function;

/** Bounded, per-viewer policy data; authority remains on the server. */
public record AccessViewSnapshot(UUID owner, String ownerName, SpeakerAccess access,
        List<Player> trusted, boolean canManage, boolean canControl, boolean streamsAllowed,
        boolean canEdit, boolean principal, List<Grant> grants, List<Grant> teams) {
    public record Grant(String key, String label, SpeakerState.Role role) {}

    public AccessViewSnapshot(UUID owner, String ownerName, SpeakerAccess access, List<Player> trusted,
            boolean manage, boolean control, boolean streams) {
        this(owner, ownerName, access, trusted, manage, control, streams, control, manage, List.of(), List.of());
    }
    public static final int MAX_TRUSTED = 128, MAX_BYTES = 30000;
    public static final AccessViewSnapshot EMPTY = new AccessViewSnapshot(null,"",SpeakerAccess.PUBLIC,List.of(),false,false,false);
    public record Player(UUID uuid, String name) {}
    public AccessViewSnapshot {
        ownerName = ownerName == null ? "" : ownerName;
        access = access == null ? SpeakerAccess.PUBLIC : access;
        trusted = List.copyOf(trusted);
        grants = List.copyOf(grants);
        teams = List.copyOf(teams);
        if (grants.size() > 32 || teams.size() > 2) throw new IllegalArgumentException("Role count");
        if(trusted.size()>MAX_TRUSTED)throw new IllegalArgumentException("Trusted player count");
    }
    public static AccessViewSnapshot capture(SpeakerState state, UUID viewer, boolean operator,
            boolean streamsAllowed, Function<UUID,String> names) {
        if(state==null)return EMPTY;
        boolean manage = SpeakerPermissions.canManage(state, viewer, operator);
        boolean principal = SpeakerPermissions.principal(state, viewer, operator);
        List<Grant> grants = new ArrayList<>(), teams = new ArrayList<>();
        if (manage) for (var entry : new TreeMap<>(state.roles()).entrySet()) {
            String key = entry.getKey();
            String label = key.contains("/") ? SpeakerTeams.label(key) : names.apply(UUID.fromString(key));
            grants.add(new Grant(key, label == null ? key : label, entry.getValue()));
        }
        if (principal) for (String key : SpeakerTeams.choices(viewer))
            teams.add(new Grant(key, SpeakerTeams.label(key), null));
        return new AccessViewSnapshot(state.getOwnerUuid(),state.getOwnerUuid()==null?"":names.apply(state.getOwnerUuid()),
            state.getAccessMode(),!manage ? List.of() : state.getTrustedPlayers().stream().sorted().limit(MAX_TRUSTED)
                .map(id -> new Player(id,names.apply(id))).toList(),
            manage,SpeakerPermissions.canControl(state,viewer,operator),streamsAllowed,
            SpeakerPermissions.canEdit(state,viewer,operator), principal, grants, teams);
    }
    public byte[] encode() {
        try {
            var bytes=new ByteArrayOutputStream();var out=new DataOutputStream(bytes);
            out.writeBoolean(owner!=null);if(owner!=null)writePlayer(out,new Player(owner,ownerName));
            out.writeByte(access.ordinal());out.writeBoolean(canManage);out.writeBoolean(canControl);out.writeBoolean(streamsAllowed);
            out.writeInt(trusted.size());for(var player:trusted)writePlayer(out,player);
            out.writeBoolean(canEdit);
            out.writeBoolean(principal);
            writeGrants(out, grants);
            writeGrants(out, teams);
            if (bytes.size() > MAX_BYTES) throw new IllegalArgumentException("Policy snapshot size");
            return bytes.toByteArray();
        } catch(IOException e){throw new IllegalArgumentException(e);}
    }
    public static AccessViewSnapshot decode(byte[] bytes) {
        if(bytes.length>MAX_BYTES)throw new IllegalArgumentException("Policy snapshot size");
        try {
            var in=new DataInputStream(new ByteArrayInputStream(bytes));Player owner=in.readBoolean()?readPlayer(in):null;
            int mode=in.readUnsignedByte();if(mode>=SpeakerAccess.values().length)throw new IllegalArgumentException("Access mode");
            boolean manage=in.readBoolean(),control=in.readBoolean(),streams=in.readBoolean();
            int count=in.readInt();if(count<0||count>MAX_TRUSTED)throw new IllegalArgumentException("Trusted player count");
            List<Player> trusted=new ArrayList<>();for(int i=0;i<count;i++)trusted.add(readPlayer(in));
            boolean edit = in.readBoolean(), principal = in.readBoolean();
            List<Grant> grants = readGrants(in, 32), teams = readGrants(in, 2);
            if(in.available()!=0)throw new IllegalArgumentException("Trailing policy data");
            return new AccessViewSnapshot(owner==null?null:owner.uuid(),owner==null?"":owner.name(),SpeakerAccess.values()[mode],trusted,manage,control,streams,edit,principal,grants,teams);
        }catch(IOException e){throw new IllegalArgumentException("Malformed policy snapshot",e);}
    }
    private static void writeGrants(DataOutputStream out, List<Grant> items) throws IOException {
        out.writeByte(items.size());
        for (Grant grant : items) {
            out.writeUTF(grant.key());
            out.writeUTF(grant.label().substring(0, Math.min(64, grant.label().length())));
            out.writeByte(grant.role() == null ? 0 : 1 + grant.role().ordinal());
        }
    }

    private static List<Grant> readGrants(DataInputStream in, int max) throws IOException {
        int count = in.readUnsignedByte();
        if (count > max) throw new IOException("Role count");
        List<Grant> items = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            String key = in.readUTF(), label = in.readUTF();
            int role = in.readUnsignedByte();
            if (key.length() > 80 || label.length() > 64 || role > SpeakerState.Role.values().length
                    || (max == 2) != (role == 0)) throw new IOException("Invalid role");
            items.add(new Grant(key, label, role == 0 ? null : SpeakerState.Role.values()[role - 1]));
        }
        return items;
    }

    private static void writePlayer(DataOutputStream out,Player player)throws IOException {
        out.writeLong(player.uuid().getMostSignificantBits());out.writeLong(player.uuid().getLeastSignificantBits());
        String name=player.name()==null?"":player.name();out.writeUTF(name.substring(0,Math.min(64,name.length())));
    }
    private static Player readPlayer(DataInputStream in)throws IOException {
        UUID id=new UUID(in.readLong(),in.readLong());String name=in.readUTF();if(name.length()>64)throw new IllegalArgumentException("Player name");return new Player(id,name);
    }
}
