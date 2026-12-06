package io.local.blbhook.export;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.Set;
import java.util.WeakHashMap;

import io.github.libxposed.api.XposedModule;
import io.local.blbhook.HostHooks;
import io.local.blbhook.Prefs;
import io.local.blbhook.purify.HostIds;
import io.local.blbhook.ui.HostTheme;
import io.local.blbhook.ui.Toasts;

public final class NovelDetailHooks {
    private static final String TAG = "BLBHook";
    private static final String[] DETAIL_ACTIVITIES = {
            "com.sf.ui.novel.detail.NovelDetailListActivity",
            "com.dy.sf.ui.novel.detail.NovelDetailListActivity"
    };
    private static final String[] ID_KEYS = {
            "novelId", "novelID", "novel_id", "bookId", "bookID", "id"
    };
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final String EXPORT_TAB_TAG = "blbhook_detail_export_item";
    private static final Set<String> HOOKED_METHODS = new HashSet<String>();
    private static final Set<String> EXTRA_KEYS_LOGGED = new HashSet<String>();
    private static final WeakHashMap<View, Boolean> ATTACHED = new WeakHashMap<View, Boolean>();

    private static Activity currentDetail;
    private static long currentNovelId;
    private static boolean detailResumed;
    private static boolean installed;

    private NovelDetailHooks() {
    }

    public static synchronized void install(XposedModule module, Application application) {
        if (module == null || application == null || installed) {
            return;
        }
        installed = true;
        for (String className : DETAIL_ACTIVITIES) {
            try {
                Class<?> type = Class.forName(className, false, application.getClassLoader());
                hookLifecycle(module, type, "onResume");
                hookLifecycle(module, type, "onPause");
                hookLifecycle(module, type, "onDestroy");
            } catch (ClassNotFoundException ignored) {
            } catch (Throwable error) {
                Log.w(TAG, "Novel detail hook unavailable: " + error.getClass().getSimpleName());
            }
        }
    }

    private static void hookLifecycle(XposedModule module, Class<?> type, String name)
            throws NoSuchMethodException {
        Method method = resolveLifecycle(type, name);
        String signature = method.toString();
        synchronized (HOOKED_METHODS) {
            if (!HOOKED_METHODS.add(signature)) {
                return;
            }
        }
        module.hook(method).setId("blbhook-novel-detail-" + name + "-" + HOOKED_METHODS.size())
                .intercept(chain -> {
                    Object result = chain.proceed();
                    Object self = chain.getThisObject();
                    if (self instanceof Activity && isDetail((Activity) self)) {
                        if ("onResume".equals(name)) {
                            onDetailResumed((Activity) self);
                        } else if ("onPause".equals(name)) {
                            onDetailPaused((Activity) self);
                        } else {
                            onDetailDestroyed((Activity) self);
                        }
                    }
                    return result;
                });
    }

    private static Method resolveLifecycle(Class<?> type, String name) throws NoSuchMethodException {
        Class<?> current = type;
        while (current != null) {
            try {
                return current.getDeclaredMethod(name);
            } catch (NoSuchMethodException ignored) {
                current = current.getSuperclass();
            }
        }
        throw new NoSuchMethodException(type.getName() + "." + name);
    }

    private static boolean isDetail(Activity activity) {
        String name = activity.getClass().getName();
        for (String expected : DETAIL_ACTIVITIES) {
            if (expected.equals(name)) {
                return true;
            }
        }
        return false;
    }

    private static void onDetailResumed(Activity activity) {
        synchronized (NovelDetailHooks.class) {
            currentDetail = activity;
            detailResumed = true;
            currentNovelId = resolveNovelId(activity);
        }
        logExtraSchemaOnce(activity);
        attachDownloadWhenReady(activity, 0);
    }

    private static void onDetailPaused(Activity activity) {
        synchronized (NovelDetailHooks.class) {
            if (currentDetail == activity) {
                detailResumed = false;
            }
        }
    }

    private static void onDetailDestroyed(Activity activity) {
        synchronized (NovelDetailHooks.class) {
            if (currentDetail == activity) {
                currentDetail = null;
                currentNovelId = 0L;
                detailResumed = false;
            }
        }
    }

    public static Activity foregroundDetail() {
        synchronized (NovelDetailHooks.class) {
            if (!detailResumed || currentDetail == null || currentDetail.isFinishing()
                    || currentDetail.isDestroyed()) {
                return null;
            }
            return currentDetail;
        }
    }

    public static long currentNovelId() {
        synchronized (NovelDetailHooks.class) {
            return detailResumed ? currentNovelId : 0L;
        }
    }

    public static void openFromPanel(Activity panelActivity) {
        Activity detail = foregroundDetail();
        if (detail == null) {
            Toasts.show(panelActivity, "请先打开书籍详情页，点击「导出」按钮");
            return;
        }
        NovelExportSheet.show(detail);
    }

    private static long resolveNovelId(Activity activity) {
        Intent intent = activity.getIntent();
        Bundle extras = intent == null ? null : intent.getExtras();
        if (extras != null) {
            for (String key : ID_KEYS) {
                if (extras.containsKey(key)) {
                    long value = positiveLong(extras.get(key));
                    if (value > 0L) {
                        return value;
                    }
                }
            }
        }
        Class<?> type = activity.getClass();
        while (type != null && type != Activity.class) {
            for (Field field : type.getDeclaredFields()) {
                for (String key : ID_KEYS) {
                    if (!key.equals(field.getName())) {
                        continue;
                    }
                    try {
                        field.setAccessible(true);
                        long value = positiveLong(field.get(activity));
                        if (value > 0L) {
                            return value;
                        }
                    } catch (Throwable ignored) {
                    }
                }
            }
            type = type.getSuperclass();
        }
        return HostHooks.lastNovelId();
    }

    private static long positiveLong(Object value) {
        try {
            if (value instanceof Number) {
                long result = ((Number) value).longValue();
                return result > 0L ? result : 0L;
            }
            if (value instanceof String) {
                long result = Long.parseLong((String) value);
                return result > 0L ? result : 0L;
            }
        } catch (NumberFormatException ignored) {
        }
        return 0L;
    }

    private static void logExtraSchemaOnce(Activity activity) {
        if (!Prefs.getBoolean(Prefs.DEBUG, false)) {
            return;
        }
        String className = activity.getClass().getName();
        synchronized (EXTRA_KEYS_LOGGED) {
            if (!EXTRA_KEYS_LOGGED.add(className)) {
                return;
            }
        }
        StringBuilder keys = new StringBuilder();
        Intent intent = activity.getIntent();
        Bundle extras = intent == null ? null : intent.getExtras();
        if (extras != null) {
            for (String key : extras.keySet()) {
                Object value = extras.get(key);
                if (keys.length() > 0) {
                    keys.append(',');
                }
                keys.append(key).append(':')
                        .append(value == null ? "null" : value.getClass().getSimpleName());
            }
        }
        Log.d(TAG, "Novel detail intent extra names/types=" + keys);
    }

    private static void attachDownloadWhenReady(final Activity activity, final int attempt) {
        if (activity.isFinishing() || activity.isDestroyed()) {
            return;
        }
        boolean attached = attach(activity, "cache_download") | attach(activity, "iv_download");
        boolean injected = ensureExportButton(activity);
        if ((!attached || !injected) && attempt < 8) {
            MAIN.postDelayed(new Runnable() {
                @Override
                public void run() {
                    attachDownloadWhenReady(activity, attempt + 1);
                }
            }, 400L);
        }
    }

    private static boolean ensureExportButton(final Activity activity) {
        View decor = activity.getWindow() == null ? null : activity.getWindow().getDecorView();
        if (decor == null) {
            return false;
        }
        View allMenu = HostIds.find(decor, activity, "allmenu_layout");
        if (!(allMenu instanceof ViewGroup)) {
            return false;
        }
        LinearLayout bar = findActionBar((ViewGroup) allMenu);
        if (bar == null) {
            return false;
        }
        View downloadLabel = HostIds.find(bar, activity, "cache_download");
        View downloadIcon = HostIds.find(bar, activity, "iv_download");
        for (int i = 0; i < bar.getChildCount(); i++) {
            View child = bar.getChildAt(i);
            if (EXPORT_TAB_TAG.equals(child.getTag())) {
                refreshExportTabStyle(child, downloadLabel);
                return true;
            }
        }
        View downloadItem = findDirectBarChild(bar, downloadLabel);
        if (downloadItem == null) {
            downloadItem = findDirectBarChild(bar, downloadIcon);
        }
        if (downloadItem == null) {
            return false;
        }
        int insertIndex = bar.indexOfChild(downloadItem) + 1;
        FrameLayout exportTab = buildExportTab(activity, bar, downloadItem, downloadIcon,
                downloadLabel);
        rebalanceTrailingButtons(activity, bar, insertIndex, exportTab.getLayoutParams().width);
        bar.addView(exportTab, insertIndex);
        return true;
    }

    private static LinearLayout findActionBar(ViewGroup allMenu) {
        if (allMenu instanceof LinearLayout && ((LinearLayout) allMenu).getOrientation() == LinearLayout.HORIZONTAL) {
            return (LinearLayout) allMenu;
        }
        for (int i = 0; i < allMenu.getChildCount(); i++) {
            View child = allMenu.getChildAt(i);
            if (child instanceof LinearLayout
                    && ((LinearLayout) child).getOrientation() == LinearLayout.HORIZONTAL) {
                return (LinearLayout) child;
            }
        }
        return null;
    }

    private static View findDirectBarChild(LinearLayout bar, View descendant) {
        View cursor = descendant;
        while (cursor != null && cursor.getParent() instanceof View) {
            View parent = (View) cursor.getParent();
            if (parent == bar) {
                return cursor;
            }
            cursor = parent;
        }
        return null;
    }

    private static FrameLayout buildExportTab(final Activity activity, LinearLayout bar,
                                              View downloadItem, View downloadIcon,
                                              View downloadLabel) {
        FrameLayout tab = new FrameLayout(activity);
        tab.setTag(EXPORT_TAB_TAG);
        tab.setClickable(true);
        tab.setFocusable(true);
        tab.setContentDescription("导出");
        TypedValue outValue = new TypedValue();
        if (activity.getTheme().resolveAttribute(
                android.R.attr.selectableItemBackgroundBorderless, outValue, true)) {
            tab.setBackgroundResource(outValue.resourceId);
        }

        int tabWidth = dp(activity, 48);
        int tabHeight = ViewGroup.LayoutParams.MATCH_PARENT;
        ViewGroup.LayoutParams dlRaw = downloadItem.getLayoutParams();
        if (dlRaw != null) {
            if (dlRaw.width > 0) {
                tabWidth = Math.min(dlRaw.width, dp(activity, 48));
            } else if (downloadItem.getWidth() > 0) {
                tabWidth = Math.min(downloadItem.getWidth(), dp(activity, 48));
            }
            if (dlRaw.height != 0) {
                tabHeight = dlRaw.height;
            }
        }
        LinearLayout.LayoutParams tabLp = new LinearLayout.LayoutParams(tabWidth, tabHeight);
        tab.setLayoutParams(tabLp);

        LinearLayout inner = new LinearLayout(activity);
        inner.setOrientation(LinearLayout.VERTICAL);
        inner.setGravity(Gravity.CENTER_HORIZONTAL);
        inner.setPadding(0, 0, 0, 0);

        int iconW = dp(activity, 24);
        int iconH = dp(activity, 24);
        if (downloadIcon != null && downloadIcon.getLayoutParams() != null) {
            ViewGroup.LayoutParams ilp = downloadIcon.getLayoutParams();
            if (ilp.width > 0) {
                iconW = ilp.width;
            } else if (downloadIcon.getWidth() > 0) {
                iconW = downloadIcon.getWidth();
            }
            if (ilp.height > 0) {
                iconH = ilp.height;
            } else if (downloadIcon.getHeight() > 0) {
                iconH = downloadIcon.getHeight();
            }
        }

        HostTheme theme = HostTheme.resolve(activity);
        int iconColor = theme.brand;
        int labelColor = theme.textPrimary;
        TextView sourceText = downloadLabel instanceof TextView ? (TextView) downloadLabel : null;

        ImageView iconView = new ImageView(activity);
        iconView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        iconView.setImageDrawable(new ExportIconDrawable(iconColor));
        inner.addView(iconView, new LinearLayout.LayoutParams(iconW, iconH));

        TextView textView = new TextView(activity);
        textView.setText("导出");
        textView.setSingleLine(true);
        textView.setGravity(Gravity.CENTER);
        textView.setTextColor(labelColor);
        if (sourceText != null) {
            textView.setTextSize(TypedValue.COMPLEX_UNIT_PX, sourceText.getTextSize());
            Typeface face = sourceText.getTypeface();
            if (face != null) {
                textView.setTypeface(face);
            }
            textView.setIncludeFontPadding(sourceText.getIncludeFontPadding());
        } else {
            textView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        }
        int topGap = dp(activity, 4);
        if (downloadIcon != null && downloadLabel != null && downloadLabel.getTop() > 0
                && downloadIcon.getBottom() > 0) {
            int measuredGap = downloadLabel.getTop() - downloadIcon.getBottom();
            if (measuredGap >= 0 && measuredGap <= dp(activity, 8)) {
                topGap = measuredGap;
            }
        }
        LinearLayout.LayoutParams labelLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        labelLp.topMargin = topGap;
        inner.addView(textView, labelLp);

        FrameLayout.LayoutParams innerLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER);
        tab.addView(inner, innerLp);

        tab.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Activity detail = foregroundDetail();
                Activity target = detail != null ? detail : activity;
                if (!target.isFinishing() && !target.isDestroyed()) {
                    NovelExportSheet.show(target);
                } else {
                    Toasts.show(v.getContext(), "请重新打开书籍详情页后导出");
                }
            }
        });
        return tab;
    }

    private static void refreshExportTabStyle(View tab, View downloadLabel) {
        if (!(tab instanceof ViewGroup)) {
            return;
        }
        HostTheme theme = HostTheme.resolve(tab.getContext());
        View inner = ((ViewGroup) tab).getChildAt(0);
        if (inner instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) inner;
            for (int i = 0; i < group.getChildCount(); i++) {
                View child = group.getChildAt(i);
                if (child instanceof ImageView) {
                    ((ImageView) child).setImageDrawable(new ExportIconDrawable(theme.brand));
                } else if (child instanceof TextView) {
                    ((TextView) child).setTextColor(theme.textPrimary);
                }
            }
        }
    }

    private static void rebalanceTrailingButtons(Context context, LinearLayout bar, int startIndex,
                                                 int addedTabWidth) {
        int count = bar.getChildCount();
        if (startIndex >= count) {
            return;
        }
        int barWidth = bar.getWidth() > 0
                ? bar.getWidth()
                : context.getResources().getDisplayMetrics().widthPixels;
        int fixedBefore = addedTabWidth;
        for (int i = 0; i < startIndex; i++) {
            fixedBefore += Math.max(bar.getChildAt(i).getWidth(), 0);
        }
        int trailingCount = count - startIndex;
        float weightSum = 0f;
        int fixedTrailing = 0;
        for (int i = startIndex; i < count; i++) {
            View child = bar.getChildAt(i);
            ViewGroup.LayoutParams raw = child.getLayoutParams();
            if (raw instanceof LinearLayout.LayoutParams) {
                LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) raw;
                fixedTrailing += lp.leftMargin + lp.rightMargin;
                if (lp.weight > 0f) {
                    weightSum += lp.weight;
                } else if (lp.width > 0) {
                    fixedTrailing += lp.width;
                } else if (child.getWidth() > 0) {
                    fixedTrailing += child.getWidth();
                }
            }
        }
        boolean overflowRisk = barWidth > 0
                && (fixedBefore + fixedTrailing + dp(context, 92)) > barWidth;
        if (weightSum <= 0f || overflowRisk) {
            for (int i = startIndex; i < count; i++) {
                View child = bar.getChildAt(i);
                child.setMinimumWidth(0);
                ViewGroup.LayoutParams raw = child.getLayoutParams();
                if (raw instanceof LinearLayout.LayoutParams) {
                    LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) raw;
                    lp.width = 0;
                    lp.weight = (i == count - 1 && trailingCount > 1) ? 1.15f : 1.0f;
                    child.setLayoutParams(lp);
                }
            }
        }
    }

    private static int dp(Context context, int dp) {
        return Math.round(dp * context.getResources().getDisplayMetrics().density);
    }

    private static final class ExportIconDrawable extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();

        ExportIconDrawable(int color) {
            paint.setColor(color);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
        }

        @Override
        public void draw(Canvas canvas) {
            Rect b = getBounds();
            float size = Math.min(b.width(), b.height());
            if (size <= 0f) {
                return;
            }
            paint.setStrokeWidth(Math.max(2f, size * 0.082f));
            float cx = b.exactCenterX();
            float left = b.left + size * 0.18f;
            float right = b.right - size * 0.18f;
            float top = b.top + size * 0.16f;
            float bottom = b.bottom - size * 0.16f;
            float trayTop = b.top + size * 0.56f;
            float arrowHead = size * 0.18f;
            float arrowBottom = b.top + size * 0.64f;

            path.reset();
            path.moveTo(cx, arrowBottom);
            path.lineTo(cx, top);
            path.moveTo(cx - arrowHead, top + arrowHead);
            path.lineTo(cx, top);
            path.lineTo(cx + arrowHead, top + arrowHead);

            path.moveTo(left, trayTop);
            path.lineTo(left, bottom);
            path.lineTo(right, bottom);
            path.lineTo(right, trayTop);
            canvas.drawPath(path, paint);
        }

        @Override
        public void setAlpha(int alpha) {
            paint.setAlpha(alpha);
        }

        @Override
        public void setColorFilter(ColorFilter colorFilter) {
            paint.setColorFilter(colorFilter);
        }

        @Override
        @SuppressWarnings("deprecation")
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    private static boolean attach(Activity activity, String resourceName) {
        View decor = activity.getWindow() == null ? null : activity.getWindow().getDecorView();
        if (decor == null) {
            return false;
        }
        View allMenu = HostIds.find(decor, activity, "allmenu_layout");
        if (!(allMenu instanceof ViewGroup)) {
            return false;
        }
        LinearLayout bar = findActionBar((ViewGroup) allMenu);
        if (bar == null) {
            return false;
        }
        View view = HostIds.find(bar, activity, resourceName);
        if (view == null) {
            return false;
        }
        View downloadItem = findDirectBarChild(bar, view);
        if (downloadItem == null) {
            return false;
        }
        attachLongClick(downloadItem);
        return true;
    }

    private static void attachLongClick(final View view) {
        synchronized (ATTACHED) {
            if (ATTACHED.containsKey(view)) {
                return;
            }
            ATTACHED.put(view, Boolean.TRUE);
        }
        final View.OnLongClickListener previous = currentLongClick(view);
        view.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                if (previous != null) {
                    try {
                        previous.onLongClick(v);
                    } catch (RuntimeException ignored) {
                    }
                }
                Activity activity = foregroundDetail();
                if (activity != null) {
                    NovelExportSheet.show(activity);
                } else {
                    Toasts.show(v.getContext(), "请重新打开书籍详情页后导出");
                }
                return true;
            }
        });
        view.setLongClickable(true);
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
            return listener instanceof View.OnLongClickListener
                    ? (View.OnLongClickListener) listener : null;
        } catch (Throwable ignored) {
            return null;
        }
    }
}
