package com.poersmart.charge;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.SystemClock;

public class NotificationWatchdogReceiver extends BroadcastReceiver {
    private static final String ACTION_CHECK = "com.poersmart.charge.action.CHECK_SERVICE";
    private static final String ACTION_TRIGGER = "com.poersmart.charge.action.TRIGGER_SERVICE";
    private static final String EXTRA_SERVICE_ACTION = "service_action";
    private static final String PREFS = "poersmart_key";
    private static final int REQUEST_CODE = 701;
    private static final int REQUEST_CODE_TRIGGER = 702;
    // PendingIntent 的匹配不看 extras，所以每个动作必须占一个独立 requestCode，避免互相覆盖
    private static final int REQUEST_CODE_TRIGGER_UNLOCK = 703;
    private static final int REQUEST_CODE_TRIGGER_STOP_CHARGE = 704;
    private static final int REQUEST_CODE_TRIGGER_STOP_BROADCAST = 705;
    private static final long EXACT_ALARM_MIN_DELAY_MS = 10L * 60L * 1000L;
    private static final long CHECK_INTERVAL_MS = 6L * 60L * 60L * 1000L;
    private static final long QUICK_RECOVERY_MS = 60L * 1000L;
    private static final long TRIGGER_DELAY_MS = 400L;

    @Override public void onReceive(Context context, Intent intent) {
        if (intent == null || intent.getAction() == null) return;
        String action = intent.getAction();

        if (ACTION_TRIGGER.equals(action)) {
            // 由精确闹钟拉起：闹钟回调不受 Android 12+ 后台启动前台服务限制
            String serviceAction = intent.getStringExtra(EXTRA_SERVICE_ACTION);
            if (serviceAction == null) serviceAction = KeyBroadcastService.ACTION_SHOW;
            ServiceStart.start(context, serviceAction, "alarm_trigger");
            return;
        }
        if (!ACTION_CHECK.equals(action)) return;

        long now = System.currentTimeMillis();
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putLong("lastWatchdogCheckAt", now)
                .apply();

        // Schedule the next check first so a transient service-start failure does not stop recovery.
        schedule(context);
        if (!ServiceStart.start(context, KeyBroadcastService.ACTION_SHOW, "watchdog")) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                    .putString("lastWatchdogError", "常驻服务被系统拦截，稍后重试")
                    .putLong("lastWatchdogErrorAt", now)
                    .apply();
            scheduleSoon(context);
        }
    }

    static void schedule(Context context) {
        scheduleAfter(context, CHECK_INTERVAL_MS);
    }

    static void scheduleSoon(Context context) {
        scheduleAfter(context, QUICK_RECOVERY_MS);
    }

    static long intervalHours() {
        return CHECK_INTERVAL_MS / (60L * 60L * 1000L);
    }

    /**
     * 立即用一次闹钟拉起常驻服务。Android 12+ 的后台启动限制会让 startForegroundService 直接抛异常，
     * 而“精确闹钟触发的广播接收器”可以合法启动前台服务，因此作为兜底通道。
     */
    static boolean scheduleTrigger(Context context, String serviceAction) {
        AlarmManager alarmManager = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (alarmManager == null) return false;
        String action = serviceAction == null ? KeyBroadcastService.ACTION_SHOW : serviceAction;
        PendingIntent pendingIntent = PendingIntent.getBroadcast(
                context,
                triggerRequestCode(action),
                new Intent(context, NotificationWatchdogReceiver.class)
                        .setAction(ACTION_TRIGGER)
                        .putExtra(EXTRA_SERVICE_ACTION, action),
                pendingIntentFlags());
        long triggerAt = SystemClock.elapsedRealtime() + TRIGGER_DELAY_MS;

        // 有“闹钟和提醒”权限时用精确闹钟，能立刻拉起；没有权限时退化成普通 while-idle 闹钟，
        // 亮屏/刚解锁状态下通常也能很快触发，深度待机则可能被推迟到维护窗口。
        // API 30 及以下精确闹钟没有权限门槛，只有 31+ 才可能因未授权而退化成不精确闹钟
        boolean exact = Build.VERSION.SDK_INT < 31 || alarmManager.canScheduleExactAlarms();
        try {
            if (exact) {
                alarmManager.setExactAndAllowWhileIdle(
                        AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pendingIntent);
            } else if (Build.VERSION.SDK_INT >= 23) {
                alarmManager.setAndAllowWhileIdle(
                        AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pendingIntent);
            } else {
                alarmManager.set(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pendingIntent);
            }
            if (!exact && Build.VERSION.SDK_INT >= 31) {
                recordTriggerNote(context, "未允许“闹钟和提醒”，已用普通闹钟延迟拉起");
            }
            return true;
        } catch (RuntimeException e) {
            recordTriggerFailure(context, e.getClass().getSimpleName());
            return false;
        }
    }

    private static int triggerRequestCode(String serviceAction) {
        if (KeyBroadcastService.ACTION_UNLOCK.equals(serviceAction)) return REQUEST_CODE_TRIGGER_UNLOCK;
        if (KeyBroadcastService.ACTION_STOP_CHARGE.equals(serviceAction)) return REQUEST_CODE_TRIGGER_STOP_CHARGE;
        if (KeyBroadcastService.ACTION_STOP_BROADCAST.equals(serviceAction)) return REQUEST_CODE_TRIGGER_STOP_BROADCAST;
        return REQUEST_CODE_TRIGGER;
    }

    private static void scheduleAfter(Context context, long delayMs) {
        AlarmManager alarmManager = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (alarmManager == null) return;

        PendingIntent pendingIntent = PendingIntent.getBroadcast(
                context,
                REQUEST_CODE,
                new Intent(context, NotificationWatchdogReceiver.class).setAction(ACTION_CHECK),
                pendingIntentFlags());
        long triggerAt = SystemClock.elapsedRealtime() + delayMs;

        // 只有 6 小时巡检这种长间隔才用精确闹钟（allow-while-idle 精确闹钟在 Doze 下限频约 9 分钟一次，
        // 1 分钟快速恢复用精确闹钟没有意义）；其余情况退回普通 while-idle 闹钟。
        boolean scheduled = false;
        if (delayMs >= EXACT_ALARM_MIN_DELAY_MS
                && Build.VERSION.SDK_INT >= 31 && alarmManager.canScheduleExactAlarms()) {
            try {
                alarmManager.setExactAndAllowWhileIdle(
                        AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pendingIntent);
                scheduled = true;
            } catch (RuntimeException ignored) {}
        }
        if (!scheduled) {
            try {
                if (Build.VERSION.SDK_INT >= 23) {
                    alarmManager.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pendingIntent);
                } else {
                    alarmManager.set(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pendingIntent);
                }
            } catch (SecurityException ignored) {
                alarmManager.set(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pendingIntent);
            }
        }

        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        prefs.edit()
                .putLong("nextWatchdogCheckAt", System.currentTimeMillis() + delayMs)
                .apply();
    }

    private static void recordTriggerNote(Context context, String note) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString("lastStartNote", note)
                .putLong("lastStartNoteAt", System.currentTimeMillis())
                .apply();
    }

    private static void recordTriggerFailure(Context context, String reason) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString("lastStartFailure", "闹钟兜底不可用: " + reason)
                .putLong("lastStartFailureAt", System.currentTimeMillis())
                .remove("lastStartNote")
                .remove("lastStartNoteAt")
                .apply();
    }

    private static int pendingIntentFlags() {
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        return flags;
    }
}
