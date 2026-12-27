package com.cleanexplorer.filemanager.ui;

import android.app.Activity;
import android.content.Intent;
import android.os.AsyncTask;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import com.cleanexplorer.filemanager.R;
import com.cleanexplorer.filemanager.core.prefs.AppPreferences;
import com.cleanexplorer.filemanager.core.storage.StorageAnalyzer;
import com.cleanexplorer.filemanager.ui.dialog.DialogFactory;
import com.cleanexplorer.filemanager.util.FileFormatUtils;

import java.io.File;
import java.util.ArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

public class StorageAnalyzerActivity extends Activity {

    public static final String EXTRA_PATH = "extra_path";

    private AppPreferences prefs;
    private boolean darkTheme;

    private TextView pathText;
    private TextView spaceSummaryText;
    private TextView spaceDetailText;
    private TextView scanStatusText;
    private ProgressBar spaceBar;
    private ProgressBar scanProgress;
    private LinearLayout categoriesContainer;
    private LinearLayout foldersContainer;
    private LinearLayout filesContainer;
    private Button btnInternal;
    private Button btnExternal;
    private Button btnRoot;

    private File currentTarget;
    private AnalyzeTask analyzeTask;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        prefs = new AppPreferences(this);
        darkTheme = prefs.isDarkTheme();
        setTheme(darkTheme ? R.style.AppThemeDark : R.style.AppThemeLight);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_storage_analyzer);

        pathText = (TextView) findViewById(R.id.sa_path);
        spaceSummaryText = (TextView) findViewById(R.id.sa_space_summary);
        spaceDetailText = (TextView) findViewById(R.id.sa_space_detail);
        scanStatusText = (TextView) findViewById(R.id.sa_scan_status);
        spaceBar = (ProgressBar) findViewById(R.id.sa_space_bar);
        scanProgress = (ProgressBar) findViewById(R.id.sa_scan_progress);
        categoriesContainer = (LinearLayout) findViewById(R.id.sa_categories_container);
        foldersContainer = (LinearLayout) findViewById(R.id.sa_folders_container);
        filesContainer = (LinearLayout) findViewById(R.id.sa_files_container);
        btnInternal = (Button) findViewById(R.id.btn_storage_internal);
        btnExternal = (Button) findViewById(R.id.btn_storage_external);
        btnRoot = (Button) findViewById(R.id.btn_storage_root);

        ImageButton back = (ImageButton) findViewById(R.id.btn_back);
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        ImageButton refresh = (ImageButton) findViewById(R.id.btn_refresh);
        refresh.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { startAnalyze(); }
        });

        btnInternal.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { selectTarget(internalStorage()); }
        });
        btnExternal.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                File ext = externalStorage();
                if (ext == null) {
                    DialogFactory.toast(StorageAnalyzerActivity.this, R.string.no_app_found);
                    return;
                }
                selectTarget(ext);
            }
        });
        btnRoot.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { selectTarget(new File("/")); }
        });

        applyTheme();

        String p = getIntent() != null ? getIntent().getStringExtra(EXTRA_PATH) : null;
        File start = (p != null && p.length() > 0) ? new File(p) : internalStorage();
        if (start == null || !start.exists()) start = internalStorage();
        if (start == null) start = new File("/");
        selectTarget(start);
    }

    private void applyTheme() {
        int bg = getResources().getColor(R.color.gb_bg_main);
        int text = getResources().getColor(R.color.gb_text);
        int dim = getResources().getColor(R.color.gb_text_dim);
        findViewById(R.id.sa_root).setBackgroundColor(bg);
        findViewById(R.id.sa_header).setBackgroundResource(R.drawable.title_bar_background);
        pathText.setTextColor(getResources().getColor(R.color.gb_text_dim2));
        spaceSummaryText.setTextColor(text);
        spaceDetailText.setTextColor(dim);
        scanStatusText.setTextColor(getResources().getColor(R.color.gb_accent));
    }

    private File internalStorage() {
        File f = android.os.Environment.getExternalStorageDirectory();
        if (f != null && f.exists()) return f;
        return new File("/sdcard");
    }

    private File externalStorage() {
        // Common secondary locations on older Androids
        String[] candidates = new String[] {
                "/storage/sdcard1", "/storage/extSdCard", "/mnt/extSdCard", "/mnt/external_sd",
                "/storage/ext_sd", "/mnt/sdcard2", "/sdcard2"
        };
        for (int i = 0; i < candidates.length; i++) {
            File f = new File(candidates[i]);
            try {
                if (f.exists() && f.isDirectory() && f.canRead()) {
                    // avoid same as internal
                    File internal = internalStorage();
                    if (internal != null && f.getAbsolutePath().equals(internal.getAbsolutePath())) continue;
                    return f;
                }
            } catch (Throwable ignored) { }
        }
        return null;
    }

    private void selectTarget(File target) {
        if (target == null) return;
        currentTarget = target;
        pathText.setText(getString(R.string.storage_path, target.getAbsolutePath()));
        updateSpaceInfo(target);
        startAnalyze();
    }

    private void updateSpaceInfo(File target) {
        try {
            long total = target.getTotalSpace();
            long free = target.getUsableSpace();
            long used = total > free ? (total - free) : 0;
            int pct = total > 0 ? (int) Math.max(0, Math.min(100, (used * 100L) / total)) : 0;
            spaceBar.setProgress(pct);
            spaceSummaryText.setText(getString(R.string.storage_used) + ": " + FileFormatUtils.formatSize(used)
                    + " / " + FileFormatUtils.formatSize(total) + " (" + pct + "%)");
            spaceDetailText.setText(getString(R.string.storage_free) + ": " + FileFormatUtils.formatSize(free)
                    + "    " + getString(R.string.storage_total) + ": " + FileFormatUtils.formatSize(total));
        } catch (Throwable t) {
            spaceSummaryText.setText(R.string.error);
            spaceDetailText.setText(String.valueOf(t.getMessage()));
        }
    }

    private void startAnalyze() {
        if (currentTarget == null) return;
        if (analyzeTask != null) {
            analyzeTask.cancelRequested.set(true);
            analyzeTask.cancel(true);
        }
        categoriesContainer.removeAllViews();
        foldersContainer.removeAllViews();
        filesContainer.removeAllViews();
        scanProgress.setVisibility(View.VISIBLE);
        scanStatusText.setText(R.string.storage_analyzing);
        analyzeTask = new AnalyzeTask(currentTarget);
        analyzeTask.execute();
    }

    private void addRow(LinearLayout container, String left, String right, final String openPath) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(4, 8, 4, 8);

        TextView l = new TextView(this);
        l.setText(left);
        l.setTextColor(getResources().getColor(R.color.gb_text));
        l.setTextSize(13f);
        l.setSingleLine(true);
        l.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams lpL = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        row.addView(l, lpL);

        TextView r = new TextView(this);
        r.setText(right);
        r.setTextColor(getResources().getColor(R.color.gb_text_dim2));
        r.setTextSize(12f);
        row.addView(r, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        if (openPath != null) {
            row.setClickable(true);
            row.setBackgroundResource(R.drawable.list_selector_gb);
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    openInExplorer(openPath);
                }
            });
        }

        container.addView(row);
        View div = new View(this);
        div.setBackgroundColor(getResources().getColor(R.color.gb_divider));
        container.addView(div, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1));
    }

    private void openInExplorer(String path) {
        try {
            File f = new File(path);
            File dir = f.isDirectory() ? f : f.getParentFile();
            if (dir == null) dir = f;
            Intent i = new Intent(this, MainActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            i.putExtra("navigate_to", dir.getAbsolutePath());
            startActivity(i);
        } catch (Throwable t) {
            DialogFactory.showError(this, String.valueOf(t.getMessage()));
        }
    }

    private class AnalyzeTask extends AsyncTask<Void, String, StorageAnalyzer.Result> {
        final File root;
        final AtomicBoolean cancelRequested = new AtomicBoolean(false);
        int files = 0; int dirs = 0; long bytes = 0;

        AnalyzeTask(File root) { this.root = root; }

        @Override
        protected StorageAnalyzer.Result doInBackground(Void... params) {
            return StorageAnalyzer.analyze(root, cancelRequested, new StorageAnalyzer.ProgressListener() {
                @Override
                public void onProgress(String currentPath, int f, int d, long b) {
                    files = f; dirs = d; bytes = b;
                    publishProgress(currentPath);
                }
            });
        }

        @Override
        protected void onProgressUpdate(String... values) {
            if (isFinishing()) return;
            String p = (values != null && values.length > 0) ? values[0] : "";
            String shortPath = p;
            if (shortPath != null && shortPath.length() > 60) shortPath = "..." + shortPath.substring(shortPath.length() - 57);
            scanStatusText.setText(getString(R.string.storage_analyzing) + "  " + files + " files / " + dirs + " dirs\n" + shortPath);
        }

        @Override
        protected void onPostExecute(StorageAnalyzer.Result result) {
            if (isFinishing()) return;
            scanProgress.setVisibility(View.GONE);
            if (result == null) {
                scanStatusText.setText(R.string.error);
                return;
            }
            if (result.cancelled) {
                scanStatusText.setText(R.string.storage_cancel);
            } else {
                scanStatusText.setText(getString(R.string.storage_scan_done) + " (" + result.fileCount + " files, " + result.dirCount + " dirs, " + FileFormatUtils.formatSize(result.totalBytes) + ")");
            }

            renderCategories(result);
            renderEntries(foldersContainer, result.topFolders);
            renderEntries(filesContainer, result.topFiles);
        }
    }

    private void renderCategories(StorageAnalyzer.Result r) {
        categoriesContainer.removeAllViews();
        String[] labels = new String[] {
                getString(R.string.storage_cat_images),
                getString(R.string.storage_cat_video),
                getString(R.string.storage_cat_audio),
                getString(R.string.storage_cat_docs),
                getString(R.string.storage_cat_apps),
                getString(R.string.storage_cat_archives),
                getString(R.string.storage_cat_other)
        };
        long total = 0;
        for (int i = 0; i < StorageAnalyzer.CAT_COUNT; i++) total += r.categoryBytes[i];
        if (total <= 0) total = 1;
        for (int i = 0; i < StorageAnalyzer.CAT_COUNT; i++) {
            long b = r.categoryBytes[i];
            int c = r.categoryCounts[i];
            int pct = (int) ((b * 100L) / total);
            addRow(categoriesContainer, labels[i] + " (" + c + ")", FileFormatUtils.formatSize(b) + "  " + pct + "%", null);
        }
    }

    private void renderEntries(LinearLayout container, ArrayList<StorageAnalyzer.Entry> entries) {
        container.removeAllViews();
        if (entries == null || entries.isEmpty()) {
            TextView t = new TextView(this);
            t.setText(R.string.storage_no_data);
            t.setTextColor(getResources().getColor(R.color.gb_text_dim));
            t.setPadding(4, 8, 4, 8);
            container.addView(t);
            return;
        }
        for (int i = 0; i < entries.size(); i++) {
            StorageAnalyzer.Entry e = entries.get(i);
            addRow(container, e.name, FileFormatUtils.formatSize(e.size), e.path);
        }
    }

    @Override
    protected void onDestroy() {
        if (analyzeTask != null) {
            analyzeTask.cancelRequested.set(true);
            analyzeTask.cancel(true);
        }
        super.onDestroy();
    }
}
