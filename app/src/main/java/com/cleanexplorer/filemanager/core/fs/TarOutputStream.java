package com.cleanexplorer.filemanager.core.fs;

import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.OutputStream;

class TarOutputStream extends FilterOutputStream {
    private long bytesWrittenForEntry = 0;
    private long currentEntrySize = 0;
    private boolean entryOpen = false;

    public TarOutputStream(OutputStream out) {
        super(out);
    }

    public void putNextEntry(TarHeader header) throws IOException {
        if (entryOpen) {
            closeEntry();
        }
        byte[] block = new byte[512];
        writeAscii(block, 0, 100, header.name);
        writeOctal(block, 100, 8, header.mode);
        writeOctal(block, 108, 8, 0); // uid
        writeOctal(block, 116, 8, 0); // gid
        writeOctal(block, 124, 12, header.isDirectory ? 0 : header.size);
        writeOctal(block, 136, 12, header.modTime);
        // checksum field filled with spaces for calculation
        for (int i = 148; i < 156; i++) block[i] = (byte) ' ';
        block[156] = (byte) (header.isDirectory ? '5' : '0');
        writeAscii(block, 157, 100, ""); // linkname
        writeAscii(block, 257, 6, "ustar");
        block[263] = '0';
        block[264] = '0';
        writeAscii(block, 265, 32, ""); // uname
        writeAscii(block, 297, 32, ""); // gname
        // checksum
        long sum = 0;
        for (int i = 0; i < 512; i++) {
            sum += (block[i] & 0xFF);
        }
        writeOctal(block, 148, 6, sum);
        block[154] = 0;
        block[155] = (byte) ' ';

        out.write(block);
        currentEntrySize = header.isDirectory ? 0 : header.size;
        bytesWrittenForEntry = 0;
        entryOpen = true;
    }

    @Override
    public void write(int b) throws IOException {
        write(new byte[] { (byte) b }, 0, 1);
    }

    @Override
    public void write(byte[] b, int off, int len) throws IOException {
        if (!entryOpen) throw new IOException("No current tar entry");
        if (bytesWrittenForEntry + len > currentEntrySize) {
            throw new IOException("Tar entry overflow");
        }
        out.write(b, off, len);
        bytesWrittenForEntry += len;
    }

    public void closeEntry() throws IOException {
        if (!entryOpen) return;
        long pad = pad512(bytesWrittenForEntry);
        for (long i = 0; i < pad; i++) {
            out.write(0);
        }
        entryOpen = false;
        bytesWrittenForEntry = 0;
        currentEntrySize = 0;
    }

    public void finish() throws IOException {
        if (entryOpen) closeEntry();
        // two 512-byte zero blocks
        byte[] zeros = new byte[512];
        out.write(zeros);
        out.write(zeros);
        out.flush();
    }

    private static long pad512(long size) {
        long rem = size % 512;
        return rem == 0 ? 0 : (512 - rem);
    }

    private static void writeAscii(byte[] buf, int offset, int len, String value) {
        int i = 0;
        if (value != null) {
            byte[] bytes;
            try {
                bytes = value.getBytes("UTF-8");
            } catch (Exception e) {
                bytes = value.getBytes();
            }
            while (i < bytes.length && i < len) {
                buf[offset + i] = bytes[i];
                i++;
            }
        }
        while (i < len) {
            buf[offset + i] = 0;
            i++;
        }
    }

    private static void writeOctal(byte[] buf, int offset, int len, long value) {
        String s = Long.toOctalString(value);
        int total = len - 1; // leave null/space
        StringBuilder sb = new StringBuilder();
        for (int i = s.length(); i < total; i++) sb.append('0');
        sb.append(s);
        byte[] bytes = sb.toString().getBytes();
        int count = Math.min(bytes.length, total);
        for (int i = 0; i < count; i++) {
            buf[offset + i] = bytes[i];
        }
        buf[offset + len - 1] = 0;
    }
}
