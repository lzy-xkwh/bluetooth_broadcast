package com.poersmart.charge;

import android.app.Activity;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Locale;

public class MainActivity extends Activity {
    private static final String PREFS = "poersmart_key";
    private static final int REQUEST_PERMISSIONS = 1001;
    private static final String PERMISSION_BLUETOOTH_ADVERTISE = "android.permission.BLUETOOTH_ADVERTISE";
    private static final String PERMISSION_BLUETOOTH_CONNECT = "android.permission.BLUETOOTH_CONNECT";
    private static final String PERMISSION_POST_NOTIFICATIONS = "android.permission.POST_NOTIFICATIONS";

    private EditText macInput;
    private EditText keyInput;
    private EditText autoBluetoothTriggerInput;
    private EditText xpengKeywordInput;
    private EditText xpengPackageInput;
    private CheckBox autoBluetoothCheck;
    private CheckBox autoXpengNotificationCheck;
    private CheckBox bluetoothCompatibleModeCheck;
    private Spinner deviceTypeSpinner;
    private TextView statusText;
    private TextView uuidText;
    private TextView savedConfigText;
    private Button unlockButton;
    private Button stopChargeButton;
    private Button stopBroadcastButton;
    private TextView updateStatusText;
    private Button updateInstallButton;
    private CheckBox autoUpdateCheck;
    private View focusAnchor;

    private BluetoothAdapter bluetoothAdapter;
    private boolean loadingPrefs;
    private boolean updateCheckRunning;
    private int selectedDeviceType = 0;

    @Override public void onCreate(Bundle bundle) {
        super.onCreate(bundle);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        BluetoothManager manager = (BluetoothManager) getSystemService(Context.BLUETOOTH_SERVICE);
        bluetoothAdapter = manager == null ? null : manager.getAdapter();

        buildUi();
        loadPrefs();
        clearInputFocus();
        requestRuntimePermissions();
        updateCapabilityStatus();
        startShortcutService();
    }

    private void buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(0xfff7f9fb);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(18), dp(20), dp(18), dp(24));
        root.setFocusable(true);
        root.setFocusableInTouchMode(true);
        focusAnchor = root;
        scroll.addView(root, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView title = new TextView(this);
        title.setText("桩小易蓝牙钥匙");
        title.setTextSize(22);
        title.setGravity(Gravity.CENTER_HORIZONTAL);
        title.setTextColor(0xff202124);
        root.addView(title, fullWidth());

        TextView hint = new TextView(this);
        hint.setText("保存充电桩信息后，可手动、小组件或车主 App 自动化通知触发 10 秒广播。");
        hint.setTextSize(14);
        hint.setTextColor(0xff5f6368);
        hint.setPadding(0, dp(12), 0, dp(18));
        root.addView(hint, fullWidth());

        root.addView(section("状态与操作"));

        statusText = new TextView(this);
        statusText.setTextSize(15);
        statusText.setTextColor(0xff202124);
        statusText.setPadding(dp(12), dp(12), dp(12), dp(12));
        statusText.setBackground(statusBackground(0xffffffff, 0xffdadce0));
        root.addView(statusText, fullWidth());

        uuidText = new TextView(this);
        uuidText.setTextSize(13);
        uuidText.setTextColor(0xff5f6368);
        uuidText.setTextIsSelectable(true);
        uuidText.setPadding(0, dp(8), 0, dp(4));
        root.addView(uuidText, fullWidth());

        unlockButton = new Button(this);
        unlockButton.setText("解锁/启动充电");
        unlockButton.setAllCaps(false);
        styleButton(unlockButton, 0xff1a73e8, 0xffffffff, 0xff1a73e8);
        unlockButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                requestServiceBroadcast(false);
            }
        });
        root.addView(unlockButton, buttonLayout());

        stopChargeButton = new Button(this);
        stopChargeButton.setText("停止充电");
        stopChargeButton.setAllCaps(false);
        styleButton(stopChargeButton, 0xfffbbc04, 0xff202124, 0xfffbbc04);
        stopChargeButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                requestServiceBroadcast(true);
            }
        });
        root.addView(stopChargeButton, buttonLayout());

        stopBroadcastButton = new Button(this);
        stopBroadcastButton.setText("停止广播");
        stopBroadcastButton.setAllCaps(false);
        styleButton(stopBroadcastButton, 0xffffffff, 0xffd93025, 0xfff4c7c3);
        stopBroadcastButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (startServiceAction(KeyBroadcastService.ACTION_STOP_BROADCAST)) {
                    statusText.setText("已请求停止广播，请查看通知栏状态");
                }
            }
        });
        root.addView(stopBroadcastButton, buttonLayout());

        Button checkButton = new Button(this);
        checkButton.setText("检测蓝牙广播能力");
        checkButton.setAllCaps(false);
        styleButton(checkButton, 0xffffffff, 0xff3c4043, 0xffdadce0);
        checkButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                updateCapabilityStatus();
            }
        });
        root.addView(checkButton, buttonLayout());

        Button shortcutButton = new Button(this);
        shortcutButton.setText("刷新常驻通知");
        shortcutButton.setAllCaps(false);
        styleButton(shortcutButton, 0xffffffff, 0xff3c4043, 0xffdadce0);
        shortcutButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                savePrefs();
                clearInputFocus();
                startShortcutService();
                toast("常驻通知已刷新");
            }
        });
        root.addView(shortcutButton, buttonLayout());

        root.addView(section("系统保活与权限（MagicOS 11）"));

        TextView keepAliveHint = new TextView(this);
        keepAliveHint.setText("MagicOS 11 对后台管控较严，建议按顺序完成以下四项：\n"
                + "1. 应用启动管理里关闭“自动管理”，打开“允许自启动 / 允许关联启动 / 允许后台活动”；\n"
                + "2. 电池优化设为“不允许”，并允许“闹钟和提醒”；\n"
                + "3. 通知管理里允许本应用通知，不要设为静默通知；\n"
                + "4. 在最近任务卡片下拉加锁。");
        keepAliveHint.setTextSize(13);
        keepAliveHint.setTextColor(0xff3c4043);
        keepAliveHint.setPadding(dp(12), dp(10), dp(12), dp(10));
        keepAliveHint.setBackground(statusBackground(0xffffffff, 0xffdadce0));
        root.addView(keepAliveHint, fullWidth());

        Button autoStartButton = new Button(this);
        autoStartButton.setText("打开自启动管理");
        autoStartButton.setAllCaps(false);
        styleButton(autoStartButton, 0xffffffff, 0xff3c4043, 0xffdadce0);
        autoStartButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                openAutoStartSettings();
            }
        });
        root.addView(autoStartButton, buttonLayout());

        Button batteryButton = new Button(this);
        batteryButton.setText("设置电池优化为不限制");
        batteryButton.setAllCaps(false);
        styleButton(batteryButton, 0xffffffff, 0xff3c4043, 0xffdadce0);
        batteryButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                openBatteryOptimizationSettings();
            }
        });
        root.addView(batteryButton, buttonLayout());

        Button exactAlarmButton = new Button(this);
        exactAlarmButton.setText("允许闹钟和提醒（后台自恢复）");
        exactAlarmButton.setAllCaps(false);
        styleButton(exactAlarmButton, 0xffffffff, 0xff3c4043, 0xffdadce0);
        exactAlarmButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                openExactAlarmSettings();
            }
        });
        root.addView(exactAlarmButton, buttonLayout());

        Button appNotificationButton = new Button(this);
        appNotificationButton.setText("打开本应用通知设置");
        appNotificationButton.setAllCaps(false);
        styleButton(appNotificationButton, 0xffffffff, 0xff3c4043, 0xffdadce0);
        appNotificationButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                openAppNotificationSettings();
            }
        });
        root.addView(appNotificationButton, buttonLayout());

        Button appDetailsButton = new Button(this);
        appDetailsButton.setText("打开应用详情页");
        appDetailsButton.setAllCaps(false);
        styleButton(appDetailsButton, 0xffffffff, 0xff3c4043, 0xffdadce0);
        appDetailsButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                openAppDetails();
            }
        });
        root.addView(appDetailsButton, buttonLayout());

        root.addView(section("充电桩信息"));

        macInput = new EditText(this);
        macInput.setHint("充电桩 MAC，例如 FCE892123456");
        macInput.setTextSize(16);
        macInput.setSingleLine(true);
        macInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        macInput.setFilters(new InputFilter[]{new InputFilter.AllCaps(), new InputFilter.LengthFilter(17)});
        root.addView(label("MAC"));
        root.addView(macInput, fullWidth());

        keyInput = new EditText(this);
        keyInput.setHint("可选 Key，32 位十六进制；没有就留空");
        keyInput.setTextSize(16);
        keyInput.setSingleLine(true);
        keyInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        keyInput.setFilters(new InputFilter[]{new InputFilter.AllCaps(), new InputFilter.LengthFilter(32)});
        root.addView(label("Key"));
        root.addView(keyInput, fullWidth());

        deviceTypeSpinner = new Spinner(this);
        ArrayAdapter<String> adapter = new ArrayAdapter<String>(this, android.R.layout.simple_spinner_item,
                new String[]{"普通/交流桩", "直流桩"});
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        deviceTypeSpinner.setAdapter(adapter);
        deviceTypeSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                selectedDeviceType = position;
                savePrefsIfReady();
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });
        root.addView(label("设备类型"));
        root.addView(deviceTypeSpinner, fullWidth());

        bluetoothCompatibleModeCheck = new CheckBox(this);
        bluetoothCompatibleModeCheck.setText("蓝牙兼容模式（推荐）");
        bluetoothCompatibleModeCheck.setTextSize(14);
        bluetoothCompatibleModeCheck.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                savePrefsIfReady();
            }
        });
        root.addView(bluetoothCompatibleModeCheck, fullWidth());

        savedConfigText = new TextView(this);
        savedConfigText.setTextSize(14);
        savedConfigText.setTextColor(0xff3c4043);
        savedConfigText.setPadding(dp(12), dp(10), dp(12), dp(10));
        savedConfigText.setBackground(statusBackground(0xffffffff, 0xffdadce0));
        LinearLayout.LayoutParams savedLp = fullWidth();
        savedLp.topMargin = dp(12);
        root.addView(savedConfigText, savedLp);

        Button saveConfigButton = new Button(this);
        saveConfigButton.setText("保存配置");
        saveConfigButton.setAllCaps(false);
        styleButton(saveConfigButton, 0xff1a73e8, 0xffffffff, 0xff1a73e8);
        saveConfigButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                savePrefsWithValidation();
            }
        });
        root.addView(saveConfigButton, buttonLayout());

        root.addView(section("自动触发"));

        autoBluetoothCheck = new CheckBox(this);
        autoBluetoothCheck.setText("连接车载蓝牙时自动解锁");
        autoBluetoothCheck.setTextSize(14);
        autoBluetoothCheck.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                savePrefsIfReady();
            }
        });
        root.addView(autoBluetoothCheck, fullWidth());

        autoBluetoothTriggerInput = new EditText(this);
        autoBluetoothTriggerInput.setHint("车载蓝牙名称/地址关键字；留空表示任意蓝牙连接");
        autoBluetoothTriggerInput.setTextSize(15);
        autoBluetoothTriggerInput.setSingleLine(true);
        autoBluetoothTriggerInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        root.addView(label("自动触发条件"));
        root.addView(autoBluetoothTriggerInput, fullWidth());

        autoXpengNotificationCheck = new CheckBox(this);
        autoXpengNotificationCheck.setText("自动化通知关键词自动解锁");
        autoXpengNotificationCheck.setTextSize(14);
        autoXpengNotificationCheck.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                savePrefsIfReady();
            }
        });
        root.addView(autoXpengNotificationCheck, fullWidth());

        xpengKeywordInput = new EditText(this);
        xpengKeywordInput.setHint("自动化通知关键词，例如 POER_UNLOCK_CHARGER");
        xpengKeywordInput.setTextSize(15);
        xpengKeywordInput.setSingleLine(true);
        xpengKeywordInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        root.addView(label("自动化通知关键词"));
        root.addView(xpengKeywordInput, fullWidth());

        xpengPackageInput = new EditText(this);
        xpengPackageInput.setHint("可选，来源 App 包名；留空不限制来源");
        xpengPackageInput.setTextSize(15);
        xpengPackageInput.setSingleLine(true);
        xpengPackageInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        root.addView(label("通知来源包名"));
        root.addView(xpengPackageInput, fullWidth());

        Button notificationAccessButton = new Button(this);
        notificationAccessButton.setText("打开通知使用权设置");
        notificationAccessButton.setAllCaps(false);
        styleButton(notificationAccessButton, 0xffffffff, 0xff1a73e8, 0xffd2e3fc);
        notificationAccessButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                savePrefs();
                try {
                    startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
                } catch (Exception e) {
                    toast("无法打开通知使用权设置：" + e.getMessage());
                }
            }
        });
        root.addView(notificationAccessButton, buttonLayout());

        root.addView(section("版本与自动更新"));

        updateStatusText = new TextView(this);
        updateStatusText.setTextSize(14);
        updateStatusText.setTextColor(0xff3c4043);
        updateStatusText.setPadding(dp(12), dp(10), dp(12), dp(10));
        updateStatusText.setBackground(statusBackground(0xffffffff, 0xffdadce0));
        root.addView(updateStatusText, fullWidth());

        autoUpdateCheck = new CheckBox(this);
        autoUpdateCheck.setText("打开 App 时自动检查更新（约 12 小时一次）");
        autoUpdateCheck.setTextSize(14);
        autoUpdateCheck.setChecked(UpdateManager.autoUpdateEnabled(this));
        autoUpdateCheck.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                UpdateManager.setAutoUpdateEnabled(MainActivity.this, isChecked);
            }
        });
        root.addView(autoUpdateCheck, fullWidth());

        Button updateCheckButton = new Button(this);
        updateCheckButton.setText("检查更新");
        updateCheckButton.setAllCaps(false);
        styleButton(updateCheckButton, 0xffffffff, 0xff1a73e8, 0xffd2e3fc);
        updateCheckButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                savePrefs();
                runUpdateCheck(true);
            }
        });
        root.addView(updateCheckButton, buttonLayout());

        updateInstallButton = new Button(this);
        updateInstallButton.setText("安装已下载的更新");
        updateInstallButton.setAllCaps(false);
        styleButton(updateInstallButton, 0xff1a73e8, 0xffffffff, 0xff1a73e8);
        updateInstallButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                UpdateManager.startInstall(MainActivity.this);
            }
        });
        root.addView(updateInstallButton, buttonLayout());

        setContentView(scroll);
        applyLightSystemBars();
        applyEdgeToEdgeInsets(scroll);
        root.requestFocus();
    }

    private TextView label(String text) {
        TextView label = new TextView(this);
        label.setText(text);
        label.setTextSize(13);
        label.setTextColor(0xff3c4043);
        label.setPadding(0, dp(10), 0, dp(3));
        return label;
    }

    private TextView section(String text) {
        TextView label = new TextView(this);
        label.setText(text);
        label.setTextSize(15);
        label.setTypeface(Typeface.DEFAULT_BOLD);
        label.setTextColor(0xff202124);
        label.setPadding(0, dp(18), 0, dp(6));
        return label;
    }

    private LinearLayout.LayoutParams fullWidth() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private LinearLayout.LayoutParams buttonLayout() {
        LinearLayout.LayoutParams lp = fullWidth();
        lp.topMargin = dp(10);
        return lp;
    }

    private void styleButton(Button button, int fillColor, int textColor, int strokeColor) {
        button.setTextColor(textColor);
        button.setTextSize(16);
        button.setMinHeight(dp(48));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(fillColor);
        bg.setCornerRadius(dp(8));
        bg.setStroke(dp(1), strokeColor);
        button.setBackground(bg);
    }

    private GradientDrawable statusBackground(int fillColor, int strokeColor) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(fillColor);
        bg.setCornerRadius(dp(8));
        bg.setStroke(dp(1), strokeColor);
        return bg;
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    private void clearInputFocus() {
        if (macInput != null) macInput.clearFocus();
        if (keyInput != null) keyInput.clearFocus();
        if (autoBluetoothTriggerInput != null) autoBluetoothTriggerInput.clearFocus();
        if (xpengKeywordInput != null) xpengKeywordInput.clearFocus();
        if (xpengPackageInput != null) xpengPackageInput.clearFocus();
        if (focusAnchor != null) focusAnchor.requestFocus();
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null && focusAnchor != null) {
            imm.hideSoftInputFromWindow(focusAnchor.getWindowToken(), 0);
        }
    }

    private void loadPrefs() {
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        migrateBluetoothModeDefault(prefs);
        loadingPrefs = true;
        try {
            macInput.setText(prefs.getString("mac", ""));
            keyInput.setText(prefs.getString("key", ""));
            autoBluetoothTriggerInput.setText(prefs.getString("autoBluetoothTrigger", ""));
            autoBluetoothCheck.setChecked(prefs.getBoolean("autoBluetooth", false));
            xpengKeywordInput.setText(prefs.getString("xpengKeyword", "POER_UNLOCK_CHARGER"));
            xpengPackageInput.setText(prefs.getString("xpengPackage", ""));
            autoXpengNotificationCheck.setChecked(prefs.getBoolean("autoXpengNotification", true));
            bluetoothCompatibleModeCheck.setChecked(prefs.getBoolean("bluetoothCompatibleMode", true));
            selectedDeviceType = prefs.getInt("deviceType", 0);
            deviceTypeSpinner.setSelection(selectedDeviceType);
        } finally {
            loadingPrefs = false;
        }
        updateSavedConfigText();
    }

    private void migrateBluetoothModeDefault(SharedPreferences prefs) {
        if (prefs.getBoolean("bluetoothModeDefaultMigrated", false)) return;
        prefs.edit()
                .putBoolean("bluetoothCompatibleMode", true)
                .putBoolean("bluetoothModeDefaultMigrated", true)
                .apply();
    }

    private void savePrefsIfReady() {
        if (!loadingPrefs) savePrefs();
    }

    private void savePrefs() {
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putString("mac", normalizeHex(macInput.getText().toString()))
                .putString("key", normalizeHex(keyInput.getText().toString()))
                .putBoolean("autoBluetooth", autoBluetoothCheck != null && autoBluetoothCheck.isChecked())
                .putString("autoBluetoothTrigger", autoBluetoothTriggerInput == null ? "" : autoBluetoothTriggerInput.getText().toString().trim())
                .putBoolean("autoXpengNotification", autoXpengNotificationCheck != null && autoXpengNotificationCheck.isChecked())
                .putString("xpengKeyword", xpengKeywordInput == null ? "POER_UNLOCK_CHARGER" : xpengKeywordInput.getText().toString().trim())
                .putString("xpengPackage", xpengPackageInput == null ? "" : xpengPackageInput.getText().toString().trim())
                .putBoolean("bluetoothCompatibleMode", bluetoothCompatibleModeCheck != null && bluetoothCompatibleModeCheck.isChecked())
                .putInt("deviceType", selectedDeviceType)
                .apply();
        updateSavedConfigText();
    }

    private void savePrefsWithValidation() {
        try {
            String mac = normalizeHex(macInput.getText().toString());
            String key = normalizeHex(keyInput.getText().toString());
            validateMac(mac);
            if (key.length() > 0) validateKey(key);
            savePrefs();
            clearInputFocus();
            toast("配置已保存");
        } catch (Exception e) {
            toast(e.getMessage());
        }
    }

    private void updateSavedConfigText() {
        if (savedConfigText == null) return;
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        String mac = normalizeHex(prefs.getString("mac", ""));
        String key = normalizeHex(prefs.getString("key", ""));
        int deviceType = prefs.getInt("deviceType", 0);
        String macText = mac.length() == 12 ? mac : "未设置";
        String keyText = key.length() == 32 ? "已保存" : "未填写";
        String typeText = deviceType == 1 ? "直流桩" : "普通/交流桩";
        boolean compatibleMode = prefs.getBoolean("bluetoothCompatibleMode", true);
        String modeText = compatibleMode ? "兼容模式" : "高强度模式（可能增加蓝牙异常/耗电风险）";
        savedConfigText.setText("已保存 MAC：" + macText + "\nKey：" + keyText + "，设备类型：" + typeText + "，蓝牙：" + modeText);
    }

    private void requestRuntimePermissions() {
        if (Build.VERSION.SDK_INT < 23) return;
        ArrayList<String> missing = new ArrayList<String>();
        if (Build.VERSION.SDK_INT >= 31) {
            if (!hasPermission(PERMISSION_BLUETOOTH_ADVERTISE)) missing.add(PERMISSION_BLUETOOTH_ADVERTISE);
            if (!hasPermission(PERMISSION_BLUETOOTH_CONNECT)) missing.add(PERMISSION_BLUETOOTH_CONNECT);
        }
        if (Build.VERSION.SDK_INT >= 33 && !hasPermission(PERMISSION_POST_NOTIFICATIONS)) {
            missing.add(PERMISSION_POST_NOTIFICATIONS);
        }
        if (!missing.isEmpty()) {
            requestPermissions(missing.toArray(new String[missing.size()]), REQUEST_PERMISSIONS);
        }
    }

    private void startShortcutService() {
        startServiceAction(KeyBroadcastService.ACTION_SHOW);
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        updateCapabilityStatus();
        startShortcutService();
    }

    private void updateCapabilityStatus() {
        String status;
        boolean ok = canAdvertise();
        if (!hasBluetoothRuntimePermissions()) {
            status = "不可用：请允许附近设备/蓝牙权限";
        } else if (bluetoothAdapter == null) {
            status = "不可用：设备没有蓝牙适配器";
        } else {
            try {
                if (!bluetoothAdapter.isEnabled()) {
                    status = "不可用：蓝牙未开启";
                } else if (Build.VERSION.SDK_INT < 21) {
                    status = "不可用：Android 版本过低，不支持 BLE 广播";
                } else if (!bluetoothAdapter.isMultipleAdvertisementSupported()) {
                    status = "不可用：此设备不支持 BLE 广播/Peripheral 模式";
                } else if (bluetoothAdapter.getBluetoothLeAdvertiser() == null) {
                    status = "不可用：无法获取 BLE 广播器";
                } else {
                    status = "可用：设备支持 BLE 广播";
                }
            } catch (SecurityException ignored) {
                status = "不可用：系统拒绝蓝牙权限，请重新授权";
                ok = false;
            }
        }
        status += "\n通知监听：" + (isNotificationListenerEnabled() ? "已授权" : "未授权");
        if (Build.VERSION.SDK_INT >= 33) {
            status += "，通知显示：" + (hasPermission(PERMISSION_POST_NOTIFICATIONS) ? "已允许" : "未允许");
        }
        status += "\n电池优化：" + (isIgnoringBatteryOptimizations() ? "已忽略（推荐）" : "仍受限（建议改为不允许）");
        if (Build.VERSION.SDK_INT >= 31) {
            status += "，精确闹钟：" + (canScheduleExactAlarms() ? "已允许" : "未允许（自恢复可能延后）");
        }
        status += "\n服务自恢复：已启用（" + NotificationWatchdogReceiver.intervalHours() + " 小时检查）";
        status += "，最近运行：" + recentServiceHeartbeat();
        String lastFailure = recentStartFailure();
        if (lastFailure != null) status += "\n最近后台启动异常：" + lastFailure;
        String lastNote = recentPref("lastStartNote", "lastStartNoteAt");
        if (lastNote != null) status += "\n后台启动降级：" + lastNote;
        String lastForeground = recentPref("lastForegroundError", "lastForegroundErrorAt");
        if (lastForeground != null) status += "\n最近前台服务异常：" + lastForeground;
        statusText.setText(status);
        unlockButton.setEnabled(ok);
        stopChargeButton.setEnabled(ok);
    }

    @Override protected void onResume() {
        super.onResume();
        if (statusText != null) updateCapabilityStatus();
        refreshUpdateSection(null);
        maybeAutoCheckUpdate();
    }

    private void refreshUpdateSection(String extraLine) {
        if (updateStatusText != null) {
            if (updateCheckRunning && (extraLine == null || extraLine.length() == 0)) {
                updateStatusText.setText("正在检查更新…");
                return;
            }
            StringBuilder sb = new StringBuilder();
            sb.append("当前版本：").append(UpdateManager.describeCurrentVersion(this));
            sb.append("\n最近检查：").append(UpdateManager.describeLastCheck(this));
            String pending = UpdateManager.pendingVersion(this);
            if (pending.length() > 0) {
                sb.append("\n已下载 ").append(pending).append("，点“安装已下载的更新”即可升级");
            }
            if (extraLine != null && extraLine.length() > 0) sb.append("\n").append(extraLine);
            updateStatusText.setText(sb.toString());
        }
        if (updateInstallButton != null) {
            updateInstallButton.setEnabled(UpdateManager.pendingVersion(this).length() > 0);
        }
    }

    private void maybeAutoCheckUpdate() {
        // 已经有下载好待安装的包时不再重复检查
        if (UpdateManager.pendingVersion(this).length() > 0) return;
        if (!UpdateManager.shouldAutoCheck(this)) return;
        runUpdateCheck(false);
    }

    private void runUpdateCheck(final boolean manual) {
        if (updateCheckRunning) {
            toast("正在检查更新…");
            return;
        }
        updateCheckRunning = true;
        if (updateStatusText != null) updateStatusText.setText("正在检查更新…");
        UpdateManager.checkForUpdate(this, new UpdateManager.Listener() {
            @Override public void onProgress(String message) {
                if (isFinishing() || isDestroyed()) return;
                if (updateStatusText != null) updateStatusText.setText(message);
            }

            @Override public void onFinished(boolean updateReady, String message) {
                updateCheckRunning = false;
                // 回调可能发生在页面已关闭之后，避免操作已销毁的界面
                if (isFinishing() || isDestroyed()) return;
                refreshUpdateSection(message);
                if (!manual) return;
                toast(message);
                if (updateReady) UpdateManager.startInstall(MainActivity.this);
            }
        });
    }

    private boolean isNotificationListenerEnabled() {
        try {
            String enabled = Settings.Secure.getString(getContentResolver(), "enabled_notification_listeners");
            if (enabled == null) return false;
            ComponentName mine = new ComponentName(this, XpengNotificationListenerService.class);
            String flat = mine.flattenToString();
            String shortFlat = mine.flattenToShortString();
            return enabled.contains(flat) || enabled.contains(shortFlat) || enabled.contains(getPackageName());
        } catch (Exception e) {
            return false;
        }
    }

    private String recentServiceHeartbeat() {
        long last = getSharedPreferences(PREFS, MODE_PRIVATE).getLong("lastServiceHeartbeatAt", 0L);
        if (last <= 0L) return "暂无记录";
        long elapsed = Math.max(0L, System.currentTimeMillis() - last);
        if (elapsed < 60000L) return "刚刚";
        long minutes = elapsed / 60000L;
        if (minutes < 60L) return minutes + " 分钟前";
        long hours = minutes / 60L;
        if (hours < 24L) return hours + " 小时前";
        return (hours / 24L) + " 天前";
    }

    private String recentStartFailure() {
        return recentPref("lastStartFailure", "lastStartFailureAt");
    }

    /** 读取 24 小时内写入的诊断信息，超过一天就不再打扰用户。 */
    private String recentPref(String key, String timeKey) {
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        String message = prefs.getString(key, "");
        long at = prefs.getLong(timeKey, 0L);
        if (message == null || message.length() == 0 || at <= 0L) return null;
        long elapsed = Math.max(0L, System.currentTimeMillis() - at);
        if (elapsed > 24L * 60L * 60L * 1000L) return null;
        long minutes = elapsed / 60000L;
        String when = minutes < 1L ? "刚刚" : (minutes < 60L ? minutes + " 分钟前" : (minutes / 60L) + " 小时前");
        return message + "（" + when + "）";
    }

    private boolean isIgnoringBatteryOptimizations() {
        if (Build.VERSION.SDK_INT < 23) return true;
        try {
            PowerManager powerManager = (PowerManager) getSystemService(Context.POWER_SERVICE);
            return powerManager != null && powerManager.isIgnoringBatteryOptimizations(getPackageName());
        } catch (RuntimeException e) {
            return false;
        }
    }

    private boolean canScheduleExactAlarms() {
        if (Build.VERSION.SDK_INT < 31) return true;
        try {
            android.app.AlarmManager alarmManager =
                    (android.app.AlarmManager) getSystemService(Context.ALARM_SERVICE);
            return alarmManager != null && alarmManager.canScheduleExactAlarms();
        } catch (RuntimeException e) {
            return false;
        }
    }

    /**
     * 打开系统/厂商的保活与权限页面。Android 11+ 有包可见性限制，
     * 荣耀的组件名需要在 AndroidManifest 的 queries 里声明后才能被解析到。
     */
    private boolean openFirstAvailable(Intent... candidates) {
        for (Intent intent : candidates) {
            if (intent == null) continue;
            try {
                if (intent.resolveActivity(getPackageManager()) == null) continue;
                startActivity(intent);
                return true;
            } catch (Exception ignored) {}
        }
        return false;
    }

    private void openAutoStartSettings() {
        savePrefs();
        Intent honor = new Intent().setComponent(new ComponentName("com.hihonor.systemmanager",
                "com.hihonor.systemmanager.startupmgr.ui.StartupNormalAppListActivity"));
        Intent honorAlt = new Intent().setComponent(new ComponentName("com.hihonor.systemmanager",
                "com.hihonor.systemmanager.appcontrol.activity.StartupAppControlActivity"));
        Intent huawei = new Intent().setComponent(new ComponentName("com.huawei.systemmanager",
                "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"));
        Intent details = appDetailsIntent();
        if (openFirstAvailable(honor, honorAlt, huawei)) {
            toast("请关闭“自动管理”，并打开自启动 / 关联启动 / 后台活动");
        } else if (openFirstAvailable(details)) {
            toast("请进入“应用启动管理”关闭自动管理并允许后台活动");
        } else {
            toast("无法打开启动管理，请手动进入 设置 → 应用 → 应用启动管理");
        }
    }

    private void openBatteryOptimizationSettings() {
        if (isIgnoringBatteryOptimizations()) {
            toast("当前已忽略电池优化");
            return;
        }
        Intent request = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                Uri.parse("package:" + getPackageName()));
        Intent list = new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS);
        if (!openFirstAvailable(request, list, appDetailsIntent())) {
            toast("无法打开电池优化设置，请手动进入 设置 → 电池 → 更多电池设置");
        }
    }

    private void openExactAlarmSettings() {
        if (Build.VERSION.SDK_INT < 31) {
            toast("当前系统不需要单独授权精确闹钟");
            return;
        }
        if (canScheduleExactAlarms()) {
            toast("已允许精确闹钟");
            return;
        }
        Intent request = new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                Uri.parse("package:" + getPackageName()));
        if (!openFirstAvailable(request, appDetailsIntent())) {
            toast("无法打开闹钟和提醒设置，请在应用详情页里允许“闹钟和提醒”");
        }
    }

    private void openAppNotificationSettings() {
        if (Build.VERSION.SDK_INT >= 26) {
            Intent intent = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName());
            if (openFirstAvailable(intent, appDetailsIntent())) return;
        }
        if (!openFirstAvailable(appDetailsIntent())) {
            toast("无法打开通知设置，请手动进入 设置 → 通知 → 应用通知管理");
        }
    }

    private void openAppDetails() {
        if (!openFirstAvailable(appDetailsIntent())) {
            toast("无法打开应用详情页");
        }
    }

    private Intent appDetailsIntent() {
        return new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:" + getPackageName()));
    }

    private void applyLightSystemBars() {
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                SystemBarsApi30.lightBars(getWindow());
            } else if (Build.VERSION.SDK_INT >= 23) {
                View decor = getWindow().getDecorView();
                decor.setSystemUiVisibility(decor.getSystemUiVisibility() | View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
            }
        } catch (RuntimeException ignored) {}
    }

    /** Android 15 起强制 edge-to-edge，内容会顶到状态栏/导航栏下面，这里按系统栏与输入法内边距留白。 */
    private void applyEdgeToEdgeInsets(final ScrollView target) {
        target.setClipToPadding(false);
        target.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
                if (Build.VERSION.SDK_INT >= 30) {
                    SystemBarsApi30.applyPadding(v, insets);
                } else {
                    v.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                            insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
                }
                return insets;
            }
        });
        target.requestApplyInsets();
    }

    /** Android 11+ 才存在的 WindowInsets/Insets API 放在内部类里，避免低版本设备加载校验问题。 */
    private static final class SystemBarsApi30 {
        static void applyPadding(View view, WindowInsets insets) {
            android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars()
                    | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
        }

        static void lightBars(Window window) {
            WindowInsetsController controller = window.getInsetsController();
            if (controller == null) return;
            controller.setSystemBarsAppearance(
                    WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                            | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
                    WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                            | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
        }
    }

    private boolean canAdvertise() {
        if (!hasBluetoothRuntimePermissions()) return false;
        try {
            return bluetoothAdapter != null
                    && bluetoothAdapter.isEnabled()
                    && Build.VERSION.SDK_INT >= 21
                    && bluetoothAdapter.isMultipleAdvertisementSupported()
                    && bluetoothAdapter.getBluetoothLeAdvertiser() != null;
        } catch (SecurityException ignored) {
            return false;
        }
    }

    private boolean hasBluetoothRuntimePermissions() {
        return Build.VERSION.SDK_INT < 31
                || (hasPermission(PERMISSION_BLUETOOTH_ADVERTISE)
                && hasPermission(PERMISSION_BLUETOOTH_CONNECT));
    }

    private boolean hasPermission(String permission) {
        return Build.VERSION.SDK_INT < 23
                || checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
    }

    private void requestServiceBroadcast(boolean stopCharge) {
        try {
            if (!canAdvertise()) {
                updateCapabilityStatus();
                toast("当前设备不能发 BLE 广播");
                return;
            }
            String mac = normalizeHex(macInput.getText().toString());
            String key = normalizeHex(keyInput.getText().toString());
            validateMac(mac);
            if (key.length() > 0) validateKey(key);
            if (stopCharge && key.length() == 32) {
                throw new Exception("带 Key 的设备暂不支持停充，操作已取消");
            }
            savePrefs();

            String action = stopCharge ? KeyBroadcastService.ACTION_STOP_CHARGE : KeyBroadcastService.ACTION_UNLOCK;
            if (!startServiceAction(action)) return;
            uuidText.setText("广播由后台服务执行，通知栏会同步显示状态。");
            statusText.setText("已请求" + (stopCharge ? "停止充电" : "解锁/启动") + "广播，10 秒后自动停止");
        } catch (Exception e) {
            String message = safeMessage(e);
            statusText.setText("失败：" + message);
            toast(message);
        }
    }

    private boolean startServiceAction(String action) {
        if (ServiceStart.start(this, action, "ui")) return true;
        statusText.setText("后台服务启动失败：系统拦截了本次启动，请检查自启动/电池优化设置");
        toast("后台服务启动失败");
        return false;
    }

    private static String normalizeHex(String value) {
        return value == null ? "" : value.replaceAll("[^0-9a-fA-F]", "").toUpperCase(Locale.US);
    }

    private static void validateMac(String mac) throws Exception {
        if (mac.length() != 12) throw new Exception("MAC 应为 12 位十六进制");
        if (!mac.matches("[0-9A-F]{12}")) throw new Exception("MAC 只能包含 0-9/A-F");
    }

    private static void validateKey(String key) throws Exception {
        if (key.length() != 32) throw new Exception("Key 应为 32 位十六进制");
        if (!key.matches("[0-9A-F]{32}")) throw new Exception("Key 只能包含 0-9/A-F");
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }

    private static String safeMessage(Throwable error) {
        String message = error.getMessage();
        return message == null || message.length() == 0 ? error.getClass().getSimpleName() : message;
    }
}
