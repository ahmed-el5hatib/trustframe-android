package com.trustframe.app;

import android.content.Context;
import android.util.Log;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.chaquo.python.Python;
import com.chaquo.python.android.AndroidPlatform;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;

import static org.junit.Assert.assertTrue;

/**
 * Proves the real engine runs on the device: it analyses the bundled photograph and the
 * report carries the same headline the desktop produces for that file.
 */
@RunWith(AndroidJUnit4.class)
public class EngineTest {

    private Context context;

    @Before
    public void setUp() {
        context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        if (!Python.isStarted()) {
            Python.start(new AndroidPlatform(context));
        }
    }

    @Test
    public void producesAFullReport() throws Exception {
        File image = new File(context.getCacheDir(), "sample-photo.jpg");
        try (InputStream in = context.getAssets().open("sample-photo.jpg");
             OutputStream out = new FileOutputStream(image)) {
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) > 0) {
                out.write(buffer, 0, read);
            }
        }

        File artifacts = new File(context.getCacheDir(), "test-artifacts");
        if (!artifacts.exists() && !artifacts.mkdirs()) {
            throw new IllegalStateException("no artifact dir");
        }

        long started = System.currentTimeMillis();
        String report = Python.getInstance().getModule("runner")
                .callAttr("analyze_text", image.getAbsolutePath(), artifacts.getAbsolutePath())
                .toString();
        long took = System.currentTimeMillis() - started;

        Log.i("TrustFrameTest", "REPORT_START");
        for (String line : report.split("\n")) {
            Log.i("TrustFrameTest", line);
        }
        Log.i("TrustFrameTest", "REPORT_END took_ms=" + took + " bytes=" + report.length());

        assertTrue(report.contains("AI-generated 30%"));
        assertTrue(report.contains("No evidence of generation found"));
        assertTrue(report.contains("Provenance and metadata"));
        assertTrue(report.contains("Compression and file forensics"));
        assertTrue(report.contains("SHA-256"));
    }
}
