package com.rootfilehider.app;

import android.content.pm.ApplicationInfo;
import android.content.pm.ComponentInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.content.pm.ResolveInfo;
import android.content.pm.VersionedPackage;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * Hides packages from the apps in the module scope.
 *
 * The approach follows Hide My Device (https://github.com/imkamaran/HideMyDevice, MIT,
 * (c) 2026 Kamaran Raheem): detection almost never enumerates packages, it asks for the one it
 * already suspects. So besides filtering the list / query APIs, every by-name lookup fails exactly
 * like it would for a package that is not installed (NameNotFoundException).
 */
final class AppHider {
    private static final String TAG = "RootFileHider: ";
    private static final String PM_CLASS = "android.app.ApplicationPackageManager";
    private static final AtomicBoolean installed = new AtomicBoolean();

    private AppHider() {}

    /** Hooks ApplicationPackageManager once per process. The module's own package is always hidden. */
    static void install(Set<String> userHidden, String selfPackage) {
        if (!installed.compareAndSet(false, true)) return;

        final Set<String> hidden = new HashSet<>();
        if (userHidden != null) hidden.addAll(userHidden);
        hidden.add(selfPackage);
        final Set<String> hiddenSet = Collections.unmodifiableSet(hidden);

        Class<?> pm = XposedHelpers.findClassIfExists(PM_CLASS, null);
        if (pm == null) {
            XposedBridge.log(TAG + "no " + PM_CLASS);
            return;
        }

        // By-name lookups: behave like "package not installed".
        // Only methods that declare NameNotFoundException; throwing it from one that does not
        // would surface as UndeclaredThrowableException and be louder than the real answer.
        XC_MethodHook notInstalled = new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                String name = packageOf(param.args);
                if (name != null && hiddenSet.contains(name)) {
                    param.setThrowable(new PackageManager.NameNotFoundException(name));
                }
            }
        };
        for (String m : new String[]{"getPackageInfo", "getPackageInfoAsUser",
                "getApplicationInfo", "getApplicationInfoAsUser",
                "getPackageUid", "getPackageUidAsUser", "getPackageGids"}) {
            hookAll(pm, m, notInstalled);
        }

        // Launch intents: "no launcher activity".
        XC_MethodHook noIntent = new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                String name = packageOf(param.args);
                if (name != null && hiddenSet.contains(name)) param.setResult(null);
            }
        };
        hookAll(pm, "getLaunchIntentForPackage", noIntent);
        hookAll(pm, "getLeanbackLaunchIntentForPackage", noIntent);

        // Resolving an intent can reveal a package without ever naming it.
        XC_MethodHook filterResolve = new XC_MethodHook() {
            @Override
            @SuppressWarnings("unchecked")
            protected void afterHookedMethod(MethodHookParam param) {
                Object result = param.getResult();
                if (result instanceof List) {
                    List<Object> kept = new ArrayList<>();
                    for (Object info : (List<Object>) result) {
                        if (!hiddenSet.contains(resolvedPackage(info))) kept.add(info);
                    }
                    param.setResult(kept);
                } else if (result != null && hiddenSet.contains(resolvedPackage(result))) {
                    param.setResult(null);
                }
            }
        };
        for (String m : new String[]{"queryIntentActivities", "queryIntentActivityOptions",
                "queryIntentServices", "queryBroadcastReceivers", "queryContentProviders",
                "resolveActivity", "resolveService", "resolveContentProvider"}) {
            hookAll(pm, m, filterResolve);
        }

        // uid -> packages (shared uid lists)
        hookAll(pm, "getPackagesForUid", new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                Object r = param.getResult();
                if (!(r instanceof String[])) return;
                List<String> kept = new ArrayList<>();
                for (String name : (String[]) r) if (!hiddenSet.contains(name)) kept.add(name);
                param.setResult(kept.isEmpty() ? null : kept.toArray(new String[0]));
            }
        });

        // Enumeration
        XC_MethodHook filterPackages = new XC_MethodHook() {
            @Override
            @SuppressWarnings("unchecked")
            protected void afterHookedMethod(MethodHookParam param) {
                Object r = param.getResult();
                if (!(r instanceof List)) return;
                List<Object> kept = new ArrayList<>();
                for (Object o : (List<Object>) r) {
                    String name = o instanceof PackageInfo ? ((PackageInfo) o).packageName
                            : o instanceof ApplicationInfo ? ((ApplicationInfo) o).packageName : null;
                    if (!hiddenSet.contains(name)) kept.add(o);
                }
                param.setResult(kept);
            }
        };
        for (String m : new String[]{"getInstalledPackages", "getInstalledPackagesAsUser",
                "getInstalledApplications", "getInstalledApplicationsAsUser"}) {
            hookAll(pm, m, filterPackages);
        }
    }

    /** First argument as a package name (String or VersionedPackage), or null. */
    private static String packageOf(Object[] args) {
        if (args == null || args.length == 0) return null;
        Object a = args[0];
        if (a instanceof String) return (String) a;
        if (a instanceof VersionedPackage) return ((VersionedPackage) a).getPackageName();
        return null;
    }

    /** The package behind a ResolveInfo / ProviderInfo / ComponentInfo, or null. */
    private static String resolvedPackage(Object info) {
        if (info instanceof ResolveInfo) {
            ResolveInfo r = (ResolveInfo) info;
            if (r.activityInfo != null) return r.activityInfo.packageName;
            if (r.serviceInfo != null) return r.serviceInfo.packageName;
            if (r.providerInfo != null) return r.providerInfo.packageName;
        } else if (info instanceof ProviderInfo) {
            return ((ProviderInfo) info).packageName;
        } else if (info instanceof ComponentInfo) {
            return ((ComponentInfo) info).packageName;
        }
        return null;
    }

    private static void hookAll(Class<?> cls, String name, XC_MethodHook hook) {
        try {
            XposedBridge.hookAllMethods(cls, name, hook);
        } catch (Throwable t) {
            XposedBridge.log(TAG + cls.getName() + "." + name + ": " + t);
        }
    }
}
