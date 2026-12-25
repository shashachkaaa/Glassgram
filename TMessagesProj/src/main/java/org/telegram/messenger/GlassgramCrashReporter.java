package org.telegram.messenger;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.os.Build;
import android.os.Debug;
import android.widget.Toast;

import android.app.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.INavigationLayout;
import org.telegram.ui.LaunchActivity;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.lang.ref.WeakReference;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Keeps the last crash on the device and offers to copy it on the next start, so a crash
 * can be reported without enabling debug logs.
 */
public final class GlassgramCrashReporter {

    private static final String FILE_NAME = "glassgram_last_crash.txt";
    private static boolean installed;
    private static final long startedAt = android.os.SystemClock.elapsedRealtime();
    private static boolean shown;

    // The screens made since the start, weakly: a crash's report says how many of each are still
    // in memory against how many are open, so a screen kept after it closed shows (an out-of-memory
    // crash's trace says only where the memory ran out, not what holds it)
    private static final ArrayList<WeakReference<BaseFragment>> screens = new ArrayList<>();
    private static int screensPruneAt = 64;
    // and the activities, which a screen kept after closing may be kept with
    private static final ArrayList<WeakReference<Activity>> activities = new ArrayList<>();

    private static volatile boolean recovering;
    private static volatile String startupPhase = "application";
    private static final String START_MARKER = "glassGram/start/" + BuildConfig.GLASSGRAM_VERSION + "/";

    public static boolean isRecovering() {
        return recovering;
    }

    public static void stage(String phase) {
        if (startupPhase != null) startupPhase = phase;
    }

    private static android.app.ApplicationExitInfo lastExit(Context context, android.app.ActivityManager manager) {
        android.app.ApplicationExitInfo last = null;
        final List<android.app.ApplicationExitInfo> exits = manager.getHistoricalProcessExitReasons(null, 0, 8);
        if (exits != null) {
            for (android.app.ApplicationExitInfo exit : exits) {
                if (context.getPackageName().equals(exit.getProcessName())
                        && (last == null || exit.getTimestamp() > last.getTimestamp())) last = exit;
            }
        }
        return last;
    }

    // Only a confirmed crash during this version's startup qualifies. A task swipe,
    // a low-memory kill or a normal restart must never change the user's experience.
    static boolean crashedDuringStartup(android.app.ApplicationExitInfo exit) {
        if (exit == null) return false;
        int reason = exit.getReason();
        if (reason != android.app.ApplicationExitInfo.REASON_CRASH
                && reason != android.app.ApplicationExitInfo.REASON_CRASH_NATIVE
                && reason != android.app.ApplicationExitInfo.REASON_INITIALIZATION_FAILURE) return false;
        byte[] summary = exit.getProcessStateSummary();
        if (summary == null) return false;
        String marker = new String(summary, StandardCharsets.UTF_8);
        if (!marker.startsWith(START_MARKER)) return false;
        try {
            long start = Long.parseLong(marker.substring(START_MARKER.length()));
            return start > 0 && exit.getTimestamp() >= start && exit.getTimestamp() - start <= 30_000L;
        } catch (NumberFormatException ignored) {
            return false;
        }
    }

    static void beginStartup(Context context) {
        try {
            android.app.ActivityManager manager = context.getSystemService(android.app.ActivityManager.class);
            if (manager == null) return;
            recovering = crashedDuringStartup(lastExit(context, manager));
            manager.setProcessStateSummary((START_MARKER + System.currentTimeMillis()).getBytes(StandardCharsets.UTF_8));
            // Processes started by a service may never resume a launcher activity.
            new android.os.Handler(context.getMainLooper()).postDelayed(() -> startupComplete(context), 30_000L);
        } catch (RuntimeException ignored) {
            // OEMs can restrict access to exit history or throttle summary updates.
        }
    }

    public static void startupComplete(Context context) {
        if (startupPhase == null) return;
        startupPhase = null;
        try {
            context.getSystemService(android.app.ActivityManager.class).setProcessStateSummary(null);
        } catch (RuntimeException ignored) {}
    }

    private GlassgramCrashReporter() {
    }

    private static File file(Context context) {
        return new File(context.getFilesDir(), FILE_NAME);
    }

    public static void install(Context context) {
        if (installed || context == null) {
            return;
        }
        installed = true;
        final Context appContext = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, exception) -> {
            try {
                StringWriter trace = new StringWriter();
                exception.printStackTrace(new PrintWriter(trace));
                String report = "glassGram " + BuildVars.BUILD_VERSION_STRING
                        + "\nAndroid " + Build.VERSION.RELEASE + " (SDK " + Build.VERSION.SDK_INT + "), " + Build.MANUFACTURER + " " + Build.MODEL
                        + "\nThread: " + thread.getName()
                        + "\n\n" + trace
                        + "\nBuild: " + BuildVars.GLASSGRAM_VERSION
                        + (startupPhase == null ? "" : "\nStartup: " + startupPhase)
                        + "\nRecovery: " + recovering;
                FileOutputStream out = new FileOutputStream(file(appContext), false);
                out.write(report.getBytes(StandardCharsets.UTF_8));
                out.close();
            } catch (Throwable ignore) {
            }
            try {
                // after the crash itself, so the report is there even when there is no memory for this
                final String memory = memoryReport();
                FileOutputStream out = new FileOutputStream(file(appContext), true);
                out.write(memory.getBytes(StandardCharsets.UTF_8));
                out.close();
            } catch (Throwable ignore) {
            }
            // a plugin's crash turns the plugin off on the next start
            org.telegram.messenger.plugins.PluginsController.onCrash(thread, exception);
            if (previous != null) {
                previous.uncaughtException(thread, exception);
            }
        });
    }

    /** Counts a screen made (BaseFragment) for the report of a crash. */
    public static void trackScreen(BaseFragment screen) {
        synchronized (screens) {
            if (screens.size() >= screensPruneAt) {
                for (int i = screens.size() - 1; i >= 0; i--) {
                    if (screens.get(i).get() == null) {
                        screens.remove(i);
                    }
                }
                screensPruneAt = Math.max(64, screens.size() * 2);
            }
            screens.add(new WeakReference<>(screen));
        }
    }

    /** Counts an activity made (LaunchActivity), for the report of a crash. */
    public static void trackActivity(Activity activity) {
        synchronized (activities) {
            for (int i = activities.size() - 1; i >= 0; i--) {
                if (activities.get(i).get() == null) {
                    activities.remove(i);
                }
            }
            activities.add(new WeakReference<>(activity));
        }
    }

    /** The screens closed that are still in memory. */
    public static List<BaseFragment> closedScreens() {
        final ArrayList<BaseFragment> closed = new ArrayList<>();
        synchronized (screens) {
            for (int i = 0; i < screens.size(); i++) {
                final BaseFragment screen = screens.get(i).get();
                if (screen != null && screen.isFinished) {
                    closed.add(screen);
                }
            }
        }
        return closed;
    }

    /** The activities destroyed that are still in memory. */
    public static List<Activity> destroyedActivities() {
        final ArrayList<Activity> destroyed = new ArrayList<>();
        synchronized (activities) {
            for (int i = 0; i < activities.size(); i++) {
                final Activity activity = activities.get(i).get();
                if (activity != null && activity.isDestroyed()) {
                    destroyed.add(activity);
                }
            }
        }
        return destroyed;
    }

    /** The memory used, and the screens open and in memory, by kind. */
    private static String memoryReport() {
        final Runtime runtime = Runtime.getRuntime();
        final long mb = 1024 * 1024;
        final StringBuilder report = new StringBuilder("\nMemory: ")
                .append((runtime.totalMemory() - runtime.freeMemory()) / mb).append(" of ").append(runtime.maxMemory() / mb)
                .append(" MB, native ").append(Debug.getNativeHeapAllocatedSize() / mb).append(" MB");
        report.append("\nSeconds since reporter initialization: ")
                .append((android.os.SystemClock.elapsedRealtime() - startedAt) / 1000)
                .append(", heap headroom KiB: ")
                .append((runtime.maxMemory() - runtime.totalMemory() + runtime.freeMemory()) / 1024);
        final TreeMap<String, Integer> open = new TreeMap<>();
        final LaunchActivity activity = LaunchActivity.instance;
        if (activity != null) {
            countOpen(open, activity.getActionBarLayout());
            countOpen(open, activity.getRightActionBarLayout());
            countOpen(open, activity.getLayersActionBarLayout());
        }
        final TreeMap<String, Integer> alive = new TreeMap<>();
        final TreeMap<String, Integer> destroyed = new TreeMap<>();
        synchronized (screens) {
            for (int i = 0; i < screens.size(); i++) {
                final BaseFragment screen = screens.get(i).get();
                if (screen != null) {
                    count(alive, screen);
                    if (screen.isFinished) {
                        count(destroyed, screen);
                    }
                }
            }
        }
        report.append("\nScreens open: ").append(open.isEmpty() ? "-" : open.toString());
        report.append("\nScreens in memory: ").append(alive.isEmpty() ? "-" : alive.toString());
        boolean kept = false;
        for (Map.Entry<String, Integer> entry : destroyed.entrySet()) {
            report.append(kept ? ", " : "\nKept after closing: ").append(entry.getKey()).append(" x").append(entry.getValue());
            kept = true;
        }
        int activitiesAlive = 0, activitiesDestroyed = 0;
        synchronized (activities) {
            for (int i = 0; i < activities.size(); i++) {
                final Activity a = activities.get(i).get();
                if (a != null) {
                    activitiesAlive++;
                    if (a.isDestroyed()) {
                        activitiesDestroyed++;
                    }
                }
            }
        }
        if (activitiesAlive > 1 || activitiesDestroyed > 0) {
            report.append("\nActivities in memory: ").append(activitiesAlive).append(", destroyed ").append(activitiesDestroyed);
        }
        return report.append('\n').toString();
    }

    private static void countOpen(TreeMap<String, Integer> open, INavigationLayout layout) {
        final List<BaseFragment> stack = layout == null ? null : layout.getFragmentStack();
        if (stack == null) {
            return;
        }
        for (int i = 0; i < stack.size(); i++) {
            final BaseFragment screen = stack.get(i);
            if (screen != null) {
                count(open, screen);
            }
        }
    }

    private static void count(TreeMap<String, Integer> counts, BaseFragment screen) {
        String name = screen.getClass().getSimpleName();
        if (name.isEmpty()) {
            name = screen.getClass().getName();
        }
        final Integer count = counts.get(name);
        counts.put(name, count == null ? 1 : count + 1);
    }

    private static java.util.concurrent.CompletableFuture<String> previousReport;

    // Run before the first frame on a recovery launch. Disk and tombstone reads
    // must not delay the UI. Keep the report available for manual copying too.
    static void prepareReport(Context context) {
        if (shown || previousReport != null) return;
        final Context app = context.getApplicationContext();
        previousReport = java.util.concurrent.CompletableFuture.supplyAsync(() -> {
            String report = null;
            try {
                File saved = file(app);
                final String system = systemExitReport(app);
                if (saved.isFile()) {
                    try (FileInputStream in = new FileInputStream(saved)) {
                        byte[] data = new byte[64 * 1024];
                        int read = in.read(data);
                        if (read > 0) report = new String(data, 0, read, StandardCharsets.UTF_8);
                    }
                }
                if (report == null) report = system;
                if (report != null && !report.isEmpty()) GlassgramStats.sendCrash(report);
            } catch (Exception e) {
                android.util.Log.w("glassGram", "Cannot prepare previous crash", e);
            }
            return report;
        });
    }

    /** Shows the saved crash once, with a button that copies it. */
    public static void showIfNeeded(Activity activity) {
        if (shown || activity == null) return;
        prepareReport(activity);
        previousReport.thenAccept(text -> activity.runOnUiThread(() -> {
            if (shown || activity.isFinishing() || activity.isDestroyed() || activity.isChangingConfigurations()
                    || (activity instanceof LaunchActivity && !LaunchActivity.isResumed)) return;
            shown = true;
            previousReport = null;
            if (text == null || text.isEmpty()) return;
            showReport(activity, text);
        }));
    }

    private static void showReport(Activity activity, String text) {
        try {
            AlertDialog.Builder builder = new AlertDialog.Builder(activity);
            builder.setTitle(LocaleController.getString(R.string.GlassgramCrashTitle));
            builder.setMessage(LocaleController.getString(R.string.GlassgramCrashText));
            builder.setPositiveButton(LocaleController.getString(R.string.GlassgramCrashCopy), (dialog, which) -> {
                ClipboardManager clipboard = (ClipboardManager) activity.getSystemService(Context.CLIPBOARD_SERVICE);
                if (clipboard != null) {
                    clipboard.setPrimaryClip(ClipData.newPlainText("glassGram crash", text));
                    Toast.makeText(activity, LocaleController.getString(R.string.TextCopied), Toast.LENGTH_SHORT).show();
                }
            });
            builder.setNegativeButton(LocaleController.getString(R.string.Close), null);
            builder.show();
            file(activity).delete();
        } catch (Throwable e) {
            FileLog.e(e);
        }
    }

    private static final String EXIT_SEEN_KEY = "glassgram_last_exit_seen";
    private static final int TRACE_LIMIT = 48 * 1024;

    /**
     * Android 11+: the system's record of how the app last ended, when that was a crash in native
     * code, the app hanging (ANR) or another crash, as a report; null otherwise or when already shown.
     */
    private static String systemExitReport(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            return null;
        }
        try {
            final android.app.ActivityManager manager = (android.app.ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
            if (manager == null) {
                return null;
            }
            final android.app.ApplicationExitInfo last = lastExit(context, manager);
            final android.content.SharedPreferences preferences = context.getSharedPreferences("mainconfig", Context.MODE_PRIVATE);
            final long seen = preferences.getLong(EXIT_SEEN_KEY, 0);
            if (last == null || last.getTimestamp() <= seen) {
                return null;
            }
            preferences.edit().putLong(EXIT_SEEN_KEY, last.getTimestamp()).apply();
            // the first look, as after an update: only an exit of just now is news
            if (seen == 0 && System.currentTimeMillis() - last.getTimestamp() > 60 * 60 * 1000L) {
                return null;
            }
            final String kind;
            switch (last.getReason()) {
                case android.app.ApplicationExitInfo.REASON_CRASH_NATIVE: kind = "native crash"; break;
                case android.app.ApplicationExitInfo.REASON_ANR: kind = "ANR (not responding)"; break;
                case android.app.ApplicationExitInfo.REASON_CRASH: kind = "crash"; break;
                case android.app.ApplicationExitInfo.REASON_INITIALIZATION_FAILURE: kind = "initialization failure"; break;
                case android.app.ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE: kind = "excessive resource usage"; break;
                default: return null;
            }
            final StringBuilder report = new StringBuilder("glassGram ").append(BuildVars.BUILD_VERSION_STRING)
                    .append("\nAndroid ").append(Build.VERSION.RELEASE).append(" (SDK ").append(Build.VERSION.SDK_INT).append("), ")
                    .append(Build.MANUFACTURER).append(' ').append(Build.MODEL)
                    .append("\nExit: ").append(kind)
                    .append("\n\n").append(kind)
                    .append(", status ").append(last.getStatus())
                    .append(", ").append(new java.util.Date(last.getTimestamp()))
                    .append("\nDescription: ").append(last.getDescription())
                    .append("\nMemory: PSS ").append(last.getPss() / 1024).append(" MB, RSS ").append(last.getRss() / 1024).append(" MB\n");
            final String trace = readTrace(last, last.getReason() == android.app.ApplicationExitInfo.REASON_CRASH_NATIVE);
            if (trace != null && !trace.isEmpty()) {
                report.append('\n').append(trace);
            }
            return report.toString();
        } catch (Throwable e) {
            FileLog.e(e);
            return null;
        }
    }

    /** ANR traces are text. Native traces contain a debuggerd tombstone protobuf. */
    @android.annotation.TargetApi(Build.VERSION_CODES.R)
    private static String readTrace(android.app.ApplicationExitInfo exit, boolean binary) {
        try (java.io.InputStream in = exit.getTraceInputStream()) {
            if (in == null) {
                return null;
            }
            final java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
            final byte[] buffer = new byte[8192];
            int remaining = 4 * 1024 * 1024;
            while (remaining > 0) {
                int read = in.read(buffer, 0, Math.min(buffer.length, remaining));
                if (read <= 0) break;
                bytes.write(buffer, 0, read);
                remaining -= read;
            }
            final byte[] data = bytes.toByteArray();
            if (data.length == 0) return null;
            final String text = binary
                    ? GlassgramNativeCrashTrace.format(data)
                    : new String(data, StandardCharsets.UTF_8);
            return text.length() > TRACE_LIMIT ? text.substring(0, TRACE_LIMIT) : text;
        } catch (Throwable e) {
            return null;
        }
    }
}
