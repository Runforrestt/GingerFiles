package com.cleanexplorer.filemanager.provider;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.UriMatcher;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import android.webkit.MimeTypeMap;

import java.io.File;
import java.io.FileNotFoundException;
import java.util.List;
import java.util.Locale;

/** Minimal FileProvider-like ContentProvider for API 10+ without AndroidX. Exposes files via content:// URIs so modern Android versions ... */
public class AppFileProvider extends ContentProvider {

    private static final int CODE_FILE = 1;
    private static final int CODE_SHARE = 2;
    private static final UriMatcher MATCHER = new UriMatcher(UriMatcher.NO_MATCH);

    private String authority;
    private File shareRoot;

    @Override
    public boolean onCreate() {
        try {
            authority = getContext().getPackageName() + ".fileprovider";
            MATCHER.addURI(authority, "file/*", CODE_FILE);
            // Allow nested paths: match "file" and then resolve remaining path manually.
            MATCHER.addURI(authority, "file", CODE_FILE);
            MATCHER.addURI(authority, "share/*", CODE_SHARE);
            File cache = getContext().getCacheDir();
            shareRoot = new File(cache, "share");
            if (!shareRoot.exists()) //noinspection ResultOfMethodCallIgnored
                shareRoot.mkdirs();
        } catch (Throwable ignored) {
        }
        return true;
    }

    public static Uri getUriForFile(android.content.Context context, File file) {
        String authority = context.getPackageName() + ".fileprovider";
        String abs = file.getAbsolutePath();
        Uri.Builder b = new Uri.Builder().scheme("content").authority(authority).appendPath("file");
        String p = abs;
        if (p == null) p = "";
        while (p.startsWith("/")) p = p.substring(1);
        if (p.length() == 0) {
            b.appendPath("_root_");
        } else {
            String[] parts = p.split("/");
            for (int i = 0; i < parts.length; i++) {
                String part = parts[i];
                if (part == null || part.length() == 0) continue;
                b.appendPath(part);
            }
        }
        return b.build();
    }

    public static File getShareRoot(android.content.Context context) {
        File root = new File(context.getCacheDir(), "share");
        if (!root.exists()) //noinspection ResultOfMethodCallIgnored
            root.mkdirs();
        return root;
    }

    private File resolve(Uri uri) throws FileNotFoundException {
        if (uri == null) throw new FileNotFoundException("null uri");
        List<String> segments = uri.getPathSegments();
        if (segments == null || segments.isEmpty()) throw new FileNotFoundException("bad uri");

        String first = segments.get(0);
        if ("share".equals(first)) {
            // Legacy/cache copy mode: content://auth/share/<name>
            String name = uri.getLastPathSegment();
            if (name == null || name.length() == 0) throw new FileNotFoundException("bad uri");
            if (name.contains("/") || name.contains("\\") || name.contains("..")) {
                throw new FileNotFoundException("bad name");
            }
            File f = new File(shareRoot, name);
            return canonicalizeWithinRoot(f, shareRoot);
        }

        if ("file".equals(first)) {
            // content://auth/file/<absolute/path/segments>
            StringBuilder sb = new StringBuilder();
            for (int i = 1; i < segments.size(); i++) {
                String seg = segments.get(i);
                if (seg == null || seg.length() == 0) continue;
                if ("_root_".equals(seg) && segments.size() == 2) {
                    sb.append("/");
                    break;
                }
                sb.append('/').append(seg);
            }
            if (sb.length() == 0) throw new FileNotFoundException("empty path");
            File f = new File(sb.toString());
            File c;
            try {
                c = f.getCanonicalFile();
            } catch (Throwable t) {
                throw new FileNotFoundException("bad path");
            }
            if (!c.exists() || !c.isFile()) {
                // Let caller get a proper not-found; still return canonical file.
            }
            return c;
        }

        throw new FileNotFoundException("unsupported uri");
    }

    private File canonicalizeWithinRoot(File f, File root) throws FileNotFoundException {
        try {
            String rp = root.getCanonicalPath();
            String fp = f.getCanonicalPath();
            if (!fp.startsWith(rp)) throw new FileNotFoundException("escape");
            return new File(fp);
        } catch (FileNotFoundException e) {
            throw e;
        } catch (Throwable t) {
            throw new FileNotFoundException("bad path");
        }
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        File f = resolve(uri);
        if (!f.exists() || !f.isFile()) throw new FileNotFoundException("not found");
        int m = ParcelFileDescriptor.MODE_READ_ONLY;
        if (mode != null && (mode.contains("w") || mode.contains("+"))) {
            m = ParcelFileDescriptor.MODE_READ_WRITE;
        }
        return ParcelFileDescriptor.open(f, m);
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        File f;
        try {
            f = resolve(uri);
        } catch (FileNotFoundException e) {
            return null;
        }
        if (projection == null) {
            projection = new String[] { OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE };
        }
        String[] cols = new String[projection.length];
        Object[] vals = new Object[projection.length];
        int i = 0;
        for (String col : projection) {
            if (OpenableColumns.DISPLAY_NAME.equals(col)) {
                cols[i] = OpenableColumns.DISPLAY_NAME;
                vals[i] = f.getName();
                i++;
            } else if (OpenableColumns.SIZE.equals(col)) {
                cols[i] = OpenableColumns.SIZE;
                vals[i] = Long.valueOf(f.exists() ? f.length() : 0L);
                i++;
            } else {
                cols[i] = col;
                vals[i] = null;
                i++;
            }
        }
        MatrixCursor c = new MatrixCursor(cols, 1);
        c.addRow(vals);
        return c;
    }

    @Override
    public String getType(Uri uri) {
        try {
            File f = resolve(uri);
            String name = f.getName().toLowerCase(Locale.US);
            int dot = name.lastIndexOf('.');
            if (dot >= 0 && dot < name.length() - 1) {
                String ext = name.substring(dot + 1);
                String mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
                if (mime != null) return mime;
            }
        } catch (Throwable ignored) { }
        return "application/octet-stream";
    }

    @Override public Uri insert(Uri uri, ContentValues values) { return null; }
    @Override public int delete(Uri uri, String selection, String[] selectionArgs) { return 0; }
    @Override public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) { return 0; }
}
