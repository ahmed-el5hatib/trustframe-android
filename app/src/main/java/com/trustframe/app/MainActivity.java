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
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.chaquo.python.PyObject;
import com.chaquo.python.Python;
import com.chaquo.python.android.AndroidPlatform;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The phone shell around the TrustFrame engine. Everything the screen shows comes from the
 * engine's own report: this class only lays it out. No rule, weight or score is decided here.
 */
public class MainActivity extends Activity {

    private static final String TAG = "TrustFrame";
    private static final int PICK_IMAGE = 42;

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

        if (getIntent() != null && getIntent().getBooleanExtra("auto_sample", false)) {
            analyzeSample();
        }
    }

    // ---------------------------------------------------------------- layout

    private void buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(BG);
        scroll.setFillViewport(true);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(18), dp(22), dp(18), dp(28));
        scroll.addView(root);

        TextView title = new TextView(this);
        title.setText("TrustFrame");
        title.setTextColor(TEXT);
        title.setTextSize(26);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(title);

        TextView subtitle = new TextView(this);
        subtitle.setText("Image evidence report. Everything runs on this device: no account, no upload.");
        subtitle.setTextColor(MUTED);
        subtitle.setTextSize(13);
        subtitle.setPadding(0, dp(4), 0, dp(16));
        root.addView(subtitle);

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

        root.addView(buttons);

        status = new TextView(this);
        status.setTextColor(MUTED);
        status.setTextSize(12);
        status.setPadding(0, dp(12), 0, dp(4));
        status.setText("Starting the engine…");
        root.addView(status);

        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(0, dp(8), 0, 0);
        root.addView(body);

        setContentView(scroll);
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
        if (requestCode != PICK_IMAGE || resultCode != RESULT_OK || data == null || data.getData() == null) {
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
