package com.cleanexplorer.filemanager.core.fs;

import android.os.Environment;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Storage path helpers for Gingerbread/Kindle Fire era devices. Combines Environment APIs with common fallback mount points. */
public final class StoragePaths {
    private StoragePaths() {
    }

    public static File getPrimaryStorage() {
        File env = Environment.getExternalStorageDirectory();
        if (isUsableDirectory(env)) {
            return env;
        }
        String[] fallbacks = new String[] {
                "/mnt/sdcard",
                "/sdcard",
                "/storage/sdcard0",
                "/storage/emulated/0",
                "/mnt/emmc",
                "/mnt/usbdisk"
        };
        for (int i = 0; i < fallbacks.length; i++) {
            File f = new File(fallbacks[i]);
            if (isUsableDirectory(f)) {
                return f;
            }
        }
        // Last resort: return env even if not mounted; callers will show a clear error.
        if (env != null) return env;
        return new File("/sdcard");
    }

    public static File getRoot() {
        return new File("/");
    }

    public static boolean isRootLike(File dir) {
        if (dir == null) return false;
        try {
            String p = dir.getAbsolutePath();
            if (p == null) return false;
            if ("/".equals(p) || "/system".equals(p) || "/data".equals(p) || "/proc".equals(p) || "/mnt".equals(p)) return true;
            if (p.startsWith("/system/") || p.startsWith("/data/") || p.startsWith("/proc/") || p.startsWith("/root")) return true;
            return false;
        } catch (Throwable t) {
            return false;
        }
    }

    public static File getDownloads() {
        File base = getPrimaryStorage();
        String[] names = new String[] {"Download", "Downloads", "download", "downloads"};
        for (int i = 0; i < names.length; i++) {
            File f = new File(base, names[i]);
            if (f.exists() && f.isDirectory()) {
                return f;
            }
        }
        return new File(base, "Download");
    }

    public static File getMusic() {
        return firstExistingOrDefault(new String[] {"Music", "music", "My Music"});
    }

    public static File getPictures() {
        return firstExistingOrDefault(new String[] {"Pictures", "pictures", "DCIM", "Photos", "My Pictures"});
    }

    public static File getMovies() {
        return firstExistingOrDefault(new String[] {"Movies", "movies", "Video", "Videos", "My Videos"});
    }

    public static File getBackupsDir() {
        File base = getPrimaryStorage();
        File dir = new File(base, "GingerFilesBackups");
        if (!dir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        }
        return dir;
    }

    public static List<File> getQuickAccessLocations() {
        Set<String> seen = new LinkedHashSet<String>();
        List<File> result = new ArrayList<File>();
        addIfNew(result, seen, getPrimaryStorage());
        addIfNew(result, seen, getRoot());
        addIfNew(result, seen, getDownloads());
        addIfNew(result, seen, getMusic());
        addIfNew(result, seen, getPictures());
        addIfNew(result, seen, getMovies());
        return result;
    }

    private static File firstExistingOrDefault(String[] names) {
        File base = getPrimaryStorage();
        for (int i = 0; i < names.length; i++) {
            File f = new File(base, names[i]);
            if (f.exists() && f.isDirectory()) {
                return f;
            }
        }
        return new File(base, names[0]);
    }

    private static void addIfNew(List<File> list, Set<String> seen, File file) {
        if (file == null) return;
        String key = file.getAbsolutePath();
        if (!seen.contains(key)) {
            seen.add(key);
            list.add(file);
        }
    }

    private static boolean isUsableDirectory(File f) {
        return f != null && f.exists() && f.isDirectory() && f.canRead();
    }

    public static boolean isStorageMounted() {
        String state = Environment.getExternalStorageState();
        return Environment.MEDIA_MOUNTED.equals(state)
                || Environment.MEDIA_MOUNTED_READ_ONLY.equals(state);
    }
}
