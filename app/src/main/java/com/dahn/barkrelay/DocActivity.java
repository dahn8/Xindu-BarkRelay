package com.dahn.barkrelay;

import android.app.Activity;
import android.os.Bundle;
import android.view.View;
import android.widget.TextView;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;

/**
 * 单独一个页面显示协议与清单的全文。
 * 正文放在 res/raw 里，改文案不用动代码，也避免了在 strings 里写超长转义。
 */
public class DocActivity extends Activity {

    public static final String EXTRA_DOC = "doc";

    public static final String DOC_AGREEMENT = "agreement";
    public static final String DOC_PRIVACY = "privacy";
    public static final String DOC_DATA = "data";
    public static final String DOC_THIRD = "third";
    public static final String DOC_OPEN_SOURCE = "open_source";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ThemeUtil.apply(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_doc);

        findViewById(R.id.backDoc).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });

        String doc = getIntent().getStringExtra(EXTRA_DOC);
        if (doc == null) {
            doc = DOC_AGREEMENT;
        }

        int rawId;
        int titleId;
        if (DOC_PRIVACY.equals(doc)) {
            rawId = R.raw.privacy_policy;
            titleId = R.string.row_privacy;
        } else if (DOC_DATA.equals(doc)) {
            rawId = R.raw.data_list;
            titleId = R.string.row_data_list;
        } else if (DOC_THIRD.equals(doc)) {
            rawId = R.raw.third_party;
            titleId = R.string.row_third_party;
        } else if (DOC_OPEN_SOURCE.equals(doc)) {
            rawId = R.raw.open_source;
            titleId = R.string.row_open_source;
        } else {
            rawId = R.raw.agreement;
            titleId = R.string.row_agreement;
        }

        ((TextView) findViewById(R.id.tvDocTitle)).setText(titleId);
        ((TextView) findViewById(R.id.tvDocBody)).setText(readRaw(rawId));
    }

    private String readRaw(int resId) {
        StringBuilder out = new StringBuilder();
        try {
            InputStream in = getResources().openRawResource(resId);
            BufferedReader reader = new BufferedReader(new InputStreamReader(in, "UTF-8"));
            String line;
            while ((line = reader.readLine()) != null) {
                out.append(line).append('\n');
            }
            reader.close();
        } catch (Exception e) {
            return "文档读取失败，请重新安装应用。";
        }
        return out.toString().trim();
    }
}
