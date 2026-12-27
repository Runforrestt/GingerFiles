package com.cleanexplorer.filemanager.core.taskmanager;

import android.graphics.drawable.Drawable;

public class ProcessEntry {
    public final String packageName;
    public final String processName;
    public final String label;
    public final Drawable icon;
    public final int pid;
    public final long memoryKb; // total PSS in KB
    public final boolean systemApp;
    public final int importance;
    public float cpuPercent; // best effort

    public ProcessEntry(String packageName, String processName, String label, Drawable icon,
                        int pid, long memoryKb, boolean systemApp, int importance) {
        this.packageName = packageName;
        this.processName = processName;
        this.label = label;
        this.icon = icon;
        this.pid = pid;
        this.memoryKb = memoryKb;
        this.systemApp = systemApp;
        this.importance = importance;
        this.cpuPercent = -1f;
    }
}
