package com.cleanexplorer.filemanager.util;

import java.io.Closeable;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

public final class IoUtils {
    private IoUtils() {
    }

    public static void closeQuietly(Closeable closeable) {
        if (closeable != null) {
            try {
                closeable.close();
            } catch (Throwable ignored) {
                // Ignore close errors.
            }
        }
    }

    public static void closeQuietly(Process process) {
        if (process != null) {
            try {
                process.destroy();
            } catch (Throwable ignored) {

            }
        }
    }

    public static long copyStream(InputStream in, OutputStream out, byte[] buffer,
                                  ProgressListener listener, long totalBytes, long alreadyCopied)
            throws IOException {
        long copied = alreadyCopied;
        int read;
        while ((read = in.read(buffer)) != -1) {
            out.write(buffer, 0, read);
            copied += read;
            if (listener != null) {
                if (!listener.onBytes(copied, totalBytes)) {
                    throw new OperationCanceledException();
                }
            }
        }
        out.flush();
        return copied;
    }

    public static long copyStreamSafe(File source, File target, byte[] buffer,
                                      ProgressListener listener, long totalBytes, long alreadyCopied)
            throws IOException {
        FileInputStream in = null;
        FileOutputStream out = null;
        try {
            File parent = target.getParentFile();
            if (parent != null && !parent.exists()) {
                //noinspection ResultOfMethodCallIgnored
                parent.mkdirs();
            }
            in = new FileInputStream(source);
            out = new FileOutputStream(target);
            return copyStream(in, out, buffer, listener, totalBytes, alreadyCopied);
        } finally {
            closeQuietly(out);
            closeQuietly(in);
        }
    }

    public static boolean copyFile(File source, File target, ProgressListener listener,
                                   long totalBytes, long alreadyCopied, byte[] buffer) throws IOException {
        copyStreamSafe(source, target, buffer, listener, totalBytes, alreadyCopied);
        return true;
    }

    public interface ProgressListener {
        boolean onBytes(long copiedBytes, long totalBytes);
    }

    public static class OperationCanceledException extends IOException {
        public OperationCanceledException() {
            super("Operation canceled");
        }
    }
}
