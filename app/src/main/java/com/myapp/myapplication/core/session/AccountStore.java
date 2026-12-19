package com.myapp.myapplication.core.session;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.UUID;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * V1.3 account/token storage.
 *
 * <p>Access and refresh tokens are encrypted with an AES-256-GCM key that never leaves the
 * Android Keystore, then persisted in a private SharedPreferences file that is excluded from
 * backup (see backup rules). Tokens are never written to logcat or exported learning backups.</p>
 */
public final class AccountStore {

    private static final String PREFS = "wordflow_session";
    private static final String KEY_ALIAS = "wordflow_token_key";
    private static final String KEY_ACCESS = "access_token";
    private static final String KEY_REFRESH = "refresh_token";
    private static final String KEY_USER_ID = "user_id";
    private static final String KEY_USERNAME = "username";
    private static final String KEY_DEVICE = "device_id";
    private static final String KEY_SCOPE = "db_name";
    private static final String KEY_SPEAKING_DRAFT = "speaking_draft";

    private static volatile AccountStore instance;

    private final SharedPreferences preferences;
    private final SecretKey key;

    private AccountStore(Context context) {
        this.preferences = context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        this.key = loadOrCreateKey();
    }

    public static AccountStore get(Context context) {
        if (instance == null) {
            synchronized (AccountStore.class) {
                if (instance == null) {
                    instance = new AccountStore(context);
                }
            }
        }
        return instance;
    }

    private static SecretKey loadOrCreateKey() {
        try {
            KeyStore keyStore = KeyStore.getInstance("AndroidKeyStore");
            keyStore.load(null);
            if (!keyStore.containsAlias(KEY_ALIAS)) {
                KeyGenerator generator = KeyGenerator.getInstance(
                        KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
                generator.init(new KeyGenParameterSpec.Builder(KEY_ALIAS,
                        KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                        .setKeySize(256)
                        .setUserAuthenticationRequired(false)
                        .build());
                generator.generateKey();
            }
            return (SecretKey) keyStore.getKey(KEY_ALIAS, null);
        } catch (Exception e) {
            throw new IllegalStateException("Keystore unavailable for token storage", e);
        }
    }

    private String encrypt(String value) {
        if (value == null || value.isEmpty()) return "";
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key);
            byte[] iv = cipher.getIV();
            byte[] body = cipher.doFinal(value.getBytes(StandardCharsets.UTF_8));
            byte[] blob = new byte[iv.length + body.length];
            System.arraycopy(iv, 0, blob, 0, iv.length);
            System.arraycopy(body, 0, blob, iv.length, body.length);
            return Base64.encodeToString(blob, Base64.NO_WRAP);
        } catch (Exception e) {
            throw new IllegalStateException("Token encryption failed", e);
        }
    }

    private String decrypt(String blob) {
        if (blob == null || blob.isEmpty()) return "";
        try {
            byte[] bytes = Base64.decode(blob, Base64.NO_WRAP);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, bytes, 0, 12));
            return new String(cipher.doFinal(bytes, 12, bytes.length - 12), StandardCharsets.UTF_8);
        } catch (Exception e) {
            // A rotated/cleared keystore simply means "log in again".
            android.util.Log.w("AccountStore", "token decrypt failed: " + e.getClass().getSimpleName()
                    + " " + e.getMessage());
            return "";
        }
    }

    public String accessToken() {
        return decrypt(preferences.getString(KEY_ACCESS, ""));
    }

    public String refreshToken() {
        return decrypt(preferences.getString(KEY_REFRESH, ""));
    }

    public String userId() {
        return preferences.getString(KEY_USER_ID, "");
    }

    public String username() {
        return preferences.getString(KEY_USERNAME, "");
    }

    public String scopeName() {
        return preferences.getString(KEY_SCOPE, "");
    }

    public boolean hasSession() {
        return !userId().isEmpty() && !refreshToken().isEmpty();
    }

    /** Stable per-install device id; generated once and reused for every login. */
    public String deviceId() {
        String existing = preferences.getString(KEY_DEVICE, "");
        if (existing != null && !existing.isEmpty()) return existing;
        String created = "android-" + UUID.randomUUID().toString();
        preferences.edit().putString(KEY_DEVICE, created).apply();
        return created;
    }

    /** Persists tokens + account identity; scopeName becomes the per-account Room file name. */
    public synchronized void save(String accessToken, String refreshToken, String userId, String username,
                     String scopeName, String endpoint) {
        preferences.edit()
                .putString(KEY_ACCESS, encrypt(accessToken))
                .putString(KEY_REFRESH, encrypt(refreshToken))
                .putString(KEY_USER_ID, userId)
                .putString(KEY_USERNAME, username)
                .putString(KEY_SCOPE, scopeName)
                .remove(KEY_SPEAKING_DRAFT)
                .putString("endpoint", endpoint)
                .putString("session_epoch", UUID.randomUUID().toString())
                .apply();
    }

    public String epoch() {
        return preferences.getString("session_epoch", "");
    }

    /**
     * A session saved before {@code endpoint}/{@code session_epoch} existed (or by a login path
     * that skipped them) can never satisfy {@link #bound}: the guard in RetrofitClient throws
     * before the request leaves the process, so the app shows "check your network" forever
     * while the server never sees a single call. Adopt the legacy session once, keeping its
     * tokens, and record which endpoint it actually belongs to.
     */
    public synchronized void adoptLegacy(String endpoint) {
        if (!epoch().isEmpty() || !hasSession()) return;
        preferences.edit()
                .putString("endpoint", endpoint)
                .putString("session_epoch", UUID.randomUUID().toString())
                .apply();
    }

    public synchronized boolean bound(String endpoint, String epoch) {
        return !epoch.isEmpty() && epoch.equals(epoch())
                && endpoint.equals(preferences.getString("endpoint", ""));
    }

    public synchronized boolean updateTokens(String epoch, String previous, String accessToken, String refreshToken) {
        if (!epoch.equals(epoch()) || !previous.equals(refreshToken())) return false;
        preferences.edit()
                .putString(KEY_ACCESS, encrypt(accessToken))
                .putString(KEY_REFRESH, encrypt(refreshToken))
                .apply();
        return true;
    }

    /** One encrypted, unconfirmed speaking turn per signed-in session; no audio is stored. */
    public synchronized boolean saveSpeakingDraft(String expectedEpoch, String json) {
        if (expectedEpoch.isEmpty() || !expectedEpoch.equals(epoch())) return false;
        try {
            return preferences.edit().putString(KEY_SPEAKING_DRAFT, encrypt(json)).commit();
        } catch (IllegalStateException e) {
            return false;
        }
    }

    public synchronized String readSpeakingDraft(String expectedEpoch) {
        if (expectedEpoch.isEmpty() || !expectedEpoch.equals(epoch())) return "";
        return decrypt(preferences.getString(KEY_SPEAKING_DRAFT, ""));
    }

    public synchronized void clearSpeakingDraft(String expectedEpoch) {
        if (!expectedEpoch.isEmpty() && expectedEpoch.equals(epoch())) {
            preferences.edit().remove(KEY_SPEAKING_DRAFT).apply();
        }
    }

    public synchronized void clear() {
        preferences.edit()
                .remove(KEY_ACCESS)
                .remove(KEY_REFRESH)
                .remove(KEY_USER_ID)
                .remove(KEY_USERNAME)
                .remove(KEY_SCOPE).remove("endpoint").remove("session_epoch")
                .remove(KEY_SPEAKING_DRAFT)
                .apply();
    }
}
