package io.local.blbhook.purify;

import android.content.Context;
import android.content.res.Resources;
import android.view.View;

import java.util.HashMap;
import java.util.Map;

/**
 * Runtime name-to-id resolver for {@code com.sfacg} resources.
 * China 5296 and Google 5297 differ on 6,616 numeric R.id values, so hooks never hardcode 0x7f ids.
 */
public final class HostIds {
    private static final String HOST_PACKAGE = "com.sfacg";
    private static final Map<String, Integer> CACHE = new HashMap<String, Integer>();
    private static final Map<String, Integer> DRAWABLE_CACHE = new HashMap<String, Integer>();

    private HostIds() {
    }

    public static int id(Context context, String name) {
        if (context == null || name == null || name.isEmpty()) {
            return 0;
        }
        synchronized (CACHE) {
            Integer cached = CACHE.get(name);
            if (cached != null) {
                return cached.intValue();
            }
        }
        int resolved = 0;
        try {
            Resources resources = context.getResources();
            if (resources != null) {
                resolved = resources.getIdentifier(name, "id", HOST_PACKAGE);
            }
        } catch (Throwable ignored) {
            resolved = 0;
        }
        synchronized (CACHE) {
            CACHE.put(name, Integer.valueOf(resolved));
        }
        return resolved;
    }

    public static int drawable(Resources resources, String name) {
        if (resources == null || name == null || name.isEmpty()) {
            return 0;
        }
        synchronized (DRAWABLE_CACHE) {
            Integer cached = DRAWABLE_CACHE.get(name);
            if (cached != null) {
                return cached.intValue();
            }
        }
        int resolved = 0;
        try {
            resolved = resources.getIdentifier(name, "drawable", HOST_PACKAGE);
        } catch (Throwable ignored) {
            resolved = 0;
        }
        if (resolved != 0) {
            synchronized (DRAWABLE_CACHE) {
                DRAWABLE_CACHE.put(name, Integer.valueOf(resolved));
            }
        }
        return resolved;
    }

    public static int drawable(Context context, String name) {
        if (context == null || name == null || name.isEmpty()) {
            return 0;
        }
        try {
            return drawable(context.getResources(), name);
        } catch (Throwable ignored) {
            return 0;
        }
    }

    public static int color(Context context, String name) {
        if (context == null || name == null || name.isEmpty()) {
            return 0;
        }
        try {
            int resolved = context.getResources().getIdentifier(name, "color", HOST_PACKAGE);
            return resolved != 0 ? context.getResources().getColor(resolved) : 0;
        } catch (Throwable ignored) {
            return 0;
        }
    }

    public static View find(View root, Context context, String name) {
        if (root == null) {
            return null;
        }
        int resId = id(context != null ? context : root.getContext(), name);
        return resId != 0 ? root.findViewById(resId) : null;
    }

    public static boolean hasAll(View root, Context context, String... names) {
        if (root == null || names == null || names.length == 0) {
            return false;
        }
        Context ctx = context != null ? context : root.getContext();
        for (int i = 0; i < names.length; i++) {
            if (find(root, ctx, names[i]) == null) {
                return false;
            }
        }
        return true;
    }
}
