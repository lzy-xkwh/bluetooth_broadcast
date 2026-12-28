package com.poersmart.charge;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.PowerManager;
import android.provider.Settings;

/** 运行状态与诊断信息，统一在“帮助与诊断”页展示，避免首页被大段文字占满。 */
final class Diag {
    static final String PREFS = "poersmart_key";
    private static final String PERMISSION_BLUETOOTH_ADVERTISE = "android.permission.BLUETOOTH_ADVERTISE";
    private static final String PERMISSION_BLUETOOTH_CONNECT = "android.permission.BLUETOOTH_CONNECT";
    private static final String PERMISSION_POST_NOTIFICATIONS = "android.permission.POST_NOTIFICATIONS";

    private Diag() {}

    static boolean hasBluetoothRuntimePermissions(Context context) {
        if (Build.VERSION.SDK_INT < 31) return true;
        return context.checkSelfPermission(PERMISSION_BLUETOOTH_ADVERTISE) == PackageManager.PERMISSION_GRANTED
                && context.checkSelfPermission(PERMISSION_BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED;
    }

    static boolean hasNotificationPermission(Context context) {
        if (Build.VERSION.SDK_INT < 33) return true;
        return context.checkSelfPermission(PERMISSION_POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED;
    }

    /** 蓝牙广播能力摘要：可用返回“可用”，否则返回“不可用：原因”。 */
    static String capabilitySummary(Context context) {
        if (!hasBluetoothRuntimePermissions(context)) return "不可用：未授予附近设备权限";
        BluetoothManager manager = (BluetoothManager) context.getSystemService(Context.BLUETOOTH_SERVICE);
        BluetoothAdapter adapter = manager == null ? null : manager.getAdapter();
        if (adapter == null) return "不可用：设备没有蓝牙适配器";
        try {
            if (!adapter.isEnabled()) return "不可用：蓝牙未开启";
            if (!adapter.isMultipleAdvertisementSupported()) return "不可用：此设备不支持 BLE 广播";
            if (adapter.getBluetoothLeAdvertiser() == null) return "不可用：无法获取 BLE 广播器";
        } catch (SecurityException e) {
            return "不可用：系统拒绝蓝牙权限";
        }
        return "可用";
    }

    static boolean isNotificationListenerEnabled(Context context) {
        try {
            String enabled = Settings.Secure.getString(context.getContentResolver(), "enabled_notification_listeners");
            if (enabled == null) return false;
            ComponentName mine = new ComponentName(context, XpengNotificationListenerService.class);
            return enabled.contains(mine.flattenToString())
                    || enabled.contains(mine.flattenToShortString())
                    || enabled.contains(context.getPackageName());
        } catch (Exception e) {
            return false;
        }
    }

    static boolean isIgnoringBatteryOptimizations(Context context) {
        if (Build.VERSION.SDK_INT < 23) return true;
        try {
            PowerManager powerManager = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
            return powerManager != null && powerManager.isIgnoringBatteryOptimizations(context.getPackageName());
        } catch (RuntimeException e) {
            return false;
        }
    }

    static boolean canScheduleExactAlarms(Context context) {
        if (Build.VERSION.SDK_INT < 31) return true;
        try {
            android.app.AlarmManager alarmManager =
                    (android.app.AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
            return alarmManager != null && alarmManager.canScheduleExactAlarms();
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** 保活关键项是否都已完成（电池优化已忽略 + 精确闹钟已允许）。 */
    static boolean keepAliveReady(Context context) {
        return isIgnoringBatteryOptimizations(context) && canScheduleExactAlarms(context);
    }

    static String recentServiceHeartbeat(Context context) {
        long last = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getLong("lastServiceHeartbeatAt", 0L);
        if (last <= 0L) return "暂无记录";
        long elapsed = Math.max(0L, System.currentTimeMillis() - last);
        if (elapsed < 60000L) return "刚刚";
        long minutes = elapsed / 60000L;
        if (minutes < 60L) return minutes + " 分钟前";
        long hours = minutes / 60L;
        if (hours < 24L) return hours + " 小时前";
        return (hours / 24L) + " 天前";
    }

    /** 读取 24 小时内写入的诊断项，超过一天就不再展示。 */
    static String recentValue(Context context, String key, String timeKey) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String message = prefs.getString(key, "");
        long at = prefs.getLong(timeKey, 0L);
        if (message == null || message.length() == 0 || at <= 0L) return null;
        long elapsed = Math.max(0L, System.currentTimeMillis() - at);
        if (elapsed > 24L * 60L * 60L * 1000L) return null;
        long minutes = elapsed / 60000L;
        String when = minutes < 1L ? "刚刚" : (minutes < 60L ? minutes + " 分钟前" : (minutes / 60L) + " 小时前");
        return message + "（" + when + "）";
    }

    /** 帮助页展示的完整诊断文本。 */
    static String diagnostics(Context context) {
        StringBuilder sb = new StringBuilder();
        sb.append("蓝牙广播：").append(capabilitySummary(context));
        sb.append("\n通知监听：").append(isNotificationListenerEnabled(context) ? "已授权" : "未授权");
        if (Build.VERSION.SDK_INT >= 33) {
            sb.append("　通知显示：").append(hasNotificationPermission(context) ? "已允许" : "未允许");
        }
        sb.append("\n电池优化：").append(isIgnoringBatteryOptimizations(context) ? "已忽略" : "仍受限");
        if (Build.VERSION.SDK_INT >= 31) {
            sb.append("　精确闹钟：").append(canScheduleExactAlarms(context) ? "已允许" : "未允许");
        }
        sb.append("\n服务自恢复：已启用（").append(NotificationWatchdogReceiver.intervalHours()).append(" 小时检查）");
        sb.append("，最近运行：").append(recentServiceHeartbeat(context));
        String failure = recentValue(context, "lastStartFailure", "lastStartFailureAt");
        if (failure != null) sb.append("\n最近后台启动异常：").append(failure);
        String note = recentValue(context, "lastStartNote", "lastStartNoteAt");
        if (note != null) sb.append("\n后台启动降级：").append(note);
        String foreground = recentValue(context, "lastForegroundError", "lastForegroundErrorAt");
        if (foreground != null) sb.append("\n最近前台服务异常：").append(foreground);
        sb.append("\n更新缓存：").append(UpdateManager.describeStorage(context));
        sb.append("\n当前版本：").append(UpdateManager.describeCurrentVersion(context));
        return sb.toString();
    }
}
