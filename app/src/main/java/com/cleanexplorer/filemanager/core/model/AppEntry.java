package com.cleanexplorer.filemanager.core.model;

import android.graphics.drawable.Drawable;

public class AppEntry {
    public final String appLabel;
    public final String packageName;
    public final String versionName;
    public final int versionCode;
    public final String sourceDir;
    public final long size;
    public final Drawable icon;

    public AppEntry(String appLabel,
                    String packageName,
                    String versionName,
                    int versionCode,
                    String sourceDir,
                    long size,
                    Drawable icon) {
        this.appLabel = appLabel;
        this.packageName = packageName;
        this.versionName = versionName;
        this.versionCode = versionCode;
        this.sourceDir = sourceDir;
        this.size = size;
        this.icon = icon;
    }
}
