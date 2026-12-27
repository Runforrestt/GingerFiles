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
        public float cpuPercentTotal; // 0..100 best effort, -1 if unknown
        public int batteryPercent; // 0..100, -1 if unknown
        public boolean batteryCharging;
    }

    public static MemoryInfoSnapshot getMemorySnapshot(Context context) {
        MemoryInfoSnapshot snap = new MemoryInfoSnapshot();
        snap.cpuPercentTotal = -1f;
        snap.batteryPercent = -1;
        snap.batteryCharging = false;
        try {
            ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
            if (am == null) return snap;
            ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
            am.getMemoryInfo(mi);
            snap.availRamKb = mi.availMem / 1024L;
            snap.totalRamKb = readTotalMemFromProc();
            if (snap.totalRamKb <= 0) {
                // API 16+ field; access via reflection to avoid NoSuchFieldError on API 10.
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

        // CPU total (best effort): sample /proc/stat over short interval.
        try {
            long[] a = readCpuStat();
            if (a != null) {
                try { Thread.sleep(180); } catch (Throwable ignored) { }
                long[] b = readCpuStat();
                if (b != null) {
                    long totalA = a[0] + a[1] + a[2] + a[3] + a[4] + a[5] + a[6];
                    long totalB = b[0] + b[1] + b[2] + b[3] + b[4] + b[5] + b[6];
                    long idleA = a[3] + a[4];
                    long idleB = b[3] + b[4];
                    long dt = totalB - totalA;
                    long di = idleB - idleA;
                    if (dt > 0 && di >= 0 && di <= dt) {
                        snap.cpuPercentTotal = (float) ((dt - di) * 100.0d / (double) dt);
                    }
                }
            }
        } catch (Throwable ignored) { snap.cpuPercentTotal = -1f; }

        // Battery (best effort, no sticky receiver registration here).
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
                    if (parts.length >= 2) {
                        return Long.parseLong(parts[1]); // kB
                    }
                }
            }
        } catch (Throwable ignored) {
        } finally {
            try { if (br != null) br.close(); } catch (Throwable ignored) {}
        }
        return 0;
    }

    private static long[] readCpuStat() {
        BufferedReader br = null;
        try {
            br = new BufferedReader(new FileReader("/proc/stat"));
            String line = br.readLine();
            if (line == null) return null;
            if (!line.startsWith("cpu ")) return null;
            String[] p = line.trim().split("\\s+");
            if (p.length < 8) return null;
            long[] v = new long[7];
            for (int i = 0; i < 7; i++) {
                try { v[i] = Long.parseLong(p[i + 1]); } catch (Throwable t) { v[i] = 0; }
            }
            return v;
        } catch (Throwable t) {
            return null;
        } finally {
            try { if (br != null) br.close(); } catch (Throwable ignored) { }
        }
    }

    private static long readProcCpuTicks(int pid) {
        BufferedReader br = null;
        try {
            br = new BufferedReader(new FileReader("/proc/" + pid + "/stat"));
            String line = br.readLine();
            if (line == null) return -1L;
            int rp = line.lastIndexOf(')');
            if (rp < 0 || rp + 2 >= line.length()) return -1L;
            String rest = line.substring(rp + 2).trim();
            String[] parts = rest.split("\\s+");

            if (parts.length <= 13) return -1L;
            long utime = Long.parseLong(parts[11]);
            long stime = Long.parseLong(parts[12]);
            return utime + stime;
        } catch (Throwable t) {
            return -1L;
        } finally {
            try { if (br != null) br.close(); } catch (Throwable ignored) { }
        }
    }

    public static List<ProcessEntry> listRunningProcesses(Context context, boolean includeSystem) {
        ArrayList<ProcessEntry> out = new ArrayList<ProcessEntry>();
        HashSet<String> seen = new HashSet<String>();
        try {
            ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
            if (am == null) return out;
            PackageManager pm = context.getPackageManager();

            List<ActivityManager.RunningAppProcessInfo> procs = am.getRunningAppProcesses();
            if (procs == null) return out;

            // Collect PIDs for memory info
            int[] pids = new int[procs.size()];
            for (int i = 0; i < procs.size(); i++) {
                ActivityManager.RunningAppProcessInfo p = procs.get(i);
                pids[i] = p != null ? p.pid : 0;
            }
            Debug.MemoryInfo[] memInfos = null;
            try {
                memInfos = am.getProcessMemoryInfo(pids);
            } catch (Throwable ignored) { }

            // CPU per-process sample (best effort, short interval)
            long[] cpuA = readCpuStat();
            long[] procA = new long[procs.size()];
            for (int i = 0; i < procs.size(); i++) {
                ActivityManager.RunningAppProcessInfo p = procs.get(i);
                procA[i] = (p != null) ? readProcCpuTicks(p.pid) : -1L;
            }
            try { Thread.sleep(180); } catch (Throwable ignored) { }
            long[] cpuB = readCpuStat();
            long totalCpuDelta = -1L;
            if (cpuA != null && cpuB != null) {
                long totalA = cpuA[0]+cpuA[1]+cpuA[2]+cpuA[3]+cpuA[4]+cpuA[5]+cpuA[6];
                long totalB = cpuB[0]+cpuB[1]+cpuB[2]+cpuB[3]+cpuB[4]+cpuB[5]+cpuB[6];
                totalCpuDelta = totalB - totalA;
                if (totalCpuDelta <= 0) totalCpuDelta = -1L;
            }

            for (int i = 0; i < procs.size(); i++) {
                ActivityManager.RunningAppProcessInfo p = procs.get(i);
                if (p == null || p.pkgList == null || p.pkgList.length == 0) continue;
                String pkg = p.pkgList[0];
                if (pkg == null || pkg.length() == 0) continue;
                if (pkg.equals(context.getPackageName())) continue; // don't show self by default
                if (!seen.add(pkg)) continue;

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
                    try {
                        pssKb = memInfos[i].getTotalPss();
                    } catch (Throwable ignored) { }
                }

                ProcessEntry e = new ProcessEntry(pkg, p.processName, String.valueOf(labelCs), icon, p.pid, pssKb, system, p.importance);
                try {
                    long b = readProcCpuTicks(p.pid);
                    long a = (i < procA.length) ? procA[i] : -1L;
                    if (a >= 0 && b >= 0 && totalCpuDelta > 0 && b >= a) {
                        e.cpuPercent = (float) ((b - a) * 100.0d / (double) totalCpuDelta);
                        if (e.cpuPercent < 0f) e.cpuPercent = 0f;
                    } else {
                        e.cpuPercent = -1f;
                    }
                } catch (Throwable ignored) { e.cpuPercent = -1f; }

                out.add(e);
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
                        try {
                            int pid = si.pid;
                            if (pid > 0) {
                                Debug.MemoryInfo[] mi = am.getProcessMemoryInfo(new int[] { pid });
                                if (mi != null && mi.length > 0 && mi[0] != null) pssKb = mi[0].getTotalPss();
                            }
                        } catch (Throwable ignored) { }
                        ProcessEntry e = new ProcessEntry(pkg, si.process, String.valueOf(labelCs), icon, si.pid, pssKb, system, 0);
                        e.cpuPercent = -1f;
                        out.add(e);
                    }
                }
            } catch (Throwable t) {
                Log.w(TAG, "getRunningServices failed: " + t);
            }
        } catch (Throwable ignored) { }

        Collections.sort(out, new Comparator<ProcessEntry>() {
            @Override
            public int compare(ProcessEntry a, ProcessEntry b) {
                // non-system first, then memory desc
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

    public static boolean killBackgroundProcess(Context context, String packageName) {
        if (packageName == null || packageName.length() == 0) return false;
        boolean issued = false;
        try {
            ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);

            // 1) Standard API (kills background processes of that package).
            if (am != null) {
                try {
                    am.killBackgroundProcesses(packageName);
                    issued = true;
                    Log.i(TAG, "killBackgroundProcesses issued for " + packageName);
                } catch (Throwable t) {
                    Log.w(TAG, "killBackgroundProcesses failed: " + t);
                }
            }

            // 2) API 8+: restartPackage (deprecated later, but exists and works on API 10/Gingerbread).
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

            // 3) Best-effort: log if still running (foreground/service/system can survive without root).
            try {
                if (isPackageRunning(am, packageName)) {
                    Log.w(TAG, "Package still running after background kill (may be foreground/service/system): " + packageName);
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

        // API 9+ standard action
        try {
            Intent it = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
            it.setData(Uri.parse("package:" + packageName));
            if (!fromActivity) it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(it);
            Log.i(TAG, "Opened app details (standard) for " + packageName);
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "openAppDetails standard failed: " + t);
        }

        // Explicit action string (some ROMs)
        try {
            Intent it = new Intent("android.settings.APPLICATION_DETAILS_SETTINGS");
            it.setData(Uri.parse("package:" + packageName));
            if (!fromActivity) it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(it);
            Log.i(TAG, "Opened app details (explicit action) for " + packageName);
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "openAppDetails explicit failed: " + t);
        }

        // Gingerbread / Kindle Fire legacy
        try {
            Intent it = new Intent(Intent.ACTION_VIEW);
            it.setClassName("com.android.settings", "com.android.settings.InstalledAppDetails");
            it.putExtra("com.android.settings.ApplicationPkgName", packageName);
            it.putExtra("pkg", packageName);
            if (!fromActivity) it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(it);
            Log.i(TAG, "Opened app details (InstalledAppDetails) for " + packageName);
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "openAppDetails InstalledAppDetails failed: " + t);
        }

        // Some devices use this class name
        try {
            Intent it = new Intent(Intent.ACTION_VIEW);
            it.setClassName("com.android.settings", "com.android.settings.applications.InstalledAppDetails");
            it.putExtra("com.android.settings.ApplicationPkgName", packageName);
            it.putExtra("pkg", packageName);
            it.putExtra("package", packageName);
            if (!fromActivity) it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(it);
            Log.i(TAG, "Opened app details (applications.InstalledAppDetails) for " + packageName);
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "openAppDetails applications.InstalledAppDetails failed: " + t);
        }

        // Last resort: manage applications list
        try {
            Intent it = new Intent(Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS);
            if (!fromActivity) it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(it);
            Log.i(TAG, "Opened manage applications settings as fallback for " + packageName);
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "openAppDetails manage apps failed: " + t);
        }

        Log.w(TAG, "Could not open app details for " + packageName);
        return false;
    }

    public static boolean forceStopPackage(Context context, String packageName) {
        return forceStopPackage(context, packageName, false);
    }

/** Force-stop a package. Without root this cannot work on Android 2.3. When allowProbe is true (explicit user action), we try root even ... */
    public static boolean forceStopPackage(Context context, String packageName, boolean allowProbe) {
        if (packageName == null || packageName.length() == 0) return false;
        try {
            // Never kill own package or critical system components.
            if (packageName.equals(context.getPackageName())) {
                Log.w(TAG, "Refusing to force-stop own package");
                return false;
            }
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
                    // User may have just granted su; retry once.
                    RootShell.resetAvailabilityCache();
                    rootAvailable = RootShell.isRootAvailable();
                }
            } else if (allowProbe) {
                RootShell.resetAvailabilityCache();
                rootAvailable = RootShell.isRootAvailable();
                if (rootAvailable) {
                    try { prefs.setRootModeEnabled(true); } catch (Throwable ignored) { }
                    Log.i(TAG, "Root available; enabled root mode for task manager.");
                }
            }
            if (!rootAvailable) {
                Log.w(TAG, "forceStopPackage unavailable (no root). pkg=" + packageName + " rootEnabled=" + rootEnabled + " allowProbe=" + allowProbe);
                return false;
            }

            boolean didSomething = false;

            // 1) Try am force-stop only if the command actually exists (API 10's am does NOT have it).
            try {
                RootShell.CommandResult help = RootShell.run("am 2>&1 | grep force-stop; echo __END__", 6000);
                String helpOut = help.stdout == null ? "" : help.stdout;
                boolean hasForceStop = helpOut.toLowerCase(java.util.Locale.US).contains("force-stop");
                Log.i(TAG, "am force-stop supported=" + hasForceStop + " for device probe");
                if (hasForceStop) {
                    RootShell.CommandResult r = RootShell.run("am force-stop " + RootShell.escape(packageName) + " 2>&1; echo RC=$?", 8000);
                    String out = r.stdout == null ? "" : r.stdout.trim();
                    boolean ok = out.contains("RC=0") && !out.toLowerCase(java.util.Locale.US).contains("unknown command")
                            && !out.toLowerCase(java.util.Locale.US).contains("error");
                    Log.i(TAG, "am force-stop result=" + ok + " pkg=" + packageName + " out=" + out);
                    if (ok) didSomething = true;
                } else {
                    Log.i(TAG, "Skipping am force-stop (not supported on this ROM)");
                }
            } catch (Throwable t) {
                Log.w(TAG, "am force-stop probe/run failed: " + t);
            }

            // 2) Kill PIDs for this package (root). Do a couple of passes because services can respawn.
            // SAFETY: never run killall/toolbox-by-name on this ROM (reboot observed).
            for (int pass = 0; pass < 2; pass++) {
                boolean passKilled = false;
                try {
                    int[] pids = findPidsForPackage(context, packageName);
                    if (pids != null && pids.length > 0) {
                        StringBuilder cmd = new StringBuilder();
                        for (int i = 0; i < pids.length; i++) {
                            int pid = pids[i];
                            if (pid <= 1) continue;
                            if (pid == android.os.Process.myPid()) continue;
                            if (cmd.length() > 0) cmd.append("; ");
                            cmd.append("kill -9 ").append(pid).append(" 2>/dev/null");
                        }
                        if (cmd.length() > 0) {
                            cmd.append("; echo DONE");
                            RootShell.CommandResult r2 = RootShell.run(cmd.toString(), 8000);
                            Log.i(TAG, "root kill pids pass " + pass + " for " + packageName + ": " + cmd + " -> " + (r2.stdout == null ? "" : r2.stdout.trim()));
                            didSomething = true;
                            passKilled = true;
                        }
                    } else {
                        Log.i(TAG, "No PIDs found for " + packageName + " via API/proc on pass " + pass);
                    }
                } catch (Throwable t) {
                    Log.w(TAG, "root pid-kill failed pass " + pass + ": " + t);
                }

                // Intentionally no shell ps/awk/killall fallback here.
                // On some Kindle/Android 2.3 ROMs those tool variants can misbehave.
                // The /proc + ActivityManager PID scan above is the safe path.

                if (!passKilled) break;
                try { Thread.sleep(500); } catch (Throwable ignored) { }
            }

            // NOTE: Do NOT use killall/toolbox-kill-by-name on unknown ROMs.
            // On some Android 2.3/Kindle builds this can behave dangerously (device reboot).
            // Targeted PID kills above are the safe mechanism.

            // 4) Also ask ActivityManager to kill background processes (complements root kill).
            ActivityManager am = null;
            try {
                am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
                if (am != null) {
                    am.killBackgroundProcesses(packageName);
                    try {
                        java.lang.reflect.Method m = ActivityManager.class.getMethod("restartPackage", new Class[] { String.class });
                        m.invoke(am, new Object[] { packageName });
                    } catch (Throwable ignored) { }
                    didSomething = true;
                }
            } catch (Throwable ignored) { }

            // Give system a moment and recheck.
            try { Thread.sleep(400); } catch (Throwable ignored) { }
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
        // A) From ActivityManager running processes
        try {
            ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
            if (am != null) {
                List<ActivityManager.RunningAppProcessInfo> procs = am.getRunningAppProcesses();
                if (procs != null) {
                    for (int i = 0; i < procs.size(); i++) {
                        ActivityManager.RunningAppProcessInfo p = procs.get(i);
                        if (p == null || p.pkgList == null) continue;
                        for (int j = 0; j < p.pkgList.length; j++) {
                            if (packageName.equals(p.pkgList[j]) && p.pid > 0) {
                                out.add(Integer.valueOf(p.pid));
                                break;
                            }
                        }
                    }
                }
                List<ActivityManager.RunningServiceInfo> svcs = am.getRunningServices(300);
                if (svcs != null) {
                    for (int i = 0; i < svcs.size(); i++) {
                        ActivityManager.RunningServiceInfo s = svcs.get(i);
                        if (s != null && s.service != null && packageName.equals(s.service.getPackageName()) && s.pid > 0) {
                            out.add(Integer.valueOf(s.pid));
                        }
                    }
                }
            }
        } catch (Throwable ignored) { }

        // B) Scan /proc (readable on Android 2.3). Match cmdline/process name containing package.
        try {
            File proc = new File("/proc");
            File[] kids = proc.listFiles();
            if (kids != null) {
                for (int i = 0; i < kids.length; i++) {
                    File d = kids[i];
                    if (d == null || !d.isDirectory()) continue;
                    String name = d.getName();
                    int pid = -1;
                    try { pid = Integer.parseInt(name); } catch (Throwable ignored) { pid = -1; }
                    if (pid <= 1) continue;
                    String cmd = readProcCmdline(pid);
                    if (cmd == null || cmd.length() == 0) continue;
                    // Strict match: exact package or package:processName
                    if (cmd.equals(packageName) || cmd.startsWith(packageName + ":")) {
                        // avoid killing our own process
                        if (pid == android.os.Process.myPid()) continue;
                        out.add(Integer.valueOf(pid));
                    }
                }
            }
        } catch (Throwable ignored) { }

        int[] arr = new int[out.size()];
        int n = 0;
        java.util.Iterator<Integer> it = out.iterator();
        while (it.hasNext()) {
            Integer v = it.next();
            if (v != null) arr[n++] = v.intValue();
        }
        return arr;
    }

    private static String readProcCmdline(int pid) {
        BufferedReader br = null;
        try {
            br = new BufferedReader(new FileReader("/proc/" + pid + "/cmdline"));
            String line = br.readLine();
            if (line == null) return null;
            // cmdline is NUL-separated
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
        // Protect core/system/ROM/vendor packages. This is especially important on Kindle/old ROMs
        // where aggressive process killing can destabilize the system.
        if ("android".equals(packageName) || "system".equals(packageName)) return true;
        if (packageName.startsWith("android")) return true;
        if (packageName.startsWith("com.android.")) return true;
        if (packageName.startsWith("com.google.android.")) return true;
        if (packageName.startsWith("com.amazon.")) return true;
        if (packageName.startsWith("com.lab126.")) return true;
        if (packageName.startsWith("com.nuance.")) return true; // common on Kindle
        return false;
    }
}
