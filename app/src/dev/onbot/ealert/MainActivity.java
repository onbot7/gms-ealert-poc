package dev.onbot.ealert;

import android.app.Activity;
import android.content.pm.ApplicationInfo;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

public class MainActivity extends Activity {
    private static final String GMS = "com.google.android.gms";

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final List<Button> buttons = new ArrayList<>();
    private TextView log;
    private EditText magInput;
    private EditText placeInput;
    private EditText latInput;
    private EditText lngInput;
    private CheckBox soundBox;
    private File helperDex;
    private File dexDir;
    private String classpath;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int p = dp(16);
        root.setPadding(p, p, p, p);

        TextView title = new TextView(this);
        title.setText("Real Google Earthquake Alert");
        title.setTextSize(20);
        root.addView(title);

        TextView sub = new TextView(this);
        sub.setText("Uses root to launch GMS's own EAlert UI with a real EAlertUxArgs object. "
                + "Sound is off by default.");
        sub.setTextSize(13);
        root.addView(sub);

        TextView opts = new TextView(this);
        opts.setText("Alert options");
        opts.setTextSize(15);
        opts.setPadding(0, dp(14), 0, 0);
        root.addView(opts);

        int num = InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL
                | InputType.TYPE_NUMBER_FLAG_SIGNED;
        magInput = addInput(root, "Magnitude (e.g. 5.6)", "5.6", num);
        placeInput = addInput(root, "Place / region", "Test Region", InputType.TYPE_CLASS_TEXT);
        latInput = addInput(root, "Epicenter latitude", "35.6893", num);
        lngInput = addInput(root, "Epicenter longitude", "-120.685", num);

        soundBox = new CheckBox(this);
        soundBox.setText("Sound & vibration");
        soundBox.setChecked(false);
        root.addView(soundBox);

        addButton(root, "Be Aware (level 4)", 4, "activity");
        addButton(root, "Post alert notification (level 4)", 4, "service");
        addButton(root, "Be Ready (level 5)", 5, "activity");
        addButton(root, "Take Action (level 6)", 6, "activity");
        addButton(root, "Post alert notification (level 6)", 6, "service");
        addButton(root, "Dump args (level 4)", 4, "dump");

        log = new TextView(this);
        log.setTextSize(11);
        log.setTextIsSelectable(true);
        log.setPadding(0, dp(12), 0, 0);
        root.addView(log);

        ScrollView scroll = new ScrollView(this);
        scroll.addView(root);
        setContentView(scroll);

        setBusy(true);
        new Thread(this::prepare).start();
        handleIntent(getIntent());
    }

    @Override
    protected void onNewIntent(android.content.Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIntent(intent);
    }

    private void handleIntent(android.content.Intent intent) {
        if (intent == null || !intent.hasExtra("level")) return;
        final int level = intent.getIntExtra("level", 4);
        final String mode = intent.getStringExtra("mode");
        final float mag = intent.getFloatExtra("mag", 5.6f);
        String p = intent.getStringExtra("place");
        final String place = p == null || p.isEmpty() ? "Test Region" : p;
        final boolean sound = intent.getBooleanExtra("sound", false);
        final double lat = intent.getDoubleExtra("lat", 35.6893);
        final double lng = intent.getDoubleExtra("lng", -120.685);

        magInput.setText(String.valueOf(mag));
        placeInput.setText(place);
        latInput.setText(String.valueOf(lat));
        lngInput.setText(String.valueOf(lng));
        soundBox.setChecked(sound);

        append("auto: level=" + level + " mode=" + mode + " mag=" + mag
                + " place=" + place + " sound=" + sound);
        new Thread(() -> {
            for (int i = 0; i < 100 && classpath == null; i++) {
                try { Thread.sleep(100); } catch (InterruptedException ignored) { }
            }
            if (classpath != null) run(level, mode == null ? "service" : mode,
                    mag, place, lat, lng, sound);
        }).start();
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    private EditText addInput(LinearLayout root, String hint, String value, int type) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setText(value);
        e.setInputType(type);
        e.setTextSize(15);
        root.addView(e);
        return e;
    }

    private void addButton(LinearLayout root, String text, int level, String mode) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setOnClickListener(v -> runFromFields(level, mode));
        root.addView(b);
        buttons.add(b);
    }

    private void setBusy(boolean busy) {
        ui.post(() -> {
            for (Button b : buttons) b.setEnabled(!busy);
        });
    }

    private void append(String s) {
        ui.post(() -> log.append(s + "\n"));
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
                Collections.sort(dexes, new Comparator<File>() {
                    @Override
                    public int compare(File a, File b) {
                        return a.getName().compareTo(b.getName());
                    }
                });
            }
            StringBuilder cp = new StringBuilder(helperDex.getAbsolutePath());
            for (File f : dexes) cp.append(':').append(f.getAbsolutePath());
            classpath = cp.toString();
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
        run(level, mode, mag, place, lat, lng, soundBox.isChecked());
    }

    private void run(int level, String mode, float mag, String place,
                     double lat, double lng, boolean sound) {
        if (classpath == null) {
            append("Not ready yet");
            return;
        }
        setBusy(true);
        final String cp = classpath;
        new Thread(() -> {
            String cmd = "CLASSPATH=" + cp + " /system/bin/app_process /system/bin EAlert "
                    + level + " " + mode
                    + " mag=" + mag
                    + " place=" + shellQuote(place)
                    + " sound=" + (sound ? "1" : "0")
                    + " lat=" + lat
                    + " lng=" + lng;
            append("$ su -c app_process ... " + level + " " + mode + " mag=" + mag
                    + " place=" + place + " sound=" + sound);
            try {
                Process p = Runtime.getRuntime().exec(new String[]{"su", "-c", cmd});
                String out = slurp(p.getInputStream());
                String err = slurp(p.getErrorStream());
                int rc = p.waitFor();
                if (!out.isEmpty()) append(out.trim());
                if (!err.isEmpty()) append("stderr: " + err.trim());
                append("exit=" + rc);
            } catch (Throwable t) {
                append("run failed: " + t);
            } finally {
                setBusy(false);
            }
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
