package com.poersmart.charge;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.bluetooth.le.AdvertiseCallback;
import android.bluetooth.le.AdvertiseData;
import android.bluetooth.le.AdvertiseSettings;
import android.bluetooth.le.BluetoothLeAdvertiser;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.content.res.Configuration;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.widget.RemoteViews;
import android.widget.Toast;

import java.util.Locale;

public class KeyBroadcastService extends Service {
    static final String ACTION_SHOW = "com.poersmart.charge.action.SHOW_NOTIFICATION";
    static final String ACTION_UNLOCK = "com.poersmart.charge.action.UNLOCK";
    static final String ACTION_STOP_CHARGE = "com.poersmart.charge.action.STOP_CHARGE";
    static final String ACTION_STOP_BROADCAST = "com.poersmart.charge.action.STOP_BROADCAST";

    static final String CHANNEL_ID = "poersmart_key_status";

    private static final String PREFS = "poersmart_key";
    private static final int NOTIFICATION_ID = 7;
    private static final int BROADCAST_MS = 10000;
    private static final int WAKE_LOCK_TIMEOUT_MS = 15000;
    private static final String APP_TITLE = "桩小易蓝牙钥匙";
    private static final String PERMISSION_BLUETOOTH_ADVERTISE = "android.permission.BLUETOOTH_ADVERTISE";
    private static final String PERMISSION_BLUETOOTH_CONNECT = "android.permission.BLUETOOTH_CONNECT";
    // ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE（Android 14 新增，这里写成常量避免低版本反射）
    private static final int FGS_TYPE_SPECIAL_USE = 1073741824;

    private BluetoothAdapter bluetoothAdapter;
    private BluetoothLeAdvertiser advertiser;
    private AdvertiseCallback advertiseCallback;
    private PowerManager.WakeLock broadcastWakeLock;
    private Handler handler;

    private final Runnable autoStopRunnable = new Runnable() {
        @Override public void run() {
            stopAdvertising("广播已自动停止");
        }
    };

    @Override public void onCreate() {
        super.onCreate();
        handler = new Handler(Looper.getMainLooper());
        BluetoothManager manager = (BluetoothManager) getSystemService(Context.BLUETOOTH_SERVICE);
        bluetoothAdapter = manager == null ? null : manager.getAdapter();
        ensureNotificationChannel();
        NotificationWatchdogReceiver.schedule(this);
        WatchdogJobService.schedule(this);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? ACTION_SHOW : intent.getAction();
        if (action == null) action = ACTION_SHOW;

        if (!startForegroundCompat(buildNotification("待命", "小组件可解锁/停充/停止"))) {
            // 前台服务没起来就不要再往下跑广播逻辑，交给闹钟通道稍后重试
            NotificationWatchdogReceiver.scheduleSoon(this);
            return START_NOT_STICKY;
        }
        recordServiceHeartbeat(action);
        NotificationWatchdogReceiver.schedule(this);
        WatchdogJobService.schedule(this);

        if (ACTION_UNLOCK.equals(action)) {
            startKeyBroadcast(false);
        } else if (ACTION_STOP_CHARGE.equals(action)) {
            startKeyBroadcast(true);
        } else if (ACTION_STOP_BROADCAST.equals(action)) {
            stopAdvertising("广播已停止");
        }
        return START_STICKY;
    }

    @Override public IBinder onBind(Intent intent) {
        return null;
    }

    @Override public void onDestroy() {
        stopAdvertising(null);
        releaseBroadcastWakeLock();
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putLong("lastServiceDestroyedAt", System.currentTimeMillis())
                .apply();
        NotificationWatchdogReceiver.scheduleSoon(this);
        super.onDestroy();
    }

    @Override public void onTaskRemoved(Intent rootIntent) {
        NotificationWatchdogReceiver.scheduleSoon(this);
        super.onTaskRemoved(rootIntent);
    }

    private void startKeyBroadcast(boolean stopCharge) {
        try {
            if (!canAdvertise()) {
                notifyState("不可用", capabilityMessage());
                toast(capabilityMessage());
                return;
            }
            SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
            migrateBluetoothModeDefault(prefs);
            String mac = normalizeHex(prefs.getString("mac", ""));
            String key = normalizeHex(prefs.getString("key", ""));
            int deviceType = prefs.getInt("deviceType", 0);
            boolean compatibleMode = prefs.getBoolean("bluetoothCompatibleMode", true);
            if (mac.length() != 12) {
                notifyState("缺少 MAC", "先打开 App 保存充电桩 MAC");
                toast("先打开 App 保存充电桩 MAC");
                return;
            }
            if (key.length() != 0 && key.length() != 32) {
                notifyState("Key 无效", "Key 应为 32 位十六进制或留空");
                toast("Key 应为 32 位十六进制或留空");
                return;
            }
            if (stopCharge && key.length() == 32) {
                notifyState("停充未执行", "带 Key 的设备没有已验证的停充协议");
                toast("带 Key 的设备暂不支持停充，操作已取消");
                return;
            }

            int command = 0;
            int type = deviceType == 1 ? 1 : 2;
            if (stopCharge) command = deviceType == 1 ? 1 : 2;

            BeaconProtocol.BeaconPayload payload = BeaconProtocol.buildBeaconPayload(mac, key, command, type);
            startAdvertising(payload, compatibleMode);
            String text = stopCharge ? "正在停充，10秒后停止" : "正在解锁，10秒后停止";
            notifyState("广播中", text);
            // 锁屏/深度待机时保持 CPU 醒着，保证 10 秒后能按时停掉广播
            acquireBroadcastWakeLock();
            handler.removeCallbacks(autoStopRunnable);
            handler.postDelayed(autoStopRunnable, BROADCAST_MS);
        } catch (Exception e) {
            String message = safeMessage(e);
            notifyState("广播失败", message);
            toast(message);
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

    private String capabilityMessage() {
        if (!hasBluetoothRuntimePermissions()) return "请允许附近设备/蓝牙权限";
        if (bluetoothAdapter == null) return "手机没有蓝牙适配器";
        try {
            if (!bluetoothAdapter.isEnabled()) return "蓝牙未开启";
            if (Build.VERSION.SDK_INT < 21) return "Android 版本过低";
            if (!bluetoothAdapter.isMultipleAdvertisementSupported()) return "手机不支持 BLE 广播";
            if (bluetoothAdapter.getBluetoothLeAdvertiser() == null) return "无法获取 BLE advertiser";
        } catch (SecurityException ignored) {
            return "系统拒绝蓝牙权限，请重新授权";
        }
        return "当前不可广播";
    }

    private boolean hasBluetoothRuntimePermissions() {
        if (Build.VERSION.SDK_INT < 31) return true;
        return checkSelfPermission(PERMISSION_BLUETOOTH_ADVERTISE) == PackageManager.PERMISSION_GRANTED
                && checkSelfPermission(PERMISSION_BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED;
    }

    private void startAdvertising(BeaconProtocol.BeaconPayload payload, boolean compatibleMode) throws Exception {
        stopAdvertising(null);
        advertiser = bluetoothAdapter.getBluetoothLeAdvertiser();
        if (advertiser == null) throw new Exception("无法获取 BLE advertiser");

        AdvertiseSettings settings = new AdvertiseSettings.Builder()
                .setAdvertiseMode(compatibleMode ? AdvertiseSettings.ADVERTISE_MODE_BALANCED : AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
                .setTxPowerLevel(compatibleMode ? AdvertiseSettings.ADVERTISE_TX_POWER_MEDIUM : AdvertiseSettings.ADVERTISE_TX_POWER_HIGH)
                .setConnectable(false)
                .build();
        AdvertiseData data = new AdvertiseData.Builder()
                .setIncludeDeviceName(false)
                .addManufacturerData(0x004c, BeaconProtocol.iBeaconData(payload.uuid, 7, payload.minor, 0))
                .build();
        advertiseCallback = new AdvertiseCallback() {
            @Override public void onStartSuccess(AdvertiseSettings settingsInEffect) {}
            @Override public void onStartFailure(int errorCode) {
                if (this != advertiseCallback) return;
                handler.removeCallbacks(autoStopRunnable);
                advertiseCallback = null;
                advertiser = null;
                releaseBroadcastWakeLock();
                notifyState("广播启动失败", "错误码：" + errorCode);
            }
        };
        advertiser.startAdvertising(settings, data, advertiseCallback);
    }

    private void stopAdvertising(String message) {
        handler.removeCallbacks(autoStopRunnable);
        if (advertiser != null && advertiseCallback != null) {
            try {
                advertiser.stopAdvertising(advertiseCallback);
            } catch (Exception ignored) {}
        }
        advertiseCallback = null;
        advertiser = null;
        releaseBroadcastWakeLock();
        if (message != null) notifyState("待命", message);
    }

    /** Android 8+ 必须有通知渠道，否则通知不会显示；渠道重要性用默认值，保证在 MagicOS 通知栏不被静默折叠。 */
    private void ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT < 26) return;
        try {
            NotificationManager manager = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (manager == null) return;
            if (manager.getNotificationChannel(CHANNEL_ID) != null) return;
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID, "蓝牙钥匙常驻状态", NotificationManager.IMPORTANCE_DEFAULT);
            channel.setDescription("显示蓝牙钥匙广播状态与操作结果");
            channel.setShowBadge(false);
            channel.setSound(null, null);
            channel.enableVibration(false);
            channel.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
            manager.createNotificationChannel(channel);
        } catch (RuntimeException ignored) {}
    }

    /**
     * Android 14+ 起前台服务必须带类型：
     * 有蓝牙权限时用 connectedDevice，没有蓝牙权限时用 specialUse 兜底，避免 SecurityException 让服务起不来。
     * 两次都失败时主动 stopSelf()，否则 startForegroundService 拉起的服务 5 秒内没进前台会被系统强杀。
     *
     * @return 是否成功进入前台
     */
    private boolean startForegroundCompat(Notification notification) {
        if (Build.VERSION.SDK_INT < 29) {
            try {
                startForeground(NOTIFICATION_ID, notification);
                return true;
            } catch (RuntimeException e) {
                recordForegroundError(e);
                stopSelf();
                return false;
            }
        }
        int primary = Build.VERSION.SDK_INT >= 34 && !hasBluetoothRuntimePermissions()
                ? FGS_TYPE_SPECIAL_USE
                : ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE;
        RuntimeException firstError = tryStartForeground(notification, primary);
        if (firstError == null) return true;
        if (Build.VERSION.SDK_INT >= 34 && primary != FGS_TYPE_SPECIAL_USE) {
            RuntimeException secondError = tryStartForeground(notification, FGS_TYPE_SPECIAL_USE);
            if (secondError == null) return true;
            firstError = secondError;
        }
        // 只有两种类型都起不来才记录，避免一次瞬时失败在首页留下 24 小时的假阳性
        recordForegroundError(firstError);
        stopSelf();
        return false;
    }

    /** 成功返回 null，失败返回捕获到的异常（不在这里落盘）。 */
    private RuntimeException tryStartForeground(Notification notification, int type) {
        try {
            startForeground(NOTIFICATION_ID, notification, type);
            return null;
        } catch (RuntimeException e) {
            return e;
        }
    }

    private void recordForegroundError(RuntimeException error) {
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putString("lastForegroundError", safeMessage(error))
                .putLong("lastForegroundErrorAt", System.currentTimeMillis())
                .apply();
    }

    private void acquireBroadcastWakeLock() {
        try {
            if (broadcastWakeLock == null) {
                PowerManager powerManager = (PowerManager) getSystemService(Context.POWER_SERVICE);
                if (powerManager == null) return;
                broadcastWakeLock = powerManager.newWakeLock(
                        PowerManager.PARTIAL_WAKE_LOCK, "poersmart:ble_broadcast");
                broadcastWakeLock.setReferenceCounted(false);
            }
            broadcastWakeLock.acquire(WAKE_LOCK_TIMEOUT_MS);
        } catch (RuntimeException ignored) {}
    }

    private void releaseBroadcastWakeLock() {
        try {
            if (broadcastWakeLock != null && broadcastWakeLock.isHeld()) {
                broadcastWakeLock.release();
            }
        } catch (RuntimeException ignored) {}
    }

    /**
     * 单行常驻通知：折叠态只有一行，左边是摘要、最右边是状态。
     * 为了把状态放到右侧用自定义 RemoteViews；背景透明、文字颜色按系统深/浅色主题切换。
     * 标题只放状态本身，避免系统在不支持自定义视图时把摘要重复显示一遍。
     */
    private Notification buildNotification(String state, String text) {
        ensureNotificationChannel();
        PendingIntent open = PendingIntent.getActivity(this, 1,
                new Intent(this, MainActivity.class), pendingIntentFlags());

        RemoteViews line = buildLineView(state, text);
        line.setOnClickPendingIntent(R.id.notification_root, open);

        Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);
        builder.setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(state == null ? "" : state)
                .setContentIntent(open)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setCategory(Notification.CATEGORY_SERVICE);
        if (Build.VERSION.SDK_INT >= 31) {
            builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        } else {
            builder.setPriority(Notification.PRIORITY_HIGH);
        }
        if (Build.VERSION.SDK_INT >= 21) {
            builder.setColor(0xff1a73e8);
        }
        if (Build.VERSION.SDK_INT >= 24) {
            builder.setCustomContentView(line);
            builder.setCustomBigContentView(line);
        } else {
            builder.setContent(line);
        }
        Notification notification = builder.build();
        if (Build.VERSION.SDK_INT < 24) {
            notification.contentView = line;
        }
        return notification;
    }

    private RemoteViews buildLineView(String state, String text) {
        RemoteViews views = new RemoteViews(getPackageName(), R.layout.notification_line);
        boolean night = (getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        views.setTextViewText(R.id.notification_text, text == null ? "" : text);
        views.setTextViewText(R.id.notification_state, state == null ? "" : state);
        // 通知卡片底色由系统决定，深浅两种主题各配一套文字颜色
        views.setTextColor(R.id.notification_text, night ? 0xffededed : 0xff3c4043);
        views.setTextColor(R.id.notification_state, night ? 0xff8ab4f8 : 0xff1a73e8);
        return views;
    }

    private void notifyState(String state, String text) {
        startForegroundCompat(buildNotification(state, text));
    }

    private int pendingIntentFlags() {
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        return flags;
    }

    private void recordServiceHeartbeat(String action) {
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putLong("lastServiceHeartbeatAt", System.currentTimeMillis())
                .putString("lastServiceAction", action)
                .remove("lastWatchdogError")
                .remove("lastWatchdogErrorAt")
                .remove("lastForegroundError")
                .remove("lastForegroundErrorAt")
                .apply();
    }

    private void migrateBluetoothModeDefault(SharedPreferences prefs) {
        if (prefs.getBoolean("bluetoothModeDefaultMigrated", false)) return;
        prefs.edit()
                .putBoolean("bluetoothCompatibleMode", true)
                .putBoolean("bluetoothModeDefaultMigrated", true)
                .apply();
    }

    private void toast(final String text) {
        handler.post(new Runnable() {
            @Override public void run() {
                Toast.makeText(KeyBroadcastService.this, text, Toast.LENGTH_SHORT).show();
            }
        });
    }

    private static String safeMessage(Throwable error) {
        String message = error.getMessage();
        return message == null || message.length() == 0 ? error.getClass().getSimpleName() : message;
    }

    private static String normalizeHex(String value) {
        return value == null ? "" : value.replaceAll("[^0-9a-fA-F]", "").toUpperCase(Locale.US);
    }
}
