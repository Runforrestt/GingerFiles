package com.cleanexplorer.filemanager.core.prefs;

import android.content.Context;
import android.content.SharedPreferences;

import com.cleanexplorer.filemanager.core.model.SortOption;

public class AppPreferences {
    private static final String PREFS = "clean_explorer_prefs";
    private static final String KEY_SHOW_HIDDEN = "show_hidden";
    private static final String KEY_SORT = "sort";
    private static final String KEY_ASCENDING = "ascending";
    private static final String KEY_THEME = "theme";
    private static final String KEY_START_DIR = "start_dir";
    private static final String KEY_ROOT_MODE = "root_mode";
    private static final String KEY_VIEW_MODE = "view_mode";
    private static final String KEY_EBOOK_FONT = "ebook_font";
    private static final String KEY_EBOOK_NIGHT = "ebook_night";

    // FTP
    private static final String KEY_FTP_PORT = "ftp_port";
    private static final String KEY_FTP_USER = "ftp_user";
    private static final String KEY_FTP_PASS = "ftp_pass";
    private static final String KEY_FTP_ANON = "ftp_anon";
    private static final String KEY_FTP_ROOT = "ftp_root";

    public static final String THEME_LIGHT = "light";
    public static final String THEME_DARK = "dark";

    public static final int VIEW_LIST = 0;
    public static final int VIEW_GRID = 1;

    private final SharedPreferences prefs;

    public AppPreferences(Context context) {
        this.prefs = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public boolean isShowHidden() {
        return prefs.getBoolean(KEY_SHOW_HIDDEN, false);
    }

    public void setShowHidden(boolean value) {
        prefs.edit().putBoolean(KEY_SHOW_HIDDEN, value).commit();
    }

    public SortOption getSortOption() {
        String field = prefs.getString(KEY_SORT, "name");
        boolean asc = prefs.getBoolean(KEY_ASCENDING, true);
        SortOption base = SortOption.fromString(field);
        return new SortOption(base.field, asc);
    }

    public void setSortOption(SortOption option) {
        prefs.edit()
                .putString(KEY_SORT, option.toStringValue())
                .putBoolean(KEY_ASCENDING, option.ascending)
                .commit();
    }

    public String getTheme() {
        return prefs.getString(KEY_THEME, THEME_LIGHT);
    }

    public void setTheme(String theme) {
        prefs.edit().putString(KEY_THEME, theme).commit();
    }

    public boolean isDarkTheme() {
        return true;
    }

    public String getStartDir() {
        return prefs.getString(KEY_START_DIR, "");
    }

    public void setStartDir(String path) {
        prefs.edit().putString(KEY_START_DIR, path == null ? "" : path).commit();
    }

    public boolean isRootModeEnabled() {
        return prefs.getBoolean(KEY_ROOT_MODE, false);
    }

    public void setRootModeEnabled(boolean value) {
        prefs.edit().putBoolean(KEY_ROOT_MODE, value).commit();
    }

    public int getViewMode() {
        return prefs.getInt(KEY_VIEW_MODE, VIEW_LIST);
    }

    public void setViewMode(int mode) {
        prefs.edit().putInt(KEY_VIEW_MODE, mode).commit();
    }

    public int getEbookFontSize() {
        int v = prefs.getInt(KEY_EBOOK_FONT, 16);
        if (v < 12) v = 12;
        if (v > 30) v = 30;
        return v;
    }

    public void setEbookFontSize(int size) {
        if (size < 12) size = 12;
        if (size > 30) size = 30;
        prefs.edit().putInt(KEY_EBOOK_FONT, size).commit();
    }

    public boolean isEbookNightMode() {
        return prefs.getBoolean(KEY_EBOOK_NIGHT, true);
    }

    public void setEbookNightMode(boolean night) {
        prefs.edit().putBoolean(KEY_EBOOK_NIGHT, night).commit();
    }

    public int getEbookLastChapter(String key) {
        if (key == null) return 0;
        return prefs.getInt("ebook_ch_" + key, 0);
    }

    public void setEbookLastChapter(String key, int chapter) {
        if (key == null) return;
        prefs.edit().putInt("ebook_ch_" + key, chapter).commit();
    }

    public float getEbookLastScroll(String key) {
        if (key == null) return 0f;
        return prefs.getFloat("ebook_sc_" + key, 0f);
    }

    public void setEbookLastScroll(String key, float scroll) {
        if (key == null) return;
        prefs.edit().putFloat("ebook_sc_" + key, scroll).commit();
    }

    public int getFtpPort() {
        int v = prefs.getInt(KEY_FTP_PORT, 2121);
        if (v < 1024 || v > 65535) v = 2121;
        return v;
    }
    public void setFtpPort(int port) {
        if (port < 1024 || port > 65535) port = 2121;
        prefs.edit().putInt(KEY_FTP_PORT, port).commit();
    }
    public String getFtpUser() {
        String v = prefs.getString(KEY_FTP_USER, "ftp");
        if (v == null || v.trim().length() == 0) v = "ftp";
        return v;
    }
    public void setFtpUser(String v) { prefs.edit().putString(KEY_FTP_USER, v == null ? "" : v.trim()).commit(); }
    public String getFtpPass() {
        // Default: no password (and anonymous disabled by default only if user sets one).
        String v = prefs.getString(KEY_FTP_PASS, "");
        if (v == null) v = "";
        return v;
    }
    public void setFtpPass(String v) { prefs.edit().putString(KEY_FTP_PASS, v == null ? "" : v).commit(); }
    public boolean isFtpAnonymous() { return prefs.getBoolean(KEY_FTP_ANON, true); }
    public void setFtpAnonymous(boolean v) { prefs.edit().putBoolean(KEY_FTP_ANON, v).commit(); }
    public String getFtpRoot() { return prefs.getString(KEY_FTP_ROOT, ""); }
    public void setFtpRoot(String v) { prefs.edit().putString(KEY_FTP_ROOT, v == null ? "" : v).commit(); }
}
