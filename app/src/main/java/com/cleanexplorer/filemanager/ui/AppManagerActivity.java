package com.cleanexplorer.filemanager.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.AsyncTask;
import android.os.Bundle;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ImageButton;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;

import com.cleanexplorer.filemanager.R;
import com.cleanexplorer.filemanager.core.fs.StoragePaths;
import com.cleanexplorer.filemanager.core.model.AppEntry;
import com.cleanexplorer.filemanager.core.prefs.AppPreferences;
import com.cleanexplorer.filemanager.ui.adapter.AppEntryAdapter;
import com.cleanexplorer.filemanager.ui.dialog.DialogFactory;
import com.cleanexplorer.filemanager.util.IoUtils;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

public class AppManagerActivity extends Activity {

    private AppPreferences prefs;
    private boolean darkTheme;

    private ListView listView;
    private TextView emptyText;
    private ProgressBar progress;
    private AppEntryAdapter adapter;
    private LoadAppsTask loadTask;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        prefs = new AppPreferences(this);
        darkTheme = prefs.isDarkTheme();
        setTheme(darkTheme ? R.style.AppThemeDark : R.style.AppThemeLight);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_app_manager);

        listView = (ListView) findViewById(R.id.app_list);
        emptyText = (TextView) findViewById(R.id.empty_text);
        progress = (ProgressBar) findViewById(R.id.loading_progress);

        adapter = new AppEntryAdapter(this);
        adapter.setDarkTheme(darkTheme);
        listView.setAdapter(adapter);

        ImageButton btnBack = (ImageButton) findViewById(R.id.btn_back);
        btnBack.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });

        ImageButton btnRefresh = (ImageButton) findViewById(R.id.btn_refresh);
        btnRefresh.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                loadApps();
            }
        });

        listView.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                AppEntry entry = adapter.getItem(position);
                if (entry != null) {
                    showAppActions(entry);
                }
            }
        });

        applyThemeColors();
        loadApps();
    }

    private void applyThemeColors() {
        int bg = getResources().getColor(R.color.gb_bg_main);
        int text = getResources().getColor(R.color.gb_text_dim);
        findViewById(R.id.app_manager_root).setBackgroundColor(bg);
        findViewById(R.id.app_manager_header).setBackgroundResource(R.drawable.title_bar_background);
        listView.setBackgroundColor(bg);
        listView.setCacheColorHint(bg);
        emptyText.setTextColor(text);
    }

    private void loadApps() {
        if (loadTask != null) {
            loadTask.cancel(true);
        }
        progress.setVisibility(View.VISIBLE);
        emptyText.setVisibility(View.GONE);
        listView.setVisibility(View.GONE);

        loadTask = new LoadAppsTask();
        loadTask.execute();
    }

    private void showLoadingState(List<AppEntry> apps) {
        progress.setVisibility(View.GONE);
        if (apps == null || apps.isEmpty()) {
            emptyText.setVisibility(View.VISIBLE);
            listView.setVisibility(View.GONE);
        } else {
            emptyText.setVisibility(View.GONE);
            listView.setVisibility(View.VISIBLE);
            adapter.setItems(apps);
        }
    }

    private void showAppActions(final AppEntry entry) {
        String[] options = new String[] {
                getString(R.string.app_backup),
                getString(R.string.app_uninstall)
        };
        new AlertDialog.Builder(this)
                .setTitle(entry.appLabel)
                .setItems(options, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        if (which == 0) {
                            backupApp(entry);
                        } else if (which == 1) {
                            uninstallApp(entry);
                        }
                    }
                })
                .show();
    }

    private void backupApp(final AppEntry entry) {
        progress.setVisibility(View.VISIBLE);
        new AsyncTask<Void, Void, Object[]>() {
            @Override
            protected Object[] doInBackground(Void... params) {
                try {
                    File src = new File(entry.sourceDir);
                    if (!src.exists() || !src.isFile()) {
                        return new Object[] { null, "APK not found" };
                    }
                    File outDir = StoragePaths.getBackupsDir();
                    if (!outDir.exists() && !outDir.mkdirs()) {
                        return new Object[] { null, "Cannot create backup folder" };
                    }
                    String baseName = safeFileName(entry.appLabel) + "-" + (entry.versionName == null ? "app" : entry.versionName) + ".apk";
                    File out = new File(outDir, baseName);
                    if (out.exists()) {
                        out = new File(outDir, safeFileName(entry.appLabel) + "-" + System.currentTimeMillis() + ".apk");
                    }
                    IoUtils.copyStreamSafe(src, out, new byte[16 * 1024], null, src.length(), 0);
                    return new Object[] { out.getAbsolutePath(), null };
                } catch (Throwable t) {
                    return new Object[] { null, String.valueOf(t.getMessage()) };
                }
            }

            @Override
            protected void onPostExecute(Object[] result) {
                progress.setVisibility(View.GONE);
                if (result != null && result[1] == null) {
                    String outPath = (String) result[0];
                    DialogFactory.showMessage(AppManagerActivity.this,
                            getString(R.string.done),
                            getString(R.string.app_backup_done, outPath));
                } else {
                    String err = result != null ? (String) result[1] : "";
                    DialogFactory.showError(AppManagerActivity.this,
                            getString(R.string.app_backup_failed) + (err.length() > 0 ? "\n" + err : ""));
                }
            }
        }.execute();
    }

    private void uninstallApp(AppEntry entry) {
        try {
            Intent intent = new Intent(Intent.ACTION_DELETE);
            intent.setData(Uri.parse("package:" + entry.packageName));
            startActivity(intent);
        } catch (Throwable t) {
            try {
                Intent intent = new Intent(Intent.ACTION_VIEW);
                intent.setData(Uri.parse("package:" + entry.packageName));
                startActivity(intent);
            } catch (Throwable t2) {
                DialogFactory.showError(this, getString(R.string.err_operation));
            }
        }
    }

    private String safeFileName(String name) {
        if (name == null || name.trim().length() == 0) return "app";
        String cleaned = name.trim().replaceAll("[^a-zA-Z0-9._-]+", "_");
        if (cleaned.length() == 0) return "app";
        if (cleaned.length() > 60) cleaned = cleaned.substring(0, 60);
        return cleaned;
    }

    @Override
    protected void onDestroy() {
        if (loadTask != null) {
            loadTask.cancel(true);
        }
        super.onDestroy();
    }

    private class LoadAppsTask extends AsyncTask<Void, Void, List<AppEntry>> {
        @Override
        protected List<AppEntry> doInBackground(Void... params) {
            ArrayList<AppEntry> result = new ArrayList<AppEntry>();
            PackageManager pm = getPackageManager();
            List<ApplicationInfo> apps;
            try {
                apps = pm.getInstalledApplications(0);
            } catch (Throwable t) {
                return result;
            }
            if (apps == null) return result;
            for (int i = 0; i < apps.size(); i++) {
                if (isCancelled()) return result;
                ApplicationInfo ai = apps.get(i);
                if (ai == null) continue;
                // User apps only (skip system unless updated system app).
                boolean isSystem = (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
                boolean isUpdatedSystem = (ai.flags & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0;
                if (isSystem && !isUpdatedSystem) continue;

                String label;
                try {
                    label = String.valueOf(pm.getApplicationLabel(ai));
                } catch (Throwable t) {
                    label = ai.packageName;
                }
                String versionName = "";
                int versionCode = 0;
                try {
                    PackageInfo pi = pm.getPackageInfo(ai.packageName, 0);
                    versionName = pi.versionName;
                    versionCode = pi.versionCode;
                } catch (Throwable t) {

                }
                long size = 0;
                try {
                    if (ai.sourceDir != null) {
                        size = new File(ai.sourceDir).length();
                    }
                } catch (Throwable t) {
                    size = 0;
                }
                result.add(new AppEntry(label, ai.packageName, versionName, versionCode, ai.sourceDir, size, ai.loadIcon(pm)));
            }
            Collections.sort(result, new Comparator<AppEntry>() {
                @Override
                public int compare(AppEntry a, AppEntry b) {
                    String la = a.appLabel == null ? "" : a.appLabel.toLowerCase();
                    String lb = b.appLabel == null ? "" : b.appLabel.toLowerCase();
                    return la.compareTo(lb);
                }
            });
            return result;
        }

        @Override
        protected void onPostExecute(List<AppEntry> apps) {
            showLoadingState(apps);
        }
    }
}
