package com.dahn.barkrelay;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.RadioGroup;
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
 * 唯一的活动界面：底部导航切换四个页面（状态 / 转发范围 / Bark 连接 / 设置）。
 * 全部用原生控件，不引第三方库；主题由代码 setTheme 决定，支持浅色、深色、跟随系统。
 */
public class MainActivity extends Activity {

    private static final int REQ_SMS = 1001;
    private static final int REQ_NOTIF = 1002;
    private static final String PERM_POST_NOTIFICATIONS = "android.permission.POST_NOTIFICATIONS";

    private static final int TAB_STATUS = 0;
    private static final int TAB_SCOPE = 1;
    private static final int TAB_CONNECT = 2;
    private static final int TAB_SETTINGS = 3;

    private int currentTab = TAB_STATUS;

    private View pageStatus, pageScope, pageConnect, pageSettings;
    private View[] tabItems;
    private TextView[] tabLabels;
    private ImageView[] tabIcons;

    /* 状态页 */
    private View dotSms, dotNls, dotBattery, dotService, dotNotif;
    private TextView btnSms, btnNls, btnBattery, btnService, btnNotif;
    private TextView tvSmsDebug, tvResult;

    /* 连接页 */
    private EditText etServer, etKey, etGroup;
    private TextView tvConnectResult;

    /* 范围页 */
    private ListView listApps;
    private EditText etSearch;
    private Switch swSms;
    private TextView tvCount;
    private final List<AppEntry> allApps = new ArrayList<>();
    private final List<AppEntry> shownApps = new ArrayList<>();
    private AppAdapter appAdapter;
    private boolean appsLoaded;

    /* 设置页 */
    private RadioGroup rgTheme;
    private boolean themeSyncing;
    /** 跳系统设置页时用来判断"是否真的切走了"。 */
    private boolean launchedSettings;
    private Switch swHideRecents;
    /** 主动跳系统设置/权限页/应用内二级页时置位，避免 onStop 误把任务移除。 */
    private boolean externalNav;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        applyTheme();
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        pageStatus = findViewById(R.id.pageStatus);
        pageScope = findViewById(R.id.pageScope);
        pageConnect = findViewById(R.id.pageConnect);
        pageSettings = findViewById(R.id.pageSettings);

        tabItems = new View[]{
                findViewById(R.id.tabStatus), findViewById(R.id.tabScope),
                findViewById(R.id.tabConnect), findViewById(R.id.tabSettings)};
        tabLabels = new TextView[]{
                findViewById(R.id.labelTabStatus), findViewById(R.id.labelTabScope),
                findViewById(R.id.labelTabConnect), findViewById(R.id.labelTabSettings)};
        tabIcons = new ImageView[]{
                findViewById(R.id.iconTabStatus), findViewById(R.id.iconTabScope),
                findViewById(R.id.iconTabConnect), findViewById(R.id.iconTabSettings)};

        initStatusPage();
        initConnectPage();
        initScopePage();
        initSettingsPage();
        bindTabs();

        setupPrivacyGate();
        fillConnectForm();
        // 主题切换会 recreate 重建，恢复到重建前所在的 tab，而不是写死回到状态页
        int initialTab = savedInstanceState != null
                ? savedInstanceState.getInt("active_tab", TAB_STATUS) : TAB_STATUS;
        selectTab(initialTab);
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt("active_tab", currentTab);
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        // 应用进入后台（UI 不可见）或系统内存吃紧时，释放应用图标这批最大的位图占用
        if (level >= TRIM_MEMORY_UI_HIDDEN || level == TRIM_MEMORY_RUNNING_LOW
                || level == TRIM_MEMORY_RUNNING_CRITICAL) {
            releaseAppIcons();
        }
    }

    @Override
    public void onLowMemory() {
        super.onLowMemory();
        releaseAppIcons();
    }

    /** 必须在 super.onCreate 之前调用，否则主题不生效。 */
    private void applyTheme() {
        ThemeUtil.apply(this);
    }

    private boolean isDarkTheme() {
        return ThemeUtil.isDark(this);
    }

    @Override
    protected void onResume() {
        super.onResume();
        externalNav = false;
        refreshStatus();
        refreshDiag();
        String result = Config.lastResult(this);
        tvConnectResult.setText(result.isEmpty() ? "还没有推送记录" : result);
    }

    @Override
    public void onBackPressed() {
        if (!Config.privacyAgreed(this)) {
            // 没同意就走，页面本身也不该被操作
            finish();
            return;
        }
        if (currentTab != TAB_STATUS) {
            selectTab(TAB_STATUS);
            return;
        }
        super.onBackPressed();
    }

    // ------------------------------------------------------------ 底部导航

    private void bindTabs() {
        for (int i = 0; i < tabItems.length; i++) {
            final int index = i;
            tabItems[i].setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    selectTab(index);
                }
            });
        }
    }

    /**
     * 首次启动的隐私确认。
     *
     * 只在用户点「同意」之后才写入标记并拉起常驻服务；点「不同意」直接结束界面。
     * 标记写进 prefs 之后就不再弹，界面也不再多问一次。
     */
    private void setupPrivacyGate() {
        final View overlay = findViewById(R.id.privacyOverlay);
        if (overlay == null) {
            ensureKeepAlive();
            return;
        }
        if (Config.privacyAgreed(this)) {
            overlay.setVisibility(View.GONE);
            ensureKeepAlive();
            return;
        }
        overlay.setVisibility(View.VISIBLE);
        // 落在遮罩上的点击直接吃掉，避免穿透到下层的页面控件
        overlay.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
            }
        });
        findViewById(R.id.btnPrivacyDeny).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finishAffinity();
            }
        });
        findViewById(R.id.btnPrivacyAgree).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Config.setPrivacyAgreed(MainActivity.this, true);
                overlay.setVisibility(View.GONE);
                ensureKeepAlive();
                Toast.makeText(MainActivity.this, "已记录你的确认，之后不再询问", Toast.LENGTH_SHORT).show();
            }
        });
    }

    /**
     * 主题色：四个色块，选中的那圈会加描边。
     * 色块用 GradientDrawable 现场画，不额外占资源，也能跟着明暗模式换深浅。
     */
    private void buildColorSwatches(LinearLayout host) {
        host.removeAllViews();
        final String[] keys = {Config.COLOR_TEAL, Config.COLOR_SKY, Config.COLOR_INDIGO,
                Config.COLOR_VIOLET, Config.COLOR_ROSE, Config.COLOR_CORAL,
                Config.COLOR_AMBER, Config.COLOR_GRAPHITE};
        final String[] names = {"青绿", "天蓝", "靛蓝", "紫罗兰", "玫红", "珊瑚", "琥珀", "石墨"};
        boolean dark = isDarkTheme();
        int[] tones = dark
                ? new int[]{0xFF7ED3BE, 0xFF82B6E6, 0xFF93A4F0, 0xFFB39DF0,
                            0xFFEC93BC, 0xFFF09683, 0xFFE8BC74, 0xFF9DAAB8}
                : new int[]{0xFF2FA48C, 0xFF3D8FD1, 0xFF5B73E8, 0xFF8B6EE8,
                            0xFFE06398, 0xFFE8705A, 0xFFD99A3E, 0xFF6B7B8C};
        String current = Config.themeColor(this);
        int primaryText = attrColor(R.attr.textPrimary);
        int secondaryText = attrColor(R.attr.textSecondary);

        LinearLayout row = null;
        for (int i = 0; i < keys.length; i++) {
            final String key = keys[i];
            boolean selected = key.equals(current);

            if (i % 4 == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
                if (i > 0) {
                    rowLp.topMargin = dp(12);
                }
                row.setLayoutParams(rowLp);
                host.addView(row);
            }

            LinearLayout cell = new LinearLayout(this);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
            cell.setLayoutParams(new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            int size = selected ? 46 : 38;
            View dot = new View(this);
            dot.setLayoutParams(new LinearLayout.LayoutParams(dp(size), dp(size)));
            if (selected) {
                // 选中：外环取本色 + 中间留一道卡片色的缝 + 实心芯，替换掉之前那圈黑描边
                LayerDrawable ring = new LayerDrawable(new Drawable[]{
                        ovalFill(tones[i]),
                        ovalFill(attrColor(R.attr.colorCard)),
                        ovalFill(tones[i])});
                ring.setLayerInset(1, dp(3), dp(3), dp(3), dp(3));
                ring.setLayerInset(2, dp(6), dp(6), dp(6), dp(6));
                dot.setBackground(ring);
            } else {
                dot.setBackground(ovalFill(tones[i]));
            }
            cell.addView(dot);

            TextView label = new TextView(this);
            label.setText(names[i]);
            label.setTextSize(11);
            label.setTextColor(selected ? primaryText : secondaryText);
            LinearLayout.LayoutParams labelLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            labelLp.topMargin = dp(6);
            label.setLayoutParams(labelLp);
            cell.addView(label);

            cell.setContentDescription(names[i]);
            cell.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (!key.equals(Config.themeColor(MainActivity.this))) {
                        Config.setThemeColor(MainActivity.this, key);
                        recreate();
                    }
                }
            });
            row.addView(cell);
        }
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    private GradientDrawable ovalFill(int color) {
        GradientDrawable shape = new GradientDrawable();
        shape.setShape(GradientDrawable.OVAL);
        shape.setColor(color);
        return shape;
    }

    private void selectTab(int index) {
        currentTab = index;
        pageStatus.setVisibility(index == TAB_STATUS ? View.VISIBLE : View.GONE);
        pageScope.setVisibility(index == TAB_SCOPE ? View.VISIBLE : View.GONE);
        pageConnect.setVisibility(index == TAB_CONNECT ? View.VISIBLE : View.GONE);
        pageSettings.setVisibility(index == TAB_SETTINGS ? View.VISIBLE : View.GONE);

        int brand = attrColor(R.attr.colorBrand);
        int secondary = attrColor(R.attr.textSecondary);
        for (int i = 0; i < tabItems.length; i++) {
            boolean selected = i == index;
            // 无背景块：选中只让图标和文字变成品牌色，未选中是次要灰
            tabLabels[i].setTextColor(selected ? brand : secondary);
            tabLabels[i].setTypeface(null, selected ? Typeface.BOLD : Typeface.NORMAL);
            tabIcons[i].setColorFilter(selected ? brand : secondary);
        }

        if (index == TAB_SCOPE && !appsLoaded) {
            loadAppsAsync();
        }
        clearInputFocus();
    }

    /** 从当前主题里取语义色，用于代码里动态着色。 */
    private int attrColor(int attr) {
        TypedValue value = new TypedValue();
        if (getTheme().resolveAttribute(attr, value, true)) {
            if (value.resourceId != 0) {
                return getColor(value.resourceId);
            }
            return value.data;
        }
        return 0xFF000000;
    }

    // ------------------------------------------------------------ 状态页

    private void initStatusPage() {
        dotSms = findViewById(R.id.dotSms);
        dotNls = findViewById(R.id.dotNls);
        dotBattery = findViewById(R.id.dotBattery);
        dotService = findViewById(R.id.dotService);
        dotNotif = findViewById(R.id.dotNotif);
        btnSms = findViewById(R.id.btnSms);
        btnNls = findViewById(R.id.btnNls);
        btnBattery = findViewById(R.id.btnBattery);
        btnService = findViewById(R.id.btnService);
        btnNotif = findViewById(R.id.btnNotif);
        tvSmsDebug = findViewById(R.id.tvSmsDebug);
        tvResult = findViewById(R.id.tvResult);

        btnSms.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (hasSmsPermission()) {
                    Toast.makeText(MainActivity.this, "短信权限已开启", Toast.LENGTH_SHORT).show();
                } else {
                    externalNav = true;
                    requestPermissions(new String[]{Manifest.permission.RECEIVE_SMS}, REQ_SMS);
                }
            }
        });

        btnNls.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                // 已授权但未连接：先尝试一键重新绑定，几秒后仍未连接再打开设置引导手动开关
                if (isNotificationListenerEnabled()
                        && !WeChatNotificationListener.isConnected()) {
                    boolean asked = WeChatNotificationListener.requestRebind(MainActivity.this);
                    Toast.makeText(MainActivity.this,
                            asked ? "正在重新绑定…" : "无法自动绑定，将打开设置，请手动关闭再打开",
                            Toast.LENGTH_SHORT).show();
                    btnNls.postDelayed(new Runnable() {
                        @Override
                        public void run() {
                            refreshStatus();
                            if (isNotificationListenerEnabled()
                                    && !WeChatNotificationListener.isConnected()) {
                                openNotificationListenerSettings();
                            }
                        }
                    }, 2500);
                } else {
                    openNotificationListenerSettings();
                }
            }
        });

        btnBattery.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openBatterySettings();
            }
        });

        btnService.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleKeepAlive();
            }
        });

        btnNotif.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (hasNotificationPermission()) {
                    openAppNotificationSettings();
                } else {
                    externalNav = true;
                    requestPermissions(new String[]{PERM_POST_NOTIFICATIONS}, REQ_NOTIF);
                }
            }
        });

        findViewById(R.id.btnTest).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (Config.key(MainActivity.this).isEmpty()) {
                    Toast.makeText(MainActivity.this, "先去「Bark 连接」填 Device Key", Toast.LENGTH_LONG).show();
                    selectTab(TAB_CONNECT);
                    return;
                }
                tvResult.setText("正在发送测试推送…");
                BarkPusher.push(MainActivity.this, "测试推送", "这是一条来自「信渡」的测试消息",
                        new BarkPusher.Callback() {
                            @Override
                            public void onResult(boolean ok, String detail) {
                                tvResult.setText(Config.lastResult(MainActivity.this));
                                Toast.makeText(MainActivity.this,
                                        ok ? "推送成功，去 iPhone 上看看" : "推送失败：" + detail,
                                        Toast.LENGTH_LONG).show();
                            }
                        });
            }
        });
    }

    private void refreshStatus() {
        boolean smsOk = hasSmsPermission();
        boolean batteryOk = isBatteryWhitelisted();
        boolean serviceOk = KeepAliveService.isRunning();
        boolean notifOk = hasNotificationPermission();

        applyRow(dotSms, btnSms, smsOk, "已授权", "去授权");
        // 通知使用权区分三态：未授权 / 已授权但未连接（应用升级后常见）/ 已连接
        boolean nlsGranted = isNotificationListenerEnabled();
        boolean nlsConnected = WeChatNotificationListener.isConnected();
        if (!nlsGranted) {
            dotNls.setBackgroundResource(R.drawable.dot_off);
            btnNls.setText(R.string.action_open);
        } else if (!nlsConnected) {
            dotNls.setBackgroundResource(R.drawable.dot_warn);
            btnNls.setText(R.string.action_rebind);
        } else {
            dotNls.setBackgroundResource(R.drawable.dot_ok);
            btnNls.setText("已开启");
        }
        applyRow(dotBattery, btnBattery, batteryOk, "已加入", "去设置");

        dotService.setBackgroundResource(serviceOk ? R.drawable.dot_ok : R.drawable.dot_off);
        btnService.setText(serviceOk ? R.string.action_stop : R.string.action_start);

        dotNotif.setBackgroundResource(notifOk ? R.drawable.dot_ok : R.drawable.dot_off);
        btnNotif.setText(notifOk ? R.string.action_set : R.string.action_grant);
    }

    private void applyRow(View dot, TextView action, boolean ok, String okText, String badText) {
        dot.setBackgroundResource(ok ? R.drawable.dot_ok : R.drawable.dot_off);
        action.setText(ok ? okText : badText);
    }

    private void refreshDiag() {
        String smsDbg = Config.lastSmsBroadcast(this);
        StringBuilder dbg = new StringBuilder();
        dbg.append(smsDbg.isEmpty()
                ? getString(R.string.sms_debug_none)
                : getString(R.string.sms_debug_latest, smsDbg));
        String sources = Config.notifySources(this);
        if (!sources.isEmpty()) {
            dbg.append("\n").append(getString(R.string.notify_src_latest, sources));
        }
        tvSmsDebug.setText(dbg.toString());

        String result = Config.lastResult(this);
        tvResult.setText(result.isEmpty() ? "还没有推送记录" : result);
    }

    private void toggleKeepAlive() {
        if (KeepAliveService.isRunning()) {
            Config.prefs(this).edit().putBoolean("keep_alive_on", false).apply();
            WatchdogJobService.cancel(this);
            KeepAliveService.stop(this);
            Toast.makeText(this, "已停止常驻服务", Toast.LENGTH_SHORT).show();
        } else {
            Config.prefs(this).edit().putBoolean("keep_alive_on", true).apply();
            KeepAliveService.start(this);
            WatchdogJobService.schedule(this);
            if (!hasNotificationPermission()) {
                externalNav = true;
                requestPermissions(new String[]{PERM_POST_NOTIFICATIONS}, REQ_NOTIF);
            }
            Toast.makeText(this, "已开启常驻服务", Toast.LENGTH_SHORT).show();
        }
        btnService.postDelayed(new Runnable() {
            @Override
            public void run() {
                refreshStatus();
            }
        }, 500);
    }

    /** 首次打开默认开启常驻服务；用户主动停过就不再自动拉起。 */
    private void ensureKeepAlive() {
        boolean firstLaunch = !Config.prefs(this).contains("keep_alive_on");
        if (firstLaunch) {
            Config.prefs(this).edit().putBoolean("keep_alive_on", true).apply();
        }
        if (Config.prefs(this).getBoolean("keep_alive_on", true) && !KeepAliveService.isRunning()) {
            KeepAliveService.start(this);
            WatchdogJobService.schedule(this);
        }
    }

    // ------------------------------------------------------------ 连接页

    private void initConnectPage() {
        etServer = findViewById(R.id.etServer);
        etKey = findViewById(R.id.etKey);
        etGroup = findViewById(R.id.etGroup);
        tvConnectResult = findViewById(R.id.tvConnectResult);

        View root = findViewById(R.id.connectRoot);
        root.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent event) {
                if (event.getAction() == MotionEvent.ACTION_DOWN) {
                    clearInputFocus();
                }
                return false;
            }
        });

        etGroup.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(TextView v, int actionId, android.view.KeyEvent event) {
                if (actionId == EditorInfo.IME_ACTION_DONE) {
                    clearInputFocus();
                    return true;
                }
                return false;
            }
        });

        findViewById(R.id.btnConnectSave).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                clearInputFocus();
                persistConnect();
                Toast.makeText(MainActivity.this, "已保存", Toast.LENGTH_SHORT).show();
                tvConnectResult.setText(Config.lastResult(MainActivity.this).isEmpty()
                        ? "还没有推送记录" : Config.lastResult(MainActivity.this));
            }
        });

        findViewById(R.id.btnConnectTest).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                clearInputFocus();
                persistConnect();
                if (Config.key(MainActivity.this).isEmpty()) {
                    Toast.makeText(MainActivity.this, "先填 Device Key 再测试", Toast.LENGTH_LONG).show();
                    return;
                }
                String warn = keyFormatWarning();
                if (warn != null) {
                    Toast.makeText(MainActivity.this, warn, Toast.LENGTH_LONG).show();
                }
                tvConnectResult.setText("正在发送测试推送…");
                BarkPusher.push(MainActivity.this, "测试推送", "这是一条来自「信渡」的测试消息",
                        new BarkPusher.Callback() {
                            @Override
                            public void onResult(boolean ok, String detail) {
                                tvConnectResult.setText(Config.lastResult(MainActivity.this));
                                Toast.makeText(MainActivity.this,
                                        ok ? "推送成功，去 iPhone 上看看" : "推送失败：" + detail,
                                        Toast.LENGTH_LONG).show();
                            }
                        });
            }
        });
    }

    private void fillConnectForm() {
        etServer.setText(Config.server(this));
        etKey.setText(Config.key(this));
        etGroup.setText(Config.group(this));
    }

    private void persistConnect() {
        Config.prefs(this).edit()
                .putString("server", etServer.getText().toString().trim())
                .putString("key", etKey.getText().toString().trim())
                .putString("group", etGroup.getText().toString().trim())
                .apply();
    }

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

    // ------------------------------------------------------------ 范围页

    private void initScopePage() {
        listApps = findViewById(R.id.listApps);
        etSearch = findViewById(R.id.etSearch);
        swSms = findViewById(R.id.swSms);
        tvCount = findViewById(R.id.tvCount);

        swSms.setChecked(Config.smsEnabled(this));
        appAdapter = new AppAdapter();
        listApps.setAdapter(appAdapter);

        View root = findViewById(R.id.pageScope);
        root.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent event) {
                if (event.getAction() == MotionEvent.ACTION_DOWN) {
                    clearInputFocus();
                }
                return false;
            }
        });

        listApps.setOnItemClickListener(new android.widget.AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(android.widget.AdapterView<?> parent, View view, int position, long id) {
                if (position < 0 || position >= shownApps.size()) {
                    return;
                }
                AppEntry entry = shownApps.get(position);
                entry.checked = !entry.checked;
                sortEntries(allApps);
                sortEntries(shownApps);
                appAdapter.notifyDataSetChanged();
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

        etSearch.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(TextView v, int actionId, android.view.KeyEvent event) {
                if (actionId == EditorInfo.IME_ACTION_DONE) {
                    clearInputFocus();
                    return true;
                }
                return false;
            }
        });

        findViewById(R.id.btnScopeSave).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                saveScope();
            }
        });

        updateCount();
    }

    /**
     * 释放已安装应用的图标与列表。应用进入后台或系统内存紧张时调用，
     * 避免在后台长期持有上百个图标位图。勾选状态已保存在 Config，重新加载不会丢。
     */
    private void releaseAppIcons() {
        if (!appsLoaded && allApps.isEmpty()) {
            return;
        }
        for (AppEntry entry : allApps) {
            entry.icon = null;
        }
        allApps.clear();
        shownApps.clear();
        appsLoaded = false;
        if (appAdapter != null) {
            appAdapter.notifyDataSetChanged();
        }
    }

    private void loadAppsAsync() {
        appsLoaded = true;
        new Thread(new Runnable() {
            @Override
            public void run() {
                final List<AppEntry> loaded = scanInstalledApps();
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        allApps.clear();
                        allApps.addAll(loaded);
                        shownApps.clear();
                        shownApps.addAll(allApps);
                        appAdapter.notifyDataSetChanged();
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

            sortEntries(result);
        } catch (Exception e) {
            e.printStackTrace();
        }
        return result;
    }

    /** 已勾选的应用置顶，组内再按名称拼音排序。 */
    private void sortEntries(List<AppEntry> list) {
        final Collator collator = Collator.getInstance(Locale.CHINA);
        Collections.sort(list, new Comparator<AppEntry>() {
            @Override
            public int compare(AppEntry a, AppEntry b) {
                if (a.checked != b.checked) {
                    return a.checked ? -1 : 1;
                }
                return collator.compare(a.label, b.label);
            }
        });
    }

    private void applyFilter(String raw) {
        String q = raw == null ? "" : raw.trim().toLowerCase(Locale.CHINA);
        shownApps.clear();
        if (q.isEmpty()) {
            shownApps.addAll(allApps);
        } else {
            for (AppEntry entry : allApps) {
                String label = entry.label == null ? "" : entry.label.toLowerCase(Locale.CHINA);
                String pkg = entry.pkg == null ? "" : entry.pkg.toLowerCase(Locale.CHINA);
                if (label.contains(q) || pkg.contains(q)) {
                    shownApps.add(entry);
                }
            }
        }
        sortEntries(shownApps);
        appAdapter.notifyDataSetChanged();
    }

    private void updateCount() {
        int n = 0;
        for (AppEntry entry : allApps) {
            if (entry.checked) {
                n++;
            }
        }
        tvCount.setText(getString(R.string.apps_count, n));
    }

    private void saveScope() {
        Set<String> selected = new LinkedHashSet<>();
        for (AppEntry entry : allApps) {
            if (entry.checked) {
                selected.add(entry.pkg);
            }
        }
        Config.setRelayApps(this, selected);
        Config.setSmsEnabled(this, swSms.isChecked());
        Toast.makeText(this, "已保存转发范围", Toast.LENGTH_SHORT).show();
    }

    static class AppEntry {
        String pkg;
        String label;
        Drawable icon;
        boolean checked;
    }

    private class AppAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return shownApps.size();
        }

        @Override
        public Object getItem(int position) {
            return shownApps.get(position);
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
            AppEntry entry = shownApps.get(position);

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

    // ------------------------------------------------------------ 设置页

    private void initSettingsPage() {
        rgTheme = findViewById(R.id.rgTheme);

        swHideRecents = findViewById(R.id.swHideRecents);
        if (swHideRecents != null) {
            swHideRecents.setChecked(Config.hideFromRecents(this));
            swHideRecents.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
                @Override
                public void onCheckedChanged(CompoundButton button, boolean checked) {
                    Config.setHideFromRecents(MainActivity.this, checked);
                }
            });
            View rowHide = findViewById(R.id.rowHideRecents);
            if (rowHide != null) {
                rowHide.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        swHideRecents.setChecked(!swHideRecents.isChecked());
                    }
                });
            }
        }

        LinearLayout swatches = findViewById(R.id.colorSwatches);
        if (swatches != null) {
            buildColorSwatches(swatches);
        }

        View rowOther = findViewById(R.id.rowOther);
        if (rowOther != null) {
            rowOther.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    externalNav = true;
                    startActivity(new Intent(MainActivity.this, OtherActivity.class));
                }
            });
        }

        themeSyncing = true;
        String mode = Config.themeMode(this);
        if (Config.THEME_DARK.equals(mode)) {
            rgTheme.check(R.id.rbDark);
        } else if (Config.THEME_LIGHT.equals(mode)) {
            rgTheme.check(R.id.rbLight);
        } else {
            rgTheme.check(R.id.rbSystem);
        }
        themeSyncing = false;

        rgTheme.setOnCheckedChangeListener(new RadioGroup.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(RadioGroup group, int checkedId) {
                if (themeSyncing) {
                    return;
                }
                String newMode;
                if (checkedId == R.id.rbLight) {
                    newMode = Config.THEME_LIGHT;
                } else if (checkedId == R.id.rbDark) {
                    newMode = Config.THEME_DARK;
                } else {
                    newMode = Config.THEME_SYSTEM;
                }
                Config.setThemeMode(MainActivity.this, newMode);
                recreate();
            }
        });

        View root = findViewById(R.id.settingsRoot);
        root.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent event) {
                if (event.getAction() == MotionEvent.ACTION_DOWN) {
                    clearInputFocus();
                }
                return false;
            }
        });

        findViewById(R.id.btnSettingsBattery).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openBatterySettings();
            }
        });

        findViewById(R.id.btnSysSettings).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openAppSettings();
            }
        });
    }

    // ------------------------------------------------------------ 公共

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
    }

    private boolean hasSmsPermission() {
        return checkSelfPermission(Manifest.permission.RECEIVE_SMS) == PackageManager.PERMISSION_GRANTED;
    }

    private boolean hasNotificationPermission() {
        if (Build.VERSION.SDK_INT < 33) {
            return true;
        }
        return checkSelfPermission(PERM_POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED;
    }

    private boolean isNotificationListenerEnabled() {
        try {
            String flat = Settings.Secure.getString(getContentResolver(), "enabled_notification_listeners");
            return flat != null && flat.contains(getPackageName() + "/");
        } catch (Exception e) {
            return false;
        }
    }

    private boolean isBatteryWhitelisted() {
        try {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            return pm != null && pm.isIgnoringBatteryOptimizations(getPackageName());
        } catch (Exception e) {
            return false;
        }
    }

    private void openNotificationListenerSettings() {
        externalNav = true;
        try {
            startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
        } catch (Exception e) {
            Toast.makeText(this, "打开通知使用权设置失败，请到系统设置里手动打开", Toast.LENGTH_LONG).show();
        }
    }

    private void openAppNotificationSettings() {
        externalNav = true;
        try {
            Intent intent = new Intent("android.settings.APP_NOTIFICATION_SETTINGS");
            intent.putExtra("android.provider.extra.APP_PACKAGE", getPackageName());
            startActivity(intent);
        } catch (Exception e) {
            openAppSettings();
        }
    }

    private void openAppSettings() {
        externalNav = true;
        try {
            Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + getPackageName()));
            startActivity(intent);
        } catch (Exception e) {
            Toast.makeText(this, "打开系统设置失败，请手动进入系统设置", Toast.LENGTH_LONG).show();
        }
    }

    /**
     * 电池优化设置的分级跳转。
     *
     * 这里有真实的坑：部分 ROM（尤其国产）会"接受"打开电池优化的 Intent，
     * 但页面上什么都不弹，用户看到的就是点了没反应。所以每试一级都等一下，
     * 如果 700ms 后我们还停在前台，就说明那一级没生效，自动降一级再试。
     */
    private void openBatterySettings() {
        if (isBatteryWhitelisted()) {
            Toast.makeText(this, "已经在电池优化白名单里了，不用再设", Toast.LENGTH_SHORT).show();
            return;
        }
        externalNav = true;
        Intent[] attempts = new Intent[]{
                new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                        Uri.parse("package:" + getPackageName())),
                new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
                new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + getPackageName()))
        };
        tryBatteryIntent(attempts, 0);
    }

    private void tryBatteryIntent(final Intent[] attempts, final int index) {
        if (index >= attempts.length) {
            Toast.makeText(this,
                    "系统里没有电池优化页面。请到 设置 → 电池 → 应用耗电管理，把「信渡」设为「不受限制」",
                    Toast.LENGTH_LONG).show();
            return;
        }
        boolean started;
        try {
            startActivity(attempts[index]);
            started = true;
        } catch (Exception e) {
            started = false;
        }
        if (!started) {
            tryBatteryIntent(attempts, index + 1);
            return;
        }
        launchedSettings = false;
        new android.os.Handler(getMainLooper()).postDelayed(new Runnable() {
            @Override
            public void run() {
                if (!launchedSettings && !isFinishing()) {
                    tryBatteryIntent(attempts, index + 1);
                }
            }
        }, 700);
    }

    @Override
    protected void onStop() {
        super.onStop();
        // 真正进入后台且开关开启时，把界面任务从最近应用移除；
        // 进程不结束，前台服务与常驻通知继续工作，转发不受影响。
        if (!externalNav && !isChangingConfigurations() && Config.hideFromRecents(this)) {
            try {
                finishAndRemoveTask();
            } catch (Exception e) {
                // 个别 ROM 不支持时静默忽略，不影响后台转发
            }
        }
    }

    @Override
    protected void onPause() {
        launchedSettings = true;
        super.onPause();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_SMS) {
            boolean granted = grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED;
            Toast.makeText(this, granted ? "短信权限已开启" : "没给短信权限，短信收不到", Toast.LENGTH_LONG).show();
            refreshStatus();
        } else if (requestCode == REQ_NOTIF) {
            refreshStatus();
        }
    }
}
