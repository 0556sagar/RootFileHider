# RootFileHider

<p align="center"><img src="docs/logo.png" width="120" alt="Root File Hider logo"></p>

An Xposed/LSPosed module to hide root-related files, directories and apps from selected apps on Android.

## Features

* **Hide Custom Recovery**: TWRP / OrangeFox folders on internal storage and leftover recovery files
* **Hide Non-standard /sdcard Paths**: hides every top-level folder except the standard ones (Alarms, Android, Audiobooks, DCIM, Documents, Download, Movies, Music, Notifications, Pictures, Podcasts, Recordings, Ringtones, MIUI). An allow-list keeps your own folders visible.
* **Hide Non-standard /sdcard/Android Paths**: anything in `Android/` except `data`, `media`, `obb`
* **Hide /data/local/tmp Paths**
* **Hide Suspicious PTYs**: `/dev/pts/<n>` entries
* **Hidden apps**: pick installed apps to hide. A hidden app reports itself as not installed to `getPackageInfo`, `getApplicationInfo`, `getPackageUid` and friends (not just from package lists), disappears from `getInstalledPackages` / `queryIntent*` / launch intents, and its `/data/data`, `/data/app` and `Android/{data,obb,media}` folders are hidden too. The module hides its own package the same way.
* **Custom paths**: add or remove any file/folder, with undo
* **Status card**: shows whether the LSPosed module is active
* Material 3 UI with dynamic colors, edge-to-edge layout

## How it works

1. **Java layer (LSPosed)**: `FileHideHook` hooks `java.io.File` (exists/isFile/isDirectory/can*/length/lastModified/list/listFiles), `FileInputStream`, and `libcore.io.Linux` (`access`, `stat`, `lstat`, `open`), which also covers `java.nio`. Hidden paths return "not found". Only app processes with uid >= 10000 are affected.
2. **App layer (LSPosed)**: `AppHider` hooks `ApplicationPackageManager`. By-name lookups throw `NameNotFoundException`, list and resolve APIs are filtered. The algorithm follows [Hide My Device](https://github.com/imkamaran/HideMyDevice) (MIT, © 2026 Kamaran Raheem).
3. `HideRules` is the single rule engine used by both the hook and the UI (pure Java, unit-testable).

Java hooks only apply to apps selected in the module scope in LSPosed. Restart a target app after changing settings.

## File structure

```text
app/src/main/java/com/rootfilehider/app/
├── HideRules.java      # rule engine (which path is hidden)
├── Config.java         # pref keys/defaults, world-readable prefs for LSPosed
├── FileHideHook.java   # LSPosed file hooks (entry point)
├── AppHider.java       # LSPosed package-hiding hooks
├── AppPicker.java      # app selection dialog
├── App.java            # dynamic colors
└── MainActivity.java   # Material 3 UI
```
