package com.cleanexplorer.filemanager.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.os.AsyncTask;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.TextView;

import com.cleanexplorer.filemanager.R;
import com.cleanexplorer.filemanager.core.prefs.AppPreferences;
import com.cleanexplorer.filemanager.ui.dialog.DialogFactory;
import com.cleanexplorer.filemanager.util.IoUtils;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;

public class TextEditorActivity extends Activity {

    public static final String EXTRA_PATH = "extra_path";
    private static final int MAX_LOAD_BYTES = 512 * 1024; // 512 KB

    private AppPreferences prefs;
    private boolean darkTheme;

    private TextView titleView;
    private TextView pathView;
    private TextView statusView;
    private EditText editorText;
    private Button btnSave;

    private File file;
    private boolean dirty = false;
    private boolean loading = false;
    private String loadedText = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        prefs = new AppPreferences(this);
        darkTheme = prefs.isDarkTheme();
        setTheme(darkTheme ? R.style.AppThemeDark : R.style.AppThemeLight);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_text_editor);

        titleView = (TextView) findViewById(R.id.editor_title);
        pathView = (TextView) findViewById(R.id.editor_path);
        statusView = (TextView) findViewById(R.id.editor_status);
        editorText = (EditText) findViewById(R.id.editor_text);
        btnSave = (Button) findViewById(R.id.btn_save);

        ImageButton btnBack = (ImageButton) findViewById(R.id.btn_back);
        btnBack.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                onBackPressed();
            }
        });
        btnSave.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                saveFile();
            }
        });

        applyThemeColors();

        String path = getIntent() != null ? getIntent().getStringExtra(EXTRA_PATH) : null;
        if (path == null || path.length() == 0) {
            DialogFactory.showError(this, getString(R.string.err_open_file));
            finish();
            return;
        }
        file = new File(path);
        titleView.setText(file.getName());
        pathView.setText(file.getAbsolutePath());

        loadFile();
    }

    private void applyThemeColors() {
        int bg = getResources().getColor(R.color.gb_bg_main);
        int secondaryBg = getResources().getColor(R.color.gb_panel_alt);
        int text = getResources().getColor(R.color.gb_text);
        int secondary = getResources().getColor(R.color.gb_text_dim);

        findViewById(R.id.editor_root).setBackgroundColor(bg);
        findViewById(R.id.editor_header).setBackgroundResource(R.drawable.title_bar_background);
        pathView.setBackgroundColor(secondaryBg);
        pathView.setTextColor(getResources().getColor(R.color.gb_text_dim2));
        statusView.setBackgroundColor(secondaryBg);
        statusView.setTextColor(secondary);
        editorText.setBackgroundColor(bg);
        editorText.setTextColor(text);
    }

    private void loadFile() {
        loading = true;
        btnSave.setEnabled(false);
        statusView.setVisibility(View.VISIBLE);
        statusView.setText(R.string.loading);

        new AsyncTask<Void, Void, Object[]>() {
            @Override
            protected Object[] doInBackground(Void... params) {
                BufferedInputStream bis = null;
                FileInputStream fis = null;
                try {
                    if (!file.exists() || !file.isFile()) {
                        return new Object[] { null, Boolean.FALSE, "Not found" };
                    }
                    long len = file.length();
                    int toRead = (int) Math.min(len, MAX_LOAD_BYTES);
                    byte[] buf = new byte[toRead];
                    fis = new FileInputStream(file);
                    bis = new BufferedInputStream(fis);
                    int offset = 0;
                    while (offset < toRead) {
                        int n = bis.read(buf, offset, toRead - offset);
                        if (n <= 0) break;
                        offset += n;
                    }
                    String text = new String(buf, 0, offset, "UTF-8");
                    boolean truncated = len > MAX_LOAD_BYTES;
                    return new Object[] { text, Boolean.valueOf(truncated), null };
                } catch (Throwable t) {
                    return new Object[] { null, Boolean.FALSE, String.valueOf(t.getMessage()) };
                } finally {
                    IoUtils.closeQuietly(bis);
                    IoUtils.closeQuietly(fis);
                }
            }

            @Override
            protected void onPostExecute(Object[] result) {
                loading = false;
                btnSave.setEnabled(true);
                if (result == null || result[2] != null) {
                    statusView.setText(R.string.err_open_file);
                    String msg = result != null ? (String) result[2] : "";
                    DialogFactory.showError(TextEditorActivity.this, getString(R.string.err_open_file) + (msg != null && msg.length() > 0 ? "\n" + msg : ""));
                    return;
                }
                loadedText = (String) result[0];
                if (loadedText == null) loadedText = "";
                boolean truncated = ((Boolean) result[1]).booleanValue();
                editorText.setText(loadedText);
                editorText.setSelection(0);
                dirty = false;
                if (truncated) {
                    statusView.setVisibility(View.VISIBLE);
                    statusView.setText(R.string.file_too_large);
                } else {
                    statusView.setVisibility(View.GONE);
                }
                editorText.addTextChangedListener(new TextWatcher() {
                    @Override
                    public void beforeTextChanged(CharSequence s, int start, int count, int after) { }

                    @Override
                    public void onTextChanged(CharSequence s, int start, int before, int count) {
                        dirty = true;
                    }

                    @Override
                    public void afterTextChanged(Editable s) { }
                });
            }
        }.execute();
    }

    private void saveFile() {
        if (loading) return;
        final String content = editorText.getText().toString();
        btnSave.setEnabled(false);
        statusView.setVisibility(View.VISIBLE);
        statusView.setText(R.string.please_wait);

        new AsyncTask<Void, Void, String>() {
            @Override
            protected String doInBackground(Void... params) {
                FileOutputStream fos = null;
                BufferedOutputStream bos = null;
                try {
                    File parent = file.getParentFile();
                    if (parent != null && !parent.exists()) {
                        //noinspection ResultOfMethodCallIgnored
                        parent.mkdirs();
                    }
                    fos = new FileOutputStream(file, false);
                    bos = new BufferedOutputStream(fos);
                    bos.write(content.getBytes("UTF-8"));
                    bos.flush();
                    fos.flush();
                    return null;
                } catch (Throwable t) {
                    return String.valueOf(t.getMessage());
                } finally {
                    IoUtils.closeQuietly(bos);
                    IoUtils.closeQuietly(fos);
                }
            }

            @Override
            protected void onPostExecute(String error) {
                btnSave.setEnabled(true);
                if (error == null) {
                    dirty = false;
                    loadedText = content;
                    statusView.setVisibility(View.VISIBLE);
                    statusView.setText(R.string.saved);
                    DialogFactory.toast(TextEditorActivity.this, R.string.saved);
                } else {
                    statusView.setVisibility(View.VISIBLE);
                    statusView.setText(R.string.save_failed);
                    DialogFactory.showError(TextEditorActivity.this, getString(R.string.save_failed) + "\n" + error);
                }
            }
        }.execute();
    }

    @Override
    public void onBackPressed() {
        if (!dirty) {
            super.onBackPressed();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.unsaved_changes_title)
                .setMessage(R.string.unsaved_changes_msg)
                .setPositiveButton(R.string.save, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        saveAndFinish();
                    }
                })
                .setNegativeButton(R.string.discard, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        finish();
                    }
                })
                .setNeutralButton(R.string.cancel, null)
                .show();
    }

    private void saveAndFinish() {
        if (loading) return;
        final String content = editorText.getText().toString();
        btnSave.setEnabled(false);
        statusView.setVisibility(View.VISIBLE);
        statusView.setText(R.string.please_wait);

        new AsyncTask<Void, Void, String>() {
            @Override
            protected String doInBackground(Void... params) {
                FileOutputStream fos = null;
                BufferedOutputStream bos = null;
                try {
                    fos = new FileOutputStream(file, false);
                    bos = new BufferedOutputStream(fos);
                    bos.write(content.getBytes("UTF-8"));
                    bos.flush();
                    fos.flush();
                    return null;
                } catch (Throwable t) {
                    return String.valueOf(t.getMessage());
                } finally {
                    IoUtils.closeQuietly(bos);
                    IoUtils.closeQuietly(fos);
                }
            }

            @Override
            protected void onPostExecute(String error) {
                btnSave.setEnabled(true);
                if (error == null) {
                    dirty = false;
                    DialogFactory.toast(TextEditorActivity.this, R.string.saved);
                    finish();
                } else {
                    statusView.setVisibility(View.VISIBLE);
                    statusView.setText(R.string.save_failed);
                    DialogFactory.showError(TextEditorActivity.this, getString(R.string.save_failed) + "\n" + error);
                }
            }
        }.execute();
    }
}
