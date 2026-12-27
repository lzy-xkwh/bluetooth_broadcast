package com.poersmart.charge;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.widget.RemoteViews;

public class KeyWidgetProvider extends AppWidgetProvider {
    @Override public void onUpdate(Context context, AppWidgetManager manager, int[] appWidgetIds) {
        for (int id : appWidgetIds) {
            RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.key_widget);
            views.setOnClickPendingIntent(R.id.widget_unlock, serviceIntent(context, KeyBroadcastService.ACTION_UNLOCK, 21));
            views.setOnClickPendingIntent(R.id.widget_stop_charge, serviceIntent(context, KeyBroadcastService.ACTION_STOP_CHARGE, 22));
            views.setOnClickPendingIntent(R.id.widget_stop_broadcast, serviceIntent(context, KeyBroadcastService.ACTION_STOP_BROADCAST, 24));
            views.setOnClickPendingIntent(R.id.widget_header, PendingIntent.getActivity(context, 23,
                    new Intent(context, MainActivity.class), pendingIntentFlags()));
            manager.updateAppWidget(id, views);
        }
    }

    private PendingIntent serviceIntent(Context context, String action, int requestCode) {
        Intent intent = new Intent(context, KeyBroadcastService.class);
        intent.setAction(action);
        if (Build.VERSION.SDK_INT >= 26) {
            // 用 getForegroundService 才能让系统允许“从桌面小组件点击”拉起前台服务
            return PendingIntent.getForegroundService(context, requestCode, intent, pendingIntentFlags());
        }
        return PendingIntent.getService(context, requestCode, intent, pendingIntentFlags());
    }

    private int pendingIntentFlags() {
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        return flags;
    }
}
