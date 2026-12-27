package com.cleanexplorer.filemanager.ui;

import android.app.Activity;
import android.os.Bundle;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.Spinner;
import android.widget.TextView;
import com.cleanexplorer.filemanager.R;
import com.cleanexplorer.filemanager.core.fs.RootShell;
import com.cleanexplorer.filemanager.core.model.SortOption;
import com.cleanexplorer.filemanager.core.prefs.AppPreferences;
import com.cleanexplorer.filemanager.ui.dialog.DialogFactory;

public class SettingsActivity extends Activity {

    public static final String EXTRA_CURRENT_DIR = "extra_current_dir";

    private AppPreferences prefs;
    private boolean darkTheme;

    private CheckBox checkShowHidden;
    private CheckBox checkRootMode;
    private Spinner spinnerSort;
    private EditText inputStartDir;
    private String currentDir = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        prefs = new AppPreferences(this);
        darkTheme = prefs.isDarkTheme();
        setTheme(darkTheme ? R.style.AppThemeDark : R.style.AppThemeLight);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);

        if (getIntent() != null) {
            currentDir = getIntent().getStringExtra(EXTRA_CURRENT_DIR);
            if (currentDir == null) currentDir = "";
        }

        bindViews();
        applyThemeColors();
        loadValues();
    }

    private void bindViews() {
        ImageButton btnBack = (ImageButton) findViewById(R.id.btn_back);
        btnBack.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });

        checkShowHidden = (CheckBox) findViewById(R.id.check_show_hidden);
        checkRootMode = (CheckBox) findViewById(R.id.check_root_mode);
        spinnerSort = (Spinner) findViewById(R.id.spinner_sort);
        inputStartDir = (EditText) findViewById(R.id.input_start_dir);

        ArrayAdapter<CharSequence> sortAdapter = ArrayAdapter.createFromResource(this,
                R.array.sort_options, android.R.layout.simple_spinner_item);
        sortAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinnerSort.setAdapter(sortAdapter);

        Button btnUseCurrent = (Button) findViewById(R.id.btn_use_current);
        btnUseCurrent.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (currentDir != null && currentDir.length() > 0) {
                    inputStartDir.setText(currentDir);
                }
            }
        });

        Button btnSaveStartDir = (Button) findViewById(R.id.btn_save_start_dir);
        btnSaveStartDir.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String value = inputStartDir.getText().toString().trim();
                prefs.setStartDir(value);
                DialogFactory.toast(SettingsActivity.this, R.string.saved);
            }
        });
    }

    private void loadValues() {
        checkShowHidden.setChecked(prefs.isShowHidden());
        checkRootMode.setChecked(prefs.isRootModeEnabled());
        inputStartDir.setText(prefs.getStartDir());

        SortOption sort = prefs.getSortOption();
        spinnerSort.setSelection(sortIndex(sort));

        // Attach listeners after loading values to avoid triggering side effects.
        checkShowHidden.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                prefs.setShowHidden(isChecked);
            }
        });

        checkRootMode.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                if (isChecked) {
                    boolean available = RootShell.isRootAvailable();
                    if (!available) {
                        checkRootMode.setChecked(false);
                        prefs.setRootModeEnabled(false);
                        DialogFactory.showError(SettingsActivity.this, getString(R.string.pref_root_not_available));
                        return;
                    }
                }
                prefs.setRootModeEnabled(isChecked);
            }
        });

        spinnerSort.setOnItemSelectedListener(new SimpleSelectionListener() {
            @Override
            public void onSelected(int position) {
                SortOption current = prefs.getSortOption();
                int field = sortFieldFromIndex(position);
                prefs.setSortOption(new SortOption(field, current.ascending));
            }
        });
    }

    private int sortIndex(SortOption option) {
        switch (option.field) {
            case SortOption.BY_TYPE:
                return 1;
            case SortOption.BY_SIZE:
                return 2;
            case SortOption.BY_DATE:
                return 3;
            case SortOption.BY_NAME:
            default:
                return 0;
        }
    }

    private int sortFieldFromIndex(int index) {
        switch (index) {
            case 1:
                return SortOption.BY_TYPE;
            case 2:
                return SortOption.BY_SIZE;
            case 3:
                return SortOption.BY_DATE;
            case 0:
            default:
                return SortOption.BY_NAME;
        }
    }

    private void applyThemeColors() {
        int bg = getResources().getColor(R.color.gb_bg_main);
        int text = getResources().getColor(R.color.gb_text);
        int secondary = getResources().getColor(R.color.gb_text_dim);
        int accent = getResources().getColor(R.color.gb_accent);

        findViewById(R.id.settings_root).setBackgroundColor(bg);
        findViewById(R.id.settings_header).setBackgroundResource(R.drawable.title_bar_background);

        ((TextView) findViewById(R.id.section_display)).setTextColor(accent);
        ((TextView) findViewById(R.id.section_nav)).setTextColor(accent);
        ((TextView) findViewById(R.id.section_advanced)).setTextColor(accent);
        ((TextView) findViewById(R.id.section_about)).setTextColor(accent);
        ((TextView) findViewById(R.id.label_sort)).setTextColor(text);
        ((TextView) findViewById(R.id.label_start_dir)).setTextColor(text);
        ((TextView) findViewById(R.id.summary_show_hidden)).setTextColor(secondary);
        ((TextView) findViewById(R.id.summary_root_mode)).setTextColor(secondary);
        ((TextView) findViewById(R.id.text_about)).setTextColor(secondary);
        checkShowHidden.setTextColor(text);
        checkRootMode.setTextColor(text);
        inputStartDir.setTextColor(text);
        inputStartDir.setBackgroundResource(R.drawable.edit_text);
    }

    private abstract static class SimpleSelectionListener implements android.widget.AdapterView.OnItemSelectedListener {
        private int lastPosition = -1;
        private boolean initialized = false;

        @Override
        public void onItemSelected(android.widget.AdapterView<?> parent, View view, int position, long id) {
            if (!initialized) {
                initialized = true;
                lastPosition = position;
                return;
            }
            if (position == lastPosition) {
                return;
            }
            lastPosition = position;
            onSelected(position);
        }

        @Override
        public void onNothingSelected(android.widget.AdapterView<?> parent) {
        }

        public abstract void onSelected(int position);
    }
}
