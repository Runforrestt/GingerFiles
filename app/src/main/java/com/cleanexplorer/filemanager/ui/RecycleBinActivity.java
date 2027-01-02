package com.cleanexplorer.filemanager.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.os.AsyncTask;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.TextView;

import com.cleanexplorer.filemanager.R;
import com.cleanexplorer.filemanager.core.fs.RecycleBinManager;
import com.cleanexplorer.filemanager.core.model.FileEntry;
import com.cleanexplorer.filemanager.core.prefs.AppPreferences;
import com.cleanexplorer.filemanager.ui.dialog.DialogFactory;
import com.cleanexplorer.filemanager.util.FileFormatUtils;
import com.cleanexplorer.filemanager.util.IconResolver;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

public class RecycleBinActivity extends Activity {

    private AppPreferences prefs;
    private boolean darkTheme;

    private TextView summaryText;
    private TextView hintText;
    private TextView emptyTitle;
    private TextView emptySub;
    private View emptyPanel;
    private ListView listView;
    private Button btnRestoreAll;
    private Button btnEmpty;

    private final ArrayList<RecycleBinManager.Entry> items = new ArrayList<RecycleBinManager.Entry>();
    private RecycleAdapter adapter;
    private RecycleBinManager binManager;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        prefs = new AppPreferences(this);
        darkTheme = prefs.isDarkTheme();
        setTheme(darkTheme ? R.style.AppThemeDark : R.style.AppThemeLight);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_recycle_bin);

        binManager = new RecycleBinManager(this);
        summaryText = (TextView) findViewById(R.id.recycle_summary);
        hintText = (TextView) findViewById(R.id.recycle_hint);
        emptyTitle = (TextView) findViewById(R.id.recycle_empty_title);
        emptySub = (TextView) findViewById(R.id.recycle_empty_sub);
        emptyPanel = findViewById(R.id.recycle_empty_panel);
        listView = (ListView) findViewById(R.id.recycle_list);
        btnRestoreAll = (Button) findViewById(R.id.btn_restore_all);
        btnEmpty = (Button) findViewById(R.id.btn_empty_bin);

        ImageButton back = (ImageButton) findViewById(R.id.btn_back);
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        ImageButton refresh = (ImageButton) findViewById(R.id.btn_refresh);
        refresh.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { load(); }
        });

        adapter = new RecycleAdapter();
        listView.setAdapter(adapter);
        listView.setOnItemClickListener(new android.widget.AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(android.widget.AdapterView<?> parent, View view, int position, long id) {
                RecycleBinManager.Entry e = adapter.getItem(position);
                if (e != null) showEntryActions(e);
            }
        });
        listView.setOnItemLongClickListener(new android.widget.AdapterView.OnItemLongClickListener() {
            @Override
            public boolean onItemLongClick(android.widget.AdapterView<?> parent, View view, int position, long id) {
                RecycleBinManager.Entry e = adapter.getItem(position);
                if (e != null) showEntryActions(e);
                return true;
            }
        });

        btnRestoreAll.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { confirmRestoreAll(); }
        });
        btnEmpty.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { confirmEmpty(); }
        });

        applyTheme();
        load();
    }

    private void applyTheme() {
        int bg = getResources().getColor(R.color.gb_bg_main);
        int panel = getResources().getColor(R.color.gb_panel_alt);
        int text = getResources().getColor(R.color.gb_text);
        int dim = getResources().getColor(R.color.gb_text_dim);
        findViewById(R.id.recycle_root).setBackgroundColor(bg);
        findViewById(R.id.recycle_header).setBackgroundResource(R.drawable.title_bar_background);
        summaryText.setTextColor(text);
        hintText.setTextColor(dim);
        emptyTitle.setTextColor(text);
        emptySub.setTextColor(dim);
        listView.setBackgroundColor(bg);
        listView.setCacheColorHint(bg);
        emptyPanel.setBackgroundColor(bg);
    }

    private void load() {
        new AsyncTask<Void, Void, List<RecycleBinManager.Entry>>() {
            @Override
            protected List<RecycleBinManager.Entry> doInBackground(Void... params) {
                try {
                    return binManager.list();
                } catch (Throwable t) {
                    return new ArrayList<RecycleBinManager.Entry>();
                }
            }
            @Override
            protected void onPostExecute(List<RecycleBinManager.Entry> list) {
                if (isFinishing()) return;
                items.clear();
                if (list != null) items.addAll(list);
                Collections.sort(items, new Comparator<RecycleBinManager.Entry>() {
                    @Override
                    public int compare(RecycleBinManager.Entry a, RecycleBinManager.Entry b) {
                        long da = a == null ? 0L : a.deletedAt;
                        long db = b == null ? 0L : b.deletedAt;
                        if (da > db) return -1;
                        if (da < db) return 1;
                        return 0;
                    }
                });
                adapter.notifyDataSetChanged();

                boolean empty = items.isEmpty();
                listView.setVisibility(empty ? View.GONE : View.VISIBLE);
                emptyPanel.setVisibility(empty ? View.VISIBLE : View.GONE);
                btnRestoreAll.setEnabled(!empty);
                btnEmpty.setEnabled(!empty);

                if (empty) {
                    summaryText.setText(R.string.recycle_bin_empty);
                } else {
                    summaryText.setText(getString(R.string.recycle_items_count, items.size()));
                }
            }
        }.execute();
    }

    private void showEntryActions(final RecycleBinManager.Entry e) {
        if (e == null) return;
        final String name = nameOf(e);
        String details = getString(R.string.recycle_original_path, e.originalPath) + "\n"
                + getString(R.string.recycle_deleted_at, FileFormatUtils.formatDate(e.deletedAt));
        CharSequence[] options = new CharSequence[] {
                getString(R.string.recycle_restore),
                getString(R.string.recycle_delete_perm)
        };
        new AlertDialog.Builder(this)
                .setTitle(name)
                .setMessage(details)
                .setItems(options, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        if (which == 0) {
                            restoreOne(e);
                        } else {
                            confirmDeleteOne(e);
                        }
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void confirmDeleteOne(final RecycleBinManager.Entry e) {
        if (e == null) return;
        new AlertDialog.Builder(this)
                .setTitle(R.string.recycle_delete_perm)
                .setMessage(getString(R.string.delete_confirm_one, nameOf(e)))
                .setPositiveButton(R.string.yes, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) { deleteOne(e); }
                })
                .setNegativeButton(R.string.no, null)
                .show();
    }

    private void confirmEmpty() {
        if (items.isEmpty()) return;
        new AlertDialog.Builder(this)
                .setTitle(R.string.recycle_clear)
                .setMessage(getString(R.string.recycle_empty_confirm, items.size()))
                .setPositiveButton(R.string.yes, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) { emptyBin(); }
                })
                .setNegativeButton(R.string.no, null)
                .show();
    }

    private void confirmRestoreAll() {
        if (items.isEmpty()) return;
        new AlertDialog.Builder(this)
                .setTitle(R.string.recycle_restore_all)
                .setMessage(getString(R.string.recycle_restore_all_confirm, items.size()))
                .setPositiveButton(R.string.yes, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) { restoreAll(); }
                })
                .setNegativeButton(R.string.no, null)
                .show();
    }

    private void restoreOne(final RecycleBinManager.Entry e) {
        new AsyncTask<Void, Void, Object[]>() {
            @Override protected Object[] doInBackground(Void... params) {
                try {
                    boolean ok = binManager.restore(e);
                    return new Object[] { Boolean.valueOf(ok), null };
                } catch (Throwable t) {
                    return new Object[] { Boolean.FALSE, String.valueOf(t.getMessage()) };
                }
            }
            @Override protected void onPostExecute(Object[] r) {
                boolean ok = ((Boolean) r[0]).booleanValue();
                String err = (String) r[1];
                if (ok) {
                    DialogFactory.toast(RecycleBinActivity.this, R.string.recycle_restored);
                    load();
                } else {
                    if (err != null) DialogFactory.showError(RecycleBinActivity.this, err);
                    else DialogFactory.toast(RecycleBinActivity.this, R.string.recycle_item_missing);
                    load();
                }
            }
        }.execute();
    }

    private void deleteOne(final RecycleBinManager.Entry e) {
        new AsyncTask<Void, Void, Void>() {
            @Override protected Void doInBackground(Void... params) {
                try { binManager.deletePermanently(e); } catch (Throwable ignored) { }
                return null;
            }
            @Override protected void onPostExecute(Void r) {
                DialogFactory.toast(RecycleBinActivity.this, R.string.recycle_deleted);
                load();
            }
        }.execute();
    }

    private void restoreAll() {
        final ArrayList<RecycleBinManager.Entry> snapshot = new ArrayList<RecycleBinManager.Entry>(items);
        new AsyncTask<Void, Void, int[]>() {
            @Override protected int[] doInBackground(Void... params) {
                int ok = 0;
                int fail = 0;
                for (int i = 0; i < snapshot.size(); i++) {
                    RecycleBinManager.Entry e = snapshot.get(i);
                    try {
                        if (binManager.restore(e)) ok++; else fail++;
                    } catch (Throwable t) {
                        fail++;
                    }
                }
                return new int[] { ok, fail };
            }
            @Override protected void onPostExecute(int[] r) {
                DialogFactory.toast(RecycleBinActivity.this, getString(R.string.recycle_restore_result, r[0], r[1]));
                load();
            }
        }.execute();
    }

    private void emptyBin() {
        new AsyncTask<Void, Void, Void>() {
            @Override protected Void doInBackground(Void... params) {
                try { binManager.clear(); } catch (Throwable ignored) { }
                return null;
            }
            @Override protected void onPostExecute(Void r) {
                DialogFactory.toast(RecycleBinActivity.this, R.string.recycle_deleted);
                load();
            }
        }.execute();
    }

    private static String nameOf(RecycleBinManager.Entry e) {
        if (e == null) return "";
        String p = e.originalPath;
        if (p == null || p.length() == 0) return e.storedName != null ? e.storedName : "";
        String n = new File(p).getName();
        if (n == null || n.length() == 0) return p;
        return n;
    }

    private static int iconForEntry(RecycleBinManager.Entry e) {
        if (e == null) return R.drawable.ic_file_generic;
        if (e.directory) return R.drawable.ic_folder;
        String name = nameOf(e);
        String path = e.originalPath != null ? e.originalPath : name;
        String ext = FileFormatUtils.extensionOf(name);
        FileEntry fe = new FileEntry(path, name, false, 0L, e.deletedAt, ext, true, false, false, false);
        return IconResolver.iconFor(fe);
    }

    private class RecycleAdapter extends BaseAdapter {
        @Override public int getCount() { return items.size(); }
        @Override public RecycleBinManager.Entry getItem(int position) {
            if (position < 0 || position >= items.size()) return null;
            return items.get(position);
        }
        @Override public long getItemId(int position) { return position; }
        @Override public View getView(int position, View convertView, ViewGroup parent) {
            View v = convertView;
            if (v == null) {
                v = LayoutInflater.from(RecycleBinActivity.this).inflate(R.layout.item_recycle_row, parent, false);
            }
            RecycleBinManager.Entry e = getItem(position);
            ImageView icon = (ImageView) v.findViewById(R.id.recycle_icon);
            TextView name = (TextView) v.findViewById(R.id.recycle_name);
            TextView original = (TextView) v.findViewById(R.id.recycle_original);
            TextView meta = (TextView) v.findViewById(R.id.recycle_meta);
            if (e == null) return v;
            icon.setImageResource(iconForEntry(e));
            name.setText(nameOf(e));
            original.setText(e.originalPath != null ? e.originalPath : "");
            String type = e.directory ? getString(R.string.type_folder) : getString(R.string.type_file);
            String when = FileFormatUtils.formatDate(e.deletedAt);
            meta.setText(type + "  |  " + when);
            return v;
        }
    }
}
