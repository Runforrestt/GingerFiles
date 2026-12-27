package com.cleanexplorer.filemanager.core.fs;

class TarHeader {
    String name = "";
    long size = 0;
    int mode = 0644;
    long modTime = 0;
    boolean isDirectory = false;
}
