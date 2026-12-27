package com.cleanexplorer.filemanager.util;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public final class FileFormatUtils {
    private static final SimpleDateFormat DATE_FORMAT =
            new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault());

    private FileFormatUtils() {
    }

    public static String formatSize(long bytes) {
        if (bytes < 0) {
            return "-";
        }
        if (bytes < 1024) {
            return bytes + " B";
        }
        double kb = bytes / 1024.0;
        if (kb < 1024) {
            return String.format(Locale.getDefault(), "%.1f KB", kb);
        }
        double mb = kb / 1024.0;
        if (mb < 1024) {
            return String.format(Locale.getDefault(), "%.1f MB", mb);
        }
        double gb = mb / 1024.0;
        return String.format(Locale.getDefault(), "%.2f GB", gb);
    }

    public static String formatDate(long millis) {
        if (millis <= 0) {
            return "-";
        }
        synchronized (DATE_FORMAT) {
            return DATE_FORMAT.format(new Date(millis));
        }
    }

    public static String formatPermissions(boolean canRead, boolean canWrite, boolean canExecute,
                                           boolean isDirectory) {
        StringBuilder sb = new StringBuilder();
        sb.append(isDirectory ? 'd' : '-');
        sb.append(canRead ? 'r' : '-');
        sb.append(canWrite ? 'w' : '-');
        sb.append(canExecute ? 'x' : '-');
        return sb.toString();
    }

    public static String safeName(String name) {
        if (name == null || name.trim().length() == 0) {
            return "";
        }
        return name;
    }

    public static String extensionOf(String name) {
        if (name == null) return "";
        int dot = name.lastIndexOf('.');
        if (dot <= 0 || dot == name.length() - 1) return "";
        return name.substring(dot + 1).toLowerCase(Locale.US);
    }
}
