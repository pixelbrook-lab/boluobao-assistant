package io.local.blbhook.ui;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

/**
 * Toasts posted onto the main thread. Uses the application context when it exists so a
 * finishing host activity is not pinned by the toast.
 */
public final class Toasts {
    private Toasts() {
    }

    public static void show(Context context, CharSequence text) {
        show(context, text, Toast.LENGTH_SHORT);
    }

    public static void showLong(Context context, CharSequence text) {
        show(context, text, Toast.LENGTH_LONG);
    }

    private static void show(final Context context, final CharSequence text, final int duration) {
        if (context == null || text == null || text.length() == 0) {
            return;
        }
        Runnable task = new Runnable() {
            @Override
            public void run() {
                Context host = context.getApplicationContext();
                if (host == null) {
                    host = context;
                }
                try {
                    Toast.makeText(host, text, duration).show();
                } catch (RuntimeException ignored) {
                    // A toast must not take down the host if the window token is gone.
                }
            }
        };
        if (Looper.myLooper() == Looper.getMainLooper()) {
            task.run();
        } else {
            new Handler(Looper.getMainLooper()).post(task);
        }
    }
}
