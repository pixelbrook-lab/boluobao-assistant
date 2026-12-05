package io.local.blbhook.ui;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.view.View;

import java.lang.reflect.Field;
import java.util.WeakHashMap;

/**
 * Long-press entry on the host 「我的」 tab. Click listeners already installed by the host are not replaced.
 * An existing long-click listener is chained when it can be read, then {@code onOpen} runs and the event is consumed.
 */
public final class EntryAnchor {
    private static final String HOST_PACKAGE = "com.sfacg";
    private static final String CONTAINER_ID = "main_tab_container5";
    private static final String IMAGE_ID = "main_tab_image5";
    private static final String MARKER = "io.local.blbhook.ui.EntryAnchor";

    /** Weak keys so a detached tab view can be collected. Values do not point back at the view. */
    private static final WeakHashMap<View, String> ATTACHED = new WeakHashMap<View, String>();

    private EntryAnchor() {
    }

    /**
     * Attaches once. Returns true when a listener is already attached or was attached now.
     * Call on the main thread after the tab hierarchy exists. A false result is retryable.
     */
    public static boolean attachLongPress(Activity host, final Runnable onOpen) {
        if (host == null || onOpen == null) {
            return false;
        }
        if (Looper.myLooper() != Looper.getMainLooper()) {
            return false;
        }
        int containerId = identifier(host, CONTAINER_ID);
        View anchor = containerId != 0 ? host.findViewById(containerId) : null;
        int tagKey = containerId;
        if (anchor == null) {
            int imageId = identifier(host, IMAGE_ID);
            anchor = imageId != 0 ? host.findViewById(imageId) : null;
            tagKey = imageId;
        }
        if (anchor == null) {
            return false;
        }
        if (alreadyAttached(anchor, tagKey)) {
            return true;
        }
        final View.OnLongClickListener previous = currentLongClick(anchor);
        anchor.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                if (previous != null) {
                    try {
                        previous.onLongClick(v);
                    } catch (RuntimeException ignored) {
                        // Host listener failed. Still open the sheet.
                    }
                }
                if (Looper.myLooper() == Looper.getMainLooper()) {
                    onOpen.run();
                } else {
                    new Handler(Looper.getMainLooper()).post(onOpen);
                }
                return true;
            }
        });
        anchor.setLongClickable(true);
        mark(anchor, tagKey);
        return true;
    }

    private static int identifier(Activity host, String name) {
        try {
            return host.getResources().getIdentifier(name, "id", HOST_PACKAGE);
        } catch (RuntimeException ignored) {
            return 0;
        }
    }

    private static boolean alreadyAttached(View view, int tagKey) {
        if (tagKey != 0) {
            try {
                if (MARKER.equals(view.getTag(tagKey))) {
                    return true;
                }
            } catch (RuntimeException ignored) {
                // Keyed tags reject non-application ids. The weak map still dedups.
            }
        }
        synchronized (ATTACHED) {
            return MARKER.equals(ATTACHED.get(view));
        }
    }

    private static void mark(View view, int tagKey) {
        if (tagKey != 0) {
            try {
                // Do not overwrite a tag the host already stored under this key.
                if (view.getTag(tagKey) == null) {
                    view.setTag(tagKey, MARKER);
                }
            } catch (RuntimeException ignored) {
                // Dedup still works through ATTACHED.
            }
        }
        synchronized (ATTACHED) {
            ATTACHED.put(view, MARKER);
        }
    }

    private static View.OnLongClickListener currentLongClick(View view) {
        try {
            Field infoField = View.class.getDeclaredField("mListenerInfo");
            infoField.setAccessible(true);
            Object info = infoField.get(view);
            if (info == null) {
                return null;
            }
            Field longField = info.getClass().getDeclaredField("mOnLongClickListener");
            longField.setAccessible(true);
            Object listener = longField.get(info);
            if (listener instanceof View.OnLongClickListener) {
                return (View.OnLongClickListener) listener;
            }
        } catch (Throwable ignored) {
            return null;
        }
        return null;
    }
}
