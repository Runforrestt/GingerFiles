package com.cleanexplorer.filemanager.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.widget.AdapterView;
import android.widget.Button;
import android.widget.EditText;
import android.widget.GridView;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;

import com.cleanexplorer.filemanager.R;
import com.cleanexplorer.filemanager.core.fs.DirectoryRepository;
import com.cleanexplorer.filemanager.core.fs.FileOperator;
import com.cleanexplorer.filemanager.core.fs.MimeTypeResolver;
import com.cleanexplorer.filemanager.core.fs.StoragePaths;
import com.cleanexplorer.filemanager.core.fs.ArchiveManager;
import com.cleanexplorer.filemanager.core.ftp.FtpServerManager;
import com.cleanexplorer.filemanager.core.model.Bookmark;
import com.cleanexplorer.filemanager.core.model.FileEntry;
import com.cleanexplorer.filemanager.core.model.SortOption;
import com.cleanexplorer.filemanager.core.prefs.AppPreferences;
import com.cleanexplorer.filemanager.core.prefs.BookmarkStore;
import com.cleanexplorer.filemanager.core.task.FileOperationTask;
import com.cleanexplorer.filemanager.core.task.ListDirectoryTask;
import com.cleanexplorer.filemanager.core.task.TaskCallback;
import com.cleanexplorer.filemanager.ui.adapter.FileEntryAdapter;
import com.cleanexplorer.filemanager.ui.dialog.DialogFactory;
import com.cleanexplorer.filemanager.ui.dialog.OperationProgressDialog;
import com.cleanexplorer.filemanager.ui.dialog.PropertiesDialog;
import com.cleanexplorer.filemanager.ui.view.BreadcrumbBar;
import com.cleanexplorer.filemanager.util.FileFormatUtils;
import com.cleanexplorer.filemanager.util.IconResolver;
import com.cleanexplorer.filemanager.util.SafePath;
import com.cleanexplorer.filemanager.util.ShareUtils;
import com.cleanexplorer.filemanager.util.PermissionUtils;
import com.cleanexplorer.filemanager.util.ThumbnailCache;
import com.cleanexplorer.filemanager.provider.AppFileProvider;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class MainActivity extends Activity implements FileEntryAdapter.SelectionProvider {

    private static final int REQ_SETTINGS = 1001;

    private static final int CLIP_NONE = 0;
    private static final int CLIP_COPY = 1;
    private static final int CLIP_CUT = 2;

    // Picker mode (OI compatible)
    public static final String ACTION_OI_PICK_FILE = "org.openintents.action.PICK_FILE";
    public static final String ACTION_OI_PICK_DIRECTORY = "org.openintents.action.PICK_DIRECTORY";
    public static final String EXTRA_OI_TITLE = "org.openintents.extra.TITLE";
    public static final String EXTRA_OI_BUTTON_TEXT = "org.openintents.extra.BUTTON_TEXT";
    public static final String EXTRA_OI_DIR_PATH = "org.openintents.extra.DIR_PATH";
    public static final String EXTRA_OI_FILENAME = "org.openintents.extra.FILENAME";
    public static final String EXTRA_OI_DIRECTORIES_ONLY = "org.openintents.extra.DIRECTORIES_ONLY";
    public static final String EXTRA_OI_FILTER_MIMETYPE = "org.openintents.extra.FILTER_MIMETYPE";

    private AppPreferences prefs;
    private BookmarkStore bookmarkStore;
    private DirectoryRepository repository;
    private ThumbnailCache thumbnailCache;
    private FileEntryAdapter adapter;

    private File currentDir;
    private ListDirectoryTask listTask;
    private FileOperationTask operationTask;

    private boolean darkTheme;
    private boolean selectionMode = false;
    private final Set<String> selectedPaths = new HashSet<String>();

    // Picker mode
    private boolean pickerMode = false;
    private boolean pickerDirectoryOnly = false;
    private boolean pickerGetContent = false;
    private String pickerMimeType = null;

    private int clipboardAction = CLIP_NONE;
    private final ArrayList<String> clipboardPaths = new ArrayList<String>();

    // Basic tabs (paths)
    private final ArrayList<String> tabs = new ArrayList<String>();
    private int activeTab = 0;

    // Views
    private View rootFrame;
    private LinearLayout topBar;
    private TextView titleText;
    private ImageButton btnMenu;
    private ImageButton btnSearch;
    private ImageButton btnViewMode;
    private HorizontalScrollView breadcrumbScroll;
    private LinearLayout breadcrumbContainer;
    private BreadcrumbBar breadcrumbBar;
    private ListView fileList;
    private GridView fileGrid;
    private TextView emptyText;
    private ProgressBar loadingProgress;
    private TextView statusText;
    private LinearLayout selectionBar;
    private TextView selectionCountText;
    private LinearLayout bottomBar;
    private Button btnNew;
    private Button btnRefresh;
    private Button btnSort;
    private Button btnSelectMode;
    private Button btnPaste;
    private Button btnSelAll;
    private Button btnSelInvert;
    private Button btnSelAction;
    private Button btnSelCancel;

    // Picker bar
    private LinearLayout pickerBar;
    private TextView pickerPathText;
    private Button btnPickerCancel;
    private Button btnPickerSelect;

    private View panelOverlay;
    private LinearLayout sidePanel;
    private LinearLayout favoritesContainer;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        prefs = new AppPreferences(this);
        darkTheme = prefs.isDarkTheme();
        setTheme(darkTheme ? R.style.AppThemeDark : R.style.AppThemeLight);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        bookmarkStore = new BookmarkStore(this);
        repository = new DirectoryRepository();
        thumbnailCache = new ThumbnailCache(64);

        bindViews();
        setupAdapter();
        setupListeners();
        setupPickerMode(getIntent());
        applyThemeColors();
        setupQuickAccess();
        refreshFavorites();
        updatePasteVisibility();

        String start = resolvePickerStartDir(getIntent());
        loadDirectory(new File(start));

        // Android 6+ (API 23) requires runtime permission for shared storage.
        // Also helpful on newer Android versions when storage access is restricted.
        maybeRequestStoragePermission(false);
    }

    private void maybeRequestStoragePermission(boolean fromUser) {
        try {
            if (!PermissionUtils.shouldRequestStoragePermission(this)) {
                if (fromUser) {
                    DialogFactory.toast(this, R.string.permission_already_granted);
                }
                return;
            }
            if (fromUser) {
                PermissionUtils.requestStoragePermission(this);
                return;
            }
            // First launch: explain briefly, then request.
            new AlertDialog.Builder(this)
                    .setTitle(R.string.permission_storage_title)
                    .setMessage(R.string.permission_storage_message)
                    .setPositiveButton(R.string.ok, new DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(DialogInterface dialog, int which) {
                            PermissionUtils.requestStoragePermission(MainActivity.this);
                        }
                    })
                    .setNegativeButton(R.string.cancel, null)
                    .show();
        } catch (Throwable t) {
            // Fallback: try requesting directly
            try { PermissionUtils.requestStoragePermission(this); } catch (Throwable ignored) { }
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == PermissionUtils.REQ_STORAGE) {
            if (PermissionUtils.hasStoragePermission(this)) {
                DialogFactory.toast(this, R.string.permission_granted);
                if (currentDir != null) {
                    loadDirectory(currentDir);
                } else {
                    loadDirectory(new File(resolveStartDir()));
                }
            } else {
                DialogFactory.showError(this, getString(R.string.err_permission_denied));
            }
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleNavigateIntent(intent);
    }

    private void handleNavigateIntent(Intent intent) {
        if (intent == null) return;
        if (isPickerIntent(intent)) {
            setupPickerMode(intent);
            String start = resolvePickerStartDir(intent);
            if (start != null) loadDirectory(new File(start));
            return;
        }
        String nav = intent.getStringExtra("navigate_to");
        if (nav == null || nav.trim().length() == 0) return;
        File dir = new File(nav);
        if (dir.exists()) {
            if (dir.isFile()) {
                File parent = dir.getParentFile();
                if (parent != null) dir = parent;
            }
            if (dir.isDirectory()) {
                loadDirectory(dir);
            }
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        adapter.setDarkTheme(darkTheme);
        adapter.setViewMode(prefs.getViewMode());
        applyViewMode(prefs.getViewMode());
        refreshFavorites();
        if (currentDir != null) {
            loadDirectory(currentDir);
        }
    }

    @Override
    protected void onDestroy() {
        if (listTask != null) {
            listTask.cancel(true);
        }
        if (operationTask != null) {
            operationTask.requestCancel();
            operationTask.clearListener();
            operationTask = null;
        }
        if (thumbnailCache != null) {
            thumbnailCache.clear();
        }
        super.onDestroy();
    }

    private String resolveStartDir() {
        String pref = prefs.getStartDir();
        if (pref != null && pref.trim().length() > 0) {
            File f = new File(pref.trim());
            if (f.exists() && f.isDirectory()) {
                return f.getAbsolutePath();
            }
        }
        File primary = StoragePaths.getPrimaryStorage();
        if (primary != null && primary.exists() && primary.isDirectory()) {
            return primary.getAbsolutePath();
        }
        File root = new File("/");
        return root.getAbsolutePath();
    }

    private void bindViews() {
        rootFrame = findViewById(R.id.root_frame);
        topBar = (LinearLayout) findViewById(R.id.top_bar);
        titleText = (TextView) findViewById(R.id.title_text);
        btnMenu = (ImageButton) findViewById(R.id.btn_menu);
        btnSearch = (ImageButton) findViewById(R.id.btn_search);
        btnViewMode = (ImageButton) findViewById(R.id.btn_view_mode);
        breadcrumbScroll = (HorizontalScrollView) findViewById(R.id.breadcrumb_scroll);
        breadcrumbContainer = (LinearLayout) findViewById(R.id.breadcrumb_container);
        fileList = (ListView) findViewById(R.id.file_list);
        fileGrid = (GridView) findViewById(R.id.file_grid);
        emptyText = (TextView) findViewById(R.id.empty_text);
        loadingProgress = (ProgressBar) findViewById(R.id.loading_progress);
        statusText = (TextView) findViewById(R.id.status_text);
        selectionBar = (LinearLayout) findViewById(R.id.selection_bar);
        selectionCountText = (TextView) findViewById(R.id.selection_count_text);
        bottomBar = (LinearLayout) findViewById(R.id.bottom_bar);
        btnNew = (Button) findViewById(R.id.btn_new);
        btnRefresh = (Button) findViewById(R.id.btn_refresh);
        btnSort = (Button) findViewById(R.id.btn_sort);
        btnSelectMode = (Button) findViewById(R.id.btn_select_mode);
        btnPaste = (Button) findViewById(R.id.btn_paste);
        btnSelAll = (Button) findViewById(R.id.btn_sel_all);
        btnSelInvert = (Button) findViewById(R.id.btn_sel_invert);
        btnSelAction = (Button) findViewById(R.id.btn_sel_action);
        btnSelCancel = (Button) findViewById(R.id.btn_sel_cancel);
        pickerBar = (LinearLayout) findViewById(R.id.picker_bar);
        pickerPathText = (TextView) findViewById(R.id.picker_path_text);
        btnPickerCancel = (Button) findViewById(R.id.btn_picker_cancel);
        btnPickerSelect = (Button) findViewById(R.id.btn_picker_select);
        panelOverlay = findViewById(R.id.panel_overlay);
        sidePanel = (LinearLayout) findViewById(R.id.side_panel);
        favoritesContainer = (LinearLayout) findViewById(R.id.favorites_container);

        breadcrumbBar = new BreadcrumbBar(this, breadcrumbScroll, breadcrumbContainer, new BreadcrumbBar.OnPathClickListener() {
            @Override
            public void onPathClicked(String path) {
                loadDirectory(new File(path));
            }
        });
        breadcrumbBar.setDarkTheme(darkTheme);
    }

    private void setupAdapter() {
        adapter = new FileEntryAdapter(this, thumbnailCache);
        adapter.setDarkTheme(darkTheme);
        adapter.setViewMode(prefs.getViewMode());
        adapter.setSelectionProvider(this);
        fileList.setAdapter(adapter);
        fileGrid.setAdapter(adapter);
        applyViewMode(prefs.getViewMode());
    }

    private boolean isPickerIntent(Intent intent) {
        if (intent == null) return false;
        String a = intent.getAction();
        return ACTION_OI_PICK_FILE.equals(a)
                || ACTION_OI_PICK_DIRECTORY.equals(a)
                || Intent.ACTION_GET_CONTENT.equals(a)
                || Intent.ACTION_PICK.equals(a);
    }

    private void setupPickerMode(Intent intent) {
        pickerMode = isPickerIntent(intent);
        pickerDirectoryOnly = false;
        pickerGetContent = false;
        pickerMimeType = null;
        if (!pickerMode) {
            if (pickerBar != null) pickerBar.setVisibility(View.GONE);
            return;
        }

        String action = intent != null ? intent.getAction() : null;
        pickerGetContent = Intent.ACTION_GET_CONTENT.equals(action);
        pickerDirectoryOnly = ACTION_OI_PICK_DIRECTORY.equals(action)
                || intent.getBooleanExtra(EXTRA_OI_DIRECTORIES_ONLY, false)
                || intent.getBooleanExtra("android.intent.extra.DIRECTORIES_ONLY", false);

        if (intent != null) {
            String mime = intent.getStringExtra(EXTRA_OI_FILTER_MIMETYPE);
            if (mime == null || mime.trim().length() == 0) mime = intent.getType();
            if (mime != null) {
                mime = mime.trim();
                if (mime.length() == 0 || "*/*".equals(mime)) mime = null;
            }
            pickerMimeType = mime;
        }

        if (bottomBar != null) bottomBar.setVisibility(View.GONE);
        if (selectionBar != null) selectionBar.setVisibility(View.GONE);
        if (pickerBar != null) pickerBar.setVisibility(View.VISIBLE);
        if (btnPaste != null) btnPaste.setVisibility(View.GONE);

        String title = intent != null ? intent.getStringExtra(EXTRA_OI_TITLE) : null;
        if ((title == null || title.trim().length() == 0) && intent != null) {
            title = intent.getStringExtra(Intent.EXTRA_TITLE);
        }
        if (title == null || title.trim().length() == 0) {
            title = getString(pickerDirectoryOnly ? R.string.picker_select_folder : R.string.picker_select_file);
        }
        if (titleText != null) titleText.setText(title);

        String btnText = intent != null ? intent.getStringExtra(EXTRA_OI_BUTTON_TEXT) : null;
        if (btnText == null || btnText.trim().length() == 0) {
            btnText = getString(pickerDirectoryOnly ? R.string.picker_pick_folder : R.string.picker_pick_file);
        }
        if (btnPickerSelect != null) {
            btnPickerSelect.setText(btnText);
            btnPickerSelect.setVisibility(pickerDirectoryOnly ? View.VISIBLE : View.GONE);
        }
        if (btnPickerCancel != null) {
            btnPickerCancel.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    setResult(RESULT_CANCELED);
                    finish();
                }
            });
        }
        if (btnPickerSelect != null) {
            btnPickerSelect.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (pickerDirectoryOnly) {
                        returnPickerDirectory();
                    }
                }
            });
        }

        updatePickerBar();
    }

    private String resolvePickerStartDir(Intent intent) {
        if (intent != null) {
            String p = intent.getStringExtra(EXTRA_OI_DIR_PATH);
            if (p == null || p.trim().length() == 0) p = intent.getStringExtra("path");
            if (p != null && p.trim().length() > 0) {
                File f = new File(p.trim());
                if (f.exists() && f.isFile()) f = f.getParentFile();
                if (f != null && f.exists() && f.isDirectory()) return f.getAbsolutePath();
            }
            try {
                Uri data = intent.getData();
                if (data != null) {
                    if ("file".equalsIgnoreCase(data.getScheme())) {
                        File f = new File(data.getPath());
                        if (f.exists() && f.isFile()) f = f.getParentFile();
                        if (f != null && f.exists() && f.isDirectory()) return f.getAbsolutePath();
                    }
                }
            } catch (Throwable ignored) { }
        }
        return resolveStartDir();
    }

    private void updatePickerBar() {
        if (!pickerMode || pickerPathText == null) return;
        String p = currentDir != null ? currentDir.getAbsolutePath() : "/";
        pickerPathText.setText(p);
        if (btnPickerSelect != null) {
            btnPickerSelect.setVisibility(pickerDirectoryOnly ? View.VISIBLE : View.GONE);
        }
    }

    private boolean pickerAllowsFile(String name) {
        if (pickerMimeType == null) return true;
        String mime = MimeTypeResolver.forName(name);
        if (mime == null || mime.length() == 0) mime = "application/octet-stream";
        String want = pickerMimeType.toLowerCase(java.util.Locale.US);
        String got = mime.toLowerCase(java.util.Locale.US);
        if (want.endsWith("/*")) {
            String prefix = want.substring(0, want.length() - 1);
            return got.startsWith(prefix);
        }
        return want.equals(got);
    }

    private void returnPickerFile(File file) {
        if (file == null) return;
        if (!file.exists() || !file.isFile()) {
            DialogFactory.showError(this, getString(R.string.err_not_found));
            return;
        }
        Intent src = getIntent();
        Intent result = new Intent();
        if (src != null && src.getExtras() != null) {
            try { result.putExtras(src.getExtras()); } catch (Throwable ignored) {}
        }
        result.putExtra(EXTRA_OI_FILENAME, file.getName());
        result.putExtra("path", file.getAbsolutePath());
        try {
            Uri uri;
            if (pickerGetContent) {
                uri = AppFileProvider.getUriForFile(this, file);
                result.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                try {
                    result.setDataAndType(uri, MimeTypeResolver.forName(file.getName()));
                } catch (Throwable t) {
                    result.setData(uri);
                }
                // ClipData for newer consumers
                try { ShareUtils.grantRead(result); } catch (Throwable ignored) {}
            } else {
                uri = Uri.fromFile(file);
                result.setData(uri);
            }
            result.putExtra(Intent.EXTRA_STREAM, uri);
        } catch (Throwable t) {
            try { result.setData(Uri.fromFile(file)); } catch (Throwable ignored) {}
        }
        setResult(RESULT_OK, result);
        finish();
    }

    private void returnPickerDirectory() {
        if (currentDir == null) return;
        File dir = currentDir;
        if (!dir.exists() || !dir.isDirectory()) {
            DialogFactory.showError(this, getString(R.string.err_not_found));
            return;
        }
        Intent src = getIntent();
        Intent result = new Intent();
        if (src != null && src.getExtras() != null) {
            try { result.putExtras(src.getExtras()); } catch (Throwable ignored) {}
        }
        result.putExtra(EXTRA_OI_FILENAME, dir.getName());
        result.putExtra("path", dir.getAbsolutePath());
        Uri uri = Uri.fromFile(dir);
        result.setData(uri);
        setResult(RESULT_OK, result);
        finish();
    }

    private void setupListeners() {
        btnMenu.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleSidePanel();
            }
        });
        panelOverlay.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                closeSidePanel();
            }
        });
        btnSearch.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showSearchDialog();
            }
        });
        btnViewMode.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleViewMode();
            }
        });
        btnViewMode.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                toggleShowHidden();
                return true;
            }
        });
        btnNew.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showNewItemDialog();
            }
        });
        btnRefresh.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (currentDir != null) loadDirectory(currentDir);
            }
        });
        btnSort.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showSortDialog();
            }
        });
        btnSelectMode.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleSelectionMode();
            }
        });
        btnPaste.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                performPaste();
            }
        });
        btnSelAll.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                selectAll();
            }
        });
        btnSelInvert.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                invertSelection();
            }
        });
        btnSelAction.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showSelectionActions();
            }
        });
        btnSelCancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                exitSelectionMode();
            }
        });

        AdapterView.OnItemClickListener clickListener = new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                FileEntry entry = adapter.getItem(position);
                if (entry != null) handleItemClick(entry);
            }
        };
        AdapterView.OnItemLongClickListener longClickListener = new AdapterView.OnItemLongClickListener() {
            @Override
            public boolean onItemLongClick(AdapterView<?> parent, View view, int position, long id) {
                if (pickerMode) return false;
                FileEntry entry = adapter.getItem(position);
                if (entry == null) return false;
                if (!selectionMode) {
                    enterSelectionMode();
                    toggleSelection(entry.path);
                    DialogFactory.toast(MainActivity.this, R.string.selection_mode_on);
                    return true;
                }
                // In selection mode, long press toggles item selection.
                toggleSelection(entry.path);
                return true;
            }
        };
        fileList.setOnItemClickListener(clickListener);
        fileList.setOnItemLongClickListener(longClickListener);
        fileGrid.setOnItemClickListener(clickListener);
        fileGrid.setOnItemLongClickListener(longClickListener);
    }

    private void setupQuickAccess() {
        bindQuickAccess(R.id.qa_internal, StoragePaths.getPrimaryStorage());
        bindQuickAccess(R.id.qa_root, StoragePaths.getRoot());
        bindQuickAccess(R.id.qa_downloads, StoragePaths.getDownloads());
        bindQuickAccess(R.id.qa_music, StoragePaths.getMusic());
        bindQuickAccess(R.id.qa_pictures, StoragePaths.getPictures());
        bindQuickAccess(R.id.qa_movies, StoragePaths.getMovies());

        View rootQa = findViewById(R.id.qa_root);
        if (rootQa != null) {
            rootQa.setOnLongClickListener(new View.OnLongClickListener() {
                @Override
                public boolean onLongClick(View v) {
                    requestRootAccess();
                    return true;
                }
            });
        }

        View addFav = findViewById(R.id.qa_add_favorite);
        addFav.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                addCurrentToFavorites();
            }
        });

        View settings = findViewById(R.id.qa_settings);
        settings.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                closeSidePanel();
                Intent i = new Intent(MainActivity.this, SettingsActivity.class);
                i.putExtra(SettingsActivity.EXTRA_CURRENT_DIR, currentDir != null ? currentDir.getAbsolutePath() : "");
                startActivityForResult(i, REQ_SETTINGS);
            }
        });

        View appMgr = findViewById(R.id.qa_app_manager);
        appMgr.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                closeSidePanel();
                startActivity(new Intent(MainActivity.this, AppManagerActivity.class));
            }
        });

        View books = findViewById(R.id.qa_books);
        books.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                closeSidePanel();
                showCategoryBrowser("books");
            }
        });

        View taskManager = findViewById(R.id.qa_task_manager);
        if (taskManager != null) {
            taskManager.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    closeSidePanel();
                    startActivity(new Intent(MainActivity.this, TaskManagerActivity.class));
                }
            });
        }

        View storageAnalyzer = findViewById(R.id.qa_storage_analyzer);
        if (storageAnalyzer != null) {
            storageAnalyzer.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    closeSidePanel();
                    Intent i = new Intent(MainActivity.this, StorageAnalyzerActivity.class);
                    if (currentDir != null) i.putExtra(StorageAnalyzerActivity.EXTRA_PATH, currentDir.getAbsolutePath());
                    startActivity(i);
                }
            });
        }

        View ftp = findViewById(R.id.qa_ftp);
        ftp.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                closeSidePanel();
                showFtpDialog();
            }
        });

        View recycle = findViewById(R.id.qa_recycle_bin);
        recycle.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                closeSidePanel();
                showRecycleBinDialog();
            }
        });

        View tabs = findViewById(R.id.qa_tabs);
        if (tabs != null) tabs.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                closeSidePanel();
                showTabsDialog();
            }
        });

        View advSearch = findViewById(R.id.qa_advanced_search);
        if (advSearch != null) advSearch.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                closeSidePanel();
                showAdvancedSearchDialog();
            }
        });
    }

    private void requestRootAccess() {
        closeSidePanel();
        new AlertDialog.Builder(this)
                .setTitle(R.string.root_access_title)
                .setMessage(R.string.root_access_message)
                .setPositiveButton(R.string.ok, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        showLoading(true);
                        new android.os.AsyncTask<Void, Void, Boolean>() {
                            @Override
                            protected Boolean doInBackground(Void... params) {
                                try {
                                    com.cleanexplorer.filemanager.core.fs.RootShell.resetAvailabilityCache();
                                    return Boolean.valueOf(com.cleanexplorer.filemanager.core.fs.RootShell.isRootAvailable());
                                } catch (Throwable t) {
                                    return Boolean.FALSE;
                                }
                            }
                            @Override
                            protected void onPostExecute(Boolean ok) {
                                showLoading(false);
                                if (Boolean.TRUE.equals(ok)) {
                                    prefs.setRootModeEnabled(true);
                                    DialogFactory.toast(MainActivity.this, R.string.root_access_granted);
                                    loadDirectory(StoragePaths.getRoot());
                                } else {
                                    prefs.setRootModeEnabled(false);
                                    DialogFactory.showError(MainActivity.this, getString(R.string.root_access_denied));
                                }
                            }
                        }.execute();
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void bindQuickAccess(int viewId, final File target) {
        View v = findViewById(viewId);
        v.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                closeSidePanel();
                if (target != null) {
                    loadDirectory(target);
                }
            }
        });
    }

    private void refreshFavorites() {
        favoritesContainer.removeAllViews();
        List<Bookmark> bookmarks = bookmarkStore.getAll();
        if (bookmarks.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText(R.string.no_favorites_yet);
            int p = dp(12);
            empty.setPadding(p, p, p, p);
            empty.setTextSize(13);
            empty.setGravity(android.view.Gravity.CENTER);
            empty.setTextColor(getResources().getColor(R.color.gb_text_dim));
            favoritesContainer.addView(empty);
            return;
        }
        for (int i = 0; i < bookmarks.size(); i++) {
            final Bookmark b = bookmarks.get(i);
            TextView tv = new TextView(this);
            tv.setText(b.name);
            tv.setTextSize(14);
            tv.setSingleLine(true);
            tv.setEllipsize(android.text.TextUtils.TruncateAt.END);
            int padH = dp(12);
            int padV = dp(10);
            tv.setPadding(padH, padV, padH, padV);
            tv.setTextColor(getResources().getColor(R.color.gb_text));
            tv.setBackgroundResource(R.drawable.list_selector_gb);
            tv.setClickable(true);
            tv.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    closeSidePanel();
                    loadDirectory(new File(b.path));
                }
            });
            tv.setOnLongClickListener(new View.OnLongClickListener() {
                @Override
                public boolean onLongClick(View v) {
                    confirmRemoveFavorite(b);
                    return true;
                }
            });
            favoritesContainer.addView(tv);
        }
    }

    private void addCurrentToFavorites() {
        if (currentDir == null) return;
        String path = currentDir.getAbsolutePath();
        String name = currentDir.getName();
        if (name == null || name.length() == 0) name = path;
        boolean added = bookmarkStore.add(name, path);
        if (added) {
            DialogFactory.toast(this, R.string.favorite_added);
            refreshFavorites();
        } else {
            DialogFactory.toast(this, R.string.favorite_exists);
        }
    }

    private void confirmRemoveFavorite(final Bookmark b) {
        new AlertDialog.Builder(this)
                .setTitle(R.string.remove_favorite)
                .setMessage(getString(R.string.remove_favorite_confirm) + "\n" + b.path)
                .setPositiveButton(R.string.yes, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        bookmarkStore.remove(b.path);
                        refreshFavorites();
                        DialogFactory.toast(MainActivity.this, R.string.favorite_removed);
                    }
                })
                .setNegativeButton(R.string.no, null)
                .show();
    }

    // ---------------- Navigation / listing ----------------

    private void loadDirectory(File dir) {
        loadDirectory(dir, null);
    }

    private void loadDirectory(final File dir, final String searchQuery) {
        if (dir != null) {
            currentDir = dir;
            syncActiveTab();
        }
        if (dir == null) return;
        closeSidePanel();
        if (listTask != null) {
            listTask.cancel(true);
        }

        currentDir = dir;
        if (!pickerMode) {
            titleText.setText(dir.getName() != null && dir.getName().length() > 0 ? dir.getName() : dir.getAbsolutePath());
        }
        breadcrumbBar.setPath(dir.getAbsolutePath());
        updatePickerBar();
        showLoading(true);

        listTask = new ListDirectoryTask(repository, dir, prefs.isShowHidden(), prefs.getSortOption(),
                prefs.isRootModeEnabled(), searchQuery, new TaskCallback<DirectoryRepository.ListResult>() {
                    @Override
                    public void onResult(DirectoryRepository.ListResult result) {
                        showLoading(false);
                        if (result == null) return;
                        if (result.errorMessage != null) {
                            adapter.setItems(new ArrayList<FileEntry>());
                            emptyText.setVisibility(View.VISIBLE);
                            emptyText.setText(result.errorMessage);
                            updateStatus(0, dir);
                            if (result.errorMessage.contains("Cannot read")) {
                                String msg = getString(R.string.err_read_folder) + "\n" + dir.getAbsolutePath();
                                if (!PermissionUtils.hasStoragePermission(MainActivity.this)) {
                                    msg += "\n\n" + getString(R.string.permission_storage_message);
                                } else if (!prefs.isRootModeEnabled() && StoragePaths.isRootLike(dir)) {
                                    msg += "\n\n" + getString(R.string.root_access_hint);
                                }
                                DialogFactory.showError(MainActivity.this, msg);
                                if (!PermissionUtils.hasStoragePermission(MainActivity.this)) {
                                    maybeRequestStoragePermission(false);
                                }
                            }
                            return;
                        }
                        adapter.setItems(result.entries);
                        boolean empty = result.entries.isEmpty();
                        emptyText.setVisibility(empty ? View.VISIBLE : View.GONE);
                        emptyText.setText(searchQuery != null ? R.string.no_results : R.string.empty_folder);
                        updateStatus(result.entries.size(), dir);
                    }
                });
        listTask.execute();
    }

    private void showLoading(boolean loading) {
        loadingProgress.setVisibility(loading ? View.VISIBLE : View.GONE);
        if (loading) {
            emptyText.setVisibility(View.GONE);
        }
    }

    private void updateStatus(int count, File dir) {
        StringBuilder sb = new StringBuilder();
        sb.append(getString(R.string.item_count, count));
        try {
            File statDir = dir != null ? dir : StoragePaths.getPrimaryStorage();
            if (statDir != null) {
                long free = statDir.getUsableSpace();
                if (free > 0) {
                    sb.append("  •  ").append(getString(R.string.free_space, FileFormatUtils.formatSize(free)));
                }
            }
        } catch (Throwable ignored) {
        }
        statusText.setText(sb.toString());

        // Title shows current folder name (Gingerbread spec).
        if (!pickerMode && dir != null) {
            String name = dir.getName();
            if (name == null || name.length() == 0 || "/".equals(dir.getAbsolutePath())) {
                name = getString(R.string.qa_root);
            }
            titleText.setText(name);
        }
        updatePickerBar();
    }


    private void handleItemClick(FileEntry entry) {
        if (pickerMode) {
            if (entry == null) return;
            if (entry.isDirectory) {
                loadDirectory(new File(entry.path));
            } else if (!pickerDirectoryOnly) {
                if (pickerAllowsFile(entry.name)) {
                    returnPickerFile(new File(entry.path));
                } else {
                    DialogFactory.toast(this, R.string.picker_type_not_allowed);
                }
            }
            return;
        }
        if (selectionMode) {
            toggleSelection(entry.path);
            return;
        }
        if (entry.isDirectory) {
            loadDirectory(new File(entry.path));
        } else {
            openFile(entry);
        }
    }

    private void openFile(FileEntry entry) {
        File file = new File(entry.path);
        if (!file.exists()) {
            DialogFactory.showError(this, getString(R.string.err_not_found));
            return;
        }
        String lower = entry.name == null ? "" : entry.name.toLowerCase();
        String ext = MimeTypeResolver.extension(lower);

        // Images: built-in viewer
        if (IconResolver.isImage(ext)) {
            Intent i = new Intent(this, ImageViewerActivity.class);
            i.putExtra(ImageViewerActivity.EXTRA_PATH, entry.path);
            startActivity(i);
            return;
        }

        // EPUB / FB2 / HTML: built-in viewer
        if ("epub".equals(ext) || "fb2".equals(ext) || "html".equals(ext) || "htm".equals(ext) || "xhtml".equals(ext) || "mhtml".equals(ext)) {
            Intent i = new Intent(this, EbookViewerActivity.class);
            i.putExtra(EbookViewerActivity.EXTRA_PATH, entry.path);
            startActivity(i);
            return;
        }

        // Archives: offer extract/open
        if (MimeTypeResolver.isArchive(entry.name)) {
            showArchiveOpenOptions(entry);
            return;
        }

        // Text-like files: open in editor
        if (isTextFile(lower)) {
            Intent i = new Intent(this, TextEditorActivity.class);
            i.putExtra(TextEditorActivity.EXTRA_PATH, entry.path);
            startActivity(i);
            return;
        }

        // CBZ comics: built-in lightweight viewer
        if (lower.endsWith(".cbz")) {
            Intent i = new Intent(this, ComicViewerActivity.class);
            i.putExtra(ComicViewerActivity.EXTRA_PATH, entry.path);
            startActivity(i);
            return;
        }

        // CBR/PDF: no lightweight pure-Java/internal engine bundled; open externally.
        if (lower.endsWith(".cbr") || lower.endsWith(".pdf")) {
            openWithExternal(entry);
            return;
        }

        String mime = MimeTypeResolver.forName(entry.name);
        try {
            Uri uri = ShareUtils.uriForFile(this, file);
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setDataAndType(uri, mime);
            ShareUtils.grantRead(intent);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(Intent.createChooser(intent, getString(R.string.open)));
        } catch (Throwable t) {
            // Fallback generic.
            try {
                Uri uri = ShareUtils.uriForFile(this, file);
                Intent intent = new Intent(Intent.ACTION_VIEW);
                intent.setDataAndType(uri, "application/octet-stream");
                ShareUtils.grantRead(intent);
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(intent);
            } catch (Throwable t2) {
                DialogFactory.showError(this, getString(R.string.no_app_found));
            }
        }
    }

    private boolean isTextFile(String lowerName) {
        String ext = MimeTypeResolver.extension(lowerName);
        if (ext.length() == 0) return false;
        return IconResolver.isTextLike(ext);
    }

    private void showArchiveOpenOptions(final FileEntry entry) {
        String[] options = new String[] {
                getString(R.string.action_extract),
                getString(R.string.action_extract_to),
                getString(R.string.action_open_with)
        };
        new AlertDialog.Builder(this)
                .setTitle(entry.name)
                .setItems(options, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        if (which == 0) {
                            extractZip(new File(entry.path), currentDir);
                        } else if (which == 1) {
                            showExtractToDialog(new File(entry.path));
                        } else {
                            openWithExternal(entry);
                        }
                    }
                })
                .show();
    }

    private void openWithExternal(FileEntry entry) {
        File file = new File(entry.path);
        String mime = MimeTypeResolver.forName(entry.name);
        try {
            Uri uri = ShareUtils.uriForFile(this, file);
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setDataAndType(uri, mime);
            ShareUtils.grantRead(intent);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(Intent.createChooser(intent, getString(R.string.action_open_with)));
        } catch (Throwable t) {
            DialogFactory.showError(this, getString(R.string.no_app_found));
        }
    }

    private void installApk(FileEntry entry) {
        if (entry == null || entry.path == null) return;
        File file = new File(entry.path);
        if (!file.exists() || !file.isFile()) {
            DialogFactory.showError(this, getString(R.string.err_not_found));
            return;
        }
        try {
            Uri uri = ShareUtils.uriForInstall(this, file);
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setDataAndType(uri, "application/vnd.android.package-archive");
            ShareUtils.grantRead(intent);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
        } catch (Throwable t) {
            DialogFactory.showError(this, getString(R.string.no_app_found));
        }
    }

    private void addFavoritePath(String path, String name) {
        if (path == null) return;
        String label = (name == null || name.trim().length() == 0) ? path : name;
        boolean added = bookmarkStore.add(label, path);
        if (added) {
            DialogFactory.toast(this, R.string.favorite_added);
            refreshFavorites();
        } else {
            DialogFactory.toast(this, R.string.favorite_exists);
        }
    }

    private void showOpenAsDialog(final FileEntry entry) {
        final String[] labels = new String[] {
                getString(R.string.open_as_text),
                getString(R.string.open_as_image),
                getString(R.string.open_as_audio),
                getString(R.string.open_as_video),
                getString(R.string.open_as_other)
        };
        new AlertDialog.Builder(this)
                .setTitle(R.string.action_open_as)
                .setItems(labels, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        File file = new File(entry.path);
                        if (!file.exists()) {
                            DialogFactory.showError(MainActivity.this, getString(R.string.err_not_found));
                            return;
                        }
                        if (which == 0) {
                            Intent i = new Intent(MainActivity.this, TextEditorActivity.class);
                            i.putExtra(TextEditorActivity.EXTRA_PATH, entry.path);
                            startActivity(i);
                            return;
                        }
                        String mime = "*/*";
                        if (which == 1) mime = "image/*";
                        else if (which == 2) mime = "audio/*";
                        else if (which == 3) mime = "video/*";
                        else mime = "application/octet-stream";
                        try {
                            Uri uri = ShareUtils.uriForFile(MainActivity.this, file);
                            Intent intent = new Intent(Intent.ACTION_VIEW);
                            intent.setDataAndType(uri, mime);
                            ShareUtils.grantRead(intent);
                            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                            startActivity(Intent.createChooser(intent, getString(R.string.action_open_as)));
                        } catch (Throwable t) {
                            DialogFactory.showError(MainActivity.this, getString(R.string.no_app_found));
                        }
                    }
                })
                .show();
    }

    // ---------------- Side panel ----------------

    private void toggleSidePanel() {
        if (sidePanel.getVisibility() == View.VISIBLE) {
            closeSidePanel();
        } else {
            openSidePanel();
        }
    }

    private void openSidePanel() {
        refreshFavorites();
        panelOverlay.setVisibility(View.VISIBLE);
        sidePanel.setVisibility(View.VISIBLE);
    }

    private void closeSidePanel() {
        panelOverlay.setVisibility(View.GONE);
        sidePanel.setVisibility(View.GONE);
    }

    // ---------------- Selection mode ----------------

    private void toggleSelectionMode() {
        if (selectionMode) {
            exitSelectionMode();
        } else {
            enterSelectionMode();
        }
    }

    private void enterSelectionMode() {
        selectionMode = true;
        selectedPaths.clear();
        selectionBar.setVisibility(View.VISIBLE);
        updateSelectionCount();
        adapter.notifyDataSetChanged();
    }

    private void exitSelectionMode() {
        selectionMode = false;
        selectedPaths.clear();
        selectionBar.setVisibility(View.GONE);
        adapter.notifyDataSetChanged();
    }

    private void toggleSelection(String path) {
        if (path == null) return;
        if (selectedPaths.contains(path)) {
            selectedPaths.remove(path);
        } else {
            selectedPaths.add(path);
        }
        updateSelectionCount();
        adapter.notifyDataSetChanged();
    }

    private void updateSelectionCount() {
        selectionCountText.setText(getString(R.string.selected_count, selectedPaths.size()));
    }

    private void selectAll() {
        selectedPaths.clear();
        List<FileEntry> items = adapter.getItems();
        for (int i = 0; i < items.size(); i++) {
            selectedPaths.add(items.get(i).path);
        }
        updateSelectionCount();
        adapter.notifyDataSetChanged();
    }

    private void invertSelection() {
        Set<String> next = new HashSet<String>();
        List<FileEntry> items = adapter.getItems();
        for (int i = 0; i < items.size(); i++) {
            String p = items.get(i).path;
            if (!selectedPaths.contains(p)) {
                next.add(p);
            }
        }
        selectedPaths.clear();
        selectedPaths.addAll(next);
        updateSelectionCount();
        adapter.notifyDataSetChanged();
    }

    @Override
    public boolean isSelectionMode() {
        return selectionMode;
    }

    @Override
    public boolean isSelected(String path) {
        return path != null && selectedPaths.contains(path);
    }

    @Override
    public void onItemChecked(String path, boolean checked) {
        if (path == null) return;
        if (checked) selectedPaths.add(path);
        else selectedPaths.remove(path);
        updateSelectionCount();
    }

    private List<FileEntry> getSelectedEntries() {
        ArrayList<FileEntry> result = new ArrayList<FileEntry>();
        List<FileEntry> items = adapter.getItems();
        for (int i = 0; i < items.size(); i++) {
            FileEntry e = items.get(i);
            if (selectedPaths.contains(e.path)) {
                result.add(e);
            }
        }
        return result;
    }

    // ---------------- Clipboard / operations ----------------

    private void copyToClipboard(List<String> paths, int action) {
        clipboardPaths.clear();
        if (paths != null) {
            clipboardPaths.addAll(paths);
        }
        clipboardAction = action;
        updatePasteVisibility();
        if (action == CLIP_COPY) {
            DialogFactory.toast(this, R.string.items_copied);
        } else if (action == CLIP_CUT) {
            DialogFactory.toast(this, R.string.items_cut);
        }
    }

    private void updatePasteVisibility() {
        boolean show = !pickerMode && clipboardAction != CLIP_NONE && !clipboardPaths.isEmpty();
        btnPaste.setVisibility(show ? View.VISIBLE : View.GONE);
    }

    private void performPaste() {
        if (clipboardAction == CLIP_NONE || clipboardPaths.isEmpty()) {
            DialogFactory.toast(this, R.string.clipboard_empty);
            return;
        }
        if (currentDir == null) return;
        final List<File> sources = FileOperator.toFiles(clipboardPaths);
        if (sources.isEmpty()) return;

        // Prevent copying folder into itself.
        for (int i = 0; i < sources.size(); i++) {
            File src = sources.get(i);
            if (src.isDirectory() && SafePath.isInside(currentDir.getAbsolutePath(), src.getAbsolutePath())) {
                DialogFactory.showError(this, getString(R.string.cannot_copy_into_self));
                return;
            }
        }

        final boolean move = (clipboardAction == CLIP_CUT);
        final int op = move ? FileOperationTask.OP_MOVE : FileOperationTask.OP_COPY;
        String title = getString(move ? R.string.moving : R.string.copying);

        runFileOperation(op, sources, currentDir, title, new Runnable() {
            @Override
            public void run() {
                if (move) {
                    clipboardPaths.clear();
                    clipboardAction = CLIP_NONE;
                    updatePasteVisibility();
                }
                loadDirectory(currentDir);
            }
        });
    }

    private void confirmDelete(final List<String> paths, String singleName) {
        if (paths == null || paths.isEmpty()) return;
        String message;
        if (paths.size() == 1) {
            message = getString(R.string.delete_confirm_one, singleName != null ? singleName : new File(paths.get(0)).getName());
        } else {
            message = getString(R.string.delete_confirm_many, paths.size());
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.delete_title)
                .setMessage(message)
                .setPositiveButton(R.string.recycle_bin_title, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        moveToRecycleBinAsync(paths);
                    }
                })
                .setNeutralButton(R.string.recycle_delete_perm, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        runFileOperation(FileOperationTask.OP_DELETE, FileOperator.toFiles(paths), null,
                                getString(R.string.deleting), new Runnable() {
                                    @Override
                                    public void run() {
                                        exitSelectionMode();
                                        loadDirectory(currentDir);
                                    }
                                });
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void moveToRecycleBinAsync(final List<String> paths) {
        final android.app.ProgressDialog pd = new android.app.ProgressDialog(this);
        pd.setMessage(getString(R.string.deleting));
        pd.setIndeterminate(true);
        pd.setCancelable(false);
        pd.show();
        new android.os.AsyncTask<Void, Void, Object[]>() {
            @Override
            protected Object[] doInBackground(Void... params) {
                com.cleanexplorer.filemanager.core.fs.RecycleBinManager bin =
                        new com.cleanexplorer.filemanager.core.fs.RecycleBinManager(MainActivity.this);
                int ok = 0;
                String lastErr = null;
                for (int i = 0; i < paths.size(); i++) {
                    try {
                        bin.moveToBin(new File(paths.get(i)));
                        ok++;
                    } catch (Throwable t) {
                        lastErr = String.valueOf(t.getMessage());
                    }
                }
                return new Object[] { Integer.valueOf(ok), Integer.valueOf(paths.size()), lastErr };
            }
            @Override
            protected void onPostExecute(Object[] result) {
                try { pd.dismiss(); } catch (Throwable ignored) {}
                int ok = ((Integer) result[0]).intValue();
                int total = ((Integer) result[1]).intValue();
                String err = (String) result[2];
                if (ok > 0) {
                    DialogFactory.toast(MainActivity.this, getString(R.string.recycle_moved) + " (" + ok + "/" + total + ")");
                }
                if (ok < total && err != null) {
                    DialogFactory.showError(MainActivity.this, err);
                }
                exitSelectionMode();
                loadDirectory(currentDir);
            }
        }.execute();
    }

    private void showRenameDialog(final FileEntry entry) {
        DialogFactory.showTextInput(this, getString(R.string.rename_title), entry.name, getString(R.string.name_hint),
                new DialogFactory.TextCallback() {
                    @Override
                    public void onText(String text) {
                        String newName = SafePath.sanitizeName(text);
                        if (!SafePath.isValidName(newName)) {
                            DialogFactory.showError(MainActivity.this, getString(R.string.name_invalid));
                            return;
                        }
                        boolean ok = FileOperator.rename(new File(entry.path), newName, prefs.isRootModeEnabled());
                        if (ok) {
                            loadDirectory(currentDir);
                        } else {
                            DialogFactory.showError(MainActivity.this, getString(R.string.rename_failed));
                        }
                    }
                });
    }

    private void shareFiles(List<String> paths) {
        try {
            if (paths == null || paths.isEmpty()) return;
            ArrayList<File> files = new ArrayList<File>();
            String mime = "*/*";
            for (int i = 0; i < paths.size(); i++) {
                String p = paths.get(i);
                if (p == null) continue;
                File f = new File(p);
                if (!f.exists() || f.isDirectory()) continue;
                if (files.isEmpty()) mime = MimeTypeResolver.forName(f.getName());
                files.add(f);
            }
            if (files.isEmpty()) {
                DialogFactory.showError(this, getString(R.string.err_open_file));
                return;
            }
            ArrayList<Uri> uris = ShareUtils.urisForFiles(this, files);
            if (uris.isEmpty()) {
                DialogFactory.showError(this, getString(R.string.err_open_file));
                return;
            }
            if (uris.size() == 1) {
                Intent intent = new Intent(Intent.ACTION_SEND);
                intent.setType(mime);
                intent.putExtra(Intent.EXTRA_STREAM, uris.get(0));
                ShareUtils.grantRead(intent);
                startActivity(Intent.createChooser(intent, getString(R.string.action_share)));
            } else {
                Intent intent = new Intent(Intent.ACTION_SEND_MULTIPLE);
                intent.setType("*/*");
                intent.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris);
                ShareUtils.grantRead(intent);
                startActivity(Intent.createChooser(intent, getString(R.string.action_share)));
            }
        } catch (Throwable t) {
            DialogFactory.showError(this, getString(R.string.open_failed));
        }
    }

    // ---------------- New / compress / extract ----------------

    private void showNewItemDialog() {
        String[] options = new String[] { getString(R.string.new_folder), getString(R.string.new_text_file) };
        new AlertDialog.Builder(this)
                .setTitle(R.string.new_item_title)
                .setItems(options, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        if (which == 0) showCreateFolderDialog();
                        else showCreateFileDialog();
                    }
                })
                .show();
    }

    private void showCreateFolderDialog() {
        DialogFactory.showTextInput(this, getString(R.string.new_folder), "", getString(R.string.name_hint),
                new DialogFactory.TextCallback() {
                    @Override
                    public void onText(String text) {
                        String name = SafePath.sanitizeName(text);
                        if (!SafePath.isValidName(name)) {
                            DialogFactory.showError(MainActivity.this, getString(R.string.name_invalid));
                            return;
                        }
                        File dir = new File(currentDir, name);
                        if (dir.exists()) {
                            DialogFactory.showError(MainActivity.this, getString(R.string.already_exists));
                            return;
                        }
                        boolean ok = FileOperator.mkdir(dir, prefs.isRootModeEnabled());
                        if (ok) {
                            DialogFactory.toast(MainActivity.this, R.string.folder_created);
                            loadDirectory(currentDir);
                        } else {
                            DialogFactory.showError(MainActivity.this, getString(R.string.create_failed));
                        }
                    }
                });
    }

    private void showCreateFileDialog() {
        DialogFactory.showTextInput(this, getString(R.string.new_text_file), ".txt", getString(R.string.name_hint),
                new DialogFactory.TextCallback() {
                    @Override
                    public void onText(String text) {
                        String name = SafePath.sanitizeName(text);
                        if (!SafePath.isValidName(name)) {
                            DialogFactory.showError(MainActivity.this, getString(R.string.name_invalid));
                            return;
                        }
                        File f = new File(currentDir, name);
                        if (f.exists()) {
                            DialogFactory.showError(MainActivity.this, getString(R.string.already_exists));
                            return;
                        }
                        boolean ok = false;
                        try {
                            ok = f.createNewFile();
                        } catch (Exception e) {
                            ok = false;
                        }
                        if (!ok && prefs.isRootModeEnabled()) {
                            // Best effort via shell.
                            ok = com.cleanexplorer.filemanager.core.fs.RootShell.run("touch " + com.cleanexplorer.filemanager.core.fs.RootShell.escape(f.getAbsolutePath()), 5000).exitCode == 0;
                        }
                        if (ok) {
                            DialogFactory.toast(MainActivity.this, R.string.file_created);
                            loadDirectory(currentDir);
                        } else {
                            DialogFactory.showError(MainActivity.this, getString(R.string.create_failed));
                        }
                    }
                });
    }

    private void compressPaths(final List<String> paths) {
        if (paths == null || paths.isEmpty()) return;
        final List<File> sources = FileOperator.toFiles(paths);
        final String[] formats = new String[] {"ZIP (.zip)", "TAR (.tar)", "TAR.GZ (.tar.gz)"};
        final String[] formatKeys = new String[] {"zip", "tar", "tar.gz"};
        new AlertDialog.Builder(this)
                .setTitle(R.string.action_compress)
                .setItems(formats, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        final String format = formatKeys[which];
                        String defaultName = ArchiveManager.suggestedArchiveName(sources, format);
                        DialogFactory.showTextInput(MainActivity.this, getString(R.string.action_compress), defaultName, getString(R.string.name_hint),
                                new DialogFactory.TextCallback() {
                                    @Override
                                    public void onText(String text) {
                                        String name = SafePath.sanitizeName(text);
                                        if (name.length() == 0) name = ArchiveManager.suggestedArchiveName(sources, format);
                                        String lower = name.toLowerCase();
                                        if ("zip".equals(format) && !lower.endsWith(".zip")) name = name + ".zip";
                                        if ("tar".equals(format) && !lower.endsWith(".tar")) name = name + ".tar";
                                        if ("tar.gz".equals(format) && !lower.endsWith(".tar.gz") && !lower.endsWith(".tgz")) name = name + ".tar.gz";
                                        if (!SafePath.isValidName(name)) {
                                            DialogFactory.showError(MainActivity.this, getString(R.string.name_invalid));
                                            return;
                                        }
                                        File out = new File(currentDir, name);
                                        if (out.exists()) {
                                            out = SafePath.makeUnique(out);
                                        }
                                        runFileOperation(FileOperationTask.OP_COMPRESS, sources, out,
                                                getString(R.string.compressing), new Runnable() {
                                                    @Override
                                                    public void run() {
                                                        loadDirectory(currentDir);
                                                    }
                                                });
                                    }
                                });
                    }
                })
                .show();
    }

    private void extractZip(final File archiveFile, File destDir) {
        if (archiveFile == null || !archiveFile.exists()) {
            DialogFactory.showError(this, getString(R.string.err_not_found));
            return;
        }
        if (destDir == null) destDir = currentDir;
        final File targetDir = destDir;
        ArrayList<File> src = new ArrayList<File>();
        src.add(archiveFile);
        runFileOperation(FileOperationTask.OP_EXTRACT, src, targetDir,
                getString(R.string.extracting), new Runnable() {
                    @Override
                    public void run() {
                        loadDirectory(currentDir);
                    }
                });
    }

    private void showExtractToDialog(final File archiveFile) {
        final String suggested = ArchiveManager.suggestedExtractFolderName(archiveFile.getName());
        DialogFactory.showTextInput(this, getString(R.string.action_extract_to), suggested, getString(R.string.name_hint),
                new DialogFactory.TextCallback() {
                    @Override
                    public void onText(String text) {
                        String name = SafePath.sanitizeName(text);
                        if (!SafePath.isValidName(name)) {
                            DialogFactory.showError(MainActivity.this, getString(R.string.name_invalid));
                            return;
                        }
                        File dest = new File(currentDir, name);
                        if (!dest.exists()) {
                            //noinspection ResultOfMethodCallIgnored
                            dest.mkdirs();
                        }
                        extractZip(archiveFile, dest);
                    }
                });
    }

    // ---------------- Search / sort / view mode ----------------

    private void showSearchDialog() {
        final EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setHint(R.string.search_hint);
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        input.setTextColor(getResources().getColor(R.color.gb_text));
        input.setHintTextColor(getResources().getColor(R.color.gb_text_dim));
        int pad = dp(16);
        LinearLayout container = new LinearLayout(this);
        container.setPadding(pad, dp(8), pad, 0);
        container.addView(input, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        new AlertDialog.Builder(this)
                .setTitle(R.string.search_title)
                .setView(container)
                .setPositiveButton(R.string.menu_search, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        String q = input.getText().toString();
                        if (q == null || q.trim().length() == 0) {
                            loadDirectory(currentDir);
                        } else {
                            loadDirectory(currentDir, q.trim());
                        }
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .setNeutralButton(R.string.action_clear, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        loadDirectory(currentDir);
                    }
                })
                .show();
    }

    private void showSortDialog() {
        final String[] options = new String[] {
                getString(R.string.sort_name),
                getString(R.string.sort_type),
                getString(R.string.sort_size),
                getString(R.string.sort_date)
        };
        int current = sortIndex(prefs.getSortOption());
        new AlertDialog.Builder(this)
                .setTitle(R.string.sort_title)
                .setSingleChoiceItems(options, current, null)
                .setPositiveButton(R.string.ok, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        AlertDialog ad = (AlertDialog) dialog;
                        int selected = ad.getListView().getCheckedItemPosition();
                        SortOption currentSort = prefs.getSortOption();
                        int field = sortFieldFromIndex(selected);
                        boolean asc = currentSort.ascending;
                        // Toggle asc/desc if same field selected.
                        if (field == currentSort.field) {
                            asc = !asc;
                        } else {
                            // Defaults: name/type asc, size/date desc.
                            asc = (field == SortOption.BY_NAME || field == SortOption.BY_TYPE);
                        }
                        prefs.setSortOption(new SortOption(field, asc));
                        loadDirectory(currentDir);
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private int sortIndex(SortOption option) {
        switch (option.field) {
            case SortOption.BY_TYPE: return 1;
            case SortOption.BY_SIZE: return 2;
            case SortOption.BY_DATE: return 3;
            case SortOption.BY_NAME:
            default: return 0;
        }
    }

    private int sortFieldFromIndex(int index) {
        switch (index) {
            case 1: return SortOption.BY_TYPE;
            case 2: return SortOption.BY_SIZE;
            case 3: return SortOption.BY_DATE;
            case 0:
            default: return SortOption.BY_NAME;
        }
    }

    private void toggleViewMode() {
        int mode = adapter.getViewMode() == AppPreferences.VIEW_LIST ? AppPreferences.VIEW_GRID : AppPreferences.VIEW_LIST;
        prefs.setViewMode(mode);
        adapter.setViewMode(mode);
        applyViewMode(mode);
        DialogFactory.toast(this, mode == AppPreferences.VIEW_GRID ? R.string.view_grid : R.string.view_list);
    }

    private void toggleShowHidden() {
        boolean next = !prefs.isShowHidden();
        prefs.setShowHidden(next);
        DialogFactory.toast(this, next ? R.string.show_hidden_on : R.string.show_hidden_off);
        if (currentDir != null) loadDirectory(currentDir);
    }

    private void applyViewMode(int mode) {
        if (mode == AppPreferences.VIEW_GRID) {
            fileList.setVisibility(View.GONE);
            fileGrid.setVisibility(View.VISIBLE);
            // Currently showing grid -> button offers switch to list view.
            btnViewMode.setImageResource(R.drawable.ic_menu_list);
        } else {
            fileGrid.setVisibility(View.GONE);
            fileList.setVisibility(View.VISIBLE);
            // Currently showing list -> button offers switch to grid view.
            btnViewMode.setImageResource(R.drawable.ic_menu_view);
        }
    }

    // ---------------- File operations (async) ----------------

    private void runFileOperation(int op, List<File> sources, File destination, String title,
                                  final Runnable onSuccess) {
        if (sources == null || sources.isEmpty()) return;
        if (operationTask != null) {
            DialogFactory.toast(this, R.string.please_wait);
            return;
        }

        final OperationProgressDialog progressDialog = new OperationProgressDialog(this, title,
                new OperationProgressDialog.CancelListener() {
                    @Override
                    public void onCancelRequested() {
                        if (operationTask != null) {
                            operationTask.requestCancel();
                        }
                    }
                });
        progressDialog.show();

        final String opMessage = title;
        operationTask = new FileOperationTask(op, sources, destination, prefs.isRootModeEnabled(),
                new FileOperationTask.Listener() {
                    @Override
                    public void onProgress(FileOperationTask.Progress progress) {
                        progressDialog.update(progress, opMessage);
                    }

                    @Override
                    public void onDone(FileOperator.OperationResult result) {
                        progressDialog.dismiss();
                        operationTask = null;
                        if (result == null) {
                            DialogFactory.showError(MainActivity.this, getString(R.string.operation_failed));
                            return;
                        }
                        if (result.cancelled) {
                            DialogFactory.toast(MainActivity.this, R.string.operation_cancelled);
                            if (onSuccess != null) onSuccess.run();
                            return;
                        }
                        if (!result.success && result.affectedCount <= 0) {
                            String msg = result.errorMessage != null ? result.errorMessage : getString(R.string.operation_failed);
                            DialogFactory.showError(MainActivity.this, msg);
                            return;
                        }
                        if (!result.success && result.affectedCount > 0) {
                            String msg = result.errorMessage != null ? result.errorMessage : getString(R.string.operation_failed);
                            DialogFactory.showError(MainActivity.this, msg);
                        }
                        if (onSuccess != null) onSuccess.run();
                    }
                });
        operationTask.execute();
    }

    // ---------------- Theme / misc ----------------

    private void applyThemeColors() {
        // Classic Gingerbread dark UI (spec-consistent). Both theme modes map to this look.
        int bg = getResources().getColor(R.color.gb_bg_main);
        int bgSecondary = getResources().getColor(R.color.gb_panel);
        int text = getResources().getColor(R.color.gb_text);
        int secondary = getResources().getColor(R.color.gb_text_dim);
        int divider = getResources().getColor(R.color.gb_divider);
        int accent = getResources().getColor(R.color.gb_accent);

        rootFrame.setBackgroundColor(bg);
        topBar.setBackgroundResource(R.drawable.title_bar_background);
        View pathBar = findViewById(R.id.breadcrumb_bar_container);
        if (pathBar != null) pathBar.setBackgroundResource(R.drawable.bg_path_bar);
        View dTop = findViewById(R.id.divider_top);
        if (dTop != null) dTop.setBackgroundColor(divider);
        View dBottom = findViewById(R.id.divider_bottom);
        if (dBottom != null) dBottom.setBackgroundColor(divider);
        statusText.setBackgroundColor(getResources().getColor(R.color.gb_bg));
        statusText.setTextColor(getResources().getColor(R.color.gb_text_dim2));
        bottomBar.setBackgroundResource(R.drawable.bg_bottom_bar);
        selectionBar.setBackgroundResource(R.drawable.bg_bottom_bar);
        selectionCountText.setTextColor(accent);
        fileList.setBackgroundColor(bg);
        fileList.setDivider(getResources().getDrawable(R.drawable.list_divider_gb));
        fileList.setDividerHeight(1);
        fileList.setCacheColorHint(bg);
        fileGrid.setBackgroundColor(bg);
        normalizeQuickAccessIcons();
        fileGrid.setCacheColorHint(bg);
        emptyText.setTextColor(secondary);

        sidePanel.setBackgroundColor(bgSecondary);
        // Header shows app name in white (XML); Quick access section label is orange.
        TextView qaSection = (TextView) findViewById(R.id.qa_section_quick);
        if (qaSection != null) qaSection.setTextColor(accent);
        ((TextView) findViewById(R.id.qa_favorites_header)).setTextColor(getResources().getColor(R.color.gb_text_dim2));
        tintQuickAccessItem(R.id.qa_internal, text);
        tintQuickAccessItem(R.id.qa_root, text);
        tintQuickAccessItem(R.id.qa_downloads, text);
        tintQuickAccessItem(R.id.qa_music, text);
        tintQuickAccessItem(R.id.qa_pictures, text);
        tintQuickAccessItem(R.id.qa_movies, text);
        tintQuickAccessItem(R.id.qa_add_favorite, text);
        tintQuickAccessItem(R.id.qa_settings, text);
        tintQuickAccessItem(R.id.qa_app_manager, text);
    }

    private void normalizeQuickAccessIcons() {
        int[] ids = new int[] {
                R.id.qa_internal, R.id.qa_root, R.id.qa_downloads, R.id.qa_music, R.id.qa_pictures,
                R.id.qa_movies, R.id.qa_books, R.id.qa_app_manager, R.id.qa_task_manager,
                R.id.qa_storage_analyzer, R.id.qa_ftp, R.id.qa_recycle_bin, R.id.qa_tabs,
                R.id.qa_advanced_search, R.id.qa_settings, R.id.qa_add_favorite
        };
        int color = getResources().getColor(R.color.gb_text);
        for (int i = 0; i < ids.length; i++) {
            tintQuickAccessItem(ids[i], color);
        }
    }

    private void tintQuickAccessItem(int id, int color) {
        View v = findViewById(id);
        if (v instanceof TextView) {
            TextView tv = (TextView) v;
            tv.setTextColor(color);
            // Constrain icon size so drawables don't render oversized on some devices.
            try {
                android.graphics.drawable.Drawable[] ds = tv.getCompoundDrawables();
                int size = dp(30);
                boolean changed = false;
                for (int i = 0; i < ds.length; i++) {
                    android.graphics.drawable.Drawable d = ds[i];
                    if (d == null) continue;
                    int w = d.getIntrinsicWidth();
                    int h = d.getIntrinsicHeight();
                    if (w <= 0 || h <= 0) { w = size; h = size; }
                    // scale to fit within size box preserving aspect
                    float scale = Math.min((float) size / (float) w, (float) size / (float) h);
                    int nw = Math.max(1, Math.round(w * scale));
                    int nh = Math.max(1, Math.round(h * scale));
                    d.setBounds(0, 0, nw, nh);
                    ds[i] = d;
                    changed = true;
                }
                if (changed) {
                    tv.setCompoundDrawables(ds[0], ds[1], ds[2], ds[3]);
                    tv.setCompoundDrawablePadding(dp(10));
                }
            } catch (Throwable ignored) { }
        }
    }

    private int dp(int value) {
        return DialogFactory.dp(this, value);
    }

    // ---------------- Activity result / back ----------------

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_SETTINGS) {
            adapter.setDarkTheme(darkTheme);
            breadcrumbBar.setDarkTheme(darkTheme);
            adapter.setViewMode(prefs.getViewMode());
            applyViewMode(prefs.getViewMode());
            if (currentDir != null) {
                loadDirectory(currentDir);
            }
        }
    }

    @Override
    public void onBackPressed() {
        if (sidePanel.getVisibility() == View.VISIBLE) {
            closeSidePanel();
            return;
        }
        if (selectionMode) {
            exitSelectionMode();
            return;
        }
        if (currentDir != null) {
            File parent = currentDir.getParentFile();
            if (parent != null && parent.exists() && !currentDir.getAbsolutePath().equals("/")) {
                loadDirectory(parent);
                return;
            }
        }
        if (pickerMode) {
            setResult(RESULT_CANCELED);
            finish();
            return;
        }
        super.onBackPressed();
    }

    private void showSelectionActions() {
        final List<FileEntry> selected = getSelectedEntries();
        if (selected.isEmpty()) {
            DialogFactory.toast(this, R.string.select_items_first);
            return;
        }
        final ArrayList<String> paths = new ArrayList<String>();
        for (int i = 0; i < selected.size(); i++) {
            paths.add(selected.get(i).path);
        }
        ArrayList<String> opts = new ArrayList<String>();
        final ArrayList<Integer> acts = new ArrayList<Integer>();
        // 0 copy,1 cut,2 delete,3 compress,4 rename,5 props,6 share,7 open,8 checksum,9 batch rename
        opts.add(getString(R.string.action_copy)); acts.add(Integer.valueOf(0));
        opts.add(getString(R.string.action_cut)); acts.add(Integer.valueOf(1));
        opts.add(getString(R.string.action_delete)); acts.add(Integer.valueOf(2));
        opts.add(getString(R.string.action_compress)); acts.add(Integer.valueOf(3));
        if (selected.size() == 1) {
            FileEntry se = selected.get(0);
            opts.add(getString(R.string.action_rename)); acts.add(Integer.valueOf(4));
            opts.add(getString(R.string.action_properties)); acts.add(Integer.valueOf(5));
            opts.add(getString(R.string.action_share)); acts.add(Integer.valueOf(6));
            opts.add(getString(R.string.open)); acts.add(Integer.valueOf(7));
            if (!se.isDirectory) {
                opts.add(getString(R.string.action_open_as)); acts.add(Integer.valueOf(10));
                opts.add(getString(R.string.action_open_with)); acts.add(Integer.valueOf(11));
                if (ArchiveManager.isSupportedExtract(se.name)) {
                    opts.add(getString(R.string.action_extract)); acts.add(Integer.valueOf(12));
                    opts.add(getString(R.string.action_extract_to)); acts.add(Integer.valueOf(13));
                }
                if (IconResolver.isApk(se.extension)) {
                    opts.add(getString(R.string.install_apk)); acts.add(Integer.valueOf(14));
                }
            } else {
                opts.add(getString(R.string.add_favorite)); acts.add(Integer.valueOf(15));
            }
        } else {
            opts.add(getString(R.string.action_share)); acts.add(Integer.valueOf(6));
            opts.add(getString(R.string.menu_batch_rename)); acts.add(Integer.valueOf(9));
        }
        opts.add(getString(R.string.menu_checksum)); acts.add(Integer.valueOf(8));

        final String[] options = opts.toArray(new String[opts.size()]);
        new AlertDialog.Builder(this)
                .setTitle(getString(R.string.selected_count, selected.size()))
                .setItems(options, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        int act = acts.get(which).intValue();
                        switch (act) {
                            case 0:
                                copyToClipboard(paths, CLIP_COPY);
                                exitSelectionMode();
                                break;
                            case 1:
                                copyToClipboard(paths, CLIP_CUT);
                                exitSelectionMode();
                                break;
                            case 2:
                                confirmDelete(paths, null);
                                break;
                            case 3:
                                compressPaths(paths);
                                break;
                            case 4:
                                if (selected.size() == 1) showRenameDialog(selected.get(0));
                                break;
                            case 5:
                                if (selected.size() == 1) PropertiesDialog.show(MainActivity.this, selected.get(0));
                                break;
                            case 6:
                                shareFiles(paths);
                                break;
                            case 7:
                                if (selected.size() == 1) {
                                    FileEntry e = selected.get(0);
                                    if (e.isDirectory) loadDirectory(new File(e.path));
                                    else openFile(e);
                                }
                                break;
                            case 8:
                                showChecksumForPaths(paths);
                                break;
                            case 9:
                                showBatchRenameDialog(paths);
                                break;
                            case 10:
                                if (selected.size() == 1) showOpenAsDialog(selected.get(0));
                                break;
                            case 11:
                                if (selected.size() == 1) openWithExternal(selected.get(0));
                                break;
                            case 12:
                                if (selected.size() == 1) extractZip(new File(selected.get(0).path), currentDir);
                                break;
                            case 13:
                                if (selected.size() == 1) showExtractToDialog(new File(selected.get(0).path));
                                break;
                            case 14:
                                if (selected.size() == 1) installApk(selected.get(0));
                                break;
                            case 15:
                                if (selected.size() == 1) addFavoritePath(selected.get(0).path, selected.get(0).name);
                                break;
                            default:
                                break;
                        }
                    }
                })
                .show();
    }

    // ---------------- Extra tools (basic) ----------------

    private void showCategoryBrowser(String category) {
        // Basic category browser: scan common storage roots for matching extensions.
        final String cat = category == null ? "" : category;
        final File root = StoragePaths.getPrimaryStorage() != null ? StoragePaths.getPrimaryStorage() : new File("/");
        showLoading(true);
        new android.os.AsyncTask<Void, Void, ArrayList<FileEntry>>() {
            @Override
            protected ArrayList<FileEntry> doInBackground(Void... params) {
                ArrayList<FileEntry> out = new ArrayList<FileEntry>();
                scanCategory(root, cat, out, 0);
                return out;
            }
            @Override
            protected void onPostExecute(ArrayList<FileEntry> result) {
                showLoading(false);
                if (result == null) result = new ArrayList<FileEntry>();
                adapter.setItems(result);
                emptyText.setVisibility(result.isEmpty() ? View.VISIBLE : View.GONE);
                emptyText.setText(result.isEmpty() ? R.string.no_results : R.string.empty_folder);
                statusText.setText(getString(R.string.item_count, result.size()));
                titleText.setText(cat.length() > 0 ? cat : getString(R.string.menu_category));
            }
        }.execute();
    }

    private void scanCategory(File dir, String category, ArrayList<FileEntry> out, int depth) {
        if (dir == null || out.size() >= 300 || depth > 4) return;
        String p = dir.getAbsolutePath();
        if (p != null && (p.equals("/proc") || p.startsWith("/proc/") || p.equals("/sys") || p.startsWith("/sys/") || p.equals("/dev") || p.startsWith("/dev/"))) return;
        File[] children = null;
        try { children = dir.listFiles(); } catch (Throwable ignored) { children = null; }
        if (children == null) return;
        for (int i = 0; i < children.length; i++) {
            File f = children[i];
            if (f == null) continue;
            String name = f.getName();
            if (name == null) continue;
            if (name.startsWith(".")) continue;
            try {
                if (f.isDirectory()) {
                    // skip symlinks and dangerous dirs
                    try {
                        File canon = f.getCanonicalFile();
                        File abs = f.getAbsoluteFile();
                        if (!canon.equals(abs)) continue;
                    } catch (Throwable ignored) { }
                    scanCategory(f, category, out, depth + 1);
                } else {
                    String ext = "";
                    int dotExt = name.lastIndexOf('.');
                    if (dotExt > 0 && dotExt < name.length() - 1) ext = name.substring(dotExt + 1).toLowerCase();
                    boolean match = false;
                    if ("images".equals(category)) match = IconResolver.isImage(ext);
                    else if ("music".equals(category)) match = isAudioExt(ext);
                    else if ("movies".equals(category) || "videos".equals(category)) match = isVideoExt(ext);
                    else if ("books".equals(category)) match = IconResolver.isEbook(ext) || "pdf".equals(ext);
                    else if ("apps".equals(category)) match = IconResolver.isApk(ext);
                    if (match) {
                        FileEntry e = new FileEntry(
                                f.getAbsolutePath(),
                                name,
                                false,
                                f.length(),
                                f.lastModified(),
                                ext,
                                f.canRead(),
                                f.canWrite(),
                                false,
                                name.startsWith("."));
                        out.add(e);
                        if (out.size() >= 300) return;
                    }
                }
            } catch (Throwable ignored) { }
        }
    }

    private boolean isAudioExt(String ext) {
        return "mp3".equals(ext)||"wav".equals(ext)||"ogg".equals(ext)||"m4a".equals(ext)||"aac".equals(ext)||"flac".equals(ext)||"amr".equals(ext)||"mid".equals(ext)||"wma".equals(ext);
    }
    private boolean isVideoExt(String ext) {
        return "mp4".equals(ext)||"3gp".equals(ext)||"mkv".equals(ext)||"avi".equals(ext)||"webm".equals(ext)||"mov".equals(ext)||"wmv".equals(ext)||"flv".equals(ext)||"m4v".equals(ext);
    }

    private void showFtpDialog() {
        final AppPreferences p = prefs;
        final int port = p.getFtpPort();
        final File defaultRoot = currentDir != null ? currentDir : StoragePaths.getPrimaryStorage();
        String rootPath = p.getFtpRoot();
        final File root = (rootPath != null && rootPath.trim().length() > 0) ? new File(rootPath) : defaultRoot;

        final String addr = FtpServerManager.getAddressString(this, port);
        final boolean running = FtpServerManager.isRunning();
        String status = running ? getString(R.string.ftp_running) : getString(R.string.ftp_stopped);
        String msg = getString(R.string.ftp_status_fmt, status, addr);
        if (addr != null && (addr.indexOf("127.0.0.1") >= 0 || addr.indexOf("0.0.0.0") >= 0)) {
            msg = msg + "\n\n" + "No se detectó IP de red. Conecta el Kindle al Wi-Fi y revisa la IP en Ajustes > Wi-Fi.";
        }
        String err = FtpServerManager.getLastError();
        if (!running && err != null && err.length() > 0) {
            msg = msg + "\n\n" + getString(R.string.error) + ": " + err;
        }
        msg += "\n\n" + getString(R.string.ftp_root) + ": " + (root != null ? root.getAbsolutePath() : "/");
        msg += "\n" + getString(R.string.ftp_port) + ": " + port;
        msg += "\n" + (p.isFtpAnonymous() ? getString(R.string.ftp_anonymous) : (getString(R.string.ftp_user) + ": " + p.getFtpUser()));
        try {
            java.io.File lf = com.cleanexplorer.filemanager.core.ftp.FtpServerManager.getLogFile();
            if (lf != null) msg += "\nLog: " + lf.getAbsolutePath();
        } catch (Throwable ignored) { }

        new AlertDialog.Builder(this)
                .setTitle(R.string.ftp_title)
                .setMessage(msg)
                .setPositiveButton(running ? R.string.ftp_stop : R.string.ftp_start,
                        new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface dialog, int which) {
                                if (running) {
                                    try { FtpServerManager.stopStatic(); } catch (Throwable ignored) {}
                                    DialogFactory.toast(MainActivity.this, R.string.ftp_stopped);
                                } else {
                                    File r = root != null ? root : defaultRoot;
                                    if (r == null || !r.exists() || !r.isDirectory()) r = new File("/");
                                    final File rr = r;
                                    final int pp = p.getFtpPort();
                                    final String uu = p.getFtpUser();
                                    final String pw = p.getFtpPass();
                                    final boolean an = p.isFtpAnonymous();
                                    // Start on a plain background thread (no foreground service) for API 10 stability.
                                    Thread t = new Thread(new Runnable() {
                                        @Override
                                        public void run() {
                                            try {
                                                FtpServerManager.startStatic(getApplicationContext(), rr, pp, uu, pw, an);
                                            } catch (Throwable ignored) { }
                                        }
                                    }, "ftp-start");
                                    t.setDaemon(true);
                                    t.start();
                                    new android.os.Handler().postDelayed(new Runnable() {
                                        @Override
                                        public void run() {
                                            if (FtpServerManager.isRunning()) {
                                                DialogFactory.toast(MainActivity.this, getString(R.string.ftp_running) + " - " + FtpServerManager.getAddressString(MainActivity.this, p.getFtpPort()));
                                            } else {
                                                String err = FtpServerManager.getLastError();
                                                DialogFactory.showError(MainActivity.this, getString(R.string.ftp_start_failed) + (err != null ? ("\n" + err) : ""));
                                            }
                                        }
                                    }, 1000);
                                }
                            }
                        })
                .setNeutralButton(R.string.menu_settings, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        showFtpSettingsDialog();
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void showFtpSettingsDialog() {
        final AppPreferences p = prefs;
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        root.setPadding(pad, dp(8), pad, 0);

        final EditText portInput = new EditText(this);
        portInput.setHint(R.string.ftp_port);
        portInput.setInputType(InputType.TYPE_CLASS_NUMBER);
        portInput.setText(String.valueOf(p.getFtpPort()));
        root.addView(portInput);

        final EditText rootInput = new EditText(this);
        rootInput.setHint(R.string.ftp_root_hint);
        String rootPath = p.getFtpRoot();
        if (rootPath == null || rootPath.trim().length() == 0) {
            File d = currentDir != null ? currentDir : StoragePaths.getPrimaryStorage();
            rootPath = d != null ? d.getAbsolutePath() : "/sdcard";
        }
        rootInput.setText(rootPath);
        root.addView(rootInput);

        final android.widget.CheckBox anonCheck = new android.widget.CheckBox(this);
        anonCheck.setText(R.string.ftp_anonymous);
        anonCheck.setChecked(p.isFtpAnonymous());
        root.addView(anonCheck);

        final EditText userInput = new EditText(this);
        userInput.setHint(R.string.ftp_user);
        userInput.setText(p.getFtpUser());
        root.addView(userInput);

        final EditText passInput = new EditText(this);
        passInput.setHint(R.string.ftp_password);
        passInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        passInput.setText(p.getFtpPass());
        root.addView(passInput);

        final Runnable toggleAuth = new Runnable() {
            @Override public void run() {
                boolean anon = anonCheck.isChecked();
                userInput.setEnabled(!anon);
                passInput.setEnabled(!anon);
                // View.setAlpha() is API 11+; avoid direct call on API 10 (Kindle Fire).
                if (android.os.Build.VERSION.SDK_INT >= 11) {
                    try {
                        float a = anon ? 0.4f : 1f;
                        java.lang.reflect.Method m = View.class.getMethod("setAlpha", new Class[] { float.class });
                        m.invoke(userInput, new Object[] { Float.valueOf(a) });
                        m.invoke(passInput, new Object[] { Float.valueOf(a) });
                    } catch (Throwable ignored) { }
                }
            }
        };
        anonCheck.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(android.widget.CompoundButton buttonView, boolean isChecked) { toggleAuth.run(); }
        });
        toggleAuth.run();

        new AlertDialog.Builder(this)
                .setTitle(R.string.menu_ftp_server)
                .setView(root)
                .setPositiveButton(R.string.save, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        int portVal = p.getFtpPort();
                        try { portVal = Integer.parseInt(s(portInput).trim()); } catch (Throwable ignored) { portVal = p.getFtpPort(); }
                        if (portVal < 1024 || portVal > 65535) {
                            DialogFactory.showError(MainActivity.this, getString(R.string.ftp_invalid_port));
                            return;
                        }
                        String rp = s(rootInput).trim();
                        if (rp.length() == 0) rp = "/";
                        File rf = new File(rp);
                        if (!rf.exists() || !rf.isDirectory()) {
                            DialogFactory.showError(MainActivity.this, getString(R.string.err_not_found) + "\n" + rp);
                            return;
                        }
                        boolean anon = anonCheck.isChecked();
                        String user = s(userInput).trim();
                        String pass = s(passInput);
                        if (!anon) {
                            if (user.length() == 0) user = "ftp";
                        }
                        p.setFtpPort(portVal);
                        p.setFtpRoot(rp);
                        p.setFtpAnonymous(anon);
                        p.setFtpUser(user);
                        p.setFtpPass(pass);
                        DialogFactory.toast(MainActivity.this, R.string.ftp_settings_saved);
                        // If running, restart with new settings.
                        if (FtpServerManager.isRunning()) {
                            try { FtpServerManager.stopStatic(); } catch (Throwable ignored) {}
                            final File newRoot = rf;
                            final int newPort = portVal;
                            final String u = user;
                            final String pw = pass;
                            final boolean an = anon;
                            Thread t = new Thread(new Runnable() {
                                @Override public void run() {
                                    try { FtpServerManager.startStatic(getApplicationContext(), newRoot, newPort, u, pw, an); } catch (Throwable ignored) {}
                                }
                            }, "ftp-restart");
                            t.setDaemon(true);
                            t.start();
                        }
                        showFtpDialog();
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }
    private void showRecycleBinDialog() {
        final com.cleanexplorer.filemanager.core.fs.RecycleBinManager bin =
                new com.cleanexplorer.filemanager.core.fs.RecycleBinManager(this);
        final List<com.cleanexplorer.filemanager.core.fs.RecycleBinManager.Entry> entries = bin.list();
        if (entries.isEmpty()) {
            DialogFactory.toast(this, R.string.recycle_bin_empty);
            return;
        }
        String[] names = new String[entries.size()];
        for (int i = 0; i < entries.size(); i++) {
            com.cleanexplorer.filemanager.core.fs.RecycleBinManager.Entry e = entries.get(i);
            names[i] = new File(e.originalPath).getName() + "\n" + e.originalPath;
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.recycle_bin_title)
                .setItems(names, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        final com.cleanexplorer.filemanager.core.fs.RecycleBinManager.Entry e = entries.get(which);
                        showRecycleEntryActions(bin, e);
                    }
                })
                .setNeutralButton(R.string.recycle_clear, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        bin.clear();
                        DialogFactory.toast(MainActivity.this, R.string.recycle_deleted);
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void showRecycleEntryActions(final com.cleanexplorer.filemanager.core.fs.RecycleBinManager bin,
                                         final com.cleanexplorer.filemanager.core.fs.RecycleBinManager.Entry e) {
        String[] options = new String[] { getString(R.string.recycle_restore), getString(R.string.recycle_delete_perm) };
        new AlertDialog.Builder(this)
                .setTitle(new File(e.originalPath).getName())
                .setItems(options, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        try {
                            if (which == 0) {
                                bin.restore(e);
                                DialogFactory.toast(MainActivity.this, R.string.recycle_restored);
                                loadDirectory(currentDir);
                            } else {
                                bin.deletePermanently(e);
                                DialogFactory.toast(MainActivity.this, R.string.recycle_deleted);
                            }
                        } catch (Throwable t) {
                            DialogFactory.showError(MainActivity.this, String.valueOf(t.getMessage()));
                        }
                    }
                })
                .show();
    }

    private void showBatchRenameDialog(final ArrayList<String> paths) {
        if (paths == null || paths.isEmpty()) {
            DialogFactory.toast(this, R.string.batch_no_items);
            return;
        }
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        root.setPadding(pad, dp(8), pad, 0);
        final EditText prefix = new EditText(this); prefix.setHint(R.string.batch_prefix);
        final EditText suffix = new EditText(this); suffix.setHint(R.string.batch_suffix);
        final EditText replace = new EditText(this); replace.setHint(R.string.batch_replace);
        final EditText with = new EditText(this); with.setHint(R.string.batch_with);
        final EditText startNum = new EditText(this); startNum.setHint(R.string.batch_start_num); startNum.setInputType(InputType.TYPE_CLASS_NUMBER);
        startNum.setText("1");
        root.addView(prefix); root.addView(suffix); root.addView(replace); root.addView(with); root.addView(startNum);
        new AlertDialog.Builder(this)
                .setTitle(R.string.batch_rename_title)
                .setView(root)
                .setPositiveButton(R.string.batch_apply, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        applyBatchRename(paths, s(prefix), s(suffix), s(replace), s(with), s(startNum));
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private String s(EditText e) { return e.getText() == null ? "" : e.getText().toString(); }

    private void applyBatchRename(ArrayList<String> paths, String prefix, String suffix, String replace, String with, String startNumStr) {
        int n = 1;
        try { n = Integer.parseInt(startNumStr.trim()); } catch (Throwable ignored) {}
        int renamed = 0;
        for (int i = 0; i < paths.size(); i++) {
            File f = new File(paths.get(i));
            if (!f.exists()) continue;
            String name = f.getName();
            String base = name;
            String ext = "";
            int dot = name.lastIndexOf('.');
            if (!f.isDirectory() && dot > 0) { base = name.substring(0, dot); ext = name.substring(dot); }
            String newBase = base;
            if (replace.length() > 0) newBase = newBase.replace(replace, with);
            newBase = prefix + newBase + suffix;
            if (paths.size() > 1) newBase = newBase + "_" + (n + i);
            String newName = SafePath.sanitizeName(newBase + ext);
            if (!SafePath.isValidName(newName) || newName.equals(name)) continue;
            File dest = new File(f.getParentFile(), newName);
            if (dest.exists()) continue;
            if (f.renameTo(dest)) renamed++;
        }
        DialogFactory.toast(this, getString(R.string.batch_done) + " (" + renamed + ")");
        loadDirectory(currentDir);
    }

    private void showChecksumForPaths(final ArrayList<String> paths) {
        if (paths == null || paths.isEmpty()) return;
        final File f = new File(paths.get(0));
        if (!f.exists() || f.isDirectory()) {
            DialogFactory.toast(this, R.string.err_not_found);
            return;
        }
        final android.app.ProgressDialog pd = new android.app.ProgressDialog(this);
        pd.setTitle(R.string.checksum_result_title);
        pd.setMessage(getString(R.string.checksum_calculating));
        pd.setIndeterminate(true);
        pd.setCancelable(false);
        pd.show();
        new android.os.AsyncTask<Void, Integer, Object[]>() {
            @Override
            protected Object[] doInBackground(Void... params) {
                try {
                    com.cleanexplorer.filemanager.core.fs.HashUtils.Cancelled cancelled = new com.cleanexplorer.filemanager.core.fs.HashUtils.Cancelled() {
                        @Override public boolean isCancelled() { return isCancelled(); }
                    };
                    String md5 = com.cleanexplorer.filemanager.core.fs.HashUtils.digestHex(f, "MD5", cancelled);
                    String sha1 = com.cleanexplorer.filemanager.core.fs.HashUtils.digestHex(f, "SHA-1", cancelled);
                    return new Object[] { md5, sha1, null };
                } catch (Throwable t) {
                    return new Object[] { null, null, String.valueOf(t.getMessage()) };
                }
            }
            @Override
            protected void onPostExecute(Object[] result) {
                try { pd.dismiss(); } catch (Throwable ignored) {}
                if (result == null || result[2] != null) {
                    DialogFactory.showError(MainActivity.this, String.valueOf(result == null ? "error" : result[2]));
                    return;
                }
                String msg = "MD5:\n" + result[0] + "\n\nSHA-1:\n" + result[1] + "\n\n" + f.getName();
                new AlertDialog.Builder(MainActivity.this)
                        .setTitle(R.string.checksum_result_title)
                        .setMessage(msg)
                        .setPositiveButton(R.string.ok, null)
                        .show();
            }
        }.execute();
    }

    private void ensureTabs() {
        if (tabs.isEmpty()) {
            String p = currentDir != null ? currentDir.getAbsolutePath() : "/";
            tabs.add(p);
            activeTab = 0;
        }
    }

    private void syncActiveTab() {
        ensureTabs();
        if (activeTab < 0 || activeTab >= tabs.size()) activeTab = 0;
        if (currentDir != null) tabs.set(activeTab, currentDir.getAbsolutePath());
    }

    private void showTabsDialog() {
        ensureTabs();
        syncActiveTab();
        ArrayList<String> items = new ArrayList<String>();
        for (int i = 0; i < tabs.size(); i++) {
            String p = tabs.get(i);
            String name = new File(p).getName();
            if (name == null || name.length() == 0) name = p;
            if (i == activeTab) name = "* " + name;
            items.add(name + "\n" + p);
        }
        final String[] arr = items.toArray(new String[items.size()]);
        new AlertDialog.Builder(this)
                .setTitle(R.string.tabs_title)
                .setItems(arr, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        activeTab = which;
                        loadDirectory(new File(tabs.get(which)));
                    }
                })
                .setPositiveButton(R.string.tab_new, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        String p = currentDir != null ? currentDir.getAbsolutePath() : "/";
                        tabs.add(p);
                        activeTab = tabs.size() - 1;
                        DialogFactory.toast(MainActivity.this, R.string.tab_new);
                    }
                })
                .setNeutralButton(R.string.tab_close, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        if (tabs.size() <= 1) return;
                        tabs.remove(activeTab);
                        if (activeTab >= tabs.size()) activeTab = tabs.size() - 1;
                        loadDirectory(new File(tabs.get(activeTab)));
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void showAdvancedSearchDialog() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        root.setPadding(pad, dp(8), pad, 0);
        final EditText name = new EditText(this); name.setHint(R.string.search_name); name.setSingleLine(true);
        final EditText minKb = new EditText(this); minKb.setHint(R.string.search_min_size); minKb.setInputType(InputType.TYPE_CLASS_NUMBER);
        final EditText maxKb = new EditText(this); maxKb.setHint(R.string.search_max_size); maxKb.setInputType(InputType.TYPE_CLASS_NUMBER);
        root.addView(name); root.addView(minKb); root.addView(maxKb);
        new AlertDialog.Builder(this)
                .setTitle(R.string.search_advanced_title)
                .setView(root)
                .setPositiveButton(R.string.menu_search, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        String q = name.getText() != null ? name.getText().toString().trim().toLowerCase() : "";
                        long min = parseLongSafe(minKb.getText() != null ? minKb.getText().toString() : "") * 1024L;
                        long max = parseLongSafe(maxKb.getText() != null ? maxKb.getText().toString() : "") * 1024L;
                        runAdvancedSearch(q, min, max);
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private long parseLongSafe(String s) {
        try { if (s == null) return 0; s = s.trim(); if (s.length()==0) return 0; return Long.parseLong(s); } catch (Throwable t) { return 0; }
    }

    private void runAdvancedSearch(final String q, final long minBytes, final long maxBytes) {
        final File root = currentDir != null ? currentDir : StoragePaths.getPrimaryStorage();
        showLoading(true);
        new android.os.AsyncTask<Void, Void, ArrayList<FileEntry>>() {
            @Override
            protected ArrayList<FileEntry> doInBackground(Void... params) {
                ArrayList<FileEntry> out = new ArrayList<FileEntry>();
                searchRecursive(root, q, minBytes, maxBytes, out, 0);
                return out;
            }
            @Override
            protected void onPostExecute(ArrayList<FileEntry> result) {
                showLoading(false);
                if (result == null) result = new ArrayList<FileEntry>();
                adapter.setItems(result);
                emptyText.setVisibility(result.isEmpty() ? View.VISIBLE : View.GONE);
                emptyText.setText(result.isEmpty() ? R.string.no_results : R.string.empty_folder);
                statusText.setText(getString(R.string.item_count, result.size()));
                titleText.setText(getString(R.string.search_advanced_title));
            }
        }.execute();
    }

    private void searchRecursive(File dir, String q, long minBytes, long maxBytes, ArrayList<FileEntry> out, int depth) {
        if (dir == null || out.size() >= 400 || depth > 6) return;
        File[] children = dir.listFiles();
        if (children == null) return;
        for (int i = 0; i < children.length; i++) {
            File f = children[i];
            if (f == null) continue;
            String name = f.getName();
            if (name == null) continue;
            if (name.startsWith(".")) continue;
            boolean matchName = (q.length() == 0) || name.toLowerCase().contains(q);
            if (f.isDirectory()) {
                if (matchName && minBytes <= 0 && maxBytes <= 0) {
                    // include dir match when no size filter
                }
                searchRecursive(f, q, minBytes, maxBytes, out, depth + 1);
            } else {
                long size = f.length();
                boolean matchSize = true;
                if (minBytes > 0 && size < minBytes) matchSize = false;
                if (maxBytes > 0 && size > maxBytes) matchSize = false;
                if (matchName && matchSize) {
                    String ext = "";
                    int dotExt = name.lastIndexOf('.');
                    if (dotExt > 0 && dotExt < name.length() - 1) ext = name.substring(dotExt + 1).toLowerCase();
                    out.add(new FileEntry(f.getAbsolutePath(), name, false, size, f.lastModified(), ext, f.canRead(), f.canWrite(), false, name.startsWith(".")));
                    if (out.size() >= 400) return;
                }
            }
        }
    }
}

