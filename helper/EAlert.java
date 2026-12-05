import android.content.ComponentName;
import android.content.Intent;
import android.os.Parcelable;
import android.util.Log;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/**
 * Runs as root via app_process. Builds a GMS EAlertUxArgs and starts the real
 * EAlert UI or display operation.
 *
 * Usage: EAlert <4|5|6> [activity|service|dump] [mag=5.6] [place=Name]
 *              [sound=0|1] [lat=35.6893] [lng=-120.685]
 */
public final class EAlert {
    private static final String TAG = "EAlertHelper";
    private static final String GMS = "com.google.android.gms";
    private static final String ARGS_CLASS = "com.google.android.location.quake.ealert.ux.EAlertUxArgs";
    private static final String EXTRA = "EALERT_TAKE_ACTION_ARGS";
    private static final String INFO_ACTIVITY = "com.google.android.gms.location.ealert.ux.info.EAlertInfoActivity";
    private static final String SAFETY_ACTIVITY = "com.google.android.location.ealert.ux.EAlertSafetyInfoActivity";
    private static final String SAFETY_ACTION = "com.google.android.location.ealert.ux.EALERT_SAFETY_INFO";
    private static final String DISPLAY_SERVICE = "com.google.android.gms.chimera.UiIntentOperationService";
    private static final String OP_Class = ".location.ealert.alert.ui.EAlertDisplayIntentOperation";
    private static final String OP_CATEGORY = "targeted_intent_op_prefix:" + OP_Class;
    private static final String INFO_ACTION = "com.google.android.gms.location.ealert.ux.INFO";
    private static final String DISPLAY_ACTION = "com.google.android.gms.location.ealert.alert.ui.EALERT_DISPLAY";

    public static void main(String[] argv) throws Exception {
        int level = argv.length > 0 ? Integer.parseInt(argv[0]) : 4;
        String mode = argv.length > 1 ? argv[1] : "activity";
        boolean quiet = mode.contains("quiet");

        float magnitude = 5.6f;
        String place = "Test Region";
        boolean sound = false;
        double lat = 35.6893, lng = -120.685;
        String component = null, action = null;

        int i = 2;
        // Legacy positional component/action (anything without '='), then options.
        if (i < argv.length && !argv[i].contains("=")) component = argv[i++];
        if (i < argv.length && !argv[i].contains("=")) action = argv[i++];
        for (; i < argv.length; i++) {
            String a = argv[i];
            int eq = a.indexOf('=');
            if (eq < 0) continue;
            String k = a.substring(0, eq), v = a.substring(eq + 1);
            if ("mag".equals(k)) magnitude = Float.parseFloat(v);
            else if ("place".equals(k)) place = v;
            else if ("sound".equals(k)) sound = "1".equals(v) || "true".equalsIgnoreCase(v);
            else if ("lat".equals(k)) lat = Double.parseDouble(v);
            else if ("lng".equals(k)) lng = Double.parseDouble(v);
            else if ("component".equals(k)) component = v;
            else if ("action".equals(k)) action = v;
        }
        if (quiet) sound = false;

        // Older builds (e.g. GMS 25.26.35) have no EAlertInfoActivity. They use
        // EAlertSafetyInfoActivity, which only shows the take-action screen for
        // alertUi == 5 with EALERT_UX_EXTRA=EALERT_DISPLAY (verified on emulator).
        // The take-action alertUi value changed between builds: the 18-arg
        // schema (GMS 25.26.35) wants 5, newer 24-arg builds (26.46.33 and
        // 26.48.31, both verified by dexdump) want 6. manualArgs applies the
        // per-schema value. On 24-arg builds the alertUi enum is exactly
        // 4=BE_AWARE, 5=BE_READY, 6=TAKE_ACTION (dvqz.a in 26.48.31), so
        // levels pass through there. On the 18-arg schema level 5 maps to 6
        // as a placeholder (its safety page looks the same; exact value not
        // yet confirmed for that build).
        boolean hasInfoActivity = hasClass(INFO_ACTIVITY);
        int alertUi = level;
        Object args = buildArgs(alertUi, magnitude, place, lat, lng, sound);
        System.out.println("args=" + args);
        System.out.println("level=" + level + " mode=" + mode + " mag=" + magnitude
                + " place=" + place + " sound=" + sound + " lat=" + lat + " lng=" + lng);
        Log.i(TAG, "options: level=" + level + " mode=" + mode + " mag=" + magnitude
                + " place=" + place + " sound=" + sound + " lat=" + lat + " lng=" + lng);
        Object copy = parcelRoundTrip(args);
        Log.i(TAG, "parcel roundtrip: f=" + field(copy, "f") + " j=" + field(copy, "j")
                + " v=" + field(copy, "v") + " w=" + field(copy, "w") + " x=" + field(copy, "x")
                + " t=" + field(copy, "t") + " u=" + field(copy, "u"));

        if ("dump".equals(mode)) {
            dumpFields(args);
            System.out.println("--- after roundtrip ---");
            dumpFields(copy);
            return;
        }
        if ("probe".equals(mode)) {
            probe();
            return;
        }

        Intent intent = new Intent();
        boolean isService = mode.startsWith("service");
        if (isService) {
            intent.setAction(action != null ? action : DISPLAY_ACTION);
            intent.setComponent(new ComponentName(GMS, component != null ? component : DISPLAY_SERVICE));
            intent.addCategory(OP_CATEGORY);
        } else if (component == null && (level >= 6 || !hasInfoActivity)) {
            // Safety activity path: the safety activity picks the screen from
            // EALERT_UX_EXTRA (EALERT_DISPLAY requires alertUi == 5). Take
            // action always uses this path. On GMS 26.48.31 the built-in demo
            // launches EAlertSafetyInfoActivity for take action, while
            // EAlertInfoActivity shows the safety page for alertUi 5 and 6
            // (both verified on a phone, 2026-12-05).
            intent.setAction(action != null ? action : SAFETY_ACTION);
            intent.setComponent(new ComponentName(GMS, SAFETY_ACTIVITY));
            intent.setFlags(0x10008000);
            intent.putExtra("EALERT_UX_EXTRA", level >= 6 ? "EALERT_DISPLAY" : "EALERT_SAFETY_RT");
        } else {
            intent.setAction(action != null ? action : INFO_ACTION);
            intent.setComponent(new ComponentName(GMS, component != null ? component : INFO_ACTIVITY));
            intent.setFlags(0x10008000); // NEW_TASK | CLEAR_TOP-ish, same as hxet.a()
        }
        intent.putExtra(EXTRA, (Parcelable) args);

        if (isService) {
            startServiceAsRoot(intent);
        } else {
            startActivityAsRoot(intent);
        }
        System.out.println("STARTED " + intent);
    }

    private static Object buildArgs(int level, float magnitude, String place,
                                    double lat, double lng, boolean sound) throws Exception {
        // Production-path args only. The demo generator (dupr) marks f=false, which
        // GMS's level-6 "Take Action" display path explicitly rejects.
        Object out = manualArgs(level, magnitude, place, lat, lng, sound);
        Log.i(TAG, "built manual args: level=" + level + " f=" + field(out, "f")
                + " j=" + field(out, "j") + " v=" + field(out, "v") + " w=" + field(out, "w")
                + " x=" + field(out, "x") + " t=" + field(out, "t") + " u=" + field(out, "u")
                + " n=" + field(out, "n") + " o=" + field(out, "o")
                + " mag=" + field(out, "c") + " place=" + field(out, "m")
                + " sound=" + sound);
        return out;
    }

    private static void probe() {
        sh("id");
        sh("ls -la /data/user/0/com.google.android.gms/app_chimera 2>&1 | head -30");
        sh("ls -la /data/user_de/0/com.google.android.gms/app_chimera 2>&1 | head -30");
        sh("find /data/user/0/com.google.android.gms /data/user_de/0/com.google.android.gms -maxdepth 6 -name '*.apk' 2>/dev/null | head -60");
        sh("ps -A -o PID,NAME | grep -i gms");
        sh("for p in $(ps -A -o PID,NAME | grep -i 'com.google.android.gms' | awk '{print $1}'); do echo PID $p; grep -E '\\.apk|\\.dex' /proc/$p/maps 2>/dev/null | awk '{print $6}' | grep -E 'gms|chimera' | sort -u | head -30; done");
    }

    private static void sh(String cmd) {
        System.out.println("$ " + cmd);
        Log.i(TAG, "$ " + cmd);
        try {
            Process p = new ProcessBuilder("sh", "-c", cmd).redirectErrorStream(true).start();
            java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(p.getInputStream()));
            String line;
            while ((line = r.readLine()) != null) {
                System.out.println(line);
                Log.i(TAG, line);
            }
            p.waitFor();
        } catch (Throwable t) {
            System.out.println("sh failed: " + t);
            Log.i(TAG, "sh failed: " + t);
        }
    }

    private static Object field(Object o, String name) {
        try {
            return o.getClass().getField(name).get(o);
        } catch (Throwable t) {
            return "<" + t + ">";
        }
    }

    private static Object parcelRoundTrip(Object args) throws Exception {
        android.os.Parcel p = android.os.Parcel.obtain();
        try {
            ((Parcelable) args).writeToParcel(p, 0);
            byte[] bytes = p.marshall();
            android.os.Parcel q = android.os.Parcel.obtain();
            try {
                q.unmarshall(bytes, 0, bytes.length);
                q.setDataPosition(0);
                Parcelable.Creator<?> creator = (Parcelable.Creator<?>)
                        args.getClass().getField("CREATOR").get(null);
                return creator.createFromParcel(q);
            } finally {
                q.recycle();
            }
        } finally {
            p.recycle();
        }
    }

    private static Object manualArgs(int level, float magnitude, String place,
                                     double lat, double lng, boolean sound) throws Exception {
        Class<?> latLng = Class.forName("com.google.android.gms.maps.model.LatLng");
        Constructor<?> ll = latLng.getConstructor(double.class, double.class);
        Object epicenter = ll.newInstance(lat, lng);
        Object user = ll.newInstance(lat + 0.15, lng + 0.15);

        List<Object> rings = new ArrayList<>();

        Class<?> argsCls = Class.forName(ARGS_CLASS);
        long now = System.currentTimeMillis();
        double distKm = haversineKm(lat, lng, lat + 0.15, lng + 0.15);

        // 24-arg schema (GMS 26.46.33, verified by dexdump and toString):
        // isTestAlert=false for the real alert; useSound/useVibration follow
        // the sound option; earthquakeDetectionOn=true, ringerSetToVibrate=false,
        // showMagnitude=true match the production builder values.
        try {
            Constructor<?> c24 = argsCls.getConstructor(
                    long.class, latLng, float.class, latLng, double.class, boolean.class,
                    String.class, long.class, long.class, int.class, int.class, int.class,
                    String.class, boolean.class, boolean.class, boolean.class,
                    List.class, List.class, List.class, boolean.class, boolean.class,
                    int.class, int.class, int.class);
            return c24.newInstance(
                    now / 1000L - 30L, epicenter, magnitude, user, distKm, false,
                    "Test Ealert", now, 180000L, level, 2, 1, place,
                    true, false, true, rings, new ArrayList<>(), new ArrayList<>(),
                    sound, sound, 0, 0, 0);
        } catch (NoSuchMethodException ignored) {
            // Older schema. Fall through.
        }

        // 18-arg schema (GMS 25.26.35, verified on the emulator):
        // g=isTestAlert=false, p=earthquakeDetectionOn=true,
        // q=ringerSetToVibrate=false, r=showMagnitude=true.
        try {
            Constructor<?> c18 = argsCls.getConstructor(
                    long.class, latLng, float.class, latLng, double.class, List.class,
                    boolean.class, String.class, long.class, long.class, int.class,
                    List.class, int.class, int.class, String.class, boolean.class,
                    boolean.class, boolean.class);
            int alertUi18 = level >= 6 ? 5 : level == 5 ? 6 : level;
            return c18.newInstance(
                    now / 1000L - 30L, epicenter, magnitude, user, distKm, rings, false,
                    "Test Ealert", now, 180000L, alertUi18, new ArrayList<>(), 2, 1, place,
                    true, false, true);
        } catch (NoSuchMethodException ignored) {
            // Legacy count-based construction below.
        }

        // Levels 4/5 get sound from the notification channel; level 6 uses the
        // siren/vibration tasks. Sound off selects the silent update channel.
        boolean alertChannel = sound && level < 6;
        boolean siren = sound && level >= 6;

        Constructor<?> c = ctor(argsCls, 23);
        if (c != null) {
            return c.newInstance(
                    now / 1000L - 30L, epicenter, magnitude, user, 0.0d, true, "Test Ealert",
                    now, 180000L, level, 2, 1, place,
                    alertChannel, false, true, rings, new ArrayList<>(), new ArrayList<>(),
                    siren, siren, 0, 0, 0);
        }
        c = ctor(argsCls, 18);
        if (c != null) {
            return c.newInstance(
                    now / 1000L - 30L, epicenter, magnitude, user, 0.0d, rings, true,
                    "Test Ealert", now, 180000L, level, new ArrayList<>(), 2, 1, place,
                    sound, sound, true);
        }
        throw new NoSuchMethodException("no known EAlertUxArgs constructor");
    }

    private static void dumpFields(Object o) throws Exception {
        for (String f : "abcdefghijklmnopqrstuvwx".split("")) {
            try {
                java.lang.reflect.Field fld = o.getClass().getField(f);
                System.out.println(f + " = " + fld.get(o));
                Log.i(TAG, "DUMP " + f + " = " + fld.get(o));
            } catch (Throwable t) {
                System.out.println(f + " = <" + t + ">");
                Log.i(TAG, "DUMP " + f + " = <" + t + ">");
            }
        }
    }

    private static Object activityManager() throws Exception {
        return Class.forName("android.app.ActivityManager").getMethod("getService").invoke(null);
    }

    private static void startActivityAsRoot(Intent intent) throws Exception {
        Object iam = activityManager();
        Class<?> iface = Class.forName("android.app.IActivityManager");
        String[] names = {"startActivityAsUserWithFeature", "startActivityAsUser", "startActivity"};
        Throwable last = null;
        for (String name : names) {
            for (Method m : iface.getMethods()) {
                if (!m.getName().equals(name)) continue;
                Class<?>[] p = m.getParameterTypes();
                boolean hasIntent = false;
                for (Class<?> x : p) if (x == Intent.class) hasIntent = true;
                if (!hasIntent) continue;
                for (String pkg : new String[]{null, "android", GMS}) {
                    try {
                        Object[] a = new Object[p.length];
                        for (int i = 0; i < p.length; i++) {
                            if (p[i] == Intent.class) a[i] = intent;
                            else if (p[i] == String.class) a[i] = pkg;
                            else if (p[i] == int.class) a[i] = 0;
                            else a[i] = null;
                        }
                        m.invoke(iam, a);
                        System.out.println("started via " + name + " pkg=" + pkg);
                        return;
                    } catch (Throwable t) {
                        last = t;
                    }
                }
            }
        }
        throw new RuntimeException("could not start activity", last);
    }

    private static void startServiceAsRoot(Intent intent) throws Exception {
        Object iam = activityManager();
        Class<?> iface = Class.forName("android.app.IActivityManager");
        Throwable last = null;
        for (Method m : iface.getMethods()) {
            if (!m.getName().equals("startService")) continue;
            Class<?>[] p = m.getParameterTypes();
            if (p.length < 2 || p[1] != Intent.class) continue;
            for (String pkg : new String[]{null, "android", GMS}) {
                try {
                    Object[] a = new Object[p.length];
                    for (int i = 0; i < p.length; i++) {
                        if (p[i] == Intent.class) a[i] = intent;
                        else if (p[i] == String.class) a[i] = pkg;
                        else if (p[i] == boolean.class) a[i] = false;
                        else if (p[i] == int.class) a[i] = 0;
                        else a[i] = null;
                    }
                    Object out = m.invoke(iam, a);
                    System.out.println("startService -> " + out + " pkg=" + pkg);
                    return;
                } catch (Throwable t) {
                    last = t;
                }
            }
        }
        throw new RuntimeException("could not start service", last);
    }

    private static boolean hasClass(String name) {
        try {
            Class.forName(name);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private static double haversineKm(double lat1, double lng1, double lat2, double lng2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLng = Math.toRadians(lng2 - lng1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        return 6371.0 * 2 * Math.asin(Math.sqrt(a));
    }

    private static Constructor<?> ctor(Class<?> cls, int count) {
        for (Constructor<?> k : cls.getConstructors()) {
            if (k.getParameterTypes().length == count) return k;
        }
        return null;
    }
}
