package com.cleanexplorer.filemanager.core.fs;

import android.content.Context;

import com.cleanexplorer.filemanager.util.IoUtils;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.util.ArrayList;
import java.util.List;

public final class RecycleBinManager {
    public static final class Entry {
        public final String id;
        public final String originalPath;
        public final String storedName;
        public final long deletedAt;
        public final boolean directory;

        public Entry(String id, String originalPath, String storedName, long deletedAt, boolean directory) {
            this.id = id;
            this.originalPath = originalPath;
            this.storedName = storedName;
            this.deletedAt = deletedAt;
            this.directory = directory;
        }
    }

    private final Context context;

    public RecycleBinManager(Context context) {
        this.context = context.getApplicationContext();
    }

    public File getBinDir() {
        File base = context.getFilesDir();
        File dir = new File(base, "recycle_bin");
        if (!dir.exists()) //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        return dir;
    }

    private File getIndexFile() {
        return new File(getBinDir(), "index.tsv");
    }

    public synchronized List<Entry> list() {
        ArrayList<Entry> out = new ArrayList<Entry>();
        File idx = getIndexFile();
        if (!idx.exists()) return out;
        BufferedReader br = null;
        try {
            br = new BufferedReader(new InputStreamReader(new FileInputStream(idx), "UTF-8"));
            String line;
            while ((line = br.readLine()) != null) {
                if (line.trim().length() == 0) continue;
                String[] p = line.split("\t", -1);
                if (p.length < 5) continue;
                long ts = 0;
                try { ts = Long.parseLong(p[3]); } catch (Throwable ignored) {}
                boolean dir = "1".equals(p[4]);
                out.add(new Entry(p[0], unesc(p[1]), p[2], ts, dir));
            }
        } catch (Throwable ignored) {
        } finally {
            IoUtils.closeQuietly(br);
        }
        return out;
    }

    public synchronized Entry moveToBin(File src) throws Exception {
        if (src == null || !src.exists()) throw new IllegalArgumentException("Not found");
        File bin = getBinDir();
        String id = String.valueOf(System.currentTimeMillis()) + "_" + Math.abs(src.getName().hashCode());
        String stored = id + "_" + safeName(src.getName());
        File dst = new File(bin, stored);
        if (!src.renameTo(dst)) {
            // fallback copy+delete
            if (src.isDirectory()) {
                copyDirRecursive(src, dst);
                deleteRecursiveSimple(src);
            } else {
                copyFileSimple(src, dst);
                //noinspection ResultOfMethodCallIgnored
                src.delete();
            }
        }
        Entry e = new Entry(id, src.getAbsolutePath(), stored, System.currentTimeMillis(), dst.isDirectory());
        append(e);
        return e;
    }

    public synchronized boolean restore(Entry e) throws Exception {
        if (e == null) return false;
        File stored = new File(getBinDir(), e.storedName);
        if (!stored.exists()) {
            removeFromIndex(e.id);
            return false;
        }
        File dest = new File(e.originalPath);
        File parent = dest.getParentFile();
        if (parent != null && !parent.exists()) //noinspection ResultOfMethodCallIgnored
            parent.mkdirs();
        File finalDest = dest;
        if (finalDest.exists()) {
            String name = finalDest.getName();
            String dot = "";
            String base = name;
            int idx = name.lastIndexOf('.');
            if (idx > 0) { base = name.substring(0, idx); dot = name.substring(idx); }
            finalDest = new File(parent, base + "_restored" + dot);
        }
        boolean ok = stored.renameTo(finalDest);
        if (!ok) {
            if (stored.isDirectory()) {
                copyDirRecursive(stored, finalDest);
                deleteRecursiveSimple(stored);
            } else {
                copyFileSimple(stored, finalDest);
                //noinspection ResultOfMethodCallIgnored
                stored.delete();
            }
            ok = finalDest.exists();
        }
        if (ok) removeFromIndex(e.id);
        return ok;
    }

    public synchronized void deletePermanently(Entry e) {
        if (e == null) return;
        File stored = new File(getBinDir(), e.storedName);
        deleteRecursiveSimple(stored);
        removeFromIndex(e.id);
    }

    public synchronized void clear() {
        List<Entry> all = list();
        for (int i = 0; i < all.size(); i++) {
            File stored = new File(getBinDir(), all.get(i).storedName);
            deleteRecursiveSimple(stored);
        }
        File idx = getIndexFile();
        //noinspection ResultOfMethodCallIgnored
        idx.delete();
    }

    private void deleteRecursiveSimple(File f) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) {
            File[] children = f.listFiles();
            if (children != null) {
                for (int i = 0; i < children.length; i++) deleteRecursiveSimple(children[i]);
            }
        }
        //noinspection ResultOfMethodCallIgnored
        f.delete();
    }

    private void copyDirRecursive(File src, File dst) throws Exception {
        if (!dst.exists() && !dst.mkdirs()) throw new RuntimeException("Cannot create dir: " + dst);
        File[] children = src.listFiles();
        if (children == null) return;
        for (int i = 0; i < children.length; i++) {
            File c = children[i];
            File d = new File(dst, c.getName());
            if (c.isDirectory()) copyDirRecursive(c, d);
            else copyFileSimple(c, d);
        }
    }

    private void copyFileSimple(File src, File dst) throws Exception {
        File parent = dst.getParentFile();
        if (parent != null && !parent.exists()) //noinspection ResultOfMethodCallIgnored
            parent.mkdirs();
        java.io.InputStream in = null;
        java.io.OutputStream out = null;
        try {
            in = new BufferedInputStream(new FileInputStream(src), 16 * 1024);
            out = new BufferedOutputStream(new FileOutputStream(dst), 16 * 1024);
            byte[] buf = new byte[16 * 1024];
            int n;
            while ((n = in.read(buf)) != -1) {
                if (n > 0) out.write(buf, 0, n);
            }
            out.flush();
        } finally {
            IoUtils.closeQuietly(out);
            IoUtils.closeQuietly(in);
        }
    }

    private void append(Entry e) {
        BufferedWriter bw = null;
        try {
            bw = new BufferedWriter(new OutputStreamWriter(new FileOutputStream(getIndexFile(), true), "UTF-8"));
            bw.write(e.id); bw.write('\t');
            bw.write(esc(e.originalPath)); bw.write('\t');
            bw.write(e.storedName); bw.write('\t');
            bw.write(String.valueOf(e.deletedAt)); bw.write('\t');
            bw.write(e.directory ? "1" : "0");
            bw.write('\n');
            bw.flush();
        } catch (Throwable ignored) {
        } finally {
            IoUtils.closeQuietly(bw);
        }
    }

    private void removeFromIndex(String id) {
        List<Entry> all = list();
        BufferedWriter bw = null;
        try {
            bw = new BufferedWriter(new OutputStreamWriter(new FileOutputStream(getIndexFile(), false), "UTF-8"));
            for (int i = 0; i < all.size(); i++) {
                Entry e = all.get(i);
                if (e.id.equals(id)) continue;
                bw.write(e.id); bw.write('\t');
                bw.write(esc(e.originalPath)); bw.write('\t');
                bw.write(e.storedName); bw.write('\t');
                bw.write(String.valueOf(e.deletedAt)); bw.write('\t');
                bw.write(e.directory ? "1" : "0");
                bw.write('\n');
            }
            bw.flush();
        } catch (Throwable ignored) {
        } finally {
            IoUtils.closeQuietly(bw);
        }
    }

    private static String safeName(String name) {
        if (name == null) return "item";
        String s = name.replace('/', '_').replace('\\', '_').replace('\t', '_').replace('\n', '_');
        if (s.length() > 60) s = s.substring(0, 60);
        if (s.trim().length() == 0) return "item";
        return s;
    }

    private static String esc(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n").replace("\r", "\\r");
    }

    private static String unesc(String s) {
        if (s == null) return "";
        StringBuilder out = new StringBuilder();
        boolean esc = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (esc) {
                if (c == 't') out.append('\t');
                else if (c == 'n') out.append('\n');
                else if (c == 'r') out.append('\r');
                else out.append(c);
                esc = false;
            } else if (c == '\\') {
                esc = true;
            } else {
                out.append(c);
            }
        }
        if (esc) out.append('\\');
        return out.toString();
    }
}
