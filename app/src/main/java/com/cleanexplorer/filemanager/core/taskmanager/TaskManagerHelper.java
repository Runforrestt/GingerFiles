package com.cleanexplorer.filemanager.core.taskmanager;

import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Debug;
import android.provider.Settings;
import android.util.Log;

import com.cleanexplorer.filemanager.core.fs.RootShell;
import com.cleanexplorer.filemanager.core.prefs.AppPreferences;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;

public final class TaskManagerHelper {

    private static final String TAG = "GingerTaskMgr";

    private TaskManagerHelper() {}

    public static class MemoryInfoSnapshot {
        public long totalRamKb;
        public long availRamKb;
        public long usedRamKb;
        public long lowMemoryThresholdKb;
        public boolean lowMemory;
        public int batteryPercent = -1;
        public boolean batteryCharging;
    }

    public static MemoryInfoSnapshot getMemorySnapshot(Context context) {
        MemoryInfoSnapshot snap = new MemoryInfoSnapshot();
        try {
            ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
            if (am == null) return snap;
            ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
            am.getMemoryInfo(mi);
            snap.availRamKb = mi.availMem / 1024L;
            snap.totalRamKb = readTotalMemFromProc();
            if (snap.totalRamKb <= 0) {
                try {
                    java.lang.reflect.Field f = ActivityManager.MemoryInfo.class.getField("totalMem");
                    Object v = f.get(mi);
                    if (v instanceof Long) snap.totalRamKb = ((Long) v).longValue() / 1024L;
                } catch (Throwable ignored) { }
            }
            if (snap.totalRamKb > 0 && snap.availRamKb >= 0) {
                snap.usedRamKb = Math.max(0, snap.totalRamKb - snap.availRamKb);
            }
            snap.lowMemoryThresholdKb = mi.threshold / 1024L;
            snap.lowMemory = mi.lowMemory;
        } catch (Throwable ignored) { }

        try {
            android.content.IntentFilter f = new android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED);
            android.content.Intent b = context.registerReceiver(null, f);
            if (b != null) {
                int level = b.getIntExtra("level", -1);
                int scale = b.getIntExtra("scale", -1);
                if (level >= 0 && scale > 0) {
                    snap.batteryPercent = (int) (level * 100 / scale);
                }
                int status = b.getIntExtra("status", -1);
                snap.batteryCharging = (status == 2 /*CHARGING*/ || status == 5 /*FULL*/);
            }
        } catch (Throwable ignored) { }
        return snap;
    }

    private static long readTotalMemFromProc() {
        BufferedReader br = null;
        try {
            br = new BufferedReader(new FileReader("/proc/meminfo"));
            String line;
            while ((line = br.readLine()) != null) {
                if (line.startsWith("MemTotal:")) {
                    String[] parts = line.trim().split("\\s+");
                    if (parts.length >= 2) return Long.parseLong(parts[1]);
                }
            }
        } catch (Throwable ignored) {
        } finally {
            try { if (br != null) br.close(); } catch (Throwable ignored) {}
        }
        return 0;
    }

    public static List<ProcessEntry> listRunningProcesses(Context context, boolean includeSystem) {
        ArrayList<ProcessEntry> out = new ArrayList<ProcessEntry>();
        HashSet<String> seen = new HashSet<String>();
        try {
            ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
            if (am == null) return out;
            PackageManager pm = context.getPackageManager();

            List<ActivityManager.RunningAppProcessInfo> procs = am.getRunningAppProcesses();
            if (procs == null) procs = new ArrayList<ActivityManager.RunningAppProcessInfo>();

            int[] pids = new int[procs.size()];
            for (int i = 0; i < procs.size(); i++) {
                ActivityManager.RunningAppProcessInfo p = procs.get(i);
                pids[i] = p != null ? p.pid : 0;
            }
            Debug.MemoryInfo[] memInfos = null;
            try { memInfos = am.getProcessMemoryInfo(pids); } catch (Throwable ignored) { }

            for (int i = 0; i < procs.size(); i++) {
                ActivityManager.RunningAppProcessInfo p = procs.get(i);
                if (p == null || p.pkgList == null || p.pkgList.length == 0) continue;
                String pkg = p.pkgList[0];
                if (pkg == null || pkg.length() == 0) continue;
                if (pkg.equals(context.getPackageName())) continue;
                if (!seen.add(pkg)) continue;
                if (p.pid <= 0 || !isPidAlive(p.pid)) continue;

                ApplicationInfo ai = null;
                CharSequence labelCs = null;
                Drawable icon = null;
                boolean system = false;
                try {
                    ai = pm.getApplicationInfo(pkg, 0);
                    if (ai != null) {
                        labelCs = pm.getApplicationLabel(ai);
                        icon = pm.getApplicationIcon(ai);
                        system = (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
                    }
                } catch (Throwable ignored) { }
                if (!includeSystem && system) continue;
                if (labelCs == null) labelCs = pkg;

                long pssKb = 0;
                if (memInfos != null && i < memInfos.length && memInfos[i] != null) {
                    try { pssKb = memInfos[i].getTotalPss(); } catch (Throwable ignored) { }
                }
                if (pssKb <= 0 && p.pid > 0) pssKb = readPssKb(am, p.pid);
                if (pssKb <= 0) continue; // proceso muerto/fantasma: evita entradas "0 B"
                out.add(new ProcessEntry(pkg, p.processName, String.valueOf(labelCs), icon, p.pid, pssKb, system, p.importance));
            }

            try {
                List<ActivityManager.RunningServiceInfo> services = am.getRunningServices(200);
                if (services != null) {
                    for (int i = 0; i < services.size(); i++) {
                        ActivityManager.RunningServiceInfo si = services.get(i);
                        if (si == null || si.service == null) continue;
                        String pkg = si.service.getPackageName();
                        if (pkg == null || pkg.length() == 0) continue;
                        if (pkg.equals(context.getPackageName())) continue;
                        if (!seen.add(pkg)) continue;
                        if (si.pid <= 0 || !isPidAlive(si.pid)) continue;

                        ApplicationInfo ai = null;
                        CharSequence labelCs = null;
                        Drawable icon = null;
                        boolean system = false;
                        try {
                            ai = pm.getApplicationInfo(pkg, 0);
                            if (ai != null) {
                                labelCs = pm.getApplicationLabel(ai);
                                icon = pm.getApplicationIcon(ai);
                                system = (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
                            }
                        } catch (Throwable ignored) { }
                        if (!includeSystem && system) continue;
                        if (labelCs == null) labelCs = pkg;

                        long pssKb = readPssKb(am, si.pid);
                        if (pssKb <= 0) continue; // proceso muerto/fantasma
                        out.add(new ProcessEntry(pkg, si.process, String.valueOf(labelCs), icon, si.pid, pssKb, system, 0));
                    }
                }
            } catch (Throwable t) {
                Log.w(TAG, "getRunningServices failed: " + t);
            }
        } catch (Throwable ignored) { }

        Collections.sort(out, new Comparator<ProcessEntry>() {
            @Override
            public int compare(ProcessEntry a, ProcessEntry b) {
                if (a.systemApp != b.systemApp) return a.systemApp ? 1 : -1;
                if (a.memoryKb > b.memoryKb) return -1;
                if (a.memoryKb < b.memoryKb) return 1;
                String la = a.label != null ? a.label : "";
                String lb = b.label != null ? b.label : "";
                return la.compareToIgnoreCase(lb);
            }
        });
        return out;
    }

    private static long readPssKb(ActivityManager am, int pid) {
        if (am == null || pid <= 0) return 0;
        try {
            Debug.MemoryInfo[] mi = am.getProcessMemoryInfo(new int[] { pid });
            if (mi != null && mi.length > 0 && mi[0] != null) return mi[0].getTotalPss();
        } catch (Throwable ignored) { }
        return 0;
    }

    private static boolean isPidAlive(int pid) {
        if (pid <= 1) return false;
        if (pid == android.os.Process.myPid()) return true;
        try {
            return new File("/proc/" + pid).exists();
        } catch (Throwable ignored) { }
        return false;
    }

    public static boolean killBackgroundProcess(Context context, String packageName) {
        if (packageName == null || packageName.length() == 0) return false;
        boolean issued = false;
        try {
            ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
            if (am != null) {
                try {
                    am.killBackgroundProcesses(packageName);
                    issued = true;
                    Log.i(TAG, "killBackgroundProcesses issued for " + packageName);
                } catch (Throwable t) {
                    Log.w(TAG, "killBackgroundProcesses failed: " + t);
                }
            }
            try {
                if (am != null) {
                    java.lang.reflect.Method m = ActivityManager.class.getMethod("restartPackage", new Class[] { String.class });
                    m.invoke(am, new Object[] { packageName });
                    issued = true;
                    Log.i(TAG, "restartPackage issued for " + packageName);
                }
            } catch (Throwable t) {
                Log.w(TAG, "restartPackage unavailable/failed: " + t);
            }
            try {
                if (isPackageRunning(am, packageName)) {
                    Log.w(TAG, "Package still running after background kill: " + packageName);
                }
            } catch (Throwable ignored) { }
            return issued;
        } catch (Throwable t) {
            Log.w(TAG, "killBackgroundProcess failed: " + t);
            return false;
        }
    }

    public static boolean isPackageRunning(ActivityManager am, String packageName) {
        if (am == null || packageName == null) return false;
        try {
            List<ActivityManager.RunningAppProcessInfo> procs = am.getRunningAppProcesses();
            if (procs != null) {
                for (int i = 0; i < procs.size(); i++) {
                    ActivityManager.RunningAppProcessInfo p = procs.get(i);
                    if (p == null || p.pkgList == null) continue;
                    for (int j = 0; j < p.pkgList.length; j++) {
                        if (packageName.equals(p.pkgList[j])) return true;
                    }
                }
            }
        } catch (Throwable ignored) { }
        try {
            List<ActivityManager.RunningServiceInfo> svcs = am.getRunningServices(200);
            if (svcs != null) {
                for (int i = 0; i < svcs.size(); i++) {
                    ActivityManager.RunningServiceInfo s = svcs.get(i);
                    if (s != null && s.service != null && packageName.equals(s.service.getPackageName())) return true;
                }
            }
        } catch (Throwable ignored) { }
        return false;
    }

    public static boolean openAppDetails(Context context, String packageName) {
        if (context == null || packageName == null) return false;
        boolean fromActivity = (context instanceof android.app.Activity);
        try {
            Intent it = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
            it.setData(Uri.parse("package:" + packageName));
            if (!fromActivity) it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(it);
            return true;
        } catch (Throwable ignored) { }
        try {
            Intent it = new Intent("android.settings.APPLICATION_DETAILS_SETTINGS");
            it.setData(Uri.parse("package:" + packageName));
            if (!fromActivity) it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(it);
            return true;
        } catch (Throwable ignored) { }
        try {
            Intent it = new Intent(Intent.ACTION_VIEW);
            it.setClassName("com.android.settings", "com.android.settings.InstalledAppDetails");
            it.putExtra("com.android.settings.ApplicationPkgName", packageName);
            it.putExtra("pkg", packageName);
            if (!fromActivity) it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(it);
            return true;
        } catch (Throwable ignored) { }
        try {
            Intent it = new Intent(Intent.ACTION_VIEW);
            it.setClassName("com.android.settings", "com.android.settings.applications.InstalledAppDetails");
            it.putExtra("com.android.settings.ApplicationPkgName", packageName);
            it.putExtra("pkg", packageName);
            it.putExtra("package", packageName);
            if (!fromActivity) it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(it);
            return true;
        } catch (Throwable ignored) { }
        try {
            Intent it = new Intent(Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS);
            if (!fromActivity) it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(it);
            return true;
        } catch (Throwable ignored) { }
        return false;
    }

    public static boolean forceStopPackage(Context context, String packageName) {
        return forceStopPackage(context, packageName, false);
    }

    /** Force-stop con root solo cuando el usuario lo pide explícitamente. */
    public static boolean forceStopPackage(Context context, String packageName, boolean allowProbe) {
        if (packageName == null || packageName.length() == 0) return false;
        try {
            if (packageName.equals(context.getPackageName())) return false;
            if (isProtectedPackage(packageName)) {
                Log.w(TAG, "Refusing to force-stop protected package: " + packageName);
                return false;
            }

            AppPreferences prefs = new AppPreferences(context);
            boolean rootEnabled = prefs.isRootModeEnabled();
            boolean rootAvailable = false;
            if (rootEnabled) {
                rootAvailable = RootShell.isRootAvailable();
                if (!rootAvailable) {
                    RootShell.resetAvailabilityCache();
                    rootAvailable = RootShell.isRootAvailable();
                }
            } else if (allowProbe) {
                RootShell.resetAvailabilityCache();
                rootAvailable = RootShell.isRootAvailable();
                if (rootAvailable) {
                    try { prefs.setRootModeEnabled(true); } catch (Throwable ignored) { }
                }
            }
            if (!rootAvailable) return false;

            boolean didSomething = false;
            boolean hasForceStop = false;
            try {
                RootShell.CommandResult help = RootShell.run("am 2>&1; echo __END__", 6000);
                String helpOut = help.stdout == null ? "" : help.stdout.toLowerCase(java.util.Locale.US);
                hasForceStop = helpOut.contains("force-stop");
            } catch (Throwable t) {
                Log.w(TAG, "am probe failed: " + t);
            }

            ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
            // Varias pasadas: servicios START_STICKY/alarms pueden reaparecer rápido.
            for (int pass = 0; pass < 5; pass++) {
                try {
                    if (hasForceStop) {
                        RootShell.CommandResult r = RootShell.run("am force-stop " + RootShell.escape(packageName) + " 2>&1; echo RC=$?", 8000);
                        String out = r.stdout == null ? "" : r.stdout.trim();
                        boolean ok = out.contains("RC=0") && !out.toLowerCase(java.util.Locale.US).contains("unknown command")
                                && !out.toLowerCase(java.util.Locale.US).contains("error");
                        if (ok) didSomething = true;
                    }
                } catch (Throwable ignored) { }
                try {
                    // killBackgroundProcesses a nivel sistema (no reinicia servicios inmediatamente como stop)
                    RootShell.CommandResult rkb = RootShell.run("am kill " + RootShell.escape(packageName) + " 2>&1; echo RC=$?", 8000);
                    String outkb = rkb.stdout == null ? "" : rkb.stdout.trim();
                    if (outkb.contains("RC=0")) didSomething = true;
                } catch (Throwable ignored) { }
                boolean passKilled = false;
                try {
                    if (am != null) {
                        try { am.killBackgroundProcesses(packageName); didSomething = true; } catch (Throwable ignored) { }
                        try {
                            java.lang.reflect.Method m = ActivityManager.class.getMethod("restartPackage", new Class[] { String.class });
                            m.invoke(am, new Object[] { packageName });
                            didSomething = true;
                        } catch (Throwable ignored) { }
                    }
                } catch (Throwable ignored) { }

                try {
                    int[] pids = findPidsForPackage(context, packageName);
                    if (pids != null && pids.length > 0) {
                        StringBuilder cmd = new StringBuilder();
                        for (int i = 0; i < pids.length; i++) {
                            int pid = pids[i];
                            if (pid <= 1 || pid == android.os.Process.myPid()) continue;
                            if (cmd.length() > 0) cmd.append("; ");
                            // SIGTERM y luego SIGKILL para procesos que ignoran señales blandas
                            cmd.append("kill -15 ").append(pid).append(" 2>/dev/null; kill -9 ").append(pid).append(" 2>/dev/null");
                        }
                        if (cmd.length() > 0) {
                            cmd.append("; echo DONE");
                            RootShell.CommandResult r2 = RootShell.run(cmd.toString(), 10000);
                            Log.i(TAG, "root kill pass " + pass + " pkg=" + packageName + " pids=" + pids.length + " out=" + (r2.stdout == null ? "" : r2.stdout.trim()));
                            didSomething = true;
                            passKilled = true;
                        }
                    } else {
                        Log.i(TAG, "No PIDs found for " + packageName + " pass " + pass);
                    }
                } catch (Throwable t) {
                    Log.w(TAG, "root pid-kill failed pass " + pass + ": " + t);
                }

                try { Thread.sleep(passKilled ? 800 : 400); } catch (Throwable ignored) { }
                try {
                    if (am == null) am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
                    if (!isPackageRunning(am, packageName)) {
                        // confirmación extra: que no queden PIDs vivos
                        int[] left = findPidsForPackage(context, packageName);
                        if (left == null || left.length == 0) {
                            Log.i(TAG, "Package stopped after pass " + pass + ": " + packageName);
                            return true;
                        }
                    }
                } catch (Throwable ignored) { }
            }

            try {
                if (am == null) am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
                if (am != null) {
                    try { am.killBackgroundProcesses(packageName); didSomething = true; } catch (Throwable ignored) { }
                }
            } catch (Throwable ignored) { }
            try { Thread.sleep(500); } catch (Throwable ignored) { }
            try {
                if (am == null) am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
                boolean running = isPackageRunning(am, packageName);
                Log.i(TAG, "After forceStop package=" + packageName + " didSomething=" + didSomething + " stillRunning=" + running);
                if (!running) return true;
            } catch (Throwable ignored) { }
            return didSomething;
        } catch (Throwable t) {
            Log.w(TAG, "forceStopPackage root failed: " + t);
        }
        return false;
    }

    private static int[] findPidsForPackage(Context context, String packageName) {
        HashSet<Integer> out = new HashSet<Integer>();

        try {
            ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
            if (am != null) {
                List<ActivityManager.RunningAppProcessInfo> procs = am.getRunningAppProcesses();
                if (procs != null) {
                    for (int i = 0; i < procs.size(); i++) {
                        ActivityManager.RunningAppProcessInfo p = procs.get(i);
                        if (p == null || p.pid <= 0) continue;
                        boolean pkgMatch = false;
                        if (p.pkgList != null) {
                            for (int j = 0; j < p.pkgList.length; j++) {
                                if (packageName.equals(p.pkgList[j])) { pkgMatch = true; break; }
                            }
                        }
                        if (!pkgMatch && p.processName != null) {
                            pkgMatch = matchesPackageProcess(packageName, p.processName);
                        }
                        if (pkgMatch) {
                            out.add(Integer.valueOf(p.pid));
                        }
                    }
                }
                List<ActivityManager.RunningServiceInfo> svcs = am.getRunningServices(300);
                if (svcs != null) {
                    for (int i = 0; i < svcs.size(); i++) {
                        ActivityManager.RunningServiceInfo s = svcs.get(i);
                        if (s == null || s.pid <= 0) continue;
                        boolean match = false;
                        if (s.service != null && packageName.equals(s.service.getPackageName())) match = true;
                        if (!match && s.process != null && matchesPackageProcess(packageName, s.process)) match = true;
                        if (match) out.add(Integer.valueOf(s.pid));
                    }
                }
            }
        } catch (Throwable ignored) { }
        // /proc scan (funciona sin root en la mayoría de ROMs; con root aún más fiable)
        try {
            File proc = new File("/proc");
            File[] kids = proc.listFiles();
            if (kids != null) {
                for (int i = 0; i < kids.length; i++) {
                    File d = kids[i];
                    if (d == null || !d.isDirectory()) continue;
                    int pid;
                    try { pid = Integer.parseInt(d.getName()); } catch (Throwable ignored) { continue; }
                    if (pid <= 1 || pid == android.os.Process.myPid()) continue;
                    String cmd = readProcCmdline(pid);
                    if (matchesPackageProcess(packageName, cmd)) {
                        out.add(Integer.valueOf(pid));
                    }
                }
            }
        } catch (Throwable ignored) { }
        // Fallback root: ps/toybox ps/toolbox ps para capturar procesos que /proc no expone claramente
        try {
            if (RootShell.isRootAvailable()) {
                collectPidsFromPs(packageName, out);
            }
        } catch (Throwable ignored) { }

        int[] arr = new int[out.size()];
        int n = 0;
        java.util.Iterator<Integer> it = out.iterator();
        while (it.hasNext()) {
            Integer v = it.next();
            if (v == null) continue;
            int pid = v.intValue();
            if (pid <= 1 || pid == android.os.Process.myPid()) continue;
            arr[n++] = pid;
        }
        if (n == arr.length) return arr;
        int[] trimmed = new int[n];
        for (int i = 0; i < n; i++) trimmed[i] = arr[i];
        return trimmed;
    }

    private static boolean matchesPackageProcess(String packageName, String cmd) {
        if (packageName == null || cmd == null) return false;
        String c = cmd.trim();
        if (c.length() == 0) return false;
        return c.equals(packageName) || c.startsWith(packageName + ":");
    }

    private static void collectPidsFromPs(String packageName, HashSet<Integer> out) {
        // Intentamos varios formatos (toolbox/toybox/busybox ps). Solo root; sin killall.
        String[] cmds = new String[] {
                "ps 2>/dev/null; echo __END__",
                "ps -A 2>/dev/null; echo __END__",
                "toolbox ps 2>/dev/null; echo __END__",
                "toybox ps -A 2>/dev/null; echo __END__"
        };
        for (int c = 0; c < cmds.length; c++) {
            try {
                RootShell.CommandResult r = RootShell.run(cmds[c], 6000);
                String text = r == null ? null : r.stdout;
                if (text == null || text.length() == 0) continue;
                parsePsForPackage(text, packageName, out);
            } catch (Throwable ignored) { }
        }
    }

    private static void parsePsForPackage(String psOutput, String packageName, HashSet<Integer> out) {
        if (psOutput == null || packageName == null) return;
        String[] lines = psOutput.split("\\n");
        int pidIdx = -1;
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            if (line == null) continue;
            line = line.trim();
            if (line.length() == 0 || "__END__".equals(line)) continue;
            String lower = line.toLowerCase(java.util.Locale.US);
            if (pidIdx < 0 && (lower.startsWith("user ") || lower.startsWith("uid ") || lower.contains(" pid "))) {
                String[] hdr = line.split("\\s+");
                for (int h = 0; h < hdr.length; h++) {
                    String col = hdr[h].toLowerCase(java.util.Locale.US);
                    if ("pid".equals(col)) { pidIdx = h; break; }
                }
                continue;
            }
            String[] parts = line.split("\\s+");
            if (parts.length < 2) continue;
            int pid = -1;
            if (pidIdx >= 0 && pidIdx < parts.length) {
                pid = parsePid(parts[pidIdx]);
            }
            if (pid <= 0 && parts.length > 1) pid = parsePid(parts[1]);
            if (pid <= 1) continue;

            boolean match = false;
            for (int p = 1; p < parts.length; p++) {
                if (matchesPackageProcess(packageName, parts[p])) { match = true; break; }
            }
            if (!match) continue;
            out.add(Integer.valueOf(pid));
        }
    }

    private static int parsePid(String s) {
        if (s == null) return -1;
        try {
            String t = s.trim();
            if (t.length() == 0) return -1;
            for (int i = 0; i < t.length(); i++) {
                char ch = t.charAt(i);
                if (ch < '0' || ch > '9') return -1;
            }
            return Integer.parseInt(t);
        } catch (Throwable ignored) {
            return -1;
        }
    }

    private static String readProcCmdline(int pid) {
        BufferedReader br = null;
        try {
            br = new BufferedReader(new FileReader("/proc/" + pid + "/cmdline"));
            String line = br.readLine();
            if (line == null) return null;
            int nul = line.indexOf('\0');
            if (nul >= 0) line = line.substring(0, nul);
            return line.trim();
        } catch (Throwable t) {
            return null;
        } finally {
            try { if (br != null) br.close(); } catch (Throwable ignored) { }
        }
    }

    private static boolean isProtectedPackage(String packageName) {
        if (packageName == null || packageName.length() == 0) return true;
        if ("android".equals(packageName) || "system".equals(packageName)) return true;
        if (packageName.startsWith("android")) return true;
        if (packageName.startsWith("com.android.")) return true;
        if (packageName.startsWith("com.google.android.")) return true;
        if (packageName.startsWith("com.amazon.")) return true;
        if (packageName.startsWith("com.lab126.")) return true;
        if (packageName.startsWith("com.nuance.")) return true;
        return false;
    }
}
