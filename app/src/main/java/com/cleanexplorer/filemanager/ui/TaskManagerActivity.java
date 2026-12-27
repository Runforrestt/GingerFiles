package com.cleanexplorer.filemanager.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.os.AsyncTask;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;

import com.cleanexplorer.filemanager.R;
import com.cleanexplorer.filemanager.core.prefs.AppPreferences;
import com.cleanexplorer.filemanager.core.taskmanager.ProcessEntry;
import com.cleanexplorer.filemanager.core.taskmanager.TaskManagerHelper;
import com.cleanexplorer.filemanager.ui.dialog.DialogFactory;
import com.cleanexplorer.filemanager.util.FileFormatUtils;

import java.util.ArrayList;
import java.util.List;

public class TaskManagerActivity extends Activity {

    private AppPreferences prefs;
    private boolean darkTheme;
    private boolean showSystem = false;

    private TextView ramSummary;
    private TextView countText;
    private ProgressBar ramBar;
    private ProgressBar loadingProgress;
    private ListView listView;
    private TextView emptyText;
    private Button btnKillAll;
    private Button btnToggleSystem;

    private final ArrayList<ProcessEntry> items = new ArrayList<ProcessEntry>();
    private TaskAdapter adapter;
    private LoadTask loadTask;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        prefs = new AppPreferences(this);
        darkTheme = prefs.isDarkTheme();
        setTheme(darkTheme ? R.style.AppThemeDark : R.style.AppThemeLight);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_task_manager);

        ramSummary = (TextView) findViewById(R.id.task_ram_summary);
        countText = (TextView) findViewById(R.id.task_count);
        ramBar = (ProgressBar) findViewById(R.id.task_ram_bar);
        loadingProgress = (ProgressBar) findViewById(R.id.task_loading);
        listView = (ListView) findViewById(R.id.task_list);
        emptyText = (TextView) findViewById(R.id.task_empty);
        btnKillAll = (Button) findViewById(R.id.btn_kill_all);
        btnToggleSystem = (Button) findViewById(R.id.btn_toggle_system);

        ImageButton back = (ImageButton) findViewById(R.id.btn_back);
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        ImageButton refresh = (ImageButton) findViewById(R.id.btn_refresh);
        refresh.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { load(); }
        });

        adapter = new TaskAdapter();
        listView.setAdapter(adapter);
        listView.setOnItemClickListener(new android.widget.AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(android.widget.AdapterView<?> parent, View view, int position, long id) {
                ProcessEntry e = adapter.getItem(position);
                if (e != null) confirmKill(e);
            }
        });

        btnKillAll.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { confirmKillAll(); }
        });
        btnKillAll.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                // Long-press: force-stop own background tasks (safe) / show hint.
                DialogFactory.toast(TaskManagerActivity.this, getString(R.string.task_kill_hint));
                return true;
            }
        });
        btnToggleSystem.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                showSystem = !showSystem;
                updateToggleLabel();
                load();
            }
        });

        applyTheme();
        updateToggleLabel();
        load();
    }

    private void applyTheme() {
        int bg = getResources().getColor(R.color.gb_bg_main);
        int panel = getResources().getColor(R.color.gb_panel_alt);
        int text = getResources().getColor(R.color.gb_text);
        int dim = getResources().getColor(R.color.gb_text_dim);
        findViewById(R.id.task_root).setBackgroundColor(bg);
        findViewById(R.id.task_header).setBackgroundResource(R.drawable.title_bar_background);
        ramSummary.setTextColor(text);
        countText.setTextColor(dim);
        emptyText.setTextColor(dim);
        listView.setBackgroundColor(bg);
        listView.setCacheColorHint(bg);
    }

    private void updateToggleLabel() {
        btnToggleSystem.setText(showSystem ? R.string.task_hide_system : R.string.task_show_system);
    }

    private void load() {
        if (loadTask != null) loadTask.cancel(true);
        loadTask = new LoadTask(this);
        loadTask.execute(Boolean.valueOf(showSystem));
    }

    private void confirmKill(final ProcessEntry e) {
        if (e == null) return;
        StringBuilder sb = new StringBuilder();
        sb.append(e.label).append("\n").append(e.packageName);
        sb.append("\n").append(getString(R.string.task_memory, FileFormatUtils.formatSize(e.memoryKb * 1024L)));
        if (e.cpuPercent >= 0f) sb.append("\nCPU: ").append(String.format(java.util.Locale.US, "%.1f%%", e.cpuPercent));
        sb.append("\n\n").append(getString(R.string.task_kill_hint));
        new AlertDialog.Builder(this)
                .setTitle(R.string.task_kill)
                .setMessage(sb.toString())
                .setPositiveButton(R.string.task_kill, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        // Safe/background kill first. Root force-stop is explicit via its own button.
                        killTaskAsync(e);
                    }
                })
                .setNeutralButton(R.string.task_force_stop, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        confirmForceStop(e);
                    }
                })
                .setNegativeButton(R.string.task_open_details, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        boolean opened = TaskManagerHelper.openAppDetails(TaskManagerActivity.this, e.packageName);
                        if (!opened) DialogFactory.toast(TaskManagerActivity.this, R.string.open_failed);
                    }
                })
                .show();
    }

    private void confirmForceStop(final ProcessEntry e) {
        if (e == null) return;
        new AlertDialog.Builder(this)
                .setTitle(R.string.task_force_stop)
                .setMessage(getString(R.string.task_force_stop_confirm, e.label))
                .setPositiveButton(R.string.yes, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        forceStopTaskAsync(e);
                    }
                })
                .setNegativeButton(R.string.no, null)
                .show();
    }

    private void confirmKillAll() {
        if (items.isEmpty()) return;
        new AlertDialog.Builder(this)
                .setTitle(R.string.task_kill_all)
                .setMessage(getString(R.string.task_manager_count, items.size()))
                .setPositiveButton(R.string.yes, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        killAllAsync();
                    }
                })
                .setNegativeButton(R.string.no, null)
                .show();
    }

    private void killAllAsync() {
        final ArrayList<ProcessEntry> snapshot = new ArrayList<ProcessEntry>();
        for (int i = 0; i < items.size(); i++) {
            ProcessEntry e = items.get(i);
            if (e != null && !e.systemApp) snapshot.add(e);
        }
        new AsyncTask<Void, Void, Integer>() {
            @Override
            protected void onPreExecute() {
                loadingProgress.setVisibility(View.VISIBLE);
            }
            @Override
            protected Integer doInBackground(Void... params) {
                int count = 0;
                for (int i = 0; i < snapshot.size(); i++) {
                    ProcessEntry e = snapshot.get(i);
                    if (e == null) continue;
                    if (TaskManagerHelper.killBackgroundProcess(TaskManagerActivity.this, e.packageName)) count++;
                }
                try { Thread.sleep(350); } catch (Throwable ignored) { }
                return Integer.valueOf(count);
            }
            @Override
            protected void onPostExecute(Integer result) {
                loadingProgress.setVisibility(View.GONE);
                int c = result == null ? 0 : result.intValue();
                DialogFactory.toast(TaskManagerActivity.this, getString(R.string.task_killed) + " (" + c + ")");
                load();
            }
        }.execute();
    }

    private void killTaskAsync(final ProcessEntry e) {
        if (e == null) return;
        new AsyncTask<Void, Void, int[]>() {
            @Override
            protected void onPreExecute() { loadingProgress.setVisibility(View.VISIBLE); }

            @Override
            protected int[] doInBackground(Void... params) {
                boolean issued = TaskManagerHelper.killBackgroundProcess(TaskManagerActivity.this, e.packageName);
                try { Thread.sleep(500); } catch (Throwable ignored) { }
                boolean stillRunning = false;
                try {
                    android.app.ActivityManager am = (android.app.ActivityManager) getSystemService(ACTIVITY_SERVICE);
                    stillRunning = TaskManagerHelper.isPackageRunning(am, e.packageName);
                } catch (Throwable ignored) { }
                return new int[] { issued ? 1 : 0, stillRunning ? 1 : 0 };
            }

            @Override
            protected void onPostExecute(int[] result) {
                loadingProgress.setVisibility(View.GONE);
                boolean issued = result != null && result.length > 0 && result[0] == 1;
                boolean stillRunning = result != null && result.length > 1 && result[1] == 1;
                if (issued && !stillRunning) {
                    DialogFactory.toast(TaskManagerActivity.this, R.string.task_killed);
                } else if (issued && stillRunning) {
                    // Do NOT auto-escalate to root PID kill (unsafe on some ROMs).
                    DialogFactory.toast(TaskManagerActivity.this, R.string.task_kill_still_running);
                } else {
                    DialogFactory.toast(TaskManagerActivity.this, R.string.task_kill_failed);
                }
                load();
            }
        }.execute();
    }

    private void forceStopTaskAsync(final ProcessEntry e) {
        if (e == null) return;
        new AsyncTask<Void, Void, int[]>() {
            @Override
            protected void onPreExecute() { loadingProgress.setVisibility(View.VISIBLE); }

            @Override
            protected int[] doInBackground(Void... params) {
                boolean ok = TaskManagerHelper.forceStopPackage(TaskManagerActivity.this, e.packageName, true);
                try { Thread.sleep(900); } catch (Throwable ignored) { }
                boolean stillRunning = false;
                try {
                    android.app.ActivityManager am = (android.app.ActivityManager) getSystemService(ACTIVITY_SERVICE);
                    stillRunning = TaskManagerHelper.isPackageRunning(am, e.packageName);
                } catch (Throwable ignored) { }
                return new int[] { ok ? 1 : 0, stillRunning ? 1 : 0 };
            }

            @Override
            protected void onPostExecute(int[] result) {
                loadingProgress.setVisibility(View.GONE);
                boolean ok = result != null && result.length > 0 && result[0] == 1;
                boolean stillRunning = result != null && result.length > 1 && result[1] == 1;
                if (ok && !stillRunning) {
                    DialogFactory.toast(TaskManagerActivity.this, R.string.task_killed);
                } else if (ok && stillRunning) {
                    // Root kill was sent, but service/process respawned (START_STICKY/system).
                    DialogFactory.toast(TaskManagerActivity.this, R.string.task_kill_still_running);
                } else {
                    DialogFactory.toast(TaskManagerActivity.this, R.string.task_force_stop_need_root);
                }
                load();
            }
        }.execute();
    }

    private static class LoadTask extends AsyncTask<Boolean, Void, Object[]> {
        private final java.lang.ref.WeakReference<TaskManagerActivity> ref;
        LoadTask(TaskManagerActivity a) { ref = new java.lang.ref.WeakReference<TaskManagerActivity>(a); }
        @Override
        protected Object[] doInBackground(Boolean... params) {
            TaskManagerActivity a = ref.get();
            if (a == null || isCancelled()) return null;
            boolean includeSystem = params != null && params.length > 0 && Boolean.TRUE.equals(params[0]);
            List<ProcessEntry> list = TaskManagerHelper.listRunningProcesses(a.getApplicationContext(), includeSystem);
            TaskManagerHelper.MemoryInfoSnapshot snap = TaskManagerHelper.getMemorySnapshot(a.getApplicationContext());
            return new Object[] { list, snap };
        }

        @SuppressWarnings("unchecked")
        @Override
        protected void onPostExecute(Object[] result) {
            TaskManagerActivity a = ref.get();
            if (a == null || a.isFinishing() || result == null) return;
            List<ProcessEntry> list = (List<ProcessEntry>) result[0];
            TaskManagerHelper.MemoryInfoSnapshot snap = (TaskManagerHelper.MemoryInfoSnapshot) result[1];
            a.items.clear();
            if (list != null) a.items.addAll(list);
            a.adapter.notifyDataSetChanged();
            a.emptyText.setVisibility(a.items.isEmpty() ? View.VISIBLE : View.GONE);
            a.countText.setText(a.getString(R.string.task_manager_count, a.items.size()));

            if (snap != null && snap.totalRamKb > 0) {
                long used = snap.usedRamKb;
                long total = snap.totalRamKb;
                long free = snap.availRamKb;
                int pct = (int) Math.max(0, Math.min(100, (used * 100L) / Math.max(1L, total)));
                a.ramBar.setProgress(pct);
                String base = a.getString(R.string.task_manager_summary,
                        FileFormatUtils.formatSize(used * 1024L),
                        FileFormatUtils.formatSize(total * 1024L),
                        FileFormatUtils.formatSize(free * 1024L));
                StringBuilder sb = new StringBuilder();
                sb.append(base);
                if (snap.cpuPercentTotal >= 0f) {
                    sb.append("\n").append(a.getString(R.string.task_cpu, String.format(java.util.Locale.US, "%.0f%%", snap.cpuPercentTotal)));
                }
                if (snap.batteryPercent >= 0) {
                    String btxt = snap.batteryPercent + "%" + (snap.batteryCharging ? " +" : "");
                    sb.append("  •  ").append(a.getString(R.string.task_battery, btxt));
                }
                a.ramSummary.setText(sb.toString());
            } else {
                a.ramBar.setProgress(0);
                a.ramSummary.setText(a.getString(R.string.free_space, FileFormatUtils.formatSize(snap != null ? snap.availRamKb * 1024L : 0)));
            }
        }
    }

    private class TaskAdapter extends BaseAdapter {
        @Override public int getCount() { return items.size(); }
        @Override public ProcessEntry getItem(int position) { return (position >= 0 && position < items.size()) ? items.get(position) : null; }
        @Override public long getItemId(int position) { return position; }
        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            View v = convertView;
            if (v == null) {
                v = LayoutInflater.from(TaskManagerActivity.this).inflate(R.layout.item_task, parent, false);
            }
            ProcessEntry e = getItem(position);
            if (e == null) return v;
            ImageView icon = (ImageView) v.findViewById(R.id.task_icon);
            TextView name = (TextView) v.findViewById(R.id.task_name);
            TextView detail = (TextView) v.findViewById(R.id.task_detail);
            TextView mem = (TextView) v.findViewById(R.id.task_memory);
            if (e.icon != null) icon.setImageDrawable(e.icon);
            else icon.setImageResource(R.drawable.ic_media_app);
            name.setText(e.label != null ? e.label : e.packageName);
            StringBuilder d = new StringBuilder();
            d.append(e.packageName);
            if (e.cpuPercent >= 0f) d.append("  •  CPU ").append(String.format(java.util.Locale.US, "%.0f%%", e.cpuPercent));
            if (e.systemApp) d.append("  •  ").append(getString(R.string.task_system));
            detail.setText(d.toString());
            mem.setText(FileFormatUtils.formatSize(e.memoryKb * 1024L));
            name.setTextColor(getResources().getColor(R.color.gb_text));
            detail.setTextColor(getResources().getColor(R.color.gb_text_dim));
            mem.setTextColor(getResources().getColor(R.color.gb_text_dim2));
            return v;
        }
    }

    @Override
    protected void onDestroy() {
        if (loadTask != null) loadTask.cancel(true);
        super.onDestroy();
    }
}
