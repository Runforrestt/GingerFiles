package com.cleanexplorer.filemanager.core.fs;

import com.cleanexplorer.filemanager.util.IoUtils;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.security.MessageDigest;

public final class HashUtils {
    private HashUtils() {}

    public interface Cancelled {
        boolean isCancelled();
    }

    public static String digestHex(File file, String algorithm, Cancelled cancelled) throws Exception {
        MessageDigest md = MessageDigest.getInstance(algorithm);
        InputStream in = null;
        try {
            in = new BufferedInputStream(new FileInputStream(file), 16 * 1024);
            byte[] buf = new byte[16 * 1024];
            int n;
            while ((n = in.read(buf)) != -1) {
                if (cancelled != null && cancelled.isCancelled()) return null;
                if (n > 0) md.update(buf, 0, n);
            }
        } finally {
            IoUtils.closeQuietly(in);
        }
        byte[] out = md.digest();
        StringBuilder sb = new StringBuilder(out.length * 2);
        for (int i = 0; i < out.length; i++) {
            int v = out[i] & 0xff;
            if (v < 16) sb.append('0');
            sb.append(Integer.toHexString(v));
        }
        return sb.toString();
    }
}
