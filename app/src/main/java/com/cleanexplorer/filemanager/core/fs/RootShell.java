package com.cleanexplorer.filemanager.core.fs;

import com.cleanexplorer.filemanager.util.IoUtils;
import java.io.BufferedReader;
import java.io.DataOutputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Minimal root shell helper. Only used when the user explicitly enables root mode. All operations handle missing su gracefully. */
public final class RootShell {
    private static Boolean sAvailable = null;

    private RootShell() {
    }

    public static synchronized boolean isRootAvailable() {
        if (sAvailable != null) {
            return sAvailable.booleanValue();
        }
        sAvailable = Boolean.valueOf(probeSu());
        return sAvailable.booleanValue();
    }

    public static synchronized void resetAvailabilityCache() {
        sAvailable = null;
    }

    private static boolean probeSu() {
        Process p = null;
        DataOutputStream os = null;
        BufferedReader reader = null;
        try {
            p = Runtime.getRuntime().exec("su");
            os = new DataOutputStream(p.getOutputStream());
            reader = new BufferedReader(new InputStreamReader(p.getInputStream()));
            os.writeBytes("id\n");
            os.writeBytes("exit\n");
            os.flush();
            String line;
            boolean ok = false;
            while ((line = reader.readLine()) != null) {
                if (line.toLowerCase(Locale.US).contains("uid=0")) {
                    ok = true;
                    break;
                }
            }
            p.waitFor();
            return ok;
        } catch (Throwable t) {
            return false;
        } finally {
            IoUtils.closeQuietly(reader);
            IoUtils.closeQuietly(os);
            IoUtils.closeQuietly(p);
        }
    }

    public static CommandResult run(String command, int timeoutMs) {
        Process p = null;
        DataOutputStream os = null;
        BufferedReader outReader = null;
        BufferedReader errReader = null;
        try {
            p = Runtime.getRuntime().exec("su");
            os = new DataOutputStream(p.getOutputStream());
            outReader = new BufferedReader(new InputStreamReader(p.getInputStream()));
            errReader = new BufferedReader(new InputStreamReader(p.getErrorStream()));
            os.writeBytes(command + "\n");
            os.writeBytes("exit\n");
            os.flush();

            // Simple bounded wait.
            long deadline = System.currentTimeMillis() + Math.max(1000, timeoutMs);
            while (true) {
                try {
                    int code = exitValueIfDone(p);
                    // Drain remaining output.
                    String stdout = readAll(outReader);
                    String stderr = readAll(errReader);
                    if (code == Integer.MIN_VALUE) {
                        // Still running but we broke unexpectedly.
                        return new CommandResult(-1, stdout, stderr);
                    }
                    return new CommandResult(code, stdout, stderr);
                } catch (IllegalThreadStateException stillRunning) {
                    if (System.currentTimeMillis() > deadline) {
                        p.destroy();
                        return new CommandResult(-1, "", "Timeout");
                    }
                    try {
                        Thread.sleep(50);
                    } catch (InterruptedException ie) {
                        p.destroy();
                        return new CommandResult(-1, "", "Interrupted");
                    }
                }
            }
        } catch (Throwable t) {
            return new CommandResult(-1, "", String.valueOf(t.getMessage()));
        } finally {
            IoUtils.closeQuietly(outReader);
            IoUtils.closeQuietly(errReader);
            IoUtils.closeQuietly(os);
            IoUtils.closeQuietly(p);
        }
    }

    private static int exitValueIfDone(Process p) {
        // Throws IllegalThreadStateException if still running.
        return p.exitValue();
    }

    private static String readAll(BufferedReader reader) throws Exception {
        StringBuilder sb = new StringBuilder();
        char[] buf = new char[512];
        // Read whatever is currently available; callers use this after process exit/timeout.
        int guard = 0;
        while (reader.ready() && guard < 256) {
            int n = reader.read(buf);
            if (n <= 0) break;
            sb.append(buf, 0, n);
            if (sb.length() > 64 * 1024) break; // bound output
            guard++;
        }
        return sb.toString();
    }

    public static List<String> listNames(String dirPath) {
        ArrayList<String> names = new ArrayList<String>();
        CommandResult r = run("ls -1 " + escape(dirPath), 8000);
        if (r.exitCode != 0) {
            return names;
        }
        String[] lines = r.stdout.split("\\r?\\n");
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].trim();
            if (line.length() == 0) continue;
            names.add(line);
        }
        return names;
    }

    public static boolean mkdir(String path) {
        CommandResult r = run("mkdir -p " + escape(path), 8000);
        return r.exitCode == 0;
    }

    public static boolean deleteRecursive(String path) {
        CommandResult r = run("rm -r " + escape(path), 30000);
        return r.exitCode == 0;
    }

    public static boolean copy(String source, String target) {
        CommandResult r = run("cp -r " + escape(source) + " " + escape(target), 120000);
        return r.exitCode == 0;
    }

    public static boolean move(String source, String target) {
        CommandResult r = run("mv " + escape(source) + " " + escape(target), 120000);
        return r.exitCode == 0;
    }

    public static String escape(String path) {
        if (path == null) return "''";
        // Simple single-quote escaping for shell.
        return "'" + path.replace("'", "'\\''") + "'";
    }

    public static boolean canReadAsRoot(String path) {
        CommandResult r = run("ls " + escape(path) + " >/dev/null 2>&1; echo $?", 5000);
        return r.stdout != null && r.stdout.trim().endsWith("0");
    }

    public static FileInfo stat(String path) {
        // Best-effort stat via toybox/busybox/toolbox variants.
        CommandResult r = run("ls -ld " + escape(path), 5000);
        return new FileInfo(path, r.stdout);
    }

    public static class CommandResult {
        public final int exitCode;
        public final String stdout;
        public final String stderr;

        public CommandResult(int exitCode, String stdout, String stderr) {
            this.exitCode = exitCode;
            this.stdout = stdout == null ? "" : stdout;
            this.stderr = stderr == null ? "" : stderr;
        }
    }

    public static class FileInfo {
        public final String path;
        public final String lsLine;
        public FileInfo(String path, String lsLine) {
            this.path = path;
            this.lsLine = lsLine;
        }
    }
}
