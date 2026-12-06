package io.local.blbhook.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.app.TimePickerDialog;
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
import android.widget.TimePicker;

import java.lang.ref.WeakReference;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

import io.local.blbhook.ShelfExportService;
import io.local.blbhook.export.NovelDetailHooks;
import io.local.blbhook.purify.PopupBlocker;
import io.local.blbhook.purify.PurifySpec;
import io.local.blbhook.sfacg.BgScheduleMath;

/**
 * Two-level bottom-sheet settings dialog owned by the host {@link Activity}. All views are built
 * in code using {@link HostTheme} so the sheet follows Boluobao's light/dark palette.
 */
public final class SettingsSheet {
    public static final String MODULE_VERSION = "0.6.2";
    public static final String HOST_VERSION = "5.2.96";

    private static final String TAG = "BLBHook";
    private static final int DISABLED_BUTTON = 0xFFCCCCCC;
    private static final int DISABLED_TEXT = 0xFF666666;
    private static final String PAGE_SIGNIN = "signin";
    private static final String PAGE_BACKUP = "backup";
    private static final String PAGE_ABOUT = "about";

    private static final WeakHashMap<Activity, WeakReference<SettingsSheet>> LIVE =
            new WeakHashMap<Activity, WeakReference<SettingsSheet>>();

    private final Activity activity;
    private final HostTheme theme;
    private final Dialog dialog;
    private final LinearLayout sheet;
    private final FrameLayout pageContainer;
    private final View mainPage;
    private final Map<String, View> detailPages = new HashMap<String, View>();
    private final Map<String, TextView> groupSummaries = new HashMap<String, TextView>();
    private final Map<String, View> groupMainRows = new HashMap<String, View>();
    private final Map<String, Switch> ruleSwitches = new HashMap<String, Switch>();
    private final List<Switch> purifyMasterSwitches = new ArrayList<Switch>();
    private final List<View> navigationControls = new ArrayList<View>();

    private TextView signinSummary;
    private TextView aboutSummary;
    private TextView stateView;
    private TextView streakNumber;
    private TextView lastView;
    private View statusCard;
    private TextView refreshButton;
    private TextView signButton;
    private ProgressBar progress;
    private Switch autoSwitch;
    private Switch claimSwitch;
    private Switch bgSigninSwitch;
    private View bgTimeRow;
    private TextView bgTimeSubtitle;
    private TextView bgTimePill;
    private Switch bgJitterSwitch;
    private TextView bgRetryPill;
    private TextView bgRetryMinus;
    private TextView bgRetryPlus;
    private Switch bgNotifySwitch;
    private TextView bgNextView;
    private TextView bgTestButton;
    private LinearLayout exportProgressRow;
    private TextView exportProgressText;
    private TextView cancelExport;
    private TextView resetAllButton;

    private Bridge bridge;
    private boolean suppressSwitch;
    private boolean localBusy;
    private boolean dismissing;
    private String currentPage;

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
                handleBack();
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
                int bottom;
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
        sheet.addView(buildHandle());

        pageContainer = new FrameLayout(activity);
        sheet.addView(pageContainer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        mainPage = buildMainPage();
        detailPages.put(PAGE_SIGNIN, buildSigninPage());
        List<PurifySpec.Group> groups = PurifySpec.groups();
        for (int i = 0; i < groups.size(); i++) {
            PurifySpec.Group group = groups.get(i);
            detailPages.put(group.id, buildPurifyPage(group));
        }
        detailPages.put(PAGE_BACKUP, buildBackupPage());
        detailPages.put(PAGE_ABOUT, buildAboutPage());
        showMainPage(false);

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
                    exportProgressText.setText(message == null || message.length() == 0
                            ? "选择格式后将显示导出进度与结果" : message);
                    exportProgressRow.setVisibility(View.VISIBLE);
                    cancelExport.setVisibility(busy ? View.VISIBLE : View.GONE);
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

    private void handleBack() {
        if (dismissing) {
            return;
        }
        if (currentPage != null) {
            showMainPage(true);
        } else {
            dismissAnimated();
        }
    }

    private void showDetailPage(String pageId, boolean animate) {
        View page = detailPages.get(pageId);
        if (page == null || dismissing) {
            return;
        }
        currentPage = pageId;
        setSheetHeight((int) (activity.getResources().getDisplayMetrics().heightPixels * 0.88f));
        swapPage(page, animate);
        Bridge current = bridge;
        if (current != null) {
            render(current);
        }
    }

    private void showMainPage(boolean animate) {
        currentPage = null;
        setSheetHeight(ViewGroup.LayoutParams.WRAP_CONTENT);
        swapPage(mainPage, animate);
        Bridge current = bridge;
        if (current != null) {
            render(current);
        }
    }

    private void setSheetHeight(int height) {
        ViewGroup.LayoutParams sheetLp = sheet.getLayoutParams();
        if (sheetLp != null) {
            sheetLp.height = height;
            sheet.setLayoutParams(sheetLp);
        }
        LinearLayout.LayoutParams contentLp = (LinearLayout.LayoutParams) pageContainer.getLayoutParams();
        contentLp.height = height == ViewGroup.LayoutParams.WRAP_CONTENT
                ? ViewGroup.LayoutParams.WRAP_CONTENT : 0;
        contentLp.weight = height == ViewGroup.LayoutParams.WRAP_CONTENT ? 0f : 1f;
        pageContainer.setLayoutParams(contentLp);
    }

    private void swapPage(View page, boolean animate) {
        pageContainer.removeAllViews();
        pageContainer.addView(page, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        if (animate) {
            page.setAlpha(0f);
            page.setTranslationX(theme.dp(10));
            page.animate().cancel();
            page.animate().alpha(1f).translationX(0f).setDuration(130L).start();
        } else {
            page.setAlpha(1f);
            page.setTranslationX(0f);
        }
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
                        handleBack();
                    }
                });
    }

    private View buildHandle() {
        LinearLayout wrap = new LinearLayout(activity);
        wrap.setGravity(Gravity.CENTER_HORIZONTAL);
        wrap.setPadding(0, theme.dp(7), 0, theme.dp(1));
        View pill = new View(activity);
        pill.setBackground(rounded(theme.night ? 0xFF4D4D4D : 0xFFD4D4D4, theme.dp(2)));
        wrap.addView(pill, new LinearLayout.LayoutParams(theme.dp(36), theme.dp(4)));
        return wrap;
    }

    private View buildMainPage() {
        LinearLayout page = new LinearLayout(activity);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(0, 0, 0, theme.dp(10));
        page.addView(buildMainHeader());

        LinearLayout card = card();
        LinearLayout.LayoutParams cardLp = inset(ViewGroup.LayoutParams.WRAP_CONTENT);
        cardLp.topMargin = theme.dp(3);
        page.addView(card, cardLp);

        signinSummary = addMainRow(card, "自动签到", "", PAGE_SIGNIN, "自动签到");
        List<PurifySpec.Group> groups = PurifySpec.groups();
        for (int i = 0; i < groups.size(); i++) {
            PurifySpec.Group group = groups.get(i);
            card.addView(hairline());
            TextView summary = addMainRow(card, group.title, "", group.id, group.title);
            groupSummaries.put(group.id, summary);
        }
        card.addView(hairline());
        addMainRow(card, "阅读与备份", "书架清单 / 小说 TXT·EPUB 导出", PAGE_BACKUP, "阅读与备份");
        card.addView(hairline());
        aboutSummary = addMainRow(card, "关于", PanelText.aboutSummary(MODULE_VERSION, HOST_VERSION),
                PAGE_ABOUT, "关于");
        return page;
    }

    private View buildMainHeader() {
        LinearLayout header = new LinearLayout(activity);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(theme.dp(16), theme.dp(2), theme.dp(8), theme.dp(2));
        header.setMinimumHeight(theme.dp(48));
        TextView title = label("菠萝包助手  v" + MODULE_VERSION, 17f, theme.textPrimary, true);
        header.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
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
        navigationControls.add(close);
        header.addView(close);
        return header;
    }

    private TextView addMainRow(LinearLayout parent, String title, String summary,
                                final String pageId, final String pageTitle) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(theme.dp(58));
        row.setPadding(theme.dp(16), theme.dp(7), theme.dp(14), theme.dp(7));
        row.setClickable(true);
        row.setForeground(ripple(0x22FF403A, 0f));
        row.setContentDescription(title + "，" + summary);

        LinearLayout texts = new LinearLayout(activity);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView titleView = label(title, 15f, theme.textPrimary, true);
        TextView summaryView = label(summary, 12f, theme.textSecondary, false);
        summaryView.setSingleLine(true);
        summaryView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams summaryLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        summaryLp.topMargin = theme.dp(2);
        texts.addView(titleView);
        texts.addView(summaryView, summaryLp);
        row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView chevron = label("›", 22f, theme.textSecondary, false);
        LinearLayout.LayoutParams chevronLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        chevronLp.leftMargin = theme.dp(12);
        row.addView(chevron, chevronLp);
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showDetailPage(pageId, true);
            }
        });
        navigationControls.add(row);
        parent.addView(row);
        if (PurifySpec.rulesInGroup(pageId).size() > 0) {
            groupMainRows.put(pageId, row);
        }
        return summaryView;
    }

    private View buildDetailPage(String title, LinearLayout body) {
        LinearLayout page = new LinearLayout(activity);
        page.setOrientation(LinearLayout.VERTICAL);
        page.addView(buildDetailHeader(title));
        ScrollView scroll = new ScrollView(activity);
        scroll.setFillViewport(false);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        body.setPadding(0, theme.dp(2), 0, theme.dp(18));
        scroll.addView(body, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        page.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        return page;
    }

    private View buildDetailHeader(String title) {
        LinearLayout header = new LinearLayout(activity);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(theme.dp(6), theme.dp(2), theme.dp(16), theme.dp(4));
        header.setMinimumHeight(theme.dp(50));
        TextView back = label("‹", 30f, theme.textPrimary, false);
        back.setGravity(Gravity.CENTER);
        back.setContentDescription("返回");
        back.setMinimumWidth(theme.dp(46));
        back.setMinimumHeight(theme.dp(44));
        back.setBackground(circleRipple());
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showMainPage(true);
            }
        });
        navigationControls.add(back);
        header.addView(back);
        TextView titleView = label(title, 18f, theme.textPrimary, true);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        titleLp.leftMargin = theme.dp(6);
        header.addView(titleView, titleLp);
        return header;
    }

    private LinearLayout detailBody() {
        LinearLayout body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        return body;
    }

    private View buildSigninPage() {
        LinearLayout body = detailBody();
        addSectionLabel(body, "状态");
        statusCard = buildStatusCard();
        body.addView(statusCard, inset(ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout action = new LinearLayout(activity);
        action.setOrientation(LinearLayout.VERTICAL);
        progress = buildProgress();
        LinearLayout.LayoutParams progressLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, theme.dp(3));
        progressLp.bottomMargin = theme.dp(8);
        action.addView(progress, progressLp);
        LinearLayout buttons = new LinearLayout(activity);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        refreshButton = secondaryButton("点击刷新");
        buttons.addView(refreshButton, new LinearLayout.LayoutParams(0, theme.dp(44), 1f));
        signButton = buildSignButton();
        LinearLayout.LayoutParams signLp = new LinearLayout.LayoutParams(0, theme.dp(44), 1f);
        signLp.leftMargin = theme.dp(10);
        buttons.addView(signButton, signLp);
        action.addView(buttons);
        LinearLayout.LayoutParams actionLp = inset(ViewGroup.LayoutParams.WRAP_CONTENT);
        actionLp.topMargin = theme.dp(8);
        body.addView(action, actionLp);

        addSectionLabel(body, "自动");
        LinearLayout automatic = card();
        autoSwitch = addSwitchRow(automatic, "自动签到", "打开菠萝包时自动完成每日签到", 15f);
        automatic.addView(hairline());
        claimSwitch = addSwitchRow(automatic, "自动领取连签奖励", "签到后领取已达标的连签奖励", 15f);
        body.addView(automatic, inset(ViewGroup.LayoutParams.WRAP_CONTENT));

        addSectionLabel(body, "后台定时签到");
        LinearLayout background = card();
        bgSigninSwitch = addSwitchRow(background, "后台定时签到",
                "不打开菠萝包也在后台静默完成每日签到", 15f);
        background.addView(hairline());
        bgTimeRow = buildBgTimeRow();
        background.addView(bgTimeRow);
        background.addView(hairline());
        bgJitterSwitch = addSwitchRow(background, "随机延迟 0–30 分钟",
                "在计划时间后随机延迟执行", 15f);
        background.addView(hairline());
        background.addView(buildBgRetryRow());
        background.addView(hairline());
        bgNotifySwitch = addSwitchRow(background, "签到结果通知",
                "静默签到完成或登录失效时发送系统通知", 15f);
        background.addView(hairline());
        bgNextView = label("", 12f, theme.textSecondary, false);
        bgNextView.setPadding(theme.dp(16), theme.dp(10), theme.dp(16), theme.dp(8));
        background.addView(bgNextView);
        body.addView(background, inset(ViewGroup.LayoutParams.WRAP_CONTENT));

        bgTestButton = buildSignButton();
        bgTestButton.setText("立即测试后台签到");
        bgTestButton.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        LinearLayout.LayoutParams testLp = inset(theme.dp(44));
        testLp.topMargin = theme.dp(10);
        body.addView(bgTestButton, testLp);
        return buildDetailPage("自动签到", body);
    }

    private View buildStatusCard() {
        LinearLayout card = card();
        int pad = theme.dp(16);
        card.setPadding(pad, theme.dp(14), pad, theme.dp(14));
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
        streak.addView(label("连续签到 ", 13f, theme.textSecondary, false));
        streakNumber = label("0", 16f, theme.textSecondary, false);
        if (theme.numberFace != null) {
            streakNumber.setTypeface(theme.numberFace);
        }
        streak.addView(streakNumber);
        streak.addView(label(" 天", 13f, theme.textSecondary, false));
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
        row.setMinimumHeight(theme.dp(56));
        row.setPadding(theme.dp(16), theme.dp(8), theme.dp(14), theme.dp(8));
        row.setClickable(true);
        row.setForeground(ripple(0x22FF403A, 0f));

        LinearLayout texts = new LinearLayout(activity);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(label("每日签到时间", 15f, theme.textPrimary, false));
        bgTimeSubtitle = label("点击选择时间（避开 0–1 点维护窗口）", 12f, theme.textSecondary, false);
        bgTimeSubtitle.setMaxLines(2);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subLp.topMargin = theme.dp(2);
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
        row.setMinimumHeight(theme.dp(60));
        row.setPadding(theme.dp(16), theme.dp(7), theme.dp(10), theme.dp(7));

        LinearLayout texts = new LinearLayout(activity);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(label("失败自动重试次数", 15f, theme.textPrimary, false));
        TextView subtitle = label("网络/HTTP 失败后重试，范围 0–3 次", 12f, theme.textSecondary, false);
        subtitle.setMaxLines(2);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subLp.topMargin = theme.dp(2);
        texts.addView(subtitle, subLp);
        row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        bgRetryMinus = stepperButton("−", "减少重试次数");
        row.addView(bgRetryMinus);
        bgRetryPill = label("1 次", 13f, theme.brand, true);
        bgRetryPill.setGravity(Gravity.CENTER);
        bgRetryPill.setMinimumWidth(theme.dp(46));
        row.addView(bgRetryPill);
        bgRetryPlus = stepperButton("＋", "增加重试次数");
        row.addView(bgRetryPlus);
        return row;
    }

    private TextView stepperButton(String text, String description) {
        TextView button = label(text, 20f, theme.brand, true);
        button.setGravity(Gravity.CENTER);
        button.setContentDescription(description);
        button.setMinimumWidth(theme.dp(42));
        button.setMinimumHeight(theme.dp(42));
        button.setBackground(circleRipple());
        button.setClickable(true);
        return button;
    }

    private View buildPurifyPage(final PurifySpec.Group group) {
        LinearLayout body = detailBody();
        TextView intro = label(group.subtitle, 12f, theme.textSecondary, false);
        LinearLayout.LayoutParams introLp = inset(ViewGroup.LayoutParams.WRAP_CONTENT);
        introLp.bottomMargin = theme.dp(8);
        body.addView(intro, introLp);

        LinearLayout masterCard = card();
        Switch master = addSwitchRow(masterCard, "界面净化总开关",
                "关闭后立即恢复全部原界面控件", 15f);
        purifyMasterSwitches.add(master);
        body.addView(masterCard, inset(ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout batchCard = card();
        batchCard.addView(buildGroupBatchRow(group));
        LinearLayout.LayoutParams batchLp = inset(ViewGroup.LayoutParams.WRAP_CONTENT);
        batchLp.topMargin = theme.dp(10);
        body.addView(batchCard, batchLp);

        LinearLayout rulesCard = card();
        final List<PurifySpec.Rule> rules = PurifySpec.rulesInGroup(group.id);
        for (int i = 0; i < rules.size(); i++) {
            final PurifySpec.Rule rule = rules.get(i);
            if (i > 0) {
                rulesCard.addView(hairline());
            }
            Switch sw = addSwitchRow(rulesCard, rule.title, rule.subtitle, 14f);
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
        LinearLayout.LayoutParams rulesLp = inset(ViewGroup.LayoutParams.WRAP_CONTENT);
        rulesLp.topMargin = theme.dp(10);
        body.addView(rulesCard, rulesLp);
        return buildDetailPage(group.title, body);
    }

    private View buildGroupBatchRow(final PurifySpec.Group group) {
        final String groupId = group.id;
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
        row.setPadding(theme.dp(12), theme.dp(7), theme.dp(8), theme.dp(7));
        TextView hint = label("实时生效", 11f, theme.hint, false);
        row.addView(hint, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView enableAll = batchButton("本页全开", theme.brand);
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

        TextView disableAll = batchButton("本页全关", theme.textSecondary);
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

        TextView reset = batchButton("恢复默认", theme.brand);
        reset.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                confirm("恢复本组默认设置", "将「" + group.title + "」的开关恢复为默认值？",
                        new Runnable() {
                    @Override
                    public void run() {
                        resetPurifyGroup(groupId);
                    }
                });
            }
        });
        row.addView(reset);
        return row;
    }

    private TextView batchButton(String text, int color) {
        TextView button = label(text, 12f, color, true);
        button.setGravity(Gravity.CENTER);
        button.setPadding(theme.dp(7), theme.dp(6), theme.dp(7), theme.dp(6));
        button.setMinimumHeight(theme.dp(40));
        button.setClickable(true);
        button.setBackground(ripple(0x22FF403A, theme.dp(8)));
        return button;
    }

    private View buildBackupPage() {
        LinearLayout body = detailBody();
        addSectionLabel(body, "书架清单");
        LinearLayout backupCard = card();
        buildExportActionRow(backupCard, "导出书架清单（JSON）", ShelfExportService.Format.JSON);
        backupCard.addView(hairline());
        buildExportActionRow(backupCard, "导出书架清单（CSV）", ShelfExportService.Format.CSV);
        body.addView(backupCard, inset(ViewGroup.LayoutParams.WRAP_CONTENT));

        addSectionLabel(body, "小说");
        LinearLayout novelCard = card();
        LinearLayout novelRow = new LinearLayout(activity);
        novelRow.setOrientation(LinearLayout.VERTICAL);
        novelRow.setMinimumHeight(theme.dp(62));
        novelRow.setPadding(theme.dp(16), theme.dp(10), theme.dp(14), theme.dp(10));
        novelRow.setClickable(true);
        novelRow.setForeground(ripple(0x22FF403A, 0f));
        novelRow.addView(label("小说导出", 15f, theme.textPrimary, false));
        TextView novelSubtitle = label("支持 TXT 与 EPUB，导出至 Download/菠萝包助手；需先打开书籍详情页",
                12f, theme.textSecondary, false);
        LinearLayout.LayoutParams novelSubtitleLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        novelSubtitleLp.topMargin = theme.dp(3);
        novelRow.addView(novelSubtitle, novelSubtitleLp);
        novelRow.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                NovelDetailHooks.openFromPanel(activity);
            }
        });
        novelCard.addView(novelRow);
        LinearLayout.LayoutParams novelLp = inset(ViewGroup.LayoutParams.WRAP_CONTENT);
        novelLp.topMargin = theme.dp(6);
        body.addView(novelCard, novelLp);

        exportProgressRow = new LinearLayout(activity);
        exportProgressRow.setOrientation(LinearLayout.HORIZONTAL);
        exportProgressRow.setGravity(Gravity.CENTER_VERTICAL);
        exportProgressRow.setPadding(theme.dp(16), theme.dp(10), theme.dp(14), theme.dp(8));
        exportProgressText = label("选择格式后将显示导出进度与结果", 12f, theme.textSecondary, false);
        exportProgressText.setMaxLines(3);
        exportProgressRow.addView(exportProgressText, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        cancelExport = label("取消", 12f, theme.brand, true);
        cancelExport.setPadding(theme.dp(12), theme.dp(5), theme.dp(12), theme.dp(5));
        cancelExport.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                ShelfExportService.get().cancel();
            }
        });
        cancelExport.setVisibility(View.GONE);
        exportProgressRow.addView(cancelExport);
        LinearLayout.LayoutParams progressLp = inset(ViewGroup.LayoutParams.WRAP_CONTENT);
        progressLp.topMargin = theme.dp(6);
        body.addView(exportProgressRow, progressLp);
        return buildDetailPage("阅读与备份", body);
    }

    private void buildExportActionRow(LinearLayout parent, String title,
                                      final ShelfExportService.Format format) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(theme.dp(62));
        row.setPadding(theme.dp(16), theme.dp(9), theme.dp(14), theme.dp(9));
        row.setClickable(true);
        row.setForeground(ripple(0x22FF403A, 0f));

        LinearLayout texts = new LinearLayout(activity);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(label(title, 15f, theme.textPrimary, false));
        TextView subtitle = label("仅书名/作者/进度等元数据，不含正文", 12f, theme.textSecondary, false);
        subtitle.setMaxLines(1);
        LinearLayout.LayoutParams subtitleLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subtitleLp.topMargin = theme.dp(3);
        texts.addView(subtitle, subtitleLp);
        row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(label("›", 20f, theme.textSecondary, false));
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                ShelfExportService.get().launch(activity, format);
            }
        });
        parent.addView(row);
    }

    private View buildAboutPage() {
        LinearLayout body = detailBody();
        addSectionLabel(body, "版本信息");
        LinearLayout info = card();
        addInfoRow(info, "模块版本", "菠萝包助手 v" + MODULE_VERSION);
        info.addView(hairline());
        addInfoRow(info, "宿主版本", HOST_VERSION);
        info.addView(hairline());
        addInfoRow(info, "隐私", "仅在本机运行，不上传任何数据");
        info.addView(hairline());
        addInfoRow(info, "打开方式", "长按底栏「我的」打开");
        body.addView(info, inset(ViewGroup.LayoutParams.WRAP_CONTENT));

        resetAllButton = label("恢复全部默认设置", 15f, theme.danger, true);
        resetAllButton.setGravity(Gravity.CENTER);
        resetAllButton.setMinHeight(theme.dp(48));
        resetAllButton.setBackground(rounded(theme.paleAccent, theme.radiusCard));
        resetAllButton.setClickable(true);
        resetAllButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                confirm("恢复全部默认设置", "将签到、后台定时签到和全部净化规则恢复为默认值？",
                        new Runnable() {
                            @Override
                            public void run() {
                                resetAllDefaults();
                            }
                        });
            }
        });
        LinearLayout.LayoutParams resetLp = inset(theme.dp(48));
        resetLp.topMargin = theme.dp(18);
        body.addView(resetAllButton, resetLp);
        return buildDetailPage("关于", body);
    }

    private void addInfoRow(LinearLayout parent, String title, String value) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(theme.dp(16), theme.dp(11), theme.dp(16), theme.dp(11));
        row.addView(label(title, 13f, theme.textSecondary, false));
        TextView valueView = label(value, 15f, theme.textPrimary, false);
        LinearLayout.LayoutParams valueLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        valueLp.topMargin = theme.dp(3);
        row.addView(valueView, valueLp);
        parent.addView(row);
    }

    private void addSectionLabel(LinearLayout body, String title) {
        TextView view = label(title, 13f, theme.textSecondary, true);
        view.setPadding(0, 0, 0, theme.dp(6));
        LinearLayout.LayoutParams lp = inset(ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = theme.dp(12);
        body.addView(view, lp);
    }

    private LinearLayout card() {
        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(rounded(theme.cardBackground, theme.radiusCard));
        clipRound(card, theme.radiusCard);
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
        TextView button = label("立即签到", 15f, Color.WHITE, true);
        button.setGravity(Gravity.CENTER);
        button.setMinHeight(theme.dp(44));
        button.setBackground(pill(true));
        button.setClickable(true);
        return button;
    }

    private TextView secondaryButton(String text) {
        TextView button = label(text, 15f, theme.brand, true);
        button.setGravity(Gravity.CENTER);
        button.setMinHeight(theme.dp(44));
        button.setBackground(rounded(theme.paleAccent, theme.dp(22)));
        button.setClickable(true);
        return button;
    }

    private Switch addSwitchRow(LinearLayout parent, String title, String subtitle, float titleSp) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(theme.dp(54));
        int pad = theme.dp(16);
        row.setPadding(pad, theme.dp(8), theme.dp(12), theme.dp(8));

        LinearLayout texts = new LinearLayout(activity);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(label(title, titleSp, theme.textPrimary, false));
        TextView subtitleView = label(subtitle, 12f, theme.textSecondary, false);
        subtitleView.setMaxLines(2);
        LinearLayout.LayoutParams subtitleLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subtitleLp.topMargin = theme.dp(2);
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

    private void wireActions() {
        statusCard.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startRefresh();
            }
        });
        refreshButton.setOnClickListener(new View.OnClickListener() {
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
                if (current != null) {
                    try {
                        current.setAutoSigninEnabled(isChecked);
                        refreshBgScheduleRow(current);
                    } catch (RuntimeException ex) {
                        revertSwitch(button, isChecked, "setAutoSigninEnabled failed", ex);
                    }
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
                if (current != null) {
                    try {
                        current.setClaimRewardsEnabled(isChecked);
                    } catch (RuntimeException ex) {
                        revertSwitch(button, isChecked, "setClaimRewardsEnabled failed", ex);
                    }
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
                if (current != null) {
                    try {
                        current.setBgSigninEnabled(isChecked);
                        refreshBgScheduleRow(current);
                    } catch (RuntimeException ex) {
                        revertSwitch(button, isChecked, "setBgSigninEnabled failed", ex);
                    }
                }
            }
        });
        bgTimeRow.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showTimePicker();
            }
        });
        bgJitterSwitch.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton button, boolean isChecked) {
                if (suppressSwitch) {
                    return;
                }
                Bridge current = bridge;
                if (current != null) {
                    try {
                        current.setBgJitterEnabled(isChecked);
                        refreshBgScheduleRow(current);
                    } catch (RuntimeException ex) {
                        revertSwitch(button, isChecked, "setBgJitterEnabled failed", ex);
                    }
                }
            }
        });
        bgRetryMinus.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Bridge current = bridge;
                if (current != null) {
                    setRetryCount(current.getBgRetryCount() - 1);
                }
            }
        });
        bgRetryPlus.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Bridge current = bridge;
                if (current != null) {
                    setRetryCount(current.getBgRetryCount() + 1);
                }
            }
        });
        bgNotifySwitch.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton button, boolean isChecked) {
                if (suppressSwitch) {
                    return;
                }
                Bridge current = bridge;
                if (current != null) {
                    try {
                        current.setBgNotifyEnabled(isChecked);
                    } catch (RuntimeException ex) {
                        revertSwitch(button, isChecked, "setBgNotifyEnabled failed", ex);
                    }
                }
            }
        });
        bgTestButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startBgTest();
            }
        });
        for (int i = 0; i < purifyMasterSwitches.size(); i++) {
            purifyMasterSwitches.get(i).setOnCheckedChangeListener(
                    new CompoundButton.OnCheckedChangeListener() {
                        @Override
                        public void onCheckedChanged(CompoundButton button, boolean isChecked) {
                            if (suppressSwitch) {
                                return;
                            }
                            Bridge current = bridge;
                            if (current != null) {
                                try {
                                    current.setPurifyMasterEnabled(isChecked);
                                    refreshPurifyBadges(current);
                                } catch (RuntimeException ex) {
                                    revertSwitch(button, isChecked, "setPurifyMasterEnabled failed", ex);
                                }
                            }
                        }
                    });
        }
    }

    private void revertSwitch(CompoundButton button, boolean value, String message, RuntimeException error) {
        Log.w(TAG, message, error);
        suppressSwitch = true;
        button.setChecked(!value);
        suppressSwitch = false;
    }

    private void showTimePicker() {
        final Bridge current = bridge;
        if (current == null) {
            return;
        }
        int minutes = current.getBgSigninMinutes();
        TimePickerDialog picker = new TimePickerDialog(activity,
                new TimePickerDialog.OnTimeSetListener() {
                    @Override
                    public void onTimeSet(TimePicker view, int hourOfDay, int minute) {
                        int next = BgScheduleMath.sanitizeMinutes(hourOfDay * 60 + minute);
                        current.setBgSigninMinutes(next);
                        refreshBgScheduleRow(current);
                        Toasts.show(activity, "后台签到时间已设为每天 " + BgScheduleMath.formatHm(next));
                    }
                }, minutes / 60, minutes % 60, true);
        PopupBlocker.allowDialog(picker);
        picker.show();
    }

    private void setRetryCount(int value) {
        Bridge current = bridge;
        if (current == null) {
            return;
        }
        int next = BgScheduleMath.sanitizeRetryCount(value);
        if (next == current.getBgRetryCount()) {
            return;
        }
        current.setBgRetryCount(next);
        refreshBgScheduleRow(current);
    }

    private void resetPurifyGroup(String groupId) {
        Bridge current = bridge;
        if (current == null) {
            return;
        }
        List<PurifySpec.Rule> rules = PurifySpec.rulesInGroup(groupId);
        for (int i = 0; i < rules.size(); i++) {
            PurifySpec.Rule rule = rules.get(i);
            current.setPurifyRuleEnabled(rule.key, rule.defaultEnabled);
        }
        bindPurifySwitches(current);
        Toasts.show(activity, "已恢复本组默认净化配置");
    }

    private void resetAllDefaults() {
        Bridge current = bridge;
        if (current == null) {
            return;
        }
        current.setAutoSigninEnabled(true);
        current.setClaimRewardsEnabled(false);
        current.setBgSigninEnabled(true);
        current.setBgSigninMinutes(BgScheduleMath.DEFAULT_MINUTES);
        current.setBgJitterEnabled(false);
        current.setBgRetryCount(1);
        current.setBgNotifyEnabled(true);
        current.resetPurifyDefaults();
        render(current);
        Toasts.show(activity, "已恢复全部默认设置");
    }

    private void confirm(String title, String message, final Runnable action) {
        AlertDialog confirm = new AlertDialog.Builder(activity)
                .setTitle(title)
                .setMessage(message)
                .setNegativeButton("取消", null)
                .setPositiveButton("确认恢复", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        action.run();
                    }
                })
                .create();
        PopupBlocker.allowDialog(confirm);
        confirm.show();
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
        streakNumber.setText(String.valueOf(Math.max(0, snap.continueDays)));
        lastView.setText(lastLine(snap));
    }

    private void bindAction(boolean busy) {
        signButton.setEnabled(!busy);
        signButton.setClickable(!busy);
        signButton.setBackground(pill(!busy));
        signButton.setTextColor(busy ? DISABLED_TEXT : Color.WHITE);
        refreshButton.setEnabled(!busy);
        refreshButton.setAlpha(busy ? 0.5f : 1f);
        bgTestButton.setEnabled(!busy);
        bgTestButton.setClickable(!busy);
        bgTestButton.setBackground(pill(!busy));
        bgTestButton.setTextColor(busy ? DISABLED_TEXT : Color.WHITE);
        progress.setVisibility(busy ? View.VISIBLE : View.GONE);
    }

    private void bindSwitches(Bridge source) {
        suppressSwitch = true;
        try {
            autoSwitch.setChecked(source.isAutoSigninEnabled());
            claimSwitch.setChecked(source.isClaimRewardsEnabled());
            bgSigninSwitch.setChecked(source.isBgSigninEnabled());
            bgJitterSwitch.setChecked(source.isBgJitterEnabled());
            bgNotifySwitch.setChecked(source.isBgNotifyEnabled());
        } catch (RuntimeException ex) {
            Log.w(TAG, "bind sign-in switches failed", ex);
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
            bgNextView.setText(source.getNextBgScheduleSummary());
            int retries = source.getBgRetryCount();
            bgRetryPill.setText(retries + " 次");
            bgRetryMinus.setEnabled(retries > 0);
            bgRetryMinus.setAlpha(retries > 0 ? 1f : 0.35f);
            bgRetryPlus.setEnabled(retries < 3);
            bgRetryPlus.setAlpha(retries < 3 ? 1f : 0.35f);
            signinSummary.setText(PanelText.signinSummary(
                    readSnapshot(source), active, source.getBgSigninMinutes()));
        } catch (RuntimeException ex) {
            Log.w(TAG, "refreshBgScheduleRow failed", ex);
        }
    }

    private void bindPurifySwitches(Bridge source) {
        suppressSwitch = true;
        try {
            boolean master = source.isPurifyMasterEnabled();
            for (int i = 0; i < purifyMasterSwitches.size(); i++) {
                purifyMasterSwitches.get(i).setChecked(master);
            }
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
        Set<String> enabledKeys = new HashSet<String>();
        List<PurifySpec.Rule> allRules = PurifySpec.rules();
        for (int i = 0; i < allRules.size(); i++) {
            PurifySpec.Rule rule = allRules.get(i);
            if (source.isPurifyRuleEnabled(rule.key)) {
                enabledKeys.add(rule.key);
            }
        }
        List<PurifySpec.Group> groups = PurifySpec.groups();
        for (int i = 0; i < groups.size(); i++) {
            PurifySpec.Group group = groups.get(i);
            int total = PurifySpec.rulesInGroup(group.id).size();
            int enabled = PanelText.countEnabled(group.id, enabledKeys);
            groupSummaries.get(group.id).setText(PanelText.groupSummary(enabled, total));
            groupMainRows.get(group.id).setAlpha(master ? 1f : 0.55f);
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
        for (int i = 0; i < navigationControls.size(); i++) {
            navigationControls.get(i).setOnClickListener(null);
        }
        if (statusCard != null) {
            statusCard.setOnClickListener(null);
        }
        if (refreshButton != null) {
            refreshButton.setOnClickListener(null);
        }
        if (signButton != null) {
            signButton.setOnClickListener(null);
        }
        if (autoSwitch != null) {
            autoSwitch.setOnCheckedChangeListener(null);
        }
        if (claimSwitch != null) {
            claimSwitch.setOnCheckedChangeListener(null);
        }
        if (bgSigninSwitch != null) {
            bgSigninSwitch.setOnCheckedChangeListener(null);
        }
        if (bgTimeRow != null) {
            bgTimeRow.setOnClickListener(null);
        }
        if (bgJitterSwitch != null) {
            bgJitterSwitch.setOnCheckedChangeListener(null);
        }
        if (bgRetryMinus != null) {
            bgRetryMinus.setOnClickListener(null);
        }
        if (bgRetryPlus != null) {
            bgRetryPlus.setOnClickListener(null);
        }
        if (bgNotifySwitch != null) {
            bgNotifySwitch.setOnCheckedChangeListener(null);
        }
        if (bgTestButton != null) {
            bgTestButton.setOnClickListener(null);
        }
        if (resetAllButton != null) {
            resetAllButton.setOnClickListener(null);
        }
        for (int i = 0; i < purifyMasterSwitches.size(); i++) {
            purifyMasterSwitches.get(i).setOnCheckedChangeListener(null);
        }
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
