/*
 * This is the source code of Telegram for Android v. 1.3.x.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright Nikolai Kudashov, 2013-2018.
 */

package org.telegram.messenger;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;

import org.telegram.tgnet.ConnectionsManager;

public class ScreenReceiver extends BroadcastReceiver {

    // Registered once for the lifetime of the main process. Do not let a backlog of
    // rendering callbacks delay delivery of the system broadcast.
    static void register(Context context, IntentFilter filter) {
        HandlerThread thread = new HandlerThread("screenEvents");
        thread.start();
        try {
            context.registerReceiver(new ScreenReceiver(), filter, null, new Handler(thread.getLooper()));
        } catch (RuntimeException error) {
            thread.quit();
            throw error;
        }
    }

    private final Handler main = new Handler(Looper.getMainLooper());

    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent == null ? null : intent.getAction();
        if (!Intent.ACTION_SCREEN_OFF.equals(action) && !Intent.ACTION_SCREEN_ON.equals(action)) return;
        // Keep account state and NotificationCenter on main, in delivery order.
        // Never coalesce OFF followed by ON: observers must see both transitions.
        final boolean on = Intent.ACTION_SCREEN_ON.equals(action);
        main.post(() -> applyScreenState(on));
    }

    private static void applyScreenState(boolean on) {
        if (!on) {
            if (BuildVars.LOGS_ENABLED) {
                FileLog.d("screen off");
            }
            ConnectionsManager.getInstance(UserConfig.selectedAccount).setAppPaused(true, true);
            ApplicationLoader.isScreenOn = false;
        } else {
            if (BuildVars.LOGS_ENABLED) {
                FileLog.d("screen on");
            }
            ConnectionsManager.getInstance(UserConfig.selectedAccount).setAppPaused(false, true);
            ApplicationLoader.isScreenOn = true;
        }
        NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.screenStateChanged);
    }
}
