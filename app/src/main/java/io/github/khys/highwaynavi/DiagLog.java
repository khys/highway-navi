package io.github.khys.highwaynavi;

import android.Manifest;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.InstallSourceInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;

import androidx.car.app.CarContext;
import androidx.car.app.HostInfo;
import androidx.car.app.Screen;
import androidx.car.app.Session;
import androidx.car.app.constraints.ConstraintManager;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleEventObserver;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Verification log for real-car checks: timestamped lines appended to
 * filesDir/diag.log, shared from the phone screen afterwards.
 * Coordinates are never written; location is logged as provider,
 * age and accuracy only.
 */
public final class DiagLog {
    private static final String FILE_NAME = "diag.log";
    private static final int MAX_CHARS = 256 * 1024;
    private static final int KEEP_CHARS = 192 * 1024;

    // Writes go through one background thread so logging can never block
    // the car session's main thread. readAll/clear flush the queue first.
    private static final java.util.concurrent.ExecutorService WRITER =
            java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
                Thread th = new Thread(r, "diag-log");
                th.setDaemon(true);
                return th;
            });

    private DiagLog() {
    }

    public static void log(Context context, String tag, String message) {
        Context app = context.getApplicationContext();
        WRITER.execute(() -> writeLine(app, tag, message));
    }

    private static synchronized void writeLine(Context context, String tag,
                                               String message) {
        String stamp = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.JAPAN)
                .format(new Date());
        String line = stamp + " [" + tag + "] " + message + "\n";
        File file = new File(context.getFilesDir(), FILE_NAME);
        try (FileOutputStream out = new FileOutputStream(file, true)) {
            out.write(line.getBytes(StandardCharsets.UTF_8));
        } catch (IOException ignored) {
            return;
        }
        if (file.length() > MAX_CHARS) {
            String trimmed = trimToLimit(readAllNow(context), KEEP_CHARS);
            try (FileOutputStream out = new FileOutputStream(file, false)) {
                out.write(trimmed.getBytes(StandardCharsets.UTF_8));
            } catch (IOException ignored) {
            }
        }
    }

    private static void flush() {
        try {
            WRITER.submit(() -> { }).get(2, java.util.concurrent.TimeUnit.SECONDS);
        } catch (Exception ignored) {
        }
    }

    /** Keeps the tail of the log, cut at a line boundary. */
    public static String trimToLimit(String content, int maxChars) {
        if (content.length() <= maxChars) {
            return content;
        }
        String tail = content.substring(content.length() - maxChars);
        int newline = tail.indexOf('\n');
        return newline >= 0 ? tail.substring(newline + 1) : tail;
    }

    public static String readAll(Context context) {
        flush();
        return readAllNow(context);
    }

    private static synchronized String readAllNow(Context context) {
        File file = new File(context.getFilesDir(), FILE_NAME);
        if (!file.exists()) {
            return "";
        }
        try (FileInputStream in = new FileInputStream(file)) {
            byte[] buf = new byte[(int) Math.min(file.length(), MAX_CHARS * 2L)];
            int read = 0;
            int n;
            while (read < buf.length
                    && (n = in.read(buf, read, buf.length - read)) > 0) {
                read += n;
            }
            return new String(buf, 0, read, StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "";
        }
    }

    public static String tail(Context context, int lines) {
        String all = readAll(context);
        if (all.isEmpty()) {
            return "";
        }
        String[] split = all.split("\n");
        int from = Math.max(0, split.length - lines);
        StringBuilder sb = new StringBuilder();
        for (int i = from; i < split.length; i++) {
            if (sb.length() > 0) {
                sb.append('\n');
            }
            sb.append(split[i]);
        }
        return sb.toString();
    }

    public static void clear(Context context) {
        flush();
        clearNow(context);
    }

    private static synchronized void clearNow(Context context) {
        File file = new File(context.getFilesDir(), FILE_NAME);
        if (file.exists()) {
            //noinspection ResultOfMethodCallIgnored
            file.delete();
        }
    }

    /** Environment snapshot: app, install source, device, places, Yahoo app. */
    public static void snapshot(Context context, String source) {
        PackageManager pm = context.getPackageManager();
        String pkg = context.getPackageName();
        log(context, "env", "--- snapshot (" + source + ") ---");
        log(context, "env", "app " + pkg + " " + versionOf(pm, pkg));
        log(context, "env", "installSource " + installSource(context));
        log(context, "env", "android " + Build.VERSION.RELEASE
                + " sdk=" + Build.VERSION.SDK_INT
                + " device=" + Build.MANUFACTURER + " " + Build.MODEL);
        log(context, "env", "permission fine=" + granted(context,
                Manifest.permission.ACCESS_FINE_LOCATION)
                + " coarse=" + granted(context,
                Manifest.permission.ACCESS_COARSE_LOCATION));
        log(context, "env", "settings " + Settings.summary(context));
        SampleRoutes.Route route = SampleRoutes.byId(Settings.routeId(context));
        log(context, "env", "route=" + route.id + " points=" + route.points.size()
                + " routeLine=" + route.routeLine);
        log(context, "env", "yjcarnavi resolve: " + yahooResolve(context));
    }

    private static boolean granted(Context context, String permission) {
        return context.checkSelfPermission(permission)
                == PackageManager.PERMISSION_GRANTED;
    }

    private static String versionOf(PackageManager pm, String pkg) {
        try {
            PackageInfo info = pm.getPackageInfo(pkg, 0);
            long code = Build.VERSION.SDK_INT >= 28
                    ? info.getLongVersionCode() : info.versionCode;
            return "versionName=" + info.versionName + " versionCode=" + code;
        } catch (PackageManager.NameNotFoundException e) {
            return "(not found)";
        }
    }

    private static String installSource(Context context) {
        PackageManager pm = context.getPackageManager();
        String pkg = context.getPackageName();
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                InstallSourceInfo info = pm.getInstallSourceInfo(pkg);
                return "installing=" + info.getInstallingPackageName()
                        + " initiating=" + info.getInitiatingPackageName()
                        + " originating=" + info.getOriginatingPackageName();
            } catch (PackageManager.NameNotFoundException e) {
                return "(not found)";
            }
        }
        return "installer=" + pm.getInstallerPackageName(pkg);
    }

    private static String yahooResolve(Context context) {
        Intent intent = new Intent(Intent.ACTION_VIEW,
                Uri.parse("yjcarnavi://navi/select?lat=35.6815038&lon=139.766874"));
        ComponentName resolved = intent.resolveActivity(context.getPackageManager());
        if (resolved == null) {
            return "none (Yahoo!カーナビ未検出)";
        }
        return resolved.flattenToShortString() + " "
                + versionOf(context.getPackageManager(), resolved.getPackageName());
    }

    /** Host facts needed for the highway-assist design, taken at session start. */
    public static void logCarHost(CarContext context) {
        try {
            HostInfo host = context.getHostInfo();
            log(context, "car", "host package="
                    + (host != null ? host.getPackageName() : "null")
                    + " uid=" + (host != null ? host.getUid() : -1)
                    + " carAppApiLevel=" + context.getCarAppApiLevel()
                    + " darkMode=" + context.isDarkMode());
        } catch (RuntimeException e) {
            log(context, "car", "host info failed: " + e.getClass().getSimpleName());
        }
        log(context, "car", "limits " + limitsText(context)
                + " appDrivenRefresh=" + appDrivenRefresh(context));
    }

    public static String limitsText(CarContext context) {
        ConstraintManager cm = context.getCarService(ConstraintManager.class);
        return "LIST=" + limit(cm, ConstraintManager.CONTENT_LIMIT_TYPE_LIST)
                + " PLACE_LIST=" + limit(cm, ConstraintManager.CONTENT_LIMIT_TYPE_PLACE_LIST)
                + " GRID=" + limit(cm, ConstraintManager.CONTENT_LIMIT_TYPE_GRID)
                + " PANE=" + limit(cm, ConstraintManager.CONTENT_LIMIT_TYPE_PANE)
                + " ROUTE_LIST=" + limit(cm, ConstraintManager.CONTENT_LIMIT_TYPE_ROUTE_LIST);
    }

    public static int limit(ConstraintManager cm, int type) {
        try {
            return cm.getContentLimit(type);
        } catch (RuntimeException e) {
            return -1;
        }
    }

    public static boolean appDrivenRefresh(CarContext context) {
        try {
            return context.getCarService(ConstraintManager.class)
                    .isAppDrivenRefreshEnabled();
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** Marker from the car-side 記録 button; returns the toast text. */
    public static String recordMarker(CarContext context, String screenName,
                                      int limitType) {
        int limit = limit(context.getCarService(ConstraintManager.class), limitType);
        boolean refresh = appDrivenRefresh(context);
        log(context, "car", "MARKER screen=" + screenName
                + " limit=" + limit + " appDrivenRefresh=" + refresh
                + " (" + limitsText(context) + ")");
        return "記録しました limit=" + limit + " refresh=" + refresh;
    }

    public static void observeScreen(Screen screen, String name) {
        screen.getLifecycle().addObserver((LifecycleEventObserver) (owner, event) ->
                log(screen.getCarContext(), "car",
                        name + " lifecycle " + event.name()));
    }

    public static void observeSession(Session session) {
        session.getLifecycle().addObserver((LifecycleEventObserver) (owner, event) -> {
            if (event != Lifecycle.Event.ON_CREATE) {
                // CarContext is ready by then; ON_CREATE is logged by the caller.
                log(session.getCarContext(), "car",
                        "Session lifecycle " + event.name());
            }
        });
    }

    private static final int LOGCAT_MAX_LINES = 2000;
    private static final int LOGCAT_MAX_CHARS = 192 * 1024;

    /**
     * Text for sharing/copying: the diagnostic log plus this process's
     * recent logcat (last 2000 lines, capped at 192K chars). The car
     * service runs in the same process, so car-side exceptions from
     * libraries are included. Lines from before a process restart
     * cannot be retrieved. Failure is reported in one line, never silent.
     */
    public static String shareText(Context context) {
        String all = readAll(context);
        StringBuilder sb = new StringBuilder(all);
        if (!all.isEmpty() && !all.endsWith("\n")) sb.append('\n');
        sb.append("--- logcat (self pid=").append(android.os.Process.myPid())
          .append(", last ").append(LOGCAT_MAX_LINES).append(" lines) ---\n");
        sb.append(captureLogcat());
        return sb.toString();
    }

    private static String captureLogcat() {
        try {
            Process p = new ProcessBuilder("logcat",
                    "--pid=" + android.os.Process.myPid(),
                    "-d", "-t", String.valueOf(LOGCAT_MAX_LINES))
                    .redirectErrorStream(true).start();
            StringBuilder out = new StringBuilder();
            try (java.io.BufferedReader r = new java.io.BufferedReader(
                    new java.io.InputStreamReader(p.getInputStream(),
                            StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) {
                    out.append(line).append('\n');
                    if (out.length() > LOGCAT_MAX_CHARS) break;
                }
            }
            if (!p.waitFor(5, java.util.concurrent.TimeUnit.SECONDS)) {
                p.destroyForcibly();
                return out.length() > 0 ? trimToLimit(out.toString(), LOGCAT_MAX_CHARS)
                        : "(logcat capture timed out)\n";
            }
            if (out.length() == 0) return "(logcat empty)\n";
            return trimToLimit(out.toString(), LOGCAT_MAX_CHARS);
        } catch (Exception e) {
            return "(logcat capture failed: " + e.getClass().getSimpleName()
                    + ": " + e.getMessage() + ")\n";
        }
    }
}
