package com.dahn.barkrelay;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

/**
 * 开机 / 应用更新后把常驻服务重新拉起来。
 * 国产 ROM 上这个广播本身可能被"自启动管理"拦掉，需要用户在系统设置里放行。
 */
public class BootReceiver extends BroadcastReceiver {

    private static final String TAG = "BarkRelay";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || intent.getAction() == null) {
            return;
        }
        String action = intent.getAction();
        if (!Intent.ACTION_BOOT_COMPLETED.equals(action)
                && !Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)
                && !"android.intent.action.QUICKBOOT_POWERON".equals(action)) {
            return;
        }
        // 用户没同意隐私说明，开机也不要把常驻服务拉起来
        if (!Config.privacyAgreed(context)) {
            return;
        }
        boolean wanted = Config.prefs(context).getBoolean("keep_alive_on", true);
        Log.d(TAG, "boot receiver, keep_alive_on=" + wanted);
        if (!wanted) {
            return;
        }
        KeepAliveService.start(context);
        WatchdogJobService.schedule(context);
    }
}
