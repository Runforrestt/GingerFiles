package com.cleanexplorer.filemanager.ui.dialog;

import android.app.AlertDialog;
import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.TextView;

import com.cleanexplorer.filemanager.R;
import com.cleanexplorer.filemanager.core.model.FileEntry;
import com.cleanexplorer.filemanager.core.task.FolderSizeTask;
import com.cleanexplorer.filemanager.core.task.TaskCallback;
import com.cleanexplorer.filemanager.util.FileFormatUtils;

import java.io.File;

public final class PropertiesDialog {
    private PropertiesDialog() {
    }

    public static void show(Context context, FileEntry entry) {
        View view = LayoutInflater.from(context).inflate(R.layout.dialog_properties, null);
        TextView name = (TextView) view.findViewById(R.id.prop_name);
        TextView path = (TextView) view.findViewById(R.id.prop_path);
        TextView type = (TextView) view.findViewById(R.id.prop_type);
        final TextView size = (TextView) view.findViewById(R.id.prop_size);
        TextView modified = (TextView) view.findViewById(R.id.prop_modified);
        TextView perms = (TextView) view.findViewById(R.id.prop_permissions);
        final TextView extra = (TextView) view.findViewById(R.id.prop_extra);

        name.setText(entry.name);
        path.setText(entry.path);
        type.setText(entry.isDirectory ? context.getString(R.string.type_folder) : context.getString(R.string.type_file));
        modified.setText(FileFormatUtils.formatDate(entry.lastModified));
        perms.setText(FileFormatUtils.formatPermissions(entry.canRead, entry.canWrite, entry.canExecute, entry.isDirectory));

        StringBuilder extraText = new StringBuilder();
        extraText.append(context.getString(R.string.prop_readable)).append(": ").append(entry.canRead ? context.getString(R.string.yes) : context.getString(R.string.no));
        extraText.append("\n");
        extraText.append(context.getString(R.string.prop_writable)).append(": ").append(entry.canWrite ? context.getString(R.string.yes) : context.getString(R.string.no));
        extraText.append("\n");
        extraText.append(context.getString(R.string.prop_hidden)).append(": ").append(entry.isHidden ? context.getString(R.string.yes) : context.getString(R.string.no));
        extra.setText(extraText.toString());

        if (!entry.isDirectory) {
            size.setText(FileFormatUtils.formatSize(entry.size));
        } else {
            size.setText(R.string.calculating);
            new FolderSizeTask(new File(entry.path), new TaskCallback<long[]>() {
                @Override
                public void onResult(long[] result) {
                    if (result == null) return;
                    long bytes = result[0];
                    long count = result[1];
                    size.setText(FileFormatUtils.formatSize(bytes) + " (" + count + " items)");
                }
            }).execute();
        }

        new AlertDialog.Builder(context)
                .setTitle(R.string.properties_title)
                .setView(view)
                .setPositiveButton(R.string.ok, null)
                .show();
    }
}
