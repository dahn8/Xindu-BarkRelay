package com.dahn.barkrelay;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.os.IBinder;
import android.util.Log;

/**
 * 常驻前台服务：目的只有一个——让进程优先级足够高，不被系统随手回收。
 * 转发本身不依赖它（短信走广播、微信走通知监听），但它能显著降低被清理的概率。
 */
public class KeepAliveService extends Service {

    private static final String TAG = "BarkRelay";
    public static final String CHANNEL_ID = "relay_keepalive";
    public static final int NOTIFICATION_ID = 1001;
    public static final String ACTION_STOP = "com.dahn.barkrelay.action.STOP_KEEPALIVE";

    /** 同进程内判断服务是否活着，供设置页与看门狗使用。 */
    private static volatile boolean running = false;

    public static boolean isRunning() {
        return running;
    }

    public static void start(Context ctx) {
        Intent intent = new Intent(ctx, KeepAliveService.class);
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                ctx.startForegroundService(intent);
            } else {
                ctx.startService(intent);
            }
        } catch (Exception e) {
            // Android 12+ 从后台启动前台服务可能被拒绝，记录即可，下次进 App 会自动重启
            Log.w(TAG, "start keepalive failed: " + e);
        }
    }

    public static void stop(Context ctx) {
        try {
            ctx.stopService(new Intent(ctx, KeepAliveService.class));
        } catch (Exception e) {
            Log.w(TAG, "stop keepalive failed: " + e);
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        running = true;
        ensureChannel();
        startForeground(NOTIFICATION_ID, buildNotification());
        WatchdogJobService.schedule(this);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            Config.prefs(this).edit().putBoolean("keep_alive_on", false).apply();
            WatchdogJobService.cancel(this);
            running = false;
            stopForeground(true);
            stopSelf();
            return START_NOT_STICKY;
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        running = false;
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return;
        }
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm == null) {
            return;
        }
        NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID, "后台运行", NotificationManager.IMPORTANCE_LOW);
        channel.setShowBadge(false);
        channel.enableVibration(false);
        channel.setSound(null, null);
        nm.createNotificationChannel(channel);
    }

    private Notification buildNotification() {
        Intent open = new Intent(this, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent openPi = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Intent stop = new Intent(this, KeepAliveService.class);
        stop.setAction(ACTION_STOP);
        PendingIntent stopPi = PendingIntent.getService(this, 1, stop,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Notification.Builder builder;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            builder = new Notification.Builder(this, CHANNEL_ID);
        } else {
            builder = new Notification.Builder(this);
        }

        Notification.Action stopAction = new Notification.Action.Builder(
                Icon.createWithResource(this, R.drawable.ic_stat_relay),
                getString(R.string.action_stop), stopPi).build();

        return builder
                .setSmallIcon(R.drawable.ic_stat_relay)
                .setContentTitle(getString(R.string.app_name))
                .setContentText(getString(R.string.keepalive_text))
                .setContentIntent(openPi)
                .setOngoing(true)
                .setShowWhen(false)
                .setCategory(Notification.CATEGORY_SERVICE)
                .setPriority(Notification.PRIORITY_LOW)
                .addAction(stopAction)
                .build();
    }
}
