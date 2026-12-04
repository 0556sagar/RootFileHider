# RootFileHider

An Xposed/LSPosed module combined with SuSFS kernel integration to hide root-related files and directories from selected apps on Android.

## Features

* **Hide Custom Recovery**: TWRP / OrangeFox folders on internal storage and leftover recovery files
* **Hide Non-standard /sdcard Paths**: hides every top-level folder except the standard ones (Alarms, Android, Audiobooks, DCIM, Documents, Download, Movies, Music, Notifications, Pictures, Podcasts, Recordings, Ringtones, MIUI). An allow-list keeps your own folders visible.
* **Hide Non-standard /sdcard/Android Paths**: anything in `Android/` except `data`, `media`, `obb`
* **Hide /data/local/tmp Paths**
* **Hide Suspicious PTYs**: `/dev/pts/<n>` entries
* **Custom paths**: add or remove any file/folder, with undo
* **Apply on boot**: SuSFS rules are lost on reboot, so they are re-sent after boot
* **Status card**: shows whether the LSPosed module is active and whether root and `ksu_susfs` are available
* Material 3 UI with dynamic colors, edge-to-edge layout

## How it works

1. **Java layer (LSPosed)**: `FileHideHook` hooks `java.io.File` (exists/isFile/isDirectory/can*/length/lastModified/list/listFiles), `FileInputStream`, and `libcore.io.Linux` (`access`, `stat`, `lstat`, `open`), which also covers `java.nio`. Hidden paths return "not found". Only app processes with uid >= 10000 are affected.
2. **Kernel layer (SuSFS)**: **Apply to kernel** runs `ksu_susfs add_sus_path` for the custom paths and for the current contents of the folders the enabled rules cover. This also catches native code that bypasses Java.
3. `HideRules` is the single rule engine used by both the hook and the UI (pure Java, unit-testable).

Java hooks only apply to apps selected in the module scope in LSPosed. Restart a target app after changing settings.

## File structure

```text
app/src/main/java/com/rootfilehider/app/
├── HideRules.java      # rule engine (which path is hidden)
├── Config.java         # pref keys/defaults, world-readable prefs for LSPosed
├── FileHideHook.java   # LSPosed hooks
├── SusfsApplier.java   # root shell + ksu_susfs add_sus_path
├── BootReceiver.java   # re-apply on boot
├── App.java            # dynamic colors
└── MainActivity.java   # Material 3 UI
```
