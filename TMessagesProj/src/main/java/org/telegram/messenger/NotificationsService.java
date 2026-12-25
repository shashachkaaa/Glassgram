/*
 * This is the source code of Telegram for Android v. 1.3.x.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright Nikolai Kudashov, 2013-2018.
 */

package org.telegram.messenger;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.provider.Settings;

/**
 * Keeps the connection to Telegram open in the background, so messages arrive and are
 * notified without push. Glassgram cannot get Firebase pushes: Telegram's servers send them
 * only to the official app. Since Android 8 a background service lives only as a foreground
 * service, which needs an ongoing notification; it goes to its own silent channel that the
 * user can hide in the system settings without stopping the service.
 */
public class NotificationsService extends Service {

    public static final String CHANNEL_ID = "glassgram_background_connection";
    private static final int NOTIFICATION_ID = 0x6c617373;

    private static volatile boolean running;
    private boolean promoted;

    static boolean isRunning() {
        return running;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        ApplicationLoader.onPushServiceCreated();
        // Keep account loading, Telegram localization and logging off the
        // deadline path. A sticky restart can create us in a cold process.
        promoted = promoteImmediately();
        running = promoted;
        if (!promoted) {
            stopSelf();
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (!promoted) {
            stopSelf(startId);
            return START_NOT_STICKY;
        }
        ApplicationLoader.postInitApplication();
        if (!UserConfig.hasNotificationAccount()
                || !MessagesController.getGlobalNotificationsSettings().getBoolean("pushService", true)) {
            running = false;
            stopSelf(startId);
            return START_NOT_STICKY;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                startForeground(buildNotification());
            } catch (RuntimeException error) {
                // The initial notification is already active.
                FileLog.e(error);
            }
        }
        return START_STICKY;
    }

    private boolean promoteImmediately() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return true;
        try {
            ensureChannel();
            startForeground(new Notification.Builder(this, CHANNEL_ID)
                    .setSmallIcon(R.drawable.notification)
                    .setContentTitle(getString(R.string.GlassgramBackgroundTitle))
                    .setCategory(Notification.CATEGORY_SERVICE)
                    .setOnlyAlertOnce(true)
                    .setShowWhen(false)
                    .setOngoing(true)
                    .build());
            return true;
        } catch (RuntimeException first) {
            try {
                ensureChannel();
                startForeground(new Notification.Builder(this, CHANNEL_ID)
                        .setSmallIcon(R.drawable.notification)
                        .setOngoing(true)
                        .build());
                return true;
            } catch (RuntimeException failure) {
                android.util.Log.e("glassGram", "Initial promotion failed", first);
                android.util.Log.e("glassGram", "Cannot start notification service", failure);
                return false;
            }
        }
    }

    private void startForeground(Notification notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            // specialUse: dataSync is limited to 6 hours a day since Android 15
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        } else {
            startForeground(NOTIFICATION_ID, notification);
        }
    }

    private void ensureChannel() {
        final NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            final NotificationChannel channel = new NotificationChannel(CHANNEL_ID,
                getString(R.string.GlassgramBackgroundChannel), NotificationManager.IMPORTANCE_MIN);
            channel.setShowBadge(false);
            channel.setSound(null, null);
            channel.enableVibration(false);
            channel.enableLights(false);
            manager.createNotificationChannel(channel);
        }
    }

    private Notification buildNotification() {
        // Tapped, it opens its channel's system settings: Android raises a foreground service's
        // notification to be seen however the app makes its channel, and only the user can turn
        // the channel off. The service keeps running then, and messages keep arriving.
        final Intent hide = new Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName())
            .putExtra(Settings.EXTRA_CHANNEL_ID, CHANNEL_ID)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        final PendingIntent contentIntent = PendingIntent.getActivity(this, 0, hide, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        return new Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.notification)
            .setContentTitle(LocaleController.getString(R.string.GlassgramBackgroundTitle))
            .setContentText(LocaleController.getString(R.string.GlassgramBackgroundText))
            .setCategory(Notification.CATEGORY_SERVICE)
            .setOngoing(true)
            .setShowWhen(false)
            .setOnlyAlertOnce(true)
            .setContentIntent(contentIntent)
            .build();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onDestroy() {
        running = false;
        super.onDestroy();
        if (!promoted || !UserConfig.hasNotificationAccount()) return;
        SharedPreferences preferences = MessagesController.getGlobalNotificationsSettings();
        if (preferences.getBoolean("pushService", true)) {
            Intent intent = new Intent("org.telegram.start");
            intent.setPackage(getPackageName());
            sendBroadcast(intent);
        }
    }
}
