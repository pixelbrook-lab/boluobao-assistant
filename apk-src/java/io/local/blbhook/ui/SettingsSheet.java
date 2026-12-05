package io.local.blbhook.ui;

import android.app.Activity;
import android.app.Dialog;
import android.content.DialogInterface;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.Window;
import android.view.WindowManager;
import android.widget.CompoundButton;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import android.content.res.ColorStateList;

import java.lang.ref.WeakReference;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Locale;
import java.util.WeakHashMap;

/**
 * Bottom-sheet settings dialog owned by the host {@link Activity}. All views are built in code.
 * One live sheet per activity. Call {@link #show}, {@link #renderShowing}, and {@link #dismissAll}
 * from the main thread; other threads are posted across.
 */
public final class SettingsSheet {
    public static final String MODULE_VERSION = "0.3.0";
    public static final String HOST_VERSION = "5.2.96";

    private static final String TAG = "BLBHook";
    private static final int DISABLED_BUTTON = 0xFFCCCCCC;
    private static final int DISABLED_TEXT = 0xFF666666;

    /**
     * Values are weak so a dismissed sheet does not pin its activity through the map.
     * The sheet still points at the activity while the dialog window is showing.
     */
    private static final WeakHashMap<Activity, WeakReference<SettingsSheet>> LIVE =
            new WeakHashMap<Activity, WeakReference<SettingsSheet>>();

    private final Activity activity;
    private final HostTheme theme;
    private final Dialog dialog;
    private final LinearLayout sheet;
    private TextView stateView;
    private TextView streakNumber;
    private TextView lastView;
    private final View statusCard;
    private final TextView signButton;
    private final ProgressBar progress;
    private final Switch autoSwitch;
    private final Switch claimSwitch;
    private final View aboutRow;

    private Bridge bridge;
    private boolean suppressSwitch;
    private boolean localBusy;
    private boolean dismissing;
    private int aboutTaps;

    private SettingsSheet(Activity activity, Bridge bridge) {
        this.activity = activity;
        this.bridge = bridge;
        this.theme = HostTheme.resolve(activity);

        int themeId = theme.night
                ? android.R.style.Theme_Material_NoActionBar
                : android.R.style.Theme_Material_Light_NoActionBar;
        dialog = new Dialog(activity, themeId) {
            @Override
            @SuppressWarnings("deprecation")
            public void onBackPressed() {
                dismissAnimated();
            }

            @Override
            public boolean onKeyUp(int keyCode, KeyEvent event) {
                if (keyCode == KeyEvent.KEYCODE_BACK) {
                    dismissAnimated();
                    return true;
                }
                return super.onKeyUp(keyCode, event);
            }
        };
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setCancelable(true);
        dialog.setCanceledOnTouchOutside(false);

        FrameLayout scrim = new FrameLayout(activity);
        scrim.setBackgroundColor(0x73000000);
        scrim.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dismissAnimated();
            }
        });

        sheet = new LinearLayout(activity);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setClickable(true);
        sheet.setBackground(topRounded(theme.pageBackground, theme.radiusCard));
        clipTop(sheet, theme.radiusCard);
        sheet.setElevation(theme.dp(8));

        ScrollView scroll = new ScrollView(activity) {
            @Override
            protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                int max = (int) (getResources().getDisplayMetrics().heightPixels * 0.88f);
                super.onMeasure(widthMeasureSpec,
                        View.MeasureSpec.makeMeasureSpec(max, View.MeasureSpec.AT_MOST));
            }
        };
        scroll.setFillViewport(false);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);

        LinearLayout column = new LinearLayout(activity);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(0, theme.dp(8), 0, theme.dp(12));
        scroll.addView(column, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        sheet.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        column.addView(buildHeader());
        column.addView(spacer(theme.dp(16)));

        statusCard = buildStatusCard();
        column.addView(statusCard, inset(ViewGroup.LayoutParams.WRAP_CONTENT));
        column.addView(spacer(theme.dp(16)));

        LinearLayout action = new LinearLayout(activity);
        action.setOrientation(LinearLayout.VERTICAL);
        progress = buildProgress();
        LinearLayout.LayoutParams progressLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, theme.dp(3));
        progressLp.bottomMargin = theme.dp(8);
        action.addView(progress, progressLp);
        signButton = buildSignButton();
        action.addView(signButton, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, theme.dp(44)));
        column.addView(action, inset(ViewGroup.LayoutParams.WRAP_CONTENT));
        column.addView(spacer(theme.dp(16)));

        LinearLayout switches = new LinearLayout(activity);
        switches.setOrientation(LinearLayout.VERTICAL);
        switches.setBackground(rounded(theme.cardBackground, theme.radiusCard));
        clipRound(switches, theme.radiusCard);
        autoSwitch = addSwitchRow(switches, "自动签到", "打开菠萝包时自动完成每日签到");
        switches.addView(hairline());
        claimSwitch = addSwitchRow(switches, "自动领取连续签到奖励", "签到后领取已达标的连签奖励");
        column.addView(switches, inset(ViewGroup.LayoutParams.WRAP_CONTENT));
        column.addView(spacer(theme.dp(16)));

        aboutRow = buildAbout();
        column.addView(aboutRow, inset(ViewGroup.LayoutParams.WRAP_CONTENT));

        FrameLayout.LayoutParams sheetLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM);
        scrim.addView(sheet, sheetLp);
        dialog.setContentView(scrim);

        wireActions();
        dialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(DialogInterface d) {
                dismissing = true;
                clearListeners();
                SettingsSheet.this.bridge = null;
                WeakReference<SettingsSheet> ref = LIVE.get(activity);
                if (ref != null && ref.get() == SettingsSheet.this) {
                    LIVE.remove(activity);
                }
            }
        });
        if (Build.VERSION.SDK_INT >= 33) {
            registerPredictiveBack();
        }
    }

    /** Shows or refreshes the sheet for this activity. */
    public static void show(final Activity activity, final Bridge bridge) {
        if (activity == null || bridge == null) {
            return;
        }
        if (Looper.myLooper() != Looper.getMainLooper()) {
            activity.runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    show(activity, bridge);
                }
            });
            return;
        }
        if (activity.isFinishing() || activity.isDestroyed()) {
            return;
        }
        try {
            SettingsSheet existing = current(activity);
            if (existing != null && existing.dialog.isShowing() && !existing.dismissing) {
                existing.render(bridge);
                return;
            }
            if (existing != null) {
                existing.dismissImmediate();
            }
            SettingsSheet sheet = new SettingsSheet(activity, bridge);
            LIVE.put(activity, new WeakReference<SettingsSheet>(sheet));
            sheet.render(bridge);
            sheet.present();
        } catch (RuntimeException ex) {
            Log.w(TAG, "settings sheet failed", ex);
            drop(activity);
        }
    }

    /** Re-reads bridge state into the sheet when it is showing. */
    public static void renderShowing(final Activity activity, final Bridge bridge) {
        if (activity == null || bridge == null) {
            return;
        }
        if (Looper.myLooper() != Looper.getMainLooper()) {
            activity.runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    renderShowing(activity, bridge);
                }
            });
            return;
        }
        SettingsSheet sheet = current(activity);
        if (sheet != null && sheet.dialog.isShowing() && !sheet.dismissing) {
            sheet.render(bridge);
        }
    }

    public static boolean isShowing(Activity activity) {
        SettingsSheet sheet = activity == null ? null : current(activity);
        return sheet != null && sheet.dialog.isShowing() && !sheet.dismissing;
    }

    /** Immediate close for one activity. Used from host lifecycle cleanup. */
    public static void dismiss(final Activity activity) {
        if (activity == null) {
            return;
        }
        if (Looper.myLooper() != Looper.getMainLooper()) {
            activity.runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    dismiss(activity);
                }
            });
            return;
        }
        SettingsSheet sheet = current(activity);
        if (sheet != null) {
            sheet.dismissImmediate();
        }
    }

    public static void dismissAll() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            new Handler(Looper.getMainLooper()).post(new Runnable() {
                @Override
                public void run() {
                    dismissAll();
                }
            });
            return;
        }
        ArrayList<SettingsSheet> open = new ArrayList<SettingsSheet>();
        for (WeakReference<SettingsSheet> ref : LIVE.values()) {
            SettingsSheet sheet = ref == null ? null : ref.get();
            if (sheet != null) {
                open.add(sheet);
            }
        }
        LIVE.clear();
        for (int i = 0; i < open.size(); i++) {
            open.get(i).dismissImmediate();
        }
    }

    /** Re-reads snapshot, busy flag, and switch values from {@code next}. */
    public void render(final Bridge next) {
        if (next == null || dismissing) {
            return;
        }
        bridge = next;
        if (Looper.myLooper() != Looper.getMainLooper()) {
            activity.runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    render(next);
                }
            });
            return;
        }
        if (activity.isFinishing() || activity.isDestroyed()) {
            return;
        }
        StatusSnapshot snap = readSnapshot(next);
        boolean busy = localBusy || readBusy(next);
        bindStatus(snap);
        bindAction(busy);
        bindSwitches(next);
    }

    /** Animated close used by the close button, scrim, and back. */
    public void dismiss() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            activity.runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    dismiss();
                }
            });
            return;
        }
        dismissAnimated();
    }

    private void present() {
        configureWindow();
        sheet.setTranslationY(activity.getResources().getDisplayMetrics().heightPixels);
        dialog.show();
        configureWindow();
        sheet.post(new Runnable() {
            @Override
            public void run() {
                if (dismissing) {
                    return;
                }
                float distance = sheet.getHeight() > 0 ? sheet.getHeight() : theme.dp(320);
                sheet.setTranslationY(distance);
                sheet.animate().cancel();
                sheet.animate()
                        .translationY(0f)
                        .setDuration(220L)
                        .setInterpolator(new android.view.animation.DecelerateInterpolator())
                        .start();
            }
        });
    }

    private void dismissAnimated() {
        if (dismissing) {
            return;
        }
        dismissing = true;
        clearListeners();
        float distance = sheet.getHeight() > 0 ? sheet.getHeight() : theme.dp(320);
        sheet.animate().cancel();
        sheet.animate()
                .translationY(distance)
                .setDuration(180L)
                .setInterpolator(new android.view.animation.AccelerateInterpolator())
                .withEndAction(new Runnable() {
                    @Override
                    public void run() {
                        closeDialog();
                    }
                })
                .start();
        // If the view is detached before the animator ends, still release the window.
        new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
            @Override
            public void run() {
                closeDialog();
            }
        }, 280L);
    }

    private void dismissImmediate() {
        dismissing = true;
        clearListeners();
        try {
            sheet.animate().cancel();
        } catch (RuntimeException ignored) {
            // Animator can throw if the view was never attached.
        }
        closeDialog();
    }

    private void closeDialog() {
        try {
            if (dialog.isShowing()) {
                dialog.dismiss();
            }
        } catch (RuntimeException ignored) {
            // The host activity may already have dropped its window token.
        }
    }

    @SuppressWarnings("deprecation")
    private void configureWindow() {
        Window window = dialog.getWindow();
        if (window == null) {
            return;
        }
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        window.setGravity(Gravity.BOTTOM);
        // The scrim view supplies the dim. A window dim on top of it would double-darken.
        window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        window.setStatusBarColor(Color.TRANSPARENT);
        window.setNavigationBarColor(theme.pageBackground);
        window.setDimAmount(0f);
        WindowManager.LayoutParams attrs = window.getAttributes();
        attrs.width = ViewGroup.LayoutParams.MATCH_PARENT;
        attrs.height = ViewGroup.LayoutParams.MATCH_PARENT;
        attrs.gravity = Gravity.BOTTOM;
        attrs.windowAnimations = 0;
        attrs.dimAmount = 0f;
        window.setAttributes(attrs);
        if (Build.VERSION.SDK_INT >= 29) {
            clearBarContrast(window);
        }
        // Default decor fitting keeps the sheet above the navigation bar.
        sheet.setFitsSystemWindows(true);
        applyLightBars(window);
    }

    @SuppressWarnings("deprecation")
    private void clearBarContrast(Window window) {
        window.setNavigationBarContrastEnforced(false);
        window.setStatusBarContrastEnforced(false);
    }

    @SuppressWarnings("deprecation")
    private void applyLightBars(Window window) {
        if (theme.night) {
            return;
        }
        View decor = window.getDecorView();
        decor.setSystemUiVisibility(decor.getSystemUiVisibility()
                | View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        if (Build.VERSION.SDK_INT >= 30) {
            applyLightBars30(window);
        }
    }

    private void applyLightBars30(Window window) {
        android.view.WindowInsetsController controller = window.getInsetsController();
        if (controller == null) {
            return;
        }
        int bits = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
        controller.setSystemBarsAppearance(bits, bits);
    }

    private void registerPredictiveBack() {
        dialog.getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                android.window.OnBackInvokedDispatcher.PRIORITY_OVERLAY,
                new android.window.OnBackInvokedCallback() {
                    @Override
                    public void onBackInvoked() {
                        dismissAnimated();
                    }
                });
    }

    private View buildHeader() {
        LinearLayout header = new LinearLayout(activity);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        int pad = theme.dp(16);
        header.setPadding(pad, theme.dp(8), theme.dp(8), 0);
        header.setMinimumHeight(theme.dp(56));

        LinearLayout titles = new LinearLayout(activity);
        titles.setOrientation(LinearLayout.VERTICAL);
        TextView title = label("BLBHook", 18f, theme.textPrimary, true);
        TextView subtitle = label("菠萝包轻小说增强 · v" + MODULE_VERSION, 12f, theme.textSecondary, false);
        LinearLayout.LayoutParams subtitleLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subtitleLp.topMargin = theme.dp(4);
        titles.addView(title);
        titles.addView(subtitle, subtitleLp);
        LinearLayout.LayoutParams titlesLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        header.addView(titles, titlesLp);

        TextView close = label("✕", 18f, theme.textSecondary, false);
        close.setGravity(Gravity.CENTER);
        close.setContentDescription("关闭");
        close.setMinimumWidth(theme.dp(40));
        close.setMinimumHeight(theme.dp(40));
        close.setBackground(circleRipple());
        close.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dismissAnimated();
            }
        });
        header.addView(close);
        return header;
    }

    private View buildStatusCard() {
        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        int pad = theme.dp(16);
        card.setPadding(pad, theme.dp(14), pad, theme.dp(14));
        card.setBackground(rounded(theme.cardBackground, theme.radiusCard));
        clipRound(card, theme.radiusCard);
        card.setClickable(true);
        card.setForeground(ripple(0x33FF403A, theme.radiusCard));

        stateView = label("状态未知，点击刷新", 20f, theme.textPrimary, true);
        stateView.setMaxLines(2);
        card.addView(stateView);

        LinearLayout streak = new LinearLayout(activity);
        streak.setOrientation(LinearLayout.HORIZONTAL);
        streak.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams streakLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        streakLp.topMargin = theme.dp(8);
        TextView prefix = label("连续签到 ", 13f, theme.textSecondary, false);
        streakNumber = label("0", 16f, theme.textSecondary, false);
        if (theme.numberFace != null) {
            streakNumber.setTypeface(theme.numberFace);
        }
        TextView suffix = label(" 天", 13f, theme.textSecondary, false);
        streak.addView(prefix);
        streak.addView(streakNumber);
        streak.addView(suffix);
        card.addView(streak, streakLp);

        lastView = label("尚无记录", 12f, theme.textSecondary, false);
        lastView.setMaxLines(2);
        LinearLayout.LayoutParams lastLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lastLp.topMargin = theme.dp(6);
        card.addView(lastView, lastLp);
        card.setContentDescription("刷新签到状态");
        return card;
    }

    private ProgressBar buildProgress() {
        ProgressBar bar = new ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal);
        bar.setIndeterminate(true);
        bar.setIndeterminateTintList(ColorStateList.valueOf(theme.brand));
        bar.setVisibility(View.GONE);
        return bar;
    }

    private TextView buildSignButton() {
        TextView button = label("立即签到", 16f, Color.WHITE, true);
        button.setGravity(Gravity.CENTER);
        button.setMinHeight(theme.dp(44));
        button.setBackground(pill(true));
        return button;
    }

    private Switch addSwitchRow(LinearLayout parent, String title, String subtitle) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(theme.dp(56));
        int pad = theme.dp(16);
        row.setPadding(pad, theme.dp(8), theme.dp(12), theme.dp(8));

        LinearLayout texts = new LinearLayout(activity);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView titleView = label(title, 15f, theme.textPrimary, false);
        TextView subtitleView = label(subtitle, 12f, theme.textSecondary, false);
        subtitleView.setMaxLines(2);
        LinearLayout.LayoutParams subtitleLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subtitleLp.topMargin = theme.dp(2);
        texts.addView(titleView);
        texts.addView(subtitleView, subtitleLp);
        row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final Switch toggle = new Switch(activity);
        toggle.setShowText(false);
        tintSwitch(toggle);
        row.addView(toggle, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggle.toggle();
            }
        });
        row.setClickable(true);
        parent.addView(row, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return toggle;
    }

    private View buildAbout() {
        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        int pad = theme.dp(16);
        card.setPadding(pad, theme.dp(14), pad, theme.dp(14));
        card.setBackground(rounded(theme.cardBackground, theme.radiusCard));
        clipRound(card, theme.radiusCard);
        card.setMinimumHeight(theme.dp(56));

        TextView title = label("模块 v" + MODULE_VERSION + " · 宿主 " + HOST_VERSION, 14f, theme.textPrimary, false);
        TextView privacy = label("仅在本机运行，不上传任何数据", 12f, theme.hint, false);
        LinearLayout.LayoutParams privacyLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        privacyLp.topMargin = theme.dp(4);
        card.addView(title);
        card.addView(privacy, privacyLp);
        card.setClickable(true);
        return card;
    }

    private void wireActions() {
        statusCard.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startRefresh();
            }
        });
        signButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startSign();
            }
        });
        autoSwitch.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton button, boolean isChecked) {
                if (suppressSwitch) {
                    return;
                }
                Bridge current = bridge;
                if (current == null) {
                    return;
                }
                try {
                    current.setAutoSigninEnabled(isChecked);
                } catch (RuntimeException ex) {
                    Log.w(TAG, "setAutoSigninEnabled failed", ex);
                    suppressSwitch = true;
                    button.setChecked(!isChecked);
                    suppressSwitch = false;
                }
            }
        });
        claimSwitch.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton button, boolean isChecked) {
                if (suppressSwitch) {
                    return;
                }
                Bridge current = bridge;
                if (current == null) {
                    return;
                }
                try {
                    current.setClaimRewardsEnabled(isChecked);
                } catch (RuntimeException ex) {
                    Log.w(TAG, "setClaimRewardsEnabled failed", ex);
                    suppressSwitch = true;
                    button.setChecked(!isChecked);
                    suppressSwitch = false;
                }
            }
        });
        aboutRow.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                aboutTaps++;
                if (aboutTaps >= 5) {
                    aboutTaps = 0;
                    Toasts.show(activity, "已解锁：无隐藏功能 (v" + MODULE_VERSION + ")");
                }
            }
        });
    }

    private void startRefresh() {
        final Bridge current = bridge;
        if (current == null || isBusy(current)) {
            return;
        }
        localBusy = true;
        render(current);
        try {
            current.refresh(new Runnable() {
                @Override
                public void run() {
                    onAsyncFinished();
                }
            });
        } catch (RuntimeException ex) {
            Log.w(TAG, "refresh failed", ex);
            onAsyncFinished();
        }
    }

    private void startSign() {
        final Bridge current = bridge;
        if (current == null || isBusy(current)) {
            return;
        }
        localBusy = true;
        render(current);
        try {
            current.signNow(new Runnable() {
                @Override
                public void run() {
                    onAsyncFinished();
                }
            });
        } catch (RuntimeException ex) {
            Log.w(TAG, "signNow failed", ex);
            onAsyncFinished();
        }
    }

    private void onAsyncFinished() {
        Runnable task = new Runnable() {
            @Override
            public void run() {
                localBusy = false;
                Bridge current = bridge;
                if (!dismissing && current != null && dialog.isShowing()) {
                    render(current);
                }
            }
        };
        if (Looper.myLooper() == Looper.getMainLooper()) {
            task.run();
        } else {
            activity.runOnUiThread(task);
        }
    }

    private void bindStatus(StatusSnapshot snap) {
        if (!snap.known) {
            stateView.setText("状态未知，点击刷新");
            stateView.setTextColor(theme.textPrimary);
            statusCard.setBackground(rounded(theme.cardBackground, theme.radiusCard));
        } else if (snap.signedToday) {
            stateView.setText("今日已签到");
            stateView.setTextColor(theme.brand);
            statusCard.setBackground(rounded(theme.paleAccent, theme.radiusCard));
        } else {
            stateView.setText("今日未签到");
            stateView.setTextColor(theme.textPrimary);
            statusCard.setBackground(rounded(theme.cardBackground, theme.radiusCard));
        }
        int days = snap.continueDays;
        if (days < 0) {
            days = 0;
        }
        streakNumber.setText(String.valueOf(days));
        lastView.setText(lastLine(snap));
    }

    private void bindAction(boolean busy) {
        signButton.setEnabled(!busy);
        signButton.setClickable(!busy);
        signButton.setBackground(pill(!busy));
        signButton.setTextColor(busy ? DISABLED_TEXT : Color.WHITE);
        progress.setVisibility(busy ? View.VISIBLE : View.GONE);
    }

    private void bindSwitches(Bridge source) {
        suppressSwitch = true;
        try {
            autoSwitch.setChecked(source.isAutoSigninEnabled());
        } catch (RuntimeException ex) {
            Log.w(TAG, "isAutoSigninEnabled failed", ex);
        }
        try {
            claimSwitch.setChecked(source.isClaimRewardsEnabled());
        } catch (RuntimeException ex) {
            Log.w(TAG, "isClaimRewardsEnabled failed", ex);
        } finally {
            suppressSwitch = false;
        }
    }

    private boolean isBusy(Bridge source) {
        return localBusy || readBusy(source);
    }

    private static boolean readBusy(Bridge source) {
        try {
            return source.isBusy();
        } catch (RuntimeException ex) {
            Log.w(TAG, "isBusy failed", ex);
            return false;
        }
    }

    private static StatusSnapshot readSnapshot(Bridge source) {
        try {
            StatusSnapshot snap = source.snapshot();
            return snap == null ? StatusSnapshot.UNKNOWN : snap;
        } catch (RuntimeException ex) {
            Log.w(TAG, "snapshot failed", ex);
            return StatusSnapshot.UNKNOWN;
        }
    }

    private static String lastLine(StatusSnapshot snap) {
        StringBuilder line = new StringBuilder();
        if (snap.lastOutcome != null && snap.lastOutcome.length() > 0) {
            line.append(snap.lastOutcome);
        }
        if (snap.lastMessage != null && snap.lastMessage.length() > 0
                && !snap.lastMessage.equals(snap.lastOutcome)) {
            if (line.length() > 0) {
                line.append(" · ");
            }
            line.append(snap.lastMessage);
        }
        if (snap.lastUpdateTime > 0L) {
            if (line.length() > 0) {
                line.append("  ");
            }
            line.append(new SimpleDateFormat("HH:mm", Locale.CHINA).format(new Date(snap.lastUpdateTime)));
        }
        if (line.length() == 0) {
            return "尚无记录";
        }
        return line.toString();
    }

    private void clearListeners() {
        statusCard.setOnClickListener(null);
        signButton.setOnClickListener(null);
        autoSwitch.setOnCheckedChangeListener(null);
        claimSwitch.setOnCheckedChangeListener(null);
        aboutRow.setOnClickListener(null);
    }

    private void tintSwitch(Switch toggle) {
        int[][] states = new int[][] {
                new int[] {android.R.attr.state_checked},
                new int[] {}
        };
        int offThumb = theme.night ? 0xFFBDBDBD : 0xFFF1F1F1;
        int offTrack = theme.night ? 0xFF555555 : 0xFFD6D6D6;
        int offButton = theme.night ? 0xFF888888 : 0xFFBDBDBD;
        toggle.setThumbTintList(new ColorStateList(states, new int[] {theme.brand, offThumb}));
        toggle.setTrackTintList(new ColorStateList(states, new int[] {withAlpha(theme.brand, 0x80), offTrack}));
        toggle.setButtonTintList(new ColorStateList(states, new int[] {theme.brand, offButton}));
    }

    private Drawable pill(boolean enabled) {
        float radius = theme.dp(22);
        if (!enabled) {
            GradientDrawable grey = new GradientDrawable();
            grey.setColor(DISABLED_BUTTON);
            grey.setCornerRadius(radius);
            return grey;
        }
        GradientDrawable fill = new GradientDrawable();
        // Host shape_sign_in_bg uses angle 135, which maps to BR_TL.
        fill.setOrientation(GradientDrawable.Orientation.BR_TL);
        fill.setColors(new int[] {theme.gradientStart, theme.gradientEnd});
        fill.setCornerRadius(radius);
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(Color.WHITE);
        mask.setCornerRadius(radius);
        return new RippleDrawable(ColorStateList.valueOf(0x40FFFFFF), fill, mask);
    }

    private Drawable circleRipple() {
        GradientDrawable mask = new GradientDrawable();
        mask.setShape(GradientDrawable.OVAL);
        mask.setColor(Color.WHITE);
        return new RippleDrawable(ColorStateList.valueOf(0x22000000), null, mask);
    }

    private Drawable ripple(int color, float radius) {
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(Color.WHITE);
        mask.setCornerRadius(radius);
        return new RippleDrawable(ColorStateList.valueOf(color), null, mask);
    }

    private View spacer(int heightPx) {
        View view = new View(activity);
        view.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, heightPx));
        return view;
    }

    private View hairline() {
        View view = new View(activity);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 1);
        int inset = theme.dp(16);
        lp.setMargins(inset, 0, inset, 0);
        view.setLayoutParams(lp);
        view.setBackgroundColor(theme.divider);
        return view;
    }

    private LinearLayout.LayoutParams inset(int height) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, height);
        int margin = theme.dp(16);
        lp.setMargins(margin, 0, margin, 0);
        return lp;
    }

    private TextView label(CharSequence text, float sp, int color, boolean bold) {
        TextView view = new TextView(activity);
        view.setText(text);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        view.setTextColor(color);
        if (bold) {
            view.setTypeface(Typeface.DEFAULT_BOLD);
        }
        return view;
    }

    private static GradientDrawable rounded(int color, float radius) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(radius);
        return drawable;
    }

    private static GradientDrawable topRounded(int color, float radius) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadii(new float[] {radius, radius, radius, radius, 0f, 0f, 0f, 0f});
        return drawable;
    }

    private static void clipRound(View view, final float radius) {
        view.setClipToOutline(true);
        view.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View outlined, Outline outline) {
                outline.setRoundRect(0, 0, outlined.getWidth(), outlined.getHeight(), radius);
            }
        });
    }

    /** Rounds the top only: the extra height pushes the bottom corners outside the clip. */
    private static void clipTop(View view, final float radius) {
        view.setClipToOutline(true);
        view.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View outlined, Outline outline) {
                int r = Math.round(radius);
                outline.setRoundRect(0, 0, outlined.getWidth(), outlined.getHeight() + r, r);
            }
        });
    }

    private static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | (alpha << 24);
    }

    private static SettingsSheet current(Activity activity) {
        WeakReference<SettingsSheet> ref = LIVE.get(activity);
        return ref == null ? null : ref.get();
    }

    private static void drop(Activity activity) {
        SettingsSheet sheet = current(activity);
        LIVE.remove(activity);
        if (sheet != null) {
            sheet.dismissImmediate();
        }
    }
}
