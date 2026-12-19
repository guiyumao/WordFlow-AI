package com.myapp.myapplication.core.session;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Account-independent connection settings.
 *
 * <p>V1.3 opens a separate Room database per account, so a server URL stored in Room would
 * disappear as soon as the user logs in (the new account database starts empty and falls back to
 * the emulator default 10.0.2.2). The backend address belongs to the device, not to an account,
 * so it is persisted in SharedPreferences and used as the primary source when Retrofit warms up.
 * Room rows are still read as a fallback for older installs.</p>
 */
public final class ConnectionPrefs {

    private static final String PREFS = "wordflow_connection";
    private static final String KEY_URL = "server_url";
    private static final String KEY_TOKEN = "client_token";

    private ConnectionPrefs() {
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static String serverUrl(Context context, String fallback) {
        String value = prefs(context).getString(KEY_URL, "");
        return value == null || value.trim().isEmpty() ? fallback : value.trim();
    }

    public static String clientToken(Context context) {
        String value = prefs(context).getString(KEY_TOKEN, "");
        return value == null ? "" : value;
    }

    public static void save(Context context, String url, String token) {
        SharedPreferences.Editor editor = prefs(context).edit();
        if (url != null && !url.trim().isEmpty()) {
            editor.putString(KEY_URL, url.trim());
        }
        if (token != null) {
            editor.putString(KEY_TOKEN, token);
        }
        editor.apply();
    }
}
