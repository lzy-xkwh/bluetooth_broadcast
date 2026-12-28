package com.poersmart.charge;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

/**
 * 统一的后台服务启动入口。
 *
 * Android 8+ 不允许后台直接 startService，Android 12+ 又不允许后台随意创建前台服务，
 * 所以这里按 前台服务 -> 普通服务 -> 精确闹钟唤醒 的顺序降级，
 * 让高版本 Android（含 Android 17 / MagicOS 11）上各种触发路径尽量都能把常驻服务拉起来。
 */
final class ServiceStart {
    private static final String PREFS = "poersmart_key";

    private ServiceStart() {}

    /** 直接请求启动常驻服务，成功返回 true。 */
    static boolean start(Context context, String action, String source) {
        Intent intent = new Intent(context, KeyBroadcastService.class);
        if (action != null) intent.setAction(action);

        RuntimeException lastError = null;
        if (Build.VERSION.SDK_INT >= 26) {
            try {
                context.startForegroundService(intent);
                return true;
            } catch (RuntimeException e) {
                lastError = e;
            }
        }
        try {
            context.startService(intent);
            return true;
        } catch (RuntimeException e) {
            lastError = e;
        }
        recordFailure(context, source, lastError);
        return false;
    }

    /** 直接启动失败时，退化为“精确闹钟 0.4 秒后拉起”，闹钟触发的接收器不受后台启动限制。 */
    static boolean startOrAlarm(Context context, String action, String source) {
        if (start(context, action, source)) return true;
        // 先写通用说明；如果闹钟只能不精确触发，scheduleTrigger 会用更具体的说明覆盖它
        recordNote(context, source + ": 直接启动被系统拦截，改用闹钟延迟拉起");
        return NotificationWatchdogReceiver.scheduleTrigger(context, action);
    }

    private static void recordFailure(Context context, String source, RuntimeException error) {
        String message = error == null ? "未知错误" : safeMessage(error);
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString("lastStartFailure", source + " -> " + message)
                .putLong("lastStartFailureAt", System.currentTimeMillis())
                .apply();
    }

    private static void recordNote(Context context, String note) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString("lastStartNote", note)
                .putLong("lastStartNoteAt", System.currentTimeMillis())
                .apply();
    }

    private static String safeMessage(Throwable error) {
        String message = error.getMessage();
        return message == null || message.length() == 0
                ? error.getClass().getSimpleName()
                : error.getClass().getSimpleName() + ": " + message;
    }
}
