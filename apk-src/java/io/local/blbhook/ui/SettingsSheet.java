package io.local.blbhook.ui;

import android.app.Activity;
import android.app.Dialog;
import android.content.DialogInterface;
import android.content.res.ColorStateList;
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
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.CompoundButton;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import java.lang.ref.WeakReference;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;

import io.local.blbhook.ShelfExportService;
import io.local.blbhook.purify.PopupBlocker;
import io.local.blbhook.purify.PurifySpec;
import io.local.blbhook.sfacg.BgScheduleMath;

/**
 * Bottom-sheet settings dialog owned by the host {@link Activity}. All views are built in code
 * using {@link HostTheme} so the sheet seamlessly follows Boluobao's light/dark palette.
 */
public final class SettingsSheet {
    public static final String MODULE_VERSION = "0.5.2";
    public static final String HOST_VERSION = "5.2.96";

    private static final String TAG = "BLBHook";
    private static final int DISABLED_BUTTON = 0xFFCCCCCC;
    private static final int DISABLED_TEXT = 0xFF666666;

    private static final WeakHashMap<Activity, WeakReference<SettingsSheet>> LIVE =
            new WeakHashMap<Activity, WeakReference<SettingsSheet>>();

    private static final class GroupHolder {
        final PurifySpec.Group group;
        final View card;
        final TextView badgeView;
        final TextView chevronView;
        final LinearLayout bodyView;
        boolean expanded;

        GroupHolder(PurifySpec.Group group, View card, TextView badgeView,
                    TextView chevronView, LinearLayout bodyView) {
            this.group = group;
            this.card = card;
            this.badgeView = badgeView;
            this.chevronView = chevronView;
            this.bodyView = bodyView;
        }
    }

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
    private final Switch bgSigninSwitch;
    private final View bgTimeRow;
    private TextView bgTimeSubtitle;
    private TextView bgTimePill;
    private final Switch bgJitterSwitch;
    private final View bgRetryRow;
    private TextView bgRetryPill;
    private final Switch bgNotifySwitch;
    private TextView bgTestButton;
    private final Switch purifyMasterSwitch;
    private TextView purifySummaryView;
    private TextView resetPurifyBtn;
    private final LinearLayout groupsContainer;
    private final LinearLayout exportProgressRow;
    private final TextView exportProgressText;
    private final List<GroupHolder> groupHolders = new ArrayList<GroupHolder>();
    private final Map<String, Switch> ruleSwitches = new HashMap<String, Switch>();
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
        PopupBlocker.allowDialog(dialog);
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
        scrim.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            @SuppressWarnings("deprecation")
            public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
                int bottom = 0;
                if (Build.VERSION.SDK_INT >= 30) {
                    bottom = insets.getInsets(WindowInsets.Type.navigationBars()).bottom;
                } else {
                    bottom = insets.getSystemWindowInsetBottom();
                }
                sheet.setPadding(0, 0, 0, bottom);
                return insets;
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
                int max = (int) (getResources().getDisplayMetrics().heightPixels * 0.86f);
                super.onMeasure(widthMeasureSpec,
                        View.MeasureSpec.makeMeasureSpec(max, View.MeasureSpec.AT_MOST));
            }
        };
        scroll.setFillViewport(false);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);

        LinearLayout column = new LinearLayout(activity);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(0, theme.dp(4), 0, theme.dp(16));
        scroll.addView(column, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        sheet.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Subtle drag handle pill at top of sheet
        column.addView(buildHandle());
        column.addView(buildHeader());
        column.addView(spacer(theme.dp(12)));

        statusCard = buildStatusCard();
        column.addView(statusCard, inset(ViewGroup.LayoutParams.WRAP_CONTENT));
        column.addView(spacer(theme.dp(12)));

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
        column.addView(spacer(theme.dp(14)));

        LinearLayout signinSwitches = new LinearLayout(activity);
        signinSwitches.setOrientation(LinearLayout.VERTICAL);
        signinSwitches.setBackground(rounded(theme.cardBackground, theme.radiusCard));
        clipRound(signinSwitches, theme.radiusCard);
        autoSwitch = addSwitchRow(signinSwitches, "自动签到", "打开菠萝包时自动完成每日签到", 15f);
        signinSwitches.addView(hairline());
        claimSwitch = addSwitchRow(signinSwitches, "自动领取连续签到奖励", "签到后领取已达标的连签奖励", 15f);
        signinSwitches.addView(hairline());
        bgSigninSwitch = addSwitchRow(signinSwitches, "后台定时自动签到",
                "不打开菠萝包也在后台静默完成每日签到（建议设为省电无限制）", 15f);
        signinSwitches.addView(hairline());
        bgTimeRow = buildBgTimeRow();
        signinSwitches.addView(bgTimeRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        signinSwitches.addView(hairline());
        bgJitterSwitch = addSwitchRow(signinSwitches, "随机延迟（0–30 分钟）",
                "后台签到在计划时间后随机延迟执行", 15f);
        signinSwitches.addView(hairline());
        bgRetryRow = buildBgRetryRow();
        signinSwitches.addView(bgRetryRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        signinSwitches.addView(hairline());
        bgNotifySwitch = addSwitchRow(signinSwitches, "后台签到结果通知",
                "静默签到完成或登录失效时发送系统通知", 15f);
        signinSwitches.addView(hairline());
        signinSwitches.addView(buildBgTestRow(), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        column.addView(signinSwitches, inset(ViewGroup.LayoutParams.WRAP_CONTENT));
        column.addView(spacer(theme.dp(18)));

        // Purification section header
        column.addView(buildPurifyHeader(), inset(ViewGroup.LayoutParams.WRAP_CONTENT));
        column.addView(spacer(theme.dp(8)));

        LinearLayout masterCard = new LinearLayout(activity);
        masterCard.setOrientation(LinearLayout.VERTICAL);
        masterCard.setBackground(rounded(theme.cardBackground, theme.radiusCard));
        clipRound(masterCard, theme.radiusCard);
        purifyMasterSwitch = addSwitchRow(masterCard, "界面净化总开关",
                "总闸开关，关闭后立即恢复全部原界面控件", 15f);
        column.addView(masterCard, inset(ViewGroup.LayoutParams.WRAP_CONTENT));
        column.addView(spacer(theme.dp(10)));

        groupsContainer = new LinearLayout(activity);
        groupsContainer.setOrientation(LinearLayout.VERTICAL);
        buildPurifyGroups(groupsContainer);
        column.addView(groupsContainer, inset(ViewGroup.LayoutParams.WRAP_CONTENT));
        column.addView(spacer(theme.dp(14)));

        LinearLayout backupCard = new LinearLayout(activity);
        backupCard.setOrientation(LinearLayout.VERTICAL);
        backupCard.setBackground(rounded(theme.cardBackground, theme.radiusCard));
        clipRound(backupCard, theme.radiusCard);
        TextView backupTitle = label("阅读与备份", 15f, theme.textPrimary, true);
        backupTitle.setPadding(theme.dp(16), theme.dp(12), theme.dp(16), theme.dp(8));
        backupCard.addView(backupTitle);
        backupCard.addView(hairline());
        buildExportActionRow(backupCard, "导出书架清单（JSON）", ShelfExportService.Format.JSON);
        backupCard.addView(hairline());
        buildExportActionRow(backupCard, "导出书架清单（CSV）", ShelfExportService.Format.CSV);
        backupCard.addView(hairline());
        exportProgressRow = new LinearLayout(activity);
        exportProgressRow.setOrientation(LinearLayout.HORIZONTAL);
        exportProgressRow.setGravity(Gravity.CENTER_VERTICAL);
        exportProgressRow.setPadding(theme.dp(16), theme.dp(6), theme.dp(14), theme.dp(8));
        exportProgressText = label("", 12f, theme.textSecondary, false);
        exportProgressRow.addView(exportProgressText, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView cancelExport = label("取消", 12f, theme.brand, true);
        cancelExport.setPadding(theme.dp(12), theme.dp(5), theme.dp(12), theme.dp(5));
        cancelExport.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                ShelfExportService.get().cancel();
            }
        });
        exportProgressRow.addView(cancelExport);
        exportProgressRow.setVisibility(View.GONE);
        backupCard.addView(exportProgressRow);
        column.addView(backupCard, inset(ViewGroup.LayoutParams.WRAP_CONTENT));
        column.addView(spacer(theme.dp(14)));

        aboutRow = buildAbout();
        column.addView(aboutRow, inset(ViewGroup.LayoutParams.WRAP_CONTENT));

        FrameLayout.LayoutParams sheetLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM);
        scrim.addView(sheet, sheetLp);
        dialog.setContentView(scrim);

        wireActions();
        ShelfExportService.get().setListener(new ShelfExportService.Listener() {
            @Override
            public void onExportState(boolean busy, String message) {
                if (!dismissing) {
                    exportProgressText.setText(message);
                    exportProgressRow.setVisibility(busy ? View.VISIBLE : View.GONE);
                }
            }
        });
        dialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(DialogInterface d) {
                dismissing = true;
                clearListeners();
                ShelfExportService.get().setListener(null);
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
        sheet.requestApplyInsets();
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
        }
        closeDialog();
    }

    private void closeDialog() {
        try {
            if (dialog.isShowing()) {
                dialog.dismiss();
            }
        } catch (RuntimeException ignored) {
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
        window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        window.setStatusBarColor(Color.TRANSPARENT);
        window.setNavigationBarColor(Color.TRANSPARENT);
        window.setDimAmount(0f);
        WindowManager.LayoutParams attrs = window.getAttributes();
        attrs.width = ViewGroup.LayoutParams.MATCH_PARENT;
        attrs.height = ViewGroup.LayoutParams.MATCH_PARENT;
        attrs.gravity = Gravity.BOTTOM;
        attrs.windowAnimations = 0;
        attrs.dimAmount = 0f;
        if (Build.VERSION.SDK_INT >= 28) {
            attrs.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }
        window.setAttributes(attrs);
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false);
        } else {
            View decor = window.getDecorView();
            decor.setSystemUiVisibility(decor.getSystemUiVisibility()
                    | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        }
        if (Build.VERSION.SDK_INT >= 29) {
            clearBarContrast(window);
        }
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

    private View buildHandle() {
        LinearLayout wrap = new LinearLayout(activity);
        wrap.setGravity(Gravity.CENTER_HORIZONTAL);
        wrap.setPadding(0, theme.dp(8), 0, theme.dp(2));
        View pill = new View(activity);
        pill.setBackground(rounded(theme.night ? 0xFF4D4D4D : 0xFFD4D4D4, theme.dp(2)));
        wrap.addView(pill, new LinearLayout.LayoutParams(theme.dp(36), theme.dp(4)));
        return wrap;
    }

    private View buildHeader() {
        LinearLayout header = new LinearLayout(activity);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        int pad = theme.dp(16);
        header.setPadding(pad, theme.dp(4), theme.dp(8), 0);
        header.setMinimumHeight(theme.dp(48));

        LinearLayout titles = new LinearLayout(activity);
        titles.setOrientation(LinearLayout.VERTICAL);
        TextView title = label("菠萝包助手", 18f, theme.textPrimary, true);
        TextView subtitle = label("菠萝包轻小说增强 · v" + MODULE_VERSION, 12f, theme.textSecondary, false);
        LinearLayout.LayoutParams subtitleLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subtitleLp.topMargin = theme.dp(2);
        titles.addView(title);
        titles.addView(subtitle, subtitleLp);
        header.addView(titles, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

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
        streakLp.topMargin = theme.dp(6);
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

    private View buildBgTimeRow() {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(theme.dp(54));
        row.setPadding(theme.dp(16), theme.dp(8), theme.dp(14), theme.dp(8));
        row.setClickable(true);
        row.setForeground(ripple(0x22FF403A, theme.radiusCard));

        LinearLayout texts = new LinearLayout(activity);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView titleView = label("每日后台签到时间", 15f, theme.textPrimary, false);
        bgTimeSubtitle = label("点击切换时段（避开 0–1 点维护窗口）", 12f, theme.textSecondary, false);
        bgTimeSubtitle.setMaxLines(2);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subLp.topMargin = theme.dp(2);
        texts.addView(titleView);
        texts.addView(bgTimeSubtitle, subLp);
        row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        bgTimePill = label("08:00", 13f, theme.brand, true);
        bgTimePill.setPadding(theme.dp(12), theme.dp(5), theme.dp(12), theme.dp(5));
        bgTimePill.setBackground(rounded(theme.paleAccent, theme.dp(12)));
        LinearLayout.LayoutParams pillLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pillLp.leftMargin = theme.dp(8);
        row.addView(bgTimePill, pillLp);
        return row;
    }

    private View buildBgRetryRow() {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(theme.dp(54));
        row.setPadding(theme.dp(16), theme.dp(8), theme.dp(14), theme.dp(8));
        row.setClickable(true);
        row.setForeground(ripple(0x22FF403A, theme.radiusCard));

        LinearLayout texts = new LinearLayout(activity);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView titleView = label("失败自动重试次数", 15f, theme.textPrimary, false);
        TextView subtitle = label("网络/HTTP 失败后重试，至少间隔 2 分钟", 12f, theme.textSecondary, false);
        subtitle.setMaxLines(2);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subLp.topMargin = theme.dp(2);
        texts.addView(titleView);
        texts.addView(subtitle, subLp);
        row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        bgRetryPill = label("1 次", 13f, theme.brand, true);
        bgRetryPill.setPadding(theme.dp(12), theme.dp(5), theme.dp(12), theme.dp(5));
        bgRetryPill.setBackground(rounded(theme.paleAccent, theme.dp(12)));
        LinearLayout.LayoutParams pillLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pillLp.leftMargin = theme.dp(8);
        row.addView(bgRetryPill, pillLp);
        return row;
    }

    private View buildBgTestRow() {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(theme.dp(42));
        row.setPadding(theme.dp(16), theme.dp(6), theme.dp(14), theme.dp(8));

        TextView hint = label("静默后台链路自检与计划刷新", 12f, theme.textSecondary, false);
        row.addView(hint, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        bgTestButton = label("立即测试后台签到", 12f, theme.brand, true);
        bgTestButton.setPadding(theme.dp(12), theme.dp(5), theme.dp(12), theme.dp(5));
        bgTestButton.setBackground(rounded(theme.paleAccent, theme.dp(12)));
        bgTestButton.setClickable(true);
        bgTestButton.setForeground(ripple(0x22FF403A, theme.dp(12)));
        LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        btnLp.leftMargin = theme.dp(8);
        row.addView(bgTestButton, btnLp);
        return row;
    }

    private View buildPurifyHeader() {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout left = new LinearLayout(activity);
        left.setOrientation(LinearLayout.VERTICAL);
        TextView title = label("界面净化与弹窗拦截", 15f, theme.textPrimary, true);
        purifySummaryView = label("", 12f, theme.textSecondary, false);
        LinearLayout.LayoutParams sumLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sumLp.topMargin = theme.dp(2);
        left.addView(title);
        left.addView(purifySummaryView, sumLp);
        row.addView(left, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        resetPurifyBtn = label("恢复默认", 12f, theme.brand, true);
        resetPurifyBtn.setPadding(theme.dp(12), theme.dp(6), theme.dp(12), theme.dp(6));
        resetPurifyBtn.setBackground(rounded(theme.paleAccent, theme.dp(14)));
        resetPurifyBtn.setClickable(true);
        row.addView(resetPurifyBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return row;
    }

    private void buildPurifyGroups(LinearLayout container) {
        List<PurifySpec.Group> groups = PurifySpec.groups();
        for (int i = 0; i < groups.size(); i++) {
            final PurifySpec.Group group = groups.get(i);
            final List<PurifySpec.Rule> rules = PurifySpec.rulesInGroup(group.id);

            LinearLayout card = new LinearLayout(activity);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setBackground(rounded(theme.cardBackground, theme.radiusCard));
            clipRound(card, theme.radiusCard);

            // Header row
            LinearLayout header = new LinearLayout(activity);
            header.setOrientation(LinearLayout.HORIZONTAL);
            header.setGravity(Gravity.CENTER_VERTICAL);
            header.setMinimumHeight(theme.dp(54));
            header.setPadding(theme.dp(16), theme.dp(10), theme.dp(14), theme.dp(10));
            header.setClickable(true);
            header.setForeground(ripple(0x22FF403A, theme.radiusCard));

            LinearLayout texts = new LinearLayout(activity);
            texts.setOrientation(LinearLayout.VERTICAL);
            TextView gTitle = label(group.title, 15f, theme.textPrimary, true);
            TextView gSub = label(group.subtitle, 12f, theme.textSecondary, false);
            gSub.setMaxLines(2);
            LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            subLp.topMargin = theme.dp(2);
            texts.addView(gTitle);
            texts.addView(gSub, subLp);
            header.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView badge = label("0/" + rules.size(), 12f, theme.brand, true);
            badge.setPadding(theme.dp(8), theme.dp(3), theme.dp(8), theme.dp(3));
            badge.setBackground(rounded(theme.paleAccent, theme.dp(10)));
            LinearLayout.LayoutParams badgeLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            badgeLp.leftMargin = theme.dp(8);
            badgeLp.rightMargin = theme.dp(8);
            header.addView(badge, badgeLp);

            TextView chevron = label("▸", 15f, theme.textSecondary, false);
            header.addView(chevron, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            card.addView(header, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            // Expandable body
            LinearLayout body = new LinearLayout(activity);
            body.setOrientation(LinearLayout.VERTICAL);
            body.setVisibility(View.GONE);

            body.addView(hairline());
            body.addView(buildGroupBatchRow(group.id));

            for (int r = 0; r < rules.size(); r++) {
                final PurifySpec.Rule rule = rules.get(r);
                body.addView(hairline());
                Switch sw = addSwitchRow(body, rule.title, rule.subtitle, 14f);
                ruleSwitches.put(rule.key, sw);
                sw.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                        if (suppressSwitch) {
                            return;
                        }
                        Bridge current = bridge;
                        if (current == null) {
                            return;
                        }
                        try {
                            current.setPurifyRuleEnabled(rule.key, isChecked);
                            refreshPurifyBadges(current);
                        } catch (RuntimeException ex) {
                            Log.w(TAG, "setPurifyRuleEnabled failed", ex);
                            suppressSwitch = true;
                            buttonView.setChecked(!isChecked);
                            suppressSwitch = false;
                        }
                    }
                });
            }

            card.addView(body, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            final GroupHolder holder = new GroupHolder(group, card, badge, chevron, body);
            groupHolders.add(holder);
            header.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    holder.expanded = !holder.expanded;
                    holder.bodyView.setVisibility(holder.expanded ? View.VISIBLE : View.GONE);
                    holder.chevronView.setText(holder.expanded ? "▾" : "▸");
                }
            });

            LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) {
                cardLp.topMargin = theme.dp(8);
            }
            container.addView(card, cardLp);
        }
    }

    private View buildGroupBatchRow(final String groupId) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
        row.setPadding(theme.dp(16), theme.dp(6), theme.dp(14), theme.dp(6));

        TextView hint = label("实时生效，关闭即可恢复", 11f, theme.hint, false);
        row.addView(hint, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView enableAll = label("本页全开", 12f, theme.brand, false);
        enableAll.setPadding(theme.dp(10), theme.dp(4), theme.dp(10), theme.dp(4));
        enableAll.setClickable(true);
        enableAll.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Bridge current = bridge;
                if (current != null) {
                    current.setPurifyGroupEnabled(groupId, true);
                    bindPurifySwitches(current);
                }
            }
        });
        row.addView(enableAll);

        TextView disableAll = label("本页全关", 12f, theme.textSecondary, false);
        disableAll.setPadding(theme.dp(10), theme.dp(4), theme.dp(6), theme.dp(4));
        disableAll.setClickable(true);
        disableAll.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Bridge current = bridge;
                if (current != null) {
                    current.setPurifyGroupEnabled(groupId, false);
                    bindPurifySwitches(current);
                }
            }
        });
        row.addView(disableAll);
        return row;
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

    private Switch addSwitchRow(LinearLayout parent, String title, String subtitle, float titleSp) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(theme.dp(52));
        int pad = theme.dp(16);
        row.setPadding(pad, theme.dp(8), theme.dp(12), theme.dp(8));

        LinearLayout texts = new LinearLayout(activity);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView titleView = label(title, titleSp, theme.textPrimary, false);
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

    private void buildExportActionRow(LinearLayout parent, String title,
                                      final ShelfExportService.Format format) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(theme.dp(58));
        row.setPadding(theme.dp(16), theme.dp(8), theme.dp(14), theme.dp(8));
        row.setClickable(true);
        row.setForeground(ripple(0x22FF403A, theme.radiusCard));

        LinearLayout texts = new LinearLayout(activity);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(label(title, 15f, theme.textPrimary, false));
        TextView subtitle = label("仅书名/作者/进度等元数据，不含正文", 12f, theme.textSecondary, false);
        subtitle.setMaxLines(1);
        LinearLayout.LayoutParams subtitleLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subtitleLp.topMargin = theme.dp(2);
        texts.addView(subtitle, subtitleLp);
        row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView chevron = label("›", 20f, theme.textSecondary, false);
        row.addView(chevron);
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                ShelfExportService.get().launch(activity, format);
            }
        });
        parent.addView(row);
    }

    private View buildAbout() {
        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        int pad = theme.dp(16);
        card.setPadding(pad, theme.dp(12), pad, theme.dp(12));
        card.setBackground(rounded(theme.cardBackground, theme.radiusCard));
        clipRound(card, theme.radiusCard);
        card.setMinimumHeight(theme.dp(52));

        TextView title = label("模块 v" + MODULE_VERSION + " · 宿主 " + HOST_VERSION, 13f, theme.textPrimary, false);
        TextView privacy = label("仅在本机运行，不上传任何数据 · 备用入口：长按书架标题", 11f, theme.hint, false);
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
                    refreshBgScheduleRow(current);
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
        bgSigninSwitch.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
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
                    current.setBgSigninEnabled(isChecked);
                    refreshBgScheduleRow(current);
                } catch (RuntimeException ex) {
                    Log.w(TAG, "setBgSigninEnabled failed", ex);
                    suppressSwitch = true;
                    button.setChecked(!isChecked);
                    suppressSwitch = false;
                }
            }
        });
        bgTimeRow.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Bridge current = bridge;
                if (current == null) {
                    return;
                }
                int nextMinutes = BgScheduleMath.nextPresetMinutes(current.getBgSigninMinutes());
                current.setBgSigninMinutes(nextMinutes);
                refreshBgScheduleRow(current);
                Toasts.show(activity, "后台签到时间已设为每天 " + BgScheduleMath.formatHm(nextMinutes));
            }
        });
        bgJitterSwitch.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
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
                    current.setBgJitterEnabled(isChecked);
                    refreshBgScheduleRow(current);
                } catch (RuntimeException ex) {
                    Log.w(TAG, "setBgJitterEnabled failed", ex);
                    suppressSwitch = true;
                    button.setChecked(!isChecked);
                    suppressSwitch = false;
                }
            }
        });
        bgRetryRow.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Bridge current = bridge;
                if (current == null) {
                    return;
                }
                int next = (current.getBgRetryCount() + 1) % 4;
                current.setBgRetryCount(next);
                refreshBgScheduleRow(current);
                Toasts.show(activity, next == 0 ? "已关闭失败自动重试" : "失败自动重试次数：" + next);
            }
        });
        bgNotifySwitch.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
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
                    current.setBgNotifyEnabled(isChecked);
                } catch (RuntimeException ex) {
                    Log.w(TAG, "setBgNotifyEnabled failed", ex);
                    suppressSwitch = true;
                    button.setChecked(!isChecked);
                    suppressSwitch = false;
                }
            }
        });
        bgTestButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startBgTest();
            }
        });
        purifyMasterSwitch.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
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
                    current.setPurifyMasterEnabled(isChecked);
                    refreshPurifyBadges(current);
                } catch (RuntimeException ex) {
                    Log.w(TAG, "setPurifyMasterEnabled failed", ex);
                    suppressSwitch = true;
                    button.setChecked(!isChecked);
                    suppressSwitch = false;
                }
            }
        });
        resetPurifyBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Bridge current = bridge;
                if (current != null) {
                    current.resetPurifyDefaults();
                    bindPurifySwitches(current);
                    Toasts.show(activity, "已恢复默认净化配置");
                }
            }
        });
        aboutRow.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                aboutTaps++;
                if (aboutTaps >= 5) {
                    aboutTaps = 0;
                    Toasts.show(activity, "菠萝包助手 v" + MODULE_VERSION + " · " + PurifySpec.rules().size() + " 项净化开关");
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

    private void startBgTest() {
        final Bridge current = bridge;
        if (current == null || isBusy(current)) {
            return;
        }
        localBusy = true;
        render(current);
        try {
            current.testBgSignin(new Runnable() {
                @Override
                public void run() {
                    onAsyncFinished();
                }
            });
        } catch (RuntimeException ex) {
            Log.w(TAG, "testBgSignin failed", ex);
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
        if (bgTestButton != null) {
            bgTestButton.setEnabled(!busy);
            bgTestButton.setClickable(!busy);
            bgTestButton.setAlpha(busy ? 0.5f : 1f);
        }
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
        }
        try {
            bgSigninSwitch.setChecked(source.isBgSigninEnabled());
        } catch (RuntimeException ex) {
            Log.w(TAG, "isBgSigninEnabled failed", ex);
        }
        try {
            bgJitterSwitch.setChecked(source.isBgJitterEnabled());
        } catch (RuntimeException ex) {
            Log.w(TAG, "isBgJitterEnabled failed", ex);
        }
        try {
            bgNotifySwitch.setChecked(source.isBgNotifyEnabled());
        } catch (RuntimeException ex) {
            Log.w(TAG, "isBgNotifyEnabled failed", ex);
        } finally {
            suppressSwitch = false;
        }
        refreshBgScheduleRow(source);
        bindPurifySwitches(source);
    }

    private void refreshBgScheduleRow(Bridge source) {
        try {
            boolean active = source.isAutoSigninEnabled() && source.isBgSigninEnabled();
            bgTimeRow.setAlpha(active ? 1f : 0.55f);
            bgTimePill.setText(BgScheduleMath.formatHm(source.getBgSigninMinutes()));
            bgTimeSubtitle.setText(source.getNextBgScheduleSummary() + " · 点击切换时段");
            bgRetryPill.setText(source.getBgRetryCount() + " 次");
            bgRetryRow.setAlpha(active ? 1f : 0.55f);
        } catch (RuntimeException ex) {
            Log.w(TAG, "refreshBgScheduleRow failed", ex);
        }
    }

    private void bindPurifySwitches(Bridge source) {
        suppressSwitch = true;
        try {
            purifyMasterSwitch.setChecked(source.isPurifyMasterEnabled());
            for (Map.Entry<String, Switch> entry : ruleSwitches.entrySet()) {
                entry.getValue().setChecked(source.isPurifyRuleEnabled(entry.getKey()));
            }
        } catch (RuntimeException ex) {
            Log.w(TAG, "bindPurifySwitches failed", ex);
        } finally {
            suppressSwitch = false;
        }
        refreshPurifyBadges(source);
    }

    private void refreshPurifyBadges(Bridge source) {
        boolean master = source.isPurifyMasterEnabled();
        groupsContainer.setAlpha(master ? 1f : 0.55f);
        int totalEnabled = 0;
        int totalRules = PurifySpec.rules().size();
        for (int i = 0; i < groupHolders.size(); i++) {
            GroupHolder holder = groupHolders.get(i);
            List<PurifySpec.Rule> rules = PurifySpec.rulesInGroup(holder.group.id);
            int enabled = 0;
            for (int r = 0; r < rules.size(); r++) {
                if (source.isPurifyRuleEnabled(rules.get(r).key)) {
                    enabled++;
                }
            }
            totalEnabled += enabled;
            holder.badgeView.setText(enabled + "/" + rules.size());
            if (master && enabled > 0) {
                holder.badgeView.setTextColor(theme.brand);
                holder.badgeView.setBackground(rounded(theme.paleAccent, theme.dp(10)));
            } else {
                holder.badgeView.setTextColor(theme.textSecondary);
                holder.badgeView.setBackground(rounded(theme.night ? 0xFF3A3A3A : 0xFFEEEEEE, theme.dp(10)));
            }
        }
        if (master) {
            purifySummaryView.setText("已开启 " + totalEnabled + "/" + totalRules + " 项 · 点击下方分组展开");
        } else {
            purifySummaryView.setText("总开关已关闭（所有净化已暂停）");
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

    static String formatOutcome(String outcome) {
        if (outcome == null || outcome.isEmpty()) {
            return "";
        }
        if ("SUCCESS".equals(outcome)) {
            return "签到成功";
        }
        if ("ALREADY_SIGNED".equals(outcome)) {
            return "今日已签到";
        }
        if ("MAINTENANCE".equals(outcome)) {
            return "维护时段跳过";
        }
        if ("SESSION_INVALID".equals(outcome)) {
            return "登录失效";
        }
        if ("DEVICE_UNREGISTERED".equals(outcome)) {
            return "设备未注册";
        }
        if ("VERSION_BLOCKED".equals(outcome)) {
            return "版本受限";
        }
        if ("RISK_CONTROL".equals(outcome)) {
            return "触发风控";
        }
        if ("NETWORK_ERROR".equals(outcome)) {
            return "网络异常";
        }
        if ("HTTP_ERROR".equals(outcome)) {
            return "接口异常";
        }
        if ("BUSINESS_ERROR".equals(outcome)) {
            return "状态异常";
        }
        if ("REFRESHED".equals(outcome)) {
            return "已同步";
        }
        return outcome;
    }

    private static String lastLine(StatusSnapshot snap) {
        StringBuilder line = new StringBuilder();
        String label = formatOutcome(snap.lastOutcome);
        String msg = snap.lastMessage == null ? "" : snap.lastMessage.trim();
        if ("Request succeeded".equalsIgnoreCase(msg) || "OK".equalsIgnoreCase(msg)) {
            msg = "";
        }
        if (!label.isEmpty() && !label.equals(msg)) {
            line.append(label);
        }
        if (!msg.isEmpty()) {
            if (line.length() > 0) {
                line.append(" · ");
            }
            line.append(msg);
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
        bgSigninSwitch.setOnCheckedChangeListener(null);
        bgTimeRow.setOnClickListener(null);
        bgJitterSwitch.setOnCheckedChangeListener(null);
        bgRetryRow.setOnClickListener(null);
        bgNotifySwitch.setOnCheckedChangeListener(null);
        if (bgTestButton != null) {
            bgTestButton.setOnClickListener(null);
        }
        purifyMasterSwitch.setOnCheckedChangeListener(null);
        resetPurifyBtn.setOnClickListener(null);
        aboutRow.setOnClickListener(null);
        for (Switch sw : ruleSwitches.values()) {
            sw.setOnCheckedChangeListener(null);
        }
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
