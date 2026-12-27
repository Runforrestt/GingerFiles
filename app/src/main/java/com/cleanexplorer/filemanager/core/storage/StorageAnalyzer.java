package com.cleanexplorer.filemanager.core.storage;

import com.cleanexplorer.filemanager.util.IconResolver;
import com.cleanexplorer.filemanager.core.fs.MimeTypeResolver;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.concurrent.atomic.AtomicBoolean;

public final class StorageAnalyzer {

    public static final int CAT_IMAGES = 0;
    public static final int CAT_VIDEO = 1;
    public static final int CAT_AUDIO = 2;
    public static final int CAT_DOCS = 3;
    public static final int CAT_APPS = 4;
    public static final int CAT_ARCHIVES = 5;
    public static final int CAT_OTHER = 6;
    public static final int CAT_COUNT = 7;

    public static class Entry {
        public final String path;
        public final String name;
        public final boolean directory;
        public final long size;
        public final int childrenCount;

        public Entry(String path, String name, boolean directory, long size, int childrenCount) {
            this.path = path;
            this.name = name;
            this.directory = directory;
            this.size = size;
            this.childrenCount = childrenCount;
        }
    }

    public static class Result {
        public final File root;
        public final long totalBytes;
        public final long[] categoryBytes = new long[CAT_COUNT];
        public final int[] categoryCounts = new int[CAT_COUNT];
        public final int fileCount;
        public final int dirCount;
        public final ArrayList<Entry> topFolders;
        public final ArrayList<Entry> topFiles;
        public final boolean cancelled;
        public final String error;

        public Result(File root, long totalBytes, long[] catBytes, int[] catCounts, int fileCount, int dirCount,
                      ArrayList<Entry> topFolders, ArrayList<Entry> topFiles, boolean cancelled, String error) {
            this.root = root;
            this.totalBytes = totalBytes;
            System.arraycopy(catBytes, 0, this.categoryBytes, 0, CAT_COUNT);
            System.arraycopy(catCounts, 0, this.categoryCounts, 0, CAT_COUNT);
            this.fileCount = fileCount;
            this.dirCount = dirCount;
            this.topFolders = topFolders;
            this.topFiles = topFiles;
            this.cancelled = cancelled;
            this.error = error;
        }
    }

    public interface ProgressListener {
        void onProgress(String currentPath, int files, int dirs, long bytes);
    }

    private static class MutableResult {
        long totalBytes;
        long[] categoryBytes = new long[CAT_COUNT];
        int[] categoryCounts = new int[CAT_COUNT];
        int fileCount;
        int dirCount;
        int visited;
        ArrayList<Entry> topFiles = new ArrayList<Entry>();
        ArrayList<Entry> topFolders = new ArrayList<Entry>();
    }

    private StorageAnalyzer() {}

    public static Result analyze(File root, AtomicBoolean cancel, ProgressListener listener) {
        if (root == null) {
            return new Result(null, 0, new long[CAT_COUNT], new int[CAT_COUNT], 0, 0,
                    new ArrayList<Entry>(), new ArrayList<Entry>(), false, "No path");
        }
        MutableResult mr = new MutableResult();
        try {
            scanDir(root, 0, cancel, listener, mr);
        } catch (Throwable t) {
            return new Result(root, mr.totalBytes, mr.categoryBytes, mr.categoryCounts, mr.fileCount, mr.dirCount,
                    trimTop(mr.topFolders), trimTop(mr.topFiles), isCancelled(cancel), String.valueOf(t.getMessage()));
        }
        return new Result(root, mr.totalBytes, mr.categoryBytes, mr.categoryCounts, mr.fileCount, mr.dirCount,
                trimTop(mr.topFolders), trimTop(mr.topFiles), isCancelled(cancel), null);
    }

    private static long scanDir(File dir, int depth, AtomicBoolean cancel, ProgressListener listener, MutableResult mr) {
        if (dir == null || isCancelled(cancel)) return 0;
        if (depth > 40) return 0;
        if (mr.visited > 300000) return 0;
        try {
            String p = dir.getAbsolutePath();
            if (p != null && (p.equals("/proc") || p.startsWith("/proc/")
                    || p.equals("/sys") || p.startsWith("/sys/")
                    || p.equals("/dev") || p.startsWith("/dev/")
                    || p.equals("/acct") || p.startsWith("/acct/")
                    || p.equals("/d") || p.startsWith("/d/"))) {
                return 0;
            }
        } catch (Throwable ignored) { }
        File[] children = null;
        try {
            children = dir.listFiles();
        } catch (Throwable ignored) { }
        if (children == null) return 0;

        long dirTotal = 0;
        for (int i = 0; i < children.length; i++) {
            if (isCancelled(cancel)) break;
            File f = children[i];
            if (f == null) continue;
            mr.visited++;
            try {
                String name = f.getName();
                if (name == null) continue;
                if (".".equals(name) || "..".equals(name)) continue;
                if (isSymlink(f)) continue;

                if (f.isDirectory()) {
                    mr.dirCount++;
                    long sub = scanDir(f, depth + 1, cancel, listener, mr);
                    dirTotal += sub;
                    addTopFolder(mr.topFolders, new Entry(f.getAbsolutePath(), name, true, sub, 0));
                    if ((mr.dirCount + mr.fileCount) % 200 == 0 && listener != null) {
                        listener.onProgress(f.getAbsolutePath(), mr.fileCount, mr.dirCount, mr.totalBytes);
                    }
                } else if (f.isFile()) {
                    long size = f.length();
                    if (size < 0) size = 0;
                    mr.fileCount++;
                    mr.totalBytes += size;
                    dirTotal += size;
                    addCategory(mr, name, size);
                    addTopFile(mr.topFiles, new Entry(f.getAbsolutePath(), name, false, size, 0));
                    if ((mr.fileCount % 250) == 0 && listener != null) {
                        listener.onProgress(f.getAbsolutePath(), mr.fileCount, mr.dirCount, mr.totalBytes);
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        return dirTotal;
    }

    private static boolean isSymlink(File file) {
        try {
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

    private static void addCategory(MutableResult mr, String name, long size) {
        String ext = MimeTypeResolver.extension(name == null ? "" : name.toLowerCase());
        int cat = CAT_OTHER;
        if (IconResolver.isImage(ext)) cat = CAT_IMAGES;
        else if (isVideoExt(ext)) cat = CAT_VIDEO;
        else if (isAudioExt(ext)) cat = CAT_AUDIO;
        else if (IconResolver.isEbook(ext) || isDocExt(ext)) cat = CAT_DOCS;
        else if (IconResolver.isApk(ext)) cat = CAT_APPS;
        else if (IconResolver.isArchive(ext)) cat = CAT_ARCHIVES;
        else cat = CAT_OTHER;
        mr.categoryBytes[cat] += size;
        mr.categoryCounts[cat] += 1;
    }

    private static boolean isVideoExt(String ext) {
        return "mp4".equals(ext)||"3gp".equals(ext)||"mkv".equals(ext)||"avi".equals(ext)||"webm".equals(ext)||"mov".equals(ext)||"wmv".equals(ext)||"flv".equals(ext)||"m4v".equals(ext)||"mpg".equals(ext)||"mpeg".equals(ext);
    }
    private static boolean isAudioExt(String ext) {
        return "mp3".equals(ext)||"wav".equals(ext)||"ogg".equals(ext)||"m4a".equals(ext)||"aac".equals(ext)||"flac".equals(ext)||"amr".equals(ext)||"mid".equals(ext)||"midi".equals(ext)||"wma".equals(ext);
    }
    private static boolean isDocExt(String ext) {
        return "pdf".equals(ext)||"doc".equals(ext)||"docx".equals(ext)||"xls".equals(ext)||"xlsx".equals(ext)||"ppt".equals(ext)||"pptx".equals(ext)||"txt".equals(ext)||"rtf".equals(ext)||"odt".equals(ext)||"ods".equals(ext)||"csv".equals(ext)||"html".equals(ext)||"htm".equals(ext)||"xml".equals(ext)||"json".equals(ext);
    }

    private static void addTopFile(ArrayList<Entry> list, Entry e) {
        if (e == null || e.size <= 0) return;
        if (list.size() < 60) { list.add(e); return; }
        int minIdx = 0; long min = list.get(0).size;
        for (int i = 1; i < list.size(); i++) { if (list.get(i).size < min) { min = list.get(i).size; minIdx = i; } }
        if (e.size > min) list.set(minIdx, e);
    }

    private static void addTopFolder(ArrayList<Entry> list, Entry e) {
        if (e == null || e.size <= 0) return;
        if (list.size() < 60) { list.add(e); return; }
        int minIdx = 0; long min = list.get(0).size;
        for (int i = 1; i < list.size(); i++) { if (list.get(i).size < min) { min = list.get(i).size; minIdx = i; } }
        if (e.size > min) list.set(minIdx, e);
    }

    private static ArrayList<Entry> trimTop(ArrayList<Entry> list) {
        ArrayList<Entry> out = new ArrayList<Entry>(list);
        Collections.sort(out, new Comparator<Entry>() {
            @Override
            public int compare(Entry a, Entry b) {
                if (a.size > b.size) return -1;
                if (a.size < b.size) return 1;
                return a.name.compareToIgnoreCase(b.name);
            }
        });
        if (out.size() > 30) return new ArrayList<Entry>(out.subList(0, 30));
        return out;
    }

    private static boolean isCancelled(AtomicBoolean cancel) {
        return cancel != null && cancel.get();
    }
}
