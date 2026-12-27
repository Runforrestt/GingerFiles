package com.cleanexplorer.filemanager.core.model;

import java.util.Comparator;

public final class SortOption {
    public static final int BY_NAME = 0;
    public static final int BY_TYPE = 1;
    public static final int BY_SIZE = 2;
    public static final int BY_DATE = 3;

    public final int field;
    public final boolean ascending;

    public SortOption(int field, boolean ascending) {
        this.field = field;
        this.ascending = ascending;
    }

    public static SortOption fromString(String value) {
        if ("type".equals(value)) return new SortOption(BY_TYPE, true);
        if ("size".equals(value)) return new SortOption(BY_SIZE, false);
        if ("date".equals(value)) return new SortOption(BY_DATE, false);
        return new SortOption(BY_NAME, true);
    }

    public String toStringValue() {
        switch (field) {
            case BY_TYPE:
                return "type";
            case BY_SIZE:
                return "size";
            case BY_DATE:
                return "date";
            case BY_NAME:
            default:
                return "name";
        }
    }

    public Comparator<FileEntry> comparator() {
        return new Comparator<FileEntry>() {
            @Override
            public int compare(FileEntry a, FileEntry b) {
                if (a.isDirectory != b.isDirectory) {
                    return a.isDirectory ? -1 : 1;
                }
                int result;
                switch (field) {
                    case BY_TYPE:
                        result = safe(a.extension).compareToIgnoreCase(safe(b.extension));
                        if (result == 0) {
                            result = safe(a.name).compareToIgnoreCase(safe(b.name));
                        }
                        break;
                    case BY_SIZE:
                        if (a.size < b.size) result = -1;
                        else if (a.size > b.size) result = 1;
                        else result = safe(a.name).compareToIgnoreCase(safe(b.name));
                        break;
                    case BY_DATE:
                        if (a.lastModified < b.lastModified) result = -1;
                        else if (a.lastModified > b.lastModified) result = 1;
                        else result = safe(a.name).compareToIgnoreCase(safe(b.name));
                        break;
                    case BY_NAME:
                    default:
                        result = safe(a.name).compareToIgnoreCase(safe(b.name));
                        break;
                }
                return ascending ? result : -result;
            }
        };
    }

    private static String safe(String s) {
        return s == null ? "" : s;
    }
}
