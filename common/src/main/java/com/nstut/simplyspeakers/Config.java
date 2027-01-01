package com.nstut.simplyspeakers;

/**
 * Active server policy and local runtime preference values for Simply Speakers.
 */
public class Config {
    /** Local listener preferences; never overwritten by server configuration sync. */
    public static volatile boolean stereoPlayback = false;
    public static volatile int rangeFadeInMillis = 250;
    public static volatile int rangeFadeOutMillis = 250;

    public static void setPlaybackPreferences(boolean stereo, int fadeIn, int fadeOut) {
        stereoPlayback = stereo;
        rangeFadeInMillis = Math.max(0, Math.min(5000, fadeIn));
        rangeFadeOutMillis = Math.max(0, Math.min(5000, fadeOut));
    }

    /**
     * The range of the speaker block.
     */
    public static int speakerRange = 64;
    
    /**
     * The minimum range that can be set.
     */
    public static final int MIN_RANGE = 1;
    
    /**
     * The maximum range that can be set.
     */
    public static final int MAX_RANGE = 512;

    /**
     * Whether to disable audio uploads.
     */
    public static boolean disableUpload = false;

    /**
     * Whether clients may stream remote HTTP(S) audio URLs through this server.
     * Independent of {@link #disableUpload}; when false the server refuses to
     * select URL tracks and clients refuse to open remote HTTP connections.
     */
    public static boolean allowRemoteStreams = false;

    /**
     * The maximum upload size in bytes.
     */
    public static int maxUploadSize = 5 * 1024 * 1024; // 5MB

    /**
     * The minimum upload size that can be set.
     */
    public static final int MIN_UPLOAD_SIZE = 1024; // 1KB

    /**
     * The maximum upload size that can be set.
     */
    public static final int MAX_UPLOAD_SIZE = 100 * 1024 * 1024; // 100MB
    public static final int MAX_FILE_SIZE = 100 * 1024 * 1024; // 100MB hard limit
    
    /**
     * Whether to enable debug logging for troubleshooting.
     */
    public static boolean debugLogging = false;

    /**
     * Maximum client-side audio cache size in bytes before LRU eviction.
     */
    public static volatile long clientCacheLimitBytes = 500L * 1024L * 1024L; // 500MB

    // Local configuration cache for client restoration after disconnecting from a server
    private static int localSpeakerRange = 64;
    private static boolean legacyDisableUpload, legacyAllowRemote;
    private static boolean localDisableUpload = false;
    private static boolean localAllowRemoteStreams = false;
    private static int localMaxUploadSize = 5 * 1024 * 1024;
    private static volatile boolean isRemoteServerActive = false;

    /**
     * Updates the local configuration values (read from the local config file)
     * and initializes active values if not connected to a remote server.
     */
    public static void setLocalConfig(int range, boolean disableUp, int maxUpSize) {
        setLocalConfig(range, disableUp, maxUpSize, legacyAllowRemote);
    }

    /**
     * Updates the local configuration values (read from the local config file)
     * and initializes active values if not connected to a remote server.
     */
    public static void setLocalConfig(int range, boolean disableUp, int maxUpSize, boolean allowRemote) {
        localSpeakerRange = Math.max(MIN_RANGE, Math.min(MAX_RANGE, range));
        legacyDisableUpload = disableUp;
        legacyAllowRemote = allowRemote;
        localDisableUpload = MediaPolicy.SERVER.uploadDisabled(disableUp);
        localAllowRemoteStreams = MediaPolicy.SERVER.streamingEnabled(allowRemote);
        localMaxUploadSize = Math.max(MIN_UPLOAD_SIZE, Math.min(MAX_UPLOAD_SIZE, maxUpSize));

        if (!isRemoteServerActive) {
            speakerRange = localSpeakerRange;
            disableUpload = localDisableUpload;
            allowRemoteStreams = localAllowRemoteStreams;
            maxUploadSize = localMaxUploadSize;
        }
    }

    /**
     * Applies authoritative configuration received from the server.
     */
    public static void applyServerConfig(int range, boolean disableUp, int maxUpSize) {
        applyServerConfig(range, disableUp, maxUpSize, allowRemoteStreams);
    }

    /**
     * Applies authoritative configuration received from the server.
     */
    public static void applyServerConfig(int range, boolean disableUp, int maxUpSize, boolean allowRemote) {
        isRemoteServerActive = true;
        speakerRange = Math.max(MIN_RANGE, Math.min(MAX_RANGE, range));
        disableUpload = disableUp;
        allowRemoteStreams = allowRemote;
        maxUploadSize = Math.max(MIN_UPLOAD_SIZE, Math.min(MAX_UPLOAD_SIZE, maxUpSize));
    }

    /**
     * Restores configuration back to local settings when disconnecting from a remote server.
     */
    public static void restoreLocalConfig() {
        isRemoteServerActive = false;
        speakerRange = localSpeakerRange;
        disableUpload = localDisableUpload;
        allowRemoteStreams = localAllowRemoteStreams;
        maxUploadSize = localMaxUploadSize;
    }

    public static boolean isRemoteServerActive() {
        return isRemoteServerActive;
    }

    /** Static policy query for packet/service code deciding whether URL tracks are permitted. */
    public static boolean isRemoteStreamingAllowed() {
        return allowRemoteStreams;
    }

    static void reapplyMediaPolicy() {
        setLocalConfig(localSpeakerRange, legacyDisableUpload, localMaxUploadSize, legacyAllowRemote);
        // Integrated servers share these fields with the connected client.
        disableUpload = localDisableUpload;
        allowRemoteStreams = localAllowRemoteStreams;
    }

    public static int getLocalSpeakerRange() {
        return localSpeakerRange;
    }

    public static boolean isLocalDisableUpload() {
        return localDisableUpload;
    }

    public static boolean isLocalAllowRemoteStreams() {
        return localAllowRemoteStreams;
    }

    public static int getLocalMaxUploadSize() {
        return localMaxUploadSize;
    }
}
