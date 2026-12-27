package com.cleanexplorer.filemanager.ui.dialog;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ProgressBar;
import android.widget.TextView;

import com.cleanexplorer.filemanager.R;
import com.cleanexplorer.filemanager.core.task.FileOperationTask;

public class OperationProgressDialog {
    public interface CancelListener {
        void onCancelRequested();
    }

    private final AlertDialog dialog;
    private final TextView messageView;
    private final TextView detailView;
    private final ProgressBar progressBar;

    public OperationProgressDialog(Context context, String title, final CancelListener cancelListener) {
        View view = LayoutInflater.from(context).inflate(R.layout.dialog_progress, null);
        messageView = (TextView) view.findViewById(R.id.progress_message);
        detailView = (TextView) view.findViewById(R.id.progress_detail);
        progressBar = (ProgressBar) view.findViewById(R.id.progress_bar);
        progressBar.setIndeterminate(true);

        AlertDialog.Builder builder = new AlertDialog.Builder(context);
        builder.setTitle(title);
        builder.setView(view);
        builder.setCancelable(false);
        builder.setNegativeButton(R.string.cancel, new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface dialog, int which) {
                if (cancelListener != null) {
                    cancelListener.onCancelRequested();
                }
            }
        });
        dialog = builder.create();
    }

    public void show() {
        dialog.show();
    }

    public void dismiss() {
        try {
            if (dialog.isShowing()) {
                dialog.dismiss();
            }
        } catch (Exception ignored) {
            // Window may already be gone.
        }
    }

    public void update(FileOperationTask.Progress progress, String defaultMessage) {
        if (progress == null) return;
        if (progress.currentName != null) {
            messageView.setText(defaultMessage);
            detailView.setText(progress.currentName);
        }
        if (progress.totalBytes > 0) {
            progressBar.setIndeterminate(false);
            int percent = (int) Math.min(100, (progress.bytesDone * 100 / progress.totalBytes));
            progressBar.setProgress(percent);
        } else if (progress.totalCount > 0) {
            progressBar.setIndeterminate(false);
            int percent = (int) Math.min(100, (progress.currentIndex * 100 / progress.totalCount));
            progressBar.setProgress(percent);
        } else {
            progressBar.setIndeterminate(true);
        }
    }
}
