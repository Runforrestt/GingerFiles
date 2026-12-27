package com.cleanexplorer.filemanager.core.fs;

import com.cleanexplorer.filemanager.util.IoUtils;
import com.cleanexplorer.filemanager.util.SafePath;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

public class FileOperator {

    public static class OperationResult {
        public final boolean success;
        public final boolean cancelled;
        public final String errorMessage;
        public final int affectedCount;

        public OperationResult(boolean success, boolean cancelled, String errorMessage, int affectedCount) {
            this.success = success;
            this.cancelled = cancelled;
            this.errorMessage = errorMessage;
            this.affectedCount = affectedCount;
        }

        public static OperationResult ok(int count) {
            return new OperationResult(true, false, null, count);
        }

        public static OperationResult fail(String msg) {
            return new OperationResult(false, false, msg, 0);
        }

        public static OperationResult cancelled(int count) {
            return new OperationResult(false, true, null, count);
        }
    }

    public interface OperationListener {
        void onProgress(String currentName, int currentIndex, int totalCount, long bytesCopied, long totalBytes);
        boolean isCancelled();
    }

    public static boolean mkdir(File dir, boolean allowRoot) {
        if (dir == null) return false;
        if (dir.exists()) return dir.isDirectory();
        if (dir.mkdirs()) return true;
        if (allowRoot && RootShell.isRootAvailable()) {
            return RootShell.mkdir(dir.getAbsolutePath());
        }
        return false;
    }

    public static boolean rename(File source, String newName, boolean allowRoot) {
        if (source == null || !SafePath.isValidName(newName)) return false;
        File target = new File(source.getParentFile(), newName.trim());
        if (target.exists()) return false;
        if (source.renameTo(target)) return true;
        if (allowRoot && RootShell.isRootAvailable()) {
            return RootShell.move(source.getAbsolutePath(), target.getAbsolutePath());
        }
        return false;
    }

    public static OperationResult deleteFiles(List<File> files, boolean allowRoot, OperationListener listener) {
        if (files == null) return OperationResult.ok(0);
        int count = 0;
        for (int i = 0; i < files.size(); i++) {
            File f = files.get(i);
            if (listener != null) {
                if (listener.isCancelled()) return OperationResult.cancelled(count);
                listener.onProgress(f.getName(), i + 1, files.size(), 0, 0);
            }
            boolean ok = deleteRecursive(f, allowRoot);
            if (ok) {
                count++;
            } else {
                // continue deleting others; report partial failure at end
            }
        }
        if (count == files.size()) return OperationResult.ok(count);
        return new OperationResult(count > 0, false, "Some items could not be deleted", count);
    }

    public static boolean deleteRecursive(File file, boolean allowRoot) {
        if (file == null || !file.exists()) return true;
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) {
                for (int i = 0; i < children.length; i++) {
                    if (!deleteRecursive(children[i], allowRoot)) {
                        // try root fallback below
                        if (!(allowRoot && RootShell.isRootAvailable())) {
                            return false;
                        }
                    }
                }
            }
        }
        if (file.delete()) return true;
        if (allowRoot && RootShell.isRootAvailable()) {
            return RootShell.deleteRecursive(file.getAbsolutePath());
        }
        return !file.exists();
    }

    public static OperationResult copyFiles(List<File> sources, File destDir, boolean allowRoot, OperationListener listener) {
        return copyOrMoveFiles(sources, destDir, false, allowRoot, listener);
    }

    public static OperationResult moveFiles(List<File> sources, File destDir, boolean allowRoot, OperationListener listener) {
        return copyOrMoveFiles(sources, destDir, true, allowRoot, listener);
    }

    private static OperationResult copyOrMoveFiles(List<File> sources, File destDir, boolean move,
                                                   boolean allowRoot, OperationListener listener) {
        if (sources == null || destDir == null) return OperationResult.fail("Invalid parameters");
        if (!destDir.exists() && !mkdir(destDir, allowRoot)) {
            return OperationResult.fail("Cannot create destination");
        }
        if (!destDir.isDirectory()) return OperationResult.fail("Destination is not a folder");

        long totalBytes = 0;
        for (int i = 0; i < sources.size(); i++) {
            totalBytes += getTotalSize(sources.get(i));
        }

        byte[] buffer = new byte[16 * 1024];
        long copiedBytes = 0;
        int count = 0;
        for (int i = 0; i < sources.size(); i++) {
            File src = sources.get(i);
            if (listener != null) {
                if (listener.isCancelled()) return OperationResult.cancelled(count);
                listener.onProgress(src.getName(), i + 1, sources.size(), copiedBytes, totalBytes);
            }

            File target = new File(destDir, src.getName());
            if (SafePath.isInside(destDir.getAbsolutePath(), src.getAbsolutePath()) && src.isDirectory()) {
                return OperationResult.fail("Cannot copy a folder into itself");
            }

            // Same-location move is a no-op.
            if (move && src.getParentFile() != null
                    && src.getParentFile().getAbsolutePath().equals(destDir.getAbsolutePath())) {
                count++;
                continue;
            }

            if (target.exists()) {
                target = SafePath.makeUnique(target);
            }

            try {
                if (move) {
                    // Try fast rename first.
                    if (src.renameTo(target)) {
                        count++;
                        copiedBytes += getTotalSize(target);
                        continue;
                    }
                }
                copiedBytes = copyRecursive(src, target, buffer, copiedBytes, totalBytes, listener);
                if (move) {
                    if (!deleteRecursive(src, allowRoot)) {
                        return OperationResult.fail("Copied but could not remove source");
                    }
                }
                count++;
            } catch (IoUtils.OperationCanceledException oce) {
                // Clean up partial target.
                deleteRecursive(target, false);
                return OperationResult.cancelled(count);
            } catch (Exception e) {
                // Root fallback for simple cases.
                boolean rootOk = false;
                if (allowRoot && RootShell.isRootAvailable()) {
                    if (move) {
                        rootOk = RootShell.move(src.getAbsolutePath(), target.getAbsolutePath());
                    } else {
                        rootOk = RootShell.copy(src.getAbsolutePath(), target.getAbsolutePath());
                    }
                }
                if (rootOk) {
                    count++;
                } else {
                    return OperationResult.fail(String.valueOf(e.getMessage()));
                }
            }
        }
        return OperationResult.ok(count);
    }

    private static long copyRecursive(File src, File target, byte[] buffer, long copiedBytes,
                                      long totalBytes, final OperationListener listener) throws IOException {
        if (src.isDirectory()) {
            if (!target.exists() && !target.mkdirs()) {
                throw new IOException("Cannot create folder: " + target.getName());
            }
            File[] children = src.listFiles();
            if (children == null) return copiedBytes;
            for (int i = 0; i < children.length; i++) {
                if (listener != null && listener.isCancelled()) {
                    throw new IoUtils.OperationCanceledException();
                }
                File child = children[i];
                File childTarget = new File(target, child.getName());
                copiedBytes = copyRecursive(child, childTarget, buffer, copiedBytes, totalBytes, listener);
            }
            // Preserve last modified where possible.
            //noinspection ResultOfMethodCallIgnored
            target.setLastModified(src.lastModified());
            return copiedBytes;
        } else {
            final long base = copiedBytes;
            IoUtils.ProgressListener pl = new IoUtils.ProgressListener() {
                @Override
                public boolean onBytes(long bytes, long total) {
                    if (listener == null) return true;
                    if (listener.isCancelled()) return false;
                    listener.onProgress(null, 0, 0, bytes, total);
                    return true;
                }
            };
            long newCopied = IoUtils.copyStreamSafe(src, target, buffer, pl, totalBytes, base);
            //noinspection ResultOfMethodCallIgnored
            target.setLastModified(src.lastModified());
            return newCopied;
        }
    }

    public static long getTotalSize(File file) {
        long[] counter = new long[] {0L};
        return getTotalSizeSafe(file, 0, counter);
    }

    private static long getTotalSizeSafe(File file, int depth, long[] counter) {
        if (file == null || !file.exists()) return 0;
        if (depth > 20) return 0;
        if (counter[0] > 50000) return 0;
        if (isDangerousPath(file)) return 0;
        if (isSymlink(file)) return 0;
        if (!file.isDirectory()) {
            try {
                counter[0]++;
                long len = file.length();
                return len < 0 ? 0 : len;
            } catch (Exception e) {
                return 0;
            }
        }
        long total = 0;
        File[] children = null;
        try { children = file.listFiles(); } catch (Throwable ignored) { children = null; }
        if (children == null) return 0;
        for (int i = 0; i < children.length; i++) {
            if (counter[0] > 50000) break;
            total += getTotalSizeSafe(children[i], depth + 1, counter);
            if (total < 0) return Long.MAX_VALUE; // overflow guard
        }
        return total;
    }

    public static int countItems(File file) {
        int[] counter = new int[] {0};
        countItemsSafe(file, 0, counter);
        return counter[0];
    }

    private static void countItemsSafe(File file, int depth, int[] counter) {
        if (file == null || !file.exists()) return;
        if (depth > 20) return;
        if (counter[0] > 50000) return;
        if (isDangerousPath(file)) return;
        if (isSymlink(file)) return;
        if (!file.isDirectory()) {
            counter[0]++;
            return;
        }
        File[] children = null;
        try { children = file.listFiles(); } catch (Throwable ignored) { children = null; }
        if (children == null) return;
        for (int i = 0; i < children.length; i++) {
            if (counter[0] > 50000) break;
            countItemsSafe(children[i], depth + 1, counter);
        }
    }

    private static boolean isDangerousPath(File file) {
        try {
            String p = file.getAbsolutePath();
            if (p == null) return false;
            return p.equals("/proc") || p.startsWith("/proc/")
                    || p.equals("/sys") || p.startsWith("/sys/")
                    || p.equals("/dev") || p.startsWith("/dev/")
                    || p.equals("/acct") || p.startsWith("/acct/")
                    || p.equals("/d") || p.startsWith("/d/");
        } catch (Throwable t) {
            return false;
        }
    }

    private static boolean isSymlink(File file) {
        try {
            if (file == null) return false;
            File canon;
            if (file.getParent() == null) {
                canon = file;
            } else {
                File canonDir = file.getParentFile().getCanonicalFile();
                canon = new File(canonDir, file.getName());
            }
            return !canon.getCanonicalFile().equals(canon.getAbsoluteFile());
        } catch (Throwable t) {
            return false;
        }
    }

    public static List<File> toFiles(List<String> paths) {
        ArrayList<File> files = new ArrayList<File>();
        if (paths == null) return files;
        for (int i = 0; i < paths.size(); i++) {
            String p = paths.get(i);
            if (p != null && p.length() > 0) {
                files.add(new File(p));
            }
        }
        return files;
    }
}
