package com.nstut.simplyspeakers;

import com.nstut.simplyspeakers.math.AudioMath;
import com.nstut.simplyspeakers.playlist.Playlist;
import com.nstut.simplyspeakers.playlist.RepeatMode;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * Represents the state of a speaker network. Holds all information needed to
 * manage playback, playlists, redstone automation, ownership, and directionality.
 */
public class SpeakerState {
    private String audioId = "";
    private String audioFilename = "";
    private boolean isPlaying = false;
    private boolean isLooping = false;
    private long playbackStartTick = -1;
    private float maxVolume = 1.0f;
    private int maxRange = 16;
    private float audioDropoff = 1.0f;

    // --- Transport (0.8.x) ---
    /** True when playback is suspended mid-track rather than stopped. */
    private boolean paused = false;
    /** Playback position preserved across pause/resume, used as play offset. */
    private float pauseOffsetSeconds = 0.0f;
    /**
     * Monotonic identity of the current playback occurrence. It is deliberately
     * retained across stop and persisted with the network so delayed remote EOF
     * reports can never become valid again merely because the same URL restarts.
     */
    private int playbackSessionGeneration = 0;

    // --- Playlist / queue (0.8.x) ---
    private boolean oneShotPlayback;
    private Playlist playlist;
    private java.util.List<com.nstut.simplyspeakers.playlist.NamedPlaylist> savedPlaylists;
    private String activePlaylistId;
    private UUID playlistOwnerUuid;
    private boolean personalPlaylistSource;
    public static final int MAX_SAVED_PLAYLISTS=16, MAX_SAVED_TRACKS=512;
    /** Legacy worlds keep their saved playlist as the active source. */
    private boolean playlistSourceActive = true;

    // --- Network identity (0.8.x) ---
    private String networkName = "";

    // --- Redstone automation (0.8.x) ---
    private RedstoneMode redstoneMode;

    // --- Ownership / permissions (0.8.x) ---
    private UUID ownerUuid;
    private SpeakerAccess accessMode;
    private Set<UUID> trustedPlayers;
    public enum Role { CONTROLLER, EDITOR, MANAGER }
    private java.util.Map<String,Role> roles;

    public java.util.Map<String,Role> roles() {
        return roles == null ? java.util.Map.of() : java.util.Collections.unmodifiableMap(roles);
    }

    public boolean assignRole(String key, Role role) {
        if (key == null || key.isEmpty() || key.length() > 80) return false;
        if (roles == null) roles = new java.util.HashMap<>();
        UUID id = null;
        if (!key.startsWith("FTB/") && !key.startsWith("Minecraft/")) {
            try { id = UUID.fromString(key); } catch (IllegalArgumentException invalid) { return false; }
            if (id.equals(ownerUuid) || !id.toString().equalsIgnoreCase(key)) return false;
            key = id.toString();
        }
        if (role == null) return roles.remove(key) != null;
        if (roles.size() >= 32 && !roles.containsKey(key)) return false;
        if (id != null) distrustPlayer(id);
        roles.put(key, role);
        return true;
    }

    public Role roleFor(UUID player) {
        if (player == null || roles == null) return null;
        Role result = roles.get(player.toString());
        for (var grant : roles.entrySet()) {
            if ((result == null || grant.getValue().ordinal() > result.ordinal())
                    && com.nstut.simplyspeakers.permissions.SpeakerTeams.includes(grant.getKey(), player))
                result = grant.getValue();
        }
        return result;
    }

    // --- Directional audio (0.8.x) ---
    /** 0 = omnidirectional, 1 = fully directional cone. */
    private float directionality = 0.0f;
    /** Network priority from 0 to 10, or -1 for Always mix. */
    private int playbackPriority;
    /** Full horizontal cone angle in degrees inside which audio is unattenuated. */
    private int coneAngleDegrees = 90;
    /** How much energy is lost behind the speaker (0-1) when directional. */
    private float rearAttenuation = 0.9f;

    public SpeakerState() {
        this.redstoneMode = RedstoneMode.DEFAULT;
        this.accessMode = SpeakerAccess.DEFAULT;
    }

    public SpeakerState(String audioId, String audioFilename, boolean isPlaying, boolean isLooping, long playbackStartTick) {
        this.audioId = audioId != null ? audioId : "";
        this.audioFilename = audioFilename != null ? audioFilename : "";
        this.isPlaying = isPlaying;
        this.isLooping = isLooping;
        this.playbackStartTick = playbackStartTick;
        this.maxVolume = 1.0f;
        this.maxRange = 16;
        this.audioDropoff = 1.0f;
        this.redstoneMode = RedstoneMode.DEFAULT;
        this.accessMode = SpeakerAccess.DEFAULT;
    }

    public SpeakerState(String audioId, String audioFilename, boolean isPlaying, boolean isLooping,
                        long playbackStartTick, float maxVolume, int maxRange, float audioDropoff) {
        this(audioId, audioFilename, isPlaying, isLooping, playbackStartTick);
        this.maxVolume = AudioMath.sanitizeFloat(maxVolume, 0.0f, 1.0f, 1.0f);
        this.maxRange = Math.max(1, Math.min(Config.speakerRange, maxRange));
        this.audioDropoff = AudioMath.sanitizeFloat(audioDropoff, 0.0f, 1.0f, 1.0f);
    }

    // Getters and setters
    public String getAudioId() {
        return audioId;
    }

    public void setAudioId(String audioId) {
        this.audioId = audioId != null ? audioId : "";
    }

    public String getAudioFilename() {
        return audioFilename;
    }

    public void setAudioFilename(String audioFilename) {
        this.audioFilename = audioFilename != null ? audioFilename : "";
    }

    public boolean hasAudio() {
        return audioId != null && !audioId.isEmpty();
    }

    public boolean isPlaying() {
        return isPlaying;
    }

    public void setPlaying(boolean playing) {
        isPlaying = playing;
        if (!playing) {
            paused = false;
            pauseOffsetSeconds = 0.0f;
            playbackStartTick = -1;
        }
    }

    public boolean isLooping() {
        return getPlaylist().getRepeatMode() == RepeatMode.TRACK;
    }

    public void setLooping(boolean looping) {
        // Compatibility API: the taskbar's Repeat preference owns looping now.
        getPlaylist().setRepeatMode(looping ? RepeatMode.TRACK : RepeatMode.NONE);
        isLooping = false;
    }

    public long getPlaybackStartTick() {
        return playbackStartTick;
    }

    public void setPlaybackStartTick(long playbackStartTick) {
        this.playbackStartTick = playbackStartTick;
    }

    /**
     * Calculates the current playback position in seconds. When paused, reports
     * the frozen position; when stopped, any pending seek target.
     */
    public float getPlaybackPositionSeconds(long currentTick) {
        if (isPlaying && !paused) {
            long ticksElapsed = currentTick - playbackStartTick;
            float elapsed = Math.max(0.0f, ticksElapsed / 20.0f);
            return pauseOffsetSeconds + elapsed;
        }
        return Math.max(0.0f, pauseOffsetSeconds);
    }

    public SpeakerState copy() {
        SpeakerState copy = new SpeakerState(audioId, audioFilename, isPlaying, isLooping(),
                playbackStartTick, maxVolume, maxRange, audioDropoff);
        copy.controllerVolume = controllerVolume;
        copy.oneShotPlayback = oneShotPlayback;
        copy.paused = paused;
        copy.pauseOffsetSeconds = pauseOffsetSeconds;
        copy.playbackSessionGeneration = playbackSessionGeneration;
        ensurePlaylistLibrary();
        copy.savedPlaylists=new java.util.ArrayList<>();
        for(var saved:savedPlaylists) copy.savedPlaylists.add(new com.nstut.simplyspeakers.playlist.NamedPlaylist(saved.getId(),saved.getName(),deepCopy(saved.getPlaylist())));
        copy.activePlaylistId=activePlaylistId;
        copy.playlistOwnerUuid=playlistOwnerUuid;copy.personalPlaylistSource=personalPlaylistSource;
        copy.playlist=deepCopy(getPlaylist());
        copy.ensurePlaylistLibrary();
        copy.playlistSourceActive = playlistSourceActive;
        copy.networkName = networkName;
        copy.redstoneMode = redstoneMode != null ? redstoneMode : RedstoneMode.DEFAULT;
        copy.ownerUuid = ownerUuid;
        copy.accessMode = accessMode != null ? accessMode : SpeakerAccess.DEFAULT;
        copy.roles = roles == null ? null : new java.util.HashMap<>(roles);
        copy.trustedPlayers = trustedPlayers != null ? new HashSet<>(trustedPlayers) : null;
        copy.directionality = directionality;
        copy.playbackPriority = getPlaybackPriority();
        copy.coneAngleDegrees = coneAngleDegrees;
        copy.rearAttenuation = rearAttenuation;
        return copy;
    }

    public static java.util.List<com.nstut.simplyspeakers.playlist.PlaylistTrack> copyTracks(Playlist source) { return source.getTracks().stream().map(t -> new com.nstut.simplyspeakers.playlist.PlaylistTrack(t.getAudioId(),t.getFilename())).toList(); }
    private static Playlist deepCopy(Playlist source) {
        Playlist copy = new Playlist();
        copy.setTracks(copyTracks(source));
        copy.setCurrentIndex(source.getCurrentIndex());
        copy.setRepeatMode(source.getRepeatMode());
        copy.setShuffle(source.isShuffle(), source.getShuffleSeed());
        for (String queued : source.getQueue()) {
            copy.queueLast(queued);
        }
        copy.setResumeIndex(source.getResumeIndex());
        copy.setQueuedTrackActive(source.isQueuedTrackActive());
        return copy;
    }

    @Override
    public String toString() {
        return "SpeakerState{audioId='" + audioId + "', isPlaying=" + isPlaying
                + ", paused=" + paused + ", looping=" + isLooping
                + ", startTick=" + playbackStartTick + "}";
    }

    // ------------------------------------------------------------------
    // Transport controls (0.8.x)
    // ------------------------------------------------------------------

    public boolean isPaused() {
        return paused;
    }

    public void setPaused(boolean paused) {
        this.paused = paused;
    }

    public float getPauseOffsetSeconds() {
        return Math.max(0.0f, pauseOffsetSeconds);
    }

    public void setPauseOffsetSeconds(float offsetSeconds) {
        this.pauseOffsetSeconds = Math.max(0.0f, offsetSeconds);
    }

    /** Current playback-occurrence generation carried by remote stream packets. */
    public int getPlaybackSessionGeneration() {
        return Math.max(0, playbackSessionGeneration);
    }

    /**
     * Ensures legacy/persisted playing states created before the generation field
     * existed have a valid non-zero identity without treating a resync as a restart.
     */
    public int ensurePlaybackSessionGeneration() {
        if (playbackSessionGeneration <= 0) playbackSessionGeneration = 1;
        return playbackSessionGeneration;
    }

    private void advancePlaybackSessionGeneration() {
        if (playbackSessionGeneration <= 0 || playbackSessionGeneration == Integer.MAX_VALUE) {
            playbackSessionGeneration = 1;
        } else {
            playbackSessionGeneration++;
        }
    }

    /** Starts (or restarts) a new playback occurrence at {@code offsetSeconds}. */
    public void startPlaybackAt(long currentTick, float offsetSeconds) {
        oneShotPlayback = false;
        advancePlaybackSessionGeneration();
        this.isPlaying = true;
        this.paused = false;
        this.pauseOffsetSeconds = Math.max(0.0f, offsetSeconds);
        this.playbackStartTick = currentTick;
    }

    /** Suspends playback, preserving the current position for later resume. */
    public void pauseAt(long currentTick) {
        if (!isPlaying || paused) return;
        this.pauseOffsetSeconds = getPlaybackPositionSeconds(currentTick);
        this.paused = true;
    }

    /** Resumes suspended playback from the preserved position without starting a new occurrence. */
    public void resumeAt(long currentTick) {
        if (!paused) return;
        this.playbackStartTick = currentTick;
        this.paused = false;
    }

    /** Stops playback entirely, clearing position but retaining the occurrence generation. */
    public void stopPlayback() {
        setPlaying(false);
    }

    /** Seeks to an absolute position, clamped to a known duration. */
    public void seekTo(float seconds, long currentTick, float durationSeconds) {
        // Defensive against NaN/Infinity from any caller (packets, API, CC, commands):
        // Math.max(0, NaN) stays NaN and would poison all later position math.
        float target = Float.isFinite(seconds) ? seconds : 0.0f;
        target = Math.max(0.0f, target);
        if (durationSeconds > 0.0f && Float.isFinite(durationSeconds)) {
            target = Math.min(target, Math.max(0.0f, durationSeconds));
        }
        this.pauseOffsetSeconds = target;
        if (isPlaying && !paused) {
            this.playbackStartTick = currentTick;
        }
    }

    // ------------------------------------------------------------------
    // Playlist (0.8.x)
    // ------------------------------------------------------------------

    public Playlist getPlaylist() {
        ensurePlaylistLibrary();
        // Migrate the old JSON/NBT flag once, never let it override later Repeat edits.
        if (isLooping) {
            playlist.setRepeatMode(RepeatMode.TRACK);
            isLooping = false;
        }
        return playlist;
    }

    /** Removes a deleted recording from runtime playback and every legacy saved list. */
    public boolean purgeAudioReferences(String audioId) {
        boolean changed = getPlaylist().purgeAudio(audioId);
        for (var saved : getSavedPlaylists()) changed |= saved.getPlaylist().purgeAudio(audioId);
        return changed;
    }

    /** A rebuilt remote stream must reject EOF reports from its predecessor. */
    public void renewPlaybackReportIdentity() { advancePlaybackSessionGeneration(); }

    public boolean isOneShotPlayback() { return oneShotPlayback; }
    public void setOneShotPlayback(boolean value) { oneShotPlayback = value; }
    public boolean isPlaybackLooping() {
        // Playlist repetitions advance on the server, so queued requests can interrupt
        // Repeat track. Standalone sounds may loop in the decoder until a request arrives.
        return isLooping() && !oneShotPlayback && !getPlaylist().hasQueuedTracks() && !getPlaylist().isQueuedTrackActive()
                && (!playlistSourceActive || getPlaylist().isEmpty());
    }

    public boolean hasPlaylist() {
        getPlaylist();
        return !playlist.isEmpty() || playlist.hasQueuedTracks();
    }

    public boolean isPlaylistSourceActive() { return playlistSourceActive; }
    public void setPlaylistSourceActive(boolean active) { playlistSourceActive = active; }

    public boolean hasPlaybackContinuation() {
        getPlaylist();
        return playlist.hasQueuedTracks() || (playlistSourceActive && !playlist.isEmpty());
    }

    public void setPlaylist(Playlist playlist) {
        ensurePlaylistLibrary();
        var active=findSavedPlaylist(activePlaylistId);
        this.playlist = playlist == null ? new Playlist() : playlist;
        if(active!=null && !personalPlaylistSource) active.setPlaylist(this.playlist);
    }

    /** Lazily migrates the original single playlist, retaining its cursor, modes and queue. */
    private void ensurePlaylistLibrary() {
        if(savedPlaylists==null) {
            savedPlaylists=new java.util.ArrayList<>();
            savedPlaylists.add(new com.nstut.simplyspeakers.playlist.NamedPlaylist("default","Default",playlist==null?new Playlist():playlist));
            activePlaylistId="default";
        }
        if(personalPlaylistSource || savedPlaylists.isEmpty()) { if(playlist==null)playlist=new Playlist(); if(activePlaylistId==null)activePlaylistId="";return; }
        var active=savedPlaylists.stream().filter(p -> p.getId().equals(activePlaylistId)).findFirst().orElse(savedPlaylists.get(0));
        activePlaylistId=active.getId();playlist=active.getPlaylist();
    }
    public java.util.List<com.nstut.simplyspeakers.playlist.NamedPlaylist> getSavedPlaylists() { ensurePlaylistLibrary();return java.util.List.copyOf(savedPlaylists); }
    public String getActivePlaylistId() { ensurePlaylistLibrary();return activePlaylistId; }
    public com.nstut.simplyspeakers.playlist.NamedPlaylist findSavedPlaylist(String id) {
        ensurePlaylistLibrary();return savedPlaylists.stream().filter(p -> p.getId().equals(id)).findFirst().orElse(null);
    }
    public int savedTrackCount() { return getSavedPlaylists().stream().mapToInt(p -> p.getPlaylist().size()).sum(); }
    public static boolean validPlaylistName(String name) {
        return name!=null && !name.trim().isEmpty() && name.trim().length()<=64 && name.codePoints().noneMatch(Character::isISOControl);
    }
    private boolean availablePlaylistName(String name,String except) {
        return validPlaylistName(name) && getSavedPlaylists().stream().noneMatch(p -> !p.getId().equals(except) && p.getName().equalsIgnoreCase(name.trim()));
    }
    public String createSavedPlaylist(String name) {
        if(!availablePlaylistName(name,"") || savedPlaylists.size()>=MAX_SAVED_PLAYLISTS) return null;
        String id=UUID.randomUUID().toString();savedPlaylists.add(new com.nstut.simplyspeakers.playlist.NamedPlaylist(id,name.trim(),new Playlist()));return id;
    }
    public boolean renameSavedPlaylist(String id,String name) {
        var saved=findSavedPlaylist(id);if(saved==null || !availablePlaylistName(name,id)) return false;
        saved.setName(name.trim());return true;
    }
    public String duplicateSavedPlaylist(String id,String name) {
        var original=findSavedPlaylist(id);
        if(original==null || savedTrackCount()+original.getPlaylist().size()>MAX_SAVED_TRACKS) return null;
        String created=createSavedPlaylist(name);if(created==null) return null;
        var copy=deepCopy(original.getPlaylist());copy.clearQueue();copy.setResumeIndex(-1);copy.setQueuedTrackActive(false);copy.setCurrentIndex(-1);
        findSavedPlaylist(created).setPlaylist(copy);return created;
    }
    /** Called only when playback is explicitly switched, never when a GUI browses a list. */
    public boolean activateSavedPlaylist(String id) {
        var target=findSavedPlaylist(id);if(target==null) return false;
        if(!activePlaylistId.equals(id)) {
            playlist.clearQueue();playlist.setResumeIndex(-1);playlist.setQueuedTrackActive(false);
            activePlaylistId=id;playlist=target.getPlaylist();playlist.clearQueue();playlist.setResumeIndex(-1);playlist.setQueuedTrackActive(false);
        }
        return true;
    }
    public boolean deleteSavedPlaylist(String id) {
        var target=findSavedPlaylist(id);if(target==null) return false;
        boolean active=activePlaylistId.equals(id);savedPlaylists.remove(target);
        if(active) { activePlaylistId=savedPlaylists.isEmpty()?"":savedPlaylists.get(0).getId();playlist=savedPlaylists.isEmpty()?new Playlist():savedPlaylists.get(0).getPlaylist();playlist.clearQueue();playlist.setResumeIndex(-1);playlist.setQueuedTrackActive(false);stopPlayback();setAudioId("");setAudioFilename(""); }
        return true;
    }

    // ------------------------------------------------------------------
    public static SpeakerState emptyPlaylistLibrary() {
        SpeakerState state=new SpeakerState();state.savedPlaylists=new ArrayList<>();state.activePlaylistId="";state.playlist=new Playlist();return state;
    }
    public boolean isPersonalPlaylistSource() { return personalPlaylistSource; }
    public UUID getPlaylistOwnerUuid() { return playlistOwnerUuid; }
    /** Templates are copied into the speaker; its temporary requests never enter a player's library. */
    public void usePlayerPlaylist(UUID owner,String id,Playlist template) {
        Playlist runtime=getPlaylist();
        personalPlaylistSource=true;playlistOwnerUuid=owner;activePlaylistId=id;
        runtime.setTracks(copyTracks(template));
        runtime.setRepeatMode(template.getRepeatMode());runtime.setShuffle(template.isShuffle(),template.getShuffleSeed());
        playlist=runtime;
    }
    public boolean usesPlayerPlaylist(UUID owner,String id) { return personalPlaylistSource && java.util.Objects.equals(owner,playlistOwnerUuid) && java.util.Objects.equals(id,activePlaylistId); }
    public void detachPlayerPlaylist() { getPlaylist().setTracks(java.util.List.of());activePlaylistId="";playlistSourceActive=false; }

    // Network naming (0.8.x)
    // ------------------------------------------------------------------

    public String getNetworkName() {
        return networkName != null ? networkName : "";
    }

    public void setNetworkName(String networkName) {
        this.networkName = networkName != null ? networkName.trim() : "";
    }

    public boolean hasNetworkName() {
        return !getNetworkName().isEmpty();
    }

    // ------------------------------------------------------------------
    // Redstone automation (0.8.x)
    // ------------------------------------------------------------------

    public RedstoneMode getRedstoneMode() {
        return redstoneMode != null ? redstoneMode : RedstoneMode.DEFAULT;
    }

    public void setRedstoneMode(RedstoneMode mode) {
        this.redstoneMode = mode != null ? mode : RedstoneMode.DEFAULT;
    }

    // ------------------------------------------------------------------
    // Ownership / permissions (0.8.x)
    // ------------------------------------------------------------------

    public UUID getOwnerUuid() {
        return ownerUuid;
    }

    public void setOwnerUuid(UUID ownerUuid) {
        if (this.ownerUuid != null && !this.ownerUuid.equals(ownerUuid)) {
            trustedPlayers = null;
            roles = null;
        }
        this.ownerUuid = ownerUuid;
    }

    /**
     * First-come ownership claim: assigns {@code playerUuid} as owner only when the
     * speaker is currently unowned. Returns true when the claim was applied.
     */
    public boolean claimOwnershipIfAbsent(UUID playerUuid) {
        if (playerUuid == null || ownerUuid != null) return false;
        ownerUuid = playerUuid;
        return true;
    }

    public SpeakerAccess getAccessMode() {
        return accessMode != null ? accessMode : SpeakerAccess.DEFAULT;
    }

    public void setAccessMode(SpeakerAccess accessMode) {
        this.accessMode = accessMode != null ? accessMode : SpeakerAccess.DEFAULT;
    }

    public Set<UUID> getTrustedPlayers() {
        if (trustedPlayers == null) trustedPlayers = new HashSet<>();
        return trustedPlayers;
    }

    public boolean isTrusted(UUID playerUuid) {
        return trustedPlayers != null && playerUuid != null && trustedPlayers.contains(playerUuid);
    }

    public void trustPlayer(UUID playerUuid) {
        if (playerUuid != null && !roles().containsKey(playerUuid.toString())) getTrustedPlayers().add(playerUuid);
    }

    public void distrustPlayer(UUID playerUuid) {
        if (trustedPlayers != null) trustedPlayers.remove(playerUuid);
    }

    // ------------------------------------------------------------------
    // Settings
    // ------------------------------------------------------------------

    private transient Float controllerVolume;

    public float getConfiguredMaxVolume() { return maxVolume; }
    public void setControllerVolume(Float value) { controllerVolume = value == null ? null : AudioMath.sanitizeFloat(value, 0.0f, 1.0f, 1.0f); }

    public float getMaxVolume() {
        return controllerVolume != null ? controllerVolume : maxVolume;
    }

    public void setMaxVolume(float maxVolume) {
        this.maxVolume = AudioMath.sanitizeFloat(maxVolume, 0.0f, 1.0f, 1.0f);
    }

    public int getMaxRange() {
        return maxRange;
    }

    public void setMaxRange(int maxRange) {
        this.maxRange = Math.max(1, Math.min(Config.speakerRange, maxRange));
    }

    public float getAudioDropoff() {
        return audioDropoff;
    }

    public void setAudioDropoff(float audioDropoff) {
        this.audioDropoff = AudioMath.sanitizeFloat(audioDropoff, 0.0f, 1.0f, 1.0f);
    }

    // ------------------------------------------------------------------
    // Directional audio (0.8.x)
    // ------------------------------------------------------------------

    public float getDirectionality() {
        return AudioMath.sanitizeFloat(directionality, 0.0f, 1.0f, 0.0f);
    }

    public void setDirectionality(float directionality) {
        this.directionality = AudioMath.sanitizeFloat(directionality, 0.0f, 1.0f, 0.0f);
    }

    public int getPlaybackPriority() {
        return Math.max(-1, Math.min(10, playbackPriority));
    }

    public void setPlaybackPriority(int priority) {
        playbackPriority = Math.max(-1, Math.min(10, priority));
    }

    public int getConeAngleDegrees() {
        return Math.max(5, Math.min(350, coneAngleDegrees));
    }

    public void setConeAngleDegrees(int coneAngleDegrees) {
        this.coneAngleDegrees = Math.max(5, Math.min(350, coneAngleDegrees));
    }

    public float getRearAttenuation() {
        return AudioMath.sanitizeFloat(rearAttenuation, 0.0f, 1.0f, 0.9f);
    }

    public void setRearAttenuation(float rearAttenuation) {
        this.rearAttenuation = AudioMath.sanitizeFloat(rearAttenuation, 0.0f, 1.0f, 0.9f);
    }
}
