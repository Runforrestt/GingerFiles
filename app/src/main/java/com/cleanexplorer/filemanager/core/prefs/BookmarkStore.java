package com.cleanexplorer.filemanager.core.prefs;

import android.content.Context;
import android.content.SharedPreferences;

import com.cleanexplorer.filemanager.core.model.Bookmark;

import java.util.ArrayList;
import java.util.List;

public class BookmarkStore {
    private static final String PREFS = "clean_explorer_bookmarks";
    private static final String KEY_COUNT = "count";
    private static final String KEY_NAME_PREFIX = "b_name_";
    private static final String KEY_PATH_PREFIX = "b_path_";

    private final SharedPreferences prefs;

    public BookmarkStore(Context context) {
        this.prefs = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public synchronized List<Bookmark> getAll() {
        int count = prefs.getInt(KEY_COUNT, 0);
        ArrayList<Bookmark> list = new ArrayList<Bookmark>(count);
        for (int i = 0; i < count; i++) {
            String name = prefs.getString(KEY_NAME_PREFIX + i, null);
            String path = prefs.getString(KEY_PATH_PREFIX + i, null);
            if (name != null && path != null && path.length() > 0) {
                list.add(new Bookmark(name, path));
            }
        }
        return list;
    }

    public synchronized boolean add(String name, String path) {
        if (path == null || path.trim().length() == 0) return false;
        List<Bookmark> all = getAll();
        for (int i = 0; i < all.size(); i++) {
            if (path.equals(all.get(i).path)) {
                return false;
            }
        }
        all.add(new Bookmark(name != null ? name : path, path));
        saveAll(all);
        return true;
    }

    public synchronized void remove(String path) {
        List<Bookmark> all = getAll();
        ArrayList<Bookmark> kept = new ArrayList<Bookmark>(all.size());
        for (int i = 0; i < all.size(); i++) {
            Bookmark b = all.get(i);
            if (!b.path.equals(path)) {
                kept.add(b);
            }
        }
        saveAll(kept);
    }

    private void saveAll(List<Bookmark> list) {
        SharedPreferences.Editor editor = prefs.edit();
        // Clear old keys (simple and safe for small lists).
        int oldCount = prefs.getInt(KEY_COUNT, 0);
        for (int i = 0; i < oldCount; i++) {
            editor.remove(KEY_NAME_PREFIX + i);
            editor.remove(KEY_PATH_PREFIX + i);
        }
        editor.putInt(KEY_COUNT, list.size());
        for (int i = 0; i < list.size(); i++) {
            Bookmark b = list.get(i);
            editor.putString(KEY_NAME_PREFIX + i, b.name);
            editor.putString(KEY_PATH_PREFIX + i, b.path);
        }
        editor.commit();
    }
}
