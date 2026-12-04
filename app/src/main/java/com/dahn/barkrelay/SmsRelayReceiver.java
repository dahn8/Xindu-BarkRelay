package com.dahn.barkrelay;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.telephony.SmsMessage;

/**
 * 收到新短信时把发件人和正文推到 Bark。
 * 注意：一条长短信会被拆成多个 PDU 放在同一个 Intent 里，这里合并成一条转发，
 * 否则 iPhone 上会出现好几条碎片。
 */
public class SmsRelayReceiver extends BroadcastReceiver {

    private static final String ACTION_SMS_RECEIVED = "android.provider.Telephony.SMS_RECEIVED";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !ACTION_SMS_RECEIVED.equals(intent.getAction())) {
            return;
        }
        // 用户还没同意隐私说明，就一条短信都不碰
        if (!Config.privacyAgreed(context)) {
            return;
        }
        // 广播到了就先记账，用来区分「广播没到」和「到了但没推出去」
        Config.saveSmsBroadcast(context, new java.text.SimpleDateFormat(
                "MM-dd HH:mm:ss", java.util.Locale.CHINA).format(new java.util.Date()));
        if (!Config.smsEnabled(context)) {
            return;
        }

        Bundle bundle = intent.getExtras();
        if (bundle == null) {
            return;
        }
        Object[] pdus = (Object[]) bundle.get("pdus");
        if (pdus == null || pdus.length == 0) {
            return;
        }
        String format = bundle.getString("format");

        String sender = null;
        StringBuilder body = new StringBuilder();
        for (Object raw : pdus) {
            if (!(raw instanceof byte[])) {
                continue;
            }
            SmsMessage msg = parse((byte[]) raw, format);
            if (msg == null) {
                continue;
            }
            if (sender == null || sender.isEmpty()) {
                String addr = msg.getDisplayOriginatingAddress();
                if (addr == null || addr.isEmpty()) {
                    addr = msg.getOriginatingAddress();
                }
                sender = addr;
            }
            String part = msg.getMessageBody();
            if (part != null) {
                body.append(part);
            }
        }

        if (body.length() == 0) {
            return;
        }

        String from = (sender == null || sender.isEmpty()) ? "未知号码" : sender;
        String text = body.toString().trim();
        String title = "短信 · " + from;
        // 通知链路可能先到，按正文去重，避免同一条短信推两次
        if (Config.isDuplicateBody(context, text)) {
            return;
        }
        if (text.length() > 500) {
            text = text.substring(0, 500) + "…";
        }
        BarkPusher.push(context, title, text, null);
    }

    private SmsMessage parse(byte[] pdu, String format) {
        try {
            return SmsMessage.createFromPdu(pdu, format);
        } catch (Exception e) {
            try {
                return SmsMessage.createFromPdu(pdu);
            } catch (Exception ignored) {
                return null;
            }
        }
    }
}
