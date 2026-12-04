package com.dahn.barkrelay;

import android.app.Notification;
import android.content.Context;
import android.os.Bundle;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.text.TextUtils;
import android.util.Log;

import java.util.Locale;

/**
 * 读通知栏转发两类内容：
 * 1. 微信（com.tencent.mm）
 * 2. 系统「信息」App 的短信通知 —— 作为 SMS 广播的兜底。
 *
 * 为什么需要第 2 条：部分 ROM 只把 SMS_RECEIVED 广播发给默认短信应用，
 * 第三方应用收不到；RCS/5G 消息更是完全不走 SMS 广播。
 * 这两类情况下短信通知仍会出现在通知栏，所以监听通知能补上。
 *
 * 两个坑：
 * 1. 服务连上时系统会把已存在的通知重放一遍，所以要丢掉太旧的通知，否则一开机就刷屏。
 * 2. 同一条通知被更新会再次回调，靠 key + 正文做一次去重。
 * 短信两条链路（广播 + 通知）之间靠正文 + 时间窗做跨链路去重，避免推两次。
 */
public class WeChatNotificationListener extends NotificationListenerService {

    private static final String TAG = "BarkRelay";
    private static final String WECHAT_PACKAGE = Config.WECHAT_PACKAGE;

    /** 包名 -> 应用名，避免每条通知都去查 PackageManager。 */
    private static final java.util.HashMap<String, String> LABEL_CACHE = new java.util.HashMap<>();

    /** 超过这个时间才认为是历史通知，直接丢弃。 */
    private static final long MAX_POST_AGE_MS = 60L * 1000L;
    /** 同一个通知 key + 相同正文，在这段时间内视为重复。 */
    private static final long DEDUP_WINDOW_MS = 120L * 1000L;

    /** 监听服务是否真正与系统连接（区别于“用户曾经授权过”）。 */
    private static volatile boolean connected = false;

    public static boolean isConnected() {
        return connected;
    }

    @Override
    public void onListenerConnected() {
        super.onListenerConnected();
        connected = true;
        Log.d(TAG, "notification listener connected");
    }

    @Override
    public void onListenerDisconnected() {
        super.onListenerDisconnected();
        connected = false;
        Log.d(TAG, "notification listener disconnected");
    }

    /**
     * 应用升级后服务可能处于“已授权但未连接”。请求系统重新绑定（API 24+）。
     * 不同 ROM 不一定成功，失败则由界面引导用户手动开关一次。
     */
    public static boolean requestRebind(Context ctx) {
        try {
            android.content.ComponentName cn = new android.content.ComponentName(
                    ctx.getPackageName(), WeChatNotificationListener.class.getName());
            NotificationListenerService.requestRebind(cn);
            return true;
        } catch (Exception e) {
            Log.w(TAG, "requestRebind failed", e);
            return false;
        }
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        if (sbn == null) {
            return;
        }
        Context ctx = getApplicationContext();
        if (ctx == null) {
            return;
        }
        // 未同意隐私说明前，不读取任何通知内容
        if (!Config.privacyAgreed(ctx)) {
            return;
        }
        String pkg = sbn.getPackageName();
        if (isSmsPackage(pkg)) {
            handleSmsNotification(ctx, sbn);
        } else if (Config.isRelayApp(ctx, pkg)) {
            handleAppNotification(ctx, sbn, pkg);
        } else if (!isIgnoredSource(pkg) && !isTooOld(sbn)) {
            // 没被识别成短信的来源记下来，设置页可以看到它的真实包名
            Config.recordNotifySource(ctx, pkg);
        }
    }

    // ---------------------------------------------------------------- 微信

    private void handleAppNotification(Context ctx, StatusBarNotification sbn, String pkg) {
        if (isTooOld(sbn)) {
            return;
        }

        Bundle extras = extrasOf(sbn);
        if (extras == null) {
            return;
        }

        String title = asText(extras.getCharSequence(Notification.EXTRA_TITLE));
        String text = asText(extras.getCharSequence(Notification.EXTRA_TEXT));

        // 大文本里往往是完整内容，摘要文本只有"2条新消息"时优先用大文本
        String big = asText(extras.getCharSequence(Notification.EXTRA_BIG_TEXT));
        if (!big.isEmpty() && big.length() >= text.length()) {
            text = big;
        }

        if (TextUtils.isEmpty(text)) {
            return;
        }
        // 只有微信有「正在运行」这类本体状态通知需要挡掉
        if (Config.WECHAT_PACKAGE.equals(pkg) && isSystemNoise(title, text)) {
            return;
        }
        if (isDuplicate(sbn.getKey(), text)) {
            Log.d(TAG, "skip duplicate notification " + pkg);
            return;
        }

        String appName = labelOf(pkg);
        if (TextUtils.isEmpty(title)) {
            title = appName;
        }
        if (text.length() > 500) {
            text = text.substring(0, 500) + "…";
        }
        BarkPusher.push(ctx, appName + " · " + title, text, null);
    }

    /** 取应用显示名，列表里逐个查 PackageManager 太慢，这里缓存一份。 */
    private String labelOf(String pkg) {
        String cached = LABEL_CACHE.get(pkg);
        if (cached != null) {
            return cached;
        }
        String label;
        try {
            android.content.pm.PackageManager pm = getPackageManager();
            android.content.pm.ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
            label = pm.getApplicationLabel(ai).toString();
        } catch (Exception e) {
            label = pkg;
        }
        // 缓存只用于减少 PackageManager 查询，加个上限防止长期运行后无界增长
        if (LABEL_CACHE.size() > 32) {
            LABEL_CACHE.clear();
        }
        LABEL_CACHE.put(pkg, label);
        return label;
    }

    /** 过滤微信本体的运行状态类通知，那个不是消息。 */
    private boolean isSystemNoise(String title, String text) {
        String combined = title + text;
        return combined.contains("正在运行")
                || combined.contains("微信已退出")
                || combined.contains("已在其他设备登录");
    }

    /** 上一条已转发通知的指纹。放内存，避免每条通知都写一次磁盘。 */
    private static String lastDedupKey = "";
    private static String lastDedupText = "";
    private static long lastDedupAt = 0L;

    private synchronized boolean isDuplicate(String key, String text) {
        if (key == null) {
            key = "";
        }
        long now = System.currentTimeMillis();
        boolean same = key.equals(lastDedupKey)
                && text.equals(lastDedupText)
                && (now - lastDedupAt) < DEDUP_WINDOW_MS;

        if (!same) {
            lastDedupKey = key;
            lastDedupText = text;
            lastDedupAt = now;
        }
        return same;
    }

    // ---------------------------------------------------------------- 短信兜底

    private void handleSmsNotification(Context ctx, StatusBarNotification sbn) {
        if (!Config.smsEnabled(ctx)) {
            return;
        }
        if (isTooOld(sbn)) {
            return;
        }

        Bundle extras = extrasOf(sbn);
        if (extras == null) {
            return;
        }

        String title = asText(extras.getCharSequence(Notification.EXTRA_TITLE));
        String text = asText(extras.getCharSequence(Notification.EXTRA_TEXT));

        String big = asText(extras.getCharSequence(Notification.EXTRA_BIG_TEXT));
        if (!big.isEmpty() && big.length() >= text.length()) {
            text = big;
        }

        if (TextUtils.isEmpty(text)) {
            return;
        }
        if (isSmsNoise(title, text)) {
            return;
        }
        // 锁屏时「信息」只显示「1条新信息」这类占位，点亮屏幕后才会换成完整正文并重发一次。
        // 占位本身没有转发价值，交给广播链路，这里直接丢掉。
        if (looksLikeSmsPlaceholder(text)) {
            Log.d(TAG, "skip sms placeholder");
            return;
        }
        // 广播链路可能已经推过同一条，这里按正文去重
        if (Config.isDuplicateBody(ctx, text)) {
            Log.d(TAG, "skip duplicate sms notification");
            return;
        }

        if (text.length() > 500) {
            text = text.substring(0, 500) + "…";
        }
        String from = TextUtils.isEmpty(title) ? "信息" : title;
        BarkPusher.push(ctx, "短信 · " + from, text, null);
    }

    /** 发送中/发送失败这类状态通知不是收到的短信。 */
    private boolean isSmsNoise(String title, String text) {
        String combined = title + text;
        return combined.contains("正在发送")
                || combined.contains("发送失败")
                || combined.contains("未送达")
                || combined.contains("草稿");
    }

    /**
     * 判断这条短信通知只是「占位」。锁屏上「信息」常显示成「1条新信息」「新消息」这类，
     * 点亮屏幕后才替换成带联系人和正文的完整通知。这类占位不推，等完整版或广播。
     */
    private boolean looksLikeSmsPlaceholder(String text) {
        String t = text.replaceAll("\\s+", "");
        if (t.length() > 12) {
            return false;
        }
        return t.contains("条新") || t.contains("新消息") || t.contains("新信息")
                || t.contains("未读") || t.length() < 6;
    }

    /** 用包名启发式判断是不是系统短信应用（各厂商命名不一致）。 */
    private boolean isSmsPackage(String pkg) {
        if (TextUtils.isEmpty(pkg)) {
            return false;
        }
        String lower = pkg.toLowerCase(Locale.US);
        // 覆盖 com.android.mms、com.android.mms.service、com.huawei.mms、
        // com.miui.smsextra、com.google.android.apps.messaging 等各家写法
        return lower.contains("mms")
                || lower.contains("messaging")
                || lower.contains("smsextra")
                || lower.contains(".sms")
                || lower.contains("smsapp");
    }

    /** 这些来源的通知只是噪音，记下来没有诊断价值。 */
    private static final String[] IGNORED_SOURCES = {
            "android", "com.android.systemui", "com.android.settings",
            "com.android.launcher", "com.dahn.barkrelay"
    };

    private boolean isIgnoredSource(String pkg) {
        for (String s : IGNORED_SOURCES) {
            if (s.equals(pkg)) {
                return true;
            }
        }
        return false;
    }

    // ---------------------------------------------------------------- 公共

    private boolean isTooOld(StatusBarNotification sbn) {
        long postTime = sbn.getPostTime();
        if (postTime <= 0) {
            Notification n = sbn.getNotification();
            postTime = (n != null && n.when > 0) ? n.when : 0L;
        }
        return postTime > 0 && System.currentTimeMillis() - postTime > MAX_POST_AGE_MS;
    }

    private Bundle extrasOf(StatusBarNotification sbn) {
        Notification notification = sbn.getNotification();
        if (notification == null || notification.extras == null) {
            return null;
        }
        return notification.extras;
    }

    private String asText(CharSequence cs) {
        if (cs == null) {
            return "";
        }
        return cs.toString().replace("\u0000", "").trim();
    }
}
