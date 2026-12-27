package com.cleanexplorer.filemanager.ui;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.AsyncTask;
import android.os.Bundle;
import android.view.View;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;
import com.cleanexplorer.filemanager.R;
import com.cleanexplorer.filemanager.core.prefs.AppPreferences;
import com.cleanexplorer.filemanager.ui.dialog.DialogFactory;
import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** Basic CBZ viewer (ZIP images). Lightweight, no external deps. CBR is not decoded internally (no native RAR dep) and is routed elsewhere. */
public class ComicViewerActivity extends Activity {
    public static final String EXTRA_PATH = "extra_path";

    private AppPreferences prefs;
    private boolean darkTheme;

    private ImageView imageView;
    private TextView titleView;
    private TextView pageView;
    private TextView statusView;

    private File cbzFile;
    private final ArrayList<String> pages = new ArrayList<String>();
    private int index = 0;
    private Bitmap currentBitmap;
    private LoadPageTask loadTask;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        prefs = new AppPreferences(this);
        darkTheme = prefs.isDarkTheme();
        setTheme(darkTheme ? R.style.AppThemeDark : R.style.AppThemeLight);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_comic_viewer);

        titleView = (TextView) findViewById(R.id.comic_title);
        pageView = (TextView) findViewById(R.id.comic_page);
        statusView = (TextView) findViewById(R.id.comic_status);
        imageView = (ImageView) findViewById(R.id.comic_image);

        ImageButton back = (ImageButton) findViewById(R.id.btn_back);
        ImageButton prev = (ImageButton) findViewById(R.id.btn_prev);
        ImageButton next = (ImageButton) findViewById(R.id.btn_next);
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        prev.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showPage(index - 1); }
        });
        next.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showPage(index + 1); }
        });

        String path = getIntent() != null ? getIntent().getStringExtra(EXTRA_PATH) : null;
        if (path == null) { finish(); return; }
        cbzFile = new File(path);
        titleView.setText(cbzFile.getName());
        applyTheme();
        indexList();
    }

    private void applyTheme() {
        int bg = getResources().getColor(R.color.gb_bg_main);
        findViewById(R.id.comic_root).setBackgroundColor(bg);
        findViewById(R.id.comic_header).setBackgroundResource(R.drawable.title_bar_background);
    }

    private void indexList() {
        statusView.setVisibility(View.VISIBLE);
        statusView.setText(R.string.loading);
        new AsyncTask<Void, Void, Object[]>() {
            @Override
            protected Object[] doInBackground(Void... params) {
                try {
                    ArrayList<String> names = new ArrayList<String>();
                    ZipInputStream zis = null;
                    try {
                        zis = new ZipInputStream(new BufferedInputStream(new FileInputStream(cbzFile), 16 * 1024));
                        ZipEntry e;
                        while ((e = zis.getNextEntry()) != null) {
                            if (e.isDirectory()) continue;
                            String name = e.getName();
                            if (name == null) continue;
                            String lower = name.toLowerCase(Locale.US);
                            if (lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".png") || lower.endsWith(".gif") || lower.endsWith(".webp")) {
                                names.add(name);
                            }
                            zis.closeEntry();
                        }
                    } finally {
                        if (zis != null) try { zis.close(); } catch (Throwable ignored) {}
                    }
                    Collections.sort(names, new Comparator<String>() {
                        @Override
                        public int compare(String a, String b) {
                            return a.compareToIgnoreCase(b);
                        }
                    });
                    return new Object[] { names, null };
                } catch (Throwable t) {
                    return new Object[] { null, t.getMessage() };
                }
            }
            @Override
            protected void onPostExecute(Object[] result) {
                if (isFinishing()) return;
                if (result == null || result[1] != null) {
                    statusView.setVisibility(View.VISIBLE);
                    statusView.setText(R.string.err_open_file);
                    DialogFactory.showError(ComicViewerActivity.this, String.valueOf(result == null ? "error" : result[1]));
                    return;
                }
                @SuppressWarnings("unchecked")
                ArrayList<String> names = (ArrayList<String>) result[0];
                pages.clear();
                if (names != null) pages.addAll(names);
                if (pages.isEmpty()) {
                    statusView.setVisibility(View.VISIBLE);
                    statusView.setText(R.string.no_results);
                } else {
                    statusView.setVisibility(View.GONE);
                    showPage(0);
                }
            }
        }.execute();
    }

    private void showPage(int i) {
        if (pages.isEmpty()) return;
        if (i < 0) i = 0;
        if (i >= pages.size()) i = pages.size() - 1;
        index = i;
        pageView.setText((index + 1) + "/" + pages.size());
        if (loadTask != null) loadTask.cancel(true);
        loadTask = new LoadPageTask();
        loadTask.execute(pages.get(index));
    }

    private class LoadPageTask extends AsyncTask<String, Void, Object[]> {
        @Override
        protected Object[] doInBackground(String... params) {
            String wanted = (params != null && params.length > 0) ? params[0] : null;
            if (wanted == null) return new Object[] { null, "No page" };
            ZipInputStream zis = null;
            try {
                zis = new ZipInputStream(new BufferedInputStream(new FileInputStream(cbzFile), 16 * 1024));
                ZipEntry e;
                byte[] buf = new byte[16 * 1024];
                while ((e = zis.getNextEntry()) != null) {
                    if (isCancelled()) { zis.closeEntry(); return new Object[] { null, "Cancelled" }; }
                    if (e.isDirectory()) { zis.closeEntry(); continue; }
                    String name = e.getName();
                    if (!wanted.equals(name)) { zis.closeEntry(); continue; }
                    // read entry bytes (limited) - tight limit for 512MB devices
                    java.io.ByteArrayOutputStream baos = new java.io.ByteArrayOutputStream();
                    int n; int total = 0; int max = 3 * 1024 * 1024;
                    while ((n = zis.read(buf)) != -1) {
                        if (isCancelled()) { zis.closeEntry(); return new Object[] { null, "Cancelled" }; }
                        if (n > 0) {
                            total += n;
                            if (total > max) break;
                            baos.write(buf, 0, n);
                        }
                    }
                    byte[] data = baos.toByteArray();
                    BitmapFactory.Options bounds = new BitmapFactory.Options();
                    bounds.inJustDecodeBounds = true;
                    BitmapFactory.decodeByteArray(data, 0, data.length, bounds);
                    int sample = 1;
                    int maxDim = Math.max(bounds.outWidth, bounds.outHeight);
                    while (maxDim / sample > 1200) { sample *= 2; if (sample > 16) break; }
                    BitmapFactory.Options opts = new BitmapFactory.Options();
                    opts.inSampleSize = sample;
                    opts.inPreferredConfig = Bitmap.Config.RGB_565;
                    opts.inPurgeable = true; // API 10-friendly hint
                    opts.inInputShareable = true;
                    Bitmap bmp = BitmapFactory.decodeByteArray(data, 0, data.length, opts);
                    zis.closeEntry();
                    if (bmp == null) return new Object[] { null, "Decode failed" };
                    return new Object[] { bmp, null };
                }
                return new Object[] { null, "Page not found" };
            } catch (OutOfMemoryError oom) {
                return new Object[] { null, "OOM" };
            } catch (Throwable t) {
                return new Object[] { null, String.valueOf(t.getMessage()) };
            } finally {
                if (zis != null) try { zis.close(); } catch (Throwable ignored) {}
            }
        }

        @Override
        protected void onPostExecute(Object[] result) {
            if (isFinishing()) return;
            if (result == null || result[1] != null) {
                statusView.setVisibility(View.VISIBLE);
                statusView.setText(R.string.err_open_file);
                return;
            }
            Bitmap bmp = (Bitmap) result[0];
            Bitmap old = currentBitmap;
            currentBitmap = bmp;
            imageView.setImageBitmap(bmp);
            statusView.setVisibility(View.GONE);
            if (old != null && !old.isRecycled()) {
                try { old.recycle(); } catch (Throwable ignored) {}
            }
        }
    }

    @Override
    protected void onDestroy() {
        if (loadTask != null) loadTask.cancel(true);
        if (currentBitmap != null && !currentBitmap.isRecycled()) {
            try { currentBitmap.recycle(); } catch (Throwable ignored) {}
        }
        super.onDestroy();
    }
}
