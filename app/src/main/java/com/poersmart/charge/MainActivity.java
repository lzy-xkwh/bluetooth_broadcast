package com.poersmart.charge;

import android.app.Activity;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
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
    private TextView actionText;
    private TextView savedConfigText;
    private Button unlockButton;
    private Button stopChargeButton;
    private Button stopBroadcastButton;
    private TextView updateStatusText;
    private Button updateInstallButton;
    private Button updateDownloadButton;
    private CheckBox autoUpdateCheck;
    private CheckBox autoInstallCheck;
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
        title.setPadding(0, 0, 0, dp(14));
        root.addView(title, fullWidth());

        root.addView(section("状态与操作"));

        statusText = new TextView(this);
        statusText.setTextSize(15);
        statusText.setTextColor(0xff202124);
        statusText.setPadding(dp(12), dp(12), dp(12), dp(12));
        statusText.setBackground(statusBackground(0xffffffff, 0xffdadce0));
        root.addView(statusText, fullWidth());

        actionText = new TextView(this);
        actionText.setTextSize(13);
        actionText.setTextColor(0xff5f6368);
        actionText.setPadding(0, dp(8), 0, dp(2));
        root.addView(actionText, fullWidth());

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
                    actionText.setText("已请求停止广播，请查看通知栏状态");
                }
            }
        });
        root.addView(stopBroadcastButton, buttonLayout());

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

        autoInstallCheck = new CheckBox(this);
        autoInstallCheck.setText("自动下载并安装更新（默认关闭，由你决定是否更新）");
        autoInstallCheck.setTextSize(14);
        autoInstallCheck.setChecked(UpdateManager.autoInstallEnabled(this));
        autoInstallCheck.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                UpdateManager.setAutoInstallEnabled(MainActivity.this, isChecked);
            }
        });
        root.addView(autoInstallCheck, fullWidth());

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

        updateDownloadButton = new Button(this);
        updateDownloadButton.setText("下载更新");
        updateDownloadButton.setAllCaps(false);
        styleButton(updateDownloadButton, 0xffffffff, 0xff1a73e8, 0xffd2e3fc);
        updateDownloadButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                runUpdateDownload(true);
            }
        });
        root.addView(updateDownloadButton, buttonLayout());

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

        Button helpButton = new Button(this);
        helpButton.setText("帮助与诊断");
        helpButton.setAllCaps(false);
        styleButton(helpButton, 0xffffffff, 0xff3c4043, 0xffdadce0);
        helpButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                savePrefs();
                clearInputFocus();
                startActivity(new Intent(MainActivity.this, HelpActivity.class));
            }
        });
        LinearLayout.LayoutParams helpLp = buttonLayout();
        helpLp.topMargin = dp(24);
        root.addView(helpButton, helpLp);

        setContentView(scroll);
        Ui.applyLightSystemBars(this);
        Ui.applyEdgeToEdgeInsets(scroll);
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
        boolean ok = canAdvertise();
        StringBuilder sb = new StringBuilder();
        sb.append("蓝牙广播：").append(ok ? "可用" : Diag.capabilitySummary(this));
        sb.append("\n通知监听：").append(Diag.isNotificationListenerEnabled(this) ? "已授权" : "未授权");
        if (Build.VERSION.SDK_INT >= 33) {
            sb.append("　通知显示：").append(hasPermission(PERMISSION_POST_NOTIFICATIONS) ? "已允许" : "未允许");
        }
        sb.append("\n后台自恢复：已启用");
        sb.append("　保活：").append(Diag.keepAliveReady(this) ? "已完成" : "未完成（见帮助与诊断）");
        statusText.setText(sb.toString());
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
            sb.append("　最近检查：").append(UpdateManager.describeLastCheck(this));
            String downloaded = UpdateManager.pendingVersion(this);
            String available = UpdateManager.availableVersion(this);
            if (downloaded.length() > 0) {
                sb.append("\n已下载 ").append(downloaded).append("，点“安装已下载的更新”升级");
            } else if (available.length() > 0) {
                sb.append("\n发现新版本 ").append(available).append("，点“下载更新”开始下载");
            }
            if (extraLine != null && extraLine.length() > 0) sb.append("\n").append(extraLine);
            updateStatusText.setText(sb.toString());
        }
        String downloaded = UpdateManager.pendingVersion(this);
        if (updateInstallButton != null) updateInstallButton.setEnabled(downloaded.length() > 0);
        if (updateDownloadButton != null) {
            updateDownloadButton.setEnabled(downloaded.length() == 0
                    && UpdateManager.availableVersion(this).length() > 0
                    && !updateCheckRunning);
        }
    }

    private void maybeAutoCheckUpdate() {
        // 每次进首页先在后台清理半成品下载和已装完的旧包
        UpdateManager.tidyAsync(this);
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

            @Override public void onBusy() {
                updateCheckRunning = false;
                if (isFinishing() || isDestroyed()) return;
                toast("正在处理上一个更新任务，请稍候…");
                refreshUpdateSection(null);
            }

            @Override public void onFinished(boolean updateFound, String message) {
                updateCheckRunning = false;
                // 回调可能发生在页面已关闭之后，避免操作已销毁的界面
                if (isFinishing() || isDestroyed()) return;
                refreshUpdateSection(message);
                if (manual) toast(message);
                // 默认到此为止，是否下载由用户点“下载更新”决定；只有开了开关才自动继续
                if (updateFound && UpdateManager.autoInstallEnabled(MainActivity.this)) {
                    runUpdateDownload(false);
                }
            }
        });
    }

    private void runUpdateDownload(final boolean manual) {
        if (updateCheckRunning) {
            toast("正在处理，请稍候…");
            return;
        }
        updateCheckRunning = true;
        if (updateStatusText != null) updateStatusText.setText("正在下载更新…");
        UpdateManager.downloadUpdate(this, new UpdateManager.Listener() {
            @Override public void onProgress(String message) {
                if (isFinishing() || isDestroyed()) return;
                if (updateStatusText != null) updateStatusText.setText(message);
            }

            @Override public void onBusy() {
                updateCheckRunning = false;
                if (isFinishing() || isDestroyed()) return;
                toast("正在处理上一个更新任务，请稍候…");
                refreshUpdateSection(null);
            }

            @Override public void onFinished(boolean downloaded, String message) {
                updateCheckRunning = false;
                if (isFinishing() || isDestroyed()) return;
                refreshUpdateSection(message);
                if (manual) toast(message);
                // 下载完成后同样不自动安装，除非用户打开了“自动下载并安装”
                if (downloaded && UpdateManager.autoInstallEnabled(MainActivity.this)) {
                    UpdateManager.startInstall(MainActivity.this);
                }
            }
        });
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
        return Diag.hasBluetoothRuntimePermissions(this);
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
            actionText.setText("已请求" + (stopCharge ? "停止充电" : "解锁/启动") + "广播，10 秒后自动停止");
        } catch (Exception e) {
            String message = safeMessage(e);
            actionText.setText("失败：" + message);
            toast(message);
        }
    }

    private boolean startServiceAction(String action) {
        if (ServiceStart.start(this, action, "ui")) return true;
        actionText.setText("后台服务启动失败：系统拦截了本次启动，请到“帮助与诊断”检查自启动/电池优化设置");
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
