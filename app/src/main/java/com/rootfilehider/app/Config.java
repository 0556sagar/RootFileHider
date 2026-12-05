package com.rootfilehider.app;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.SharedPreferences;

/** Shared keys/defaults. Used by both the UI process and the LSPosed hook (via XSharedPreferences). */
public final class Config {
    private Config() {}

    public static final String PREFS_NAME = "hidden_files_prefs";

    public static final String KEY_PATHS = "hidden_paths";          // custom paths (kept for compatibility)
    public static final String KEY_ALLOWED = "allowed_sdcard";      // whitelisted top-level /sdcard folders
    public static final String KEY_HIDDEN_APPS = "hidden_apps";     // package names hidden from scoped apps
    public static final String KEY_RECOVERY = "hide_recovery";
    public static final String KEY_SDCARD = "hide_sdcard_nonstd";
    public static final String KEY_ANDROID = "hide_android_nonstd";
    public static final String KEY_LOCAL_TMP = "hide_local_tmp";
    public static final String KEY_PTY = "hide_pty";

    public static final boolean DEF_RECOVERY = true;
    public static final boolean DEF_SDCARD = false;
    public static final boolean DEF_ANDROID = true;
    public static final boolean DEF_LOCAL_TMP = true;
    public static final boolean DEF_PTY = false;

    public static HideRules load(SharedPreferences p) {
        return new HideRules(
                p.getBoolean(KEY_RECOVERY, DEF_RECOVERY),
                p.getBoolean(KEY_SDCARD, DEF_SDCARD),
                p.getBoolean(KEY_ANDROID, DEF_ANDROID),
                p.getBoolean(KEY_LOCAL_TMP, DEF_LOCAL_TMP),
                p.getBoolean(KEY_PTY, DEF_PTY),
                p.getStringSet(KEY_PATHS, null),
                p.getStringSet(KEY_ALLOWED, null),
                p.getStringSet(KEY_HIDDEN_APPS, null));
    }

    /** World-readable prefs so LSPosed's XSharedPreferences can read them; falls back to private. */
    @SuppressWarnings("deprecation")
    @SuppressLint("WorldReadableFiles")
    public static SharedPreferences open(Context c) {
        try {
            return c.getSharedPreferences(PREFS_NAME, Context.MODE_WORLD_READABLE);
        } catch (SecurityException e) {
            return c.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        }
    }
}
