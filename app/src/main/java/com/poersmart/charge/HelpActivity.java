package com.poersmart.charge;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/**
 * 帮助与诊断页：使用说明、MagicOS 保活设置、诊断信息、常见问题。
 * 这些内容以前堆在首页，会把配置区挤得很长，统一收到这里。
 */
public class HelpActivity extends Activity {
    private TextView diagnosticsText;

    @Override public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        buildUi();
    }

    private void buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(0xfff7f9fb);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(18), dp(20), dp(18), dp(24));
        scroll.addView(root, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView title = new TextView(this);
        title.setText("帮助与诊断");
        title.setTextSize(22);
        title.setGravity(Gravity.CENTER_HORIZONTAL);
        title.setTextColor(0xff202124);
        title.setPadding(0, 0, 0, dp(8));
        root.addView(title, fullWidth());

        root.addView(section("使用说明"));
        root.addView(paragraph("1. 在首页填写充电桩 MAC（可选 Key、设备类型），点“保存配置”。\n"
                + "2. 主触发：车主 App 在插枪后发出包含 POER_UNLOCK_CHARGER 的系统通知，本 App 监听后自动广播 10 秒。\n"
                + "3. 备用触发：桌面小组件“解锁”按钮。\n"
                + "4. 手动兜底：首页“解锁/启动充电”。"));

        root.addView(section("后台保活设置"));
        root.addView(paragraph("以下以荣耀 MagicOS 为例，其它品牌同理（在设置里找“自启动”“电池优化 / 后台运行”“通知管理”）。这些开关系统不允许 App 自己查询或修改，需要手动完成：\n"
                + "1. 应用启动管理：关闭“自动管理”，打开“允许自启动 / 允许关联启动 / 允许后台活动”。\n"
                + "2. 电池优化：设为“不允许”。\n"
                + "3. 闹钟和提醒：允许，后台自恢复才会准时。\n"
                + "4. 通知管理：允许本应用通知，不要设为“静默通知”。\n"
                + "5. 最近任务卡片下拉加锁。"));

        addButton(root, "打开自启动管理", new View.OnClickListener() {
            @Override public void onClick(View v) {
                openAutoStartSettings();
            }
        });
        addButton(root, "设置电池优化为不限制", new View.OnClickListener() {
            @Override public void onClick(View v) {
                openBatteryOptimizationSettings();
            }
        });
        addButton(root, "允许闹钟和提醒", new View.OnClickListener() {
            @Override public void onClick(View v) {
                openExactAlarmSettings();
            }
        });
        addButton(root, "打开本应用通知设置", new View.OnClickListener() {
            @Override public void onClick(View v) {
                openAppNotificationSettings();
            }
        });
        addButton(root, "打开应用详情页", new View.OnClickListener() {
            @Override public void onClick(View v) {
                openAppDetails();
            }
        });
        addButton(root, "打开通知使用权设置", new View.OnClickListener() {
            @Override public void onClick(View v) {
                try {
                    startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
                } catch (Exception e) {
                    toast("无法打开通知使用权设置：" + e.getMessage());
                }
            }
        });

        root.addView(section("诊断信息"));
        diagnosticsText = new TextView(this);
        diagnosticsText.setTextSize(14);
        diagnosticsText.setTextColor(0xff3c4043);
        diagnosticsText.setPadding(dp(12), dp(10), dp(12), dp(10));
        diagnosticsText.setBackground(boxBackground());
        root.addView(diagnosticsText, fullWidth());

        addButton(root, "重新检测", new View.OnClickListener() {
            @Override public void onClick(View v) {
                refreshDiagnostics();
                toast("已重新检测");
            }
        });
        addButton(root, "刷新常驻通知", new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (ServiceStart.start(HelpActivity.this, KeyBroadcastService.ACTION_SHOW, "help_refresh")) {
                    toast("常驻通知已刷新");
                } else {
                    toast("刷新失败：系统拦截了本次启动");
                }
            }
        });

        root.addView(section("常见问题"));
        root.addView(paragraph("收不到自动化通知触发？\n"
                + "确认车主 App 的通知能进入系统通知栏、通知使用权已授权、通知未设为静默，并完成上面的保活设置。\n\n"
                + "提示手机不支持 BLE 广播？\n"
                + "需要手机支持 BLE Peripheral / Advertiser，普通蓝牙连接能力不等于广播能力。\n\n"
                + "点了解锁充电桩没反应？\n"
                + "核对 MAC / Key / 设备类型，确认手机与充电桩距离，必要时关闭“蓝牙兼容模式”再试。\n\n"
                + "带 Key 的设备无法停止充电？\n"
                + "原小程序没有已验证的加密停充载荷，带 Key 设备只支持解锁 / 启动。"));

        addButton(root, "返回", new View.OnClickListener() {
            @Override public void onClick(View v) {
                finish();
            }
        });

        setContentView(scroll);
        Ui.applyLightSystemBars(this);
        Ui.applyEdgeToEdgeInsets(scroll);
        refreshDiagnostics();
    }

    @Override protected void onResume() {
        super.onResume();
        refreshDiagnostics();
    }

    private void refreshDiagnostics() {
        if (diagnosticsText != null) diagnosticsText.setText(Diag.diagnostics(this));
    }

    // ---------- 设置页跳转 ----------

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
        Intent honor = new Intent().setComponent(new ComponentName("com.hihonor.systemmanager",
                "com.hihonor.systemmanager.startupmgr.ui.StartupNormalAppListActivity"));
        Intent honorAlt = new Intent().setComponent(new ComponentName("com.hihonor.systemmanager",
                "com.hihonor.systemmanager.appcontrol.activity.StartupAppControlActivity"));
        Intent huawei = new Intent().setComponent(new ComponentName("com.huawei.systemmanager",
                "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"));
        if (openFirstAvailable(honor, honorAlt, huawei)) {
            toast("请关闭“自动管理”，并打开自启动 / 关联启动 / 后台活动");
        } else if (openFirstAvailable(appDetailsIntent())) {
            toast("请进入“应用启动管理”关闭自动管理并允许后台活动");
        } else {
            toast("无法打开启动管理，请手动进入 设置 → 应用 → 应用启动管理");
        }
    }

    private void openBatteryOptimizationSettings() {
        if (Diag.isIgnoringBatteryOptimizations(this)) {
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
        if (Diag.canScheduleExactAlarms(this)) {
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

    // ---------- 基础控件 ----------

    private void addButton(LinearLayout root, String text, View.OnClickListener listener) {
        Button button = new Button(this);
        button.setText(text);
        button.setAllCaps(false);
        button.setTextColor(0xff3c4043);
        button.setTextSize(16);
        button.setMinHeight(dp(48));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xffffffff);
        bg.setCornerRadius(dp(8));
        bg.setStroke(dp(1), 0xffdadce0);
        button.setBackground(bg);
        button.setOnClickListener(listener);
        LinearLayout.LayoutParams lp = fullWidth();
        lp.topMargin = dp(10);
        root.addView(button, lp);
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

    private TextView paragraph(String text) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(14);
        view.setTextColor(0xff3c4043);
        view.setLineSpacing(dp(3), 1f);
        view.setPadding(dp(12), dp(10), dp(12), dp(10));
        view.setBackground(boxBackground());
        return view;
    }

    private GradientDrawable boxBackground() {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xffffffff);
        bg.setCornerRadius(dp(8));
        bg.setStroke(dp(1), 0xffdadce0);
        return bg;
    }

    private LinearLayout.LayoutParams fullWidth() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }
}
