package com.cleanexplorer.filemanager.core.task;

public interface TaskCallback<T> {
    void onResult(T result);
}
