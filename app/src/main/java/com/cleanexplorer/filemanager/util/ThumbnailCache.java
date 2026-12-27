package com.cleanexplorer.filemanager.util;

import android.graphics.Bitmap;

import java.util.LinkedHashMap;
import java.util.Map;

/** Small LRU bitmap cache for image thumbnails. API 10 compatible. Bounded by entry count derived from available heap to avoid Dalvik OOM. */
public class ThumbnailCache {
    private final LinkedHashMap<String, Bitmap> map;
    private final int maxEntries;

    public ThumbnailCache(int maxEntries) {
        int byHeap = computeMaxEntriesByHeap();
        int requested = maxEntries > 0 ? maxEntries : byHeap;
        this.maxEntries = Math.max(16, Math.min(requested, byHeap));
        this.map = new LinkedHashMap<String, Bitmap>(this.maxEntries, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, Bitmap> eldest) {
                return size() > ThumbnailCache.this.maxEntries;
            }
        };
    }

    private static int computeMaxEntriesByHeap() {
        try {
            long max = Runtime.getRuntime().maxMemory();
            // ~12KB per 48x48 RGB_565 thumb as rough floor; keep cache small.
            // 1/32 of heap budgeted to thumbs, clamped.
            long budget = max / 32L;
            int entries = (int) (budget / (24L * 1024L));
            if (entries < 32) entries = 32;
            if (entries > 96) entries = 96;
            return entries;
        } catch (Throwable t) {
            return 64;
        }
    }

    public synchronized Bitmap get(String key) {
        if (key == null) return null;
        Bitmap b = map.get(key);
        if (b == null) return null;
        if (b.isRecycled()) {
            map.remove(key);
            return null;
        }
        return b;
    }

    public synchronized void put(String key, Bitmap bitmap) {
        if (key == null || bitmap == null || bitmap.isRecycled()) return;
        map.put(key, bitmap);
    }

    public synchronized void clear() {
        map.clear();
    }
}
