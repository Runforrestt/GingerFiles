package com.cleanexplorer.filemanager.core.fs;

import com.cleanexplorer.filemanager.util.IconResolver;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

public final class MimeTypeResolver {
    private static final Map<String, String> MAP = new HashMap<String, String>();

    static {
        // Text
        MAP.put("txt", "text/plain");
        MAP.put("log", "text/plain");
        MAP.put("csv", "text/csv");
        MAP.put("xml", "text/xml");
        MAP.put("json", "application/json");
        MAP.put("html", "text/html");
        MAP.put("htm", "text/html");
        MAP.put("xhtml", "application/xhtml+xml");
        MAP.put("md", "text/plain");
        MAP.put("ini", "text/plain");
        MAP.put("cfg", "text/plain");
        MAP.put("conf", "text/plain");
        MAP.put("prop", "text/plain");
        MAP.put("properties", "text/plain");
        MAP.put("java", "text/plain");
        MAP.put("js", "text/plain");
        MAP.put("css", "text/css");
        MAP.put("sh", "text/plain");
        MAP.put("rc", "text/plain");
        MAP.put("smali", "text/plain");

        // Images
        MAP.put("jpg", "image/jpeg");
        MAP.put("jpeg", "image/jpeg");
        MAP.put("png", "image/png");
        MAP.put("gif", "image/gif");
        MAP.put("bmp", "image/bmp");
        MAP.put("webp", "image/webp");

        // Audio
        MAP.put("mp3", "audio/mpeg");
        MAP.put("wav", "audio/wav");
        MAP.put("ogg", "audio/ogg");
        MAP.put("m4a", "audio/mp4");
        MAP.put("aac", "audio/aac");
        MAP.put("flac", "audio/flac");
        MAP.put("amr", "audio/amr");
        MAP.put("mid", "audio/midi");
        MAP.put("midi", "audio/midi");
        MAP.put("wma", "audio/x-ms-wma");

        // Video
        MAP.put("mp4", "video/mp4");
        MAP.put("3gp", "video/3gpp");
        MAP.put("3gpp", "video/3gpp");
        MAP.put("mkv", "video/x-matroska");
        MAP.put("avi", "video/x-msvideo");
        MAP.put("webm", "video/webm");
        MAP.put("mov", "video/quicktime");
        MAP.put("wmv", "video/x-ms-wmv");
        MAP.put("flv", "video/x-flv");
        MAP.put("m4v", "video/mp4");
        MAP.put("mpg", "video/mpeg");
        MAP.put("mpeg", "video/mpeg");

        // Apps / archives
        MAP.put("apk", "application/vnd.android.package-archive");
        MAP.put("zip", "application/zip");
        MAP.put("jar", "application/java-archive");
        MAP.put("rar", "application/x-rar-compressed");
        MAP.put("7z", "application/x-7z-compressed");
        MAP.put("tar", "application/x-tar");
        MAP.put("gz", "application/gzip");
        MAP.put("tgz", "application/gzip");
        MAP.put("bz2", "application/x-bzip2");
        MAP.put("xz", "application/x-xz");
        MAP.put("iso", "application/x-iso9660-image");
        MAP.put("cab", "application/vnd.ms-cab-compressed");
        MAP.put("arj", "application/x-arj");
        MAP.put("lzh", "application/x-lzh");

        // Documents / ebooks
        MAP.put("pdf", "application/pdf");
        MAP.put("epub", "application/epub+zip");
        MAP.put("fb2", "application/xml");
        MAP.put("mobi", "application/x-mobipocket-ebook");
        MAP.put("azw", "application/vnd.amazon.ebook");
        MAP.put("azw3", "application/vnd.amazon.ebook");
        MAP.put("prc", "application/x-mobipocket-ebook");
        MAP.put("doc", "application/msword");
        MAP.put("docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document");
        MAP.put("rtf", "application/rtf");
        MAP.put("odt", "application/vnd.oasis.opendocument.text");
        MAP.put("xls", "application/vnd.ms-excel");
        MAP.put("xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        MAP.put("ppt", "application/vnd.ms-powerpoint");
        MAP.put("pptx", "application/vnd.openxmlformats-officedocument.presentationml.presentation");
        MAP.put("chm", "application/vnd.ms-htmlhelp");
    }

    private MimeTypeResolver() {
    }

    public static boolean isImageExt(String ext) {
        if (ext == null) return false;
        String e = ext.toLowerCase(Locale.US).trim();
        return "jpg".equals(e) || "jpeg".equals(e) || "png".equals(e) || "gif".equals(e)
                || "bmp".equals(e) || "webp".equals(e) || "heic".equals(e) || "heif".equals(e);
    }

    public static boolean isVideoExt(String ext) {
        if (ext == null) return false;
        String e = ext.toLowerCase(Locale.US).trim();
        return "mp4".equals(e) || "3gp".equals(e) || "3gpp".equals(e) || "mkv".equals(e)
                || "avi".equals(e) || "webm".equals(e) || "mov".equals(e) || "wmv".equals(e)
                || "flv".equals(e) || "m4v".equals(e) || "mpg".equals(e) || "mpeg".equals(e);
    }

    public static boolean isAudioExt(String ext) {
        if (ext == null) return false;
        String e = ext.toLowerCase(Locale.US).trim();
        return "mp3".equals(e) || "wav".equals(e) || "ogg".equals(e) || "m4a".equals(e)
                || "aac".equals(e) || "flac".equals(e) || "amr".equals(e) || "mid".equals(e)
                || "midi".equals(e) || "wma".equals(e);
    }

    public static String forName(String fileName) {
        String ext = extension(fileName);
        if (ext.length() == 0) return "application/octet-stream";
        String mime = MAP.get(ext);
        return mime != null ? mime : "application/octet-stream";
    }

    public static boolean isText(String fileName) {
        String ext = extension(fileName);
        if (ext.length() == 0) return false;
        if (IconResolver.isTextLike(ext)) return true;
        String mime = MAP.get(ext);
        if (mime == null) return false;
        return mime.startsWith("text/") || "application/json".equals(mime) || "application/xml".equals(mime);
    }

    public static boolean isEbook(String fileName) {
        String ext = extension(fileName);
        return IconResolver.isEbook(ext);
    }

    public static boolean isArchive(String fileName) {
        String ext = extension(fileName);
        return IconResolver.isArchive(ext);
    }

    public static String extension(String fileName) {
        if (fileName == null) return "";
        int dot = fileName.lastIndexOf('.');
        if (dot <= 0 || dot == fileName.length() - 1) return "";
        return fileName.substring(dot + 1).toLowerCase(Locale.US);
    }
}
