package com.trustframe.app;

import android.app.Activity;
import android.content.ContentValues;
import android.content.Intent;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.pdf.PdfDocument;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.chaquo.python.PyObject;
import com.chaquo.python.Python;
import com.chaquo.python.android.AndroidPlatform;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The phone shell. It lays out what the engine reports and nothing else: no rule, weight or
 * score is decided here. Colours, spacing and type come from {@link Ui}, which mirrors the
 * desktop stylesheet so both editions read as one product.
 */
public class MainActivity extends Activity {

    private static final String TAG = "TrustFrame";
    private static final int PICK_IMAGE = 42;
    private static final int PICK_IMAGES = 43;
    private static final int SAVE_COPY = 44;
    private static final int PICK_COMPARE = 45;
    private static final int PICK_LAB = 46;

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());

    private Ui uiKit;
    private boolean rtl;
    private TextView status;
    private TextView engineVersionLine;
    private TextView drawerEngineLine;
    private LinearLayout analyzeScreen;
    private LinearLayout sanitizeScreen;
    private LinearLayout labScreen;
    private LinearLayout settingsScreen;
    private LinearLayout aboutScreen;
    private LinearLayout reportBody;
    private JSONObject lastReport;
    private JSONArray lastBatch;
    private JSONArray lastCompare;
    private LinearLayout labBody;
    private File labSource;
    private JSONObject lastLabBefore;
    private JSONObject lastLabAfter;
    private String lastLabMode;
    private boolean autoExport;
    private LinearLayout batchResults;
    private LinearLayout rebuildBody;
    private JSONObject lastRebuild;
    private LinearLayout fileList;
    private LinearLayout modeList;
    private View scrim;
    private LinearLayout drawer;
    private String activeTab = "analyze";
    private File currentFile;
    private File pendingSave;
    private String pendingSanitize;
    private String selectedMode = "strip_metadata";
    private final List<File> sanitizeInputs = new ArrayList<>();
    private final String[] modeIds = {"strip_metadata", "reencode", "roundtrip", "reset"};
    private final String[] modeTitles = {"Strip metadata", "Re-encode", "Roundtrip", "Reset (all)"};
    private final String[] modeDetail = {
            "Drops EXIF, XMP, C2PA and PNG text. Pixels unchanged.",
            "One JPEG generation at quality 92, 4:2:0.",
            "Downscale to 50% and back. Changes the pixels.",
            "Roundtrip, then strip, then re-encode."};

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        uiKit = new Ui(this);
        rtl = getResources().getConfiguration().getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
        getWindow().setStatusBarColor(Ui.PANEL);
        getWindow().setNavigationBarColor(Ui.PANEL);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        buildUi();

        if (!Python.isStarted()) {
            Python.start(new AndroidPlatform(this));
        }
        worker.execute(() -> {
            try {
                String version = Python.getInstance().getModule("runner").callAttr("version").toString();
                ui.post(() -> {
                    setStatus("Engine " + version + " ready. Everything runs on this device.");
                    if (drawerEngineLine != null) {
                        drawerEngineLine.setText("TrustFrame " + appVersionName() + "  ·  engine " + version);
                    }
                    if (engineVersionLine != null) {
                        engineVersionLine.setText("Version: " + version);
                    }
                });
            } catch (Throwable error) {
                ui.post(() -> setStatus("The engine did not start: " + error));
            }
        });

        Intent intent = getIntent();
        if (intent != null) {
            String tab = intent.getStringExtra("auto_tab");
            if (tab != null) {
                selectTab(tab);
            }
            String sanitize = intent.getStringExtra("auto_sanitize");
            if (sanitize != null && sanitize.length() > 0) {
                selectedMode = sanitize;
                pendingSanitize = sanitize;
            }
            if (intent.getBooleanExtra("auto_drawer", false)) {
                ui.postDelayed(this::openDrawer, 700);
            }
            if (intent.getBooleanExtra("auto_export", false)) {
                autoExport = true;
            }
            String batchPaths = intent.getStringExtra("auto_batch_paths");
            if (batchPaths != null && batchPaths.length() > 0) {
                List<File> files = new ArrayList<>();
                for (String part : batchPaths.split("[,;]")) {
                    if (part.trim().length() == 0) {
                        continue;
                    }
                    File file = new File(part.trim());
                    if (!file.isAbsolute()) {
                        file = new File(getCacheDir(), part.trim());
                    }
                    if (file.exists()) {
                        files.add(file);
                    }
                }
                if (files.size() > 1) {
                    runBatch(files);
                }
            }
            if (intent.getBooleanExtra("auto_rebuild", false)) {
                ui.postDelayed(() -> {
                    selectTab("sanitize");
                    refreshNavRows();
                    runRebuild();
                }, 800);
            }
            String labMode = intent.getStringExtra("auto_lab_mode");
            if (labMode != null && labMode.length() > 0) {
                ui.postDelayed(() -> {
                    selectTab("lab");
                    refreshNavRows();
                    runLab(labMode);
                }, 800);
            }
            String comparePaths = intent.getStringExtra("auto_compare_paths");
            if (comparePaths != null && comparePaths.length() > 0) {
                List<File> files = new ArrayList<>();
                for (String part : comparePaths.split("[,;]")) {
                    if (part.trim().length() == 0) {
                        continue;
                    }
                    File file = new File(part.trim());
                    if (!file.isAbsolute()) {
                        file = new File(getCacheDir(), part.trim());
                    }
                    if (file.exists()) {
                        files.add(file);
                    }
                }
                if (files.size() == 2) {
                    runCompare(files);
                }
            }
            if (intent.getBooleanExtra("auto_sample", false)) {
                analyzeSample();
            }
        }
    }

    @Override
    public void onBackPressed() {
        if (scrim != null && scrim.getVisibility() == View.VISIBLE) {
            closeDrawer();
            return;
        }
        super.onBackPressed();
    }

    // ---------------------------------------------------------------- shell

    private void buildUi() {
        FrameLayout frame = new FrameLayout(this);
        frame.setBackgroundColor(Ui.BG);

        LinearLayout column = uiKit.vertical();
        column.setBackgroundColor(Ui.BG);

        LinearLayout appBar = uiKit.horizontal();
        appBar.setBackgroundColor(Ui.PANEL);
        appBar.setPadding(uiKit.dp(Ui.S2), uiKit.dp(Ui.S2), uiKit.dp(Ui.S4), uiKit.dp(Ui.S2));

        ImageView menu = uiKit.icon(R.drawable.ic_menu, Ui.INK, 24);
        menu.setPadding(uiKit.dp(Ui.S2), uiKit.dp(Ui.S2), uiKit.dp(Ui.S2), uiKit.dp(Ui.S2));
        menu.setOnClickListener(v -> openDrawer());
        appBar.addView(menu);

        TextView title = uiKit.text("TrustFrame", Ui.TITLE, Ui.INK, true);
        title.setPadding(uiKit.dp(Ui.S2), 0, 0, 0);
        appBar.addView(title);
        column.addView(appBar);

        View barLine = new View(this);
        barLine.setBackgroundColor(Ui.LINE);
        column.addView(barLine, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, uiKit.dp(1))));

        status = uiKit.text("Starting the engine…", Ui.SECONDARY, Ui.MUTED, false);
        status.setPadding(uiKit.dp(Ui.S4), uiKit.dp(Ui.S3), uiKit.dp(Ui.S4), uiKit.dp(Ui.S1));
        column.addView(status);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout content = uiKit.vertical();
        content.setPadding(uiKit.dp(Ui.S4), uiKit.dp(Ui.S1), uiKit.dp(Ui.S4), uiKit.dp(Ui.S8));

        analyzeScreen = buildAnalyzeScreen();
        sanitizeScreen = buildSanitizeScreen();
        labScreen = buildLabScreen();
        settingsScreen = buildSettingsScreen();
        aboutScreen = buildAboutScreen();
        content.addView(analyzeScreen);
        content.addView(sanitizeScreen);
        content.addView(labScreen);
        content.addView(settingsScreen);
        content.addView(aboutScreen);
        scroll.addView(content);
        column.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        frame.addView(column, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        scrim = new View(this);
        scrim.setBackgroundColor(Ui.SCRIM);
        scrim.setVisibility(View.GONE);
        scrim.setOnClickListener(v -> closeDrawer());
        frame.addView(scrim, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        drawer = buildDrawer();
        drawer.setElevation(uiKit.dp(8));
        drawer.setTranslationX(rtl ? uiKit.dp(300) : -uiKit.dp(300));
        FrameLayout.LayoutParams drawerParams = new FrameLayout.LayoutParams(uiKit.dp(300),
                ViewGroup.LayoutParams.MATCH_PARENT);
        drawerParams.gravity = Gravity.START;
        frame.addView(drawer, drawerParams);

        setContentView(frame);
        getWindow().getDecorView().setLayoutDirection(
                rtl ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        selectTab("analyze");
    }

    private void setStatus(String text) {
        status.setText(text);
    }

    private void openDrawer() {
        scrim.setVisibility(View.VISIBLE);
        drawer.animate().translationX(0).setDuration(180).start();
    }

    private void closeDrawer() {
        drawer.animate().translationX(rtl ? uiKit.dp(300) : -uiKit.dp(300)).setDuration(160).start();
        scrim.setVisibility(View.GONE);
    }

    private void selectTab(String tab) {
        activeTab = tab;
        analyzeScreen.setVisibility("analyze".equals(tab) ? View.VISIBLE : View.GONE);
        sanitizeScreen.setVisibility("sanitize".equals(tab) ? View.VISIBLE : View.GONE);
        labScreen.setVisibility("lab".equals(tab) ? View.VISIBLE : View.GONE);
        settingsScreen.setVisibility("settings".equals(tab) ? View.VISIBLE : View.GONE);
        aboutScreen.setVisibility("about".equals(tab) ? View.VISIBLE : View.GONE);
        closeDrawer();
    }

    // ---------------------------------------------------------------- drawer

    private LinearLayout buildDrawer() {
        LinearLayout panel = uiKit.vertical();
        panel.setBackgroundColor(Ui.PANEL);

        LinearLayout header = uiKit.vertical();
        header.setPadding(uiKit.dp(Ui.S6), uiKit.dp(Ui.S6), uiKit.dp(Ui.S4), uiKit.dp(Ui.S4));
        TextView title = uiKit.text("TrustFrame", Ui.TITLE, Ui.INK, true);
        title.setGravity(Gravity.START);
        header.addView(title);
        TextView promise = uiKit.text("Image evidence report, entirely on this device.",
                Ui.SECONDARY, Ui.MUTED, false);
        promise.setGravity(Gravity.START);
        promise.setPadding(0, uiKit.dp(Ui.S1), 0, 0);
        header.addView(promise);
        panel.addView(header);
        panel.addView(uiKit.divider());

        panel.addView(navRow("Analyze an image", R.drawable.ic_analyze, "analyze"));
        panel.addView(navRow("Sanitize images", R.drawable.ic_sanitize, "sanitize"));
        panel.addView(navRow("Detector Lab", R.drawable.ic_lab, "lab"));

        View spacer = new View(this);
        panel.addView(spacer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // The drawer used to end in an empty band. Say what this build actually is instead.
        LinearLayout band = uiKit.vertical();
        band.setPadding(uiKit.dp(Ui.S6), 0, uiKit.dp(Ui.S4), uiKit.dp(Ui.S6));
        drawerEngineLine = uiKit.text("TrustFrame " + appVersionName() + "  ·  engine starting",
                Ui.CAPTION, Ui.MUTED, false);
        drawerEngineLine.setGravity(Gravity.START);
        band.addView(drawerEngineLine);
        panel.addView(band);
        panel.addView(uiKit.divider());

        panel.addView(uiKit.divider());
        panel.addView(navRow("Settings", R.drawable.ic_settings, "settings"));
        panel.addView(navRow("About", R.drawable.ic_about, "about"));

        TextView foot = uiKit.text("No account. No upload. Nothing leaves the phone.",
                Ui.CAPTION, Ui.MUTED, false);
        foot.setGravity(Gravity.START);
        foot.setPaddingRelative(uiKit.dp(Ui.S6), uiKit.dp(Ui.S2), uiKit.dp(Ui.S4), uiKit.dp(Ui.S6));
        panel.addView(foot);
        return panel;
    }

    private LinearLayout navRow(String label, int iconId, String tab) {
        LinearLayout row = uiKit.horizontal();
        row.setMinimumHeight(uiKit.dp(Ui.ROW));
        row.setPadding(uiKit.dp(Ui.S4), 0, uiKit.dp(Ui.S4), 0);
        row.setBackgroundColor(tab.equals(activeTab) ? Ui.SELECTED : Ui.PANEL);

        ImageView icon = uiKit.icon(iconId, tab.equals(activeTab) ? Ui.NAVY : Ui.INK2, 20);
        row.addView(icon);

        TextView text = uiKit.text(label, Ui.BODY, tab.equals(activeTab) ? Ui.NAVY : Ui.INK2,
                tab.equals(activeTab));
        text.setGravity(Gravity.START);
        text.setPaddingRelative(uiKit.dp(Ui.S3), 0, 0, 0);
        row.addView(text, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        View slack = new View(this);
        row.addView(slack, new LinearLayout.LayoutParams(0, 1, 1f));

        View accent = new View(this);
        accent.setBackgroundColor(Ui.NAVY);
        accent.setVisibility(tab.equals(activeTab) ? View.VISIBLE : View.INVISIBLE);
        LinearLayout.LayoutParams accentParams = new LinearLayout.LayoutParams(
                uiKit.dp(3), uiKit.dp(Ui.ROW));
        row.addView(accent, 0, accentParams);

        row.setOnClickListener(v -> {
            selectTab(tab);
            refreshNavRows();
        });
        row.setTag(tab);
        return row;
    }

    private void refreshNavRows() {
        for (int i = 0; i < drawer.getChildCount(); i++) {
            View child = drawer.getChildAt(i);
            if (!(child instanceof LinearLayout) || child.getTag() == null) {
                continue;
            }
            LinearLayout row = (LinearLayout) child;
            String tab = String.valueOf(row.getTag());
            boolean selected = tab.equals(activeTab);
            row.setBackgroundColor(selected ? Ui.SELECTED : Ui.PANEL);
            for (int c = 0; c < row.getChildCount(); c++) {
                View part = row.getChildAt(c);
                if (part instanceof ImageView) {
                    ((ImageView) part).setColorFilter(selected ? Ui.NAVY : Ui.INK2);
                } else if (part instanceof TextView) {
                    ((TextView) part).setTextColor(selected ? Ui.NAVY : Ui.INK2);
                    ((TextView) part).setTypeface(selected ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
                } else {
                    part.setVisibility(selected ? View.VISIBLE : View.INVISIBLE);
                }
            }
        }
    }

    // ---------------------------------------------------------------- analyze

    private LinearLayout buildAnalyzeScreen() {
        LinearLayout screen = uiKit.vertical();

        LinearLayout actions = uiKit.horizontal();
        TextView pick = uiKit.button("Pick images", false);
        pick.setOnClickListener(v -> {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("image/*");
            intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
            startActivityForResult(intent, PICK_IMAGE);
        });
        actions.addView(pick, uiKit.weight(1f));

        TextView sample = uiKit.button("Use sample", true);
        LinearLayout.LayoutParams sampleParams = uiKit.weight(1f);
        sampleParams.setMargins(uiKit.dp(Ui.S2), 0, 0, 0);
        sample.setOnClickListener(v -> analyzeSample());
        actions.addView(sample, sampleParams);
        screen.addView(actions);

        TextView compare = uiKit.button("Compare two images", false);
        LinearLayout.LayoutParams compareParams = uiKit.fill();
        compareParams.setMargins(0, uiKit.dp(Ui.S2), 0, 0);
        compare.setOnClickListener(v -> {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("image/*");
            intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
            startActivityForResult(intent, PICK_COMPARE);
        });
        screen.addView(compare, compareParams);

        reportBody = uiKit.vertical();
        screen.addView(reportBody);
        return screen;
    }

    private void analyzeSample() {
        setStatus("Analysing the sample…");
        worker.execute(() -> {
            try {
                File out = new File(getCacheDir(), "sample-photo.jpg");
                try (InputStream in = getAssets().open("sample-photo.jpg");
                     OutputStream os = new FileOutputStream(out)) {
                    byte[] buffer = new byte[8192];
                    int read;
                    while ((read = in.read(buffer)) > 0) {
                        os.write(buffer, 0, read);
                    }
                }
                runReport(out);
            } catch (Throwable error) {
                ui.post(() -> setStatus("Could not run the sample: " + error));
            }
        });
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null) {
            return;
        }
        if (requestCode == PICK_IMAGES) {
            takePickedImages(data);
            return;
        }
        if (requestCode == SAVE_COPY) {
            writeCopyTo(data.getData());
            return;
        }
        if (requestCode == PICK_LAB) {
            if (data.getData() == null) {
                return;
            }
            final Uri uri = data.getData();
            setStatus("Reading the file…");
            worker.execute(() -> {
                try {
                    File file = copyToCache(uri);
                    ui.post(() -> {
                        labSource = file;
                        setStatus("Ready: " + file.getName() + ". Pick a transform below.");
                    });
                } catch (Throwable error) {
                    ui.post(() -> setStatus("Could not read that file: " + error));
                }
            });
            return;
        }
        if (requestCode == PICK_COMPARE) {
            List<Uri> pair = new ArrayList<>();
            if (data.getClipData() != null) {
                for (int i = 0; i < data.getClipData().getItemCount() && pair.size() < 2; i++) {
                    pair.add(data.getClipData().getItemAt(i).getUri());
                }
            } else if (data.getData() != null) {
                pair.add(data.getData());
            }
            if (pair.size() < 2) {
                setStatus("Pick exactly two images to compare.");
                return;
            }
            final List<Uri> uris = pair;
            setStatus("Reading both files…");
            worker.execute(() -> {
                try {
                    List<File> files = new ArrayList<>();
                    for (Uri uri : uris) {
                        files.add(copyToCache(uri));
                    }
                    runCompare(files);
                } catch (Throwable error) {
                    ui.post(() -> setStatus("Could not read those files: " + error));
                }
            });
            return;
        }
        if (requestCode != PICK_IMAGE) {
            return;
        }
        List<Uri> picked = new ArrayList<>();
        if (data.getClipData() != null) {
            for (int i = 0; i < data.getClipData().getItemCount() && picked.size() < 12; i++) {
                picked.add(data.getClipData().getItemAt(i).getUri());
            }
        } else if (data.getData() != null) {
            picked.add(data.getData());
        }
        if (picked.isEmpty()) {
            return;
        }
        final List<Uri> uris = picked;
        setStatus(uris.size() == 1 ? "Reading the file…" : "Reading " + uris.size() + " files…");
        worker.execute(() -> {
            try {
                List<File> files = new ArrayList<>();
                for (Uri uri : uris) {
                    files.add(copyToCache(uri));
                }
                if (files.size() == 1) {
                    runReport(files.get(0));
                } else {
                    runBatch(files);
                }
            } catch (Throwable error) {
                ui.post(() -> setStatus("Could not read those files: " + error));
            }
        });
    }

    private void runBatch(List<File> files) {
        setStatus("Analysing " + files.size() + " images…");
        worker.execute(() -> {
            JSONArray reports = new JSONArray();
            int done = 0;
            for (File file : files) {
                try {
                    File artifacts = new File(getCacheDir(), "artifacts");
                    if (!artifacts.exists() && !artifacts.mkdirs()) {
                        throw new IllegalStateException("could not create " + artifacts);
                    }
                    PyObject runner = Python.getInstance().getModule("runner");
                    String json = runner.callAttr("analyze_json", file.getAbsolutePath(),
                            artifacts.getAbsolutePath()).toString();
                    reports.put(new JSONObject(json));
                    done++;
                    final int soFar = done;
                    ui.post(() -> setStatus("Analysed " + soFar + " of " + files.size() + "…"));
                } catch (Throwable error) {
                    Log.i(TAG, "BATCH_ITEM_FAILED " + file.getName() + " " + error);
                }
            }
            Log.i(TAG, "BATCH_READY count=" + reports.length() + " of=" + files.size());
            final JSONArray result = reports;
            ui.post(() -> {
                if (result.length() == 0) {
                    setStatus("None of those images could be analysed.");
                    return;
                }
                lastBatch = result;
                renderBatch(result);
                if (autoExport) {
                    exportBatchPdf(false);
                }
            });
        });
    }

    private void renderBatch(JSONArray reports) {
        reportBody.removeAllViews();

        LinearLayout head = uiKit.card();
        head.addView(uiKit.sectionTitle("Batch of " + reports.length() + " images"));
        TextView note = uiKit.text(
                "Each image is analysed on its own. The PDF holds a summary and one section per image.",
                Ui.SECONDARY, Ui.INK2, false);
        note.setPadding(0, uiKit.dp(Ui.S1), 0, 0);
        head.addView(note);
        reportBody.addView(head);

        for (int i = 0; i < reports.length(); i++) {
            try {
                reportBody.addView(batchCard(reports.getJSONObject(i)));
            } catch (Throwable error) {
                Log.i(TAG, "BATCH_CARD_FAILED " + error);
            }
        }

        LinearLayout take = uiKit.card();
        take.addView(uiKit.sectionTitle("Take the batch with you"));
        TextView takeNote = uiKit.text(
                "One PDF with every image in this batch. Written on this device. Nothing is uploaded.",
                Ui.SECONDARY, Ui.INK2, false);
        takeNote.setPadding(0, uiKit.dp(Ui.S1), 0, 0);
        take.addView(takeNote);
        LinearLayout buttons = uiKit.horizontal();
        buttons.setPadding(0, uiKit.dp(Ui.S3), 0, 0);
        TextView save = uiKit.button("Save PDF", false);
        save.setOnClickListener(v -> exportBatchPdf(false));
        buttons.addView(save, uiKit.weight(1f));
        TextView share = uiKit.button("Share PDF", true);
        LinearLayout.LayoutParams shareParams = uiKit.weight(1f);
        shareParams.setMargins(uiKit.dp(Ui.S2), 0, 0, 0);
        share.setOnClickListener(v -> exportBatchPdf(true));
        buttons.addView(share, shareParams);
        take.addView(buttons);
        reportBody.addView(take);

        setStatus("Batch ready: " + reports.length() + " images. Nothing left this device.");
    }

    private LinearLayout batchCard(JSONObject report) throws Exception {
        JSONObject fileInfo = report.optJSONObject("file");
        JSONObject head = report.getJSONObject("headline");
        JSONObject verdict = report.getJSONObject("verdict");
        JSONObject decay = report.optJSONObject("decay");

        LinearLayout card = uiKit.card();
        card.addView(uiKit.text(fileInfo != null ? fileInfo.optString("name") : "image",
                Ui.BODY, Ui.INK, true));

        String label = verdict.optString("label");
        String lower = label.toLowerCase();
        TextView chip = lower.contains("no evidence")
                ? uiKit.chip(label, Ui.CHIP_GREEN_BG, Ui.CHIP_GREEN_LINE, Ui.GREEN)
                : lower.contains("conflicting")
                ? uiKit.chip(label, Ui.CHIP_GREY_BG, Ui.CHIP_GREY_LINE, Ui.INK2)
                : uiKit.chip(label, Ui.CHIP_RED_BG, Ui.CHIP_RED_LINE, Ui.RED);
        LinearLayout chipRow = uiKit.horizontal();
        chipRow.setPadding(0, uiKit.dp(Ui.S2), 0, 0);
        chipRow.addView(chip);
        card.addView(chipRow);

        TextView numbers = uiKit.text("AI-generated " + head.optInt("generated_pct") + "%   ·   Authentic "
                + head.optInt("authentic_pct") + "%   ·   confidence " + verdict.optString("confidence"),
                Ui.SECONDARY, Ui.INK2, false);
        numbers.setPadding(0, uiKit.dp(Ui.S2), 0, 0);
        card.addView(numbers);
        if (decay != null) {
            TextView kept = uiKit.text("Evidence still intact: " + decay.optInt("remaining_pct") + "%",
                    Ui.CAPTION, Ui.MUTED, false);
            kept.setPadding(0, uiKit.dp(Ui.S1), 0, 0);
            card.addView(kept);
        }

        TextView open = uiKit.button("Open the full report", false);
        LinearLayout.LayoutParams openParams = uiKit.fill();
        openParams.setMargins(0, uiKit.dp(Ui.S3), 0, 0);
        open.setOnClickListener(v -> {
            lastReport = report;
            try {
                reportBody.removeAllViews();
                LinearLayout back = uiKit.card();
                TextView backButton = uiKit.button("Back to the batch", false);
                backButton.setOnClickListener(b -> renderBatch(lastBatch));
                back.addView(backButton);
                reportBody.addView(back);
                renderReport(report);
            } catch (Throwable error) {
                setStatus("That report could not be drawn: " + error);
            }
        });
        card.addView(open, openParams);
        return card;
    }

    private void runCompare(List<File> files) {
        setStatus("Analysing both images…");
        worker.execute(() -> {
            JSONArray reports = new JSONArray();
            for (File file : files) {
                try {
                    File artifacts = new File(getCacheDir(), "artifacts");
                    if (!artifacts.exists() && !artifacts.mkdirs()) {
                        throw new IllegalStateException("could not create " + artifacts);
                    }
                    PyObject runner = Python.getInstance().getModule("runner");
                    String json = runner.callAttr("analyze_json", file.getAbsolutePath(),
                            artifacts.getAbsolutePath()).toString();
                    reports.put(new JSONObject(json));
                } catch (Throwable error) {
                    Log.i(TAG, "COMPARE_ITEM_FAILED " + file.getName() + " " + error);
                }
            }
            Log.i(TAG, "COMPARE_READY count=" + reports.length() + " of=" + files.size());
            final JSONArray result = reports;
            ui.post(() -> {
                if (result.length() < 2) {
                    setStatus("Both images have to analyse before they can be compared.");
                    return;
                }
                lastCompare = result;
                renderCompare(result);
                if (autoExport) {
                    exportComparePdf(false);
                }
            });
        });
    }

    private String compareSentence(JSONArray pair) {
        try {
            JSONObject first = pair.getJSONObject(0);
            JSONObject second = pair.getJSONObject(1);
            String firstName = first.optJSONObject("file") != null
                    ? first.optJSONObject("file").optString("name") : "the first image";
            String secondName = second.optJSONObject("file") != null
                    ? second.optJSONObject("file").optString("name") : "the second image";
            int firstPct = first.getJSONObject("headline").optInt("generated_pct");
            int secondPct = second.getJSONObject("headline").optInt("generated_pct");
            String firstLabel = first.getJSONObject("verdict").optString("label");
            String secondLabel = second.getJSONObject("verdict").optString("label");
            boolean firstStrong = firstLabel.toLowerCase().contains("strong evidence");
            boolean secondStrong = secondLabel.toLowerCase().contains("strong evidence");

            if (firstStrong && !secondStrong) {
                return firstName + " shows strong evidence of generation; " + secondName
                        + " does not. The likelihood figures are " + firstPct + "% against "
                        + secondPct + "%, and that gap is the whole of the difference between them.";
            }
            if (secondStrong && !firstStrong) {
                return secondName + " shows strong evidence of generation; " + firstName
                        + " does not. The likelihood figures are " + secondPct + "% against "
                        + firstPct + "%, and that gap is the whole of the difference between them.";
            }
            if (firstLabel.equalsIgnoreCase(secondLabel)) {
                String same = "Both verdicts are the same: " + firstLabel.toLowerCase() + ".";
                if (Math.abs(firstPct - secondPct) < 10) {
                    return same + " Their likelihood figures, " + firstPct + "% and " + secondPct
                            + "%, sit within 10 points, so this evidence does not separate them.";
                }
                return same + " Their likelihood figures differ, " + firstPct + "% against "
                        + secondPct + "%, but a difference in figures at the same verdict is not a separation either way.";
            }
            return "The two verdicts differ: " + firstName + " is \"" + firstLabel + "\" and "
                    + secondName + " is \"" + secondLabel + "\", with likelihood figures of "
                    + firstPct + "% and " + secondPct + "%.";
        } catch (Throwable error) {
            return "The two reports are shown one after the other.";
        }
    }

    private void renderCompare(JSONArray pair) {
        reportBody.removeAllViews();

        LinearLayout head = uiKit.card();
        head.addView(uiKit.sectionTitle("Two images, side by side"));
        TextView note = uiKit.text(compareSentence(pair), Ui.SECONDARY, Ui.INK2, false);
        note.setPadding(0, uiKit.dp(Ui.S1), 0, 0);
        head.addView(note);
        reportBody.addView(head);

        for (int i = 0; i < pair.length(); i++) {
            try {
                reportBody.addView(batchCard(pair.getJSONObject(i)));
            } catch (Throwable error) {
                Log.i(TAG, "COMPARE_CARD_FAILED " + error);
            }
        }

        LinearLayout take = uiKit.card();
        take.addView(uiKit.sectionTitle("Take the comparison with you"));
        TextView takeNote = uiKit.text(
                "One PDF with both images and the comparison. Written on this device. Nothing is uploaded.",
                Ui.SECONDARY, Ui.INK2, false);
        takeNote.setPadding(0, uiKit.dp(Ui.S1), 0, 0);
        take.addView(takeNote);
        LinearLayout buttons = uiKit.horizontal();
        buttons.setPadding(0, uiKit.dp(Ui.S3), 0, 0);
        TextView save = uiKit.button("Save PDF", false);
        save.setOnClickListener(v -> exportComparePdf(false));
        buttons.addView(save, uiKit.weight(1f));
        TextView share = uiKit.button("Share PDF", true);
        LinearLayout.LayoutParams shareParams = uiKit.weight(1f);
        shareParams.setMargins(uiKit.dp(Ui.S2), 0, 0, 0);
        share.setOnClickListener(v -> exportComparePdf(true));
        buttons.addView(share, shareParams);
        take.addView(buttons);
        reportBody.addView(take);

        setStatus("Comparison ready. Nothing left this device.");
    }

    private void exportComparePdf(boolean share) {
        if (lastCompare == null || lastCompare.length() < 2) {
            return;
        }
        try {
            File pdf = new File(getCacheDir(), "trustframe-comparison.pdf");
            writeComparePdf(lastCompare, pdf);
            Uri uri = publishPdf(pdf, "trustframe-comparison.pdf");
            Log.i(TAG, "PDF_READY compare bytes=" + pdf.length() + " shared=" + share + " uri=" + uri);
            if (share && uri != null) {
                Intent send = new Intent(Intent.ACTION_SEND);
                send.setType("application/pdf");
                send.putExtra(Intent.EXTRA_STREAM, uri);
                send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                startActivity(Intent.createChooser(send, "Share the comparison"));
            } else if (uri != null) {
                setStatus("Saved to Downloads/TrustFrame as trustframe-comparison.pdf.");
            } else {
                setStatus("Saved inside the app's own folder: " + pdf.getAbsolutePath());
            }
        } catch (Throwable error) {
            Log.i(TAG, "PDF_FAILED " + error);
            setStatus("The comparison PDF could not be written: " + error);
        }
    }

    private void writeComparePdf(JSONArray pair, File out) throws Exception {
        PdfWriter writer = new PdfWriter();
        writer.paragraph("TrustFrame comparison", writer.title, 24, 2);
        writer.paragraph("Written on this device by TrustFrame " + appVersionName()
                + ", engine " + engineVersionText() + ".", writer.small, 12, 2);
        writer.paragraph("Two images analysed separately, shown next to each other. Evidence, not a verdict.",
                writer.small, 12, 12);
        writer.paragraph(compareSentence(pair), writer.body, 12, 14);

        for (int i = 0; i < pair.length(); i++) {
            JSONObject item = pair.getJSONObject(i);
            JSONObject itemFile = item.optJSONObject("file");
            JSONObject itemHead = item.getJSONObject("headline");
            JSONObject itemVerdict = item.getJSONObject("verdict");
            writer.paragraph((i == 0 ? "A. " : "B. ")
                    + (itemFile != null ? itemFile.optString("name") : "image")
                    + "  —  " + itemVerdict.optString("label")
                    + "  —  AI " + itemHead.optInt("generated_pct") + "% / Authentic "
                    + itemHead.optInt("authentic_pct") + "%  —  confidence "
                    + itemVerdict.optString("confidence"), writer.body, 12, 3);
        }

        for (int i = 0; i < pair.length(); i++) {
            writer.newPage();
            writeReportSection(writer, pair.getJSONObject(i), true);
        }
        writer.finish(out);
    }

    private void runReport(File file) {
        currentFile = file;
        try {
            File artifacts = new File(getCacheDir(), "artifacts");
            if (!artifacts.exists() && !artifacts.mkdirs()) {
                throw new IllegalStateException("could not create " + artifacts);
            }
            long started = System.currentTimeMillis();
            PyObject runner = Python.getInstance().getModule("runner");
            String json = runner.callAttr("analyze_json", file.getAbsolutePath(),
                    artifacts.getAbsolutePath()).toString();
            long took = System.currentTimeMillis() - started;
            JSONObject report = null;
            try {
                report = new JSONObject(json);
            } catch (Throwable parseError) {
                Log.i(TAG, "JSON_FAILED " + parseError);
            }
            String plain = null;
            if (report == null) {
                plain = runner.callAttr("analyze_text", file.getAbsolutePath(),
                        artifacts.getAbsolutePath()).toString();
            }
            Log.i(TAG, "REPORT_READY took_ms=" + took + " bytes=" + json.length());
            final JSONObject parsed = report;
            final String plainText = plain;
            ui.post(() -> {
                try {
                    reportBody.removeAllViews();
                    if (parsed != null) {
                        lastReport = parsed;
                        renderReport(parsed);
                        if (autoExport) {
                            exportReportPdf(false);
                        }
                    } else {
                        LinearLayout card = uiKit.card();
                        TextView view = uiKit.text(plainText == null ? "No report text." : plainText,
                                Ui.CAPTION, Ui.INK2, false);
                        view.setTypeface(Typeface.MONOSPACE);
                        card.addView(view);
                        reportBody.addView(card);
                    }
                    setStatus("Report ready in " + (took / 1000.0) + " s. Nothing left this device.");
                    if (pendingSanitize != null) {
                        String mode = pendingSanitize;
                        pendingSanitize = null;
                        selectedMode = mode;
                        selectTab("sanitize");
                        refreshNavRows();
                        paintModeRows();
                        runSanitizeBatch();
                    }
                } catch (Throwable layoutError) {
                    Log.i(TAG, "LAYOUT_FAILED " + layoutError);
                    setStatus("The report came back but could not be drawn: " + layoutError);
                }
            });
        } catch (Throwable error) {
            Log.i(TAG, "REPORT_FAILED " + error);
            ui.post(() -> setStatus("The analysis failed: " + error));
        }
    }

    private File copyToCache(Uri uri) throws Exception {
        File out = new File(getCacheDir(), "picked-" + System.currentTimeMillis() + ".img");
        try (InputStream in = getContentResolver().openInputStream(uri);
             OutputStream os = new FileOutputStream(out)) {
            if (in == null) {
                throw new IllegalStateException("no stream for " + uri);
            }
            byte[] buffer = new byte[65536];
            int read;
            while ((read = in.read(buffer)) > 0) {
                os.write(buffer, 0, read);
            }
        }
        return out;
    }

    private void renderReport(JSONObject report) throws Exception {
        JSONObject fileInfo = report.optJSONObject("file");
        JSONObject head = report.getJSONObject("headline");
        JSONObject verdict = report.getJSONObject("verdict");
        JSONObject decay = report.optJSONObject("decay");

        LinearLayout headline = uiKit.card();
        headline.setPadding(uiKit.dp(Ui.S4), uiKit.dp(Ui.S4), uiKit.dp(Ui.S4), uiKit.dp(Ui.S4));

        headline.addView(uiKit.text(fileInfo != null ? fileInfo.optString("name") : "image",
                Ui.TITLE, Ui.INK, true));
        String meta = fileInfo != null
                ? fileInfo.optInt("width") + " x " + fileInfo.optInt("height") + "  " + fileInfo.optString("format")
                : "";
        TextView metaView = uiKit.text(meta, Ui.SECONDARY, Ui.MUTED, false);
        metaView.setPadding(0, uiKit.dp(Ui.S1), 0, 0);
        headline.addView(metaView);

        LinearLayout scores = uiKit.horizontal();
        scores.setPadding(0, uiKit.dp(Ui.S4), 0, 0);

        LinearLayout generated = uiKit.vertical();
        generated.addView(uiKit.caption("AI-generated"));
        generated.addView(uiKit.text(head.optInt("generated_pct") + "%", Ui.NUMERAL, Ui.RED, true));
        scores.addView(generated, uiKit.weight(1f));

        LinearLayout authentic = uiKit.vertical();
        authentic.setGravity(Gravity.END);
        TextView authCap = uiKit.caption("Authentic");
        authCap.setGravity(Gravity.END);
        authentic.addView(authCap);
        TextView authNum = uiKit.text(head.optInt("authentic_pct") + "%", Ui.NUMERAL, Ui.GREEN, true);
        authNum.setGravity(Gravity.END);
        authentic.addView(authNum);
        scores.addView(authentic, uiKit.weight(1f));
        headline.addView(scores);

        LinearLayout bar = uiKit.horizontal();
        bar.setPadding(0, uiKit.dp(Ui.S2), 0, uiKit.dp(Ui.S3));
        View genBar = new View(this);
        genBar.setBackgroundColor(Ui.RED);
        bar.addView(genBar, new LinearLayout.LayoutParams(0, uiKit.dp(12),
                Math.max(1, head.optInt("generated_pct"))));
        View authBar = new View(this);
        authBar.setBackgroundColor(Ui.GREEN);
        bar.addView(authBar, new LinearLayout.LayoutParams(0, uiKit.dp(12),
                Math.max(1, head.optInt("authentic_pct"))));
        headline.addView(bar);

        String label = verdict.optString("label");
        String lower = label.toLowerCase();
        TextView chip;
        if (lower.contains("no evidence")) {
            chip = uiKit.chip(label, Ui.CHIP_GREEN_BG, Ui.CHIP_GREEN_LINE, Ui.GREEN);
        } else if (lower.contains("conflicting")) {
            chip = uiKit.chip(label, Ui.CHIP_GREY_BG, Ui.CHIP_GREY_LINE, Ui.INK2);
        } else {
            chip = uiKit.chip(label, Ui.CHIP_RED_BG, Ui.CHIP_RED_LINE, Ui.RED);
        }
        LinearLayout chipRow = uiKit.horizontal();
        chipRow.addView(chip);
        headline.addView(chipRow);

        TextView sentence = uiKit.text(head.optString("sentence"), Ui.BODY, Ui.INK2, false);
        sentence.setPadding(0, uiKit.dp(Ui.S3), 0, 0);
        headline.addView(sentence);

        LinearLayout confRow = uiKit.horizontal();
        confRow.setPadding(0, uiKit.dp(Ui.S2), 0, 0);
        TextView confCap = uiKit.caption("Confidence");
        confRow.addView(confCap);
        TextView confValue = uiKit.text(verdict.optString("confidence").toUpperCase(), Ui.CAPTION,
                "high".equalsIgnoreCase(verdict.optString("confidence")) ? Ui.GREEN : Ui.AMBER, true);
        confValue.setPadding(uiKit.dp(Ui.S2), 0, 0, 0);
        confRow.addView(confValue);
        headline.addView(confRow);

        if (decay != null) {
            headline.addView(uiKit.divider());
            LinearLayout decayTop = uiKit.horizontal();
            TextView decayNum = uiKit.text(decay.optInt("remaining_pct") + "%", 22, Ui.NAVY, true);
            decayTop.addView(decayNum);
            TextView decayLabel = uiKit.text("evidence still intact", Ui.SECONDARY, Ui.MUTED, false);
            decayLabel.setPadding(uiKit.dp(Ui.S2), 0, 0, 0);
            decayTop.addView(decayLabel);
            headline.addView(decayTop);

            LinearLayout decayBar = uiKit.horizontal();
            decayBar.setPadding(0, uiKit.dp(Ui.S1), 0, uiKit.dp(Ui.S2));
            View fill = new View(this);
            fill.setBackgroundColor(Ui.NAVY);
            decayBar.addView(fill, new LinearLayout.LayoutParams(0, uiKit.dp(6),
                    Math.max(1, decay.optInt("remaining_pct"))));
            View rest = new View(this);
            rest.setBackgroundColor(Color.parseColor("#ececf1"));
            decayBar.addView(rest, new LinearLayout.LayoutParams(0, uiKit.dp(6),
                    Math.max(1, 100 - decay.optInt("remaining_pct"))));
            headline.addView(decayBar);

            TextView decaySentence = uiKit.text(decay.optString("sentence"), Ui.SECONDARY, Ui.INK2, false);
            headline.addView(decaySentence);
        }
        reportBody.addView(headline);

        JSONArray layers = report.optJSONArray("layers");
        for (int i = 0; layers != null && i < layers.length(); i++) {
            reportBody.addView(layerCard(layers.getJSONObject(i)));
        }

        LinearLayout limits = uiKit.softCard();
        limits.addView(uiKit.sectionTitle("What this report cannot tell you"));
        JSONArray limitations = report.optJSONArray("limitations");
        for (int i = 0; limitations != null && i < limitations.length(); i++) {
            TextView item = uiKit.text(limitations.optString(i), Ui.SECONDARY, Ui.INK2, false);
            item.setPadding(0, uiKit.dp(Ui.S1), 0, 0);
            limits.addView(item);
        }
        TextView sha = uiKit.text("SHA-256 " + (fileInfo != null ? fileInfo.optString("sha256") : ""),
                Ui.CAPTION, Ui.MUTED, false);
        sha.setPadding(0, uiKit.dp(Ui.S3), 0, 0);
        limits.addView(sha);
        reportBody.addView(limits);

        LinearLayout take = uiKit.card();
        take.addView(uiKit.sectionTitle("Take the report with you"));
        TextView takeNote = uiKit.text(
                "A PDF of everything above, written on this device. Nothing is uploaded.",
                Ui.SECONDARY, Ui.INK2, false);
        takeNote.setPadding(0, uiKit.dp(Ui.S1), 0, 0);
        take.addView(takeNote);

        LinearLayout takeButtons = uiKit.horizontal();
        takeButtons.setPadding(0, uiKit.dp(Ui.S3), 0, 0);
        TextView savePdf = uiKit.button("Save PDF", false);
        savePdf.setOnClickListener(v -> exportReportPdf(false));
        takeButtons.addView(savePdf, uiKit.weight(1f));
        TextView sharePdf = uiKit.button("Share PDF", true);
        LinearLayout.LayoutParams shareParams = uiKit.weight(1f);
        shareParams.setMargins(uiKit.dp(Ui.S2), 0, 0, 0);
        sharePdf.setOnClickListener(v -> exportReportPdf(true));
        takeButtons.addView(sharePdf, shareParams);
        take.addView(takeButtons);
        reportBody.addView(take);
    }

    // ---------------------------------------------------------------- pdf report

    private void exportReportPdf(boolean share) {
        if (lastReport == null) {
            return;
        }
        try {
            File pdf = new File(getCacheDir(), "trustframe-report.pdf");
            writeReportPdf(lastReport, pdf);
            Uri uri = publishPdf(pdf, "trustframe-report.pdf");
            Log.i(TAG, "PDF_READY bytes=" + pdf.length() + " shared=" + share + " uri=" + uri);
            if (share && uri != null) {
                Intent send = new Intent(Intent.ACTION_SEND);
                send.setType("application/pdf");
                send.putExtra(Intent.EXTRA_STREAM, uri);
                send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                startActivity(Intent.createChooser(send, "Share the report"));
            } else if (uri != null) {
                setStatus("Saved to Downloads/TrustFrame as trustframe-report.pdf.");
            } else {
                setStatus("Saved inside the app's own folder: " + pdf.getAbsolutePath());
            }
        } catch (Throwable error) {
            Log.i(TAG, "PDF_FAILED " + error);
            setStatus("The PDF could not be written: " + error);
        }
    }

    private void exportBatchPdf(boolean share) {
        if (lastBatch == null || lastBatch.length() == 0) {
            return;
        }
        try {
            File pdf = new File(getCacheDir(), "trustframe-batch-report.pdf");
            writeBatchPdf(lastBatch, pdf);
            Uri uri = publishPdf(pdf, "trustframe-batch-report.pdf");
            Log.i(TAG, "PDF_READY batch bytes=" + pdf.length() + " shared=" + share + " uri=" + uri);
            if (share && uri != null) {
                Intent send = new Intent(Intent.ACTION_SEND);
                send.setType("application/pdf");
                send.putExtra(Intent.EXTRA_STREAM, uri);
                send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                startActivity(Intent.createChooser(send, "Share the batch report"));
            } else if (uri != null) {
                setStatus("Saved to Downloads/TrustFrame as trustframe-batch-report.pdf.");
            } else {
                setStatus("Saved inside the app's own folder: " + pdf.getAbsolutePath());
            }
        } catch (Throwable error) {
            Log.i(TAG, "PDF_FAILED " + error);
            setStatus("The batch PDF could not be written: " + error);
        }
    }

    private Uri publishPdf(File pdf, String name) throws Exception {
        if (Build.VERSION.SDK_INT < 29) {
            return null;
        }
        ContentValues values = new ContentValues();
        values.put(MediaStore.Downloads.DISPLAY_NAME, name);
        values.put(MediaStore.Downloads.MIME_TYPE, "application/pdf");
        values.put(MediaStore.Downloads.RELATIVE_PATH, "Download/TrustFrame");
        values.put(MediaStore.Downloads.IS_PENDING, 1);
        Uri uri = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
        if (uri == null) {
            return null;
        }
        InputStream in = new FileInputStream(pdf);
        OutputStream out = getContentResolver().openOutputStream(uri);
        byte[] buffer = new byte[8192];
        int read;
        while ((read = in.read(buffer)) > 0) {
            out.write(buffer, 0, read);
        }
        out.close();
        in.close();
        values.clear();
        values.put(MediaStore.Downloads.IS_PENDING, 0);
        getContentResolver().update(uri, values, null, null);
        return uri;
    }

    private void writeReportPdf(JSONObject report, File out) throws Exception {
        PdfWriter writer = new PdfWriter();
        writeReportSection(writer, report, true);
        writer.finish(out);
    }

    private void writeBatchPdf(JSONArray reports, File out) throws Exception {
        PdfWriter writer = new PdfWriter();
        writer.paragraph("TrustFrame batch report", writer.title, 24, 2);
        writer.paragraph("Written on this device by TrustFrame " + appVersionName()
                + ", engine " + engineVersionText() + ".", writer.small, 12, 2);
        writer.paragraph("Each image was analysed on its own. This is evidence, not a verdict.",
                writer.small, 12, 12);

        writer.paragraph("Summary", writer.bodyBold, 14, 3);
        for (int i = 0; i < reports.length(); i++) {
            JSONObject item = reports.getJSONObject(i);
            JSONObject itemFile = item.optJSONObject("file");
            JSONObject itemHead = item.getJSONObject("headline");
            JSONObject itemVerdict = item.getJSONObject("verdict");
            writer.paragraph((i + 1) + ". " + (itemFile != null ? itemFile.optString("name") : "image")
                    + "  —  " + itemVerdict.optString("label")
                    + "  —  AI " + itemHead.optInt("generated_pct") + "% / Authentic "
                    + itemHead.optInt("authentic_pct") + "%  —  confidence "
                    + itemVerdict.optString("confidence"), writer.small, 11, 2);
        }

        for (int i = 0; i < reports.length(); i++) {
            writer.newPage();
            writeReportSection(writer, reports.getJSONObject(i), true);
        }
        writer.finish(out);
    }

    private void writeReportSection(PdfWriter writer, JSONObject report, boolean withTitle) throws Exception {
        JSONObject fileInfo = report.optJSONObject("file");
        JSONObject head = report.getJSONObject("headline");
        JSONObject verdict = report.getJSONObject("verdict");
        JSONObject decay = report.optJSONObject("decay");

        if (withTitle) {
            writer.paragraph("TrustFrame evidence report", writer.title, 24, 2);
            writer.paragraph("Written on this device by TrustFrame " + appVersionName()
                    + ", engine " + engineVersionText() + ".", writer.small, 12, 2);
        }
        writer.paragraph("This is evidence, not a verdict. No layer here can prove an image is authentic.",
                writer.small, 12, 14);

        if (fileInfo != null) {
            writer.paragraph("File", writer.bodyBold, 15, 2);
            writer.paragraph(fileInfo.optString("name") + "   "
                    + fileInfo.optInt("width") + " x " + fileInfo.optInt("height") + "   "
                    + fileInfo.optString("format"), writer.body, 13, 2);
            writer.paragraph("SHA-256 " + fileInfo.optString("sha256"), writer.small, 11, 14);
        }

        writer.paragraph("Result", writer.bodyBold, 15, 2);
        writer.paragraph("AI-generated " + head.optInt("generated_pct") + "%   ·   Authentic "
                + head.optInt("authentic_pct") + "%", writer.body, 13, 3);
        writer.paragraph(verdict.optString("label") + "   (confidence: "
                + verdict.optString("confidence") + ")", writer.bodyBold, 13, 3);
        writer.paragraph(head.optString("sentence"), writer.body, 13, 10);
        if (decay != null) {
            writer.paragraph("Evidence still intact: " + decay.optInt("remaining_pct") + "%",
                    writer.bodyBold, 13, 2);
            writer.paragraph(decay.optString("sentence"), writer.small, 11, 12);
        }

        JSONArray layers = report.optJSONArray("layers");
        for (int i = 0; layers != null && i < layers.length(); i++) {
            JSONObject layer = layers.getJSONObject(i);
            int score = layer.has("score") && !layer.isNull("score") ? layer.optInt("score") : -1;
            writer.paragraph(layer.optString("name") + (score < 0 ? "   ·   not scored"
                    : "   ·   " + score + " / 100"), writer.bodyBold, 13, 2);
            if (layer.optString("summary").length() > 0) {
                writer.paragraph(layer.optString("summary"), writer.body, 12, 2);
            }
            JSONArray findings = layer.optJSONArray("findings");
            for (int f = 0; findings != null && f < findings.length(); f++) {
                JSONObject finding = findings.getJSONObject(f);
                String points = finding.optInt("points", 0) == 0 ? ""
                        : "  (" + (finding.optInt("points") > 0 ? "+" : "") + finding.optInt("points") + ")";
                writer.paragraph("· " + finding.optString("title") + points, writer.smallBold, 11, 1);
                if (finding.optString("detail").length() > 0) {
                    writer.paragraph("   " + finding.optString("detail"), writer.small, 11, 1);
                }
            }
            writer.space(8);
        }

        JSONArray limitations = report.optJSONArray("limitations");
        if (limitations != null && limitations.length() > 0) {
            writer.paragraph("What this report cannot tell you", writer.bodyBold, 14, 3);
            for (int i = 0; i < limitations.length(); i++) {
                writer.paragraph("· " + limitations.optString(i), writer.small, 11, 1);
            }
        }
    }

    private class PdfWriter {
        final PdfDocument document = new PdfDocument();
        final int pageWidth = 595;
        final int pageHeight = 842;
        final int margin = 48;
        final Paint title;
        final Paint body;
        final Paint bodyBold;
        final Paint small;
        final Paint smallBold;
        PdfDocument.Page page;
        Canvas canvas;
        float y;
        int pageNo;

        PdfWriter() {
            title = ink(18, true);
            body = ink(10, false);
            bodyBold = ink(10, true);
            small = ink(8.5f, false);
            smallBold = ink(8.5f, true);
            newPage();
        }

        Paint ink(float size, boolean bold) {
            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            paint.setTextSize(size);
            paint.setColor(Ui.INK);
            paint.setTypeface(Typeface.create("sans-serif", bold ? Typeface.BOLD : Typeface.NORMAL));
            return paint;
        }

        void newPage() {
            if (page != null) {
                document.finishPage(page);
            }
            page = document.startPage(new PdfDocument.PageInfo.Builder(pageWidth, pageHeight, ++pageNo).create());
            canvas = page.getCanvas();
            y = margin;
        }

        void space(float amount) {
            y += amount;
            if (y > pageHeight - margin) {
                newPage();
            }
        }

        void paragraph(String text, Paint paint, float leading, float gapAfter) {
            int usable = pageWidth - margin * 2;
            String[] words = text.split(" ");
            StringBuilder line = new StringBuilder();
            for (String word : words) {
                String candidate = line.length() == 0 ? word : line + " " + word;
                if (paint.measureText(candidate) > usable && line.length() > 0) {
                    draw(line.toString(), paint, leading);
                    line = new StringBuilder(word);
                } else {
                    line = new StringBuilder(candidate);
                }
            }
            if (line.length() > 0) {
                draw(line.toString(), paint, leading);
            }
            y += gapAfter;
        }

        void draw(String line, Paint paint, float leading) {
            if (y + leading > pageHeight - margin) {
                newPage();
            }
            canvas.drawText(line, margin, y, paint);
            y += leading;
        }

        void finish(File out) throws Exception {
            if (page != null) {
                document.finishPage(page);
                page = null;
            }
            FileOutputStream stream = new FileOutputStream(out);
            document.writeTo(stream);
            stream.close();
            document.close();
        }
    }

    private LinearLayout layerCard(JSONObject layer) throws Exception {
        LinearLayout card = uiKit.card();
        LinearLayout header = uiKit.horizontal();
        header.addView(uiKit.text(layer.optString("name"), Ui.BODY, Ui.INK, true), uiKit.weight(1f));

        int score = layer.has("score") && !layer.isNull("score") ? layer.optInt("score") : -1;
        TextView chip = score < 0
                ? uiKit.chip("Not scored", Ui.CHIP_GREY_BG, Ui.CHIP_GREY_LINE, Ui.MUTED)
                : uiKit.chip(score + " / 100", score >= 60 ? Ui.CHIP_RED_BG : Ui.CHIP_GREY_BG,
                        score >= 60 ? Ui.CHIP_RED_LINE : Ui.CHIP_GREY_LINE,
                        score >= 60 ? Ui.RED : Ui.INK2);
        header.addView(chip);
        card.addView(header);

        if (layer.optString("summary").length() > 0) {
            TextView summary = uiKit.text(layer.optString("summary"), Ui.SECONDARY, Ui.INK2, false);
            summary.setPadding(0, uiKit.dp(Ui.S2), 0, 0);
            card.addView(summary);
        }

        JSONArray findings = layer.optJSONArray("findings");
        for (int f = 0; findings != null && f < findings.length(); f++) {
            JSONObject finding = findings.getJSONObject(f);
            LinearLayout row = uiKit.horizontal();
            row.setGravity(Gravity.TOP);
            row.setPadding(0, uiKit.dp(Ui.S3), 0, 0);

            View border = new View(this);
            border.setBackgroundColor(finding.optInt("points", 0) != 0 ? Ui.AMBER : Ui.LINE);
            row.addView(border, new LinearLayout.LayoutParams(uiKit.dp(3),
                    ViewGroup.LayoutParams.MATCH_PARENT));

            LinearLayout body = uiKit.vertical();
            body.setPadding(uiKit.dp(Ui.S3), 0, 0, 0);
            String points = finding.optInt("points", 0) == 0 ? ""
                    : "  (" + (finding.optInt("points") > 0 ? "+" : "") + finding.optInt("points") + ")";
            body.addView(uiKit.text(finding.optString("title") + points, Ui.SECONDARY, Ui.INK, true));
            if (finding.optString("detail").length() > 0) {
                TextView detail = uiKit.text(finding.optString("detail"), Ui.SECONDARY, Ui.INK2, false);
                detail.setPadding(0, uiKit.dp(Ui.S1), 0, 0);
                body.addView(detail);
            }
            row.addView(body, uiKit.weight(1f));
            card.addView(row);
        }
        return card;
    }

    // ---------------------------------------------------------------- lab

    private LinearLayout buildLabScreen() {
        LinearLayout screen = uiKit.vertical();

        LinearLayout head = uiKit.card();
        head.addView(uiKit.sectionTitle("Detector Lab"));
        TextView intro = uiKit.text(
                "Take one image, apply a single transform, and see what happens to the evidence. "
                        + "The set of transforms is fixed: this measures what a transform does, it does not "
                        + "search for the version that hides best.",
                Ui.SECONDARY, Ui.INK2, false);
        intro.setPadding(0, uiKit.dp(Ui.S1), 0, 0);
        head.addView(intro);

        LinearLayout buttons = uiKit.horizontal();
        buttons.setPadding(0, uiKit.dp(Ui.S3), 0, 0);
        TextView pick = uiKit.button("Pick an image", false);
        pick.setOnClickListener(v -> {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("image/*");
            startActivityForResult(intent, PICK_LAB);
        });
        buttons.addView(pick, uiKit.weight(1f));
        TextView sample = uiKit.button("Use sample", true);
        LinearLayout.LayoutParams sampleParams = uiKit.weight(1f);
        sampleParams.setMargins(uiKit.dp(Ui.S2), 0, 0, 0);
        sample.setOnClickListener(v -> {
            try {
                labSource = sampleFile();
                setStatus("Sample ready. Pick a transform below.");
            } catch (Throwable error) {
                setStatus("Could not prepare the sample: " + error);
            }
        });
        buttons.addView(sample, sampleParams);
        head.addView(buttons);

        TextView chosen = uiKit.text("No image chosen yet. The sample is used if you pick a transform first.",
                Ui.CAPTION, Ui.MUTED, false);
        chosen.setPadding(0, uiKit.dp(Ui.S2), 0, 0);
        head.addView(chosen);
        screen.addView(head);

        LinearLayout transforms = uiKit.card();
        transforms.addView(uiKit.sectionTitle("Transform"));
        for (int i = 0; i < modeIds.length; i++) {
            final String mode = modeIds[i];
            LinearLayout row = uiKit.horizontal();
            row.setMinimumHeight(uiKit.dp(52));
            row.setPadding(0, uiKit.dp(Ui.S2), 0, uiKit.dp(Ui.S2));
            LinearLayout body = uiKit.vertical();
            body.addView(uiKit.text(modeTitles[i], Ui.BODY, Ui.INK, true));
            TextView detail = uiKit.text(modeDetail[i], Ui.CAPTION, Ui.MUTED, false);
            detail.setPadding(0, uiKit.dp(1), 0, 0);
            body.addView(detail);
            row.addView(body, uiKit.weight(1f));
            TextView run = uiKit.button("Measure", false);
            row.addView(run);
            run.setOnClickListener(v -> runLab(mode));
            row.setOnClickListener(v -> runLab(mode));
            transforms.addView(row);
            if (i < modeIds.length - 1) {
                transforms.addView(uiKit.divider());
            }
        }
        screen.addView(transforms);

        labBody = uiKit.vertical();
        screen.addView(labBody);
        return screen;
    }

    private void runLab(String mode) {
        File picked = labSource;
        if (picked == null) {
            try {
                picked = sampleFile();
            } catch (Throwable error) {
                setStatus("Could not prepare the sample: " + error);
                return;
            }
        }
        final File source = picked;
        labSource = source;
        lastLabMode = mode;
        setStatus("Measuring " + modeTitle(mode) + "…");
        worker.execute(() -> {
            try {
                File artifacts = new File(getCacheDir(), "artifacts");
                if (!artifacts.exists() && !artifacts.mkdirs()) {
                    throw new IllegalStateException("could not create " + artifacts);
                }
                PyObject runner = Python.getInstance().getModule("runner");
                JSONObject before = new JSONObject(runner.callAttr("analyze_json",
                        source.getAbsolutePath(), artifacts.getAbsolutePath()).toString());

                File outDir = new File(getCacheDir(), "lab");
                if (!outDir.exists() && !outDir.mkdirs()) {
                    throw new IllegalStateException("could not create " + outDir);
                }
                JSONObject sanitized = new JSONObject(runner.callAttr("sanitize_json",
                        source.getAbsolutePath(), outDir.getAbsolutePath(), mode).toString());
                File produced = new File(sanitized.optString("output"));
                if (!produced.exists()) {
                    throw new IllegalStateException("the transform produced no file");
                }
                JSONObject after = new JSONObject(runner.callAttr("analyze_json",
                        produced.getAbsolutePath(), artifacts.getAbsolutePath()).toString());

                Log.i(TAG, "LAB_READY mode=" + mode + " before_ai="
                        + before.getJSONObject("headline").optInt("generated_pct") + " after_ai="
                        + after.getJSONObject("headline").optInt("generated_pct"));
                final JSONObject beforeFinal = before;
                final JSONObject afterFinal = after;
                ui.post(() -> {
                    lastLabBefore = beforeFinal;
                    lastLabAfter = afterFinal;
                    renderLab(beforeFinal, afterFinal, mode);
                    if (autoExport) {
                        exportLabPdf(false);
                    }
                });
            } catch (Throwable error) {
                Log.i(TAG, "LAB_FAILED " + error);
                final String message = String.valueOf(error);
                ui.post(() -> setStatus("The Lab could not measure that: " + message));
            }
        });
    }

    private String modeTitle(String mode) {
        for (int i = 0; i < modeIds.length; i++) {
            if (modeIds[i].equals(mode)) {
                return modeTitles[i];
            }
        }
        return mode;
    }

    private void renderLab(JSONObject before, JSONObject after, String mode) {
        labBody.removeAllViews();
        try {
            JSONObject beforeHead = before.getJSONObject("headline");
            JSONObject afterHead = after.getJSONObject("headline");
            JSONObject beforeVerdict = before.getJSONObject("verdict");
            JSONObject afterVerdict = after.getJSONObject("verdict");
            JSONObject beforeDecay = before.optJSONObject("decay");
            JSONObject afterDecay = after.optJSONObject("decay");

            LinearLayout card = uiKit.card();
            card.addView(uiKit.sectionTitle("After " + modeTitle(mode).toLowerCase(Locale.US)));
            TextView note = uiKit.text(
                    "One fixed transform, measured twice. This is what it did to the evidence, not a way to hide anything.",
                    Ui.SECONDARY, Ui.INK2, false);
            note.setPadding(0, uiKit.dp(Ui.S1), 0, 0);
            card.addView(note);

            LinearLayout figures = uiKit.vertical();
            figures.setPadding(0, uiKit.dp(Ui.S3), 0, 0);
            figures.addView(labFigureRow("Before", beforeHead.optInt("generated_pct"),
                    beforeVerdict.optString("label"), Ui.INK2));
            figures.addView(labFigureRow("After", afterHead.optInt("generated_pct"),
                    afterVerdict.optString("label"), Ui.INK));
            card.addView(figures);

            int beforeKept = beforeDecay != null ? beforeDecay.optInt("remaining_pct") : -1;
            int afterKept = afterDecay != null ? afterDecay.optInt("remaining_pct") : -1;
            if (beforeKept >= 0 && afterKept >= 0) {
                TextView decayLine = uiKit.text("Evidence still intact: " + beforeKept + "% → " + afterKept + "%",
                        Ui.SECONDARY, Ui.INK2, false);
                decayLine.setPadding(0, uiKit.dp(Ui.S2), 0, 0);
                card.addView(decayLine);
            }
            labBody.addView(card);

            LinearLayout table = uiKit.card();
            table.addView(uiKit.sectionTitle("Layer by layer"));
            JSONArray beforeLayers = before.optJSONArray("layers");
            JSONArray afterLayers = after.optJSONArray("layers");
            for (int i = 0; beforeLayers != null && i < beforeLayers.length(); i++) {
                JSONObject layerBefore = beforeLayers.getJSONObject(i);
                JSONObject layerAfter = afterLayers != null && i < afterLayers.length()
                        ? afterLayers.getJSONObject(i) : null;
                int scoreBefore = layerBefore.has("score") && !layerBefore.isNull("score")
                        ? layerBefore.optInt("score") : -1;
                int scoreAfter = layerAfter != null && layerAfter.has("score") && !layerAfter.isNull("score")
                        ? layerAfter.optInt("score") : -1;

                LinearLayout row = uiKit.horizontal();
                row.setPadding(0, uiKit.dp(Ui.S2), 0, uiKit.dp(Ui.S2));
                TextView name = uiKit.text(layerBefore.optString("name"), Ui.SECONDARY, Ui.INK, false);
                row.addView(name, uiKit.weight(1f));
                String beforeText = scoreBefore < 0 ? "not scored" : scoreBefore + " / 100";
                String afterText = scoreAfter < 0 ? "not scored" : scoreAfter + " / 100";
                String delta = "";
                if (scoreBefore >= 0 && scoreAfter >= 0 && scoreAfter != scoreBefore) {
                    delta = "  (" + (scoreAfter > scoreBefore ? "+" : "") + (scoreAfter - scoreBefore) + ")";
                }
                TextView values = uiKit.text(beforeText + "  →  " + afterText + delta, Ui.CAPTION,
                        scoreBefore >= 0 && scoreAfter > scoreBefore ? Ui.RED : Ui.INK2, false);
                row.addView(values);
                table.addView(row);
                if (beforeLayers != null && i < beforeLayers.length() - 1) {
                    table.addView(uiKit.divider());
                }
            }
            labBody.addView(table);

            LinearLayout take = uiKit.card();
            take.addView(uiKit.sectionTitle("Take the measurement with you"));
            TextView takeNote = uiKit.text(
                    "A PDF with the before and after for every layer. Written on this device.",
                    Ui.SECONDARY, Ui.INK2, false);
            takeNote.setPadding(0, uiKit.dp(Ui.S1), 0, 0);
            take.addView(takeNote);
            LinearLayout takeButtons = uiKit.horizontal();
            takeButtons.setPadding(0, uiKit.dp(Ui.S3), 0, 0);
            TextView save = uiKit.button("Save PDF", false);
            save.setOnClickListener(v -> exportLabPdf(false));
            takeButtons.addView(save, uiKit.weight(1f));
            TextView share = uiKit.button("Share PDF", true);
            LinearLayout.LayoutParams shareParams = uiKit.weight(1f);
            shareParams.setMargins(uiKit.dp(Ui.S2), 0, 0, 0);
            share.setOnClickListener(v -> exportLabPdf(true));
            takeButtons.addView(share, shareParams);
            take.addView(takeButtons);
            labBody.addView(take);

            setStatus("Lab measured " + modeTitle(mode).toLowerCase(Locale.US) + ". Nothing left this device.");
        } catch (Throwable error) {
            Log.i(TAG, "LAB_LAYOUT_FAILED " + error);
            setStatus("The Lab result could not be drawn: " + error);
        }
    }

    private LinearLayout labFigureRow(String label, int pct, String verdictLabel, int color) {
        LinearLayout row = uiKit.horizontal();
        row.setPadding(0, uiKit.dp(Ui.S1), 0, uiKit.dp(Ui.S1));
        row.addView(uiKit.caption(label));
        TextView number = uiKit.text(pct + "%", 20, color, true);
        number.setPaddingRelative(uiKit.dp(Ui.S3), 0, uiKit.dp(Ui.S3), 0);
        row.addView(number);
        TextView verdict = uiKit.text(shortVerdict(verdictLabel), Ui.CAPTION, Ui.MUTED, false);
        verdict.setSingleLine(true);
        verdict.setEllipsize(android.text.TextUtils.TruncateAt.END);
        row.addView(verdict, uiKit.weight(1f));
        return row;
    }

    private String shortVerdict(String label) {
        String lower = label.toLowerCase(Locale.US);
        if (lower.contains("no evidence")) {
            return "no evidence of generation";
        }
        if (lower.contains("conflicting")) {
            return "conflicting evidence";
        }
        if (lower.contains("strong")) {
            return "strong evidence of generation";
        }
        return label;
    }

    private void exportLabPdf(boolean share) {
        if (lastLabBefore == null || lastLabAfter == null) {
            return;
        }
        try {
            File pdf = new File(getCacheDir(), "trustframe-lab.pdf");
            writeLabPdf(lastLabBefore, lastLabAfter, lastLabMode, pdf);
            Uri uri = publishPdf(pdf, "trustframe-lab.pdf");
            Log.i(TAG, "PDF_READY lab bytes=" + pdf.length() + " shared=" + share + " uri=" + uri);
            if (share && uri != null) {
                Intent send = new Intent(Intent.ACTION_SEND);
                send.setType("application/pdf");
                send.putExtra(Intent.EXTRA_STREAM, uri);
                send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                startActivity(Intent.createChooser(send, "Share the Lab result"));
            } else if (uri != null) {
                setStatus("Saved to Downloads/TrustFrame as trustframe-lab.pdf.");
            } else {
                setStatus("Saved inside the app's own folder: " + pdf.getAbsolutePath());
            }
        } catch (Throwable error) {
            Log.i(TAG, "PDF_FAILED " + error);
            setStatus("The Lab PDF could not be written: " + error);
        }
    }

    private void writeLabPdf(JSONObject before, JSONObject after, String mode, File out) throws Exception {
        PdfWriter writer = new PdfWriter();
        writer.paragraph("TrustFrame Lab result", writer.title, 24, 2);
        writer.paragraph("Written on this device by TrustFrame " + appVersionName()
                + ", engine " + engineVersionText() + ".", writer.small, 12, 2);
        writer.paragraph("One fixed transform, measured twice. This is what the transform did to the evidence, "
                + "not a way to hide anything.", writer.small, 12, 12);

        JSONObject beforeHead = before.getJSONObject("headline");
        JSONObject afterHead = after.getJSONObject("headline");
        JSONObject beforeVerdict = before.getJSONObject("verdict");
        JSONObject afterVerdict = after.getJSONObject("verdict");
        JSONObject beforeFile = before.optJSONObject("file");

        writer.paragraph("Transform: " + modeTitle(mode), writer.bodyBold, 13, 3);
        writer.paragraph("File: " + (beforeFile != null ? beforeFile.optString("name") : "image"), writer.small, 11, 8);
        writer.paragraph("Before: AI-generated " + beforeHead.optInt("generated_pct") + "%  —  "
                + beforeVerdict.optString("label") + "  —  confidence "
                + beforeVerdict.optString("confidence"), writer.body, 12, 2);
        writer.paragraph("After:  AI-generated " + afterHead.optInt("generated_pct") + "%  —  "
                + afterVerdict.optString("label") + "  —  confidence "
                + afterVerdict.optString("confidence"), writer.body, 12, 8);

        JSONObject beforeDecay = before.optJSONObject("decay");
        JSONObject afterDecay = after.optJSONObject("decay");
        if (beforeDecay != null && afterDecay != null) {
            writer.paragraph("Evidence still intact: " + beforeDecay.optInt("remaining_pct") + "% before, "
                    + afterDecay.optInt("remaining_pct") + "% after", writer.body, 12, 10);
        }

        writer.paragraph("Layer by layer", writer.bodyBold, 14, 3);
        JSONArray beforeLayers = before.optJSONArray("layers");
        JSONArray afterLayers = after.optJSONArray("layers");
        for (int i = 0; beforeLayers != null && i < beforeLayers.length(); i++) {
            JSONObject layerBefore = beforeLayers.getJSONObject(i);
            JSONObject layerAfter = afterLayers != null && i < afterLayers.length()
                    ? afterLayers.getJSONObject(i) : null;
            int scoreBefore = layerBefore.has("score") && !layerBefore.isNull("score")
                    ? layerBefore.optInt("score") : -1;
            int scoreAfter = layerAfter != null && layerAfter.has("score") && !layerAfter.isNull("score")
                    ? layerAfter.optInt("score") : -1;
            String beforeText = scoreBefore < 0 ? "not scored" : scoreBefore + " / 100";
            String afterText = scoreAfter < 0 ? "not scored" : scoreAfter + " / 100";
            writer.paragraph(layerBefore.optString("name") + ":  " + beforeText + "  →  " + afterText,
                    writer.small, 11, 1);
        }
        writer.finish(out);
    }

    // ---------------------------------------------------------------- sanitize

    private LinearLayout buildSanitizeScreen() {
        LinearLayout screen = uiKit.vertical();

        LinearLayout head = uiKit.card();
        head.addView(uiKit.sectionTitle("Images"));
        TextView hint = uiKit.text("Pick one or several. Each file gets its own result and its own copy.",
                Ui.SECONDARY, Ui.MUTED, false);
        hint.setPadding(0, uiKit.dp(Ui.S1), 0, uiKit.dp(Ui.S3));
        head.addView(hint);

        TextView pick = uiKit.button("Pick images", false);
        pick.setOnClickListener(v -> pickImages());
        head.addView(pick, uiKit.fill());

        fileList = uiKit.vertical();
        fileList.setPadding(0, uiKit.dp(Ui.S2), 0, 0);
        head.addView(fileList);
        screen.addView(head);

        LinearLayout modeCard = uiKit.card();
        modeCard.addView(uiKit.sectionTitle("What to do"));
        modeList = uiKit.vertical();
        modeList.setPadding(0, uiKit.dp(Ui.S2), 0, 0);
        modeCard.addView(modeList);
        screen.addView(modeCard);

        TextView run = uiKit.button("Run sanitize", true);
        run.setOnClickListener(v -> runSanitizeBatch());
        LinearLayout runRow = uiKit.vertical();
        runRow.setPadding(0, uiKit.dp(Ui.S3), 0, 0);
        runRow.addView(run, uiKit.fill());
        screen.addView(runRow);

        TextView rebuildButton = uiKit.button("Rebuild and record the chain", false);
        LinearLayout.LayoutParams rebuildParams = uiKit.fill();
        rebuildParams.setMargins(0, uiKit.dp(Ui.S2), 0, 0);
        rebuildButton.setOnClickListener(v -> runRebuild());
        screen.addView(rebuildButton, rebuildParams);

        rebuildBody = uiKit.vertical();
        screen.addView(rebuildBody);

        batchResults = uiKit.vertical();
        screen.addView(batchResults);
        paintModeRows();
        updateFileList();
        return screen;
    }

    private void paintModeRows() {
        if (modeList == null) {
            return;
        }
        modeList.removeAllViews();
        for (int i = 0; i < modeIds.length; i++) {
            final String mode = modeIds[i];
            boolean selected = mode.equals(selectedMode);
            LinearLayout row = uiKit.horizontal();
            row.setMinimumHeight(uiKit.dp(56));
            row.setPadding(uiKit.dp(Ui.S3), uiKit.dp(Ui.S2), uiKit.dp(Ui.S3), uiKit.dp(Ui.S2));
            row.setBackground(uiKit.surface(selected ? Ui.SELECTED : Ui.PANEL, Ui.R_CONTROL,
                    selected ? Ui.NAVY : Ui.LINE, 1));
            LinearLayout.LayoutParams params = uiKit.fill();
            params.setMargins(0, 0, 0, uiKit.dp(Ui.S2));
            row.setLayoutParams(params);

            LinearLayout body = uiKit.vertical();
            body.addView(uiKit.text(modeTitles[i], Ui.BODY, selected ? Ui.NAVY : Ui.INK, true));
            TextView detail = uiKit.text(modeDetail[i], Ui.CAPTION, Ui.MUTED, false);
            detail.setPadding(0, uiKit.dp(2), 0, 0);
            body.addView(detail);
            row.addView(body, uiKit.weight(1f));

            TextView mark = uiKit.text(selected ? "SELECTED" : "", Ui.CAPTION,
                    selected ? Ui.NAVY : Ui.MUTED, true);
            mark.setGravity(Gravity.START);
            mark.setPaddingRelative(uiKit.dp(Ui.S3), 0, 0, 0);
            row.addView(mark);

            row.setOnClickListener(v -> {
                selectedMode = mode;
                paintModeRows();
            });
            modeList.addView(row);
        }
    }

    private void pickImages() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("image/*");
        intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        startActivityForResult(intent, PICK_IMAGES);
    }

    private void takePickedImages(Intent data) {
        sanitizeInputs.clear();
        try {
            if (data.getClipData() != null) {
                for (int i = 0; i < data.getClipData().getItemCount(); i++) {
                    sanitizeInputs.add(copyToCache(data.getClipData().getItemAt(i).getUri()));
                }
            } else if (data.getData() != null) {
                sanitizeInputs.add(copyToCache(data.getData()));
            }
        } catch (Throwable error) {
            setStatus("Could not read those files: " + error);
            return;
        }
        updateFileList();
        setStatus(sanitizeInputs.size() + " image(s) ready.");
    }

    private void updateFileList() {
        if (fileList == null) {
            return;
        }
        fileList.removeAllViews();
        if (sanitizeInputs.isEmpty()) {
            TextView empty = uiKit.text("No images chosen. Running now uses the bundled sample.",
                    Ui.CAPTION, Ui.MUTED, false);
            empty.setPadding(0, uiKit.dp(Ui.S2), 0, 0);
            fileList.addView(empty);
            return;
        }
        for (int i = 0; i < sanitizeInputs.size(); i++) {
            File file = sanitizeInputs.get(i);
            LinearLayout row = uiKit.horizontal();
            row.setPadding(0, uiKit.dp(Ui.S2), 0, 0);

            ImageView thumb = new ImageView(this);
            try {
                thumb.setImageBitmap(BitmapFactory.decodeFile(file.getAbsolutePath()));
            } catch (Throwable ignored) {
                // A file we cannot decode still gets a row, just without a preview.
            }
            thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
            GradientDrawable thumbBg = uiKit.surface(Color.parseColor("#ececf1"), 6, 0, 0);
            thumb.setBackground(thumbBg);
            row.addView(thumb, new LinearLayout.LayoutParams(uiKit.dp(38), uiKit.dp(38)));

            LinearLayout meta = uiKit.vertical();
            meta.setPadding(uiKit.dp(Ui.S3), 0, 0, 0);
            meta.addView(uiKit.text(file.getName(), Ui.SECONDARY, Ui.INK, true));
            meta.addView(uiKit.text((file.length() / 1024) + " KB", Ui.CAPTION, Ui.MUTED, false));
            row.addView(meta, uiKit.weight(1f));
            fileList.addView(row);
        }
    }

    private File sampleFile() throws Exception {
        File out = new File(getCacheDir(), "sample-photo.jpg");
        if (out.exists() && out.length() > 0) {
            return out;
        }
        try (InputStream in = getAssets().open("sample-photo.jpg");
             OutputStream os = new FileOutputStream(out)) {
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) > 0) {
                os.write(buffer, 0, read);
            }
        }
        return out;
    }

    private void runSanitizeBatch() {
        final String mode = selectedMode;
        setStatus("Sanitizing…");
        worker.execute(() -> {
            List<String> results = new ArrayList<>();
            try {
                List<File> inputs = new ArrayList<>(sanitizeInputs);
                if (inputs.isEmpty()) {
                    inputs.add(sampleFile());
                }
                File outDir = getExternalFilesDir(null);
                if (outDir == null) {
                    outDir = getCacheDir();
                }
                File target = new File(outDir, "sanitized");
                if (!target.exists() && !target.mkdirs()) {
                    throw new IllegalStateException("could not create " + target);
                }
                long started = System.currentTimeMillis();
                PyObject runner = Python.getInstance().getModule("runner");
                for (File input : inputs) {
                    String json = runner.callAttr("sanitize_json", input.getAbsolutePath(),
                            target.getAbsolutePath(), mode).toString();
                    results.add(json);
                    try {
                        JSONObject parsed = new JSONObject(json);
                        File internal = new File(getFilesDir(), "sanitized");
                        if (internal.exists() || internal.mkdirs()) {
                            File produced = new File(parsed.optString("output"));
                            if (produced.exists()) {
                                copyFile(produced, new File(internal, produced.getName()));
                            }
                        }
                    } catch (Throwable copyError) {
                        Log.i(TAG, "SANITIZE_COPY_FAILED " + copyError);
                    }
                }
                long took = System.currentTimeMillis() - started;
                Log.i(TAG, "SANITIZE_READY mode=" + mode + " files=" + results.size() + " took_ms=" + took);
                final long elapsed = took;
                ui.post(() -> {
                    try {
                        renderBatchResults(results);
                        setStatus("Sanitize done in " + (elapsed / 1000.0) + " s for "
                                + results.size() + " file(s).");
                    } catch (Throwable layoutError) {
                        Log.i(TAG, "SANITIZE_LAYOUT_FAILED " + layoutError);
                        setStatus("Sanitize ran but the result could not be drawn: " + layoutError);
                    }
                });
            } catch (Throwable error) {
                Log.i(TAG, "SANITIZE_FAILED " + error);
                final String message = String.valueOf(error);
                ui.post(() -> setStatus("Sanitize failed: " + message));
            }
        });
    }

    private void copyFile(File from, File to) throws Exception {
        try (InputStream in = new java.io.FileInputStream(from);
             OutputStream out = new FileOutputStream(to)) {
            byte[] buffer = new byte[65536];
            int read;
            while ((read = in.read(buffer)) > 0) {
                out.write(buffer, 0, read);
            }
        }
    }

    private void renderBatchResults(List<String> results) throws Exception {
        batchResults.removeAllViews();
        for (String json : results) {
            JSONObject result = new JSONObject(json);
            appendSanitizeLog(result);
            batchResults.addView(sanitizeResultCard(result));
        }
        addRecentRuns(batchResults);
    }

    private LinearLayout sanitizeResultCard(JSONObject result) throws Exception {
        LinearLayout card = uiKit.card();

        LinearLayout header = uiKit.horizontal();
        header.addView(uiKit.text(result.optString("label"), Ui.BODY, Ui.INK, true), uiKit.weight(1f));
        if (result.optBoolean("pixels_changed")) {
            header.addView(uiKit.chip("Pixels changed", Ui.CHIP_RED_BG, Ui.CHIP_RED_LINE, Ui.RED));
        } else {
            header.addView(uiKit.chip("File only", Ui.CHIP_GREEN_BG, Ui.CHIP_GREEN_LINE, Ui.GREEN));
        }
        card.addView(header);

        TextView name = uiKit.text(result.optString("output_name"), Ui.SECONDARY, Ui.MUTED, false);
        name.setPadding(0, uiKit.dp(Ui.S1), 0, uiKit.dp(Ui.S2));
        card.addView(name);

        JSONArray steps = result.optJSONArray("steps");
        for (int i = 0; steps != null && i < steps.length(); i++) {
            JSONObject step = steps.getJSONObject(i);
            LinearLayout row = uiKit.horizontal();
            row.setGravity(Gravity.TOP);
            row.setPadding(0, uiKit.dp(Ui.S1), 0, 0);
            TextView index = uiKit.text((i + 1) + "", Ui.CAPTION, Ui.NAVY, true);
            index.setWidth(uiKit.dp(Ui.S4));
            row.addView(index);
            LinearLayout body = uiKit.vertical();
            body.addView(uiKit.text(step.optString("action"), Ui.SECONDARY, Ui.INK, true));
            TextView detail = uiKit.text(step.optString("detail"), Ui.CAPTION, Ui.MUTED, false);
            detail.setPadding(0, uiKit.dp(1), 0, 0);
            body.addView(detail);
            row.addView(body, uiKit.weight(1f));
            card.addView(row);
        }

        JSONArray removed = result.optJSONArray("removed");
        if (removed != null && removed.length() > 0) {
            card.addView(uiKit.divider());
            card.addView(uiKit.caption("Removed from the file"));
            for (int i = 0; i < removed.length(); i++) {
                TextView item = uiKit.text(removed.optString(i), Ui.SECONDARY, Ui.INK2, false);
                item.setPadding(0, uiKit.dp(2), 0, 0);
                card.addView(item);
            }
        }

        JSONObject before = result.optJSONObject("before");
        JSONObject after = result.optJSONObject("after");
        if (before != null && after != null) {
            card.addView(uiKit.divider());
            LinearLayout pair = uiKit.horizontal();
            pair.addView(uiKit.text("Before  " + before.optInt("generated_pct") + "%", Ui.SECONDARY,
                    Ui.MUTED, false));
            TextView arrow = uiKit.text("   →   ", Ui.SECONDARY, Ui.MUTED, false);
            pair.addView(arrow);
            pair.addView(uiKit.text("After  " + after.optInt("generated_pct") + "%", Ui.SECONDARY,
                    Ui.INK, true));
            card.addView(pair);
        }

        TextView note = uiKit.text(result.optString("note"), Ui.CAPTION, Ui.MUTED, false);
        note.setPadding(0, uiKit.dp(Ui.S2), 0, uiKit.dp(Ui.S3));
        card.addView(note);

        final File output = new File(result.optString("output"));
        final String outputName = result.optString("output_name");
        TextView save = uiKit.button("Download", false);
        save.setOnClickListener(v -> saveCopy(output, outputName));
        card.addView(save, uiKit.fill());
        return card;
    }

    private void saveCopy(File source, String name) {
        if (source == null || !source.exists()) {
            setStatus("That file is not on disk any more.");
            return;
        }
        pendingSave = source;
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType(source.getName().endsWith(".jpg") ? "image/jpeg" : "image/png");
        intent.putExtra(Intent.EXTRA_TITLE, name);
        startActivityForResult(intent, SAVE_COPY);
    }

    private void writeCopyTo(Uri target) {
        if (target == null || pendingSave == null) {
            return;
        }
        try (InputStream in = new java.io.FileInputStream(pendingSave);
             OutputStream out = getContentResolver().openOutputStream(target)) {
            if (out == null) {
                throw new IllegalStateException("no stream for " + target);
            }
            byte[] buffer = new byte[65536];
            int read;
            while ((read = in.read(buffer)) > 0) {
                out.write(buffer, 0, read);
            }
            setStatus("Saved a copy of " + pendingSave.getName() + ".");
        } catch (Throwable error) {
            setStatus("Could not save the copy: " + error);
        } finally {
            pendingSave = null;
        }
    }

    // ---------------------------------------------------------------- rebuild chain

    private void runRebuild() {
        setStatus("Rebuilding and recording the chain…");
        worker.execute(() -> {
            try {
                File source = sanitizeInputs.isEmpty() ? sampleFile() : sanitizeInputs.get(0);
                File outDir = new File(getCacheDir(), "rebuild");
                if (!outDir.exists() && !outDir.mkdirs()) {
                    throw new IllegalStateException("could not create " + outDir);
                }
                PyObject runner = Python.getInstance().getModule("runner");
                String json = runner.callAttr("rebuild_json", source.getAbsolutePath(),
                        outDir.getAbsolutePath(), "roundtrip_resize").toString();
                JSONObject parsed = new JSONObject(json);
                JSONArray chainArray = parsed.optJSONArray("chain");
                JSONObject visualObject = parsed.optJSONObject("visual");
                Log.i(TAG, "REBUILD_READY steps=" + (chainArray != null ? chainArray.length() : 0)
                        + " ssim=" + (visualObject != null ? visualObject.optDouble("ssim") : -1));
                ui.post(() -> {
                    lastRebuild = parsed;
                    renderRebuild(parsed);
                    if (autoExport) {
                        exportRebuildPdf(false);
                    }
                });
            } catch (Throwable error) {
                Log.i(TAG, "REBUILD_FAILED " + error);
                final String message = String.valueOf(error);
                ui.post(() -> setStatus("The rebuild could not run: " + message));
            }
        });
    }

    private void renderRebuild(JSONObject rebuild) {
        rebuildBody.removeAllViews();
        try {
            JSONObject before = rebuild.optJSONObject("before");
            JSONObject after = rebuild.optJSONObject("after");
            JSONObject visual = rebuild.optJSONObject("visual");
            JSONArray chain = rebuild.optJSONArray("chain");
            JSONArray removed = rebuild.optJSONArray("removed_metadata");

            LinearLayout card = uiKit.card();
            card.addView(uiKit.sectionTitle("Rebuild chain"));
            TextView label = uiKit.text(rebuild.optString("transform_label"), Ui.SECONDARY, Ui.INK, false);
            label.setPadding(0, uiKit.dp(Ui.S1), 0, 0);
            card.addView(label);

            if (before != null && after != null) {
                card.addView(labFigureRow("Before", before.optInt("generated_pct"),
                        before.optString("verdict"), Ui.INK2));
                card.addView(labFigureRow("After", after.optInt("generated_pct"),
                        after.optString("verdict"), Ui.INK));
            }
            if (visual != null) {
                TextView cost = uiKit.text("Visual cost: SSIM " + visual.optDouble("ssim", 0)
                        + ", PSNR " + visual.optDouble("psnr", 0) + " dB",
                        Ui.CAPTION, Ui.MUTED, false);
                cost.setPadding(0, uiKit.dp(Ui.S2), 0, 0);
                card.addView(cost);
            }
            rebuildBody.addView(card);

            LinearLayout steps = uiKit.card();
            steps.addView(uiKit.sectionTitle("Steps, in order"));
            for (int i = 0; chain != null && i < chain.length(); i++) {
                JSONObject step = chain.getJSONObject(i);
                LinearLayout row = uiKit.horizontal();
                row.setGravity(Gravity.TOP);
                row.setPadding(0, uiKit.dp(Ui.S2), 0, uiKit.dp(Ui.S2));
                TextView index = uiKit.text(step.optInt("index") + ".", Ui.CAPTION, Ui.MUTED, true);
                // A number with a trailing dot is direction-sensitive: keep it LTR so RTL does not
                // render "1." as ".1".
                index.setTextDirection(View.TEXT_DIRECTION_LTR);
                index.setPaddingRelative(0, 0, uiKit.dp(Ui.S2), 0);
                row.addView(index);
                LinearLayout body = uiKit.vertical();
                body.addView(uiKit.text(step.optString("action"), Ui.SECONDARY, Ui.INK, true));
                TextView detail = uiKit.text(step.optString("detail"), Ui.CAPTION, Ui.INK2, false);
                detail.setPadding(0, uiKit.dp(1), 0, 0);
                body.addView(detail);
                TextView when = uiKit.text(step.optString("at") + "  ·  engine "
                        + step.optString("engine"), Ui.CAPTION, Ui.MUTED, false);
                when.setPadding(0, uiKit.dp(1), 0, 0);
                body.addView(when);
                row.addView(body, uiKit.weight(1f));
                steps.addView(row);
                if (chain != null && i < chain.length() - 1) {
                    steps.addView(uiKit.divider());
                }
            }
            rebuildBody.addView(steps);

            if (removed != null && removed.length() > 0) {
                LinearLayout removedCard = uiKit.card();
                removedCard.addView(uiKit.sectionTitle("Metadata removed"));
                for (int i = 0; i < removed.length(); i++) {
                    TextView item = uiKit.text("· " + removed.optString(i), Ui.SECONDARY, Ui.INK2, false);
                    item.setPadding(0, uiKit.dp(Ui.S1), 0, 0);
                    removedCard.addView(item);
                }
                rebuildBody.addView(removedCard);
            }

            LinearLayout noteCard = uiKit.softCard();
            noteCard.addView(uiKit.sectionTitle("What this chain does and does not do"));
            TextView note = uiKit.text(rebuild.optString("note"), Ui.SECONDARY, Ui.INK2, false);
            note.setPadding(0, uiKit.dp(Ui.S1), 0, 0);
            noteCard.addView(note);
            rebuildBody.addView(noteCard);

            LinearLayout take = uiKit.card();
            take.addView(uiKit.sectionTitle("Take the chain with you"));
            TextView takeNote = uiKit.text(
                    "A PDF of the chain, written on this device. Nothing is uploaded.",
                    Ui.SECONDARY, Ui.INK2, false);
            takeNote.setPadding(0, uiKit.dp(Ui.S1), 0, 0);
            take.addView(takeNote);
            LinearLayout buttons = uiKit.horizontal();
            buttons.setPadding(0, uiKit.dp(Ui.S3), 0, 0);
            TextView save = uiKit.button("Save PDF", false);
            save.setOnClickListener(v -> exportRebuildPdf(false));
            buttons.addView(save, uiKit.weight(1f));
            TextView share = uiKit.button("Share PDF", true);
            LinearLayout.LayoutParams shareParams = uiKit.weight(1f);
            shareParams.setMargins(uiKit.dp(Ui.S2), 0, 0, 0);
            share.setOnClickListener(v -> exportRebuildPdf(true));
            buttons.addView(share, shareParams);
            take.addView(buttons);
            rebuildBody.addView(take);

            setStatus("Rebuild chain recorded. Nothing left this device.");
        } catch (Throwable error) {
            Log.i(TAG, "REBUILD_LAYOUT_FAILED " + error);
            setStatus("The chain was recorded but could not be drawn: " + error);
        }
    }

    private void exportRebuildPdf(boolean share) {
        if (lastRebuild == null) {
            return;
        }
        try {
            File pdf = new File(getCacheDir(), "trustframe-rebuild.pdf");
            writeRebuildPdf(lastRebuild, pdf);
            Uri uri = publishPdf(pdf, "trustframe-rebuild.pdf");
            Log.i(TAG, "PDF_READY rebuild bytes=" + pdf.length() + " shared=" + share + " uri=" + uri);
            if (share && uri != null) {
                Intent send = new Intent(Intent.ACTION_SEND);
                send.setType("application/pdf");
                send.putExtra(Intent.EXTRA_STREAM, uri);
                send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                startActivity(Intent.createChooser(send, "Share the rebuild chain"));
            } else if (uri != null) {
                setStatus("Saved to Downloads/TrustFrame as trustframe-rebuild.pdf.");
            } else {
                setStatus("Saved inside the app's own folder: " + pdf.getAbsolutePath());
            }
        } catch (Throwable error) {
            Log.i(TAG, "PDF_FAILED " + error);
            setStatus("The rebuild PDF could not be written: " + error);
        }
    }

    private void writeRebuildPdf(JSONObject rebuild, File out) throws Exception {
        PdfWriter writer = new PdfWriter();
        writer.paragraph("TrustFrame rebuild chain", writer.title, 24, 2);
        writer.paragraph("Written on this device by TrustFrame " + appVersionName()
                + ", engine " + engineVersionText() + ".", writer.small, 12, 2);
        writer.paragraph("Every step that produced this file, in order, with what it did.",
                writer.small, 12, 12);

        writer.paragraph("Transform: " + rebuild.optString("transform_label"), writer.bodyBold, 13, 3);
        JSONObject before = rebuild.optJSONObject("before");
        JSONObject after = rebuild.optJSONObject("after");
        if (before != null) {
            writer.paragraph("Before: AI-generated " + before.optInt("generated_pct") + "%  —  "
                    + before.optString("verdict"), writer.body, 12, 2);
        }
        if (after != null) {
            writer.paragraph("After:  AI-generated " + after.optInt("generated_pct") + "%  —  "
                    + after.optString("verdict"), writer.body, 12, 2);
        }
        JSONObject visual = rebuild.optJSONObject("visual");
        if (visual != null) {
            writer.paragraph("Visual cost: SSIM " + visual.optDouble("ssim", 0) + ", PSNR "
                    + visual.optDouble("psnr", 0) + " dB", writer.small, 11, 10);
        }

        writer.paragraph("Steps", writer.bodyBold, 14, 3);
        JSONArray chain = rebuild.optJSONArray("chain");
        for (int i = 0; chain != null && i < chain.length(); i++) {
            JSONObject step = chain.getJSONObject(i);
            writer.paragraph(step.optInt("index") + ". " + step.optString("action") + "  —  "
                    + step.optString("detail"), writer.small, 11, 1);
            writer.paragraph("   " + step.optString("at") + "  ·  engine "
                    + step.optString("engine"), writer.small, 10, 2);
        }

        JSONArray removed = rebuild.optJSONArray("removed_metadata");
        if (removed != null && removed.length() > 0) {
            writer.paragraph("Metadata removed", writer.bodyBold, 13, 2);
            for (int i = 0; i < removed.length(); i++) {
                writer.paragraph("· " + removed.optString(i), writer.small, 11, 1);
            }
            writer.space(6);
        }

        writer.paragraph("What this chain does and does not do", writer.bodyBold, 13, 2);
        writer.paragraph(rebuild.optString("note"), writer.small, 11, 1);
        writer.finish(out);
    }

    // ---------------------------------------------------------------- settings, about, record

    private LinearLayout buildSettingsScreen() {
        LinearLayout screen = uiKit.vertical();

        LinearLayout engine = uiKit.card();
        engine.addView(uiKit.sectionTitle("Engine"));
        TextView engineLine = uiKit.text("TrustFrame engine, running inside this app.", Ui.SECONDARY,
                Ui.INK2, false);
        engineLine.setPadding(0, uiKit.dp(Ui.S1), 0, 0);
        engine.addView(engineLine);
        engineVersionLine = uiKit.text("Version: starting", Ui.CAPTION, Ui.MUTED, false);
        engineVersionLine.setPadding(0, uiKit.dp(Ui.S2), 0, 0);
        engine.addView(engineVersionLine);
        screen.addView(engine);

        LinearLayout record = uiKit.card();
        record.addView(uiKit.sectionTitle("Run record"));
        TextView recordLine = uiKit.text("Every sanitize run is kept on this device with its time, "
                + "mode and steps. Nothing is written into the output file.", Ui.SECONDARY, Ui.INK2, false);
        recordLine.setPadding(0, uiKit.dp(Ui.S1), 0, uiKit.dp(Ui.S3));
        record.addView(recordLine);
        TextView clear = uiKit.destructiveButton("Clear the record");
        clear.setOnClickListener(v -> {
            try (FileWriter writer = new FileWriter(sanitizeLogFile(), false)) {
                writer.write("");
            } catch (Throwable error) {
                setStatus("Could not clear the record: " + error);
                return;
            }
            setStatus("Run record cleared.");
        });
        record.addView(clear, uiKit.fill());
        screen.addView(record);

        LinearLayout privacy = uiKit.softCard();
        privacy.addView(uiKit.sectionTitle("Privacy"));
        TextView privacyLine = uiKit.text("No account, no upload, no network call with an image. "
                + "The app asks for no permissions beyond picking a file you choose.",
                Ui.SECONDARY, Ui.INK2, false);
        privacyLine.setPadding(0, uiKit.dp(Ui.S1), 0, 0);
        privacy.addView(privacyLine);
        screen.addView(privacy);
        return screen;
    }

    private String appVersionName() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Throwable error) {
            return "";
        }
    }

    private String engineVersionText() {
        try {
            return Python.getInstance().getModule("runner").callAttr("version").toString();
        } catch (Throwable error) {
            return "not running";
        }
    }

    private LinearLayout buildAboutScreen() {
        LinearLayout screen = uiKit.vertical();

        LinearLayout card = uiKit.card();
        card.addView(uiKit.text("TrustFrame", Ui.DISPLAY, Ui.INK, true));
        TextView lead = uiKit.text("An evidence report for an image, not a verdict on it. "
                + "Every layer is scored separately and the report says what it cannot tell you.",
                Ui.SECONDARY, Ui.INK2, false);
        lead.setPadding(0, uiKit.dp(Ui.S2), 0, 0);
        card.addView(lead);
        card.addView(uiKit.divider());
        card.addView(uiKit.text("The three conclusions", Ui.SECONDARY, Ui.INK, true));
        String[] states = {"Strong evidence of generation", "No evidence of generation found",
                "Conflicting evidence"};
        for (String state : states) {
            TextView row = uiKit.text(state, Ui.SECONDARY, Ui.INK2, false);
            row.setPadding(0, uiKit.dp(Ui.S1), 0, 0);
            card.addView(row);
        }
        screen.addView(card);

        LinearLayout limits = uiKit.softCard();
        limits.addView(uiKit.sectionTitle("What this cannot tell you"));
        String[] items = {"No layer can prove an image is authentic. A clean report means no evidence was found.",
                "Metadata can be edited or stripped by anyone, and a C2PA manifest can be removed by re-saving.",
                "A learned detector is not bundled in this build, so nothing here is a model's opinion.",
                "Roundtrip and Reset destroy evidence on purpose. That is not the same as undetectable."};
        for (String item : items) {
            TextView row = uiKit.text(item, Ui.CAPTION, Ui.INK2, false);
            row.setPadding(0, uiKit.dp(Ui.S2), 0, 0);
            limits.addView(row);
        }
        screen.addView(limits);

        LinearLayout build = uiKit.softCard();
        build.addView(uiKit.caption("Build"));
        build.addView(uiKit.text(appVersionText(), Ui.SECONDARY, Ui.INK2, false));
        screen.addView(build);
        return screen;
    }

    private String appVersionText() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName
                    + "  (engine " + engineVersionText() + ")";
        } catch (Throwable error) {
            return "unknown";
        }
    }

    private File sanitizeLogFile() {
        return new File(getFilesDir(), "sanitize-log.jsonl");
    }

    private void appendSanitizeLog(JSONObject result) {
        try {
            JSONObject entry = new JSONObject();
            entry.put("at", new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(new Date()));
            entry.put("mode", result.optString("mode"));
            entry.put("label", result.optString("label"));
            entry.put("output", result.optString("output_name"));
            JSONArray actions = new JSONArray();
            JSONArray steps = result.optJSONArray("steps");
            for (int i = 0; steps != null && i < steps.length(); i++) {
                actions.put(steps.getJSONObject(i).optString("action"));
            }
            entry.put("steps", actions);
            try (FileWriter writer = new FileWriter(sanitizeLogFile(), true)) {
                writer.write(entry.toString());
                writer.write("\n");
            }
        } catch (Throwable error) {
            Log.i(TAG, "SANITIZE_LOG_FAILED");
        }
    }

    private void addRecentRuns(LinearLayout parent) {
        File file = sanitizeLogFile();
        if (!file.exists()) {
            return;
        }
        List<String> lines = new ArrayList<>();
        try (BufferedReader reader = new BufferedReader(new FileReader(file))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.trim().length() > 0) {
                    lines.add(line);
                }
            }
        } catch (Throwable error) {
            return;
        }
        if (lines.isEmpty()) {
            return;
        }
        LinearLayout card = uiKit.softCard();
        card.addView(uiKit.caption("Earlier runs on this device"));
        int shown = 0;
        for (int i = lines.size() - 1; i >= 0 && shown < 4; i--, shown++) {
            try {
                JSONObject entry = new JSONObject(lines.get(i));
                JSONArray actions = entry.optJSONArray("steps");
                StringBuilder chain = new StringBuilder();
                for (int k = 0; actions != null && k < actions.length(); k++) {
                    if (k > 0) {
                        chain.append("  >  ");
                    }
                    chain.append(actions.optString(k));
                }
                TextView row = uiKit.text(entry.optString("at") + "   " + entry.optString("label")
                        + ": " + chain, Ui.CAPTION, Ui.INK2, false);
                row.setPadding(0, uiKit.dp(Ui.S1), 0, 0);
                card.addView(row);
            } catch (Throwable ignored) {
                // A damaged line is skipped rather than breaking the screen.
            }
        }
        parent.addView(card);
    }
}
