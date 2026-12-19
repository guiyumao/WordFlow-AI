package com.myapp.myapplication.core.session;

import android.content.Context;
import android.content.SharedPreferences;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * Local data isolation policy: one Room database file per account.
 *
 * <p>Guest (not logged in) keeps the historical {@code wordflow_ai.db} file so existing users
 * never lose offline learning. Every logged-in account gets {@code wordflow_ai_<hash>.db};
 * public vocabulary is downloaded per account, which is the accepted cost of keeping private
 * rows physically separate (no accidental cross-account DAO reads are possible).</p>
 */
public final class AccountScope {

    public static final String GUEST_DB = "wordflow_ai.db";

    private static final String PREFS = "wordflow_account";
    private static final String KEY_DB = "db_name";

    private AccountScope() {
    }

    public static String identity(String instance, String endpoint, String id) {
        if (id == null || id.trim().isEmpty() || endpoint == null || endpoint.isEmpty())
            throw new IllegalArgumentException("Missing account identity");
        String server = instance == null || instance.trim().isEmpty()
                ? "url:" + endpoint : "id:" + instance.trim();
        return "v2:" + server.length() + ":" + server + ":" + id;
    }

    public static String databaseNameFor(String userId) {
        if (userId == null || userId.trim().isEmpty()) return GUEST_DB;
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(userId.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder("wordflow_ai_");
            for (int i = 0; i < (userId.startsWith("v2:") ? 16 : 6); i++) sb.append(String.format("%02x", hash[i]));
            return sb.append(".db").toString();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    public static String activeDatabaseName(Context context) {
        // Session identity is authoritative even after a crash between login and UI restart.
        AccountStore store = AccountStore.get(context);
        String name = store.scopeName();
        return store.hasSession() && name != null && name.matches("wordflow_ai_[a-f0-9]{12,32}\\.db")
                ? name : GUEST_DB;
    }

    public static void setActiveDatabaseName(Context context, String name) {
        prefs(context).edit().putString(KEY_DB, name).apply();
    }

    public static boolean hasGuestDatabase(Context context) {
        return context.getDatabasePath(GUEST_DB).exists();
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
