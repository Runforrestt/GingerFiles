package com.cleanexplorer.filemanager.core.task;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.os.AsyncTask;
import android.widget.ImageView;

import com.cleanexplorer.filemanager.util.ThumbnailCache;

import java.io.File;
import java.lang.ref.WeakReference;

public class ThumbnailLoadTask extends AsyncTask<Void, Void, Bitmap> {
    public static final int TYPE_IMAGE = 1;
    public static final int TYPE_APK = 2;

    private final Context appContext;
    private final String path;
    private final int targetSizePx;
    private final ThumbnailCache cache;
    private final WeakReference<ImageView> imageRef;
    private final String expectedTag;
    private final int type;

    public ThumbnailLoadTask(Context context, int type, String path, int targetSizePx, ThumbnailCache cache,
                             ImageView imageView, String expectedTag) {
        this.appContext = context.getApplicationContext();
        this.type = type;
        this.path = path;
        this.targetSizePx = targetSizePx;
        this.cache = cache;
        this.imageRef = new WeakReference<ImageView>(imageView);
        this.expectedTag = expectedTag;
    }

    @Override
    protected Bitmap doInBackground(Void... params) {
        if (isCancelled() || path == null) return null;
        String key = cacheKey();
        Bitmap cached = cache.get(key);
        if (cached != null) return cached;

        try {
            File f = new File(path);
            if (!f.exists() || !f.isFile()) return null;
            Bitmap bmp;
            if (type == TYPE_APK) {
                bmp = loadApkIcon();
            } else {
                bmp = loadImageThumb();
            }
            if (bmp != null) {
                cache.put(key, bmp);
            }
            return bmp;
        } catch (Throwable t) {
            return null;
        }
    }

    private String cacheKey() {
        return (type == TYPE_APK ? "apk:" : "img:") + path;
    }

    private Bitmap loadImageThumb() {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(path, bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            return null;
        }

        int sample = 1;
        int maxDim = Math.max(bounds.outWidth, bounds.outHeight);
        int target = targetSizePx > 0 ? targetSizePx : 96;
        while ((maxDim / sample) > target * 2) {
            sample *= 2;
            if (sample > 64) break;
        }

        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = sample;
        opts.inPreferredConfig = Bitmap.Config.RGB_565;
        return BitmapFactory.decodeFile(path, opts);
    }

    private Bitmap loadApkIcon() {
        try {
            PackageManager pm = appContext.getPackageManager();
            PackageInfo pi = pm.getPackageArchiveInfo(path, 0);
            if (pi == null || pi.applicationInfo == null) return null;
            ApplicationInfo ai = pi.applicationInfo;
            // Required for getPackageArchiveInfo to load resources from the APK.
            ai.sourceDir = path;
            ai.publicSourceDir = path;
            Drawable d = ai.loadIcon(pm);
            if (d == null) return null;
            return drawableToBitmap(d, targetSizePx > 0 ? targetSizePx : 96);
        } catch (Throwable t) {
            return null;
        }
    }

    private Bitmap drawableToBitmap(Drawable drawable, int size) {
        if (drawable instanceof BitmapDrawable) {
            Bitmap b = ((BitmapDrawable) drawable).getBitmap();
            if (b != null && !b.isRecycled()) {
                int w = b.getWidth();
                int h = b.getHeight();
                if (w > 0 && h > 0) {
                    if (w == size && h == size) return b;
                    try {
                        return Bitmap.createScaledBitmap(b, size, size, true);
                    } catch (Throwable t) {
                        return b;
                    }
                }
            }
        }
        int w = drawable.getIntrinsicWidth();
        int h = drawable.getIntrinsicHeight();
        if (w <= 0) w = size;
        if (h <= 0) h = size;
        // Scale down to target while keeping aspect.
        float scale = Math.min((float) size / (float) w, (float) size / (float) h);
        int bw = Math.max(1, (int) (w * scale));
        int bh = Math.max(1, (int) (h * scale));
        Bitmap bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bmp);
        drawable.setBounds(0, 0, bw, bh);
        drawable.draw(canvas);
        return bmp;
    }

    @Override
    protected void onPostExecute(Bitmap bitmap) {
        if (isCancelled() || bitmap == null) return;
        ImageView iv = imageRef.get();
        if (iv == null) return;
        Object tag = iv.getTag();
        if (expectedTag != null && expectedTag.equals(tag)) {
            iv.setImageBitmap(bitmap);
        }
    }
}
