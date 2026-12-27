package com.cleanexplorer.filemanager.core.fs;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;

class TarInputStream extends FilterInputStream {
    private TarHeader current;
    private long entryRemaining = 0;
    private boolean entryClosed = true;

    public TarInputStream(InputStream in) {
        super(in);
    }

    public TarHeader getNextEntry() throws IOException {
        if (!entryClosed) {
            closeEntry();
        }
        byte[] header = readBlock();
        if (header == null) return null;
        if (isZeroBlock(header)) {
            // consume second zero block if present; ignore errors/end
            byte[] next = readBlock();

            return null;
        }
        TarHeader h = parseHeader(header);
        if (h == null || h.name == null || h.name.length() == 0) return null;
        current = h;
        entryRemaining = h.isDirectory ? 0 : h.size;
        entryClosed = false;
        return h;
    }

    @Override
    public int read(byte[] b, int off, int len) throws IOException {
        if (entryClosed || current == null) return -1;
        if (current.isDirectory || entryRemaining <= 0) return -1;
        int toRead = (int) Math.min(len, entryRemaining);
        int r = in.read(b, off, toRead);
        if (r <= 0) return -1;
        entryRemaining -= r;
        return r;
    }

    public void closeEntry() throws IOException {
        if (entryClosed) return;
        // skip remaining data + padding
        while (entryRemaining > 0) {
            long skip = Math.min(entryRemaining, 8192);
            long skipped = skipFully(skip);
            if (skipped <= 0) break;
            entryRemaining -= skipped;
        }
        long pad = pad512(current == null ? 0 : current.size);
        if (!current.isDirectory) {
            skipFully(pad);
        }
        entryClosed = true;
    }

    private long skipFully(long n) throws IOException {
        long left = n;
        byte[] tmp = new byte[512];
        while (left > 0) {
            int toRead = (int) Math.min(tmp.length, left);
            int r = in.read(tmp, 0, toRead);
            if (r <= 0) return n - left;
            left -= r;
        }
        return n;
    }

    private byte[] readBlock() throws IOException {
        byte[] block = new byte[512];
        int offset = 0;
        while (offset < 512) {
            int r = in.read(block, offset, 512 - offset);
            if (r <= 0) {
                if (offset == 0) return null;
                return null;
            }
            offset += r;
        }
        return block;
    }

    private static boolean isZeroBlock(byte[] block) {
        for (int i = 0; i < block.length; i++) {
            if (block[i] != 0) return false;
        }
        return true;
    }

    private static TarHeader parseHeader(byte[] block) {
        TarHeader h = new TarHeader();
        h.name = readString(block, 0, 100);
        String prefix = readString(block, 345, 155);
        if (prefix.length() > 0) {
            if (h.name.length() > 0) h.name = prefix + "/" + h.name;
            else h.name = prefix;
        }
        h.size = readOctal(block, 124, 12);
        h.modTime = readOctal(block, 136, 12);
        h.mode = (int) readOctal(block, 100, 8);
        char type = (char) (block[156] & 0xFF);
        if (type == '5' || h.name.endsWith("/")) {
            h.isDirectory = true;
            if (h.name.endsWith("/")) h.name = h.name.substring(0, h.name.length() - 1);
        } else if (type == 0 || type == '0' || type == '\0') {
            h.isDirectory = false;
        } else if (type == 'x' || type == 'g') {

            h.isDirectory = false;
        } else {
            // Other types (symlink etc) - treat as unsupported file entry; skip by size.
            h.isDirectory = false;
        }
        return h;
    }

    private static String readString(byte[] buf, int off, int len) {
        int end = off;
        int max = off + len;
        while (end < max && buf[end] != 0) end++;
        if (end == off) return "";
        try {
            return new String(buf, off, end - off, "UTF-8");
        } catch (Exception e) {
            return new String(buf, off, end - off);
        }
    }

    private static long readOctal(byte[] buf, int off, int len) {
        int i = off;
        int max = off + len;
        while (i < max && (buf[i] == 0 || buf[i] == ' ')) i++;
        int end = i;
        while (end < max && buf[end] >= '0' && buf[end] <= '7') end++;
        if (end <= i) return 0;
        long value = 0;
        for (int j = i; j < end; j++) {
            value = (value << 3) + (buf[j] - '0');
        }
        return value;
    }

    private static long pad512(long size) {
        long rem = size % 512;
        return rem == 0 ? 0 : (512 - rem);
    }
}
