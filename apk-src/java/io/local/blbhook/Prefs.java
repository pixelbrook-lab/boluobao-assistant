package io.local.blbhook;

import android.content.Context;
import android.content.SharedPreferences;

import java.lang.reflect.Method;

public final class Prefs {
    public static final String NAME = "blbhook_prefs";
    public static final String AUTO_SIGNIN = "auto_signin";
    public static final String CLAIM_REWARDS = "claim_rewards";
    public static final String HINT_SHOWN = "hint_shown";
    public static final String LAST_ATTEMPT_DATE = "last_attempt_date";
    public static final String LAST_SUCCESS_DATE = "last_success_date";
    public static final String LAST_OUTCOME = "last_outcome";
    public static final String LAST_MESSAGE = "last_message";
    public static final String LAST_UPDATE_TIME = "last_update_time";
    public static final String SIGNED_DATE = "signed_date";
    public static final String SIGNED_TODAY = "signed_today";
    public static final String CONTINUE_DAYS = "continue_days";
    public static final String DEBUG = "debug";

    private Prefs() {
    }

    public static SharedPreferences open() {
        Context app = getCurrentApplication();
        if (app == null) {
            return null;
        }
        Context storage = app.getApplicationContext();
        if (storage == null) {
            storage = app;
        }
        return storage.getSharedPreferences(NAME, Context.MODE_PRIVATE);
    }

    public static boolean getBoolean(String key, boolean fallback) {
        SharedPreferences prefs = open();
        return prefs == null ? fallback : prefs.getBoolean(key, fallback);
    }

    public static String getString(String key, String fallback) {
        SharedPreferences prefs = open();
        return prefs == null ? fallback : prefs.getString(key, fallback);
    }

    public static int getInt(String key, int fallback) {
        SharedPreferences prefs = open();
        return prefs == null ? fallback : prefs.getInt(key, fallback);
    }

    public static long getLong(String key, long fallback) {
        SharedPreferences prefs = open();
        return prefs == null ? fallback : prefs.getLong(key, fallback);
    }

    public static void putBoolean(String key, boolean value) {
        SharedPreferences prefs = open();
        if (prefs != null) {
            prefs.edit().putBoolean(key, value).apply();
        }
    }

    public static void putString(String key, String value) {
        SharedPreferences prefs = open();
        if (prefs != null) {
            prefs.edit().putString(key, value).apply();
        }
    }

    public static void putInt(String key, int value) {
        SharedPreferences prefs = open();
        if (prefs != null) {
            prefs.edit().putInt(key, value).apply();
        }
    }

    public static void putLong(String key, long value) {
        SharedPreferences prefs = open();
        if (prefs != null) {
            prefs.edit().putLong(key, value).apply();
        }
    }

    public static Context getCurrentApplication() {
        try {
            Class<?> activityThread = Class.forName("android.app.ActivityThread");
            Method current = activityThread.getDeclaredMethod("currentApplication");
            current.setAccessible(true);
            Object app = current.invoke(null);
            return (app instanceof Context) ? (Context) app : null;
        } catch (Throwable ignored) {
            return null;
        }
    }
}
