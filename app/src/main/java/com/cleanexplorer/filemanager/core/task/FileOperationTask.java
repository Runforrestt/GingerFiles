package com.cleanexplorer.filemanager.core.task;

import android.os.AsyncTask;

import com.cleanexplorer.filemanager.core.fs.ArchiveManager;
import com.cleanexplorer.filemanager.core.fs.FileOperator;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

public class FileOperationTask extends AsyncTask<Void, FileOperationTask.Progress, FileOperator.OperationResult> {

    public static final int OP_COPY = 1;
    public static final int OP_MOVE = 2;
    public static final int OP_DELETE = 3;
    public static final int OP_COMPRESS = 4;
    public static final int OP_EXTRACT = 5;

    public static class Progress {
        public final String currentName;
        public final int currentIndex;
        public final int totalCount;
        public final long bytesDone;
        public final long totalBytes;

        public Progress(String currentName, int currentIndex, int totalCount, long bytesDone, long totalBytes) {
            this.currentName = currentName;
            this.currentIndex = currentIndex;
            this.totalCount = totalCount;
            this.bytesDone = bytesDone;
            this.totalBytes = totalBytes;
        }
    }

    public interface Listener {
        void onProgress(Progress progress);
        void onDone(FileOperator.OperationResult result);
    }

    private final int operation;
    private final List<File> sources;
    private final File destination;
    private final boolean allowRoot;
    private Listener listener;
    private final AtomicBoolean cancelFlag = new AtomicBoolean(false);

    public FileOperationTask(int operation, List<File> sources, File destination,
                             boolean allowRoot, Listener listener) {
        this.operation = operation;
        this.sources = sources != null ? new ArrayList<File>(sources) : new ArrayList<File>();
        this.destination = destination;
        this.allowRoot = allowRoot;
        this.listener = listener;
    }

    public void requestCancel() {
        cancelFlag.set(true);
        // Do not call cancel(true) to avoid interrupting I/O mid-stream.
        // The task checks cancelFlag between chunks/files and returns a cancelled result.
    }

    public void clearListener() {
        listener = null;
    }

    @Override
    protected FileOperator.OperationResult doInBackground(Void... params) {
        switch (operation) {
            case OP_COPY:
                return FileOperator.copyFiles(sources, destination, allowRoot, opListener());
            case OP_MOVE:
                return FileOperator.moveFiles(sources, destination, allowRoot, opListener());
            case OP_DELETE:
                return FileOperator.deleteFiles(sources, allowRoot, opListener());
            case OP_COMPRESS:
                return toOperationResult(ArchiveManager.compress(sources, destination, archiveListener()));
            case OP_EXTRACT:
                if (sources.isEmpty()) {
                    return FileOperator.OperationResult.fail("No archive source");
                }
                return toOperationResult(ArchiveManager.extract(sources.get(0), destination, archiveListener()));
            default:
                return FileOperator.OperationResult.fail("Unknown operation");
        }
    }

    private FileOperator.OperationResult toOperationResult(ArchiveManager.ArchiveResult r) {
        if (r == null) return FileOperator.OperationResult.fail("Operation failed");
        if (r.cancelled) return FileOperator.OperationResult.cancelled(r.count);
        if (r.success) return FileOperator.OperationResult.ok(r.count);
        return FileOperator.OperationResult.fail(r.errorMessage);
    }

    private FileOperator.OperationListener opListener() {
        return new FileOperator.OperationListener() {
            @Override
            public void onProgress(String currentName, int currentIndex, int totalCount, long bytesCopied, long totalBytes) {
                publishProgress(new Progress(currentName, currentIndex, totalCount, bytesCopied, totalBytes));
            }

            @Override
            public boolean isCancelled() {
                return cancelFlag.get() || FileOperationTask.this.isCancelled();
            }
        };
    }

    private ArchiveManager.ArchiveListener archiveListener() {
        return new ArchiveManager.ArchiveListener() {
            @Override
            public void onProgress(String currentName, int index, int total, long bytesDone, long totalBytes) {
                publishProgress(new Progress(currentName, index, total, bytesDone, totalBytes));
            }

            @Override
            public boolean isCancelled() {
                return cancelFlag.get() || FileOperationTask.this.isCancelled();
            }
        };
    }

    @Override
    protected void onProgressUpdate(Progress... values) {
        if (listener != null && values != null && values.length > 0 && values[0] != null) {
            listener.onProgress(values[0]);
        }
    }

    @Override
    protected void onPostExecute(FileOperator.OperationResult result) {
        if (listener != null) {
            listener.onDone(result);
        }
    }

    @Override
    protected void onCancelled() {
        if (listener != null) {
            listener.onDone(FileOperator.OperationResult.cancelled(0));
        }
    }
}
