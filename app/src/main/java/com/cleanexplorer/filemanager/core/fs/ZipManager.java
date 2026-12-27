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
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

public class ZipManager {

    public interface ZipListener {
        void onProgress(String currentName, int index, int total, long bytesDone, long totalBytes);
        boolean isCancelled();
    }

    public static FileOperator.OperationResult compress(List<File> sources, File zipFile, ZipListener listener) {
        if (sources == null || sources.size() == 0) {
            return FileOperator.OperationResult.fail("No files selected");
        }
        if (zipFile == null) {
            return FileOperator.OperationResult.fail("Invalid target");
        }

        long totalBytes = 0;
        for (int i = 0; i < sources.size(); i++) {
            totalBytes += FileOperator.getTotalSize(sources.get(i));
        }

        FileOutputStream fos = null;
        BufferedOutputStream bos = null;
        ZipOutputStream zos = null;
        byte[] buffer = new byte[16 * 1024];
        long bytesDone = 0;
        int index = 0;
        try {
            File parent = zipFile.getParentFile();
            if (parent != null && !parent.exists()) {
                //noinspection ResultOfMethodCallIgnored
                parent.mkdirs();
            }
            fos = new FileOutputStream(zipFile);
            bos = new BufferedOutputStream(fos);
            zos = new ZipOutputStream(bos);

            for (int i = 0; i < sources.size(); i++) {
                File src = sources.get(i);
                if (listener != null && listener.isCancelled()) {
                    throw new IoUtils.OperationCanceledException();
                }
                bytesDone = addToZip(src, src.getName(), zos, buffer, bytesDone, totalBytes, listener, index, sources.size());
                index++;
            }
            zos.flush();
            bos.flush();
            fos.flush();
            return FileOperator.OperationResult.ok(index);
        } catch (IoUtils.OperationCanceledException e) {
            IoUtils.closeQuietly(zos);
            IoUtils.closeQuietly(bos);
            IoUtils.closeQuietly(fos);
            // delete partial zip
            //noinspection ResultOfMethodCallIgnored
            zipFile.delete();
            return FileOperator.OperationResult.cancelled(index);
        } catch (Exception e) {
            IoUtils.closeQuietly(zos);
            IoUtils.closeQuietly(bos);
            IoUtils.closeQuietly(fos);
            //noinspection ResultOfMethodCallIgnored
            zipFile.delete();
            return FileOperator.OperationResult.fail(String.valueOf(e.getMessage()));
        } finally {
            IoUtils.closeQuietly(zos);
            IoUtils.closeQuietly(bos);
            IoUtils.closeQuietly(fos);
        }
    }

    private static long addToZip(File file, String entryName, ZipOutputStream zos, byte[] buffer,
                                 long bytesDone, long totalBytes, ZipListener listener,
                                 int index, int total) throws IOException {
        if (file == null) return bytesDone;
        if (listener != null) {
            if (listener.isCancelled()) throw new IoUtils.OperationCanceledException();
            listener.onProgress(file.getName(), index + 1, total, bytesDone, totalBytes);
        }
        if (file.isDirectory()) {
            String dirEntry = entryName.endsWith("/") ? entryName : (entryName + "/");
            zos.putNextEntry(new ZipEntry(dirEntry));
            zos.closeEntry();
            File[] children = file.listFiles();
            if (children != null) {
                for (int i = 0; i < children.length; i++) {
                    File child = children[i];
                    bytesDone = addToZip(child, dirEntry + child.getName(), zos, buffer,
                            bytesDone, totalBytes, listener, index, total);
                }
            }
            return bytesDone;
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
                bytesDone += read;
                if (listener != null) {
                    if (listener.isCancelled()) throw new IoUtils.OperationCanceledException();
                    listener.onProgress(file.getName(), index + 1, total, bytesDone, totalBytes);
                }
            }
            zos.closeEntry();
            return bytesDone;
        } finally {
            IoUtils.closeQuietly(bis);
            IoUtils.closeQuietly(fis);
        }
    }

    public static FileOperator.OperationResult extract(File zipFile, File destDir, ZipListener listener) {
        if (zipFile == null || !zipFile.exists() || !zipFile.isFile()) {
            return FileOperator.OperationResult.fail("Invalid ZIP file");
        }
        if (destDir == null) {
            return FileOperator.OperationResult.fail("Invalid destination");
        }
        if (!destDir.exists() && !destDir.mkdirs()) {
            return FileOperator.OperationResult.fail("Cannot create destination");
        }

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
                if (listener != null && listener.isCancelled()) {
                    throw new IoUtils.OperationCanceledException();
                }
                String name = entry.getName();
                if (name == null) {
                    zis.closeEntry();
                    continue;
                }
                // Security: block path traversal.
                if (name.contains("..") || name.startsWith("/") || name.startsWith("\\")) {
                    zis.closeEntry();
                    continue;
                }
                File outFile = new File(destDir, name);
                String destCanonical = destDir.getCanonicalPath();
                String outCanonical = outFile.getCanonicalPath();
                if (!outCanonical.equals(destCanonical) && !outCanonical.startsWith(destCanonical + File.separator)) {
                    zis.closeEntry();
                    continue;
                }

                if (entry.isDirectory()) {
                    if (!outFile.exists()) {
                        //noinspection ResultOfMethodCallIgnored
                        outFile.mkdirs();
                    }
                    zis.closeEntry();
                    continue;
                }

                File parent = outFile.getParentFile();
                if (parent != null && !parent.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    parent.mkdirs();
                }

                // Avoid overwriting by making unique.
                if (outFile.exists()) {
                    outFile = SafePath.makeUnique(outFile);
                }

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
                if (time > 0) {
                    //noinspection ResultOfMethodCallIgnored
                    outFile.setLastModified(time);
                }
                zis.closeEntry();
                count++;
            }
            return FileOperator.OperationResult.ok(count);
        } catch (IoUtils.OperationCanceledException e) {
            return FileOperator.OperationResult.cancelled(count);
        } catch (Exception e) {
            return FileOperator.OperationResult.fail(String.valueOf(e.getMessage()));
        } finally {
            IoUtils.closeQuietly(zis);
            IoUtils.closeQuietly(bis);
            IoUtils.closeQuietly(fis);
        }
    }

    public static String zipNameFor(List<File> sources) {
        if (sources == null || sources.size() == 0) return "archive.zip";
        if (sources.size() == 1) {
            String name = sources.get(0).getName();
            if (name == null || name.length() == 0) return "archive.zip";
            return name + ".zip";
        }
        return "archive.zip";
    }
}
