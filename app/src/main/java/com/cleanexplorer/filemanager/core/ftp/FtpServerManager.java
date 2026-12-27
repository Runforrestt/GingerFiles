package com.cleanexplorer.filemanager.core.ftp;

import android.content.Context;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;

import com.cleanexplorer.filemanager.util.IoUtils;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;

/** Minimal FTP server for local/LAN use. API 10 compatible. Anonymous by default. Single client at a time. */
public final class FtpServerManager {

    private static volatile boolean running = false;
    private static ServerSocket serverSocket;
    private static Thread serverThread;
    private static File rootDir = new File("/");
    private static int port = 2121;
    private static String lastError = null;
    private static String username = "ftp";
    private static String password = "";
    private static boolean anonymous = true;
    private static volatile Socket currentClientSocket = null;
    private static volatile String cachedLanIp = null;
    private static volatile File logFile = null;

    private FtpServerManager() {}

    public static synchronized boolean isRunning() {
        return running;
    }

    public static synchronized String getLastError() {
        return lastError;
    }


    public static synchronized boolean startStatic(Context context, File root, int p) {
        return startStatic(context, root, p, "ftp", "", true);
    }

    public static synchronized boolean startStatic(Context context, File root, int p, String user, String pass, boolean anon) {
        if (running) return true;
        rootDir = (root != null) ? root : new File("/");
        port = p;
        username = (user == null || user.trim().length() == 0) ? "ftp" : user.trim();
        password = pass == null ? "" : pass;
        anonymous = anon;
        lastError = null;
        logDisabled = false;
        logFile = resolveLogFile(context);
        log("=== GingerFiles FTP start ===");
        log("root=" + rootDir + " port=" + port + " anon=" + anonymous);
        cachedLanIp = detectLocalIpv4(context);
        log("lanIp=" + cachedLanIp);
        log("logFile=" + (logFile != null ? logFile.getAbsolutePath() : "(null)"));
        try {
            serverSocket = new ServerSocket();
            serverSocket.setReuseAddress(true);
            serverSocket.bind(new InetSocketAddress(port));
        } catch (Throwable e) {
            running = false;
            lastError = e.getMessage();
            log("bind error: " + e);
            try { if (serverSocket != null) serverSocket.close(); } catch (Throwable ignored) {}
            serverSocket = null;
            return false;
        }
        running = true;
        serverThread = new Thread(new Runnable() {
            @Override
            public void run() {
                acceptLoop();
            }
        }, "cleanexplorer-ftp");
        try { serverThread.setDaemon(true); } catch (Throwable ignored) {}
        try { serverThread.start(); } catch (Throwable e) {
            running = false;
            lastError = e.getMessage();
            log("thread start error: " + e);
            try { if (serverSocket != null) serverSocket.close(); } catch (Throwable ignored) {}
            serverSocket = null;
            return false;
        }
        return true;
    }

    public static synchronized void stopStatic() {
        stopStatic(null);
    }

    public static synchronized void stopStatic(Context context) {
        running = false;
        try { if (serverSocket != null) serverSocket.close(); } catch (Throwable ignored) {}
        serverSocket = null;
        Socket cc = currentClientSocket;
        if (cc != null) {
            try { cc.close(); } catch (Throwable ignored) {}
        }
        currentClientSocket = null;
    }

    public static String getAddressString(Context context, int p) {
        String ip = detectLocalIpv4(context);
        if (ip == null || ip.length() == 0) ip = "127.0.0.1";
        return "ftp://" + ip + ":" + p;
    }

    private static String detectLocalIpv4(Context context) {
        // 1) Wi-Fi manager (may require ACCESS_WIFI_STATE; best effort)
        try {
            WifiManager wm = (WifiManager) context.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            if (wm != null) {
                WifiInfo info = wm.getConnectionInfo();
                if (info != null) {
                    int ip = info.getIpAddress();
                    if (ip != 0) {
                        String s = (ip & 0xff) + "." + ((ip >> 8) & 0xff) + "." + ((ip >> 16) & 0xff) + "." + ((ip >> 24) & 0xff);
                        if (!"0.0.0.0".equals(s)) return s;
                    }
                }
            }
        } catch (Throwable ignored) { }

        // 2) Enumerate network interfaces (works on hotspot/ethernet too).
        try {
            java.util.Enumeration<java.net.NetworkInterface> nis = java.net.NetworkInterface.getNetworkInterfaces();
            if (nis != null) {
                String fallback = null;
                while (nis.hasMoreElements()) {
                    java.net.NetworkInterface ni = nis.nextElement();
                    if (ni == null) continue;
                    try {
                        if (!ni.isUp() || ni.isLoopback()) continue;
                    } catch (Throwable ignored) { }
                    java.util.Enumeration<java.net.InetAddress> addrs = ni.getInetAddresses();
                    if (addrs == null) continue;
                    while (addrs.hasMoreElements()) {
                        java.net.InetAddress a = addrs.nextElement();
                        if (a == null || a.isLoopbackAddress()) continue;
                        if (a instanceof java.net.Inet4Address) {
                            String host = a.getHostAddress();
                            if (host == null || host.length() == 0) continue;
                            if (host.startsWith("127.")) continue;
                            // Prefer 192.168/10./172.16-31
                            if (host.startsWith("192.168.") || host.startsWith("10.") || host.startsWith("172.")) {
                                return host;
                            }
                            if (fallback == null) fallback = host;
                        }
                    }
                }
                if (fallback != null) return fallback;
            }
        } catch (Throwable ignored) { }
        return null;
    }

    private static void acceptLoop() {
        try {
            while (running) {
                Socket s = null;
                try {
                    ServerSocket ss = serverSocket;
                    if (ss == null || ss.isClosed()) break;
                    s = ss.accept();
                } catch (Throwable t) {
                    if (!running) break;
                    try { Thread.sleep(300); } catch (Throwable ignored) {}
                    continue;
                }
                if (s == null) continue;
                if (!running) {
                    try { s.close(); } catch (Throwable ignored) {}
                    break;
                }
                // Single client: reject if busy.
                Socket busy = currentClientSocket;
                if (busy != null) {
                    boolean alive = true;
                    try { alive = !busy.isClosed(); } catch (Throwable ignored) { alive = true; }
                    if (!alive) {
                        currentClientSocket = null;
                        busy = null;
                    }
                }
                if (currentClientSocket != null) {
                    try { writeLineRaw(s.getOutputStream(), "421 Too many connections"); } catch (Throwable ignored) {}
                    try { s.close(); } catch (Throwable ignored) {}
                    continue;
                }
                currentClientSocket = s;
                try {
                    try { s.setSoTimeout(120000); } catch (Throwable ignored) {}
                    try { s.setTcpNoDelay(true); } catch (Throwable ignored) {}
                log("client connected");
                    handleClient(s, rootDir, username, password, anonymous);
                } catch (Throwable t) {
                    log("client handler throwable: " + t);
                } finally {
                    log("client disconnected");
                    if (currentClientSocket == s) currentClientSocket = null;
                    try { s.close(); } catch (Throwable ignored) {}
                }
            }
        } finally {
            log("acceptLoop exit");
            running = false;
        }
    }

    private static void handleClient(Socket socket, File root, String user, String pass, boolean anon) {
        InputStream in = null;
        OutputStream out = null;
        Socket dataSocket = null;
        ServerSocket passiveServer = null;
        File cwd = root;
        boolean authed = false;
        String pendingUser = null;
        String pendingRenameFrom = null;
        File canonRoot = root;
        try { canonRoot = root.getCanonicalFile(); } catch (Throwable t) { try { canonRoot = root.getAbsoluteFile(); } catch (Throwable ignored) { canonRoot = root; } }
        final File safeRoot = canonRoot;
        if (cwd == null) cwd = safeRoot;
        try {
            in = socket.getInputStream();
            out = socket.getOutputStream();
            reply(out, 220, "GingerFiles FTP ready");
            String line;
            while (running && (line = readLineAscii(in)) != null) {
                if (line.length() == 0) continue;
                String cmd;
                String arg = "";
                int sp = line.indexOf(' ');
                if (sp >= 0) {
                    cmd = asciiUpper(line.substring(0, sp).trim());
                    arg = line.substring(sp + 1).trim();
                } else {
                    cmd = asciiUpper(line.trim());
                }
                arg = trimQuotes(arg);
                log("cmd " + cmd + " " + safeArgForLog(cmd, arg));
                try {

                if ("USER".equals(cmd)) {
                    pendingUser = arg;
                    if (anon) {
                        authed = true;
                        reply(out, 230, "Login OK");
                    } else {
                        authed = false;
                        reply(out, 331, "Password required");
                    }
                } else if ("PASS".equals(cmd)) {
                    if (anon) {
                        authed = true;
                        reply(out, 230, "Login OK");
                    } else {
                        String u = pendingUser == null ? "" : pendingUser;
                        String p = arg == null ? "" : arg;
                        if (user.equals(u) && pass.equals(p)) {
                            authed = true;
                            reply(out, 230, "Login OK");
                        } else {
                            authed = false;
                            reply(out, 530, "Login incorrect");
                        }
                    }
                } else if (!authed && !"QUIT".equals(cmd) && !"NOOP".equals(cmd) && !"SYST".equals(cmd) && !"FEAT".equals(cmd) && !"OPTS".equals(cmd)) {
                    reply(out, 530, "Please login");
                } else if ("SYST".equals(cmd)) {
                    reply(out, 215, "UNIX Type: L8");
                } else if ("FEAT".equals(cmd)) {
                    writeLineRaw(out, "211-Features:");
                    writeLineRaw(out, " PASV");
                    writeLineRaw(out, " EPSV");
                    writeLineRaw(out, " SIZE");
                    writeLineRaw(out, "211 End");
                } else if ("PWD".equals(cmd) || "XPWD".equals(cmd)) {
                    reply(out, 257, "\"" + toVirtual(cwd, safeRoot) + "\"");
                } else if ("CWD".equals(cmd) || "XCWD".equals(cmd)) {
                    File target = resolvePath(arg, cwd, safeRoot);
                    if (target != null && target.exists() && target.isDirectory()) {
                        cwd = target;
                        reply(out, 250, "Directory changed to \"" + toVirtual(cwd, safeRoot) + "\"");
                    } else {
                        reply(out, 550, "Not found");
                    }
                } else if ("CDUP".equals(cmd) || "XCUP".equals(cmd)) {
                    File target = resolvePath("..", cwd, safeRoot);
                    if (target != null && target.exists() && target.isDirectory()) {
                        cwd = target;
                        reply(out, 250, "Directory changed to \"" + toVirtual(cwd, safeRoot) + "\"");
                    } else {
                        reply(out, 550, "Not found");
                    }
                } else if ("TYPE".equals(cmd)) {
                    reply(out, 200, "Type set");
                } else if ("PASV".equals(cmd)) {
                    try { if (dataSocket != null) dataSocket.close(); } catch (Throwable ignored) {}
                    dataSocket = null;
                    try { if (passiveServer != null) passiveServer.close(); } catch (Throwable ignored) {}
                    passiveServer = null;
                    passiveServer = new ServerSocket();
                    try { passiveServer.setReuseAddress(true); } catch (Throwable ignored) {}
                    passiveServer.bind(new java.net.InetSocketAddress(0));
                    try { passiveServer.setSoTimeout(30000); } catch (Throwable ignored) {}
                    int p = passiveServer.getLocalPort();
                    int p1 = (p >> 8) & 0xff;
                    int p2 = p & 0xff;
                    String ip = "127,0,0,1";
                    try {
                        String chosen = cachedLanIp;
                        if (chosen == null || chosen.length() == 0 || chosen.startsWith("127.") || "0.0.0.0".equals(chosen)) {
                            // Fallback: derive from control socket local address only when cache is missing.
                            try {
                                java.net.InetAddress addr = socket.getLocalAddress();
                                if (addr != null) {
                                    byte[] b = addr.getAddress();
                                    if (b != null && b.length == 4) {
                                        chosen = (b[0] & 0xff) + "." + (b[1] & 0xff) + "." + (b[2] & 0xff) + "." + (b[3] & 0xff);
                                    }
                                }
                            } catch (Throwable ignored2) { }
                        }
                        if (chosen != null && chosen.length() > 0) ip = ipv4ToPasv(chosen);
                    } catch (Throwable ignored) { }
                    log("pasv " + ip + "," + p1 + "," + p2);
                    reply(out, 227, "Entering Passive Mode (" + ip + "," + p1 + "," + p2 + ")");
                } else if ("EPSV".equals(cmd)) {
                    if (arg != null && ("ALL".equals(asciiUpper(arg)) || "all".equals(arg))) {
                        reply(out, 200, "EPSV ALL OK");
                    } else {
                        try { if (dataSocket != null) dataSocket.close(); } catch (Throwable ignored) {}
                        dataSocket = null;
                        try { if (passiveServer != null) passiveServer.close(); } catch (Throwable ignored) {}
                        passiveServer = null;
                        passiveServer = new ServerSocket();
                        try { passiveServer.setReuseAddress(true); } catch (Throwable ignored) {}
                        passiveServer.bind(new java.net.InetSocketAddress(0));
                        try { passiveServer.setSoTimeout(30000); } catch (Throwable ignored) {}
                        int p = passiveServer.getLocalPort();
                        log("epsv " + p);
                        reply(out, 229, "Entering Extended Passive Mode (|||" + p + "|)");
                    }
                } else if ("PORT".equals(cmd)) {
                    try { if (dataSocket != null) dataSocket.close(); } catch (Throwable ignored) {}
                    dataSocket = null;
                    try { if (passiveServer != null) passiveServer.close(); } catch (Throwable ignored) {}
                    passiveServer = null;
                    int[] nums = parsePortArgs(arg);
                    if (nums == null) {
                        reply(out, 501, "Bad PORT");
                    } else {
                        int dp = (nums[4] * 256) + nums[5];
                        Socket dsock = new Socket();
                        try {
                            byte[] addrBytes = new byte[] { (byte) nums[0], (byte) nums[1], (byte) nums[2], (byte) nums[3] };
                            java.net.InetAddress addr = java.net.InetAddress.getByAddress(addrBytes);
                            dsock.connect(new java.net.InetSocketAddress(addr, dp), 10000);
                        } catch (Throwable ce) {
                            try { dsock.close(); } catch (Throwable ignored) {}
                            throw ce;
                        }
                        try { dsock.setSoTimeout(120000); } catch (Throwable ignored) {}
                        dataSocket = dsock;
                        reply(out, 200, "PORT OK");
                    }
                } else if ("LIST".equals(cmd) || "NLST".equals(cmd)) {
                    boolean full = "LIST".equals(cmd);
                    String listArg = sanitizeListArg(arg);
                    File dir = (listArg == null || listArg.length() == 0) ? cwd : resolvePath(listArg, cwd, safeRoot);
                    if (dir == null || !dir.exists()) {
                        reply(out, 550, "Not found");
                    } else {
                        reply(out, 150, "Opening data");
                        Socket ds = null;
                        boolean ok = false;
                        int count = 0;
                        try {
                            ds = openDataSocket(dataSocket, passiveServer);
                            try { if (passiveServer != null) passiveServer.close(); } catch (Throwable ignored) {}
                            passiveServer = null;
                            if (ds == null) throw new IOException("No data connection");
                            OutputStream dout = ds.getOutputStream();
                            String[] names = null;
                            try {
                                if (dir.isDirectory()) names = dir.list();
                                else names = new String[] { dir.getName() };
                            } catch (Throwable ignored) { names = null; }
                            if (names != null) {
                                int max = names.length;
                                if (max > 200) max = 200;
                                for (int i = 0; i < max; i++) {
                                    try {
                                        String name = names[i];
                                        if (name == null) continue;
                                        name = name.trim();
                                        if (name.length() == 0) continue;
                                        if (name.indexOf('\r') >= 0 || name.indexOf('\n') >= 0) continue;
                                        if (name.length() > 255) name = name.substring(0, 255);
                                        if (full) {
                                            File f = null;
                                            try { f = new File(dir, name); } catch (Throwable ignored) { f = null; }
                                            boolean isDir = false;
                                            long len = 0L;
                                            try { isDir = (f != null) && f.isDirectory(); } catch (Throwable ignored) { isDir = false; }
                                            try { if (f != null && !isDir) len = f.length(); } catch (Throwable ignored) { len = 0L; }
                                            if (len < 0) len = 0L;
                                            String perms = isDir ? "drwxr-xr-x" : "-rw-r--r--";
                                            writeLineRaw(dout, perms + " 1 owner group " + padLeft12(len) + " Jan 01 00:00 " + name);
                                        } else {
                                            writeLineRaw(dout, name);
                                        }
                                        count++;
                                    } catch (Throwable entryErr) {
                                        // Skip problematic entry; keep listing.
                                    }
                                }
                            }
                            try { dout.flush(); } catch (Throwable ignored) {}
                            ok = true;
                        } catch (Throwable t) {
                            ok = false;
                            log("list err: " + t);
                        } finally {
                            try { if (ds != null) ds.close(); } catch (Throwable ignored) {}
                            if (ds == dataSocket) dataSocket = null;
                            try { if (passiveServer != null) passiveServer.close(); } catch (Throwable ignored) {}
                            passiveServer = null;
                        }
                        log("list done n=" + count + " ok=" + (ok ? "1" : "0"));
                        if (ok) reply(out, 226, "Transfer complete");
                        else reply(out, 426, "Transfer failed");
                    }
                } else if ("RETR".equals(cmd)) {
                    File f = resolvePath(arg, cwd, safeRoot);
                    if (f == null || !f.exists() || !f.isFile()) {
                        reply(out, 550, "Not found");
                    } else {
                        reply(out, 150, "Opening data");
                        Socket ds = null;
                        BufferedInputStream fin = null;
                        boolean ok = false;
                        try {
                            ds = openDataSocket(dataSocket, passiveServer);
                            passiveServer = null;
                            if (ds == null) throw new IOException("No data connection");
                            OutputStream dout = new BufferedOutputStream(ds.getOutputStream());
                            fin = new BufferedInputStream(new FileInputStream(f));
                            byte[] buf = new byte[4096];
                            int n;
                            while ((n = fin.read(buf)) != -1) {
                                if (n > 0) dout.write(buf, 0, n);
                            }
                            try { dout.flush(); } catch (Throwable ignored) {}
                            ok = true;
                        } catch (Throwable t) {
                            ok = false;
                            log("retr err: " + t);
                        } finally {
                            IoUtils.closeQuietly(fin);
                            try { if (ds != null) ds.close(); } catch (Throwable ignored) {}
                            if (ds == dataSocket) dataSocket = null;
                            try { if (passiveServer != null) passiveServer.close(); } catch (Throwable ignored) {}
                            passiveServer = null;
                        }
                        if (ok) reply(out, 226, "Done");
                        else reply(out, 426, "Transfer failed");
                    }
                } else if ("STOR".equals(cmd)) {
                    File f = resolvePath(arg, cwd, safeRoot);
                    if (f == null) {
                        reply(out, 550, "Bad path");
                    } else {
                        File parent = f.getParentFile();
                        if (parent != null && !parent.exists()) parent.mkdirs();
                        reply(out, 150, "Opening data");
                        Socket ds = null;
                        BufferedOutputStream fout = null;
                        boolean ok = false;
                        try {
                            ds = openDataSocket(dataSocket, passiveServer);
                            passiveServer = null;
                            if (ds == null) throw new IOException("No data connection");
                            InputStream din = new BufferedInputStream(ds.getInputStream());
                            fout = new BufferedOutputStream(new FileOutputStream(f, false));
                            byte[] buf = new byte[4096];
                            int n;
                            while ((n = din.read(buf)) != -1) {
                                if (n > 0) fout.write(buf, 0, n);
                            }
                            try { fout.flush(); } catch (Throwable ignored) {}
                            ok = true;
                        } catch (Throwable t) {
                            ok = false;
                            log("stor err: " + t);
                        } finally {
                            IoUtils.closeQuietly(fout);
                            try { if (ds != null) ds.close(); } catch (Throwable ignored) {}
                            if (ds == dataSocket) dataSocket = null;
                            try { if (passiveServer != null) passiveServer.close(); } catch (Throwable ignored) {}
                            passiveServer = null;
                        }
                        if (ok) reply(out, 226, "Done");
                        else reply(out, 426, "Transfer failed");
                    }
                } else if ("DELE".equals(cmd)) {
                    File f = resolvePath(arg, cwd, safeRoot);
                    if (f != null && f.exists() && deleteRecursive(f)) reply(out, 250, "Deleted");
                    else reply(out, 550, "Failed");
                } else if ("MKD".equals(cmd) || "XMKD".equals(cmd)) {
                    File f = resolvePath(arg, cwd, safeRoot);
                    if (f != null && (f.mkdirs() || f.isDirectory())) reply(out, 257, "Created");
                    else reply(out, 550, "Failed");
                } else if ("RMD".equals(cmd) || "XRMD".equals(cmd)) {
                    File f = resolvePath(arg, cwd, safeRoot);
                    if (f != null && f.exists() && f.isDirectory() && deleteRecursive(f)) reply(out, 250, "Removed");
                    else reply(out, 550, "Failed");
                } else if ("RNFR".equals(cmd)) {
                    pendingRenameFrom = arg;
                    reply(out, 350, "Ready for RNTO");
                } else if ("RNTO".equals(cmd)) {
                    if (pendingRenameFrom == null) {
                        reply(out, 503, "Bad sequence");
                    } else {
                        File from = resolvePath(pendingRenameFrom, cwd, safeRoot);
                        File to = resolvePath(arg, cwd, safeRoot);
                        pendingRenameFrom = null;
                        if (from != null && to != null && from.exists() && from.renameTo(to)) reply(out, 250, "Renamed");
                        else reply(out, 550, "Failed");
                    }
                } else if ("SIZE".equals(cmd)) {
                    File f = resolvePath(arg, cwd, safeRoot);
                    if (f != null && f.exists() && f.isFile()) reply(out, 213, String.valueOf(f.length()));
                    else reply(out, 550, "Not found");
                } else if ("MDTM".equals(cmd)) {
                    // Disabled on old Dalvik devices: many clients request MDTM when changing dirs.
                    // Returning a safe "not supported" avoids touching risky date/FS code paths.
                    reply(out, 502, "Not implemented");
                } else if ("QUIT".equals(cmd)) {
                    reply(out, 221, "Bye");
                    break;
                } else if ("NOOP".equals(cmd)) {
                    reply(out, 200, "OK");
                } else if ("OPTS".equals(cmd)) {
                    reply(out, 200, "OK");
                } else if ("ALLO".equals(cmd)) {
                    reply(out, 200, "OK");
                } else if ("STRU".equals(cmd)) {
                    if (arg == null || arg.length() == 0 || "F".equals(arg) || "f".equals(arg)) reply(out, 200, "OK");
                    else reply(out, 504, "Only F supported");
                } else if ("MODE".equals(cmd)) {
                    if (arg == null || arg.length() == 0 || "S".equals(arg) || "s".equals(arg)) reply(out, 200, "OK");
                    else reply(out, 504, "Only S supported");
                } else if ("HELP".equals(cmd)) {
                    reply(out, 214, "GingerFiles FTP");
                } else if ("ABOR".equals(cmd)) {
                    try { if (dataSocket != null) dataSocket.close(); } catch (Throwable ignored) {}
                    dataSocket = null;
                    try { if (passiveServer != null) passiveServer.close(); } catch (Throwable ignored) {}
                    passiveServer = null;
                    reply(out, 226, "ABOR OK");
                } else if ("EPRT".equals(cmd)) {
                    reply(out, 502, "Use EPSV");
                } else {
                    reply(out, 502, "Not implemented");
                }
                } catch (Throwable cmdErr) {
                    log("cmd error " + cmd + ": " + cmdErr);
                    try { reply(out, 550, "Error"); } catch (Throwable ignored) {}
                }
            }
        } catch (Throwable t) {
            log("client session error: " + t);
        } finally {
            try { if (dataSocket != null) dataSocket.close(); } catch (Throwable ignored) {}
            try { if (passiveServer != null) passiveServer.close(); } catch (Throwable ignored) {}
            IoUtils.closeQuietly(out);
            IoUtils.closeQuietly(in);
            try { socket.close(); } catch (Throwable ignored) {}
        }
    }

    private static Socket openDataSocket(Socket dataSocket, ServerSocket passiveServer) throws IOException {
        if (dataSocket != null) return dataSocket;
        if (passiveServer != null) {
            Socket ds = passiveServer.accept();
            try { ds.setSoTimeout(120000); } catch (Throwable ignored) {}
            try { ds.setTcpNoDelay(true); } catch (Throwable ignored) {}
            return ds;
        }
        return null;
    }

    private static boolean deleteRecursive(File f) {
        if (f == null || !f.exists()) return true;
        if (f.isDirectory()) {
            File[] c = null;
            try { c = f.listFiles(); } catch (Throwable ignored) { c = null; }
            if (c != null) {
                for (int i = 0; i < c.length; i++) {
                    deleteRecursive(c[i]);
                }
            }
        }
        try { return f.delete() || !f.exists(); } catch (Throwable t) { return false; }
    }

    private static File resolvePath(String arg, File cwd, File root) {
        try {
            File baseRoot = (root != null) ? root : new File("/");
            if (arg == null || arg.trim().length() == 0) return (cwd != null ? cwd : baseRoot);
            String a = arg.trim();
            File f;
            if (a.startsWith("/")) {
                f = new File(baseRoot, a.substring(1));
            } else {
                f = new File(cwd != null ? cwd : baseRoot, a);
            }
            // Normalize without touching filesystem more than necessary.
            String abs = f.getAbsolutePath();
            f = normalizeFile(abs);
            String rp = baseRoot.getAbsolutePath();
            File normRoot = normalizeFile(rp);
            String rootPath = normRoot.getPath();
            String filePath = f.getPath();
            if (rootPath == null || rootPath.length() == 0) rootPath = "/";
            if (filePath == null || filePath.length() == 0) filePath = rootPath;
            if (filePath.equals(rootPath)) return normRoot;
            String prefix = rootPath.endsWith(File.separator) ? rootPath : (rootPath + File.separator);
            if (filePath.startsWith(prefix)) return f;
            if ("/".equals(rootPath) && filePath.startsWith("/")) return f;
            return normRoot;
        } catch (Throwable t) {
            return cwd != null ? cwd : (root != null ? root : new File("/"));
        }
    }

    private static String toVirtual(File f, File root) {
        try {
            File baseRoot = (root != null) ? root : new File("/");
            File cur = (f != null) ? f : baseRoot;
            String rp = normalizeFile(baseRoot.getAbsolutePath()).getPath();
            String fp = normalizeFile(cur.getAbsolutePath()).getPath();
            if (fp.equals(rp)) return "/";
            String prefix = rp.endsWith(File.separator) ? rp : (rp + File.separator);
            if (fp.startsWith(prefix)) {
                String rel = fp.substring(rp.length()).replace('\\', '/');
                if (!rel.startsWith("/")) rel = "/" + rel;
                return rel;
            }
            if ("/".equals(rp) && fp.startsWith("/")) return fp;
        } catch (Throwable ignored) {}
        return "/";
    }

    private static String trimQuotes(String s) {
        if (s == null) return "";
        String t = s.trim();
        if (t.length() >= 2) {
            char a = t.charAt(0);
            char b = t.charAt(t.length() - 1);
            if ((a == '"' && b == '"') || (a == '\'' && b == '\'')) {
                return t.substring(1, t.length() - 1);
            }
        }
        return t;
    }

    private static String sanitizeListArg(String arg) {
        if (arg == null) return "";
        String a = arg.trim();
        if (a.length() == 0) return "";
        // Some clients send "LIST -la" / "LIST -aL" / "LIST -al /path"
        while (a.startsWith("-")) {
            int sp = a.indexOf(' ');
            if (sp < 0) return ""; // only flags, no path
            a = a.substring(sp + 1).trim();
        }
        return a;
    }

    private static void reply(OutputStream out, int code, String msg) throws IOException {
        writeLineRaw(out, code + " " + msg);
    }

    private static String asciiUpper(String s) {
        if (s == null) return "";
        boolean changed = false;
        char[] a = s.toCharArray();
        for (int i = 0; i < a.length; i++) {
            char c = a[i];
            if (c >= 'a' && c <= 'z') {
                a[i] = (char) (c - 32);
                changed = true;
            }
        }
        return changed ? new String(a) : s;
    }

    private static void writeLineRaw(OutputStream os, String line) throws IOException {
        if (os == null) return;
        if (line == null) line = "";
        // Normalize name chars that would break FTP listing lines (CR/LF).
        String safe = line;
        int n = safe.length();
        // Byte-safe write; avoid String.getBytes() charset/ICU path on old Dalvik.
        // Max line length guard.
        if (n > 512) n = 512;
        byte[] b = new byte[n + 2];
        for (int i = 0; i < n; i++) {
            char c = safe.charAt(i);
            if (c == '\r' || c == '\n' || c == 0) {
                b[i] = (byte) ' ';
            } else if (c >= 32 && c <= 126) {
                b[i] = (byte) c;
            } else {
                // Non-ASCII can break some clients/encodings; keep wire ASCII-safe.
                b[i] = (byte) '?';
            }
        }
        b[n] = 13;
        b[n + 1] = 10;
        os.write(b);
        os.flush();
    }

    private static String readLineAscii(InputStream is) throws IOException {
        if (is == null) return null;
        StringBuilder sb = new StringBuilder(64);
        int b;
        boolean got = false;
        while ((b = is.read()) != -1) {
            got = true;
            if (b == 10) break;
            if (b == 13) continue;
            if (sb.length() < 2048) sb.append((char) (b & 0xff));
        }
        if (!got) return null;
        return sb.toString();
    }

    private static int[] parsePortArgs(String arg) {
        if (arg == null) return null;
        int[] out = new int[6];
        int idx = 0;
        int val = 0;
        boolean hasDigit = false;
        for (int i = 0; i < arg.length(); i++) {
            char c = arg.charAt(i);
            if (c >= '0' && c <= '9') {
                val = (val * 10) + (c - '0');
                if (val > 255) return null;
                hasDigit = true;
            } else if (c == ',') {
                if (!hasDigit) return null;
                if (idx >= 6) return null;
                out[idx++] = val;
                val = 0;
                hasDigit = false;
            } else if (c == ' ' || c == '\t') {

            } else {
                return null;
            }
        }
        if (!hasDigit || idx != 5) return null;
        out[idx] = val;
        return out;
    }

    private static String padLeft12(long value) {
        String s = String.valueOf(value);
        int pad = 12 - s.length();
        if (pad <= 0) return s;
        StringBuilder sb = new StringBuilder(12);
        for (int i = 0; i < pad; i++) sb.append(' ');
        sb.append(s);
        return sb.toString();
    }

    private static String ipv4ToPasv(String dotted) {
        if (dotted == null) return "127,0,0,1";
        String s = dotted.trim();
        int a = 0; int b = 0; int c = 0; int d = 0;
        int part = 0;
        int val = 0;
        boolean has = false;
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch >= '0' && ch <= '9') {
                val = (val * 10) + (ch - '0');
                if (val > 255) return "127,0,0,1";
                has = true;
            } else if (ch == '.') {
                if (!has || part > 2) return "127,0,0,1";
                if (part == 0) a = val; else if (part == 1) b = val; else c = val;
                part++;
                val = 0;
                has = false;
            } else {
                return "127,0,0,1";
            }
        }
        if (!has || part != 3) return "127,0,0,1";
        d = val;
        return a + "," + b + "," + c + "," + d;
    }

    private static File normalizeFile(String path) {
        if (path == null || path.length() == 0) return new File("/");
        String p = path.replace('\\', '/');
        // Collapse multiple slashes
        while (p.indexOf("//") >= 0) p = p.replace("//", "/");
        java.util.ArrayList<String> parts = new java.util.ArrayList<String>();
        int start = 0;
        boolean abs = p.startsWith("/");
        for (int i = 0; i <= p.length(); i++) {
            if (i == p.length() || p.charAt(i) == '/') {
                if (i > start) {
                    String part = p.substring(start, i);
                    if (".".equals(part)) {
                        // skip
                    } else if ("..".equals(part)) {
                        if (parts.size() > 0 && !"..".equals(parts.get(parts.size() - 1))) {
                            parts.remove(parts.size() - 1);
                        } else if (!abs) {
                            parts.add(part);
                        }
                    } else {
                        parts.add(part);
                    }
                }
                start = i + 1;
            }
        }
        StringBuilder sb = new StringBuilder();
        if (abs) sb.append('/');
        for (int i = 0; i < parts.size(); i++) {
            if (i > 0) sb.append('/');
            sb.append(parts.get(i));
        }
        if (sb.length() == 0) sb.append(abs ? '/' : '.');
        return new File(sb.toString());
    }

    public static File getLogFile() {
        File f = logFile;
        if (f != null) return f;
        return new File("/sdcard/gingerfiles-ftp.log");
    }

    private static File resolveLogFile(Context context) {
        // Prefer /sdcard for easy user access on API 10 / Kindle.
        try {
            File sd = new File("/sdcard");
            if (sd.exists() && sd.isDirectory()) {
                return new File(sd, "gingerfiles-ftp.log");
            }
        } catch (Throwable ignored) { }
        return new File("/sdcard/gingerfiles-ftp.log");
    }

    private static volatile boolean logDisabled = false;

    private static void log(String msg) {
        try {
            if (logDisabled) return;
            File f = logFile;
            if (f == null) return;
            FileOutputStream fos = null;
            try {
                boolean append = true;
                try {
                    if (f.exists() && f.length() > 65536L) append = false; // cap ~64KB
                } catch (Throwable ignored) { append = true; }
                fos = new FileOutputStream(f, append);
                String line = String.valueOf(System.currentTimeMillis()) + " " + (msg == null ? "" : msg) + "\n";
                int n = line.length();
                if (n > 300) n = 300;
                byte[] b = new byte[n];
                for (int i = 0; i < n; i++) {
                    char c = line.charAt(i);
                    if (c == '\n' || c == '\r' || c == '\t') b[i] = (byte) c;
                    else if (c >= 32 && c <= 126) b[i] = (byte) c;
                    else b[i] = (byte) '?';
                }
                if (n > 0) b[n - 1] = (byte) '\n';
                fos.write(b, 0, n);
                try { fos.flush(); } catch (Throwable ignored) {}
            } catch (Throwable ignored) {
                // Disable file logging on failure to avoid repeated risky I/O.
                logDisabled = true;
            } finally {
                try { if (fos != null) fos.close(); } catch (Throwable ignored) {}
            }
        } catch (Throwable ignored) {
            logDisabled = true;
        }
    }

    private static String safeArgForLog(String cmd, String arg) {
        if (arg == null) return "";
        if ("PASS".equals(cmd)) return "***";
        if (arg.length() > 120) return arg.substring(0, 120) + "...";
        return arg;
    }
}
