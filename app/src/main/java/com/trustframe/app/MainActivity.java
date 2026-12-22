package com.trustframe.app;

import android.app.Activity;
import android.content.Intent;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import com.chaquo.python.PyObject;
import com.chaquo.python.Python;
import com.chaquo.python.android.AndroidPlatform;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {

    private static final int PICK_IMAGE = 42;

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());

    private TextView status;
    private TextView reportView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        status = findViewById(R.id.status);
        reportView = findViewById(R.id.report);

        if (!Python.isStarted()) {
            Python.start(new AndroidPlatform(this));
        }

        findViewById(R.id.pick).setOnClickListener(v -> {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("image/*");
            startActivityForResult(intent, PICK_IMAGE);
        });

        findViewById(R.id.sample).setOnClickListener(v -> analyzeSample());

        worker.execute(() -> {
            try {
                String version = Python.getInstance().getModule("runner").callAttr("version").toString();
                ui.post(() -> status.setText("Engine " + version + " ready. Everything runs on this device."));
            } catch (Throwable error) {
                ui.post(() -> status.setText("The engine did not start: " + error));
            }
        });
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != PICK_IMAGE || resultCode != RESULT_OK || data == null || data.getData() == null) {
            return;
        }
        Uri uri = data.getData();
        status.setText("Reading the file…");
        worker.execute(() -> {
            try {
                File copy = copyToCache(uri);
                runReport(copy);
            } catch (Throwable error) {
                ui.post(() -> status.setText("Could not read that file: " + error));
            }
        });
    }

    private void analyzeSample() {
        status.setText("Analysing the sample…");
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
                ui.post(() -> status.setText("Could not run the sample: " + error));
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
            String text = runner.callAttr("analyze_text", file.getAbsolutePath(),
                    artifacts.getAbsolutePath()).toString();
            long took = System.currentTimeMillis() - started;
            ui.post(() -> {
                reportView.setText(text);
                status.setText("Report ready in " + (took / 1000.0) + " s. Nothing left this device.");
            });
        } catch (Throwable error) {
            ui.post(() -> status.setText("The analysis failed: " + error));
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
}
