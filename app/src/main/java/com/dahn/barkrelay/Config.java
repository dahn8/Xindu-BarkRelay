package com.dahn.barkrelay;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * 所有配置都放在一个 SharedPreferences 文件里，0 依赖、可随时被后台服务读取。
 */
public final class Config {

    private static final String FILE = "bark_relay";

    public static final String SERVER_DEFAULT = "https://api.day.app";
    public static final String LEVEL_DEFAULT = "timeSensitive";

    /** 已推送短信的保留时长。点亮屏幕后通知会被改写重发，需要比它更长的记忆。 */
    private static final long DEDUP_BODY_WINDOW_MS = 10L * 60L * 1000L;
    /** 同时记住最近几条短信正文，避免连续几条短信互相挤掉。 */
    private static final int DEDUP_BODY_KEEP = 6;

    /*
     * 下面这些是进程内缓存。通知每条都会回调，如果每次都去读/写 SharedPreferences，
     * 通知量一大就是持续的磁盘 IO 和 CPU 开销，这也是后台耗电的大头。
     */
    private static final Object LOCK = new Object();
    private static volatile java.util.Set<String> relayCache;
    private static volatile Boolean smsCache;
    /** 已上报过的通知来源包名，进程内同一个包名只落盘一次。 */
    private static final java.util.HashSet<String> REPORTED_SOURCES = new java.util.HashSet<>();
    /** 已推送过的短信正文，只放内存。 */
    private static final java.util.ArrayList<String> DEDUP_LOG = new java.util.ArrayList<>();

    private Config() {
    }

    public static SharedPreferences prefs(Context ctx) {
        return ctx.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    /**
     * 服务器地址。容忍三种手工输入错误：
     * 漏写 https://、结尾多一条斜杠、把 /push 也一起粘进来。
     */
    public static String server(Context ctx) {
        String raw = prefs(ctx).getString("server", SERVER_DEFAULT);
        raw = raw == null ? SERVER_DEFAULT : raw.trim();
        if (raw.isEmpty()) {
            raw = SERVER_DEFAULT;
        }
        if (!raw.startsWith("http://") && !raw.startsWith("https://")) {
            raw = "https://" + raw;
        }
        while (raw.endsWith("/")) {
            raw = raw.substring(0, raw.length() - 1);
        }
        if (raw.endsWith("/push")) {
            raw = raw.substring(0, raw.length() - 5);
            while (raw.endsWith("/")) {
                raw = raw.substring(0, raw.length() - 1);
            }
        }
        return raw;
    }

    /** Key 里混进空格/换行是复制时最常见的事故，这里直接清掉所有空白。 */
    public static String key(Context ctx) {
        return safe(prefs(ctx).getString("key", "")).replaceAll("\\s+", "");
    }

    public static String group(Context ctx) {
        return safe(prefs(ctx).getString("group", ""));
    }

    public static String sound(Context ctx) {
        return safe(prefs(ctx).getString("sound", ""));
    }

    public static String level(Context ctx) {
        String v = safe(prefs(ctx).getString("level", LEVEL_DEFAULT));
        return v.isEmpty() ? LEVEL_DEFAULT : v;
    }

    public static boolean archive(Context ctx) {
        return prefs(ctx).getBoolean("archive", true);
    }

    public static boolean smsEnabled(Context ctx) {
        Boolean c = smsCache;
        if (c == null) {
            c = prefs(ctx).getBoolean("sms_on", true);
            smsCache = c;
        }
        return c;
    }

    public static boolean wechatEnabled(Context ctx) {
        return prefs(ctx).getBoolean("wechat_on", true);
    }

    /**
     * 隐私说明是否已被用户明确同意。
     * 没同意之前，短信广播与通知监听都不处理任何内容——这比"只是弹个窗"更实在。
     */
    public static boolean privacyAgreed(Context ctx) {
        return prefs(ctx).getBoolean("privacy_agreed", false);
    }

    public static void setPrivacyAgreed(Context ctx, boolean agreed) {
        prefs(ctx).edit().putBoolean("privacy_agreed", agreed).apply();
    }

    public static final String WECHAT_PACKAGE = "com.tencent.mm";

    /* ---------------- 外观 ---------------- */

    public static final String THEME_SYSTEM = "system";
    public static final String THEME_LIGHT = "light";
    public static final String THEME_DARK = "dark";

    public static String themeMode(Context ctx) {
        String v = prefs(ctx).getString("theme_mode", THEME_SYSTEM);
        if (v == null || v.isEmpty()) {
            return THEME_SYSTEM;
        }
        return v;
    }

    public static void setThemeMode(Context ctx, String mode) {
        prefs(ctx).edit().putString("theme_mode", mode).apply();
    }

    public static final String COLOR_TEAL = "teal";
    public static final String COLOR_SKY = "sky";
    public static final String COLOR_INDIGO = "indigo";
    public static final String COLOR_VIOLET = "violet";
    public static final String COLOR_ROSE = "rose";
    public static final String COLOR_CORAL = "coral";
    public static final String COLOR_AMBER = "amber";
    public static final String COLOR_GRAPHITE = "graphite";

    public static String themeColor(Context ctx) {
        String v = prefs(ctx).getString("theme_color", COLOR_TEAL);
        return (v == null || v.isEmpty()) ? COLOR_TEAL : v;
    }

    public static void setThemeColor(Context ctx, String color) {
        prefs(ctx).edit().putString("theme_color", color).apply();
    }

    /**
     * 需要转发的应用包名集合。默认只有微信，其余由用户在“转发范围”里勾选。
     * 这个方法每条通知都会调用，所以结果缓存在内存里，只有配置变更时才失效。
     */
    public static java.util.Set<String> relayApps(Context ctx) {
        return new java.util.LinkedHashSet<>(relaySet(ctx));
    }

    private static java.util.Set<String> relaySet(Context ctx) {
        java.util.Set<String> cached = relayCache;
        if (cached != null) {
            return cached;
        }
        synchronized (LOCK) {
            if (relayCache != null) {
                return relayCache;
            }
            java.util.Set<String> out = new java.util.LinkedHashSet<>();
            SharedPreferences p = prefs(ctx);
            // 没配置过才给默认值；用户主动清空成空集合时要尊重这个选择
            if (p.contains("relay_apps")) {
                String raw = p.getString("relay_apps", "");
                if (raw != null) {
                    for (String s : raw.split(",")) {
                        String t = s.trim();
                        if (!t.isEmpty()) {
                            out.add(t);
                        }
                    }
                }
            } else {
                out.add(WECHAT_PACKAGE);
            }
            relayCache = out;
            return out;
        }
    }

    public static void setRelayApps(Context ctx, java.util.Set<String> apps) {
        StringBuilder sb = new StringBuilder();
        for (String s : apps) {
            if (sb.length() > 0) {
                sb.append(",");
            }
            sb.append(s);
        }
        prefs(ctx).edit().putString("relay_apps", sb.toString()).apply();
        synchronized (LOCK) {
            relayCache = new java.util.LinkedHashSet<>(apps);
        }
    }

    public static boolean isRelayApp(Context ctx, String pkg) {
        return pkg != null && relaySet(ctx).contains(pkg);
    }

    /** 短信开关单独存，因为它走的是广播而不是通知。 */
    public static void setSmsEnabled(Context ctx, boolean on) {
        smsCache = on;
        prefs(ctx).edit().putBoolean("sms_on", on).apply();
    }

    /**
     * 是否在进入后台时把任务从系统「最近应用」里移除。
     * 只移除界面任务，前台服务与常驻通知不受影响，进程仍在后台继续转发。
     */
    public static boolean hideFromRecents(Context ctx) {
        return prefs(ctx).getBoolean("hide_recents", false);
    }

    public static void setHideFromRecents(Context ctx, boolean on) {
        prefs(ctx).edit().putBoolean("hide_recents", on).apply();
    }

    public static void save(Context ctx, String server, String key, String group,
                            boolean smsOn, boolean wechatOn) {
        prefs(ctx).edit()
                .putString("server", server == null ? "" : server.trim())
                .putString("key", key == null ? "" : key.trim())
                .putString("group", group == null ? "" : group.trim())
                .putBoolean("sms_on", smsOn)
                .putBoolean("wechat_on", wechatOn)
                .apply();
    }

    /** 记录最近一次推送结果，供设置页展示，排查不上岛的原因。 */
    public static void saveResult(Context ctx, String text) {
        prefs(ctx).edit()
                .putString("last_result", text)
                .putLong("last_result_time", System.currentTimeMillis())
                .apply();
    }

    public static String lastResult(Context ctx) {
        return safe(prefs(ctx).getString("last_result", ""));
    }

    /**
     * 记录短信广播到达时间。用来区分两种失败：
     * 广播压根没到（权限/ROM 拦截），还是广播到了但转发没成功。
     */
    public static void saveSmsBroadcast(Context ctx, String stamp) {
        prefs(ctx).edit()
                .putString("last_sms_broadcast", stamp)
                .putLong("last_sms_time", System.currentTimeMillis())
                .apply();
    }

    public static String lastSmsBroadcast(Context ctx) {
        return safe(prefs(ctx).getString("last_sms_broadcast", ""));
    }

    /**
     * 记下最近出现过的通知来源包名（排除系统界面、本应用这类噪音）。
     * 短信转发不通时，靠它能看到「信息」App 的真实包名，不用再猜。
     */
    public static void recordNotifySource(Context ctx, String pkg) {
        if (pkg == null || pkg.isEmpty()) {
            return;
        }
        // 这里每条非目标通知都会进来，先在内存里挡一道，同一个包名进程内只写一次盘
        synchronized (REPORTED_SOURCES) {
            // 该集合只用于进程内去重，加上限防止长期运行后无界增长
            if (REPORTED_SOURCES.size() > 64) {
                REPORTED_SOURCES.clear();
            }
            if (!REPORTED_SOURCES.add(pkg)) {
                return;
            }
        }
        SharedPreferences p = prefs(ctx);
        String stored = p.getString("notify_sources", "");
        if (("," + stored + ",").contains("," + pkg + ",")) {
            return;
        }
        String joined = stored.isEmpty() ? pkg : stored + "," + pkg;
        String[] arr = joined.split(",");
        if (arr.length > 4) {
            StringBuilder sb = new StringBuilder();
            for (int i = arr.length - 4; i < arr.length; i++) {
                if (sb.length() > 0) {
                    sb.append(",");
                }
                sb.append(arr[i]);
            }
            joined = sb.toString();
        }
        p.edit().putString("notify_sources", joined).apply();
    }

    public static String notifySources(Context ctx) {
        return safe(prefs(ctx).getString("notify_sources", ""));
    }

    /**
     * 短信可能同时从两条链路到达（SMS 广播 + 信息 App 的通知）。
     * 两条链路的正文不保证逐字相同——通知常带「张三:」前缀、会折叠换行、
     * 或者加个 [标签]，严格比较就会漏判成两条。这里先归一化再比。
     */
    public static boolean isDuplicateBody(Context ctx, String body) {
        String key = dedupKey(body);
        if (key.isEmpty()) {
            return false;
        }
        long now = System.currentTimeMillis();
        synchronized (DEDUP_LOG) {
            boolean hit = false;
            java.util.Iterator<String> it = DEDUP_LOG.iterator();
            while (it.hasNext()) {
                String line = it.next();
                int sep = line.indexOf('|');
                long at;
                try {
                    at = Long.parseLong(line.substring(0, sep));
                } catch (Exception e) {
                    it.remove();
                    continue;
                }
                if (now - at > DEDUP_BODY_WINDOW_MS) {
                    it.remove();
                    continue;
                }
                if (!hit && similar(line.substring(sep + 1), key)) {
                    hit = true;
                }
            }
            if (!hit) {
                DEDUP_LOG.add(now + "|" + key);
                while (DEDUP_LOG.size() > DEDUP_BODY_KEEP) {
                    DEDUP_LOG.remove(0);
                }
            }
            return hit;
        }
    }

    /** 去掉空白、开头的 [标签] 和「名字:」前缀，只留下正文主体。 */
    private static String dedupKey(String body) {
        if (body == null) {
            return "";
        }
        String s = body.replaceAll("\\s+", "");
        s = s.replaceAll("^\\[[^\\]]{0,20}\\]", "");
        s = s.replaceAll("^[^:：]{1,12}[:：]", "");
        return s;
    }

    /** 归一化后完全相等、互相包含，或开头 20 字一致，都视为同一条。 */
    private static boolean similar(String a, String b) {
        if (a.equals(b)) {
            return true;
        }
        if (Math.min(a.length(), b.length()) < 6) {
            return false;
        }
        // 两条短信里的数字串都不一样（典型是两条不同验证码），一定不是同一条
        String digitsA = digits(a);
        String digitsB = digits(b);
        if (digitsA.length() >= 4 && digitsB.length() >= 4 && !digitsA.equals(digitsB)) {
            return false;
        }
        if (a.contains(b) || b.contains(a)) {
            return true;
        }
        String headA = a.substring(0, Math.min(20, a.length()));
        String headB = b.substring(0, Math.min(20, b.length()));
        return headA.equals(headB);
    }

    private static String digits(String s) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= '0' && c <= '9') {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    private static String safe(String s) {
        return s == null ? "" : s.trim();
    }
}
