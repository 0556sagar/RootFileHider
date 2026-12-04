package com.rootfilehider.app;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XSharedPreferences;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public class FileHideHook implements IXposedHookLoadPackage {

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        XSharedPreferences prefs = new XSharedPreferences("com.rootfilehider.app", "hidden_files_prefs");
        Set<String> hiddenPaths = prefs.getStringSet("hidden_paths", null);

        if (hiddenPaths == null || hiddenPaths.isEmpty()) {
            return;
        }

        // 1. Direct existence & access checks (File.exists, isFile, isDirectory, canRead, etc.)
        String[] boolChecks = {"exists", "isFile", "isDirectory", "canRead", "canWrite", "canExecute"};
        for (String method : boolChecks) {
            XposedHelpers.findAndHookMethod(File.class, method, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    File file = (File) param.thisObject;
                    if (isTargetHidden(file.getAbsolutePath(), hiddenPaths)) {
                        param.setResult(false);
                    }
                }
            });
        }

        // 2. File size lookup (length() returns 0L if file doesn't exist)
        XposedHelpers.findAndHookMethod(File.class, "length", new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                File file = (File) param.thisObject;
                if (isTargetHidden(file.getAbsolutePath(), hiddenPaths)) {
                    param.setResult(0L);
                }
            }
        });

        // 3. Directory listing (File.listFiles)
        XposedHelpers.findAndHookMethod(File.class, "listFiles", new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                File[] files = (File[]) param.getResult();
                if (files == null) return;

                List<File> filtered = new ArrayList<>();
                for (File f : files) {
                    if (!isTargetHidden(f.getAbsolutePath(), hiddenPaths)) {
                        filtered.add(f);
                    }
                }
                param.setResult(filtered.toArray(new File[0]));
            }
        });

        // 4. Directory listing strings (File.list)
        XposedHelpers.findAndHookMethod(File.class, "list", new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                String[] names = (String[]) param.getResult();
                if (names == null) return;

                File parent = (File) param.thisObject;
                String parentPath = parent.getAbsolutePath();
                List<String> filtered = new ArrayList<>();

                for (String name : names) {
                    String fullPath = parentPath.equals("/") ? "/" + name : parentPath + "/" + name;
                    if (!isTargetHidden(fullPath, hiddenPaths)) {
                        filtered.add(name);
                    }
                }
                param.setResult(filtered.toArray(new String[0]));
            }
        });

        // 5. Direct file read (FileInputStream)
        XposedBridge.hookAllConstructors(FileInputStream.class, new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                if (param.args.length > 0 && param.args[0] instanceof File) {
                    File file = (File) param.args[0];
                    if (isTargetHidden(file.getAbsolutePath(), hiddenPaths)) {
                        param.setThrowable(new FileNotFoundException(
                            file.getPath() + ": open failed: ENOENT (No such file or directory)"
                        ));
                    }
                }
            }
        });
    }

    private boolean isTargetHidden(String path, Set<String> hiddenPaths) {
        if (path == null) return false;
        for (String hidden : hiddenPaths) {
            if (path.equals(hidden) || path.startsWith(hidden + "/")) {
                return true;
            }
        }
        return false;
    }
}
