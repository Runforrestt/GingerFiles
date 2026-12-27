package com.cleanexplorer.filemanager.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.os.AsyncTask;
import android.net.Uri;
import android.os.Bundle;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.ImageButton;
import android.widget.TextView;
import com.cleanexplorer.filemanager.R;
import com.cleanexplorer.filemanager.core.prefs.AppPreferences;
import com.cleanexplorer.filemanager.ui.dialog.DialogFactory;
import com.cleanexplorer.filemanager.util.IoUtils;
import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserFactory;
import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** Lightweight ebook viewer for Android 2.3.3. Supports: EPUB (spine/TOC), FB2, HTML/HTM/XHTML, TXT/LOG/MD/CSV/XML/JSON. */
public class EbookViewerActivity extends Activity {
    public static final String EXTRA_PATH = "extra_path";

    private static final int MAX_CHAPTER_BYTES = 900 * 1024;
    private static final int MAX_TEXT_BYTES = 768 * 1024;
    private static final int MAX_EPUB_TOTAL_INDEX_BYTES = 2 * 1024 * 1024;
    private static final int MAX_INLINE_IMAGE_BYTES = 180 * 1024;

    private static final class Chapter {
        String title;
        String href;      // epub entry name or synthetic id
        String content;   // preloaded content for non-epub
        Chapter(String title, String href, String content) {
            this.title = title;
            this.href = href;
            this.content = content;
        }
    }

    private static final class Book {
        String title;
        ArrayList<Chapter> chapters = new ArrayList<Chapter>();
        HashMap<String, String> epubManifestIdToHref = new HashMap<String, String>();
        HashMap<String, String> epubManifestIdToMedia = new HashMap<String, String>();
        String opfBaseDir = "";
    }

    private AppPreferences prefs;
    private boolean darkTheme;
    private boolean nightMode;
    private int fontSize;
    // Keep WebView as primary renderer (ZipFile + WebView, one chapter at a time).
    // On old Android (API 10 / Kindle Fire 1st gen) WebView can be unreliable, so we auto-fallback when needed.
    private boolean forceTextMode = false;
    private TextView titleView;
    private TextView statusView;
    private TextView chapterInfoView;
    private WebView webView;
    private View fallbackScroll;
    private TextView fallbackText;
    private android.widget.ImageView fallbackImage;
    private File file;
    private String bookKey;

    private LoadBookTask loadBookTask;
    private LoadChapterTask loadChapterTask;
    private Book book;
    private int chapterIndex = 0;
    private float pendingRestoreScroll = -1f;
    private GestureDetector pageGestureDetector;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        prefs = new AppPreferences(this);
        darkTheme = prefs.isDarkTheme();
        nightMode = prefs.isEbookNightMode();
        fontSize = prefs.getEbookFontSize();
        setTheme(darkTheme ? R.style.AppThemeDark : R.style.AppThemeLight);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_ebook_viewer);

        titleView = (TextView) findViewById(R.id.viewer_title);
        statusView = (TextView) findViewById(R.id.viewer_status);
        chapterInfoView = (TextView) findViewById(R.id.viewer_chapter_info);
        webView = (WebView) findViewById(R.id.viewer_webview);
        fallbackScroll = findViewById(R.id.viewer_fallback_scroll);
        fallbackText = (TextView) findViewById(R.id.viewer_fallback_text);
        fallbackImage = (android.widget.ImageView) findViewById(R.id.viewer_fallback_image);

        ImageButton btnBack = (ImageButton) findViewById(R.id.btn_back);
        ImageButton btnPrev = (ImageButton) findViewById(R.id.btn_prev);
        ImageButton btnNext = (ImageButton) findViewById(R.id.btn_next);
        ImageButton btnToc = (ImageButton) findViewById(R.id.btn_toc);
        View btnFontUp = findViewById(R.id.btn_font_up);
        View btnFontDown = findViewById(R.id.btn_font_down);
        ImageButton btnTheme = (ImageButton) findViewById(R.id.btn_theme);

        btnBack.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        btnPrev.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openChapter(chapterIndex - 1, true); }
        });
        btnNext.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openChapter(chapterIndex + 1, true); }
        });
        btnToc.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showToc(); }
        });
        btnFontUp.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { changeFont(2); }
        });
        btnFontDown.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { changeFont(-2); }
        });
        btnTheme.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { toggleNightMode(); }
        });
        btnTheme.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                forceTextMode = !forceTextMode;
                try {
                    android.widget.Toast.makeText(EbookViewerActivity.this,
                            forceTextMode ? "Modo texto" : "Modo WebView",
                            android.widget.Toast.LENGTH_SHORT).show();
                } catch (Throwable ignored) { }
                openChapter(chapterIndex, true);
                return true;
            }
        });

        applyTheme();
        setupWebView();
        setupPageSwipe();

        String path = getIntent() != null ? getIntent().getStringExtra(EXTRA_PATH) : null;
        if (path == null || path.trim().length() == 0) {
            DialogFactory.showError(this, getString(R.string.err_open_file));
            finish();
            return;
        }
        file = new File(path);
        bookKey = makeBookKey(file);
        titleView.setText(file.getName());
        chapterIndex = prefs.getEbookLastChapter(bookKey);
        pendingRestoreScroll = prefs.getEbookLastScroll(bookKey);
        loadBook();
    }

    private void applyTheme() {
        int bg = getResources().getColor(nightMode ? R.color.gb_bg_main : R.color.gb_white);
        int secondary = getResources().getColor(R.color.gb_text_dim);
        findViewById(R.id.viewer_root).setBackgroundColor(getResources().getColor(R.color.gb_bg_main));
        findViewById(R.id.viewer_header).setBackgroundResource(R.drawable.title_bar_background);
        findViewById(R.id.viewer_bottom_bar).setBackgroundResource(R.drawable.bg_bottom_bar);
        statusView.setTextColor(secondary);
        statusView.setBackgroundColor(getResources().getColor(R.color.gb_panel_alt));
        chapterInfoView.setTextColor(getResources().getColor(R.color.gb_text_dim2));
        webView.setBackgroundColor(bg);
        if (fallbackScroll != null) fallbackScroll.setBackgroundColor(bg);
        if (fallbackText != null) {
            fallbackText.setBackgroundColor(bg);
            fallbackText.setTextColor(getResources().getColor(nightMode ? R.color.gb_text : R.color.black));
            try { fallbackText.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, fontSize); } catch (Throwable ignored) { }
        }
    }

    private void setupWebView() {
        try {
            webView.setWebViewClient(new WebViewClient() {
                @Override
                public void onPageFinished(WebView view, String url) {
                    if (pendingRestoreScroll >= 0f) {
                        final float s = pendingRestoreScroll;
                        pendingRestoreScroll = -1f;
                        view.postDelayed(new Runnable() {
                            @Override
                            public void run() {
                                try {
                                    int h = (int) (webView.getContentHeight() * webView.getScale());
                                    int y = (int) (s * Math.max(0, h - webView.getHeight()));
                                    webView.scrollTo(0, Math.max(0, y));
                                } catch (Throwable ignored) { }
                            }
                        }, 150);
                    }
                }
            });
            WebSettings settings = webView.getSettings();
            settings.setJavaScriptEnabled(false);
            settings.setSupportZoom(true);
            settings.setBuiltInZoomControls(true);
            try { settings.setDisplayZoomControls(false); } catch (Throwable ignored) { }
            settings.setLoadWithOverviewMode(true);
            settings.setUseWideViewPort(true);
            // Must be enabled so we can load our own generated HTML from cache via file://.
            // JS is disabled and content is sanitized.
            settings.setAllowFileAccess(true);
            try { settings.setAllowContentAccess(true); } catch (Throwable ignored) { }
            try { settings.setBlockNetworkImage(true); } catch (Throwable ignored) { }
            try { settings.setBlockNetworkLoads(true); } catch (Throwable ignored) { }
            settings.setDefaultTextEncodingName("utf-8");
            settings.setDefaultFontSize(fontSize);
        } catch (Throwable ignored) {
        }
    }

    private void setupPageSwipe() {
        pageGestureDetector = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDown(MotionEvent e) {
                return false;
            }

            @Override
            public boolean onFling(MotionEvent e1, MotionEvent e2, float velocityX, float velocityY) {
                if (e1 == null || e2 == null) return false;
                float dx = e2.getX() - e1.getX();
                float dy = e2.getY() - e1.getY();
                if (Math.abs(dx) < 120) return false;
                if (Math.abs(dx) < Math.abs(dy) * 1.5f) return false;
                if (Math.abs(velocityX) < 120) return false;
                // Swipe left -> next page/chapter. Swipe right -> previous.
                if (dx < 0) openChapter(chapterIndex + 1, true);
                else openChapter(chapterIndex - 1, true);
                return true;
            }
        });

        View.OnTouchListener l = new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent event) {
                try {
                    if (pageGestureDetector != null) pageGestureDetector.onTouchEvent(event);
                } catch (Throwable ignored) { }
                return false; // don't block scrolling/clicks
            }
        };
        try { webView.setOnTouchListener(l); } catch (Throwable ignored) { }
        try { if (fallbackScroll != null) fallbackScroll.setOnTouchListener(l); } catch (Throwable ignored) { }
        try { if (fallbackText != null) fallbackText.setOnTouchListener(l); } catch (Throwable ignored) { }
        try { if (fallbackImage != null) fallbackImage.setOnTouchListener(l); } catch (Throwable ignored) { }
    }

    private void loadBook() {
        statusView.setVisibility(View.VISIBLE);
        statusView.setText(R.string.loading);
        loadBookTask = new LoadBookTask();
        loadBookTask.execute(file.getAbsolutePath());
    }

    private void changeFont(int delta) {
        saveReadingPosition();
        fontSize += delta;
        if (fontSize < 12) fontSize = 12;
        if (fontSize > 30) fontSize = 30;
        prefs.setEbookFontSize(fontSize);
        try { webView.getSettings().setDefaultFontSize(fontSize); } catch (Throwable ignored) { }
        try { if (fallbackText != null) fallbackText.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, fontSize); } catch (Throwable ignored) { }
        pendingRestoreScroll = prefs.getEbookLastScroll(bookKey);
        renderCurrentChapter(false);
    }

    private void toggleNightMode() {
        saveReadingPosition();
        nightMode = !nightMode;
        prefs.setEbookNightMode(nightMode);
        applyTheme();
        pendingRestoreScroll = prefs.getEbookLastScroll(bookKey);
        renderCurrentChapter(false);
    }

    private void showToc() {
        if (book == null || book.chapters.isEmpty()) {
            DialogFactory.toast(this, R.string.ebook_no_toc);
            return;
        }
        String[] items = new String[book.chapters.size()];
        for (int i = 0; i < book.chapters.size(); i++) {
            Chapter c = book.chapters.get(i);
            String t = c.title != null && c.title.trim().length() > 0 ? c.title : (getString(R.string.ebook_chapter, i + 1, book.chapters.size()));
            if (i == chapterIndex) t = "* " + t;
            items[i] = t;
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.ebook_toc)
                .setItems(items, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        openChapter(which, true);
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void openChapter(int index, boolean fromTop) {
        if (book == null || book.chapters.isEmpty()) return;
        if (index < 0 || index >= book.chapters.size()) return;
        saveReadingPosition();
        chapterIndex = index;
        prefs.setEbookLastChapter(bookKey, chapterIndex);
        if (fromTop) {
            pendingRestoreScroll = 0f;
            prefs.setEbookLastScroll(bookKey, 0f);
        }
        renderCurrentChapter(fromTop);
    }

    private void updateChapterInfo() {
        if (book == null || book.chapters.isEmpty()) {
            chapterInfoView.setText("");
            return;
        }
        int total = book.chapters.size();
        int cur = chapterIndex + 1;
        String name = book.chapters.get(chapterIndex).title;
        if (name == null || name.trim().length() == 0) name = getString(R.string.ebook_chapter, cur, total);
        chapterInfoView.setText(name + " (" + cur + "/" + total + ")");
    }

    private void renderCurrentChapter(boolean scrollTop) {
        if (book == null || book.chapters.isEmpty()) return;
        if (chapterIndex < 0) chapterIndex = 0;
        if (chapterIndex >= book.chapters.size()) chapterIndex = book.chapters.size() - 1;
        updateChapterInfo();
        Chapter ch = book.chapters.get(chapterIndex);
        if (ch.content != null) {
            showHtml(ch.content, scrollTop);
            return;
        }
        // Lazy-load EPUB chapter
        if (loadChapterTask != null) {
            loadChapterTask.cancel(true);
        }
        statusView.setVisibility(View.VISIBLE);
        statusView.setText(R.string.loading);
        loadChapterTask = new LoadChapterTask();
        loadChapterTask.execute(ch.href);
    }

    private void showHtml(String chapterHtml, final boolean scrollTop) {
        try { statusView.setVisibility(View.GONE); } catch (Throwable ignored) { }
        String safe = chapterHtml;
        if (safe == null) safe = "";

        String plainCheck = safe.replaceAll("(?is)<[^>]+>", " ").replace("&nbsp;", " ").trim();
        if (plainCheck.length() == 0) {
            safe = "<p>" + escapeHtml(getString(R.string.err_open_file)) + "</p>";
            plainCheck = safe.replaceAll("(?is)<[^>]+>", " ").trim();
        }

        // On very old Android (Kindle Fire 1st gen / API 10) WebView rendering is unreliable
        // for many EPUB XHTMLs (blank/black). Default to native text+image renderer there.
        if (forceTextMode || !webViewAvailable() || android.os.Build.VERSION.SDK_INT <= 10) {
            showAsText(safe, scrollTop);
            return;
        }

        // Try WebView render, but also keep a text fallback ready.
        try {
            if (fallbackScroll != null) fallbackScroll.setVisibility(View.GONE);
            webView.setVisibility(View.VISIBLE);
        } catch (Throwable ignored) { }

        String title = "";
        try { title = book != null ? book.title : (file != null ? file.getName() : ""); } catch (Throwable ignored) { title = ""; }
        String doc = wrapHtml(title, safe);
        final String finalDoc = doc;

        boolean loaded = false;
        // 1) file:// cache (works on some devices)
        try {
            File cacheDir = getCacheDir();
            if (cacheDir != null) {
                if (!cacheDir.exists()) //noinspection ResultOfMethodCallIgnored
                    cacheDir.mkdirs();
                File tmp = new File(cacheDir, "ebook_render.html");
                java.io.FileOutputStream fos = null;
                try {
                    fos = new java.io.FileOutputStream(tmp);
                    fos.write(finalDoc.getBytes("UTF-8"));
                    fos.flush();
                } finally {
                    IoUtils.closeQuietly(fos);
                }
                webView.loadUrl(Uri.fromFile(tmp).toString());
                loaded = true;
            }
        } catch (Throwable ignored) { }

        // 2) loadDataWithBaseURL
        if (!loaded) {
            try {
                webView.loadDataWithBaseURL("http://localhost/", finalDoc, "text/html", "utf-8", null);
                loaded = true;
            } catch (Throwable ignored) { }
        }
        // 3) legacy loadData (escaped)
        if (!loaded) {
            try {
                webView.loadDataWithBaseURL(null, finalDoc, "text/html", "utf-8", null);
                loaded = true;
            } catch (Throwable ignored) { }
        }
        // 4) last resort: plain text mode (always works)
        if (!loaded) {
            showAsText(safe, scrollTop);
            return;
        }

        // Safety: on Android 2.3 some WebViews show blank but report no exception.
        // Auto-fallback to native text renderer when content height stays at 0.
        final String safeForFallback = safe;
        final boolean scrollTopFinal = scrollTop;
        webView.postDelayed(new Runnable() {
            @Override public void run() {
                try {
                    // Only fallback if webview is still visible.
                    if (fallbackScroll != null && fallbackScroll.getVisibility() == View.VISIBLE) return;
                    int h = webView.getContentHeight();
                    float scale = 1f;
                    try { scale = webView.getScale(); } catch (Throwable ignored) { scale = 1f; }
                    int scaledH = (int) (h * scale);
                    if (scaledH <= 8) {
                        forceTextMode = true; // persist for this session on unreliable WebView
                        showAsText(safeForFallback, scrollTopFinal);
                    }
                } catch (Throwable ignored) { }
            }
        }, (android.os.Build.VERSION.SDK_INT <= 10) ? 1200 : 900);

        if (scrollTop) {
            webView.postDelayed(new Runnable() {
                @Override public void run() {
                    try { webView.scrollTo(0, 0); } catch (Throwable ignored) {}
                }
            }, 100);
        }
    }

    private boolean webViewAvailable() {
        try {
            return webView != null;
        } catch (Throwable t) {
            return false;
        }
    }

    private void showAsText(String htmlOrText, boolean scrollTop) {
        try {
            if (webView != null) webView.setVisibility(View.GONE);
            if (fallbackScroll != null) fallbackScroll.setVisibility(View.VISIBLE);
            if (fallbackText == null) return;

            int bg = getResources().getColor(nightMode ? R.color.gb_bg_main : R.color.gb_white);
            int fg = getResources().getColor(nightMode ? R.color.gb_text : R.color.black);
            if (fallbackScroll != null) fallbackScroll.setBackgroundColor(bg);
            fallbackText.setBackgroundColor(bg);
            fallbackText.setTextColor(fg);
            fallbackText.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, fontSize);

            CharSequence text = formatReadableText(htmlOrText);
            fallbackText.setText(text);
            fallbackText.setVisibility((text == null || text.toString().trim().length() == 0) ? View.GONE : View.VISIBLE);

            // If chapter is image-only (common cover.xhtml with SVG/image), show the image natively.
            bindFallbackImage(htmlOrText);

            if (scrollTop && fallbackScroll != null) {
                fallbackScroll.post(new Runnable() {
                    @Override public void run() {
                        try { ((android.widget.ScrollView) fallbackScroll).scrollTo(0, 0); } catch (Throwable ignored) { }
                    }
                });
            } else if (pendingRestoreScroll >= 0f && fallbackScroll != null) {
                final float ratio = pendingRestoreScroll;
                pendingRestoreScroll = -1f;
                fallbackScroll.postDelayed(new Runnable() {
                    @Override public void run() {
                        try {
                            android.widget.ScrollView sv = (android.widget.ScrollView) fallbackScroll;
                            View child = sv.getChildAt(0);
                            if (child == null) return;
                            int max = Math.max(0, child.getHeight() - sv.getHeight());
                            sv.scrollTo(0, (int) (max * ratio));
                        } catch (Throwable ignored) { }
                    }
                }, 120);
            }
        } catch (Throwable t) {
            // absolute last resort
            try {
                if (fallbackText != null) fallbackText.setText(String.valueOf(htmlOrText));
            } catch (Throwable ignored) { }
        }
    }

    private void bindFallbackImage(String html) {
        if (fallbackImage == null) return;
        try {
            fallbackImage.setImageDrawable(null);
            fallbackImage.setVisibility(View.GONE);
        } catch (Throwable ignored) { }

        if (html == null || file == null) return;
        try {
            // Look for image references in html (img/src, xlink:href, svg image)
            String lower = html.toLowerCase(Locale.US);
            String src = null;
            String[] markers = new String[] {"xlink:href=\"", "xlink:href='", "src=\"", "src='"};
            for (int i = 0; i < markers.length; i++) {
                String m = markers[i];
                int p = lower.indexOf(m);
                if (p >= 0) {
                    int start = p + m.length();
                    char q = m.charAt(m.length() - 1);
                    int end = html.indexOf(q, start);
                    if (end > start) {
                        String cand = html.substring(start, end).trim();
                        if (cand.length() > 0 && !cand.startsWith("data:")) {
                            String lc = cand.toLowerCase(Locale.US);
                            if (lc.endsWith(".jpg") || lc.endsWith(".jpeg") || lc.endsWith(".png") || lc.endsWith(".gif") || lc.endsWith(".webp")) {
                                src = cand;
                                break;
                            }
                        }
                    }
                }
            }
            if (src == null) return;

            Chapter ch = (book != null && chapterIndex >= 0 && chapterIndex < book.chapters.size()) ? book.chapters.get(chapterIndex) : null;
            String baseDir = "";
            if (ch != null && ch.href != null) baseDir = baseDirOf(normalizeZipName(stripFragment(decodeHref(ch.href))));
            String resolved = resolveEpubPath(baseDir, src);
            byte[] data = readZipEntryBytes(file, resolved, 1024 * 1024);
            if (data == null || data.length == 0) return;
            android.graphics.BitmapFactory.Options opts = new android.graphics.BitmapFactory.Options();
            opts.inPreferredConfig = android.graphics.Bitmap.Config.RGB_565;
            // Decode bounds first
            android.graphics.BitmapFactory.Options bounds = new android.graphics.BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            android.graphics.BitmapFactory.decodeByteArray(data, 0, data.length, bounds);
            int sample = 1;
            int maxDim = Math.max(bounds.outWidth, bounds.outHeight);
            while ((maxDim / sample) > 1200) { sample *= 2; if (sample > 16) break; }
            opts.inSampleSize = sample;
            android.graphics.Bitmap bmp = android.graphics.BitmapFactory.decodeByteArray(data, 0, data.length, opts);
            if (bmp == null) return;
            fallbackImage.setImageBitmap(bmp);
            fallbackImage.setVisibility(View.VISIBLE);
        } catch (Throwable ignored) { }
    }

    private CharSequence formatReadableText(String html) {
        if (html == null) return "";
        String s = html;
        // Basic HTML -> readable plain text preserving paragraphs.
        s = s.replaceAll("(?is)<(script|style|head)[^>]*>.*?</\\1>", " ");
        s = s.replaceAll("(?is)<br\\s*/?>", "\n");
        s = s.replaceAll("(?is)</p\\s*>", "\n\n");
        s = s.replaceAll("(?is)</div\\s*>", "\n\n");
        s = s.replaceAll("(?is)</h[1-6]\\s*>", "\n\n");
        s = s.replaceAll("(?is)<li[^>]*>", "\n• ");
        s = s.replaceAll("(?is)</li\\s*>", "\n");
        s = s.replaceAll("(?is)<tr[^>]*>", "\n");
        s = s.replaceAll("(?is)<td[^>]*>", "  ");
        s = s.replaceAll("(?is)<[^>]+>", " ");
        s = decodeXmlEntities(s);
        s = s.replace("\u00A0", " ");
        // normalize whitespace but keep blank lines
        String[] lines = s.split("\\r?\\n");
        StringBuilder out = new StringBuilder();
        int blank = 0;
        for (int i = 0; i < lines.length; i++) {
            String line = normalizeWhitespace(lines[i]);
            if (line.length() == 0) {
                blank++;
                if (blank <= 1) out.append("\n\n");
            } else {
                blank = 0;
                if (out.length() > 0 && out.charAt(out.length() - 1) != '\n') out.append("\n");
                out.append(line);
            }
        }
        String result = out.toString().trim();
        if (result.length() == 0) return "";
        return result;
    }

    private void saveReadingPosition() {
        try {
            if (bookKey == null) return;
            float ratio = 0f;
            boolean got = false;
            if (fallbackScroll != null && fallbackScroll.getVisibility() == View.VISIBLE) {
                android.widget.ScrollView sv = (android.widget.ScrollView) fallbackScroll;
                View child = sv.getChildAt(0);
                if (child != null) {
                    int max = Math.max(1, child.getHeight() - sv.getHeight());
                    ratio = (float) sv.getScrollY() / (float) max;
                    got = true;
                }
            }
            if (!got && webView != null) {
                int contentH = (int) (webView.getContentHeight() * webView.getScale());
                int viewH = webView.getHeight();
                int max = Math.max(1, contentH - viewH);
                ratio = (float) webView.getScrollY() / (float) max;
                got = true;
            }
            if (!got) return;
            if (ratio < 0f) ratio = 0f;
            if (ratio > 1f) ratio = 1f;
            prefs.setEbookLastChapter(bookKey, chapterIndex);
            prefs.setEbookLastScroll(bookKey, ratio);
        } catch (Throwable ignored) { }
    }

    @Override
    protected void onPause() {
        saveReadingPosition();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        saveReadingPosition();
        if (loadBookTask != null) loadBookTask.cancel(true);
        if (loadChapterTask != null) loadChapterTask.cancel(true);
        try {
            if (fallbackImage != null) {
                android.graphics.drawable.Drawable d = fallbackImage.getDrawable();
                fallbackImage.setImageDrawable(null);
                if (d instanceof android.graphics.drawable.BitmapDrawable) {
                    android.graphics.Bitmap b = ((android.graphics.drawable.BitmapDrawable) d).getBitmap();
                    if (b != null && !b.isRecycled()) b.recycle();
                }
            }
        } catch (Throwable ignored) { }
        if (webView != null) {
            try {
                webView.stopLoading();
                webView.loadUrl("about:blank");
                webView.clearHistory();
                webView.removeAllViews();
                webView.destroy();
            } catch (Throwable ignored) { }
        }
        super.onDestroy();
    }

    // -------------------- Async tasks --------------------

    private class LoadBookTask extends AsyncTask<String, Void, Object[]> {
        @Override
        protected Object[] doInBackground(String... params) {
            try {
                String path = params != null && params.length > 0 ? params[0] : null;
                if (path == null) return new Object[] { null, "No file" };
                File f = new File(path);
                if (!f.exists() || !f.isFile()) return new Object[] { null, "File not found" };
                String lower = f.getName().toLowerCase(Locale.US);
                Book b;
                if (lower.endsWith(".epub")) {
                    b = loadEpubBook(f);
                } else if (lower.endsWith(".fb2")) {
                    b = loadFb2Book(f);
                } else if (lower.endsWith(".html") || lower.endsWith(".htm") || lower.endsWith(".xhtml")) {
                    b = loadHtmlBook(f);
                } else if (lower.endsWith(".mobi") || lower.endsWith(".azw") || lower.endsWith(".azw3") || lower.endsWith(".prc")) {
                    return new Object[] { null, "MOBI/AZW format is not supported internally on this device. Please open with an external reader." };
                } else {
                    b = loadTextBook(f);
                }
                if (b == null || b.chapters.isEmpty()) return new Object[] { null, "No readable content" };
                return new Object[] { b, null };
            } catch (Throwable t) {
                return new Object[] { null, String.valueOf(t.getMessage()) };
            }
        }

        @Override
        protected void onPostExecute(Object[] result) {
            if (isFinishing()) return;
            if (result == null || result[1] != null) {
                statusView.setVisibility(View.VISIBLE);
                statusView.setText(R.string.err_open_file);
                String msg = result != null && result[1] != null ? String.valueOf(result[1]) : "";
                DialogFactory.showError(EbookViewerActivity.this, getString(R.string.err_open_file) + (msg.length() > 0 ? "\n" + msg : ""));
                return;
            }
            book = (Book) result[0];
            if (book.title != null && book.title.trim().length() > 0) {
                titleView.setText(book.title);
            } else {
                titleView.setText(file.getName());
            }
            if (chapterIndex < 0) chapterIndex = 0;
            if (chapterIndex >= book.chapters.size()) chapterIndex = 0;
            // if we don't have a saved chapter, keep 0
            if (prefs.getEbookLastChapter(bookKey) >= 0 && prefs.getEbookLastChapter(bookKey) < book.chapters.size()) {
                chapterIndex = prefs.getEbookLastChapter(bookKey);
            } else {
                chapterIndex = 0;
                pendingRestoreScroll = -1f;
            }
            renderCurrentChapter(false);
        }
    }

    private class LoadChapterTask extends AsyncTask<String, Void, Object[]> {
        @Override
        protected Object[] doInBackground(String... params) {
            try {
                String href = params != null && params.length > 0 ? params[0] : null;
                if (href == null) return new Object[] { null, "Missing chapter" };
                String html = loadEpubChapterHtml(file, href);
                return new Object[] { html, null };
            } catch (Throwable t) {
                return new Object[] { null, String.valueOf(t.getMessage()) };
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
            String html = (String) result[0];
            if (html == null) html = "";
            // Do not cache full chapter HTML in memory on low-RAM devices (Kindle Fire / API 10).
            showHtml(html, false);
        }
    }

    // -------------------- Book loaders --------------------

    private Book loadTextBook(File f) throws Exception {
        Book b = new Book();
        b.title = stripExt(f.getName());
        String text = readTextFileSmart(f, MAX_TEXT_BYTES);
        b.chapters.add(new Chapter(b.title, "text", "<pre>" + escapeHtml(text) + "</pre>"));
        return b;
    }

    private Book loadHtmlBook(File f) throws Exception {
        Book b = new Book();
        b.title = stripExt(f.getName());
        String html = readTextFileSmart(f, MAX_CHAPTER_BYTES);
        String lower = html.toLowerCase(Locale.US);
        String title = extractHtmlTitle(html);
        if (title != null && title.trim().length() > 0) b.title = title;
        String body;
        if (lower.contains("<html") || lower.contains("<body")) {
            body = extractBody(html);
        } else {
            body = html;
        }
        b.chapters.add(new Chapter(b.title, "html", sanitizeHtml(body, "" , null)));
        return b;
    }

    private Book loadFb2Book(File f) throws Exception {
        String xml = readTextFileSmart(f, 2 * 1024 * 1024);
        Book b = new Book();
        b.title = stripExt(f.getName());
        try {
            XmlPullParserFactory factory = XmlPullParserFactory.newInstance();
            factory.setNamespaceAware(false);
            XmlPullParser parser = factory.newPullParser();
            parser.setInput(new StringReader(xml));

            boolean inBody = false;
            boolean inBinary = false;
            boolean inDescriptionTitle = false;
            boolean inSection = false;
            boolean inSectionTitle = false;
            boolean inParagraph = false;
            StringBuilder sectionHtml = new StringBuilder();
            StringBuilder sectionTitle = new StringBuilder();
            StringBuilder paragraph = new StringBuilder();
            StringBuilder descTitle = new StringBuilder();
            int bodyCount = 0;
            int sectionDepth = 0;

            int event = parser.getEventType();
            while (event != XmlPullParser.END_DOCUMENT) {
                String name = parser.getName();
                String local = name == null ? "" : name.toLowerCase(Locale.US);
                int colon = local.indexOf(':');
                if (colon >= 0) local = local.substring(colon + 1);

                if (event == XmlPullParser.START_TAG) {
                    if ("binary".equals(local)) inBinary = true;
                    if ("body".equals(local)) { inBody = true; bodyCount++; }
                    if (!inBinary && "book-title".equals(local)) inDescriptionTitle = true;
                    if (inBody && !inBinary) {
                        if ("section".equals(local)) {
                            sectionDepth++;
                            if (sectionDepth == 1) {
                                inSection = true;
                                sectionHtml.setLength(0);
                                sectionTitle.setLength(0);
                            }
                        } else if ("title".equals(local)) {
                            if (sectionDepth >= 1 && !inSectionTitle) {
                                inSectionTitle = true;
                                if (sectionDepth == 1) sectionTitle.setLength(0);
                            }
                            if (sectionDepth == 1) sectionHtml.append("<h3>");
                        } else if ("p".equals(local)) {
                            inParagraph = true;
                            paragraph.setLength(0);
                        } else if ("empty-line".equals(local)) {
                            sectionHtml.append("<br/>");
                        } else if ("subtitle".equals(local)) {
                            inParagraph = true;
                            paragraph.setLength(0);
                        } else if ("strong".equals(local) || "b".equals(local)) {
                            if (inParagraph) paragraph.append("<b>"); else sectionHtml.append("<b>");
                        } else if ("emphasis".equals(local) || "i".equals(local) || "em".equals(local)) {
                            if (inParagraph) paragraph.append("<i>"); else sectionHtml.append("<i>");
                        } else if ("a".equals(local)) {
                            // ignore href in lightweight mode
                        } else if ("image".equals(local)) {
                            // ignore inline binary refs in this lightweight pass
                        }
                    }
                } else if (event == XmlPullParser.TEXT) {
                    String text = parser.getText();
                    if (text != null) {
                        if (inDescriptionTitle) descTitle.append(text);
                        if (inBody && !inBinary) {
                            if (inParagraph) {
                                paragraph.append(escapeHtml(text));
                                if (inSectionTitle && sectionDepth == 1) sectionTitle.append(text);
                            } else if (inSectionTitle && sectionDepth == 1) {
                                // title text may come outside p
                                sectionTitle.append(text);
                                sectionHtml.append(escapeHtml(text));
                            } else {
                                // ignore loose body text outside p
                            }
                        }
                    }
                } else if (event == XmlPullParser.END_TAG) {
                    if ("binary".equals(local)) inBinary = false;
                    if ("book-title".equals(local)) inDescriptionTitle = false;
                    if (inBody && !inBinary) {
                        if ("p".equals(local) || "subtitle".equals(local)) {
                            if (inParagraph) {
                                String tag = "subtitle".equals(local) ? "h4" : "p";
                                sectionHtml.append("<").append(tag).append(">").append(paragraph.toString()).append("</").append(tag).append(">");
                                inParagraph = false;
                                paragraph.setLength(0);
                            }
                        } else if ("strong".equals(local) || "b".equals(local)) {
                            if (inParagraph) paragraph.append("</b>"); else sectionHtml.append("</b>");
                        } else if ("emphasis".equals(local) || "i".equals(local) || "em".equals(local)) {
                            if (inParagraph) paragraph.append("</i>"); else sectionHtml.append("</i>");
                        } else if ("title".equals(local)) {
                            if (sectionDepth >= 1) {
                                sectionHtml.append("</h3>");
                                inSectionTitle = false;
                            }
                        } else if ("section".equals(local)) {
                            if (sectionDepth == 1) {
                                String title = normalizeWhitespace(sectionTitle.toString());
                                if (title.length() == 0) title = getString(R.string.ebook_chapter, b.chapters.size() + 1, b.chapters.size() + 1);
                                String content = sectionHtml.toString().trim();
                                if (content.length() > 0) {
                                    b.chapters.add(new Chapter(title, "fb2_" + b.chapters.size(), content));
                                }
                                sectionHtml.setLength(0);
                                sectionTitle.setLength(0);
                                inSection = false;
                            }
                            if (sectionDepth > 0) sectionDepth--;
                        } else if ("body".equals(local)) {
                            inBody = false;
                            // Only parse first body (main), ignore notes body for simplicity
                            if (bodyCount >= 1) {
                                // keep parsing? we can break if chapters found and this was main body
                                if (!b.chapters.isEmpty()) break;
                            }
                        }
                    }
                }
                event = parser.next();
            }

            String dt = normalizeWhitespace(descTitle.toString());
            if (dt.length() > 0) b.title = dt;

            // Fallback: if no sections found, parse all <p> in body crudely
            if (b.chapters.isEmpty()) {
                String body = extractFb2BodyFallback(xml);
                b.chapters.add(new Chapter(b.title, "fb2_0", body));
            }
        } catch (Throwable t) {
            // Fallback: crude text strip
            String plain = xml.replaceAll("(?is)<binary[^>]*>.*?</binary>", "");
            plain = plain.replaceAll("(?is)<[^>]+>", " ");
            plain = normalizeWhitespace(plain);
            b.chapters.clear();
            b.chapters.add(new Chapter(b.title, "fb2_fallback", "<pre>" + escapeHtml(plain) + "</pre>"));
        }
        return b;
    }

    private String extractFb2BodyFallback(String xml) {
        try {
            String lower = xml.toLowerCase(Locale.US);
            int b = lower.indexOf("<body");
            if (b >= 0) {
                int gt = lower.indexOf('>', b);
                if (gt >= 0) b = gt + 1;
                int e = lower.indexOf("</body>", b);
                if (e < 0) e = xml.length();
                String body = xml.substring(b, e);
                body = body.replaceAll("(?is)<binary[^>]*>.*?</binary>", "");
                body = body.replaceAll("(?is)<title[^>]*>", "<h3>");
                body = body.replaceAll("(?is)</title>", "</h3>");
                body = body.replaceAll("(?is)<empty-line\\s*/?>", "<br/>");
                body = body.replaceAll("(?is)<p[^>]*>", "<p>");
                body = body.replaceAll("(?is)</p>", "</p>");
                // strip remaining tags except simple ones
                body = sanitizeHtml(body, "", null);
                if (body.trim().length() > 0) return body;
            }
        } catch (Throwable ignored) { }
        return "<p>No readable FB2 content.</p>";
    }

    private Book loadEpubBook(File f) throws Exception {
        Book b = new Book();
        b.title = stripExt(f.getName());

        HashMap<String, String> textEntries = new HashMap<String, String>();
        ZipInputStream zis = null;
        FileInputStream fis = null;
        BufferedInputStream bis = null;
        try {
            fis = new FileInputStream(f);
            bis = new BufferedInputStream(fis);
            zis = new ZipInputStream(bis);
            ZipEntry entry;
            int total = 0;
            while ((entry = zis.getNextEntry()) != null) {
                if (isCancelledTask()) throw new RuntimeException("Cancelled");
                String name = entry.getName();
                if (name == null || entry.isDirectory()) { zis.closeEntry(); continue; }
                String lower = name.toLowerCase(Locale.US);
                boolean wanted = lower.equals("mimetype")
                        || lower.endsWith(".opf")
                        || lower.endsWith(".ncx")
                        || lower.endsWith(".html") || lower.endsWith(".xhtml") || lower.endsWith(".htm")
                        || lower.endsWith(".xml");
                if (!wanted) { zis.closeEntry(); continue; }
                int limit = lower.endsWith(".opf") || lower.endsWith(".ncx") || lower.endsWith("container.xml") ? 512 * 1024 : 300 * 1024;
                // don't preload large chapter bodies now; only structural files. Chapters loaded lazily.
                boolean structural = lower.equals("mimetype") || lower.endsWith(".opf") || lower.endsWith(".ncx") || lower.endsWith("container.xml") || lower.endsWith(".xml");
                if (structural) {
                    byte[] data = readBytesLimited(zis, limit);
                    total += data.length;
                    textEntries.put(normalizeZipName(name), new String(data, "UTF-8"));
                } else {
                    // skip chapter body for now (lazy load later)
                    skipEntry(zis, 2 * 1024 * 1024);
                }
                zis.closeEntry();
                if (total > MAX_EPUB_TOTAL_INDEX_BYTES) break;
            }
        } finally {
            IoUtils.closeQuietly(zis);
            IoUtils.closeQuietly(bis);
            IoUtils.closeQuietly(fis);
        }

        String opfPath = findOpfPath(textEntries);
        ArrayList<String> spineHrefs = new ArrayList<String>();
        HashMap<String, String> manifestIdToHref = new HashMap<String, String>();
        HashMap<String, String> manifestIdToMedia = new HashMap<String, String>();
        HashMap<String, String> hrefToTitle = new HashMap<String, String>();
        String opfBase = "";

        if (opfPath != null) {
            String opf = textEntries.get(normalizeZipName(opfPath));
            if (opf == null) opf = findFileIgnoreCase(textEntries, opfPath);
            if (opf != null) {
                int slash = opfPath.lastIndexOf('/');
                if (slash >= 0) opfBase = opfPath.substring(0, slash + 1);
                b.opfBaseDir = opfBase;
                parseOpf(opf, opfBase, spineHrefs, manifestIdToHref, manifestIdToMedia, b);
                b.epubManifestIdToHref.putAll(manifestIdToHref);
                b.epubManifestIdToMedia.putAll(manifestIdToMedia);

                // Try NCX TOC
                String ncxHref = findNcxHref(opf, manifestIdToHref, manifestIdToMedia);
                if (ncxHref != null) {
                    String ncxPath = normalizeZipName(opfBase + ncxHref);
                    String ncx = textEntries.get(ncxPath);
                    if (ncx == null) ncx = findFileIgnoreCase(textEntries, ncxPath);
                    if (ncx == null) ncx = findFileIgnoreCase(textEntries, ncxHref);
                    if (ncx != null) {
                        parseNcxTitles(ncx, opfBase, hrefToTitle);
                    }
                }
            }
        }

        // Build chapters from spine
        if (!spineHrefs.isEmpty()) {
            for (int i = 0; i < spineHrefs.size(); i++) {
                String href = spineHrefs.get(i);
                String key = normalizeZipName(href);
                String title = hrefToTitle.get(key);
                if (title == null) title = hrefToTitle.get(normalizeZipName(stripFragment(href)));
                if (title == null || title.trim().length() == 0) {
                    title = getString(R.string.ebook_chapter, i + 1, spineHrefs.size());
                }
                b.chapters.add(new Chapter(title, key, null));
            }
        }

        // Fallback: scan zip for html entries
        if (b.chapters.isEmpty()) {
            ArrayList<String> htmls = listZipHtmlEntries(f);
            for (int i = 0; i < htmls.size(); i++) {
                String h = htmls.get(i);
                b.chapters.add(new Chapter(getString(R.string.ebook_chapter, i + 1, htmls.size()), normalizeZipName(h), null));
            }
        }

        if (b.title == null || b.title.trim().length() == 0) b.title = stripExt(f.getName());
        return b;
    }

    private boolean isCancelledTask() {
        return (loadBookTask != null && loadBookTask.isCancelled()) || (loadChapterTask != null && loadChapterTask.isCancelled());
    }

    private String loadEpubChapterHtml(File epubFile, String href) throws Exception {
        String wanted = normalizeZipName(stripFragment(decodeHref(href)));
        String wantedLower = wanted.toLowerCase(Locale.US);
        String wantedBase = wantedLower;
        int slash = wantedBase.lastIndexOf('/');
        if (slash >= 0) wantedBase = wantedBase.substring(slash + 1);

        // Pass 1: exact/ends-with match
        String html = readZipEntryTextMatch(epubFile, wantedLower, wantedBase, true);
        // Pass 2: loose contains match
        if (html == null) {
            html = readZipEntryTextMatch(epubFile, wantedLower, wantedBase, false);
        }
        // Pass 3: if still not found, try loading by index from html listing
        if (html == null) {
            // last resort: return a readable error with the href so user sees something
            return "<p>" + escapeHtml(getString(R.string.err_open_file)) + "</p><p><small>"
                    + escapeHtml(String.valueOf(href)) + "</small></p>";
        }

        String body = extractBody(html);
        if (body == null) body = "";
        String bodyTrim = body.replaceAll("(?is)<[^>]+>", " ").trim();
        if (bodyTrim.length() == 0) {
            // Some EPUBs put content in non-body wrappers; use full html as fallback.
            body = html;
        }
        // Basic image inlining for small images referenced as relative paths (best effort)
        try {
            body = inlineSmallEpubImages(epubFile, body, baseDirOf(wanted));
        } catch (Throwable ignored) { }
        String sanitized = sanitizeHtml(body, baseDirOf(wanted), null);
        String plainCheck = sanitized.replaceAll("(?is)<[^>]+>", " ").replace("&nbsp;", " ").trim();
        if (plainCheck.length() == 0) {
            // Final fallback: show plain text extracted from raw html
            String plain = html.replaceAll("(?is)<(script|style)[^>]*>.*?</\\1>", " ");
            plain = plain.replaceAll("(?is)<br\\s*/?>", "\n");
            plain = plain.replaceAll("(?is)</p>", "\n\n");
            plain = plain.replaceAll("(?is)<[^>]+>", " ");
            plain = decodeXmlEntities(plain);
            plain = plain.trim();
            if (plain.length() > 0) {
                return "<pre>" + escapeHtml(plain) + "</pre>";
            }
            return "<p>" + escapeHtml(getString(R.string.err_open_file)) + "</p>";
        }
        return sanitized;
    }

    private String readZipEntryTextMatch(File epubFile, String wantedLower, String wantedBase, boolean strict) throws Exception {
        ZipInputStream zis = null;
        FileInputStream fis = null;
        BufferedInputStream bis = null;
        try {
            fis = new FileInputStream(epubFile);
            bis = new BufferedInputStream(fis);
            zis = new ZipInputStream(bis);
            ZipEntry entry;
            String bestName = null;
            byte[] bestData = null;
            while ((entry = zis.getNextEntry()) != null) {
                if (isCancelledTask()) throw new RuntimeException("Cancelled");
                if (entry.isDirectory()) { zis.closeEntry(); continue; }
                String name = normalizeZipName(entry.getName());
                String lower = name.toLowerCase(Locale.US);
                boolean match;
                if (strict) {
                    match = lower.equals(wantedLower) || lower.endsWith("/" + wantedLower) || lower.endsWith(wantedLower);
                } else {
                    match = (wantedBase.length() > 0 && lower.endsWith("/" + wantedBase))
                            || (wantedBase.length() > 0 && lower.equals(wantedBase))
                            || (wantedLower.length() > 0 && lower.contains(wantedLower));
                }
                if (match) {
                    // Prefer html/xhtml entries
                    boolean htmlLike = lower.endsWith(".html") || lower.endsWith(".xhtml") || lower.endsWith(".htm") || lower.endsWith(".xml");
                    byte[] data = readBytesLimited(zis, MAX_CHAPTER_BYTES);
                    zis.closeEntry();
                    if (htmlLike || bestData == null) {
                        bestName = name;
                        bestData = data;
                        if (lower.equals(wantedLower) || lower.endsWith("/" + wantedLower)) {
                            return decodeBytesSmart(bestData);
                        }
                    }
                    // keep scanning in case exact match appears later
                    continue;
                }
                zis.closeEntry();
            }
            if (bestData != null) {
                return decodeBytesSmart(bestData);
            }
        } finally {
            IoUtils.closeQuietly(zis);
            IoUtils.closeQuietly(bis);
            IoUtils.closeQuietly(fis);
        }
        return null;
    }

    private ArrayList<String> listZipHtmlEntries(File epubFile) {
        ArrayList<String> out = new ArrayList<String>();
        ZipInputStream zis = null;
        FileInputStream fis = null;
        BufferedInputStream bis = null;
        try {
            fis = new FileInputStream(epubFile);
            bis = new BufferedInputStream(fis);
            zis = new ZipInputStream(bis);
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                if (entry.isDirectory()) { zis.closeEntry(); continue; }
                String name = entry.getName();
                if (name == null) { zis.closeEntry(); continue; }
                String lower = name.toLowerCase(Locale.US);
                if (lower.endsWith(".html") || lower.endsWith(".xhtml") || lower.endsWith(".htm")) {
                    out.add(name);
                }
                zis.closeEntry();
                if (out.size() > 200) break;
            }
        } catch (Throwable ignored) {
        } finally {
            IoUtils.closeQuietly(zis);
            IoUtils.closeQuietly(bis);
            IoUtils.closeQuietly(fis);
        }
        return out;
    }

    private static void skipEntry(InputStream is, int max) throws Exception {
        byte[] buf = new byte[4096];
        int total = 0;
        int n;
        while ((n = is.read(buf)) != -1) {
            total += n;
            if (total >= max) {
                // drain a little but avoid huge loops; ZipInputStream will move on at closeEntry
                break;
            }
        }
    }

    // -------------------- EPUB parsing helpers --------------------

    private static String findOpfPath(Map<String, String> files) {
        String container = files.get("META-INF/container.xml");
        if (container == null) container = findFileIgnoreCase(files, "META-INF/container.xml");
        if (container != null) {
            try {
                XmlPullParserFactory factory = XmlPullParserFactory.newInstance();
                factory.setNamespaceAware(false);
                XmlPullParser parser = factory.newPullParser();
                parser.setInput(new StringReader(container));
                int event = parser.getEventType();
                while (event != XmlPullParser.END_DOCUMENT) {
                    if (event == XmlPullParser.START_TAG) {
                        String name = parser.getName();
                        if (name != null && name.toLowerCase(Locale.US).endsWith("rootfile")) {
                            String fullPath = parser.getAttributeValue(null, "full-path");
                            if (fullPath != null && fullPath.length() > 0) return fullPath;
                        }
                    }
                    event = parser.next();
                }
            } catch (Throwable ignored) { }
        }
        for (String k : files.keySet()) {
            if (k.toLowerCase(Locale.US).endsWith(".opf")) return k;
        }
        return null;
    }

    private void parseOpf(String opfXml, String opfBase, ArrayList<String> spineHrefs,
                          HashMap<String, String> manifestIdToHref,
                          HashMap<String, String> manifestIdToMedia,
                          Book outBook) {
        ArrayList<String> spineIds = new ArrayList<String>();
        try {
            XmlPullParserFactory factory = XmlPullParserFactory.newInstance();
            factory.setNamespaceAware(false);
            XmlPullParser parser = factory.newPullParser();
            parser.setInput(new StringReader(opfXml));
            int event = parser.getEventType();
            boolean inMetadata = false;
            while (event != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.START_TAG) {
                    String name = parser.getName();
                    String local = name == null ? "" : name.toLowerCase(Locale.US);
                    int colon = local.indexOf(':');
                    if (colon >= 0) local = local.substring(colon + 1);
                    if ("metadata".equals(local)) inMetadata = true;
                    if ("item".equals(local)) {
                        String id = parser.getAttributeValue(null, "id");
                        String href = parser.getAttributeValue(null, "href");
                        String media = parser.getAttributeValue(null, "media-type");
                        if (id != null && href != null) {
                            manifestIdToHref.put(id, href);
                            if (media != null) manifestIdToMedia.put(id, media);
                        }
                    } else if ("itemref".equals(local)) {
                        String idref = parser.getAttributeValue(null, "idref");
                        if (idref != null) spineIds.add(idref);
                    } else if (inMetadata && ("title".equals(local) || "dc:title".equals(local.toLowerCase(Locale.US)))) {
                        // handled on TEXT by a simple lookahead below (legacy parser style)
                    }
                } else if (event == XmlPullParser.TEXT) {
                    // read metadata title if current tag is title (approximate)
                    // We'll do a cheap second pass by regex if needed.
                } else if (event == XmlPullParser.END_TAG) {
                    String name = parser.getName();
                    String local = name == null ? "" : name.toLowerCase(Locale.US);
                    int colon = local.indexOf(':');
                    if (colon >= 0) local = local.substring(colon + 1);
                    if ("metadata".equals(local)) inMetadata = false;
                }
                event = parser.next();
            }
        } catch (Throwable ignored) { }

        // Title from OPF (regex/simple)
        try {
            String t = extractTagText(opfXml, "dc:title");
            if (t == null) t = extractTagText(opfXml, "title");
            if (t != null && t.trim().length() > 0) outBook.title = t.trim();
        } catch (Throwable ignored) { }

        for (int i = 0; i < spineIds.size(); i++) {
            String id = spineIds.get(i);
            String href = manifestIdToHref.get(id);
            if (href == null) continue;
            href = decodeHref(href);
            spineHrefs.add(normalizeZipName(opfBase + href));
        }

        // Fallback: if spine missing, include html-like manifest items
        if (spineHrefs.isEmpty()) {
            for (Map.Entry<String, String> e : manifestIdToHref.entrySet()) {
                String href = e.getValue();
                String media = manifestIdToMedia.get(e.getKey());
                String lower = href != null ? href.toLowerCase(Locale.US) : "";
                if ((media != null && media.indexOf("html") >= 0) || lower.endsWith(".html") || lower.endsWith(".xhtml") || lower.endsWith(".htm")) {
                    spineHrefs.add(normalizeZipName(opfBase + decodeHref(href)));
                }
            }
        }
    }

    private static String findNcxHref(String opfXml, HashMap<String, String> manifestIdToHref, HashMap<String, String> manifestIdToMedia) {
        // manifest item with media-type application/x-dtbncx+xml
        for (Map.Entry<String, String> e : manifestIdToMedia.entrySet()) {
            String media = e.getValue();
            if (media != null && media.toLowerCase(Locale.US).indexOf("ncx") >= 0) {
                return manifestIdToHref.get(e.getKey());
            }
        }
        // spine toc attr
        try {
            XmlPullParserFactory factory = XmlPullParserFactory.newInstance();
            factory.setNamespaceAware(false);
            XmlPullParser parser = factory.newPullParser();
            parser.setInput(new StringReader(opfXml));
            int event = parser.getEventType();
            while (event != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.START_TAG) {
                    String name = parser.getName();
                    String local = name == null ? "" : name.toLowerCase(Locale.US);
                    int colon = local.indexOf(':');
                    if (colon >= 0) local = local.substring(colon + 1);
                    if ("spine".equals(local)) {
                        String toc = parser.getAttributeValue(null, "toc");
                        if (toc != null && toc.length() > 0) {
                            String href = manifestIdToHref.get(toc);
                            if (href != null) return href;
                        }
                    }
                }
                event = parser.next();
            }
        } catch (Throwable ignored) { }
        return null;
    }

    private static void parseNcxTitles(String ncxXml, String opfBase, HashMap<String, String> hrefToTitle) {
        try {
            XmlPullParserFactory factory = XmlPullParserFactory.newInstance();
            factory.setNamespaceAware(false);
            XmlPullParser parser = factory.newPullParser();
            parser.setInput(new StringReader(ncxXml));
            int event = parser.getEventType();
            boolean inNavLabel = false;
            boolean inText = false;
            String currentTitle = null;
            while (event != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.START_TAG) {
                    String name = parser.getName();
                    String local = name == null ? "" : name.toLowerCase(Locale.US);
                    int colon = local.indexOf(':'); if (colon >= 0) local = local.substring(colon + 1);
                    if ("navlabel".equals(local)) { inNavLabel = true; currentTitle = null; }
                    else if (inNavLabel && "text".equals(local)) { inText = true; }
                    else if ("content".equals(local)) {
                        String src = parser.getAttributeValue(null, "src");
                        if (src != null && currentTitle != null && currentTitle.trim().length() > 0) {
                            String href = normalizeZipName(opfBase + decodeHref(stripFragment(src)));
                            if (!hrefToTitle.containsKey(href)) {
                                hrefToTitle.put(href, normalizeWhitespace(currentTitle));
                            }
                        }
                    }
                } else if (event == XmlPullParser.TEXT) {
                    if (inText) {
                        String t = parser.getText();
                        if (t != null) {
                            if (currentTitle == null) currentTitle = t;
                            else currentTitle += t;
                        }
                    }
                } else if (event == XmlPullParser.END_TAG) {
                    String name = parser.getName();
                    String local = name == null ? "" : name.toLowerCase(Locale.US);
                    int colon = local.indexOf(':'); if (colon >= 0) local = local.substring(colon + 1);
                    if ("text".equals(local)) inText = false;
                    if ("navlabel".equals(local)) inNavLabel = false;
                }
                event = parser.next();
            }
        } catch (Throwable ignored) { }
    }

    // -------------------- HTML / text helpers --------------------

    private String wrapHtml(String title, String bodyHtml) {
        String bg = nightMode ? "#111111" : "#FAFAF5";
        String fg = nightMode ? "#EEEEEE" : "#1A1A1A";
        String link = nightMode ? "#8EC0FF" : "#2255AA";
        String hr = nightMode ? "#555555" : "#CCCCCC";
        String meta = "<meta http-equiv='Content-Type' content='text/html; charset=utf-8'/>"
                + "<meta name='viewport' content='width=device-width, initial-scale=1.0, maximum-scale=4.0'/>";
        String style = "<style type='text/css'>"
                + "html,body{margin:0;padding:0;background:" + bg + ";color:" + fg + ";}"
                + "body{padding:12px;font-family:serif;font-size:" + fontSize + "px;line-height:1.6;}"
                + "p{margin:0 0 12px 0;}"
                + "h1,h2,h3,h4{font-family:sans-serif;line-height:1.3;margin:10px 0 8px 0;color:" + fg + ";}"
                + "a{color:" + link + ";}"
                + "img{max-width:100%;height:auto;}"
                + "pre{white-space:pre-wrap;font-family:monospace;font-size:" + Math.max(11, fontSize - 2) + "px;color:" + fg + ";background:transparent;}"
                + "blockquote{margin:8px 0;padding:0 0 0 10px;border-left:3px solid " + hr + ";}"
                + "hr{border:0;border-top:1px solid " + hr + ";}"
                + "td,th{border:1px solid " + hr + ";padding:4px;color:" + fg + ";}"
                + "</style>";
        return "<!DOCTYPE html><html><head>" + meta + style + "</head><body>"
                + bodyHtml + "<br/><br/></body></html>";
    }

    private static String sanitizeHtml(String html, String baseDir, Map<String, String> inlineImages) {
        if (html == null) return "";
        String s = html;
        // Remove dangerous/active content
        s = s.replaceAll("(?is)<script[^>]*>.*?</script>", "");
        s = s.replaceAll("(?is)<style[^>]*>.*?</style>", "");
        s = s.replaceAll("(?is)<link[^>]*>", "");
        s = s.replaceAll("(?is)<meta[^>]*>", "");
        s = s.replaceAll("(?is)on\\w+\\s*=\\s*\"[^\"]*\"", "");
        s = s.replaceAll("(?is)on\\w+\\s*=\\s*'[^']*'", "");
        s = s.replaceAll("(?is)javascript:", "");
        // Neutralize external image/src references (keeps data: already inlined)
        s = replaceSrcAttributes(s, inlineImages);
        // Remove form controls
        s = s.replaceAll("(?is)<form[^>]*>.*?</form>", "");
        s = s.replaceAll("(?is)<input[^>]*>", "");
        s = s.replaceAll("(?is)<button[^>]*>.*?</button>", "");
        return s;
    }

    private static String replaceSrcAttributes(String html, Map<String, String> inlineImages) {
        if (html == null) return "";
        StringBuilder out = new StringBuilder(html.length());
        int i = 0;
        String lower = html.toLowerCase(Locale.US);
        while (i < html.length()) {
            int img = lower.indexOf("<img", i);
            if (img < 0) {
                out.append(html.substring(i));
                break;
            }
            out.append(html.substring(i, img));
            int end = lower.indexOf('>', img);
            if (end < 0) { out.append(html.substring(img)); break; }
            String tag = html.substring(img, end + 1);
            out.append(rewriteImgTag(tag, inlineImages));
            i = end + 1;
        }
        return out.toString();
    }

    private static String rewriteImgTag(String tag, Map<String, String> inlineImages) {
        String lower = tag.toLowerCase(Locale.US);
        int srcPos = lower.indexOf("src");
        if (srcPos < 0) return ""; // drop imageless odd tags safely
        int eq = lower.indexOf('=', srcPos);
        if (eq < 0) return "";
        int q1 = -1; char q = 0;
        for (int i = eq + 1; i < tag.length(); i++) {
            char c = tag.charAt(i);
            if (c == '"' || c == '\'') { q1 = i; q = c; break; }
            if (!Character.isWhitespace(c)) break;
        }
        if (q1 < 0) return "";
        int q2 = tag.indexOf(q, q1 + 1);
        if (q2 < 0) return "";
        String src = tag.substring(q1 + 1, q2);
        String data = null;
        if (src.startsWith("data:")) {
            data = src;
        } else if (inlineImages != null) {
            data = inlineImages.get(src);
            if (data == null) data = inlineImages.get(normalizeZipName(src));
            if (data == null) data = inlineImages.get(stripFragment(src));
        }
        if (data == null) {
            // drop image (keeps layout safe and avoids file access)
            return "";
        }
        return "<img src=\"" + data + "\" style=\"max-width:100%;height:auto;\"/>";
    }

    private String inlineSmallEpubImages(File epubFile, String body, String chapterBaseDir) {
        try {
            // collect src values
            ArrayList<String> srcs = new ArrayList<String>();
            String lower = body.toLowerCase(Locale.US);
            int i = 0;
            while (i < lower.length()) {
                int p = lower.indexOf("src", i);
                if (p < 0) break;
                int eq = lower.indexOf('=', p);
                if (eq < 0) { i = p + 3; continue; }
                int q1 = -1; char q = 0;
                for (int j = eq + 1; j < body.length(); j++) {
                    char c = body.charAt(j);
                    if (c == '"' || c == '\'') { q1 = j; q = c; break; }
                    if (!Character.isWhitespace(c)) break;
                }
                if (q1 < 0) { i = eq + 1; continue; }
                int q2 = body.indexOf(q, q1 + 1);
                if (q2 < 0) { i = q1 + 1; continue; }
                String src = body.substring(q1 + 1, q2).trim();
                if (src.length() > 0 && !src.startsWith("data:") && !src.startsWith("http:") && !src.startsWith("https:")) {
                    srcs.add(src);
                }
                i = q2 + 1;
                if (srcs.size() >= 8) break;
            }
            if (srcs.isEmpty()) return sanitizeHtml(body, chapterBaseDir, null);
            HashMap<String, String> map = new HashMap<String, String>();
            for (int s = 0; s < srcs.size(); s++) {
                String src = srcs.get(s);
                String resolved = resolveEpubPath(chapterBaseDir, src);
                byte[] data = readZipEntryBytes(epubFile, resolved, MAX_INLINE_IMAGE_BYTES);
                if (data == null || data.length == 0) continue;
                String mime = guessImageMime(resolved);
                String b64 = android.util.Base64.encodeToString(data, android.util.Base64.NO_WRAP);
                String dataUri = "data:" + mime + ";base64," + b64;
                map.put(src, dataUri);
                map.put(normalizeZipName(src), dataUri);
            }
            return sanitizeHtml(body, chapterBaseDir, map);
        } catch (Throwable t) {
            return sanitizeHtml(body, chapterBaseDir, null);
        }
    }

    private static String guessImageMime(String name) {
        String l = name == null ? "" : name.toLowerCase(Locale.US);
        if (l.endsWith(".png")) return "image/png";
        if (l.endsWith(".gif")) return "image/gif";
        if (l.endsWith(".webp")) return "image/webp";
        return "image/jpeg";
    }

    private static byte[] readZipEntryBytes(File zipFile, String wantedName, int maxBytes) {
        ZipInputStream zis = null;
        FileInputStream fis = null;
        BufferedInputStream bis = null;
        try {
            fis = new FileInputStream(zipFile);
            bis = new BufferedInputStream(fis);
            zis = new ZipInputStream(bis);
            ZipEntry entry;
            String wanted = normalizeZipName(stripFragment(wantedName));
            while ((entry = zis.getNextEntry()) != null) {
                if (entry.isDirectory()) { zis.closeEntry(); continue; }
                String name = normalizeZipName(entry.getName());
                if (name.equalsIgnoreCase(wanted) || name.toLowerCase(Locale.US).endsWith(wanted.toLowerCase(Locale.US))) {
                    byte[] data = readBytesLimited(zis, maxBytes);
                    zis.closeEntry();
                    return data;
                }
                zis.closeEntry();
            }
        } catch (Throwable ignored) {
        } finally {
            IoUtils.closeQuietly(zis);
            IoUtils.closeQuietly(bis);
            IoUtils.closeQuietly(fis);
        }
        return null;
    }

    private static String extractBody(String html) {
        if (html == null) return "";
        String lower = html.toLowerCase(Locale.US);
        int bodyStart = lower.indexOf("<body");
        if (bodyStart >= 0) {
            int gt = lower.indexOf('>', bodyStart);
            if (gt >= 0) bodyStart = gt + 1;
        } else {
            bodyStart = 0;
        }
        int bodyEnd = lower.indexOf("</body>", bodyStart);
        if (bodyEnd < 0) bodyEnd = html.length();
        String body = html.substring(bodyStart, bodyEnd);
        return body;
    }

    private static String extractHtmlTitle(String html) {
        if (html == null) return null;
        return extractTagText(html, "title");
    }

    private static String extractTagText(String xml, String tag) {
        if (xml == null || tag == null) return null;
        String lower = xml.toLowerCase(Locale.US);
        String open = "<" + tag.toLowerCase(Locale.US);
        int a = lower.indexOf(open);
        if (a < 0) return null;
        int gt = lower.indexOf('>', a);
        if (gt < 0) return null;
        String close = "</" + tag.toLowerCase(Locale.US) + ">";
        int b = lower.indexOf(close, gt + 1);
        if (b < 0) return null;
        String raw = xml.substring(gt + 1, b);
        raw = raw.replaceAll("(?is)<[^>]+>", " ");
        return normalizeWhitespace(decodeXmlEntities(raw));
    }

    private static String decodeXmlEntities(String s) {
        if (s == null) return "";
        String out = s;
        out = out.replace("&nbsp;", " ");
        out = out.replace("&amp;", "&");
        out = out.replace("&lt;", "<");
        out = out.replace("&gt;", ">");
        out = out.replace("&quot;", "\"");
        out = out.replace("&#39;", "'");
        return out;
    }

    private static String readTextFileSmart(File f, int maxBytes) throws Exception {
        FileInputStream fis = null;
        BufferedInputStream bis = null;
        try {
            fis = new FileInputStream(f);
            bis = new BufferedInputStream(fis);
            byte[] data = readBytesLimited(bis, maxBytes);
            String charset = detectCharset(data);
            String text = new String(data, charset);
            // strip BOM
            if (text.length() > 0 && text.charAt(0) == '\uFEFF') text = text.substring(1);
            // If UTF-8 decoding produced lots of replacement chars, try windows-1252/latin1
            if ("UTF-8".equals(charset) && countReplacementChars(text) > 16) {
                try {
                    String alt = new String(data, "ISO-8859-1");
                    if (countReplacementChars(alt) < countReplacementChars(text)) text = alt;
                } catch (Throwable ignored) { }
            }
            return text;
        } finally {
            IoUtils.closeQuietly(bis);
            IoUtils.closeQuietly(fis);
        }
    }

    private static String decodeBytesSmart(byte[] data) {
        if (data == null) return "";
        String charset = detectCharset(data);
        try {
            String text = new String(data, charset);
            if (text.length() > 0 && text.charAt(0) == '\uFEFF') text = text.substring(1);
            if ("UTF-8".equals(charset) && countReplacementChars(text) > 16) {
                try {
                    String alt = new String(data, "ISO-8859-1");
                    if (countReplacementChars(alt) < countReplacementChars(text)) return alt;
                } catch (Throwable ignored) { }
            }
            return text;
        } catch (Throwable t) {
            try { return new String(data, "ISO-8859-1"); } catch (Throwable t2) { return new String(data); }
        }
    }

    private static String detectCharset(byte[] data) {
        if (data == null || data.length < 2) return "UTF-8";
        if (data.length >= 3 && (data[0] & 0xFF) == 0xEF && (data[1] & 0xFF) == 0xBB && (data[2] & 0xFF) == 0xBF) return "UTF-8";
        if ((data[0] & 0xFF) == 0xFE && (data[1] & 0xFF) == 0xFF) return "UTF-16BE";
        if ((data[0] & 0xFF) == 0xFF && (data[1] & 0xFF) == 0xFE) return "UTF-16LE";
        // sniff xml encoding
        try {
            int n = Math.min(data.length, 200);
            String head = new String(data, 0, n, "ISO-8859-1").toLowerCase(Locale.US);
            int enc = head.indexOf("encoding=\"");
            if (enc >= 0) {
                int a = enc + 10;
                int b = head.indexOf('"', a);
                if (b > a) {
                    String e = head.substring(a, b).trim();
                    if (e.length() > 0) return normalizeCharsetName(e);
                }
            }
            enc = head.indexOf("encoding='");
            if (enc >= 0) {
                int a = enc + 10;
                int b = head.indexOf('\'', a);
                if (b > a) {
                    String e = head.substring(a, b).trim();
                    if (e.length() > 0) return normalizeCharsetName(e);
                }
            }
        } catch (Throwable ignored) { }
        return "UTF-8";
    }

    private static String normalizeCharsetName(String e) {
        String u = e.toUpperCase(Locale.US);
        if ("UTF8".equals(u)) return "UTF-8";
        if ("CP1251".equals(u)) return "windows-1251";
        if ("WIN-1251".equals(u)) return "windows-1251";
        if ("WINDOWS1251".equals(u)) return "windows-1251";
        if ("KOI8-R".equals(u) || "KOI8R".equals(u)) return "KOI8-R";
        if ("LATIN1".equals(u)) return "ISO-8859-1";
        return e;
    }

    private static int countReplacementChars(String s) {
        if (s == null) return 0;
        int c = 0;
        for (int i = 0; i < s.length(); i++) if (s.charAt(i) == '\uFFFD') c++;
        return c;
    }

    private static byte[] readBytesLimited(InputStream is, int maxBytes) throws Exception {
        ByteArrayOutputStream baos = new ByteArrayOutputStream(Math.min(maxBytes, 16 * 1024));
        byte[] buf = new byte[8192];
        int total = 0;
        int read;
        while ((read = is.read(buf)) != -1) {
            int can = Math.min(read, maxBytes - total);
            if (can > 0) {
                baos.write(buf, 0, can);
                total += can;
            }
            if (total >= maxBytes) break;
        }
        return baos.toByteArray();
    }

    private static String escapeHtml(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder(s.length() + 16);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '&': sb.append("&amp;"); break;
                case '<': sb.append("&lt;"); break;
                case '>': sb.append("&gt;"); break;
                case '"': sb.append("&quot;"); break;
                case '\'': sb.append("&#39;"); break;
                default: sb.append(c); break;
            }
        }
        return sb.toString();
    }

    private static String stripExt(String name) {
        if (name == null) return "";
        int dot = name.lastIndexOf('.');
        if (dot > 0) return name.substring(0, dot);
        return name;
    }

    private static String normalizeWhitespace(String s) {
        if (s == null) return "";
        StringBuilder out = new StringBuilder(s.length());
        boolean ws = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isWhitespace(c)) {
                if (!ws) { out.append(' '); ws = true; }
            } else {
                out.append(c);
                ws = false;
            }
        }
        return out.toString().trim();
    }

    private static String decodeHref(String href) {
        try {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < href.length(); i++) {
                char c = href.charAt(i);
                if (c == '%' && i + 2 < href.length()) {
                    int hi = Character.digit(href.charAt(i + 1), 16);
                    int lo = Character.digit(href.charAt(i + 2), 16);
                    if (hi >= 0 && lo >= 0) {
                        sb.append((char) ((hi << 4) + lo));
                        i += 2;
                        continue;
                    }
                } else if (c == '+') {
                    sb.append(' ');
                    continue;
                }
                sb.append(c);
            }
            return sb.toString();
        } catch (Throwable t) {
            return href;
        }
    }

    private static String stripFragment(String href) {
        if (href == null) return null;
        int hash = href.indexOf('#');
        if (hash >= 0) return href.substring(0, hash);
        return href;
    }

    private static String normalizeZipName(String name) {
        if (name == null) return "";
        String s = name.replace('\\', '/');
        while (s.startsWith("./")) s = s.substring(2);
        while (s.startsWith("/")) s = s.substring(1);
        // resolve simple ../
        ArrayList<String> parts = new ArrayList<String>();
        String[] raw = s.split("/");
        for (int i = 0; i < raw.length; i++) {
            String p = raw[i];
            if (p.length() == 0 || ".".equals(p)) continue;
            if ("..".equals(p)) {
                if (!parts.isEmpty()) parts.remove(parts.size() - 1);
                continue;
            }
            parts.add(p);
        }
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < parts.size(); i++) {
            if (i > 0) out.append('/');
            out.append(parts.get(i));
        }
        return out.toString();
    }

    private static String baseDirOf(String path) {
        if (path == null) return "";
        String s = normalizeZipName(path);
        int slash = s.lastIndexOf('/');
        if (slash < 0) return "";
        return s.substring(0, slash + 1);
    }

    private static String resolveEpubPath(String chapterBaseDir, String src) {
        String clean = stripFragment(decodeHref(src));
        if (clean == null) return "";
        clean = clean.replace('\\', '/');
        if (clean.startsWith("/")) return normalizeZipName(clean);
        return normalizeZipName((chapterBaseDir == null ? "" : chapterBaseDir) + clean);
    }

    private static String findFileIgnoreCase(Map<String, String> files, String wanted) {
        if (wanted == null) return null;
        String normalized = normalizeZipName(wanted);
        String direct = files.get(normalized);
        if (direct != null) return direct;
        direct = files.get(wanted);
        if (direct != null) return direct;
        String lower = normalized.toLowerCase(Locale.US);
        for (Map.Entry<String, String> e : files.entrySet()) {
            if (normalizeZipName(e.getKey()).toLowerCase(Locale.US).equals(lower)) return e.getValue();
        }
        for (Map.Entry<String, String> e : files.entrySet()) {
            String kl = normalizeZipName(e.getKey()).toLowerCase(Locale.US);
            if (kl.endsWith(lower) || lower.endsWith(kl)) return e.getValue();
        }
        return null;
    }

    private static String makeBookKey(File f) {
        if (f == null) return "book";
        return Math.abs((f.getAbsolutePath() + "|" + f.length() + "|" + f.lastModified()).hashCode()) + "";
    }
}
