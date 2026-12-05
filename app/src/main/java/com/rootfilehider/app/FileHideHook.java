package com.rootfilehider.app;

import android.system.ErrnoException;
import android.system.OsConstants;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.util.ArrayList;
import java.util.List;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XC_MethodReplacement;
import de.robv.android.xposed.XSharedPreferences;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public class FileHideHook implements IXposedHookLoadPackage {

    private static final String SELF = "com.rootfilehider.app";

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        // Let our own UI know the module is active.
        if (SELF.equals(lpparam.packageName)) {
            try {
                XposedHelpers.findAndHookMethod(SELF + ".MainActivity", lpparam.classLoader,
                        "isModuleActive", XC_MethodReplacement.returnConstant(true));
            } catch (Throwable t) {
                XposedBridge.log("RootFileHider: status hook failed: " + t);
            }
            return;
        }

        // Only normal app processes (uid >= 10000), never system processes.
        if (android.os.Process.myUid() % 100000 < 10000) return;

        XSharedPreferences prefs = new XSharedPreferences(SELF, Config.PREFS_NAME);
        final HideRules rules = Config.load(prefs);

        // App hiding always runs: the module conceals its own package even with an empty list.
        AppHider.install(rules.hiddenApps, SELF);

        if (rules.isEmpty()) return;

        hookJavaIo(rules);
        hookLibcore(rules, lpparam.classLoader);
    }

    /** java.io.File level: exists/isFile/..., size, directory listings, FileInputStream. */
    private static void hookJavaIo(final HideRules rules) {
        XC_MethodHook falseHook = new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                if (rules.isHidden(((File) param.thisObject).getAbsolutePath())) param.setResult(false);
            }
        };
        for (String m : new String[]{"exists", "isFile", "isDirectory", "canRead", "canWrite", "canExecute"}) {
            XposedBridge.hookAllMethods(File.class, m, falseHook);
        }

        XC_MethodHook zeroHook = new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                if (rules.isHidden(((File) param.thisObject).getAbsolutePath())) param.setResult(0L);
            }
        };
        XposedBridge.hookAllMethods(File.class, "length", zeroHook);
        XposedBridge.hookAllMethods(File.class, "lastModified", zeroHook);

        // Directory listings (all overloads, incl. FilenameFilter / FileFilter variants)
        XposedBridge.hookAllMethods(File.class, "list", new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                Object r = param.getResult();
                if (!(r instanceof String[])) return;
                String parent = ((File) param.thisObject).getAbsolutePath();
                List<String> keep = new ArrayList<>();
                boolean changed = false;
                for (String name : (String[]) r) {
                    if (rules.isHiddenChild(parent, name)) changed = true;
                    else keep.add(name);
                }
                if (changed) param.setResult(keep.toArray(new String[0]));
            }
        });
        XposedBridge.hookAllMethods(File.class, "listFiles", new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                Object r = param.getResult();
                if (!(r instanceof File[])) return;
                List<File> keep = new ArrayList<>();
                boolean changed = false;
                for (File f : (File[]) r) {
                    if (rules.isHidden(f.getAbsolutePath())) changed = true;
                    else keep.add(f);
                }
                if (changed) param.setResult(keep.toArray(new File[0]));
            }
        });

        XposedBridge.hookAllConstructors(FileInputStream.class, new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                if (param.args.length == 0) return;
                Object a = param.args[0];
                String path = a instanceof File ? ((File) a).getAbsolutePath()
                        : a instanceof String ? (String) a : null;
                if (path != null && rules.isHidden(path)) {
                    param.setThrowable(new FileNotFoundException(
                            path + " (No such file or directory)"));
                }
            }
        });
    }

    /**
     * libcore.io.Linux (the layer under java.io / java.nio on Android): access, stat, lstat, open
     * throw ENOENT for hidden paths. Covers java.nio and anything that bypasses File.
     */
    private static void hookLibcore(final HideRules rules, ClassLoader cl) {
        try {
            Class<?> linux = XposedHelpers.findClass("libcore.io.Linux", cl);
            XC_MethodHook enoent = new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (param.args.length == 0 || !(param.args[0] instanceof String)) return;
                    if (rules.isHidden((String) param.args[0])) {
                        param.setThrowable(new ErrnoException(param.method.getName(), OsConstants.ENOENT));
                    }
                }
            };
            for (String m : new String[]{"access", "stat", "lstat", "open"}) {
                XposedBridge.hookAllMethods(linux, m, enoent);
            }
        } catch (Throwable t) {
            XposedBridge.log("RootFileHider: libcore hook failed: " + t);
        }
    }
}
