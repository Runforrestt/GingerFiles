package com.cleanexplorer.filemanager.core.model;

public class FileEntry {
    public final String path;
    public final String name;
    public final boolean isDirectory;
    public final long size;
    public final long lastModified;
    public final String extension;
    public final boolean canRead;
    public final boolean canWrite;
    public final boolean canExecute;
    public final boolean isHidden;

    public FileEntry(String path,
                     String name,
                     boolean isDirectory,
                     long size,
                     long lastModified,
                     String extension,
                     boolean canRead,
                     boolean canWrite,
                     boolean canExecute,
                     boolean isHidden) {
        this.path = path;
        this.name = name;
        this.isDirectory = isDirectory;
        this.size = size;
        this.lastModified = lastModified;
        this.extension = extension;
        this.canRead = canRead;
        this.canWrite = canWrite;
        this.canExecute = canExecute;
        this.isHidden = isHidden;
    }
}
