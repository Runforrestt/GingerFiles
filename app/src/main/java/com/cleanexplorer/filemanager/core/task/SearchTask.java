package com.cleanexplorer.filemanager.core.task;

import com.cleanexplorer.filemanager.core.fs.DirectoryRepository;
import com.cleanexplorer.filemanager.core.model.SortOption;

import java.io.File;

/** Search is implemented as a filtered directory list task (same as ListDirectoryTask with query), kept as a named class for clarity. */
public class SearchTask extends ListDirectoryTask {
    public SearchTask(DirectoryRepository repo, File dir, boolean showHidden,
                      SortOption sortOption, boolean allowRoot, String query,
                      TaskCallback<DirectoryRepository.ListResult> callback) {
        super(repo, dir, showHidden, sortOption, allowRoot, query, callback);
    }
}
