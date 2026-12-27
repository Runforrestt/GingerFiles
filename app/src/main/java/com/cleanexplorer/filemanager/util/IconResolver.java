package com.cleanexplorer.filemanager.util;

import com.cleanexplorer.filemanager.R;
import com.cleanexplorer.filemanager.core.model.FileEntry;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

public final class IconResolver {
    private static final Set<String> TEXT = new HashSet<String>();
    private static final Set<String> IMAGE = new HashSet<String>();
    private static final Set<String> AUDIO = new HashSet<String>();
    private static final Set<String> VIDEO = new HashSet<String>();
    private static final Set<String> ARCHIVE = new HashSet<String>();
    private static final Set<String> APK = new HashSet<String>();
    private static final Set<String> EBOOK = new HashSet<String>();
    private static final Set<String> DOC = new HashSet<String>();

    static {
        add(TEXT, "txt,log,csv,xml,json,html,htm,md,ini,cfg,conf,prop,properties,java,kt,js,css,sh,bat,rc,smali");
        add(IMAGE, "jpg,jpeg,png,gif,bmp,webp");
        add(AUDIO, "mp3,wav,ogg,m4a,aac,flac,amr,mid,midi,wma");
        add(VIDEO, "mp4,3gp,3gpp,mkv,avi,webm,mov,wmv,flv,m4v,mpg,mpeg");
        add(ARCHIVE, "zip,jar,rar,7z,tar,gz,tgz,bz2,xz,iso,cab,arj,lzh");
        add(APK, "apk");
        add(EBOOK, "epub,fb2,mobi,azw,azw3,prc");
        add(DOC, "pdf,doc,docx,rtf,odt,xls,xlsx,ppt,pptx,chm");
    }

    private IconResolver() {
    }

    private static void add(Set<String> set, String csv) {
        String[] parts = csv.split(",");
        for (int i = 0; i < parts.length; i++) {
            String p = parts[i].trim().toLowerCase(Locale.US);
            if (p.length() > 0) set.add(p);
        }
    }

    public static int iconFor(FileEntry entry) {
        if (entry == null) return R.drawable.ic_file_generic;
        if (entry.isDirectory) return R.drawable.ic_folder;
        String ext = entry.extension == null ? "" : entry.extension.toLowerCase(Locale.US);
        if (ext.length() == 0) return R.drawable.ic_file_generic;
        if (APK.contains(ext)) return R.drawable.ic_file_apk;
        if (IMAGE.contains(ext)) return R.drawable.ic_file_image;
        if (AUDIO.contains(ext)) return R.drawable.ic_file_audio;
        if (VIDEO.contains(ext)) return R.drawable.ic_file_video;
        if (ARCHIVE.contains(ext)) return R.drawable.ic_file_zip;
        if (TEXT.contains(ext)) return R.drawable.ic_file_text;
        if (EBOOK.contains(ext) || DOC.contains(ext)) return R.drawable.ic_file_doc;
        return R.drawable.ic_file_generic;
    }

    public static boolean isImage(String ext) {
        if (ext == null) return false;
        return IMAGE.contains(ext.toLowerCase(Locale.US));
    }

    public static boolean isApk(String ext) {
        if (ext == null) return false;
        return APK.contains(ext.toLowerCase(Locale.US));
    }

    public static boolean isArchive(String ext) {
        if (ext == null) return false;
        return ARCHIVE.contains(ext.toLowerCase(Locale.US));
    }

    public static boolean isEbook(String ext) {
        if (ext == null) return false;
        return EBOOK.contains(ext.toLowerCase(Locale.US));
    }

    public static boolean isTextLike(String ext) {
        if (ext == null) return false;
        String e = ext.toLowerCase(Locale.US);
        return TEXT.contains(e) || "html".equals(e) || "htm".equals(e) || "xhtml".equals(e);
    }
}
