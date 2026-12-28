package com.poersmart.charge;

import android.app.Activity;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 应用内更新，三步都分开：检查（只查版本）、下载（用户确认后才下）、安装（用户确认后才装）。
 * 下载后校验 SHA-256 与签名；打开“自动下载并安装”开关后才会自动走完后两步。
 * 只在打开 App 或手动检查时访问网络，不做后台轮询。
 */
final class UpdateManager {
    interface Listener {
        void onProgress(String message);
        /** 已经有一个更新任务在跑，本次请求被忽略（调用方不要改自己的运行状态）。 */
        void onBusy();
        void onFinished(boolean updateReady, String message);
    }

    private static final String PREFS = "poersmart_key";
    private static final String API_LATEST_RELEASE =
            "https://api.github.com/repos/lzy-xkwh/bluetooth_broadcast/releases/latest";
    private static final String APK_ASSET_NAME = "poersmart-car-key.apk";
    private static final String SHA_ASSET_NAME = "poersmart-car-key.apk.sha256";
    private static final String PENDING_VERSION_KEY = "pendingUpdateVersion";
    private static final String AVAILABLE_VERSION_KEY = "availableUpdateVersion";
    private static final String AVAILABLE_APK_URL_KEY = "availableUpdateApkUrl";
    private static final String AVAILABLE_SHA_URL_KEY = "availableUpdateShaUrl";
    private static final String AUTO_INSTALL_KEY = "autoUpdateInstall";
    private static final String LAST_CHECK_KEY = "lastUpdateCheckAt";
    private static final long AUTO_CHECK_INTERVAL_MS = 12L * 60L * 60L * 1000L;
    private static final String USER_AGENT = "poersmart-car-key-updater";
    private static final AtomicBoolean BUSY = new AtomicBoolean(false);

    private UpdateManager() {}

    /** 只检查有没有新版本，不下载。发现新版本时把版本号与下载地址记下来。 */
    static void checkForUpdate(final Context context, final Listener listener) {
        runTask(context, listener, "update-check", true, new Task() {
            @Override public String run(Context appContext, Progress progress) throws Exception {
                SharedPreferences prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
                tidyStorage(appContext);

                JSONObject release = new JSONObject(httpGet(API_LATEST_RELEASE));
                String tag = release.optString("tag_name", "");
                String apkUrl = null;
                String shaUrl = null;
                JSONArray assets = release.optJSONArray("assets");
                if (assets != null) {
                    for (int i = 0; i < assets.length(); i++) {
                        JSONObject asset = assets.optJSONObject(i);
                        if (asset == null) continue;
                        String name = asset.optString("name", "");
                        if (APK_ASSET_NAME.equals(name)) {
                            apkUrl = asset.optString("browser_download_url", "");
                        } else if (SHA_ASSET_NAME.equals(name)) {
                            shaUrl = asset.optString("browser_download_url", "");
                        }
                    }
                }
                if (apkUrl == null || apkUrl.length() == 0) {
                    throw new IOException("发布页里没有找到 APK 资源");
                }

                String localVersion = currentVersionName(appContext);
                if (!isNewerVersion(tag, localVersion)) {
                    prefs.edit()
                            .remove(AVAILABLE_VERSION_KEY)
                            .remove(AVAILABLE_APK_URL_KEY)
                            .remove(AVAILABLE_SHA_URL_KEY)
                            .apply();
                    tidyStorage(appContext);
                    return "CHECKED:" + "已是最新版本（" + localVersion + "）";
                }
                prefs.edit()
                        .putString(AVAILABLE_VERSION_KEY, tag)
                        .putString(AVAILABLE_APK_URL_KEY, apkUrl)
                        .putString(AVAILABLE_SHA_URL_KEY, shaUrl == null ? "" : shaUrl)
                        .apply();
                String downloaded = pendingVersion(appContext);
                if (downloaded.equals(tag)) {
                    return "CHECKED:" + "已下载 " + tag + "，点“安装已下载的更新”升级";
                }
                return "NEW:" + "发现新版本 " + tag + "，点“下载更新”后才会开始下载";
            }
        });
    }

    /** 下载并校验已发现的新版本，必须由用户点击“下载更新”或开启自动安装后才会调用。 */
    static void downloadUpdate(final Context context, final Listener listener) {
        runTask(context, listener, "update-download", false, new Task() {
            @Override public String run(Context appContext, Progress progress) throws Exception {
                SharedPreferences prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
                String tag = prefs.getString(AVAILABLE_VERSION_KEY, "");
                String apkUrl = prefs.getString(AVAILABLE_APK_URL_KEY, "");
                String shaUrl = prefs.getString(AVAILABLE_SHA_URL_KEY, "");
                if (tag == null || tag.length() == 0 || apkUrl == null || apkUrl.length() == 0) {
                    throw new IOException("没有待下载的新版本，请先点“检查更新”");
                }
                progress.report("正在下载 " + tag + "…");

                File target = UpdateFileProvider.apkFile(appContext);
                File dir = target.getParentFile();
                if (dir != null && !dir.exists() && !dir.mkdirs()) {
                    throw new IOException("无法创建更新目录");
                }
                File temp = new File(dir, UpdateFileProvider.APK_NAME + "." + System.nanoTime() + ".download");
                downloadTo(apkUrl, temp);

                String remoteSha = "";
                if (shaUrl != null && shaUrl.length() > 0) {
                    try {
                        remoteSha = firstToken(httpGet(shaUrl)).toLowerCase(Locale.US);
                    } catch (IOException shaError) {
                        // 校验和文件偶尔拉不下来，此时以 APK 签名校验为准
                        remoteSha = "";
                    }
                }
                boolean checksumVerified = false;
                if (remoteSha.length() == 64) {
                    String actualSha = sha256(temp);
                    if (!remoteSha.equals(actualSha)) {
                        deleteQuietly(temp);
                        throw new IOException("更新包校验和不匹配，已丢弃");
                    }
                    checksumVerified = true;
                }

                String problem = validatePackage(appContext, temp);
                if (problem != null) {
                    deleteQuietly(temp);
                    throw new IOException(problem);
                }
                deleteQuietly(target);
                if (!temp.renameTo(target)) throw new IOException("更新包保存失败");

                prefs.edit().putString(PENDING_VERSION_KEY, tag).apply();
                return "READY:" + "已下载 " + tag + "，" +
                        (checksumVerified ? "SHA-256 与签名校验通过" : "签名校验通过（校验和不可用）");
            }
        });
    }

    private interface Task {
        /** 返回 "CHECKED:/NEW:/READY:" + 文案。 */
        String run(Context appContext, Progress progress) throws Exception;
    }

    private interface Progress {
        void report(String message);
    }

    /** 把网络/文件操作放到后台线程，回调切回主线程；同一时间只允许一个任务在跑。 */
    private static void runTask(final Context context, final Listener listener, final String threadName,
                                final boolean recordCheckTime, final Task task) {
        final Context appContext = context.getApplicationContext();
        final Handler handler = new Handler(Looper.getMainLooper());
        if (!BUSY.compareAndSet(false, true)) {
            handler.post(new Runnable() {
                @Override public void run() {
                    if (listener != null) listener.onBusy();
                }
            });
            return;
        }
        Thread worker = new Thread(new Runnable() {
            @Override public void run() {
                boolean success = false;
                String message;
                try {
                    String result = task.run(appContext, new Progress() {
                        @Override public void report(final String text) {
                            handler.post(new Runnable() {
                                @Override public void run() {
                                    if (listener != null) listener.onProgress(text);
                                }
                            });
                        }
                    });
                    success = result != null && (result.startsWith("NEW:") || result.startsWith("READY:"));
                    int sep = result == null ? -1 : result.indexOf(':');
                    message = result == null ? "完成" : result.substring(sep + 1);
                } catch (Exception e) {
                    message = "操作失败：" + safeMessage(e);
                }
                if (recordCheckTime) {
                    appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                            .putLong(LAST_CHECK_KEY, System.currentTimeMillis())
                            .apply();
                }
                BUSY.set(false);
                final boolean resultSuccess = success;
                final String resultMessage = message;
                handler.post(new Runnable() {
                    @Override public void run() {
                        if (listener != null) listener.onFinished(resultSuccess, resultMessage);
                    }
                });
            }
        }, threadName);
        try {
            worker.start();
        } catch (RuntimeException e) {
            // 线程起不来（极端的资源不足）时不要让 BUSY 卡死
            BUSY.set(false);
            if (listener != null) listener.onFinished(false, "无法启动更新任务：" + safeMessage(e));
        }
    }

    static boolean shouldAutoCheck(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (!prefs.getBoolean("autoUpdate", true)) return false;
        long last = prefs.getLong(LAST_CHECK_KEY, 0L);
        return last <= 0L || System.currentTimeMillis() - last >= AUTO_CHECK_INTERVAL_MS;
    }

    static boolean autoUpdateEnabled(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("autoUpdate", true);
    }

    static void setAutoUpdateEnabled(Context context, boolean enabled) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putBoolean("autoUpdate", enabled)
                .apply();
    }

    /** 自动下载并安装，默认关闭：默认情况下“是否下载”“是否安装”都由用户点按钮决定。 */
    static boolean autoInstallEnabled(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getBoolean(AUTO_INSTALL_KEY, false);
    }

    static void setAutoInstallEnabled(Context context, boolean enabled) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putBoolean(AUTO_INSTALL_KEY, enabled)
                .apply();
    }

    /** 是否已有下载并校验通过、等待安装的更新包；升级完成后残留的旧包会自动清理。 */
    static String pendingVersion(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String version = prefs.getString(PENDING_VERSION_KEY, "");
        File apk = UpdateFileProvider.apkFile(context);
        if (version == null || version.length() == 0 || !apk.exists()) return "";
        if (!isNewerVersion(version, currentVersionName(context))) {
            // 已经装上去了，清掉残留的安装包
            discardPending(context);
            return "";
        }
        return version;
    }

    /** 已经检查到、但用户还没点“下载更新”的新版本号；已经下载好的不在这里重复算。 */
    static String availableVersion(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String version = prefs.getString(AVAILABLE_VERSION_KEY, "");
        if (version == null || version.length() == 0) return "";
        if (!isNewerVersion(version, currentVersionName(context))) return "";
        if (pendingVersion(context).length() > 0) return "";
        String apkUrl = prefs.getString(AVAILABLE_APK_URL_KEY, "");
        if (apkUrl == null || apkUrl.length() == 0) return "";
        return version;
    }

    /** 更新缓存占用了什么，给“帮助与诊断”页展示。 */
    static String describeStorage(Context context) {
        File apk = UpdateFileProvider.apkFile(context);
        String pending = pendingVersion(context);
        if (pending.length() > 0 && apk.exists()) {
            long kb = Math.max(1L, apk.length() / 1024L);
            return "已下载 " + pending + "（约 " + kb + " KB），安装完成后自动删除";
        }
        return "无缓存（临时下载文件会自动清理）";
    }

    static void discardPending(Context context) {
        deleteQuietly(UpdateFileProvider.apkFile(context));
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .remove(PENDING_VERSION_KEY)
                .apply();
    }

    /** 拉起系统安装界面。返回 false 表示还没就绪（例如需要先允许“安装未知应用”）。 */
    static boolean startInstall(Context context) {
        File apk = UpdateFileProvider.apkFile(context);
        if (!apk.exists()) {
            toast(context, "没有已下载的更新包");
            return false;
        }
        if (Build.VERSION.SDK_INT >= 26 && !context.getPackageManager().canRequestPackageInstalls()) {
            Intent settingsIntent = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + context.getPackageName()));
            try {
                startActivity(context, settingsIntent);
                toast(context, "请先允许“安装未知应用”，返回后再点“安装更新”");
            } catch (Exception e) {
                toast(context, "无法打开安装权限设置：" + safeMessage(e));
            }
            return false;
        }
        Uri uri = UpdateFileProvider.uriFor();
        Intent install = new Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        // 部分厂商安装器会二次转发 Intent，补上 ClipData 才能把读权限带过去
        install.setClipData(ClipData.newRawUri("", uri));
        try {
            startActivity(context, install);
            return true;
        } catch (Exception e) {
            toast(context, "无法拉起安装界面：" + safeMessage(e));
            return false;
        }
    }

    static String describeCurrentVersion(Context context) {
        return currentVersionName(context) + "（versionCode " + currentVersionCode(context) + "）";
    }

    static String describeLastCheck(Context context) {
        long at = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(LAST_CHECK_KEY, 0L);
        if (at <= 0L) return "尚未检查";
        long elapsed = Math.max(0L, System.currentTimeMillis() - at);
        if (elapsed < 60000L) return "刚刚";
        long minutes = elapsed / 60000L;
        if (minutes < 60L) return minutes + " 分钟前";
        long hours = minutes / 60L;
        if (hours < 24L) return hours + " 小时前";
        return (hours / 24L) + " 天前";
    }

    // ---------- 内部实现 ----------

    private static String httpGet(String url) throws IOException {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(url).openConnection();
            connection.setConnectTimeout(15000);
            connection.setReadTimeout(20000);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("User-Agent", USER_AGENT);
            connection.setRequestProperty("Accept", "application/vnd.github+json");
            int code = connection.getResponseCode();
            if (code < 200 || code >= 300) {
                throw new IOException("HTTP " + code + (code == 403 ? "（可能触发了 GitHub 访问频率限制）" : ""));
            }
            InputStream in = connection.getInputStream();
            try {
                return new String(readAll(in), "UTF-8");
            } finally {
                in.close();
            }
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private static void downloadTo(String url, File target) throws IOException {
        IOException lastError = null;
        for (int attempt = 0; attempt < 2; attempt++) {
            try {
                downloadOnce(url, target);
                return;
            } catch (IOException e) {
                lastError = e;
                deleteQuietly(target);
            }
        }
        throw lastError == null ? new IOException("下载失败") : lastError;
    }

    private static void downloadOnce(String url, File target) throws IOException {
        HttpURLConnection connection = null;
        InputStream in = null;
        FileOutputStream out = null;
        try {
            connection = (HttpURLConnection) new URL(url).openConnection();
            connection.setConnectTimeout(20000);
            connection.setReadTimeout(45000);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("User-Agent", USER_AGENT);
            int code = connection.getResponseCode();
            if (code < 200 || code >= 300) throw new IOException("下载失败 HTTP " + code);
            in = connection.getInputStream();
            out = new FileOutputStream(target);
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) > 0) out.write(buffer, 0, read);
            out.flush();
        } finally {
            if (out != null) out.close();
            if (in != null) in.close();
            if (connection != null) connection.disconnect();
        }
    }

    /** 校验下载包的包名、签名与版本：只接受与当前安装版本同一签名且版本号更高的 APK。 */
    private static String validatePackage(Context context, File apk) {
        PackageManager pm = context.getPackageManager();
        int flags = PackageManager.GET_SIGNATURES;
        if (Build.VERSION.SDK_INT >= 28) flags |= PackageManager.GET_SIGNING_CERTIFICATES;
        PackageInfo archive = pm.getPackageArchiveInfo(apk.getAbsolutePath(), flags);
        if (archive == null) return "下载的文件不是有效的 APK";
        if (!context.getPackageName().equals(archive.packageName)) return "更新包包名与当前应用不一致";
        try {
            PackageInfo installed = pm.getPackageInfo(context.getPackageName(), flags);
            byte[][] archiveSigners = signers(archive);
            byte[][] installedSigners = signers(installed);
            if (archiveSigners.length == 0 || installedSigners.length == 0) {
                return "无法读取更新包或当前版本的签名，已拒绝安装";
            }
            if (!signersMatch(archiveSigners, installedSigners)) {
                return "更新包签名与当前版本不一致，已拒绝安装";
            }
            if (archiveVersionCode(archive) <= archiveVersionCode(installed)) {
                return "更新包版本号不高于当前版本，已拒绝安装";
            }
        } catch (PackageManager.NameNotFoundException e) {
            return "无法读取当前版本信息";
        }
        return null;
    }

    private static byte[][] signers(PackageInfo info) {
        if (Build.VERSION.SDK_INT >= 28 && info.signingInfo != null) {
            Signature[] apkSigners = info.signingInfo.hasMultipleSigners()
                    ? info.signingInfo.getApkContentsSigners()
                    : info.signingInfo.getSigningCertificateHistory();
            if (apkSigners != null && apkSigners.length > 0) return toBytes(apkSigners);
        }
        if (info.signatures != null && info.signatures.length > 0) return toBytes(info.signatures);
        return new byte[0][];
    }

    private static byte[][] toBytes(Signature[] signatures) {
        byte[][] out = new byte[signatures.length][];
        for (int i = 0; i < signatures.length; i++) out[i] = signatures[i].toByteArray();
        return out;
    }

    private static boolean signersMatch(byte[][] archive, byte[][] installed) {
        for (byte[] signer : archive) {
            boolean found = false;
            for (byte[] known : installed) {
                if (Arrays.equals(signer, known)) {
                    found = true;
                    break;
                }
            }
            if (!found) return false;
        }
        return true;
    }

    private static long archiveVersionCode(PackageInfo info) {
        return Build.VERSION.SDK_INT >= 28 ? info.getLongVersionCode() : (long) info.versionCode;
    }

    private static boolean isNewerVersion(String remoteTag, String localVersion) {
        int[] remote = parseVersion(remoteTag);
        int[] local = parseVersion(localVersion);
        for (int i = 0; i < 3; i++) {
            if (remote[i] != local[i]) return remote[i] > local[i];
        }
        return false;
    }

    private static int[] parseVersion(String value) {
        int[] result = new int[]{0, 0, 0};
        if (value == null) return result;
        Matcher matcher = Pattern.compile("(\\d+)(?:\\.(\\d+))?(?:\\.(\\d+))?").matcher(value);
        if (matcher.find()) {
            for (int i = 0; i < 3; i++) {
                String group = matcher.group(i + 1);
                if (group != null && group.length() > 0) {
                    try {
                        result[i] = Integer.parseInt(group);
                    } catch (NumberFormatException ignored) {}
                }
            }
        }
        return result;
    }

    private static String currentVersionName(Context context) {
        try {
            return context.getPackageManager().getPackageInfo(context.getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "unknown";
        }
    }

    private static int currentVersionCode(Context context) {
        try {
            PackageInfo info = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
            return Build.VERSION.SDK_INT >= 28 ? (int) info.getLongVersionCode() : info.versionCode;
        } catch (Exception e) {
            return 0;
        }
    }

    private static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int read;
        while ((read = in.read(buffer)) > 0) out.write(buffer, 0, read);
        return out.toByteArray();
    }

    private static String sha256(File file) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        InputStream in = new java.io.FileInputStream(file);
        try {
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) > 0) digest.update(buffer, 0, read);
        } finally {
            in.close();
        }
        byte[] bytes = digest.digest();
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) sb.append(String.format(Locale.US, "%02x", b & 0xff));
        return sb.toString();
    }

    private static String firstToken(String value) {
        if (value == null) return "";
        String trimmed = value.trim();
        int space = trimmed.indexOf(' ');
        return space > 0 ? trimmed.substring(0, space) : trimmed;
    }

    private static void startActivity(Context context, Intent intent) {
        Intent target = new Intent(intent);
        if (!(context instanceof Activity)) target.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        context.startActivity(target);
    }

    /**
     * 清理更新缓存：
     * 1. 删掉上次被中断留下的半成品 .download 临时文件；
     * 2. 已下载的更新包如果版本已经不高于当前版本（说明装完了）或没有待安装版本，一并删掉。
     */
    static boolean isBusy() {
        return BUSY.get();
    }

    /** 后台清理更新缓存；有更新任务在跑时直接跳过。 */
    static void tidyAsync(Context context) {
        final Context appContext = context.getApplicationContext();
        new Thread(new Runnable() {
            @Override public void run() {
                if (BUSY.get()) return;
                tidyStorage(appContext);
            }
        }, "update-tidy").start();
    }

    static void tidyStorage(Context context) {
        File target = UpdateFileProvider.apkFile(context);
        File dir = target.getParentFile();
        if (dir == null || !dir.isDirectory()) return;
        long now = System.currentTimeMillis();
        File[] files = dir.listFiles();
        if (files != null) {
            for (File file : files) {
                if (file == null || !file.getName().endsWith(".download")) continue;
                // 10 分钟内还在写的临时文件可能正在下载，先不动它
                if (now - file.lastModified() < 10L * 60L * 1000L) continue;
                deleteQuietly(file);
            }
        }
        String pending = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(PENDING_VERSION_KEY, "");
        boolean keep = pending != null && pending.length() > 0
                && isNewerVersion(pending, currentVersionName(context));
        if (!keep) {
            deleteQuietly(target);
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                    .remove(PENDING_VERSION_KEY)
                    .apply();
        }
    }

    private static void deleteQuietly(File file) {
        try {
            if (file != null && file.exists()) file.delete();
        } catch (Exception ignored) {}
    }

    private static void toast(Context context, String message) {
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show();
    }

    private static String safeMessage(Throwable error) {
        String message = error.getMessage();
        return message == null || message.length() == 0 ? error.getClass().getSimpleName() : message;
    }
}
