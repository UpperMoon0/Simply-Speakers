package com.nstut.simplyspeakers;

/**
 * Shared validation rules for links between main and proxy speakers.
 */
public final class SpeakerLink {
    // Older placed blocks accepted vanilla's full UTF field. Preserve saved identities
    // without trimming two networks to the same prefix when opening a mounted screen.
    public static final int SAVED_ID_LIMIT = 32767;
    public static final int SAVED_KEY_LIMIT = SAVED_ID_LIMIT + 256 + "/net_".length();

    public static boolean fitsNewLink(String dimension, String id) {
        return id.length() <= 256 && (id.isEmpty() || dimension.length() + "/net_".length() + id.length() <= 512);
    }

    /** Keep the client report small even for a pre-existing, unusually long saved network. */
    public static String reportKey(String key) {
        if (key.length() <= 512) return key;
        return "@" + java.util.UUID.nameUUIDFromBytes(key.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    private SpeakerLink() {
    }

    /**
     * An empty or whitespace-only ID represents an unlinked speaker.
     */
    public static boolean isLinkableId(String speakerId) {
        return speakerId != null && !speakerId.trim().isEmpty();
    }
}
