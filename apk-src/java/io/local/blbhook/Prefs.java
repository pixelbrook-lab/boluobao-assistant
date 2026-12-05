package io.local.blbhook;

import android.content.Context;
import android.content.SharedPreferences;

import java.lang.reflect.Method;

/**
 * Host-process preferences stub. Other agents extend this.
 * {@link #open()} touches nothing until a caller asks for the prefs object,
 * and the XML file is only written when that caller commits an edit.
 */
public final class Prefs {
    public static final String NAME = "blbhook_prefs";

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
