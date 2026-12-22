package com.trustframe.app;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Gravity;
import android.view.animation.AnimationUtils;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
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
 * The phone shell around the TrustFrame engine. Everything the screen shows comes from the
 * engine's own report: this class only lays it out. No rule, weight or score is decided here.
 */
public class MainActivity extends Activity {

    private static final String TAG = "TrustFrame";
    private static final int PICK_IMAGE = 42;
    private static final int PICK_IMAGES = 43;
    private static final int SAVE_COPY = 44;

    private static final int BG = Color.parseColor("#0F1115");
    private static final int CARD = Color.parseColor("#171A21");
    private static final int LINE = Color.parseColor("#262A33");
    private static final int TEXT = Color.parseColor("#E8EAED");
    private static final int MUTED = Color.parseColor("#9AA0A6");
    private static final int ACCENT = Color.parseColor("#6EA8FE");
    private static final int GOOD = Color.parseColor("#81C995");
    private static final int WARN = Color.parseColor("#FDD663");
    private static final int ALARM = Color.parseColor("#F28B82");

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());

    private TextView status;
    private LinearLayout body;
    private LinearLayout sanitizeResult;
    private LinearLayout analyzeScreen;
    private LinearLayout sanitizeScreen;
    private LinearLayout batchResults;
    private TextView sanitizeFilesLabel;
    private View scrim;
    private LinearLayout drawer;
    private Button[] modeButtons;
    private final String[] modeIds = {"strip_metadata", "reencode", "roundtrip", "reset"};
    private String selectedMode = "strip_metadata";
    private final List<File> sanitizeInputs = new ArrayList<>();
    private File pendingSave;
    private String pendingSanitize;
    private File currentFile;
    private float density;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        density = getResources().getDisplayMetrics().density;
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        buildUi();

        if (!Python.isStarted()) {
            Python.start(new AndroidPlatform(this));
        }

        worker.execute(() -> {
            try {
                String version = Python.getInstance().getModule("runner").callAttr("version").toString();
                ui.post(() -> setStatus("Engine " + version + " ready. Everything runs on this device."));
            } catch (Throwable error) {
                ui.post(() -> setStatus("The engine did not start: " + error));
            }
        });

        String autoSanitize = getIntent() == null ? null
                : getIntent().getStringExtra("auto_sanitize");
        if (autoSanitize != null && autoSanitize.length() > 0) {
            pendingSanitize = autoSanitize;
        }
        if (getIntent() != null && getIntent().getBooleanExtra("auto_drawer", false)) {
            ui.postDelayed(this::openDrawer, 600);
        }
        if (getIntent() != null && getIntent().getBooleanExtra("auto_sample", false)) {
            analyzeSample();
        }
    }

    // ---------------------------------------------------------------- layout

    private void buildUi() {
        FrameLayout frame = new FrameLayout(this);
        frame.setBackgroundColor(BG);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(BG);
        scroll.setFillViewport(true);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(18), dp(16), dp(18), dp(28));
        scroll.addView(root);

        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);

        Button menuButton = new Button(this);
        menuButton.setText("MENU");
        menuButton.setTextSize(11);
        menuButton.setAllCaps(true);
        menuButton.setPadding(0, 0, 0, 0);
        menuButton.setIncludeFontPadding(false);
        menuButton.setTextColor(TEXT);
        menuButton.setBackground(outline());
        menuButton.setOnClickListener(v -> openDrawer());
        LinearLayout.LayoutParams menuParams = new LinearLayout.LayoutParams(dp(84), dp(38));
        menuParams.setMargins(0, 0, dp(12), 0);
        topRow.addView(menuButton, menuParams);

        TextView title = new TextView(this);
        title.setText("TrustFrame");
        title.setTextColor(TEXT);
        title.setTextSize(25);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        topRow.addView(title);
        root.addView(topRow);

        TextView subtitle = new TextView(this);
        subtitle.setText("Image evidence report. Everything runs on this device: no account, no upload.");
        subtitle.setTextColor(MUTED);
        subtitle.setTextSize(13);
        subtitle.setPadding(0, dp(6), 0, dp(12));
        root.addView(subtitle);

        status = new TextView(this);
        status.setTextColor(MUTED);
        status.setTextSize(12);
        status.setPadding(0, dp(10), 0, dp(4));
        status.setText("Starting the engine…");
        root.addView(status);

        analyzeScreen = new LinearLayout(this);
        analyzeScreen.setOrientation(LinearLayout.VERTICAL);

        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);

        Button pick = new Button(this);
        pick.setText("PICK IMAGE");
        pick.setTextSize(12);
        pick.setPadding(0, 0, 0, 0);
        pick.setIncludeFontPadding(false);
        pick.setTextColor(TEXT);
        pick.setAllCaps(true);
        pick.setBackground(outline());
        pick.setOnClickListener(v -> {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("image/*");
            startActivityForResult(intent, PICK_IMAGE);
        });
        buttons.addView(pick, new LinearLayout.LayoutParams(0, dp(46), 1f));

        Button sample = new Button(this);
        sample.setText("USE SAMPLE");
        sample.setTextSize(12);
        sample.setPadding(0, 0, 0, 0);
        sample.setIncludeFontPadding(false);
        sample.setTextColor(Color.parseColor("#0B1020"));
        sample.setAllCaps(true);
        sample.setBackground(fill());
        sample.setOnClickListener(v -> analyzeSample());
        LinearLayout.LayoutParams sampleParams = new LinearLayout.LayoutParams(0, dp(46), 1f);
        sampleParams.setMargins(dp(10), 0, 0, 0);
        buttons.addView(sample, sampleParams);
        analyzeScreen.addView(buttons);

        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(0, dp(8), 0, 0);
        analyzeScreen.addView(body);
        root.addView(analyzeScreen);

        sanitizeScreen = buildSanitizeScreen();
        sanitizeScreen.setVisibility(View.GONE);
        root.addView(sanitizeScreen);

        frame.addView(scroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        scrim = new View(this);
        scrim.setBackgroundColor(Color.parseColor("#99000000"));
        scrim.setVisibility(View.GONE);
        scrim.setOnClickListener(v -> closeDrawer());
        frame.addView(scrim, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        drawer = buildDrawer();
        drawer.setTranslationX(-dp(290));
        frame.addView(drawer, new FrameLayout.LayoutParams(dp(290),
                ViewGroup.LayoutParams.MATCH_PARENT));

        setContentView(frame);
    }

    private LinearLayout buildDrawer() {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackgroundColor(CARD);
        panel.setPadding(dp(18), dp(26), dp(18), dp(18));

        TextView heading = line("TrustFrame", TEXT, 20, true);
        panel.addView(heading);
        TextView sub = line("Two things this app does", MUTED, 12, false);
        sub.setPadding(0, dp(4), 0, dp(18));
        panel.addView(sub);

        panel.addView(drawerItem("Analyze an image",
                "The full evidence report for one file.", "analyze"));
        panel.addView(drawerItem("Sanitize images",
                "Strip, re-encode, roundtrip or reset, one file or many.", "sanitize"));

        TextView footer = line("Everything runs on this device.", MUTED, 11, false);
        footer.setPadding(0, dp(24), 0, 0);
        panel.addView(footer);
        return panel;
    }

    private LinearLayout drawerItem(String title, String detail, String tab) {
        LinearLayout item = new LinearLayout(this);
        item.setOrientation(LinearLayout.VERTICAL);
        item.setPadding(dp(12), dp(12), dp(12), dp(12));
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(Color.parseColor("#1E222B"));
        shape.setCornerRadius(dp(12));
        item.setBackground(shape);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.setMargins(0, 0, 0, dp(10));
        item.setLayoutParams(params);

        item.addView(line(title, TEXT, 15, true));
        TextView detailView = line(detail, MUTED, 11, false);
        detailView.setPadding(0, dp(3), 0, 0);
        item.addView(detailView);
        item.setOnClickListener(v -> selectTab(tab));
        return item;
    }

    private void openDrawer() {
        scrim.setVisibility(View.VISIBLE);
        drawer.animate().translationX(0).setDuration(180).start();
    }

    private void closeDrawer() {
        drawer.animate().translationX(-dp(290)).setDuration(160).start();
        scrim.setVisibility(View.GONE);
    }

    private void selectTab(String tab) {
        boolean analyze = !"sanitize".equals(tab);
        analyzeScreen.setVisibility(analyze ? View.VISIBLE : View.GONE);
        sanitizeScreen.setVisibility(analyze ? View.GONE : View.VISIBLE);
        closeDrawer();
    }

    private LinearLayout buildSanitizeScreen() {
        LinearLayout screen = new LinearLayout(this);
        screen.setOrientation(LinearLayout.VERTICAL);
        screen.setPadding(0, dp(8), 0, 0);

        screen.addView(line("Sanitize", TEXT, 21, true));
        TextView explain = line("Pick one or several images, choose what to do, then run it. "
                + "Every file gets its own result and its own saved copy.", MUTED, 12, false);
        explain.setPadding(0, dp(4), 0, dp(12));
        screen.addView(explain);

        Button pick = new Button(this);
        pick.setText("PICK IMAGES");
        pick.setTextSize(12);
        pick.setAllCaps(true);
        pick.setPadding(0, 0, 0, 0);
        pick.setIncludeFontPadding(false);
        pick.setTextColor(TEXT);
        pick.setBackground(outline());
        pick.setOnClickListener(v -> pickImages());
        screen.addView(pick, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(44)));

        sanitizeFilesLabel = line("No images chosen yet.", MUTED, 11, false);
        sanitizeFilesLabel.setPadding(0, dp(8), 0, dp(14));
        screen.addView(sanitizeFilesLabel);

        TextView modeTitle = line("Mode", TEXT, 13, true);
        screen.addView(modeTitle);

        String[] labels = {"STRIP METADATA", "RE-ENCODE", "ROUNDTRIP", "RESET (ALL)"};
        modeButtons = new Button[labels.length];
        LinearLayout rowOne = new LinearLayout(this);
        rowOne.setOrientation(LinearLayout.HORIZONTAL);
        rowOne.setPadding(0, dp(8), 0, 0);
        LinearLayout rowTwo = new LinearLayout(this);
        rowTwo.setOrientation(LinearLayout.HORIZONTAL);
        rowTwo.setPadding(0, dp(8), 0, 0);
        for (int i = 0; i < labels.length; i++) {
            final int index = i;
            Button button = new Button(this);
            button.setText(labels[i]);
            button.setTextSize(11);
            button.setAllCaps(true);
            button.setPadding(0, 0, 0, 0);
            button.setIncludeFontPadding(false);
            button.setOnClickListener(v -> selectMode(index));
            modeButtons[i] = button;
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, dp(44), 1f);
            if (i % 2 == 1) {
                params.setMargins(dp(8), 0, 0, 0);
            }
            if (i < 2) {
                rowOne.addView(button, params);
            } else {
                rowTwo.addView(button, params);
            }
        }
        screen.addView(rowOne);
        screen.addView(rowTwo);
        paintModeButtons();

        TextView warning = line("Roundtrip and Reset change the pixels, not only the file: they destroy "
                + "evidence, and our own detector reports a resampling trace on the result.", MUTED, 11, false);
        warning.setPadding(0, dp(10), 0, dp(12));
        screen.addView(warning);

        Button run = new Button(this);
        run.setText("RUN SANITIZE");
        run.setTextSize(12);
        run.setAllCaps(true);
        run.setPadding(0, 0, 0, 0);
        run.setIncludeFontPadding(false);
        run.setTextColor(Color.parseColor("#0B1020"));
        run.setBackground(fill());
        run.setOnClickListener(v -> runSanitizeBatch());
        screen.addView(run, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(46)));

        batchResults = new LinearLayout(this);
        batchResults.setOrientation(LinearLayout.VERTICAL);
        screen.addView(batchResults);
        return screen;
    }

    private void selectMode(int index) {
        selectedMode = modeIds[index];
        paintModeButtons();
    }

    private void paintModeButtons() {
        if (modeButtons == null) {
            return;
        }
        for (int i = 0; i < modeButtons.length; i++) {
            boolean active = modeIds[i].equals(selectedMode);
            modeButtons[i].setBackground(active ? fill() : outline());
            modeButtons[i].setTextColor(active ? Color.parseColor("#0B1020") : TEXT);
        }
    }

    private GradientDrawable card() {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(CARD);
        shape.setCornerRadius(dp(16));
        shape.setStroke(dp(1), LINE);
        return shape;
    }

    private GradientDrawable fill() {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(ACCENT);
        shape.setCornerRadius(dp(12));
        return shape;
    }

    private GradientDrawable outline() {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(Color.TRANSPARENT);
        shape.setCornerRadius(dp(12));
        shape.setStroke(dp(1), LINE);
        return shape;
    }

    private LinearLayout newCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(card());
        card.setPadding(dp(16), dp(14), dp(16), dp(14));
        LinearLayout.LayoutParams params =
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT);
        params.setMargins(0, dp(10), 0, 0);
        card.setLayoutParams(params);
        return card;
    }

    private TextView line(String text, int color, int sizeSp, boolean bold) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextColor(color);
        view.setTextSize(sizeSp);
        if (bold) {
            view.setTypeface(Typeface.DEFAULT_BOLD);
        }
        return view;
    }

    private int dp(int value) {
        return Math.round(value * density);
    }

    private void setStatus(String text) {
        status.setText(text);
    }

    // ---------------------------------------------------------------- work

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
        if (requestCode != PICK_IMAGE || data.getData() == null) {
            return;
        }
        Uri uri = data.getData();
        setStatus("Reading the file…");
        worker.execute(() -> {
            try {
                runReport(copyToCache(uri));
            } catch (Throwable error) {
                ui.post(() -> setStatus("Could not read that file: " + error));
            }
        });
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
                    if (parsed != null) {
                        render(parsed);
                    } else {
                        renderPlain(plainText);
                    }
                    setStatus("Report ready in " + (took / 1000.0) + " s. Nothing left this device.");
                    if (pendingSanitize != null) {
                        selectedMode = pendingSanitize;
                        pendingSanitize = null;
                        selectTab("sanitize");
                        paintModeButtons();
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

    // ---------------------------------------------------------------- render

    private void render(JSONObject report) throws Exception {
        body.removeAllViews();

        JSONObject fileInfo = report.optJSONObject("file");
        JSONObject head = report.getJSONObject("headline");
        JSONObject verdict = report.getJSONObject("verdict");
        JSONObject decay = report.optJSONObject("decay");

        LinearLayout headCard = newCard();

        TextView fileName = line(String.valueOf(fileInfo != null ? fileInfo.optString("name") : "image")
                + "   " + (fileInfo != null ? fileInfo.optInt("width") + "x" + fileInfo.optInt("height") + "  "
                + fileInfo.optString("format") : ""), MUTED, 12, false);
        headCard.addView(fileName);

        LinearLayout numbers = new LinearLayout(this);
        numbers.setOrientation(LinearLayout.HORIZONTAL);
        numbers.setPadding(0, dp(10), 0, dp(6));

        numbers.addView(numberBlock("AI-GENERATED", head.optInt("generated_pct"), ACCENT), weight());
        numbers.addView(numberBlock("AUTHENTIC", head.optInt("authentic_pct"), TEXT), weight());
        headCard.addView(numbers);

        String label = verdict.optString("label");
        int verdictColor = ALARM;
        String lower = label.toLowerCase();
        if (lower.contains("no evidence")) {
            verdictColor = GOOD;
        } else if (lower.contains("conflicting")) {
            verdictColor = WARN;
        }
        headCard.addView(line(label, verdictColor, 17, true));

        TextView confidence = line("Confidence: " + verdict.optString("confidence")
                + "  ·  " + head.optString("sentence"), MUTED, 12, false);
        confidence.setPadding(0, dp(6), 0, 0);
        headCard.addView(confidence);

        if (decay != null) {
            TextView decayLine = line("Evidence decay " + decay.optInt("remaining_pct") + "%  ·  "
                    + decay.optString("sentence"), MUTED, 12, false);
            decayLine.setPadding(0, dp(8), 0, 0);
            headCard.addView(decayLine);
        }
        body.addView(headCard);

        JSONArray layers = report.optJSONArray("layers");
        for (int i = 0; layers != null && i < layers.length(); i++) {
            JSONObject layer = layers.getJSONObject(i);
            LinearLayout card = newCard();

            LinearLayout header = new LinearLayout(this);
            header.setOrientation(LinearLayout.HORIZONTAL);
            TextView name = line(layer.optString("name"), TEXT, 15, true);
            header.addView(name, weight());

            int score = layer.has("score") && !layer.isNull("score") ? layer.optInt("score") : -1;
            TextView scoreView = line(score < 0 ? "not scored" : score + "/100",
                    score < 0 ? MUTED : (score >= 60 ? ALARM : (score >= 30 ? WARN : GOOD)), 13, true);
            scoreView.setGravity(Gravity.END);
            header.addView(scoreView);
            card.addView(header);

            JSONArray findings = layer.optJSONArray("findings");

            // On a layer with one finding the summary is the finding's own title again, so show it once.
            boolean summaryRepeatsFinding = false;
            if (findings != null && findings.length() == 1) {
                String findingTitle = findings.getJSONObject(0).optString("title").trim();
                String summaryText = layer.optString("summary").trim();
                if (findingTitle.length() > 0 && summaryText.length() > 0
                        && (summaryText.startsWith(findingTitle) || findingTitle.startsWith(summaryText))) {
                    summaryRepeatsFinding = true;
                }
            }
            if (!summaryRepeatsFinding && layer.optString("summary").length() > 0) {
                TextView summary = line(layer.optString("summary"), MUTED, 12, false);
                summary.setPadding(0, dp(4), 0, dp(2));
                card.addView(summary);
            }
            for (int f = 0; findings != null && f < findings.length(); f++) {
                JSONObject finding = findings.getJSONObject(f);
                String points = finding.optInt("points", 0) == 0 ? ""
                        : " (" + (finding.optInt("points") > 0 ? "+" : "") + finding.optInt("points") + ")";
                TextView title = line("· " + finding.optString("title") + points, TEXT, 12, false);
                title.setPadding(0, dp(6), 0, 0);
                card.addView(title);
                if (finding.optString("detail").length() > 0) {
                    TextView detail = line(finding.optString("detail"), MUTED, 11, false);
                    detail.setPadding(dp(10), dp(2), 0, 0);
                    card.addView(detail);
                }
            }
            body.addView(card);
        }

        LinearLayout limits = newCard();
        limits.addView(line("What this report cannot tell you", TEXT, 14, true));
        JSONArray limitations = report.optJSONArray("limitations");
        for (int i = 0; limitations != null && i < limitations.length(); i++) {
            TextView item = line("– " + limitations.optString(i), MUTED, 11, false);
            item.setPadding(0, dp(4), 0, 0);
            limits.addView(item);
        }
        body.addView(limits);

        LinearLayout footer = newCard();
        footer.addView(line("SHA-256 " + (fileInfo != null ? fileInfo.optString("sha256") : ""), MUTED, 10, false));
        footer.addView(line("Analysis ran on this device. Nothing was uploaded.", MUTED, 11, false));
        body.addView(footer);
    }

    private void renderPlain(String text) {
        body.removeAllViews();
        LinearLayout card = newCard();
        TextView view = line(text == null ? "No report text." : text, TEXT, 11, false);
        view.setTypeface(Typeface.MONOSPACE);
        view.setTextIsSelectable(true);
        card.addView(view);
        body.addView(card);
    }

    // ---------------------------------------------------------------- sanitize tab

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
                int count = data.getClipData().getItemCount();
                for (int i = 0; i < count; i++) {
                    Uri uri = data.getClipData().getItemAt(i).getUri();
                    sanitizeInputs.add(copyToCache(uri));
                }
            } else if (data.getData() != null) {
                sanitizeInputs.add(copyToCache(data.getData()));
            }
        } catch (Throwable error) {
            setStatus("Could not read those files: " + error);
            return;
        }
        updateFilesLabel();
        setStatus(sanitizeInputs.size() + " image(s) ready.");
    }

    private void updateFilesLabel() {
        if (sanitizeInputs.isEmpty()) {
            sanitizeFilesLabel.setText("No images chosen yet. Running now uses the bundled sample.");
            return;
        }
        StringBuilder names = new StringBuilder();
        for (int i = 0; i < sanitizeInputs.size(); i++) {
            if (i > 0) {
                names.append(", ");
            }
            names.append(sanitizeInputs.get(i).getName());
        }
        sanitizeFilesLabel.setText(sanitizeInputs.size() + " image(s): " + names);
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
        setStatus("Sanitizing (" + mode.replace("_", " ") + ")…");
        worker.execute(() -> {
            List<String> results = new ArrayList<>();
            String failure = null;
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
                        // A second copy inside the app's private files, so the file can be read back
                        // from the device for verification without asking for any permission.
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
                                + results.size() + " file(s). Nothing left this device.");
                    } catch (Throwable layoutError) {
                        Log.i(TAG, "SANITIZE_LAYOUT_FAILED " + layoutError);
                        setStatus("Sanitize ran but the result could not be drawn: " + layoutError);
                    }
                });
            } catch (Throwable error) {
                failure = String.valueOf(error);
                Log.i(TAG, "SANITIZE_FAILED " + error);
                final String message = failure;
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
        LinearLayout card = newCard();
        card.addView(line(result.optString("label"), TEXT, 15, true));

        TextView fileName = line(result.optString("output_name"), MUTED, 12, false);
        fileName.setPadding(0, dp(3), 0, dp(8));
        card.addView(fileName);

        JSONArray steps = result.optJSONArray("steps");
        for (int i = 0; steps != null && i < steps.length(); i++) {
            JSONObject step = steps.getJSONObject(i);
            TextView action = line((i + 1) + ". " + step.optString("action"), TEXT, 12, false);
            action.setPadding(0, dp(6), 0, 0);
            card.addView(action);
            TextView detail = line(step.optString("detail"), MUTED, 11, false);
            detail.setPadding(dp(12), dp(2), 0, 0);
            card.addView(detail);
        }

        JSONArray removed = result.optJSONArray("removed");
        if (removed != null && removed.length() > 0) {
            TextView title = line("Removed from the file", TEXT, 12, true);
            title.setPadding(0, dp(10), 0, 0);
            card.addView(title);
            for (int i = 0; i < removed.length(); i++) {
                TextView item = line("- " + removed.optString(i), MUTED, 11, false);
                item.setPadding(dp(12), dp(2), 0, 0);
                card.addView(item);
            }
        }

        JSONObject before = result.optJSONObject("before");
        JSONObject after = result.optJSONObject("after");
        if (before != null && after != null) {
            TextView b = line("Before: AI-generated " + before.optInt("generated_pct")
                    + "% - " + before.optString("verdict"), MUTED, 11, false);
            b.setPadding(0, dp(10), 0, 0);
            card.addView(b);
            card.addView(line("After: AI-generated " + after.optInt("generated_pct")
                    + "% - " + after.optString("verdict"), MUTED, 11, false));
        }

        if (result.optBoolean("pixels_changed")) {
            TextView warn = line("Pixels changed", WARN, 12, true);
            warn.setPadding(0, dp(10), 0, 0);
            card.addView(warn);
        }

        TextView note = line(result.optString("note"), MUTED, 11, false);
        note.setPadding(0, dp(8), 0, dp(10));
        card.addView(note);

        final File output = new File(result.optString("output"));
        final String name = result.optString("output_name");
        Button save = new Button(this);
        save.setText("DOWNLOAD");
        save.setTextSize(12);
        save.setAllCaps(true);
        save.setPadding(0, 0, 0, 0);
        save.setIncludeFontPadding(false);
        save.setTextColor(Color.parseColor("#0B1020"));
        save.setBackground(fill());
        save.setOnClickListener(v -> saveCopy(output, name));
        card.addView(save, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(44)));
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
            setStatus("Saved a copy of " + pendingSave.getName() + " to the location you chose.");
        } catch (Throwable error) {
            setStatus("Could not save the copy: " + error);
        } finally {
            pendingSave = null;
        }
    }

    // ---------------------------------------------------------------- sanitize

    private void addSanitizeCard() {
        LinearLayout card = newCard();
        card.addView(line("Sanitize this file", TEXT, 15, true));
        TextView explain = line("Four separate actions. Each one writes a new file and says exactly what it did.",
                MUTED, 12, false);
        explain.setPadding(0, dp(4), 0, dp(10));
        card.addView(explain);

        String[] modes = {"strip_metadata", "reencode", "roundtrip", "reset"};
        String[] labels = {"STRIP METADATA", "RE-ENCODE", "ROUNDTRIP", "RESET (ALL)"};

        LinearLayout rowOne = new LinearLayout(this);
        rowOne.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout rowTwo = new LinearLayout(this);
        rowTwo.setOrientation(LinearLayout.HORIZONTAL);
        rowTwo.setPadding(0, dp(8), 0, 0);

        for (int i = 0; i < modes.length; i++) {
            final String mode = modes[i];
            Button button = new Button(this);
            button.setText(labels[i]);
            button.setTextSize(11);
            button.setAllCaps(true);
            button.setPadding(0, 0, 0, 0);
            button.setIncludeFontPadding(false);
            button.setTextColor(TEXT);
            button.setBackground(outline());
            button.setOnClickListener(v -> runSanitize(mode));
            LinearLayout.LayoutParams params =
                    new LinearLayout.LayoutParams(0, dp(44), 1f);
            if (i % 2 == 1) {
                params.setMargins(dp(8), 0, 0, 0);
            }
            if (i < 2) {
                rowOne.addView(button, params);
            } else {
                rowTwo.addView(button, params);
            }
        }
        card.addView(rowOne);
        card.addView(rowTwo);

        TextView roundtripNote = line("Roundtrip and Reset change the pixels, not only the file: they destroy "
                + "evidence, and our own detector reports a resampling trace on the result.", MUTED, 11, false);
        roundtripNote.setPadding(0, dp(10), 0, 0);
        card.addView(roundtripNote);

        body.addView(card);

        sanitizeResult = new LinearLayout(this);
        sanitizeResult.setOrientation(LinearLayout.VERTICAL);
        body.addView(sanitizeResult);
    }

    private void runSanitize(String mode) {
        if (currentFile == null) {
            setStatus("Analyse a file first.");
            return;
        }
        final File source = currentFile;
        setStatus("Sanitizing (" + mode.replace("_", " ") + ")…");
        worker.execute(() -> {
            try {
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
                String json = runner.callAttr("sanitize_json", source.getAbsolutePath(),
                        target.getAbsolutePath(), mode).toString();
                long took = System.currentTimeMillis() - started;
                JSONObject result = new JSONObject(json);
                Log.i(TAG, "SANITIZE_READY mode=" + mode + " took_ms=" + took);
                ui.post(() -> {
                    try {
                        renderSanitizeResult(result, took);
                        setStatus("Sanitize done in " + (took / 1000.0) + " s. Nothing left this device.");
                    } catch (Throwable layoutError) {
                        Log.i(TAG, "SANITIZE_LAYOUT_FAILED " + layoutError);
                        setStatus("Sanitize ran but the result could not be drawn: " + layoutError);
                    }
                });
            } catch (Throwable error) {
                Log.i(TAG, "SANITIZE_FAILED " + error);
                ui.post(() -> setStatus("Sanitize failed: " + error));
            }
        });
    }

    private File sanitizeLogFile() {
        return new File(getFilesDir(), "sanitize-log.jsonl");
    }

    /** The in-app record: one line per run, so what happened to a file can be read back later. */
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
        } catch (Throwable ignored) {
            Log.i(TAG, "SANITIZE_LOG_FAILED");
        }
    }

    private void addRecentRuns(LinearLayout card) {
        File file = sanitizeLogFile();
        if (!file.exists()) {
            return;
        }
        List<String> lines = new ArrayList<>();
        try (BufferedReader reader = new BufferedReader(new FileReader(file))) {
            String text;
            while ((text = reader.readLine()) != null) {
                if (text.trim().length() > 0) {
                    lines.add(text);
                }
            }
        } catch (Throwable error) {
            return;
        }
        if (lines.isEmpty()) {
            return;
        }
        TextView title = line("Earlier runs on this device", TEXT, 12, true);
        title.setPadding(0, dp(12), 0, 0);
        card.addView(title);
        int shown = 0;
        for (int i = lines.size() - 1; i >= 0 && shown < 4; i--, shown++) {
            try {
                JSONObject entry = new JSONObject(lines.get(i));
                JSONArray actions = entry.optJSONArray("steps");
                StringBuilder chain = new StringBuilder();
                for (int k = 0; actions != null && k < actions.length(); k++) {
                    if (k > 0) {
                        chain.append(" > ");
                    }
                    chain.append(actions.optString(k));
                }
                TextView row = line(entry.optString("at") + "  " + entry.optString("label") + ": "
                        + chain, MUTED, 10, false);
                row.setPadding(dp(8), dp(3), 0, 0);
                card.addView(row);
            } catch (Throwable ignored) {
                // A damaged line is skipped rather than breaking the screen.
            }
        }
    }

    private void renderSanitizeResult(JSONObject result, long took) throws Exception {
        appendSanitizeLog(result);
        sanitizeResult.removeAllViews();
        LinearLayout card = newCard();

        card.addView(line("Sanitize — " + result.optString("label"), TEXT, 15, true));
        TextView detail = line(result.optString("detail"), MUTED, 12, false);
        detail.setPadding(0, dp(4), 0, dp(8));
        card.addView(detail);

        card.addView(line("What was done", TEXT, 12, true));
        JSONArray steps = result.optJSONArray("steps");
        for (int i = 0; steps != null && i < steps.length(); i++) {
            JSONObject step = steps.getJSONObject(i);
            TextView action = line((i + 1) + ". " + step.optString("action"), TEXT, 12, false);
            action.setPadding(0, dp(6), 0, 0);
            card.addView(action);
            TextView stepDetail = line(step.optString("detail"), MUTED, 11, false);
            stepDetail.setPadding(dp(12), dp(2), 0, 0);
            card.addView(stepDetail);
        }

        JSONArray removed = result.optJSONArray("removed");
        if (removed != null && removed.length() > 0) {
            TextView removedTitle = line("Removed from the file", TEXT, 12, true);
            removedTitle.setPadding(0, dp(10), 0, 0);
            card.addView(removedTitle);
            for (int i = 0; i < removed.length(); i++) {
                TextView item = line("– " + removed.optString(i), MUTED, 11, false);
                item.setPadding(dp(12), dp(2), 0, 0);
                card.addView(item);
            }
        }

        JSONObject before = result.optJSONObject("before");
        JSONObject after = result.optJSONObject("after");
        if (before != null && after != null) {
            TextView comparison = line("Before: AI-generated " + before.optInt("generated_pct")
                    + "% — " + before.optString("verdict"), MUTED, 11, false);
            comparison.setPadding(0, dp(10), 0, 0);
            card.addView(comparison);
            TextView comparisonAfter = line("After: AI-generated " + after.optInt("generated_pct")
                    + "% — " + after.optString("verdict"), MUTED, 11, false);
            card.addView(comparisonAfter);
        }

        if (result.optBoolean("pixels_changed")) {
            TextView warn = line("Pixels changed", WARN, 12, true);
            warn.setPadding(0, dp(10), 0, 0);
            card.addView(warn);
        }

        TextView note = line(result.optString("note"), MUTED, 11, false);
        note.setPadding(0, dp(8), 0, 0);
        card.addView(note);

        TextView output = line("New file: " + result.optString("output_name"), TEXT, 11, false);
        output.setPadding(0, dp(8), 0, 0);
        card.addView(output);
        TextView outputPath = line(result.optString("output"), MUTED, 10, false);
        outputPath.setTextIsSelectable(true);
        card.addView(outputPath);

        addRecentRuns(card);
        sanitizeResult.addView(card);
    }

    private LinearLayout numberBlock(String label, int percent, int color) {
        LinearLayout block = new LinearLayout(this);
        block.setOrientation(LinearLayout.VERTICAL);
        block.addView(line(label, MUTED, 11, false));
        block.addView(line(percent + "%", color, 34, true));
        return block;
    }

    private LinearLayout.LayoutParams weight() {
        return new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
    }
}
