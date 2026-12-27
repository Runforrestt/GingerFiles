package com.cleanexplorer.filemanager.core.task;

import android.os.AsyncTask;

import com.cleanexplorer.filemanager.core.fs.FileOperator;

import java.io.File;

public class FolderSizeTask extends AsyncTask<Void, Void, long[]> {
    private final File file;
    private final TaskCallback<long[]> callback;

/** callback receives [sizeBytes, itemCount] */
    public FolderSizeTask(File file, TaskCallback<long[]> callback) {
        this.file = file;
        this.callback = callback;
    }

    @Override
    protected long[] doInBackground(Void... params) {
        if (file == null) return new long[] {0L, 0L};
        long size = FileOperator.getTotalSize(file);
        int count = FileOperator.countItems(file);
        return new long[] {size, (long) count};
    }

    @Override
    protected void onPostExecute(long[] result) {
        if (callback != null && !isCancelled()) {
            callback.onResult(result);
        }
    }
}
