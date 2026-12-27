package com.poersmart.charge;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        if (intent == null || intent.getAction() == null) return;
        String action = intent.getAction();
        if (!Intent.ACTION_BOOT_COMPLETED.equals(action)
                && !Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)
                && !"android.intent.action.QUICKBOOT_POWERON".equals(action)) {
            return;
        }

        NotificationWatchdogReceiver.schedule(context);
        WatchdogJobService.schedule(context);
        // Android 8+ 开机后不能直接 startService，必须走 startForegroundService
        if (!ServiceStart.start(context, KeyBroadcastService.ACTION_SHOW, "boot")) {
            NotificationWatchdogReceiver.scheduleSoon(context);
        }
    }
}
