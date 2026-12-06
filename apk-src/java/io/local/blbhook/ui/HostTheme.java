package io.local.blbhook.ui;

import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.Typeface;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.View;
import android.widget.CompoundButton;

import java.lang.reflect.Method;

/**
 * Palette taken from {@code com.sfacg} color resources, with hard-coded fallbacks.
 * Missing resources are skipped. Nothing here throws if a name is absent.
 */
public final class HostTheme {
    public static final String HOST_PACKAGE = "com.sfacg";
    private static Boolean hostNightState;

    public final boolean night;
    public final int brand;
    public final int accent;
    public final int gradientStart;
    public final int gradientEnd;
    public final int textPrimary;
    public final int textSecondary;
    public final int hint;
    public final int pageBackground;
    public final int cardBackground;
    public final int divider;
    public final int paleAccent;
    public final int success;
    public final int danger;
    /** Card corner radius in pixels (12dp). */
    public final float radiusCard;
    /** Host {@code font/d_din} when it loads; otherwise null. */
    public final Typeface numberFace;

    private final DisplayMetrics metrics;

    private HostTheme(boolean night, int brand, int accent, int gradientStart, int gradientEnd,
                       int textPrimary, int textSecondary, int hint, int pageBackground,
                       int cardBackground, int divider, int paleAccent, int success, int danger,
                       float radiusCard, Typeface numberFace, DisplayMetrics metrics) {
        this.night = night;
        this.brand = brand;
        this.accent = accent;
        this.gradientStart = gradientStart;
        this.gradientEnd = gradientEnd;
        this.textPrimary = textPrimary;
        this.textSecondary = textSecondary;
        this.hint = hint;
        this.pageBackground = pageBackground;
        this.cardBackground = cardBackground;
        this.divider = divider;
        this.paleAccent = paleAccent;
        this.success = success;
        this.danger = danger;
        this.radiusCard = radiusCard;
        this.numberFace = numberFace;
        this.metrics = metrics;
    }

    public static HostTheme resolve(Context context) {
        if (context == null) {
            throw new IllegalArgumentException("context");
        }
        DisplayMetrics metrics = new DisplayMetrics();
        metrics.setTo(context.getResources().getDisplayMetrics());
        boolean night = isNight(context);

        // Brand resources have no values-night override, so they are safe in both modes.
        int brand = color(context, 0xFFFF403A, "color_FF403A", "main_color_orange");
        int accent = color(context, 0xFFFF5D46, "color_FF5D46", "orange_text");
        int gradientStart = color(context, 0xFFFF684A, "color_FF684A");
        int gradientEnd = color(context, 0xFFFF3E39, "color_FF3E39");
        int success = 0xFF2E9B57;
        int danger = 0xFFD23B3B;

        int textPrimary;
        int textSecondary;
        int hint;
        int pageBackground;
        int cardBackground;
        int divider;
        int paleAccent;
        if (night) {
            // color_181818 is dark text in day mode and the night page color. Do not use it for text.
            // night_bg_color is #000000 and is intentionally not the sheet background.
            textPrimary = 0xFFFFFFFF;
            textSecondary = color(context, 0xFF999999, "color_999999");
            hint = 0xFF7A7A7A;
            pageBackground = color(context, 0xFF181818, "color_181818");
            cardBackground = color(context, 0xFF2D2D2D, "color_2D2D2D", "color_353535");
            divider = 0xFF3A3A3A;
            paleAccent = 0xFF3A2A28;
        } else {
            textPrimary = color(context, 0xFF181818, "color_181818", "novel_detail_normal_text_color");
            textSecondary = color(context, 0xFF999999, "color_999999");
            hint = color(context, 0xFF999999, "color_999999");
            pageBackground = color(context, 0xFFF5F6F5, "catory_color", "color_F5F6F5");
            cardBackground = color(context, 0xFFFFFFFF, "white");
            divider = color(context, 0xFFDFDFDF, "color_DFDFDF", "color_dfdfdf");
            paleAccent = color(context, 0xFFFFF2F1, "color_FFF2F1", "color_FEF8F7", "color_FEF6F6");
        }
        float radiusCard = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 12f, metrics);
        return new HostTheme(night, brand, accent, gradientStart, gradientEnd, textPrimary,
                textSecondary, hint, pageBackground, cardBackground, divider, paleAccent,
                success, danger, radiusCard, loadNumberFace(context), metrics);
    }

    public static boolean isNight(Context context) {
        int mode = context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        if (mode == Configuration.UI_MODE_NIGHT_YES) {
            hostNightState = Boolean.TRUE;
            return true;
        }
        // The host's custom night switch changes its skin without changing the system uiMode.
        if (context instanceof Activity) {
            try {
                int id = context.getResources().getIdentifier(
                        "switch_day_night_mode", "id", HOST_PACKAGE);
                View view = id == 0 ? null : ((Activity) context).findViewById(id);
                if (view instanceof CompoundButton) {
                    hostNightState = ((CompoundButton) view).isChecked();
                }
            } catch (RuntimeException ignored) {
            }
        }
        return hostNightState != null && hostNightState.booleanValue();
    }

    /** Density-independent pixels to pixels. */
    public int dp(float value) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, metrics));
    }

    /** Scaled pixels to pixels. */
    public int sp(float value) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, value, metrics));
    }

    private static int color(Context context, int fallback, String... names) {
        Resources resources = context.getResources();
        for (int i = 0; i < names.length; i++) {
            try {
                int id = resources.getIdentifier(names[i], "color", HOST_PACKAGE);
                if (id != 0) {
                    return resources.getColor(id, context.getTheme());
                }
            } catch (RuntimeException ignored) {
                // Missing, blocked, or themed lookup failed. Try the next name.
            }
        }
        return fallback;
    }

    private static Typeface loadNumberFace(Context context) {
        int id;
        try {
            id = context.getResources().getIdentifier("d_din", "font", HOST_PACKAGE);
        } catch (RuntimeException ignored) {
            return null;
        }
        if (id == 0) {
            return null;
        }
        Typeface compat = loadViaResourcesCompat(context, id);
        if (compat != null) {
            return compat;
        }
        try {
            return context.getResources().getFont(id);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    /**
     * The host ships AndroidX, but this module compiles against android.jar only.
     * Reflective {@code ResourcesCompat.getFont} is the spec path; {@link Resources#getFont(int)} is the fallback.
     */
    private static Typeface loadViaResourcesCompat(Context context, int fontId) {
        try {
            Class<?> type = Class.forName("androidx.core.content.res.ResourcesCompat", false,
                    context.getClassLoader());
            Method getFont = type.getMethod("getFont", Context.class, int.class);
            Object result = getFont.invoke(null, context, Integer.valueOf(fontId));
            if (result instanceof Typeface) {
                return (Typeface) result;
            }
        } catch (Throwable ignored) {
            return null;
        }
        return null;
    }
}
