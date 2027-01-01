# GingerFiles

**GingerFiles** is a lightweight file manager for **Android 2.3.3 Gingerbread** (API 10) and up. Built with classic Android views (Java 7, no AndroidX, no Kotlin) and a dark Gingerbread theme, its goal is simple: to offer a fast file manager for low-end devices without sacrificing essential features.

<img src="imgs/logo.png" alt="GingerFiles logo" width="220"/>

<img src="imgs/screen1-quick-access.png" alt="Quick access panel" width="240"/> <img src="imgs/screen2-file-browser.png" alt="File browser" width="240"/>

## Features

**File management**
* Browse internal storage and system folders (list/grid view)
* Copy, cut, paste, rename, delete, share, and file properties
* Multi-select with batch actions
* Create folders and text files
* Bookmarks/favorites and quick access locations
* Search inside folders and category browsing
* Sort options and hidden-files toggle
* Acts as a file/folder picker for other apps (ACTION_GET_CONTENT / ACTION_PICK / OpenIntents PICK_FILE & PICK_DIRECTORY)

**Archives and apps**
* Native extract/create support for **ZIP/JAR/APK/EPUB** (ZIP), **TAR**, **TAR.GZ/TGZ**, and **GZ** (Java, API 10 compatible)
* APK install/open flow from file entries
* Installed app manager

**Viewers and editor**
* Built-in text editor for text-like files
* Image viewer (swipe to change image)
* Ebook viewer for **EPUB/FB2/HTML/XHTML/MHTML/TXT** (chapter navigation, TOC, day/night, font size)
* CBZ comic viewer (lightweight)
* CBR/PDF are opened with external apps (no heavy native engine bundled)

**Tools**
* Local **FTP server** (LAN) with configurable port/user/password/root (anonymous by default)
* Task manager (RAM/battery info, close background tasks; stronger root force-stop for stubborn background services, only when explicitly requested)
* Storage analyzer
* Recycle bin
* Batch rename
* Checksums (MD5 / SHA-1)

**UI / device support**
* Dark Gingerbread/Holo-style interface (XML views)
* Physical/menu button friendly classic UI
* English (default) and Spanish (`values-es`)

## Download

* [GitHub Releases](https://github.com/Runforrestt/GingerFiles/releases) — `GingerFiles-1.0.2.apk` (v1.0.2, `versionCode 3`)

Package name: `com.cleanexplorer.filemanager`

## Build

This project targets the classic Android toolchain (AGP 2.3.3 / Gradle 3.3 era, Java 7 source/target). A Gradle wrapper is not bundled in this repo.

### Option A: Gradle (if you have Gradle 3.3 + JDK 8)

```bash
gradle assembleDebug
```

### Option B: manual classic build (aapt2/javac/d8/R8/apksigner)

Build with JDK 8 (`javac -source 1.7 -target 1.7`), Android SDK build-tools, and `apksigner`. The debug APK can be produced with `d8/R8 --min-api 10` and signed with a debug keystore (v1 signature). This is the same style used for release packaging in this project.

Notes for building:
* Adjust local SDK/JDK paths for your machine.
* `minSdkVersion` is 10 (Android 2.3.3). Target/compile SDK are configured for modern Android compatibility.

## Notes and compatibility

* **Designed for old Android first.** GingerFiles avoids AndroidX/Jetpack and keeps UI/logic compatible with API 10 devices.
* **FTP is local/LAN.** It runs in-process for local transfers; anonymous access is the default unless you set credentials.
* **Task manager limits.** On Android 2.3, apps without root can only close background/cached processes reliably. Root force-stop is explicit and device/ROM behavior may vary.
* **Ebook/comic support is lightweight.** EPUB/FB2/HTML/TXT/CBZ are handled by built-in lightweight viewers; CBR/PDF require an external app.
* **Archive formats.** Native support is ZIP/TAR/GZ/TAR.GZ/TGZ. Other formats (RAR/7Z, etc.) are not extracted natively.

## Project layout

```text
app/src/main/
  java/com/cleanexplorer/filemanager/
    app/        # Application entry
    core/
      fs/       # File operations, archives, storage, recycle bin, root, MIME
      ftp/      # Lightweight in-process FTP server
      task/     # Async background tasks (list/copy/search/thumbnail/etc.)
      taskmanager/ # Running tasks/process info
      storage/  # Storage analyzer
      prefs/    # Preferences/bookmarks
      model/    # Data models
    ui/         # Activities, adapters, dialogs, views
    util/       # Utilities (format, permissions, share, thumbnails)
    provider/   # FileProvider
  res/          # XML layouts, drawables, strings (en + values-es)
imgs/           # README logo and screenshots
```

## License

This project is licensed under the **WTFPL** (Do What The Fuck You Want To Public License), Version 2. See [`LICENSE`](LICENSE).
