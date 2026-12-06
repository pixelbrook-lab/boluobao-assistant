package io.local.blbhook.export;

import android.app.Activity;
import android.app.Dialog;
import android.content.DialogInterface;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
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
import android.widget.CheckBox;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;

import io.local.blbhook.purify.PopupBlocker;
import io.local.blbhook.ui.HostTheme;
import io.local.blbhook.ui.Toasts;

public final class NovelExportSheet {
    private static final String TAG = "BLBHook";
    private static final WeakHashMap<Activity, WeakReference<NovelExportSheet>> LIVE =
            new WeakHashMap<Activity, WeakReference<NovelExportSheet>>();

    private final Activity activity;
    private final HostTheme theme;
    private final Dialog dialog;
    private final LinearLayout sheet;
    private final TextView bookTitle;
    private final TextView bookAuthor;
    private final TextView status;
    private final LinearLayout volumeCard;
    private final TextView selectAll;
    private final TextView selectNone;
    private final TextView noteView;
    private final TextView txtPill;
    private final TextView epubPill;
    private final CheckBox cleanupCheck;
    private final ProgressBar progressBar;
    private TextView exportButton;
    private TextView cancelButton;
    private final List<CheckBox> volumeChecks = new ArrayList<CheckBox>();
    private final NovelExportService service = NovelExportService.get();

    private ExportCatalog.Catalog renderedCatalog;
    private NovelExportService.State currentState;
    private ExportTask.Format selectedFormat = ExportTask.Format.TXT;
    private boolean formatLockedByUser;
    private boolean dismissing;

    private NovelExportSheet(final Activity activity) {
        this.activity = activity;
        theme = HostTheme.resolve(activity);
        int themeId = theme.night ? android.R.style.Theme_Material_NoActionBar
                : android.R.style.Theme_Material_Light_NoActionBar;
        dialog = new Dialog(activity, themeId) {
            @Override
            public void onBackPressed() {
                dismiss();
            }
        };
        PopupBlocker.allowDialog(dialog);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setCanceledOnTouchOutside(false);

        FrameLayout scrim = new FrameLayout(activity);
        scrim.setBackgroundColor(0x73000000);
        scrim.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            @SuppressWarnings("deprecation")
            public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
                int bottom = Build.VERSION.SDK_INT >= 30
                        ? insets.getInsets(WindowInsets.Type.navigationBars()).bottom
                        : insets.getSystemWindowInsetBottom();
                sheet.setPadding(0, 0, 0, bottom);
                return insets;
            }
        });
        sheet = new LinearLayout(activity);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setClickable(true);
        sheet.setBackground(topRounded(theme.pageBackground, theme.radiusCard));
        sheet.setElevation(theme.dp(8));
        clipTop(sheet, theme.radiusCard);
        sheet.addView(buildHandle());
        sheet.addView(buildHeader());

        LinearLayout content = new LinearLayout(activity);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(theme.dp(16), theme.dp(2), theme.dp(16), theme.dp(8));
        bookTitle = label("正在读取书籍…", 18f, theme.textPrimary, true);
        bookTitle.setMaxLines(2);
        content.addView(bookTitle);
        bookAuthor = label("", 13f, theme.textSecondary, false);
        LinearLayout.LayoutParams authorLp = wrap();
        authorLp.topMargin = theme.dp(4);
        content.addView(bookAuthor, authorLp);
        status = label("正在读取书籍与目录…", 12f, theme.textSecondary, false);
        status.setMaxLines(5);
        LinearLayout.LayoutParams statusLp = wrap();
        statusLp.topMargin = theme.dp(8);
        content.addView(status, statusLp);

        LinearLayout selectionHeader = new LinearLayout(activity);
        selectionHeader.setOrientation(LinearLayout.HORIZONTAL);
        selectionHeader.setGravity(Gravity.CENTER_VERTICAL);
        TextView selectionLabel = label("导出范围", 14f, theme.textPrimary, true);
        selectionHeader.addView(selectionLabel, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        selectAll = smallButton("全选", theme.brand);
        selectNone = smallButton("全不选", theme.textSecondary);
        selectionHeader.addView(selectAll);
        selectionHeader.addView(selectNone);
        LinearLayout.LayoutParams selectionLp = wrap();
        selectionLp.topMargin = theme.dp(12);
        content.addView(selectionHeader, selectionLp);

        volumeCard = new LinearLayout(activity);
        volumeCard.setOrientation(LinearLayout.VERTICAL);
        volumeCard.setBackground(rounded(theme.cardBackground, theme.radiusCard));
        LinearLayout.LayoutParams volumesLp = wrap();
        volumesLp.topMargin = theme.dp(6);
        content.addView(volumeCard, volumesLp);

        LinearLayout format = new LinearLayout(activity);
        format.setOrientation(LinearLayout.HORIZONTAL);
        format.setGravity(Gravity.CENTER_VERTICAL);
        format.addView(label("格式", 14f, theme.textPrimary, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        txtPill = pill("TXT");
        format.addView(txtPill);
        epubPill = pill("EPUB");
        LinearLayout.LayoutParams epubLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        epubLp.leftMargin = theme.dp(8);
        format.addView(epubPill, epubLp);
        LinearLayout.LayoutParams formatLp = wrap();
        formatLp.topMargin = theme.dp(12);
        content.addView(format, formatLp);

        LinearLayout optionsCard = new LinearLayout(activity);
        optionsCard.setOrientation(LinearLayout.VERTICAL);
        optionsCard.setBackground(rounded(theme.cardBackground, theme.radiusCard));
        cleanupCheck = styledCheckBox("导出后清除本次临时下载的章节", true);
        optionsCard.addView(cleanupCheck, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams optionsLp = wrap();
        optionsLp.topMargin = theme.dp(10);
        content.addView(optionsCard, optionsLp);

        noteView = label(service.autoFetchStatusMessage(), 12f, theme.textSecondary, false);
        noteView.setPadding(theme.dp(12), theme.dp(10), theme.dp(12), theme.dp(10));
        noteView.setBackground(rounded(theme.paleAccent, theme.dp(8)));
        LinearLayout.LayoutParams noteLp = wrap();
        noteLp.topMargin = theme.dp(10);
        content.addView(noteView, noteLp);

        progressBar = new ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setIndeterminate(true);
        progressBar.setIndeterminateTintList(ColorStateList.valueOf(theme.brand));
        progressBar.setProgressTintList(ColorStateList.valueOf(theme.brand));
        progressBar.setVisibility(View.GONE);
        LinearLayout.LayoutParams progressLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, theme.dp(3));
        progressLp.topMargin = theme.dp(12);
        content.addView(progressBar, progressLp);

        ScrollView scroll = new ScrollView(activity);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(content, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        sheet.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        sheet.addView(buildButtons());

        int height = (int) (activity.getResources().getDisplayMetrics().heightPixels * 0.84f);
        FrameLayout.LayoutParams sheetLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, height, Gravity.BOTTOM);
        scrim.addView(sheet, sheetLp);
        dialog.setContentView(scrim);
        wireActions();
        refreshFormatPills(true);
        dialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(DialogInterface d) {
                service.setListener(null);
                WeakReference<NovelExportSheet> reference = LIVE.get(activity);
                if (reference != null && reference.get() == NovelExportSheet.this) {
                    LIVE.remove(activity);
                }
            }
        });
    }

    public static void show(final Activity activity) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
            return;
        }
        if (Looper.myLooper() != Looper.getMainLooper()) {
            activity.runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    show(activity);
                }
            });
            return;
        }
        if (!ChapterCacheAccess.isReady()) {
            Toasts.showLong(activity, ChapterCacheAccess.unavailableMessage());
            return;
        }
        long novelId = NovelDetailHooks.currentNovelId();
        if (novelId <= 0L) {
            Toasts.show(activity, "未识别书籍，请重新打开详情页");
            return;
        }
        NovelExportSheet existing = current(activity);
        if (existing != null && existing.dialog.isShowing() && !existing.dismissing) {
            return;
        }
        try {
            NovelExportSheet created = new NovelExportSheet(activity);
            LIVE.put(activity, new WeakReference<NovelExportSheet>(created));
            created.configureWindow();
            created.dialog.show();
            created.configureWindow();
            created.sheet.requestApplyInsets();
            created.service.setListener(new NovelExportService.Listener() {
                @Override
                public void onState(NovelExportService.State state) {
                    created.render(state);
                }
            });
            created.service.prepare(novelId);
        } catch (RuntimeException error) {
            Log.w(TAG, "Novel export sheet failed", error);
            Toasts.show(activity, "无法打开小说导出界面");
        }
    }

    public void dismiss() {
        if (dismissing) {
            return;
        }
        dismissing = true;
        try {
            dialog.dismiss();
        } catch (RuntimeException ignored) {
        }
    }

    private void render(NovelExportService.State next) {
        if (next == null || dismissing) {
            return;
        }
        currentState = next;
        noteView.setText(service.autoFetchStatusMessage());
        ExportCatalog.Catalog catalog = next.catalog;
        if (catalog != null) {
            bookTitle.setText(catalog.title);
            bookAuthor.setText(catalog.author.isEmpty() ? "作者未知" : "作者：" + catalog.author);
            if (catalog != renderedCatalog) {
                buildVolumes(catalog);
            }
        } else {
            bookTitle.setText(next.stage == NovelExportService.Stage.FAILED
                    ? "小说导出" : "正在读取书籍…");
            bookAuthor.setText("");
            renderedCatalog = null;
            volumeChecks.clear();
            volumeCard.removeAllViews();
        }
        status.setText(next.message == null ? "" : next.message);
        status.setTextColor(next.stage == NovelExportService.Stage.FAILED
                ? theme.danger : next.stage == NovelExportService.Stage.COMPLETE
                ? theme.success : theme.textSecondary);

        boolean preparing = next.stage == NovelExportService.Stage.PREPARING;
        boolean exporting = next.stage == NovelExportService.Stage.EXPORTING;
        boolean interactive = !preparing && !exporting;
        if (!formatLockedByUser && next.format != null
                && (exporting || next.stage == NovelExportService.Stage.COMPLETE)) {
            selectedFormat = next.format;
        }
        if (exporting) {
            progressBar.setVisibility(View.VISIBLE);
            if (next.total > 0) {
                progressBar.setIndeterminate(false);
                progressBar.setMax(next.total);
                progressBar.setProgress(next.processed);
            } else {
                progressBar.setIndeterminate(true);
            }
        } else if (preparing) {
            progressBar.setVisibility(View.VISIBLE);
            progressBar.setIndeterminate(true);
        } else {
            progressBar.setVisibility(View.GONE);
        }

        exportButton.setEnabled(interactive && catalog != null);
        exportButton.setAlpha(exportButton.isEnabled() ? 1f : 0.45f);
        exportButton.setText("导出");
        exportButton.setVisibility(View.VISIBLE);
        cancelButton.setText(preparing || exporting ? "取消" : "关闭");
        selectAll.setEnabled(catalog != null && interactive);
        selectNone.setEnabled(catalog != null && interactive);
        selectAll.setAlpha(selectAll.isEnabled() ? 1f : 0.45f);
        selectNone.setAlpha(selectNone.isEnabled() ? 1f : 0.45f);
        cleanupCheck.setEnabled(interactive);
        cleanupCheck.setAlpha(interactive ? 1f : 0.55f);
        refreshFormatPills(interactive);
        for (CheckBox check : volumeChecks) {
            check.setEnabled(interactive);
        }
    }

    private void buildVolumes(ExportCatalog.Catalog catalog) {
        renderedCatalog = catalog;
        volumeChecks.clear();
        volumeCard.removeAllViews();
        for (int index = 0; index < catalog.volumes.size(); index++) {
            ExportCatalog.Volume volume = catalog.volumes.get(index);
            CheckBox check = styledCheckBox(
                    volume.title + "（" + volume.chapters.size() + " 章）", true);
            volumeChecks.add(check);
            volumeCard.addView(check, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
    }

    private CheckBox styledCheckBox(String text, boolean checked) {
        CheckBox check = new CheckBox(activity);
        check.setText(text);
        check.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        check.setTextColor(theme.textPrimary);
        check.setButtonTintList(new ColorStateList(
                new int[][] {new int[] {android.R.attr.state_checked}, new int[] {}},
                new int[] {theme.brand, theme.textSecondary}));
        check.setChecked(checked);
        check.setMinHeight(theme.dp(46));
        check.setPadding(theme.dp(12), theme.dp(5), theme.dp(12), theme.dp(5));
        return check;
    }

    private void refreshFormatPills(boolean enabled) {
        styleFormatPill(txtPill, selectedFormat == ExportTask.Format.TXT, enabled);
        styleFormatPill(epubPill, selectedFormat == ExportTask.Format.EPUB, enabled);
    }

    private void styleFormatPill(TextView pill, boolean selected, boolean enabled) {
        pill.setEnabled(enabled);
        pill.setAlpha(enabled ? 1f : 0.55f);
        pill.setTextColor(selected ? theme.brand : theme.textSecondary);
        pill.setBackground(rounded(selected ? theme.paleAccent : theme.cardBackground, theme.dp(14)));
    }

    private void wireActions() {
        selectAll.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setAll(true);
            }
        });
        selectNone.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setAll(false);
            }
        });
        txtPill.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                selectFormat(ExportTask.Format.TXT);
            }
        });
        epubPill.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                selectFormat(ExportTask.Format.EPUB);
            }
        });
        exportButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Set<Integer> selected = new HashSet<Integer>();
                for (int index = 0; index < volumeChecks.size(); index++) {
                    if (volumeChecks.get(index).isChecked()) {
                        selected.add(index);
                    }
                }
                if (selected.isEmpty()) {
                    Toasts.show(activity, "请至少选择一卷");
                    return;
                }
                NovelExportService.State state = currentState;
                if (state != null && state.catalog != null) {
                    formatLockedByUser = false;
                    service.launch(activity, state.catalog, selected,
                            selectedFormat, cleanupCheck.isChecked());
                }
            }
        });
        cancelButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                NovelExportService.State state = currentState;
                if (state != null && (state.stage == NovelExportService.Stage.PREPARING
                        || state.stage == NovelExportService.Stage.EXPORTING)) {
                    service.cancel();
                } else {
                    dismiss();
                }
            }
        });
    }

    private void selectFormat(ExportTask.Format format) {
        if (!txtPill.isEnabled()) {
            return;
        }
        formatLockedByUser = true;
        selectedFormat = format;
        refreshFormatPills(true);
    }

    private void setAll(boolean checked) {
        for (CheckBox check : volumeChecks) {
            check.setChecked(checked);
        }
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

    private View buildHeader() {
        LinearLayout header = new LinearLayout(activity);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(theme.dp(16), 0, theme.dp(8), 0);
        TextView title = label("小说导出", 17f, theme.textPrimary, true);
        header.addView(title, new LinearLayout.LayoutParams(
                0, theme.dp(48), 1f));
        TextView close = label("✕", 18f, theme.textSecondary, false);
        close.setGravity(Gravity.CENTER);
        close.setContentDescription("关闭");
        close.setMinWidth(theme.dp(44));
        close.setMinHeight(theme.dp(44));
        close.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dismiss();
            }
        });
        header.addView(close);
        return header;
    }

    private View buildButtons() {
        LinearLayout buttons = new LinearLayout(activity);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        buttons.setPadding(theme.dp(16), theme.dp(8), theme.dp(16), theme.dp(12));
        cancelButton = actionButton("取消", theme.textSecondary, theme.cardBackground);
        buttons.addView(cancelButton, new LinearLayout.LayoutParams(0, theme.dp(46), 0.34f));
        exportButton = actionButton("导出", Color.WHITE, theme.brand);
        exportButton.setEnabled(false);
        LinearLayout.LayoutParams exportLp = new LinearLayout.LayoutParams(0, theme.dp(46), 0.66f);
        exportLp.leftMargin = theme.dp(10);
        buttons.addView(exportButton, exportLp);
        return buttons;
    }

    private TextView actionButton(String text, int color, int background) {
        TextView button = label(text, 14f, color, true);
        button.setGravity(Gravity.CENTER);
        button.setBackground(rounded(background, theme.dp(23)));
        button.setClickable(true);
        return button;
    }

    private TextView smallButton(String text, int color) {
        TextView button = label(text, 12f, color, true);
        button.setGravity(Gravity.CENTER);
        button.setPadding(theme.dp(10), theme.dp(5), theme.dp(10), theme.dp(5));
        button.setMinHeight(theme.dp(40));
        button.setBackground(rounded(theme.paleAccent, theme.dp(8)));
        button.setClickable(true);
        return button;
    }

    private TextView pill(String text) {
        TextView view = label(text, 12f, theme.textSecondary, true);
        view.setGravity(Gravity.CENTER);
        view.setMinWidth(theme.dp(64));
        view.setMinHeight(theme.dp(36));
        view.setPadding(theme.dp(14), theme.dp(6), theme.dp(14), theme.dp(6));
        view.setClickable(true);
        return view;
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

    private LinearLayout.LayoutParams wrap() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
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
        WindowManager.LayoutParams attributes = window.getAttributes();
        attributes.width = ViewGroup.LayoutParams.MATCH_PARENT;
        attributes.height = ViewGroup.LayoutParams.MATCH_PARENT;
        attributes.gravity = Gravity.BOTTOM;
        attributes.windowAnimations = 0;
        attributes.dimAmount = 0f;
        if (Build.VERSION.SDK_INT >= 28) {
            attributes.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }
        window.setAttributes(attributes);
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false);
        } else {
            View decor = window.getDecorView();
            decor.setSystemUiVisibility(decor.getSystemUiVisibility()
                    | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        }
        if (!theme.night) {
            View decor = window.getDecorView();
            decor.setSystemUiVisibility(decor.getSystemUiVisibility()
                    | View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                    | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
            if (Build.VERSION.SDK_INT >= 30 && window.getInsetsController() != null) {
                int bits = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                        | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                window.getInsetsController().setSystemBarsAppearance(bits, bits);
            }
        }
    }

    private static NovelExportSheet current(Activity activity) {
        WeakReference<NovelExportSheet> reference = LIVE.get(activity);
        return reference == null ? null : reference.get();
    }
}
