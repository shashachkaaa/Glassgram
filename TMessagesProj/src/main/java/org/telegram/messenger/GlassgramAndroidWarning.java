package org.telegram.messenger;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.View;

import org.telegram.messenger.browser.Browser;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.LaunchActivity;

/** One-time informational notice inspired by FreeDroidWarn. */
public final class GlassgramAndroidWarning implements Application.ActivityLifecycleCallbacks {
    private static final String PREFS = "glassgram_android_warning";
    private static final String ACKNOWLEDGED = "acknowledged_v1";
    private Activity resumedActivity;
    private Runnable pending;
    private AlertDialog dialog;

    public static void install(Application application) {
        application.registerActivityLifecycleCallbacks(new GlassgramAndroidWarning());
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    @Override
    public void onActivityResumed(Activity activity) {
        if (!(activity instanceof LaunchActivity) || prefs(activity).getBoolean(ACKNOWLEDGED, false)) {
            return;
        }
        resumedActivity = activity;
        schedule(activity, 20);
    }

    private void schedule(Activity activity, int attemptsLeft) {
        View decor = activity.getWindow().getDecorView();
        pending = () -> {
            pending = null;
            if (resumedActivity != activity || activity.isFinishing() || activity.isDestroyed()
                    || dialog != null || prefs(activity).getBoolean(ACKNOWLEDGED, false)) {
                return;
            }
            if (!activity.hasWindowFocus() || SharedConfig.appLocked || SharedConfig.isWaitingForPasscodeEnter) {
                if (attemptsLeft > 0) {
                    schedule(activity, attemptsLeft - 1);
                }
                return;
            }
            try {
                AlertDialog.Builder builder = new AlertDialog.Builder(activity);
                builder.setTitle(LocaleController.getString(R.string.GlassgramAndroidWarningTitle));
                builder.setMessage(LocaleController.getString(R.string.GlassgramAndroidWarningMessage));
                builder.setPositiveButton(LocaleController.getString(R.string.GlassgramAndroidWarningContinue),
                        (d, which) -> prefs(activity).edit().putBoolean(ACKNOWLEDGED, true).apply());
                builder.setNegativeButton(LocaleController.getString(R.string.GlassgramAndroidWarningDetails),
                        (d, which) -> Browser.openUrlInSystemBrowser(activity, "https://keepandroidopen.org/"));
                builder.setOnDismissListener(d -> dialog = null);
                dialog = builder.create();
                dialog.show();
            } catch (Exception e) {
                dialog = null;
                FileLog.e(e);
            }
        };
        decor.postDelayed(pending, 700);
    }

    @Override
    public void onActivityPaused(Activity activity) {
        if (resumedActivity == activity) {
            if (pending != null) {
                activity.getWindow().getDecorView().removeCallbacks(pending);
                pending = null;
            }
            resumedActivity = null;
            if (dialog != null) {
                AlertDialog previous = dialog;
                dialog = null;
                previous.dismiss();
            }
        }
    }

    @Override public void onActivityCreated(Activity activity, Bundle state) {}
    @Override public void onActivityStarted(Activity activity) {}
    @Override public void onActivityStopped(Activity activity) {}
    @Override public void onActivitySaveInstanceState(Activity activity, Bundle state) {}
    @Override public void onActivityDestroyed(Activity activity) {}
}
