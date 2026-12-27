package com.cleanexplorer.filemanager.util;

import android.app.Activity;
import android.content.Context;
import android.os.Build;

public final class PermissionUtils {

    public static final int REQ_STORAGE = 1001;

    private static final String PERM_READ = "android.permission.READ_EXTERNAL_STORAGE";
    private static final String PERM_WRITE = "android.permission.WRITE_EXTERNAL_STORAGE";

    private PermissionUtils() {}

    public static boolean hasStoragePermission(Context context) {
        if (Build.VERSION.SDK_INT < 23) {
            return true;
        }
        try {
            int granted = 0; // PackageManager.PERMISSION_GRANTED
            java.lang.reflect.Method check = Context.class.getMethod("checkSelfPermission", String.class);
            Object wr = check.invoke(context, PERM_WRITE);
            Object rr = check.invoke(context, PERM_READ);
            int w = (wr instanceof Integer) ? ((Integer) wr).intValue() : -1;
            int r = (rr instanceof Integer) ? ((Integer) rr).intValue() : -1;
            return w == granted && r == granted;
        } catch (Throwable t) {
            // If reflection fails on a device that should support it, fail open to avoid blocking.
            return true;
        }
    }

    public static boolean shouldRequestStoragePermission(Activity activity) {
        if (Build.VERSION.SDK_INT < 23) return false;
        return !hasStoragePermission(activity);
    }

    public static void requestStoragePermission(Activity activity) {
        if (Build.VERSION.SDK_INT < 23) return;
        try {
            java.lang.reflect.Method req = Activity.class.getMethod("requestPermissions", String[].class, int.class);
            req.invoke(activity, new String[] { PERM_READ, PERM_WRITE }, Integer.valueOf(REQ_STORAGE));
        } catch (Throwable ignored) {
            // Some odd ROMs may throw; ignore.
        }
    }
}
