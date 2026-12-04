package com.dahn.barkrelay;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.json.JSONObject;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ConnectException;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.UnknownHostException;
import java.nio.charset.Charset;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import javax.net.ssl.SSLException;

/**
 * 把一条消息 POST 到 Bark 的 /push 接口。
 *
 * 失败提示直接说人话：Bark 服务端的错误消息是英文的（比如 failed to get device token），
 * 用户看不懂也没法排查，这里翻译成可执行的下一步动作。
 */
public final class BarkPusher {

    private static final String TAG = "BarkRelay";
    private static final int TIMEOUT_CONNECT_MS = 10000;
    private static final int TIMEOUT_READ_MS = 15000;
    private static final int MAX_ATTEMPTS = 2;

    private static final ExecutorService POOL = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private BarkPusher() {
    }

    public interface Callback {
        void onResult(boolean ok, String detail);
    }

    public static void push(final Context ctx, final String title, final String body,
                            final Callback callback) {
        final Context app = ctx.getApplicationContext();
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                boolean ok = false;
                String detail;
                try {
                    detail = send(app, title, body);
                    ok = true;
                } catch (Exception e) {
                    detail = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                }
                Log.d(TAG, "push " + (ok ? "ok" : "fail") + ": " + detail);

                String stamp = new SimpleDateFormat("MM-dd HH:mm:ss", Locale.CHINA).format(new Date());
                Config.saveResult(app, (ok ? "成功 " : "失败 ") + stamp + " · " + detail);

                if (callback != null) {
                    final boolean fOk = ok;
                    final String fDetail = detail;
                    MAIN.post(new Runnable() {
                        @Override
                        public void run() {
                            callback.onResult(fOk, fDetail);
                        }
                    });
                }
            }
        });
    }

    private static String send(Context ctx, String title, String body) throws Exception {
        String deviceKey = Config.key(ctx);
        if (deviceKey.isEmpty()) {
            throw new IllegalStateException("还没填 Device Key");
        }
        // 没网就别试了：两次连接超时白等半分钟，还一直在唤醒网络模块
        if (!isOnline(ctx)) {
            throw new IOException("手机当前没有网络");
        }

        JSONObject json = new JSONObject();
        json.put("device_key", deviceKey);
        json.put("title", title == null ? "" : title);
        json.put("body", body == null ? "" : body);
        json.put("level", Config.level(ctx));
        json.put("isArchive", Config.archive(ctx) ? 1 : 0);

        String group = Config.group(ctx);
        if (!group.isEmpty()) {
            json.put("group", group);
        }
        String sound = Config.sound(ctx);
        if (!sound.isEmpty()) {
            json.put("sound", sound);
        }

        String endpoint = Config.server(ctx) + "/push";
        String resp = postJson(endpoint, json.toString());

        // HTTP 200 也可能是业务失败，必须再看 body 里的 code
        int code = 200;
        String message = "";
        try {
            JSONObject result = new JSONObject(resp);
            code = result.optInt("code", 200);
            message = result.optString("message", "");
        } catch (Exception ignored) {
            // 不是 JSON（比如自建服务的纯文本响应），按成功处理
        }
        if (code != 200) {
            throw new IOException(explainServerCode(code, message));
        }
        return message.isEmpty() ? "已送达" : message;
    }

    private static String postJson(String endpoint, String payload) throws IOException {
        IOException last = null;
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            try {
                return postOnce(endpoint, payload);
            } catch (IOException e) {
                last = e;
                // 参数类错误重试没意义，直接抛
                if (!isRetryable(e)) {
                    throw e;
                }
                if (attempt < MAX_ATTEMPTS) {
                    try {
                        Thread.sleep(400L);
                    } catch (InterruptedException ignored) {
                        Thread.currentThread().interrupt();
                    }
                }
            }
        }
        throw last == null ? new IOException("推送失败") : last;
    }

    /** 400/401/404 这类是配置问题，重试也不会有变化。 */
    private static boolean isRetryable(IOException e) {
        String msg = e.getMessage();
        if (msg == null) {
            return true;
        }
        return !(msg.contains("Device Key 无效")
                || msg.contains("认证失败")
                || msg.contains("地址不对")
                || msg.contains("服务器地址格式")
                || msg.contains("还没填 Device Key"));
    }

    private static String postOnce(String endpoint, String payload) throws IOException {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(endpoint);
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setConnectTimeout(TIMEOUT_CONNECT_MS);
            conn.setReadTimeout(TIMEOUT_READ_MS);
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            conn.setRequestProperty("Accept", "application/json");

            OutputStream os = conn.getOutputStream();
            try {
                os.write(payload.getBytes(Charset.forName("UTF-8")));
                os.flush();
            } finally {
                closeQuietly(os);
            }

            int status = conn.getResponseCode();
            InputStream is = (status >= 200 && status < 300) ? conn.getInputStream() : conn.getErrorStream();
            String text = readAll(is);
            if (status < 200 || status >= 300) {
                throw new IOException(explainHttpStatus(status, text));
            }
            return text;
        } catch (UnknownHostException e) {
            throw new IOException("找不到服务器域名：检查「服务器地址」是否输对，以及手机是否联网");
        } catch (ConnectException e) {
            throw new IOException("连不上 Bark 服务器：检查网络，或服务器地址端口是否正确");
        } catch (SocketTimeoutException e) {
            throw new IOException("连接 Bark 超时：检查网络，公司网络或代理可能拦了 HTTPS");
        } catch (SSLException e) {
            throw new IOException("HTTPS 证书校验失败：自建服务器请确认证书有效");
        } catch (IOException e) {
            String raw = e.getMessage();
            if (raw != null && raw.startsWith("no protocol")) {
                throw new IOException("服务器地址格式不对：需要以 http:// 或 https:// 开头");
            }
            throw e;
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    /** 有网才发，省电，也免得无网时空等两次超时。 */
    private static boolean isOnline(Context ctx) {
        try {
            ConnectivityManager cm = (ConnectivityManager) ctx.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) {
                return true;
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                Network network = cm.getActiveNetwork();
                if (network == null) {
                    return false;
                }
                NetworkCapabilities caps = cm.getNetworkCapabilities(network);
                return caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
            }
            return true;
        } catch (Exception e) {
            return true;
        }
    }

    private static String explainHttpStatus(int status, String body) {
        String msg = extractMessage(body);
        String lower = msg.toLowerCase(Locale.ROOT);
        if (status == 400) {
            if (lower.contains("device token")) {
                return "Device Key 无效：服务端查不到这个 key，回 Bark App 首页重新复制一遍";
            }
            if (lower.contains("apns")) {
                return "iPhone 端还没注册推送：先在 iPhone 上打开一次 Bark，确认通知权限已开启";
            }
            return "服务端拒绝请求(400)" + (msg.isEmpty() ? "" : "：" + msg);
        }
        if (status == 401 || status == 403) {
            return "认证失败(" + status + ")：检查 Device Key 和服务器地址";
        }
        if (status == 404) {
            return "地址不对(404)：服务器地址只需填到域名，不要带 /push 后缀";
        }
        if (status >= 500) {
            return "Bark 服务端异常(" + status + ")：等几分钟再试";
        }
        return "HTTP " + status + (msg.isEmpty() ? "" : "：" + msg);
    }

    private static String explainServerCode(int code, String message) {
        String lower = message == null ? "" : message.toLowerCase(Locale.ROOT);
        if (lower.contains("device token")) {
            return "Device Key 无效：服务端查不到这个 key，回 Bark App 首页重新复制一遍";
        }
        if (lower.contains("apns")) {
            return "iPhone 端还没注册推送：先在 iPhone 上打开一次 Bark，确认通知权限已开启";
        }
        if (code == 401 || code == 403) {
            return "认证失败(" + code + ")：检查 Device Key 和服务器地址";
        }
        if (code >= 500) {
            return "Bark 服务端异常(" + code + ")：等几分钟再试";
        }
        return "服务端返回错误(" + code + ")"
                + (message == null || message.isEmpty() ? "" : "：" + message);
    }

    private static String extractMessage(String body) {
        if (body == null || body.isEmpty()) {
            return "";
        }
        try {
            JSONObject o = new JSONObject(body);
            return o.optString("message", "");
        } catch (Exception e) {
            return shorten(body);
        }
    }

    private static String readAll(InputStream is) throws IOException {
        if (is == null) {
            return "";
        }
        try {
            StringBuilder sb = new StringBuilder();
            byte[] buf = new byte[1024];
            int n;
            while ((n = is.read(buf)) != -1) {
                sb.append(new String(buf, 0, n, Charset.forName("UTF-8")));
            }
            return sb.toString();
        } finally {
            closeQuietly(is);
        }
    }

    private static void closeQuietly(java.io.Closeable c) {
        if (c == null) {
            return;
        }
        try {
            c.close();
        } catch (IOException ignored) {
        }
    }

    private static String shorten(String s) {
        if (s == null) {
            return "";
        }
        s = s.replace("\n", " ").replace("\r", " ").trim();
        return s.length() > 160 ? s.substring(0, 160) : s;
    }
}
