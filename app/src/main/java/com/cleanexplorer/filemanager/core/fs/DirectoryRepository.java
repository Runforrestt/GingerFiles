package com.cleanexplorer.filemanager.core.fs;

import com.cleanexplorer.filemanager.core.model.FileEntry;
import com.cleanexplorer.filemanager.core.model.SortOption;
import com.cleanexplorer.filemanager.util.FileFormatUtils;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class DirectoryRepository {

    public static class ListResult {
        public final List<FileEntry> entries;
        public final String errorMessage; // null if ok
        public final boolean usedRoot;

        public ListResult(List<FileEntry> entries, String errorMessage, boolean usedRoot) {
            this.entries = entries;
            this.errorMessage = errorMessage;
            this.usedRoot = usedRoot;
        }
    }

    public ListResult list(File dir, boolean showHidden, SortOption sortOption, boolean allowRoot) {
        if (dir == null) {
            return new ListResult(new ArrayList<FileEntry>(), "Invalid folder", false);
        }
        if (!dir.exists()) {
            return new ListResult(new ArrayList<FileEntry>(), "Not found", false);
        }
        if (!dir.isDirectory()) {
            return new ListResult(new ArrayList<FileEntry>(), "Not a folder", false);
        }

        File[] children = null;
        boolean usedRoot = false;
        try {
            children = dir.listFiles();
        } catch (SecurityException se) {
            children = null;
        }

        ArrayList<FileEntry> result = new ArrayList<FileEntry>();
        if (children != null) {
            for (int i = 0; i < children.length; i++) {
                File f = children[i];
                if (f == null) continue;
                String name = f.getName();
                if (name == null) continue;
                boolean hidden = name.startsWith(".") || f.isHidden();
                if (!showHidden && hidden) continue;
                result.add(toEntry(f));
            }
        } else {
            // listFiles() returned null: permission denied or I/O issue.
            if (allowRoot && RootShell.isRootAvailable()) {
                List<String> names = RootShell.listNames(dir.getAbsolutePath());
                if (names.size() > 0 || RootShell.canReadAsRoot(dir.getAbsolutePath())) {
                    usedRoot = true;
                    for (int i = 0; i < names.size(); i++) {
                        String name = names.get(i);
                        if (name == null || name.length() == 0) continue;
                        if (".".equals(name) || "..".equals(name)) continue;
                        if (!showHidden && name.startsWith(".")) continue;
                        File child = new File(dir, name);
                        result.add(toEntry(child));
                    }
                } else {
                    return new ListResult(result, "Cannot read this folder", false);
                }
            } else {
                return new ListResult(result, "Cannot read this folder", false);
            }
        }

        Collections.sort(result, sortOption.comparator());
        return new ListResult(result, null, usedRoot);
    }

    public ListResult search(File dir, String query, boolean showHidden, SortOption sortOption, boolean allowRoot) {
        ListResult base = list(dir, showHidden, sortOption, allowRoot);
        if (base.errorMessage != null) return base;
        if (query == null || query.trim().length() == 0) return base;
        String q = query.trim().toLowerCase();
        ArrayList<FileEntry> filtered = new ArrayList<FileEntry>();
        for (int i = 0; i < base.entries.size(); i++) {
            FileEntry e = base.entries.get(i);
            if (e.name != null && e.name.toLowerCase().contains(q)) {
                filtered.add(e);
            }
        }
        return new ListResult(filtered, null, base.usedRoot);
    }

    public static FileEntry toEntry(File f) {
        String name = f.getName();
        if (name == null || name.length() == 0) {
            name = f.getAbsolutePath();
        }
        boolean isDir = f.isDirectory();
        long size = 0;
        if (!isDir) {
            try {
                size = f.length();
            } catch (Exception ignored) {
                size = 0;
            }
        }
        long modified = 0;
        try {
            modified = f.lastModified();
        } catch (Exception ignored) {
            modified = 0;
        }
        String ext = isDir ? "" : FileFormatUtils.extensionOf(name);
        boolean canRead = false;
        boolean canWrite = false;
        boolean canExecute = false;
        boolean hidden = false;
        try { canRead = f.canRead(); } catch (Exception ignored) { }
        try { canWrite = f.canWrite(); } catch (Exception ignored) { }
        try { canExecute = f.canExecute(); } catch (Exception ignored) { }
        try { hidden = f.isHidden() || name.startsWith("."); } catch (Exception ignored) { hidden = name.startsWith("."); }
        return new FileEntry(f.getAbsolutePath(), name, isDir, size, modified, ext,
                canRead, canWrite, canExecute, hidden);
    }
}
