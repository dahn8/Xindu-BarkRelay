package com.dahn.barkrelay;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.util.Log;

/**
 * 30 分钟一次的看门狗：常驻服务如果没了，就尝试把它拉回来。
 * 周期拉长到 30 分钟以减少后台唤醒次数（前台服务本身常驻，看门狗只兜底）。
 * 注意：进程整体被杀时，系统拉起 JobService 后再启动前台服务可能被 Android 12+ 拦下，
 * 这里失败是静默的，绝不能因此崩溃或反复重试。
 */
public class WatchdogJobService extends JobService {

    private static final String TAG = "BarkRelay";
    private static final int JOB_ID = 2001;
    private static final long INTERVAL_MS = 30L * 60L * 1000L;

    public static void schedule(Context ctx) {
        try {
            JobScheduler scheduler = (JobScheduler) ctx.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (scheduler == null) {
                return;
            }
            JobInfo job = new JobInfo.Builder(JOB_ID, new ComponentName(ctx, WatchdogJobService.class))
                    .setPeriodic(INTERVAL_MS)
                    .setPersisted(true)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_NONE)
                    .build();
            scheduler.schedule(job);
        } catch (Exception e) {
            Log.w(TAG, "schedule watchdog failed: " + e);
        }
    }

    public static void cancel(Context ctx) {
        try {
            JobScheduler scheduler = (JobScheduler) ctx.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (scheduler != null) {
                scheduler.cancel(JOB_ID);
            }
        } catch (Exception e) {
            Log.w(TAG, "cancel watchdog failed: " + e);
        }
    }

    @Override
    public boolean onStartJob(JobParameters params) {
        try {
            if (Config.prefs(this).getBoolean("keep_alive_on", false)) {
                // 不再依赖心跳写盘：JobService 与常驻服务同进程，服务被回收时
                // onDestroy 会把 running 置回 false，这里能直接判断出来。
                if (!KeepAliveService.isRunning()) {
                    Log.d(TAG, "watchdog: keepalive not alive, restarting");
                    KeepAliveService.start(this);
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "watchdog run failed: " + e);
        }
        jobFinished(params, false);
        return false;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        return true;
    }
}
