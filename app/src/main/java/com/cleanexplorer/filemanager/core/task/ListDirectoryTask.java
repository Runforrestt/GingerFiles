package com.cleanexplorer.filemanager.core.task;

import android.os.AsyncTask;

import com.cleanexplorer.filemanager.core.fs.DirectoryRepository;
import com.cleanexplorer.filemanager.core.model.SortOption;

import java.io.File;

public class ListDirectoryTask extends AsyncTask<Void, Void, DirectoryRepository.ListResult> {
    private final DirectoryRepository repo;
    private final File dir;
    private final boolean showHidden;
    private final SortOption sortOption;
    private final boolean allowRoot;
    private final String query; // null for no filter
    private final TaskCallback<DirectoryRepository.ListResult> callback;

    public ListDirectoryTask(DirectoryRepository repo, File dir, boolean showHidden,
                             SortOption sortOption, boolean allowRoot, String query,
                             TaskCallback<DirectoryRepository.ListResult> callback) {
        this.repo = repo;
        this.dir = dir;
        this.showHidden = showHidden;
        this.sortOption = sortOption;
        this.allowRoot = allowRoot;
        this.query = query;
        this.callback = callback;
    }

    @Override
    protected DirectoryRepository.ListResult doInBackground(Void... params) {
        if (isCancelled()) return null;
        if (query != null && query.trim().length() > 0) {
            return repo.search(dir, query, showHidden, sortOption, allowRoot);
        }
        return repo.list(dir, showHidden, sortOption, allowRoot);
    }

    @Override
    protected void onPostExecute(DirectoryRepository.ListResult result) {
        if (callback != null && !isCancelled()) {
            callback.onResult(result);
        }
    }
}
