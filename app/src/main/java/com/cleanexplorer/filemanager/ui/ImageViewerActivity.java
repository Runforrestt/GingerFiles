package com.cleanexplorer.filemanager.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.graphics.PointF;
import android.net.Uri;
import android.os.AsyncTask;
import android.os.Bundle;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;
import android.webkit.WebView;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;
import com.cleanexplorer.filemanager.R;
import com.cleanexplorer.filemanager.core.fs.MimeTypeResolver;
import com.cleanexplorer.filemanager.core.prefs.AppPreferences;
import com.cleanexplorer.filemanager.ui.dialog.DialogFactory;
import com.cleanexplorer.filemanager.util.FileFormatUtils;
import com.cleanexplorer.filemanager.util.ShareUtils;
import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Locale;

public class ImageViewerActivity extends Activity {
    public static final String EXTRA_PATH = "extra_path";

    private AppPreferences prefs;
    private boolean darkTheme;

    private TextView titleView;
    private TextView statusView;
    private TextView infoView;
    private ImageView imageView;
    private WebView webView;
    private LoadTask loadTask;

    private final ArrayList<File> images = new ArrayList<File>();
    private int index = -1;
    private File currentFile;

    // matrix zoom/pan
    private final Matrix matrix = new Matrix();
    private final Matrix savedMatrix = new Matrix();
    private static final int NONE = 0;
    private static final int DRAG = 1;
    private static final int ZOOM = 2;
    private int mode = NONE;
    private final PointF start = new PointF();
    private final PointF mid = new PointF();
    private float oldDist = 1f;
    private float minScale = 1f;
    private float maxScale = 6f;
    private float[] values = new float[9];
    private Bitmap currentBitmap;
    private int rotationDeg = 0;
    private float fitScale = 1f;
    private GestureDetector gestureDetector;
    private boolean suppressTapUp = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        prefs = new AppPreferences(this);
        darkTheme = prefs.isDarkTheme();
        setTheme(darkTheme ? R.style.AppThemeDark : R.style.AppThemeLight);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_image_viewer);

        titleView = (TextView) findViewById(R.id.viewer_title);
        statusView = (TextView) findViewById(R.id.viewer_status);
        infoView = (TextView) findViewById(R.id.viewer_info);
        imageView = (ImageView) findViewById(R.id.image_view);
        webView = (WebView) findViewById(R.id.image_webview);

        ImageButton btnBack = (ImageButton) findViewById(R.id.btn_back);
        ImageButton btnPrev = (ImageButton) findViewById(R.id.btn_prev);
        ImageButton btnNext = (ImageButton) findViewById(R.id.btn_next);
        ImageButton btnMore = (ImageButton) findViewById(R.id.btn_more);
        android.widget.Button btnZoomIn = (android.widget.Button) findViewById(R.id.btn_zoom_in);
        android.widget.Button btnZoomOut = (android.widget.Button) findViewById(R.id.btn_zoom_out);
        android.widget.Button btnRotate = (android.widget.Button) findViewById(R.id.btn_rotate);
        android.widget.Button btnFit = (android.widget.Button) findViewById(R.id.btn_fit);

        btnBack.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { finish(); } });
        btnPrev.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { showRelative(-1); } });
        btnNext.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { showRelative(1); } });
        btnMore.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { showMoreMenu(); } });
        btnZoomIn.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { zoomBy(1.25f); } });
        btnZoomOut.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { zoomBy(0.8f); } });
        btnRotate.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { rotate90(); } });
        btnFit.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { fitToScreen(); } });

        setupTouch();
        applyTheme();

        String path = getIntent() != null ? getIntent().getStringExtra(EXTRA_PATH) : null;
        if (path == null || path.trim().length() == 0) {
            DialogFactory.showError(this, getString(R.string.err_open_file));
            finish();
            return;
        }
        currentFile = new File(path);
        buildImageList(currentFile);
        loadCurrent();
    }

    private void applyTheme() {
        int bg = getResources().getColor(R.color.black);
        int secondary = getResources().getColor(R.color.gb_text_dim2);
        findViewById(R.id.viewer_root).setBackgroundColor(bg);
        findViewById(R.id.viewer_header).setBackgroundResource(R.drawable.title_bar_background);
        findViewById(R.id.viewer_bottom_bar).setBackgroundResource(R.drawable.bg_bottom_bar);
        statusView.setTextColor(secondary);
        statusView.setBackgroundColor(getResources().getColor(R.color.gb_panel_alt));
        infoView.setTextColor(secondary);
        imageView.setBackgroundColor(bg);
        webView.setBackgroundColor(bg);
    }

    private void buildImageList(File file) {
        images.clear();
        index = -1;
        if (file == null) return;
        File parent = file.getParentFile();
        File[] arr = parent != null ? parent.listFiles() : null;
        if (arr == null) {
            images.add(file);
            index = 0;
            return;
        }
        Arrays.sort(arr, new Comparator<File>() {
            @Override
            public int compare(File a, File b) {
                String na = a != null && a.getName() != null ? a.getName().toLowerCase(Locale.US) : "";
                String nb = b != null && b.getName() != null ? b.getName().toLowerCase(Locale.US) : "";
                return na.compareTo(nb);
            }
        });
        for (int i = 0; i < arr.length; i++) {
            File f = arr[i];
            if (f == null || !f.isFile()) continue;
            String ext = MimeTypeResolver.extension(f.getName());
            if (MimeTypeResolver.isImageExt(ext)) {
                images.add(f);
            }
        }
        if (images.isEmpty()) {
            images.add(file);
        }
        for (int i = 0; i < images.size(); i++) {
            File f = images.get(i);
            if (f != null && f.getAbsolutePath().equals(file.getAbsolutePath())) {
                index = i;
                break;
            }
        }
        if (index < 0) {
            images.add(0, file);
            index = 0;
        }
    }

    private void loadCurrent() {
        if (index < 0 || index >= images.size()) return;
        currentFile = images.get(index);
        rotationDeg = 0;
        titleView.setText(currentFile.getName());
        updateInfo(null);
        load(currentFile);
        updateNavState();
    }

    private void updateNavState() {
        View prev = findViewById(R.id.btn_prev);
        View next = findViewById(R.id.btn_next);
        if (prev != null) prev.setEnabled(images.size() > 1);
        if (next != null) next.setEnabled(images.size() > 1);
        float alpha = images.size() > 1 ? 1f : 0.4f;
        // setAlpha not on API 10; ignore
        if (infoView != null && currentFile != null) {
            // keep
        }
    }

    private void showRelative(int delta) {
        if (images.size() <= 1) return;
        int next = index + delta;
        if (next < 0) next = images.size() - 1;
        if (next >= images.size()) next = 0;
        index = next;
        loadCurrent();
    }

    private void updateInfo(Bitmap bmp) {
        try {
            String size = currentFile != null && currentFile.exists() ? FileFormatUtils.formatSize(currentFile.length()) : "";
            String dims = "";
            if (bmp != null) dims = bmp.getWidth() + " x " + bmp.getHeight();
            String pos = (images.size() > 0 ? (index + 1) + "/" + images.size() : "");
            StringBuilder sb = new StringBuilder();
            if (dims.length() > 0) sb.append(dims);
            if (size.length() > 0) {
                if (sb.length() > 0) sb.append("  •  ");
                sb.append(size);
            }
            if (pos.length() > 0) {
                if (sb.length() > 0) sb.append("  •  ");
                sb.append(pos);
            }
            infoView.setText(sb.toString());
        } catch (Throwable ignored) { }
    }

    private void setupTouch() {
        gestureDetector = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDown(MotionEvent e) {
                return true;
            }

            @Override
            public boolean onFling(MotionEvent e1, MotionEvent e2, float velocityX, float velocityY) {
                if (imageView.getDrawable() == null || e1 == null || e2 == null) return false;
                if (mode == ZOOM) return false;
                // Only page when image is not zoomed in beyond fit.
                float scale = currentScale();
                if (scale > (fitScale * 1.15f)) return false;
                float dx = e2.getX() - e1.getX();
                float dy = e2.getY() - e1.getY();
                if (Math.abs(dx) < 120) return false;
                if (Math.abs(dx) < Math.abs(dy) * 1.2f) return false;
                if (Math.abs(velocityX) < 120) return false;
                suppressTapUp = true;
                mode = NONE;
                if (dx < 0) showRelative(1);
                else showRelative(-1);
                return true;
            }
        });

        imageView.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent event) {
                if (imageView.getDrawable() == null) return false;
                boolean gesture = false;
                try { gesture = gestureDetector != null && gestureDetector.onTouchEvent(event); } catch (Throwable ignored) { gesture = false; }
                switch (event.getAction() & MotionEvent.ACTION_MASK) {
                    case MotionEvent.ACTION_DOWN:
                        suppressTapUp = false;
                        savedMatrix.set(matrix);
                        start.set(event.getX(), event.getY());
                        mode = DRAG;
                        break;
                    case MotionEvent.ACTION_POINTER_DOWN:
                        oldDist = spacing(event);
                        if (oldDist > 10f) {
                            savedMatrix.set(matrix);
                            midPoint(mid, event);
                            mode = ZOOM;
                        }
                        break;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                    case MotionEvent.ACTION_POINTER_UP:
                        if (mode == DRAG && !suppressTapUp) {
                            limitPan();
                        }
                        mode = NONE;
                        limitPan();
                        break;
                    case MotionEvent.ACTION_MOVE:
                        if (mode == DRAG) {
                            // Don't pan while a horizontal swipe-to-page is likely.
                            float scale = currentScale();
                            if (scale <= (fitScale * 1.05f)) {
                                // keep image stable for paging swipe
                            } else {
                                matrix.set(savedMatrix);
                                matrix.postTranslate(event.getX() - start.x, event.getY() - start.y);
                            }
                        } else if (mode == ZOOM) {
                            float newDist = spacing(event);
                            if (newDist > 10f) {
                                matrix.set(savedMatrix);
                                float scale = newDist / oldDist;
                                matrix.postScale(scale, scale, mid.x, mid.y);
                            }
                        }
                        break;
                    default:
                        break;
                }
                imageView.setImageMatrix(matrix);
                return true || gesture;
            }
        });
    }

    private float spacing(MotionEvent event) {
        try {
            float x = event.getX(0) - event.getX(1);
            float y = event.getY(0) - event.getY(1);
            return (float) Math.sqrt(x * x + y * y);
        } catch (Throwable t) {
            return 0f;
        }
    }

    private void midPoint(PointF point, MotionEvent event) {
        try {
            float x = event.getX(0) + event.getX(1);
            float y = event.getY(0) + event.getY(1);
            point.set(x / 2f, y / 2f);
        } catch (Throwable ignored) { }
    }

    private float currentScale() {
        matrix.getValues(values);
        return values[Matrix.MSCALE_X];
    }

    private void zoomBy(float factor) {
        if (imageView.getDrawable() == null) return;
        float cur = currentScale();
        float target = cur * factor;
        if (target < minScale) target = minScale;
        if (target > maxScale) target = maxScale;
        float applied = target / (cur == 0f ? 1f : cur);
        float cx = imageView.getWidth() / 2f;
        float cy = imageView.getHeight() / 2f;
        matrix.postScale(applied, applied, cx, cy);
        limitPan();
        imageView.setImageMatrix(matrix);
    }

    private void limitPan() {
        if (imageView.getDrawable() == null) return;
        matrix.getValues(values);
        float scale = values[Matrix.MSCALE_X];
        float transX = values[Matrix.MTRANS_X];
        float transY = values[Matrix.MTRANS_Y];
        float imgW = imageView.getDrawable().getIntrinsicWidth() * scale;
        float imgH = imageView.getDrawable().getIntrinsicHeight() * scale;
        float viewW = imageView.getWidth();
        float viewH = imageView.getHeight();

        float dx = 0f;
        float dy = 0f;
        if (imgW <= viewW) dx = (viewW - imgW) / 2f - transX;
        else {
            if (transX > 0) dx = -transX;
            else if (transX + imgW < viewW) dx = viewW - (transX + imgW);
        }
        if (imgH <= viewH) dy = (viewH - imgH) / 2f - transY;
        else {
            if (transY > 0) dy = -transY;
            else if (transY + imgH < viewH) dy = viewH - (transY + imgH);
        }
        matrix.postTranslate(dx, dy);
    }

    private void fitToScreen() {
        if (imageView.getDrawable() == null) return;
        int vw = imageView.getWidth();
        int vh = imageView.getHeight();
        int dw = imageView.getDrawable().getIntrinsicWidth();
        int dh = imageView.getDrawable().getIntrinsicHeight();
        if (vw <= 0 || vh <= 0 || dw <= 0 || dh <= 0) return;
        float scale = Math.min((float) vw / (float) dw, (float) vh / (float) dh);
        fitScale = scale;
        minScale = scale * 0.8f;
        if (minScale < 0.2f) minScale = 0.2f;
        maxScale = Math.max(6f, scale * 6f);
        matrix.reset();
        matrix.postScale(scale, scale);
        float dx = (vw - dw * scale) / 2f;
        float dy = (vh - dh * scale) / 2f;
        matrix.postTranslate(dx, dy);
        imageView.setImageMatrix(matrix);
    }

    private void rotate90() {
        if (currentBitmap == null) return;
        try {
            rotationDeg = (rotationDeg + 90) % 360;
            Matrix rm = new Matrix();
            rm.postRotate(90);
            Bitmap rotated = Bitmap.createBitmap(currentBitmap, 0, 0, currentBitmap.getWidth(), currentBitmap.getHeight(), rm, true);
            if (rotated != null && rotated != currentBitmap) {
                Bitmap old = currentBitmap;
                currentBitmap = rotated;
                imageView.setImageBitmap(currentBitmap);
                fitToScreen();
                updateInfo(currentBitmap);
                // recycle old if different
                try { if (old != null && !old.isRecycled()) old.recycle(); } catch (Throwable ignored) { }
            }
        } catch (Throwable t) {
            DialogFactory.showError(this, getString(R.string.err_open_file));
        }
    }

    private void load(final File file) {
        statusView.setVisibility(View.VISIBLE);
        statusView.setText(R.string.loading);

        // Prefer native bitmap viewer (supports rotate/real zoom/pan).
        webView.setVisibility(View.GONE);
        imageView.setVisibility(View.VISIBLE);
        if (loadTask != null) loadTask.cancel(true);
        loadTask = new LoadTask();
        loadTask.execute(file.getAbsolutePath());
    }

    private void showMoreMenu() {
        if (currentFile == null) return;
        String[] items = new String[] {
                getString(R.string.action_share),
                getString(R.string.action_open_with),
                getString(R.string.action_properties),
                getString(R.string.action_delete)
        };
        new AlertDialog.Builder(this)
                .setTitle(currentFile.getName())
                .setItems(items, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        if (which == 0) shareCurrent();
                        else if (which == 1) openWithCurrent();
                        else if (which == 2) showProps();
                        else if (which == 3) confirmDelete();
                    }
                })
                .show();
    }

    private void shareCurrent() {
        try {
            if (currentFile == null) return;
            ArrayList<File> list = new ArrayList<File>();
            list.add(currentFile);
            ArrayList<Uri> uris = ShareUtils.urisForFiles(this, list);
            if (uris.isEmpty()) return;
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType(MimeTypeResolver.forName(currentFile.getName()));
            i.putExtra(Intent.EXTRA_STREAM, uris.get(0));
            ShareUtils.grantRead(i);
            startActivity(Intent.createChooser(i, getString(R.string.action_share)));
        } catch (Throwable t) {
            DialogFactory.showError(this, getString(R.string.open_failed));
        }
    }

    private void openWithCurrent() {
        try {
            if (currentFile == null) return;
            Uri uri = ShareUtils.uriForFile(this, currentFile);
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(uri, MimeTypeResolver.forName(currentFile.getName()));
            ShareUtils.grantRead(i);
            startActivity(Intent.createChooser(i, getString(R.string.action_open_with)));
        } catch (Throwable t) {
            DialogFactory.showError(this, getString(R.string.no_app_found));
        }
    }

    private void showProps() {
        if (currentFile == null) return;
        StringBuilder sb = new StringBuilder();
        sb.append(getString(R.string.props_name)).append(": ").append(currentFile.getName()).append("\n");
        sb.append(getString(R.string.props_path)).append(": ").append(currentFile.getAbsolutePath()).append("\n");
        sb.append(getString(R.string.props_size)).append(": ").append(FileFormatUtils.formatSize(currentFile.length())).append("\n");
        if (currentBitmap != null) {
            sb.append(getString(R.string.props_type)).append(": ").append(currentBitmap.getWidth()).append(" x ").append(currentBitmap.getHeight()).append("\n");
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.action_properties)
                .setMessage(sb.toString())
                .setPositiveButton(R.string.ok, null)
                .show();
    }

    private void confirmDelete() {
        if (currentFile == null) return;
        final File target = currentFile;
        new AlertDialog.Builder(this)
                .setTitle(R.string.action_delete)
                .setMessage(getString(R.string.confirm_delete_message) + "\n" + target.getName())
                .setPositiveButton(R.string.yes, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        boolean ok = false;
                        try { ok = target.delete(); } catch (Throwable ignored) { ok = false; }
                        if (!ok) {
                            DialogFactory.showError(ImageViewerActivity.this, getString(R.string.delete_failed));
                            return;
                        }
                        DialogFactory.toast(ImageViewerActivity.this, R.string.delete_done);
                        // remove from list
                        int removed = index;
                        images.remove(index);
                        if (images.isEmpty()) { finish(); return; }
                        if (removed >= images.size()) removed = images.size() - 1;
                        index = removed;
                        loadCurrent();
                    }
                })
                .setNegativeButton(R.string.no, null)
                .show();
    }

    @Override
    protected void onDestroy() {
        if (loadTask != null) loadTask.cancel(true);
        if (webView != null) {
            try { webView.stopLoading(); webView.destroy(); } catch (Throwable ignored) { }
        }
        try { if (currentBitmap != null && !currentBitmap.isRecycled()) currentBitmap.recycle(); } catch (Throwable ignored) { }
        super.onDestroy();
    }

    private class LoadTask extends AsyncTask<String, Void, Object[]> {
        @Override
        protected Object[] doInBackground(String... params) {
            try {
                String path = params != null && params.length > 0 ? params[0] : null;
                if (path == null) return new Object[] { null, "No file" };
                BitmapFactory.Options bounds = new BitmapFactory.Options();
                bounds.inJustDecodeBounds = true;
                BitmapFactory.decodeFile(path, bounds);
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                    return new Object[] { null, "Invalid image" };
                }
                int max = 1280; // safe for 512MB / Kindle Fire 1st gen
                int sample = 1;
                int maxDim = Math.max(bounds.outWidth, bounds.outHeight);
                while ((maxDim / sample) > max) {
                    sample *= 2;
                    if (sample > 64) break;
                }
                BitmapFactory.Options opts = new BitmapFactory.Options();
                opts.inSampleSize = sample;
                opts.inPreferredConfig = Bitmap.Config.RGB_565;
                opts.inPurgeable = true;
                opts.inInputShareable = true;
                Bitmap bmp = BitmapFactory.decodeFile(path, opts);
                if (bmp == null) return new Object[] { null, "Decode failed" };
                return new Object[] { bmp, Integer.valueOf(bounds.outWidth), Integer.valueOf(bounds.outHeight), null };
            } catch (OutOfMemoryError oom) {
                System.gc();
                return new Object[] { null, null, null, "OOM" };
            } catch (Throwable t) {
                return new Object[] { null, null, null, String.valueOf(t.getMessage()) };
            }
        }

        @Override
        protected void onPostExecute(Object[] result) {
            if (isFinishing()) return;
            if (result == null || result.length < 4 || result[3] != null || result[0] == null) {
                statusView.setVisibility(View.VISIBLE);
                statusView.setText(R.string.err_open_file);
                return;
            }
            Bitmap bmp = (Bitmap) result[0];
            try {
                if (currentBitmap != null && currentBitmap != bmp && !currentBitmap.isRecycled()) {
                    currentBitmap.recycle();
                }
            } catch (Throwable ignored) { }
            currentBitmap = bmp;
            imageView.setImageBitmap(bmp);
            statusView.setVisibility(View.GONE);
            imageView.post(new Runnable() {
                @Override
                public void run() {
                    fitToScreen();
                    updateInfo(currentBitmap);
                }
            });
        }
    }
}
