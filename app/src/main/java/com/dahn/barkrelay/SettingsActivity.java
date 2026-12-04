package com.dahn.barkrelay;

import android.app.Activity;
import android.os.Bundle;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

/** 二级页：Bark 的服务器、Device Key、分组，以及从这里发测试推送。 */
public class SettingsActivity extends Activity {

    private EditText etServer, etKey, etGroup;
    private TextView tvResult;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);

        etServer = findViewById(R.id.etServer);
        etKey = findViewById(R.id.etKey);
        etGroup = findViewById(R.id.etGroup);
        tvResult = findViewById(R.id.tvResult);

        etServer.setText(Config.server(this));
        etKey.setText(Config.key(this));
        etGroup.setText(Config.group(this));

        findViewById(R.id.btnBack).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });

        findViewById(R.id.root).setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, android.view.MotionEvent event) {
                if (event.getAction() == android.view.MotionEvent.ACTION_DOWN) {
                    clearInputFocus();
                }
                return false;
            }
        });

        Button btnSave = findViewById(R.id.btnSave);
        btnSave.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                clearInputFocus();
                persist();
                Toast.makeText(SettingsActivity.this, "设置已保存", Toast.LENGTH_SHORT).show();
            }
        });

        Button btnTest = findViewById(R.id.btnTest);
        btnTest.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                clearInputFocus();
                persist();
                if (Config.key(SettingsActivity.this).isEmpty()) {
                    Toast.makeText(SettingsActivity.this, "先填 Device Key 再测试", Toast.LENGTH_LONG).show();
                    return;
                }
                String keyWarn = keyFormatWarning();
                if (keyWarn != null) {
                    Toast.makeText(SettingsActivity.this, keyWarn, Toast.LENGTH_LONG).show();
                }
                tvResult.setText("正在发送测试推送…");
                BarkPusher.push(SettingsActivity.this, "测试推送", "这是一条来自「信渡」的测试消息",
                        new BarkPusher.Callback() {
                            @Override
                            public void onResult(boolean ok, String detail) {
                                tvResult.setText(Config.lastResult(SettingsActivity.this));
                                Toast.makeText(SettingsActivity.this,
                                        ok ? "推送成功，去 iPhone 上看看" : "推送失败：" + detail,
                                        Toast.LENGTH_LONG).show();
                            }
                        });
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        String result = Config.lastResult(this);
        tvResult.setText(result.isEmpty() ? "还没有推送记录" : result);
    }

    private void persist() {
        Config.prefs(this).edit()
                .putString("server", etServer.getText().toString().trim())
                .putString("key", etKey.getText().toString().trim())
                .putString("group", etGroup.getText().toString().trim())
                .apply();
    }

    private void clearInputFocus() {
        View focus = getCurrentFocus();
        if (focus == null) {
            return;
        }
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.hideSoftInputFromWindow(focus.getWindowToken(), 0);
        }
        focus.clearFocus();
        View root = findViewById(R.id.root);
        if (root != null) {
            root.requestFocus();
        }
    }

    /**
     * 官方 key 是 22 位字母数字混合。填成 32 位纯十六进制这类格式时提醒一次，
     * 但不拦截发送 —— 自建 Bark 允许自定义 key。
     */
    private String keyFormatWarning() {
        String k = Config.key(this);
        if (k.isEmpty() || k.length() > 40) {
            return null;
        }
        if (k.matches("[A-Za-z0-9]{22}")) {
            return null;
        }
        return "这个 Device Key 不像 Bark 官方格式：官方是 22 位字母数字混合（例如 j300012fl9y0b5AW9g9Nsejb8P），"
                + "你现在填的是 " + k.length() + " 位。请回 iPhone 的 Bark 首页重新复制。";
    }
}
