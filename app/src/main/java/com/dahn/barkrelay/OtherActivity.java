package com.dahn.barkrelay;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.TextView;

/**
 * 设置页里的「其他」：关于信息，以及协议与两份清单的入口。
 */
public class OtherActivity extends Activity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ThemeUtil.apply(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_other);

        findViewById(R.id.backOther).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });

        String version = "2.7";
        try {
            version = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception ignored) {
        }
        ((TextView) findViewById(R.id.tvOtherVersion))
                .setText(getString(R.string.about_version, version));

        bind(R.id.rowAgreement, DocActivity.DOC_AGREEMENT);
        bind(R.id.rowPrivacy, DocActivity.DOC_PRIVACY);
        bind(R.id.rowDataList, DocActivity.DOC_DATA);
        bind(R.id.rowThirdParty, DocActivity.DOC_THIRD);
        bind(R.id.rowOpenSource, DocActivity.DOC_OPEN_SOURCE);
    }

    private void bind(int viewId, final String doc) {
        findViewById(viewId).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Intent intent = new Intent(OtherActivity.this, DocActivity.class);
                intent.putExtra(DocActivity.EXTRA_DOC, doc);
                startActivity(intent);
            }
        });
    }
}
