package com.poersmart.charge;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;

/**
 * 把已下载的更新包以 content:// 形式授权给系统安装程序读取。
 * Android 7+ 不允许直接把 file:// 交给别的应用（FileUriExposedException），
 * 这里做一个最小化的 FileProvider，避免引入 AndroidX。
 */
public class UpdateFileProvider extends ContentProvider {
    static final String AUTHORITY = "com.poersmart.charge.updatefile";
    static final String APK_NAME = "poersmart-car-key.apk";
    private static final String MIME_APK = "application/vnd.android.package-archive";

    /** 更新包固定存放位置：内部私有目录，不需要任何存储权限。 */
    static File apkFile(android.content.Context context) {
        return new File(new File(context.getFilesDir(), "update"), APK_NAME);
    }

    static Uri uriFor() {
        return new Uri.Builder().scheme("content").authority(AUTHORITY).appendPath(APK_NAME).build();
    }

    @Override public boolean onCreate() {
        return true;
    }

    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        // 只允许读自己那份更新包，忽略传入的 path，避免被当成任意文件读取入口
        File file = apkFile(getContext());
        if (file == null || !file.exists()) throw new FileNotFoundException(String.valueOf(uri));
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override public Cursor query(Uri uri, String[] projection, String selection,
                                  String[] selectionArgs, String sortOrder) {
        File file = apkFile(getContext());
        long size = file != null && file.exists() ? file.length() : -1L;
        MatrixCursor cursor = new MatrixCursor(new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE});
        cursor.addRow(new Object[]{APK_NAME, size});
        return cursor;
    }

    @Override public String getType(Uri uri) {
        return MIME_APK;
    }

    @Override public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override public int delete(Uri uri, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        return 0;
    }
}
