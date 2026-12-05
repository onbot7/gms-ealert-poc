package dev.onbot.ealert;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Parcelable;
import android.net.Uri;
import android.view.View;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.color.DynamicColors;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.switchmaterial.SwitchMaterial;
import com.google.android.material.textfield.TextInputEditText;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.lang.reflect.Constructor;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import dalvik.system.DexClassLoader;

/**
 * EAlert Trigger — root POC that launches GMS's real earthquake alert UI.
 * Material 3 UI (com.google.android.material), dynamic color.
 */
public class MainActivity extends AppCompatActivity {
    private static final String GMS = "com.google.android.gms";

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final List<View> actionViews = new ArrayList<>();
    private TextView log;
    private ScrollView logScroll;
    private TextInputEditText magInput;
    private TextInputEditText placeInput;
    private TextInputEditText latInput;
    private TextInputEditText lngInput;
    private TextInputEditText countdownInput;
    private SwitchMaterial soundSwitch;
    private MaterialButton fireButton;
    private MaterialButtonToggleGroup levels;
    private int selectedLevel = 4;
    private boolean nocat;
    private File helperDex;
    private File dexDir;
    private String classpath;
    private String gmsClassPath;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        DynamicColors.applyToActivitiesIfAvailable(getApplication());
        setContentView(R.layout.activity_main);
        View root = findViewById(R.id.root);
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            int top = insets.getInsets(WindowInsetsCompat.Type.systemBars()).top;
            int bottom = insets.getInsets(WindowInsetsCompat.Type.systemBars()).bottom;
            int left = insets.getInsets(WindowInsetsCompat.Type.systemBars()).left;
            int right = insets.getInsets(WindowInsetsCompat.Type.systemBars()).right;
            v.setPadding(left, top, right, bottom);
            return insets;
        });
        setSupportActionBar(findViewById(R.id.toolbar));

        log = findViewById(R.id.logs);
        logScroll = findViewById(R.id.logScroll);
        magInput = findViewById(R.id.mag);
        placeInput = findViewById(R.id.place);
        latInput = findViewById(R.id.lat);
        lngInput = findViewById(R.id.lng);
        countdownInput = findViewById(R.id.countdown);
        soundSwitch = findViewById(R.id.sound);
        fireButton = findViewById(R.id.fire);
        levels = findViewById(R.id.levels);

        levels.addOnButtonCheckedListener((group, checkedId, isChecked) -> {
            if (!isChecked) return;
            if (checkedId == R.id.btnAware) selectedLevel = 4;
            else if (checkedId == R.id.btnReady) selectedLevel = 5;
            else if (checkedId == R.id.btnTake) selectedLevel = 6;
            updateFireText();
        });
        levels.check(R.id.btnAware);

        fireButton.setOnClickListener(v -> runFromFields(selectedLevel, "activity"));
        MaterialButton notify = findViewById(R.id.notify);
        notify.setOnClickListener(v -> runFromFields(selectedLevel, "service"));
        MaterialButton dump = findViewById(R.id.dump);
        dump.setOnClickListener(v -> runFromFields(selectedLevel, "dump"));
        actionViews.add(fireButton);
        actionViews.add(notify);
        actionViews.add(dump);
        for (int i = 0; i < levels.getChildCount(); i++) {
            actionViews.add(levels.getChildAt(i));
        }

        MaterialButton copy = findViewById(R.id.copyLogs);
        copy.setOnClickListener(v -> {
            ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("EAlert logs", log.getText()));
                Toast.makeText(this, "Logs copied", Toast.LENGTH_SHORT).show();
            }
        });
        MaterialButton about = findViewById(R.id.about);
        about.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW,
                        Uri.parse("https://github.com/onbot7/gms-ealert-poc")));
            } catch (Throwable t) {
                Toast.makeText(this, "No browser available", Toast.LENGTH_SHORT).show();
            }
        });

        MaterialButton clear = findViewById(R.id.clearLogs);
        clear.setOnClickListener(v -> {
            log.setText("");
            append("Log cleared.");
        });

        updateFireText();
        setBusy(true);
        new Thread(this::prepare).start();
        showFirstRunWarningIfNeeded();
        handleIntent(getIntent());
    }

    private void showFirstRunWarningIfNeeded() {
        if (getSharedPreferences("prefs", MODE_PRIVATE).getBoolean("warned", false)) {
            return;
        }
        androidx.appcompat.app.AlertDialog dialog = new MaterialAlertDialogBuilder(this)
                .setTitle("Warning")
                .setMessage("This app is for educational use only. "
                        + "Do not use it in public.")
                .setCancelable(false)
                .setNegativeButton("Cancel", (d, w) -> {
                    try {
                        startActivity(new Intent(Intent.ACTION_DELETE,
                                Uri.parse("package:" + getPackageName())));
                    } catch (Throwable ignored) {
                    }
                    finishAffinity();
                })
                .setPositiveButton("Got it (3s)", (d, w) -> getSharedPreferences(
                        "prefs", MODE_PRIVATE).edit().putBoolean("warned", true).apply())
                .show();
        dialog.setCanceledOnTouchOutside(false);
        android.widget.Button gotIt = dialog.getButton(
                android.content.DialogInterface.BUTTON_POSITIVE);
        gotIt.setEnabled(false);
        Handler h = new Handler(Looper.getMainLooper());
        int[] left = {3};
        Runnable tick = new Runnable() {
            @Override
            public void run() {
                if (left[0] <= 0) {
                    gotIt.setEnabled(true);
                    gotIt.setText("Got it");
                    return;
                }
                gotIt.setText("Got it (" + left[0] + "s)");
                left[0]--;
                h.postDelayed(this, 1000);
            }
        };
        h.postDelayed(tick, 1000);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIntent(intent);
    }

    private void updateFireText() {
        String name = selectedLevel >= 6 ? "Take Action"
                : selectedLevel == 5 ? "Be Ready" : "Be Aware";
        if (fireButton != null) fireButton.setText("Fire " + name + " alert");
    }

    private int levelButtonId(int level) {
        return level >= 6 ? R.id.btnTake : level == 5 ? R.id.btnReady : R.id.btnAware;
    }

    private void handleIntent(Intent intent) {
        if (intent != null && intent.getBooleanExtra("broadcast", false)) {
            final int level = intent.getIntExtra("level", 4);
            final float mag = intent.getFloatExtra("mag", 5.6f);
            String p = intent.getStringExtra("place");
            final String place = p == null || p.isEmpty() ? "Test Region" : p;
            final double lat = intent.getDoubleExtra("lat", 35.6893);
            final double lng = intent.getDoubleExtra("lng", -120.685);
            final boolean sound = intent.getBooleanExtra("sound", false);
            nocat = intent.getBooleanExtra("nocat", false);
            append("auto-broadcast: nocat=" + nocat + " level=" + level + " mag=" + mag
                    + " place=" + place);
            new Thread(() -> {
                for (int i = 0; i < 200 && classpath == null; i++) {
                    try { Thread.sleep(100); } catch (InterruptedException ignored) { }
                }
                if (classpath != null) sendEAlertBroadcast(level, mag, place, lat, lng, sound);
                else append("auto-broadcast: not ready");
            }).start();
            return;
        }
        if (intent == null || !intent.hasExtra("level")) return;
        final int level = intent.getIntExtra("level", 4);
        final String mode = intent.getStringExtra("mode");
        final float mag = intent.getFloatExtra("mag", 5.6f);
        String p = intent.getStringExtra("place");
        final String place = p == null || p.isEmpty() ? "Test Region" : p;
        final boolean sound = intent.getBooleanExtra("sound", false);
        final double lat = intent.getDoubleExtra("lat", 35.6893);
        final double lng = intent.getDoubleExtra("lng", -120.685);
        final int countdown = intent.getIntExtra("countdown", 0);

        ui.post(() -> {
            selectedLevel = level;
            levels.check(levelButtonId(level));
            updateFireText();
            magInput.setText(String.valueOf(mag));
            placeInput.setText(place);
            latInput.setText(String.valueOf(lat));
            lngInput.setText(String.valueOf(lng));
            countdownInput.setText(String.valueOf(countdown));
            soundSwitch.setChecked(sound);
        });

        append("auto: level=" + level + " mode=" + mode + " mag=" + mag
                + " place=" + place + " sound=" + sound + " countdown=" + countdown);
        new Thread(() -> {
            for (int i = 0; i < 100 && classpath == null; i++) {
                try { Thread.sleep(100); } catch (InterruptedException ignored) { }
            }
            if (classpath != null) {
                run(level, mode == null ? "activity" : mode, mag, place, lat, lng, sound,
                        countdown);
            }
        }).start();
    }

    private void setBusy(boolean busy) {
        ui.post(() -> {
            for (View v : actionViews) v.setEnabled(!busy);
        });
    }

    private void append(String s) {
        ui.post(() -> {
            if (log == null) return;
            log.append(s + "\n");
            logScroll.post(() -> logScroll.fullScroll(View.FOCUS_DOWN));
        });
        android.util.Log.i("EAlertTest", s);
    }

    // ---------- alert logic (unchanged behaviour) ----------

    private void sendEAlertBroadcast(int level, float mag, String place, double lat,
                                     double lng, boolean sound) {
        try {
            if (gmsClassPath == null) { append("Not ready"); return; }
            DexClassLoader cl = new DexClassLoader(gmsClassPath,
                    getCodeCacheDir().getAbsolutePath(), null, getClassLoader());
            Object args = buildArgs(cl, level, mag, place, lat, lng, sound);
            Intent i = new Intent();
            i.setAction("com.google.android.gms.location.ealert.alert.ui.EALERT_DISPLAY");
            i.setComponent(new ComponentName("com.google.android.gms",
                    "com.google.android.gms.chimera.GmsIntentOperationService$GmsExternalReceiver"));
            if (!nocat) {
                i.addCategory("targeted_intent_op_prefix:.location.ealert.alert.ui.EAlertDisplayIntentOperation");
            }
            i.putExtra("EALERT_TAKE_ACTION_ARGS", (Parcelable) args);
            sendBroadcast(i);
            append("broadcast sent: " + i);
        } catch (Throwable t) {
            append("broadcast failed: " + t);
        }
    }

    private Object buildArgs(DexClassLoader cl, int level, float mag, String place,
                             double lat, double lng, boolean sound) throws Exception {
        Class<?> latLng = cl.loadClass("com.google.android.gms.maps.model.LatLng");
        Constructor<?> ll = latLng.getConstructor(double.class, double.class);
        Object epicenter = ll.newInstance(lat, lng);
        Object user = ll.newInstance(lat + 0.15, lng + 0.15);
        List<Object> rings = new ArrayList<>();
        List<Object> rings2 = new ArrayList<>();
        List<Object> rings3 = new ArrayList<>();
        Class<?> argsCls = cl.loadClass(
                "com.google.android.location.quake.ealert.ux.EAlertUxArgs");
        long now = System.currentTimeMillis();
        try {
            Constructor<?> c = argsCls.getConstructor(
                    long.class, latLng, float.class, latLng, double.class, boolean.class,
                    String.class, long.class, long.class, int.class, int.class, int.class,
                    String.class, boolean.class, boolean.class, boolean.class, List.class,
                    List.class, List.class, boolean.class, boolean.class, int.class,
                    int.class, int.class);
            // isTestAlert=false; earthquakeDetectionOn=true; showMagnitude=true.
            return c.newInstance(now / 1000L - 30L, epicenter, mag, user, 0.0d, false,
                    "Test Ealert", now, 180000L, level, 2, 1, place, true, false, true,
                    rings, rings2, rings3, sound, sound, 0, 0, 0);
        } catch (NoSuchMethodException older) {
            Constructor<?> c = argsCls.getConstructor(
                    long.class, latLng, float.class, latLng, double.class, List.class,
                    boolean.class, String.class, long.class, long.class, int.class,
                    List.class, int.class, int.class, String.class, boolean.class,
                    boolean.class, boolean.class);
            return c.newInstance(now / 1000L - 30L, epicenter, mag, user, 0.0d, rings, false,
                    "Test Ealert", now, 180000L, level, rings2, 2, 1, place, true, false,
                    true);
        }
    }

    private void prepare() {
        try {
            append("Extracting helper...");
            helperDex = new File(getFilesDir(), "ealert.dex");
            copyAsset("ealert.dex", helperDex);

            ApplicationInfo info = getPackageManager().getApplicationInfo(GMS, 0);
            int versionCode = getPackageManager().getPackageInfo(GMS, 0).versionCode;
            File apk = new File(info.sourceDir);
            dexDir = new File(getFilesDir(), "gmsdex");
            File stamp = new File(dexDir, ".stamp");
            String want = versionCode + ":" + apk.length();
            String have = stamp.exists() ? readAll(stamp) : "";
            List<File> dexes = new ArrayList<>();
            if (!want.equals(have)) {
                deleteRec(dexDir);
                dexDir.mkdirs();
                append("Extracting GMS dex from " + apk + " ...");
                ZipFile zip = new ZipFile(apk);
                try {
                    List<String> names = new ArrayList<>();
                    java.util.Enumeration<? extends ZipEntry> en = zip.entries();
                    while (en.hasMoreElements()) {
                        ZipEntry e = en.nextElement();
                        String n = e.getName();
                        if (n.matches("classes[0-9]*\\.dex")) names.add(n);
                    }
                    Collections.sort(names);
                    for (String n : names) {
                        File out = new File(dexDir, n);
                        InputStream in = zip.getInputStream(zip.getEntry(n));
                        try {
                            OutputStream os = new FileOutputStream(out);
                            try {
                                byte[] buf = new byte[1 << 20];
                                int r;
                                while ((r = in.read(buf)) > 0) os.write(buf, 0, r);
                            } finally {
                                os.close();
                            }
                        } finally {
                            in.close();
                        }
                        dexes.add(out);
                    }
                } finally {
                    zip.close();
                }
                write(stamp, want);
            } else {
                File[] files = dexDir.listFiles();
                if (files != null) {
                    for (File f : files) {
                        if (f.getName().matches("classes[0-9]*\\.dex")) dexes.add(f);
                    }
                }
                Collections.sort(dexes, Comparator.comparing(File::getName));
            }
            for (File f : dexes) f.setReadOnly();
            StringBuilder cp = new StringBuilder(helperDex.getAbsolutePath());
            StringBuilder gcp = new StringBuilder();
            for (File f : dexes) {
                cp.append(':').append(f.getAbsolutePath());
                if (gcp.length() > 0) gcp.append(':');
                gcp.append(f.getAbsolutePath());
            }
            classpath = cp.toString();
            gmsClassPath = gcp.toString();
            append("Ready (" + dexes.size() + " GMS dex files). Tap a level.");
            setBusy(false);
        } catch (Throwable t) {
            append("Prepare failed: " + t);
            setBusy(false);
        }
    }

    private void runFromFields(int level, String mode) {
        float mag;
        double lat, lng;
        try {
            mag = Float.parseFloat(magInput.getText().toString().trim());
        } catch (Throwable t) {
            append("Invalid magnitude: " + magInput.getText());
            return;
        }
        try {
            lat = Double.parseDouble(latInput.getText().toString().trim());
            lng = Double.parseDouble(lngInput.getText().toString().trim());
        } catch (Throwable t) {
            append("Invalid latitude/longitude");
            return;
        }
        String place = placeInput.getText().toString().trim();
        if (place.isEmpty()) place = "Test Region";
        int countdown = 0;
        try {
            String cs = countdownInput.getText().toString().trim();
            if (!cs.isEmpty()) countdown = Integer.parseInt(cs);
        } catch (Throwable t) {
            append("Invalid countdown: " + countdownInput.getText());
            return;
        }
        if (countdown < 0) countdown = 0;
        if (countdown > 3600) countdown = 3600;
        run(level, mode, mag, place, lat, lng, soundSwitch.isChecked(), countdown);
    }

    private void run(int level, String mode, float mag, String place,
                     double lat, double lng, boolean sound, int countdownSec) {
        if (classpath == null) {
            append("Not ready yet");
            return;
        }
        setBusy(true);
        final String cp = classpath;
        new Thread(() -> {
            // Foreground countdown: app stays in front, thread just sleeps.
            for (int c = countdownSec; c >= 1; c--) {
                append("Trigger in " + c + "s");
                try {
                    Thread.sleep(1000);
                } catch (InterruptedException ignored) {
                    break;
                }
            }
            String cmd = "CLASSPATH=" + cp + " /system/bin/app_process /system/bin EAlert "
                    + level + " " + mode
                    + " mag=" + mag
                    + " place=" + shellQuote(place)
                    + " sound=" + (sound ? "1" : "0")
                    + " lat=" + lat
                    + " lng=" + lng;
            append("$ su ... EAlert " + level + " " + mode + " mag=" + mag
                    + " place=" + place + " sound=" + sound);
            String[][] suForms = {
                    {"su", "-c", cmd},
                    {"su", "0", "sh", "-c", cmd},
                    {"su", "root", "sh", "-c", cmd},
            };
            boolean ran = false;
            for (String[] form : suForms) {
                try {
                    Process p = Runtime.getRuntime().exec(form);
                    String out = slurp(p.getInputStream());
                    String err = slurp(p.getErrorStream());
                    int rc = p.waitFor();
                    if (!out.isEmpty()) append(out.trim());
                    if (!err.isEmpty()) append("stderr: " + err.trim());
                    append("exit=" + rc);
                    ran = true;
                    if (rc == 0) break;
                } catch (Throwable t) {
                    append("su form failed: " + t);
                }
            }
            if (!ran) append("run failed: no su form worked");
            setBusy(false);
        }).start();
    }

    private static String shellQuote(String s) {
        return "'" + s.replace("'", "'\\''") + "'";
    }

    private static String slurp(InputStream in) throws IOException {
        StringBuilder sb = new StringBuilder();
        BufferedReader r = new BufferedReader(new InputStreamReader(in));
        String line;
        while ((line = r.readLine()) != null) sb.append(line).append('\n');
        r.close();
        return sb.toString();
    }

    private void copyAsset(String name, File dst) throws IOException {
        InputStream in = getAssets().open(name);
        try {
            OutputStream os = new FileOutputStream(dst);
            try {
                byte[] buf = new byte[1 << 16];
                int r;
                while ((r = in.read(buf)) > 0) os.write(buf, 0, r);
            } finally {
                os.close();
            }
        } finally {
            in.close();
        }
    }

    private static String readAll(File f) throws IOException {
        FileInputStream in = new FileInputStream(f);
        try {
            byte[] b = new byte[(int) f.length()];
            int off = 0;
            while (off < b.length) {
                int r = in.read(b, off, b.length - off);
                if (r < 0) break;
                off += r;
            }
            return new String(b, 0, off, "UTF-8");
        } finally {
            in.close();
        }
    }

    private static void write(File f, String s) throws IOException {
        FileOutputStream os = new FileOutputStream(f);
        try {
            os.write(s.getBytes("UTF-8"));
        } finally {
            os.close();
        }
    }

    private static void deleteRec(File f) {
        if (f.isDirectory()) {
            File[] c = f.listFiles();
            if (c != null) for (File x : c) deleteRec(x);
        }
        f.delete();
    }
}
