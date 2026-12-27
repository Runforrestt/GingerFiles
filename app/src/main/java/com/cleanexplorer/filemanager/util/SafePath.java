package com.cleanexplorer.filemanager.util;

import java.io.File;

public final class SafePath {
    private SafePath() {
    }

    public static boolean isValidName(String name) {
        if (name == null) return false;
        String trimmed = name.trim();
        if (trimmed.length() == 0) return false;
        if (".".equals(trimmed) || "..".equals(trimmed)) return false;
        if (trimmed.contains("/") || trimmed.contains("\\")) return false;
        if (trimmed.contains("\0")) return false;
        return true;
    }

    public static String sanitizeName(String name) {
        if (name == null) return "";
        return name.trim();
    }

    public static boolean isInside(String childPath, String parentPath) {
        if (childPath == null || parentPath == null) return false;
        String c = normalize(childPath);
        String p = normalize(parentPath);
        if (c.equals(p)) return true;
        if (!p.endsWith("/")) p = p + "/";
        return c.startsWith(p);
    }

    public static String normalize(String path) {
        if (path == null) return "";
        try {
            return new File(path).getCanonicalPath();
        } catch (Exception e) {
            return new File(path).getAbsolutePath();
        }
    }

    public static File makeUnique(File target) {
        if (!target.exists()) return target;
        String name = target.getName();
        File parent = target.getParentFile();
        String base = name;
        String ext = "";
        int dot = name.lastIndexOf('.');
        if (dot > 0) {
            base = name.substring(0, dot);
            ext = name.substring(dot);
        }
        int i = 1;
        while (i < 10000) {
            File candidate = new File(parent, base + " (" + i + ")" + ext);
            if (!candidate.exists()) return candidate;
            i++;
        }
        return new File(parent, base + "_" + System.currentTimeMillis() + ext);
    }
}
