package com.myapp.myapplication.core.ai;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;

/**
 * The one identity a scene picture is known by, on the phone and on the server.
 *
 * <p>1.7.0 hashed the page text into the file name (word + Chinese gloss + variant), so the
 * prefetch job and the word card produced different names for the same word and every surface
 * downloaded the picture again. 1.7.1 keys on {@code pipeline|word|sense|variant}, which is
 * stable, excludes the Chinese text entirely, and keeps the two senses of <em>bank</em>
 * apart. The server computes the identical 16 hex characters in
 * {@code app/services/ai/scene_identity.py}.</p>
 */
public final class SceneAssetKey {

    /** Bump only together with the server, otherwise cached files stop matching. */
    public static final String PIPELINE = "wf-1.7.1";

    private SceneAssetKey() {
    }

    public static String of(String word, int sense, int variant) {
        String raw = PIPELINE + "|" + normalize(word) + "|s" + Math.max(0, sense)
                + "|v" + Math.max(0, variant);
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-1");
            byte[] hash = digest.digest(raw.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (int i = 0; i < 8; i++) hex.append(String.format("%02x", hash[i]));
            return hex.toString();
        } catch (Exception error) {
            return Integer.toHexString(raw.hashCode());
        }
    }

    /** Human readable slot list id, e.g. {@code bank#s1}; used by the warm-up cursor. */
    public static String slotId(String word, int sense) {
        return normalize(word) + "#s" + Math.max(0, sense);
    }

    public static String normalize(String word) {
        return word == null ? "" : word.trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
    }
}
