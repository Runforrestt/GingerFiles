package com.cleanexplorer.filemanager.util;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import com.cleanexplorer.filemanager.provider.AppFileProvider;
import java.io.File;
import java.util.ArrayList;
import java.util.List;

public final class ShareUtils {

    private ShareUtils() {}

    public static Uri uriForFile(Context context, File file) throws Exception {
        if (file == null) throw new IllegalArgumentException("file null");
        if (Build.VERSION.SDK_INT >= 24) {
            // Use content:// directly for the target file (no copy) so apps can read it.
            return AppFileProvider.getUriForFile(context, file);
        }
        // API < 24: file:// is accepted by most targets and keeps behavior simple.
        return Uri.fromFile(file);
    }

    public static Uri uriForInstall(Context context, File file) throws Exception {
        // Install on modern Android requires content://; on old can use file://
        if (Build.VERSION.SDK_INT >= 24) {
            return AppFileProvider.getUriForFile(context, file);
        }
        return Uri.fromFile(file);
    }

    public static ArrayList<Uri> urisForFiles(Context context, List<File> files) throws Exception {
        ArrayList<Uri> out = new ArrayList<Uri>();
        if (files == null) return out;
        for (int i = 0; i < files.size(); i++) {
            File f = files.get(i);
            if (f == null || !f.exists() || f.isDirectory()) continue;
            out.add(uriForFile(context, f));
        }
        return out;
    }

    public static void grantRead(Intent intent) {
        try {
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (Throwable ignored) { }
        // ClipData helps on API 16+ for granting URI permissions, but class may not
        // exist on API 10. Use reflection and ignore failures.
        if (Build.VERSION.SDK_INT < 16) return;
        try {
            Uri data = intent.getData();
            if (data != null) {
                Object cd = Class.forName("android.content.ClipData")
                        .getMethod("newRawUri", CharSequence.class, Uri.class)
                        .invoke(null, "file", data);
                Intent.class.getMethod("setClipData", Class.forName("android.content.ClipData"))
                        .invoke(intent, cd);
                return;
            }
            android.os.Parcelable stream = intent.getParcelableExtra(Intent.EXTRA_STREAM);
            if (stream instanceof Uri) {
                Object cd = Class.forName("android.content.ClipData")
                        .getMethod("newRawUri", CharSequence.class, Uri.class)
                        .invoke(null, "file", (Uri) stream);
                Intent.class.getMethod("setClipData", Class.forName("android.content.ClipData"))
                        .invoke(intent, cd);
                return;
            }
            ArrayList list = intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
            if (list != null && !list.isEmpty() && list.get(0) instanceof Uri) {
                Class<?> clipDataClass = Class.forName("android.content.ClipData");
                Class<?> itemClass = Class.forName("android.content.ClipData$Item");
                Object cd = clipDataClass.getMethod("newRawUri", CharSequence.class, Uri.class)
                        .invoke(null, "files", (Uri) list.get(0));
                java.lang.reflect.Constructor<?> itemCtor = itemClass.getConstructor(Uri.class);
                java.lang.reflect.Method addItem = clipDataClass.getMethod("addItem", itemClass);
                for (int i = 1; i < list.size(); i++) {
                    Object o = list.get(i);
                    if (o instanceof Uri) {
                        Object item = itemCtor.newInstance((Uri) o);
                        addItem.invoke(cd, item);
                    }
                }
                Intent.class.getMethod("setClipData", clipDataClass).invoke(intent, cd);
            }
        } catch (Throwable ignored) {
            // No-op: FLAG_GRANT_READ_URI_PERMISSION is already set.
        }
    }
}
