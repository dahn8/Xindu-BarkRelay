package com.dahn.barkrelay;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 二级页：列出本机所有已安装应用，由用户勾选要转发哪些。
 * 短信单独一行 —— 它走的是广播，不是通知。
 */
public class AppPickerActivity extends Activity {

    static class AppEntry {
        String pkg;
        String label;
        Drawable icon;
        boolean checked;
    }

    private final List<AppEntry> all = new ArrayList<>();
    private final List<AppEntry> shown = new ArrayList<>();

    private ListView listApps;
    private EditText etSearch;
    private Switch swSms;
    private TextView tvCount;
    private AppAdapter adapter;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_apps);

        listApps = findViewById(R.id.listApps);
        etSearch = findViewById(R.id.etSearch);
        swSms = findViewById(R.id.swSms);
        tvCount = findViewById(R.id.tvCount);

        swSms.setChecked(Config.smsEnabled(this));

        adapter = new AppAdapter();
        listApps.setAdapter(adapter);

        findViewById(R.id.btnBack).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });

        findViewById(R.id.btnSave).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                saveAndFinish();
            }
        });

        listApps.setOnItemClickListener(new android.widget.AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(android.widget.AdapterView<?> parent, View view, int position, long id) {
                if (position < 0 || position >= shown.size()) {
                    return;
                }
                AppEntry entry = shown.get(position);
                entry.checked = !entry.checked;
                adapter.notifyDataSetChanged();
                updateCount();
            }
        });

        etSearch.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                applyFilter(s == null ? "" : s.toString());
            }
        });

        loadAppsAsync();
        updateCount();
    }

    @Override
    protected void onDestroy() {
        // 列表里为每个应用都缓存了 Drawable，退出时清掉，别让图标占着内存
        if (listApps != null) {
            listApps.setAdapter(null);
        }
        all.clear();
        shown.clear();
        super.onDestroy();
    }

    /** 枚举已安装应用在百来个包时会有明显耗时，放到后台线程做。 */
    private void loadAppsAsync() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                List<AppEntry> loaded = scanInstalledApps();
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        all.clear();
                        all.addAll(loaded);
                        shown.clear();
                        shown.addAll(all);
                        adapter.notifyDataSetChanged();
                        updateCount();
                    }
                });
            }
        }).start();
    }

    private List<AppEntry> scanInstalledApps() {
        List<AppEntry> result = new ArrayList<>();
        try {
            PackageManager pm = getPackageManager();
            Intent main = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
            List<ResolveInfo> infos = pm.queryIntentActivities(main, 0);

            Set<String> selected = Config.relayApps(this);
            Set<String> seen = new HashSet<>();

            for (ResolveInfo info : infos) {
                if (info.activityInfo == null) {
                    continue;
                }
                ApplicationInfo ai = info.activityInfo.applicationInfo;
                if (ai == null) {
                    continue;
                }
                String pkg = ai.packageName;
                if (getPackageName().equals(pkg) || !seen.add(pkg)) {
                    continue;
                }
                AppEntry entry = new AppEntry();
                entry.pkg = pkg;
                try {
                    entry.label = ai.loadLabel(pm).toString();
                } catch (Exception e) {
                    entry.label = pkg;
                }
                try {
                    entry.icon = ai.loadIcon(pm);
                } catch (Exception ignored) {
                }
                entry.checked = selected.contains(pkg);
                result.add(entry);
            }

            final Collator collator = Collator.getInstance(Locale.CHINA);
            Collections.sort(result, new Comparator<AppEntry>() {
                @Override
                public int compare(AppEntry a, AppEntry b) {
                    return collator.compare(a.label, b.label);
                }
            });
        } catch (Exception e) {
            e.printStackTrace();
        }
        return result;
    }

    private void applyFilter(String raw) {
        String q = raw == null ? "" : raw.trim().toLowerCase(Locale.CHINA);
        shown.clear();
        if (q.isEmpty()) {
            shown.addAll(all);
        } else {
            for (AppEntry entry : all) {
                String label = entry.label == null ? "" : entry.label.toLowerCase(Locale.CHINA);
                String pkg = entry.pkg == null ? "" : entry.pkg.toLowerCase(Locale.CHINA);
                if (label.contains(q) || pkg.contains(q)) {
                    shown.add(entry);
                }
            }
        }
        adapter.notifyDataSetChanged();
    }

    private void updateCount() {
        int n = 0;
        for (AppEntry entry : all) {
            if (entry.checked) {
                n++;
            }
        }
        tvCount.setText(getString(R.string.apps_count, n));
    }

    private void saveAndFinish() {
        Set<String> selected = new LinkedHashSet<>();
        for (AppEntry entry : all) {
            if (entry.checked) {
                selected.add(entry.pkg);
            }
        }
        Config.setRelayApps(this, selected);
        Config.setSmsEnabled(this, swSms.isChecked());
        Toast.makeText(this, "已保存转发范围", Toast.LENGTH_SHORT).show();
        finish();
    }

    private class AppAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return shown.size();
        }

        @Override
        public Object getItem(int position) {
            return shown.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            if (convertView == null) {
                convertView = getLayoutInflater().inflate(R.layout.item_app, parent, false);
            }
            AppEntry entry = shown.get(position);

            TextView name = convertView.findViewById(R.id.tvName);
            TextView pkg = convertView.findViewById(R.id.tvPkg);
            ImageView icon = convertView.findViewById(R.id.ivIcon);
            CheckBox check = convertView.findViewById(R.id.cbCheck);

            name.setText(entry.label);
            pkg.setText(entry.pkg);
            icon.setImageDrawable(entry.icon);
            check.setChecked(entry.checked);
            return convertView;
        }
    }
}
