package com.cleanexplorer.filemanager.core.fs;

import com.cleanexplorer.filemanager.util.IoUtils;
import com.cleanexplorer.filemanager.util.SafePath;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.List;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/** Archive support for API 10 (Java 5/6 runtime on Android 2.3). Native: ZIP/JAR/APK (zip), GZ (single-file), TAR, TAR.GZ/TGZ. */
public final class ArchiveManager {

    public interface ArchiveListener {
        void onProgress(String currentName, int index, int total, long bytesDone, long totalBytes);
        boolean isCancelled();
    }

    public static class ArchiveResult {
        public final boolean success;
        public final boolean cancelled;
        public final String errorMessage;
        public final int count;

        public ArchiveResult(boolean success, boolean cancelled, String errorMessage, int count) {
            this.success = success;
            this.cancelled = cancelled;
            this.errorMessage = errorMessage;
            this.count = count;
        }

        public static ArchiveResult ok(int count) {
            return new ArchiveResult(true, false, null, count);
        }

        public static ArchiveResult fail(String msg) {
            return new ArchiveResult(false, false, msg, 0);
        }

        public static ArchiveResult cancelled(int count) {
            return new ArchiveResult(false, true, null, count);
        }
    }

    private ArchiveManager() { }

    public static boolean isSupportedExtract(String name) {
        String lower = lower(name);
        return lower.endsWith(".zip") || lower.endsWith(".jar") || lower.endsWith(".apk")
                || lower.endsWith(".epub")
                || lower.endsWith(".tar") || lower.endsWith(".tar.gz") || lower.endsWith(".tgz")
                || lower.endsWith(".gz");
    }

    public static boolean isSupportedCompress(String name) {
        String lower = lower(name);
        return lower.endsWith(".zip") || lower.endsWith(".tar") || lower.endsWith(".tar.gz")
                || lower.endsWith(".tgz") || lower.endsWith(".gz");
    }

    public static String formatLabel(String name) {
        String lower = lower(name);
        if (lower.endsWith(".tar.gz")) return "TAR.GZ";
        if (lower.endsWith(".tgz")) return "TGZ";
        if (lower.endsWith(".tar")) return "TAR";
        if (lower.endsWith(".gz")) return "GZ";
        if (lower.endsWith(".zip") || lower.endsWith(".jar") || lower.endsWith(".apk") || lower.endsWith(".epub")) return "ZIP";
        if (lower.endsWith(".rar")) return "RAR";
        if (lower.endsWith(".7z")) return "7Z";
        if (lower.endsWith(".bz2")) return "BZ2";
        if (lower.endsWith(".xz")) return "XZ";
        return "ARCHIVE";
    }

    public static ArchiveResult extract(File archive, File destDir, ArchiveListener listener) {
        if (archive == null || !archive.exists() || !archive.isFile()) {
            return ArchiveResult.fail("Invalid archive file");
        }
        if (destDir == null) return ArchiveResult.fail("Invalid destination");
        if (!destDir.exists() && !destDir.mkdirs()) {
            return ArchiveResult.fail("Cannot create destination");
        }
        String lower = lower(archive.getName());
        try {
            if (lower.endsWith(".zip") || lower.endsWith(".jar") || lower.endsWith(".apk") || lower.endsWith(".epub")) {
                return extractZip(archive, destDir, listener);
            } else if (lower.endsWith(".tar.gz") || lower.endsWith(".tgz")) {
                return extractTarGz(archive, destDir, listener);
            } else if (lower.endsWith(".tar")) {
                return extractTar(archive, destDir, listener);
            } else if (lower.endsWith(".gz")) {
                return extractGz(archive, destDir, listener);
            } else {
                return ArchiveResult.fail("Format not supported for internal extraction: " + formatLabel(archive.getName()));
            }
        } catch (IoUtils.OperationCanceledException e) {
            return ArchiveResult.cancelled(0);
        } catch (Throwable t) {
            return ArchiveResult.fail(String.valueOf(t.getMessage()));
        }
    }

    public static ArchiveResult compress(List<File> sources, File outFile, ArchiveListener listener) {
        if (sources == null || sources.size() == 0) return ArchiveResult.fail("No files selected");
        if (outFile == null) return ArchiveResult.fail("Invalid target");
        String lower = lower(outFile.getName());
        try {
            if (lower.endsWith(".zip")) {
                return compressZip(sources, outFile, listener);
            } else if (lower.endsWith(".tar.gz") || lower.endsWith(".tgz")) {
                return compressTarGz(sources, outFile, listener);
            } else if (lower.endsWith(".tar")) {
                return compressTar(sources, outFile, listener);
            } else if (lower.endsWith(".gz")) {
                if (sources.size() != 1 || sources.get(0).isDirectory()) {
                    return ArchiveResult.fail("GZ can compress only one file");
                }
                return compressGz(sources.get(0), outFile, listener);
            } else {
                return compressZip(sources, outFile, listener);
            }
        } catch (IoUtils.OperationCanceledException e) {
            //noinspection ResultOfMethodCallIgnored
            outFile.delete();
            return ArchiveResult.cancelled(0);
        } catch (Throwable t) {
            //noinspection ResultOfMethodCallIgnored
            outFile.delete();
            return ArchiveResult.fail(String.valueOf(t.getMessage()));
        }
    }

    private static String lower(String s) {
        return s == null ? "" : s.toLowerCase(java.util.Locale.US);
    }

    // ---------------- ZIP ----------------

    private static ArchiveResult compressZip(List<File> sources, File zipFile, ArchiveListener listener) throws IOException {
        long totalBytes = 0;
        for (int i = 0; i < sources.size(); i++) totalBytes += FileOperator.getTotalSize(sources.get(i));
        FileOutputStream fos = null;
        BufferedOutputStream bos = null;
        ZipOutputStream zos = null;
        byte[] buffer = new byte[16 * 1024];
        long[] bytesDone = new long[] { 0 };
        try {
            File parent = zipFile.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            fos = new FileOutputStream(zipFile);
            bos = new BufferedOutputStream(fos);
            zos = new ZipOutputStream(bos);
            int count = 0;
            for (int i = 0; i < sources.size(); i++) {
                File src = sources.get(i);
                addZipEntry(src, src.getName(), zos, buffer, bytesDone, totalBytes, listener, i + 1, sources.size());
                count++;
            }
            zos.flush();
            bos.flush();
            fos.flush();
            return ArchiveResult.ok(count);
        } finally {
            IoUtils.closeQuietly(zos);
            IoUtils.closeQuietly(bos);
            IoUtils.closeQuietly(fos);
        }
    }

    private static void addZipEntry(File file, String entryName, ZipOutputStream zos, byte[] buffer,
                                    long[] bytesDone, long totalBytes, ArchiveListener listener,
                                    int index, int total) throws IOException {
        if (file == null) return;
        if (listener != null) {
            if (listener.isCancelled()) throw new IoUtils.OperationCanceledException();
            listener.onProgress(file.getName(), index, total, bytesDone[0], totalBytes);
        }
        if (file.isDirectory()) {
            String dirEntry = entryName.endsWith("/") ? entryName : (entryName + "/");
            zos.putNextEntry(new ZipEntry(dirEntry));
            zos.closeEntry();
            File[] children = file.listFiles();
            if (children != null) {
                for (int i = 0; i < children.length; i++) {
                    addZipEntry(children[i], dirEntry + children[i].getName(), zos, buffer, bytesDone, totalBytes, listener, index, total);
                }
            }
            return;
        }
        FileInputStream fis = null;
        BufferedInputStream bis = null;
        try {
            ZipEntry entry = new ZipEntry(entryName);
            entry.setTime(file.lastModified());
            zos.putNextEntry(entry);
            fis = new FileInputStream(file);
            bis = new BufferedInputStream(fis);
            int read;
            while ((read = bis.read(buffer)) != -1) {
                zos.write(buffer, 0, read);
                bytesDone[0] += read;
                if (listener != null) {
                    if (listener.isCancelled()) throw new IoUtils.OperationCanceledException();
                    listener.onProgress(file.getName(), index, total, bytesDone[0], totalBytes);
                }
            }
            zos.closeEntry();
        } finally {
            IoUtils.closeQuietly(bis);
            IoUtils.closeQuietly(fis);
        }
    }

    private static ArchiveResult extractZip(File zipFile, File destDir, ArchiveListener listener) throws IOException {
        FileInputStream fis = null;
        BufferedInputStream bis = null;
        ZipInputStream zis = null;
        byte[] buffer = new byte[16 * 1024];
        long bytesDone = 0;
        long totalBytes = zipFile.length();
        int count = 0;
        try {
            fis = new FileInputStream(zipFile);
            bis = new BufferedInputStream(fis);
            zis = new ZipInputStream(bis);
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                if (listener != null && listener.isCancelled()) throw new IoUtils.OperationCanceledException();
                String name = entry.getName();
                if (name == null) { zis.closeEntry(); continue; }
                if (!isSafeName(name)) { zis.closeEntry(); continue; }
                File outFile = safeOutFile(destDir, name);
                if (outFile == null) { zis.closeEntry(); continue; }
                if (entry.isDirectory()) {
                    if (!outFile.exists()) outFile.mkdirs();
                    zis.closeEntry();
                    continue;
                }
                File parent = outFile.getParentFile();
                if (parent != null && !parent.exists()) parent.mkdirs();
                if (outFile.exists()) outFile = SafePath.makeUnique(outFile);
                FileOutputStream fos = null;
                BufferedOutputStream bos = null;
                try {
                    fos = new FileOutputStream(outFile);
                    bos = new BufferedOutputStream(fos);
                    int read;
                    while ((read = zis.read(buffer)) != -1) {
                        bos.write(buffer, 0, read);
                        bytesDone += read;
                        if (listener != null) {
                            if (listener.isCancelled()) throw new IoUtils.OperationCanceledException();
                            listener.onProgress(outFile.getName(), count + 1, -1, bytesDone, totalBytes);
                        }
                    }
                    bos.flush();
                } finally {
                    IoUtils.closeQuietly(bos);
                    IoUtils.closeQuietly(fos);
                }
                long time = entry.getTime();
                if (time > 0) outFile.setLastModified(time);
                zis.closeEntry();
                count++;
            }
            return ArchiveResult.ok(count);
        } finally {
            IoUtils.closeQuietly(zis);
            IoUtils.closeQuietly(bis);
            IoUtils.closeQuietly(fis);
        }
    }

    // ---------------- GZ (single file) ----------------

    private static ArchiveResult compressGz(File src, File outFile, ArchiveListener listener) throws IOException {
        FileInputStream fis = null;
        BufferedInputStream bis = null;
        FileOutputStream fos = null;
        GZIPOutputStream gzos = null;
        byte[] buffer = new byte[16 * 1024];
        long total = src.length();
        long done = 0;
        try {
            File parent = outFile.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            fis = new FileInputStream(src);
            bis = new BufferedInputStream(fis);
            fos = new FileOutputStream(outFile);
            gzos = new GZIPOutputStream(fos);
            int read;
            while ((read = bis.read(buffer)) != -1) {
                gzos.write(buffer, 0, read);
                done += read;
                if (listener != null) {
                    if (listener.isCancelled()) throw new IoUtils.OperationCanceledException();
                    listener.onProgress(src.getName(), 1, 1, done, total);
                }
            }
            gzos.finish();
            return ArchiveResult.ok(1);
        } finally {
            IoUtils.closeQuietly(gzos);
            IoUtils.closeQuietly(fos);
            IoUtils.closeQuietly(bis);
            IoUtils.closeQuietly(fis);
        }
    }

    private static ArchiveResult extractGz(File gzFile, File destDir, ArchiveListener listener) throws IOException {
        String name = gzFile.getName();
        String lower = lower(name);
        if (lower.endsWith(".gz")) name = name.substring(0, name.length() - 3);
        if (name.length() == 0) name = "extracted.bin";
        File outFile = new File(destDir, name);
        if (outFile.exists()) outFile = SafePath.makeUnique(outFile);

        FileInputStream fis = null;
        GZIPInputStream gzis = null;
        FileOutputStream fos = null;
        BufferedOutputStream bos = null;
        byte[] buffer = new byte[16 * 1024];
        long total = gzFile.length();
        long done = 0;
        try {
            fis = new FileInputStream(gzFile);
            gzis = new GZIPInputStream(fis);
            fos = new FileOutputStream(outFile);
            bos = new BufferedOutputStream(fos);
            int read;
            while ((read = gzis.read(buffer)) != -1) {
                bos.write(buffer, 0, read);
                done += read;
                if (listener != null) {
                    if (listener.isCancelled()) {
                        IoUtils.closeQuietly(bos);
                        IoUtils.closeQuietly(fos);
                        outFile.delete();
                        throw new IoUtils.OperationCanceledException();
                    }
                    listener.onProgress(outFile.getName(), 1, 1, done, total);
                }
            }
            bos.flush();
            return ArchiveResult.ok(1);
        } finally {
            IoUtils.closeQuietly(bos);
            IoUtils.closeQuietly(fos);
            IoUtils.closeQuietly(gzis);
            IoUtils.closeQuietly(fis);
        }
    }

    // ---------------- TAR ----------------

    private static ArchiveResult compressTar(List<File> sources, File outFile, ArchiveListener listener) throws IOException {
        FileOutputStream fos = null;
        BufferedOutputStream bos = null;
        TarOutputStream tos = null;
        long totalBytes = 0;
        for (int i = 0; i < sources.size(); i++) totalBytes += FileOperator.getTotalSize(sources.get(i));
        long[] bytesDone = new long[] { 0 };
        try {
            File parent = outFile.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            fos = new FileOutputStream(outFile);
            bos = new BufferedOutputStream(fos);
            tos = new TarOutputStream(bos);
            for (int i = 0; i < sources.size(); i++) {
                addTarEntry(sources.get(i), sources.get(i).getName(), tos, bytesDone, totalBytes, listener, i + 1, sources.size());
            }
            tos.finish();
            bos.flush();
            return ArchiveResult.ok(sources.size());
        } finally {
            IoUtils.closeQuietly(tos);
            IoUtils.closeQuietly(bos);
            IoUtils.closeQuietly(fos);
        }
    }

    private static ArchiveResult compressTarGz(List<File> sources, File outFile, ArchiveListener listener) throws IOException {
        FileOutputStream fos = null;
        BufferedOutputStream bos = null;
        GZIPOutputStream gzos = null;
        TarOutputStream tos = null;
        long totalBytes = 0;
        for (int i = 0; i < sources.size(); i++) totalBytes += FileOperator.getTotalSize(sources.get(i));
        long[] bytesDone = new long[] { 0 };
        try {
            File parent = outFile.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            fos = new FileOutputStream(outFile);
            bos = new BufferedOutputStream(fos);
            gzos = new GZIPOutputStream(bos);
            tos = new TarOutputStream(gzos);
            for (int i = 0; i < sources.size(); i++) {
                addTarEntry(sources.get(i), sources.get(i).getName(), tos, bytesDone, totalBytes, listener, i + 1, sources.size());
            }
            tos.finish();
            gzos.finish();
            return ArchiveResult.ok(sources.size());
        } finally {
            IoUtils.closeQuietly(tos);
            IoUtils.closeQuietly(gzos);
            IoUtils.closeQuietly(bos);
            IoUtils.closeQuietly(fos);
        }
    }

    private static void addTarEntry(File file, String entryName, TarOutputStream tos,
                                    long[] bytesDone, long totalBytes, ArchiveListener listener,
                                    int index, int total) throws IOException {
        if (file == null) return;
        if (listener != null) {
            if (listener.isCancelled()) throw new IoUtils.OperationCanceledException();
            listener.onProgress(file.getName(), index, total, bytesDone[0], totalBytes);
        }
        if (file.isDirectory()) {
            String dirName = entryName.endsWith("/") ? entryName : (entryName + "/");
            TarHeader dirHeader = new TarHeader();
            dirHeader.name = dirName;
            dirHeader.size = 0;
            dirHeader.mode = 0755;
            dirHeader.modTime = file.lastModified() / 1000L;
            dirHeader.isDirectory = true;
            tos.putNextEntry(dirHeader);
            tos.closeEntry();
            File[] children = file.listFiles();
            if (children != null) {
                for (int i = 0; i < children.length; i++) {
                    addTarEntry(children[i], dirName + children[i].getName(), tos, bytesDone, totalBytes, listener, index, total);
                }
            }
            return;
        }

        TarHeader header = new TarHeader();
        header.name = entryName;
        header.size = file.length();
        header.mode = 0644;
        header.modTime = file.lastModified() / 1000L;
        header.isDirectory = false;
        tos.putNextEntry(header);
        FileInputStream fis = null;
        BufferedInputStream bis = null;
        try {
            fis = new FileInputStream(file);
            bis = new BufferedInputStream(fis);
            byte[] buffer = new byte[16 * 1024];
            int read;
            while ((read = bis.read(buffer)) != -1) {
                tos.write(buffer, 0, read);
                bytesDone[0] += read;
                if (listener != null) {
                    if (listener.isCancelled()) throw new IoUtils.OperationCanceledException();
                    listener.onProgress(file.getName(), index, total, bytesDone[0], totalBytes);
                }
            }
        } finally {
            IoUtils.closeQuietly(bis);
            IoUtils.closeQuietly(fis);
        }
        tos.closeEntry();
    }

    private static ArchiveResult extractTar(File tarFile, File destDir, ArchiveListener listener) throws IOException {
        FileInputStream fis = null;
        BufferedInputStream bis = null;
        TarInputStream tis = null;
        try {
            fis = new FileInputStream(tarFile);
            bis = new BufferedInputStream(fis);
            tis = new TarInputStream(bis);
            return extractTarStream(tis, destDir, tarFile.length(), listener);
        } finally {
            IoUtils.closeQuietly(tis);
            IoUtils.closeQuietly(bis);
            IoUtils.closeQuietly(fis);
        }
    }

    private static ArchiveResult extractTarGz(File tarGzFile, File destDir, ArchiveListener listener) throws IOException {
        FileInputStream fis = null;
        BufferedInputStream bis = null;
        GZIPInputStream gzis = null;
        TarInputStream tis = null;
        try {
            fis = new FileInputStream(tarGzFile);
            bis = new BufferedInputStream(fis);
            gzis = new GZIPInputStream(bis);
            tis = new TarInputStream(gzis);
            return extractTarStream(tis, destDir, tarGzFile.length(), listener);
        } finally {
            IoUtils.closeQuietly(tis);
            IoUtils.closeQuietly(gzis);
            IoUtils.closeQuietly(bis);
            IoUtils.closeQuietly(fis);
        }
    }

    private static ArchiveResult extractTarStream(TarInputStream tis, File destDir, long totalBytes, ArchiveListener listener) throws IOException {
        byte[] buffer = new byte[16 * 1024];
        long done = 0;
        int count = 0;
        TarHeader header;
        while ((header = tis.getNextEntry()) != null) {
            if (listener != null && listener.isCancelled()) throw new IoUtils.OperationCanceledException();
            String name = header.name;
            if (name == null || name.length() == 0) { tis.closeEntry(); continue; }
            if (!isSafeName(name)) { tis.closeEntry(); continue; }
            File outFile = safeOutFile(destDir, name);
            if (outFile == null) { tis.closeEntry(); continue; }

            if (header.isDirectory) {
                if (!outFile.exists()) outFile.mkdirs();
                tis.closeEntry();
                continue;
            }
            File parent = outFile.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            if (outFile.exists()) outFile = SafePath.makeUnique(outFile);

            FileOutputStream fos = null;
            BufferedOutputStream bos = null;
            try {
                fos = new FileOutputStream(outFile);
                bos = new BufferedOutputStream(fos);
                long remaining = header.size;
                while (remaining > 0) {
                    int toRead = (int) Math.min(buffer.length, remaining);
                    int read = tis.read(buffer, 0, toRead);
                    if (read <= 0) break;
                    bos.write(buffer, 0, read);
                    remaining -= read;
                    done += read;
                    if (listener != null) {
                        if (listener.isCancelled()) throw new IoUtils.OperationCanceledException();
                        listener.onProgress(outFile.getName(), count + 1, -1, done, totalBytes);
                    }
                }
                bos.flush();
            } finally {
                IoUtils.closeQuietly(bos);
                IoUtils.closeQuietly(fos);
            }
            if (header.modTime > 0) outFile.setLastModified(header.modTime * 1000L);
            tis.closeEntry();
            count++;
        }
        return ArchiveResult.ok(count);
    }

    // ---------------- helpers ----------------

    private static boolean isSafeName(String name) {
        if (name == null || name.length() == 0) return false;
        if (name.contains("..")) return false;
        if (name.startsWith("/")) return false;
        if (name.startsWith("\\")) return false;
        if (name.indexOf(':') >= 0) return false;
        return true;
    }

    private static File safeOutFile(File destDir, String name) throws IOException {
        File outFile = new File(destDir, name);
        String destCanonical = destDir.getCanonicalPath();
        String outCanonical = outFile.getCanonicalPath();
        if (!outCanonical.equals(destCanonical) && !outCanonical.startsWith(destCanonical + File.separator)) {
            return null;
        }
        return outFile;
    }

    public static String suggestedExtractFolderName(String archiveName) {
        if (archiveName == null) return "extracted";
        String lower = lower(archiveName);
        String base = archiveName;
        if (lower.endsWith(".tar.gz")) base = archiveName.substring(0, archiveName.length() - 7);
        else if (lower.endsWith(".tgz")) base = archiveName.substring(0, archiveName.length() - 4);
        else if (lower.endsWith(".tar")) base = archiveName.substring(0, archiveName.length() - 4);
        else if (lower.endsWith(".zip")) base = archiveName.substring(0, archiveName.length() - 4);
        else if (lower.endsWith(".gz")) base = archiveName.substring(0, archiveName.length() - 3);
        else if (lower.endsWith(".jar")) base = archiveName.substring(0, archiveName.length() - 4);
        else if (lower.endsWith(".apk")) base = archiveName.substring(0, archiveName.length() - 4);
        else if (lower.endsWith(".epub")) base = archiveName.substring(0, archiveName.length() - 5);
        else {
            int dot = archiveName.lastIndexOf('.');
            if (dot > 0) base = archiveName.substring(0, dot);
        }
        if (base.trim().length() == 0) base = "extracted";
        return base;
    }

    public static String suggestedArchiveName(List<File> sources, String format) {
        String base = "archive";
        if (sources != null && sources.size() == 1 && sources.get(0) != null) {
            String n = sources.get(0).getName();
            if (n != null && n.trim().length() > 0) base = n.trim();
        }
        String ext = ".zip";
        if ("tar".equals(format)) ext = ".tar";
        else if ("tar.gz".equals(format)) ext = ".tar.gz";
        else if ("gz".equals(format)) ext = ".gz";
        else ext = ".zip";
        return base + ext;
    }
}
