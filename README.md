# RootFileHider

An Xposed/LSPosed module combined with SuSFS kernel integration to hide specific user-defined file and directory paths on Android.

## File Structure

```text
RootFileHider/
├── .github/workflows/build.yml          # GitHub Actions (Auto APK build)
├── settings.gradle
├── build.gradle
└── app/
    ├── build.gradle
    └── src/main/
        ├── AndroidManifest.xml
        ├── assets/
        │   └── xposed_init              # Hook entry point
        ├── res/layout/
        │   └── activity_main.xml        # Input box + Add button + ListView
        └── java/com/rootfilehider/app/
            ├── MainActivity.java        # UI: File path add/delete + SuSFS apply
            └── FileHideHook.java        # Hides ONLY the files you added in the list
```

## Key Features

* **Targeted Path Hiding:** Conceals only the specific file and directory paths manually added to the user list rather than blocking broad system directories.
* **Dual-Layer Concealment:** Combines Java-level framework hooking (Xposed/LSPosed) with kernel-level filesystem spoofing (SuSFS) for comprehensive root and file hiding.
* **Dynamic List Management:** Allows adding and removing custom target file paths on the fly via the `MainActivity` interface without requiring a module rebuild.
* **Automated CI Builds:** Configured with GitHub Actions (`.github/workflows/build.yml`) to automatically compile and package the APK on repository updates.

## Working Algorithm

1. **Configuration & Storage (`MainActivity.java`)**
   * The user enters target file paths (e.g., `/data/adb/magisk`, `/system/bin/su`) in the UI (`activity_main.xml`).
   * Validated paths are saved to a shared configuration accessible by both the hook module and root shell commands.
   * When applied, `MainActivity` executes root shell commands to register those exact paths with the **SuSFS** kernel interface (`ksu_susfs add_sus_path`), hiding them at the VFS/kernel level.

2. **Module Initialization (`xposed_init` → `FileHideHook.java`)**
   * When a target app process starts, the Xposed framework reads `assets/xposed_init` and invokes `FileHideHook.handleLoadPackage()`.
   * The hook loads the user-defined blacklist of paths from the shared configuration.

3. **API Interception & Filtering (`FileHideHook.java`)**
   * **Existence & Metadata Checks:** Hooks `java.io.File` methods (`exists()`, `isFile()`, `isDirectory()`, `canRead()`, `length()`). If the queried path matches an entry in the user's list, the hook forces a `false` or `0` return value.
   * **Directory Listing Scrubbing:** Hooks `File.list()` and `File.listFiles()`. When an app scans a parent directory, the hook intercepts the returned array and strips out any filenames matching the hidden paths before passing the list back to the caller.
   * **Native/NIO File Access:** Intercepts `java.nio.file.Files` and `UnixFileSystem` lookups to throw a `FileNotFoundException` or `NoSuchFileException` when a blacklisted path is queried directly.
