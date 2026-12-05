package com.rootfilehider.app;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Pure-Java rule engine: decides whether an absolute path must be hidden.
 * No Android / Xposed dependencies, so it is cheap to call from hooks and easy to unit test.
 */
public final class HideRules {

    /** Standard top-level folders of internal storage (shown in the UI as well). */
    public static final String[] STANDARD_SDCARD = {
            "Alarms", "Android", "Audiobooks", "DCIM", "Documents", "Download", "Movies", "Music",
            "Notifications", "Pictures", "Podcasts", "Recordings", "Ringtones", "MIUI"
    };
    public static final String[] STANDARD_ANDROID = {"data", "media", "obb"};
    public static final String[] RECOVERY_SDCARD_DIRS = {"TWRP", "Fox", "OrangeFox"};
    public static final String[] RECOVERY_ABS_PATHS = {"/twres", "/sbin/twrp", "/system/bin/twrp"};

    private static final String[] FIXED_ROOTS = {
            "/sdcard", "/storage/self/primary", "/mnt/sdcard", "/mnt/user/0/primary",
            "/mnt/runtime/default/emulated/0", "/mnt/runtime/read/emulated/0", "/mnt/runtime/write/emulated/0"
    };
    /** Roots followed by a numeric user id. */
    private static final String[] USER_ROOTS = {"/storage/emulated/", "/data/media/"};

    private static final Set<String> STANDARD_SDCARD_LC = lower(STANDARD_SDCARD);
    private static final Set<String> STANDARD_ANDROID_LC = lower(STANDARD_ANDROID);
    private static final Set<String> RECOVERY_DIRS_LC = lower(RECOVERY_SDCARD_DIRS);

    public final boolean hideRecovery;
    public final boolean hideSdcard;
    public final boolean hideAndroid;
    public final boolean hideLocalTmp;
    public final boolean hidePty;
    /** Normalized custom paths (no trailing slash). */
    public final Set<String> customPaths;
    /** Lower-cased top-level /sdcard folder names that stay visible. */
    public final Set<String> allowedFolders;

    /** Package names the user hides. Their data / obb / media / apk folders are hidden as well. */
    public final Set<String> hiddenApps;

    private final String[] customPrefixes;

    public HideRules(boolean hideRecovery, boolean hideSdcard, boolean hideAndroid,
                     boolean hideLocalTmp, boolean hidePty,
                     Set<String> customPaths, Set<String> allowedFolders) {
        this(hideRecovery, hideSdcard, hideAndroid, hideLocalTmp, hidePty,
                customPaths, allowedFolders, null);
    }

    public HideRules(boolean hideRecovery, boolean hideSdcard, boolean hideAndroid,
                     boolean hideLocalTmp, boolean hidePty,
                     Set<String> customPaths, Set<String> allowedFolders,
                     Set<String> hiddenApps) {
        this.hideRecovery = hideRecovery;
        this.hideSdcard = hideSdcard;
        this.hideAndroid = hideAndroid;
        this.hideLocalTmp = hideLocalTmp;
        this.hidePty = hidePty;

        Set<String> custom = new HashSet<>();
        if (customPaths != null) {
            for (String p : customPaths) {
                if (p == null || !p.startsWith("/")) continue;
                String n = normalize(p);
                if (!n.equals("/")) custom.add(n);
            }
        }
        this.customPaths = Collections.unmodifiableSet(custom);
        this.customPrefixes = new String[custom.size()];
        int i = 0;
        for (String c : custom) customPrefixes[i++] = c + "/";

        Set<String> allowed = new HashSet<>();
        if (allowedFolders != null) {
            for (String a : allowedFolders) if (a != null && !a.isEmpty()) allowed.add(a.toLowerCase(Locale.ROOT));
        }
        this.allowedFolders = Collections.unmodifiableSet(allowed);

        Set<String> apps = new HashSet<>();
        if (hiddenApps != null) {
            for (String a : hiddenApps) if (a != null && !a.trim().isEmpty()) apps.add(a.trim());
        }
        this.hiddenApps = Collections.unmodifiableSet(apps);
    }

    public boolean isEmpty() {
        return customPaths.isEmpty() && hiddenApps.isEmpty() && !hideRecovery && !hideSdcard
                && !hideAndroid && !hideLocalTmp && !hidePty;
    }

    public boolean isHiddenChild(String parent, String name) {
        return isHidden("/".equals(parent) ? "/" + name : parent + "/" + name);
    }

    public boolean isHidden(String path) {
        if (path == null || path.length() < 2 || path.charAt(0) != '/') return false;
        final String p = normalize(path);

        // 1. user-defined paths
        for (int i = 0; i < customPrefixes.length; i++) {
            if (p.startsWith(customPrefixes[i])) return true;
        }
        if (customPaths.contains(p)) return true;

        // 2. custom recovery leftovers (absolute locations)
        if (hideRecovery) {
            for (String r : RECOVERY_ABS_PATHS) if (isSameOrChild(p, r)) return true;
        }

        // 3. /data/local/tmp
        if (hideLocalTmp && isSameOrChild(p, "/data/local/tmp")) return true;

        // 4. suspicious PTYs (/dev/pts/<n>)
        if (hidePty && p.startsWith("/dev/pts/")) {
            int end = p.indexOf('/', 9);
            if (isDigits(end < 0 ? p.substring(9) : p.substring(9, end))) return true;
        }

        // 5. data / apk / obb / media folders of hidden apps
        if (!hiddenApps.isEmpty() && isHiddenAppPath(p)) return true;

        // 6. internal-storage rules
        if (hideRecovery || hideSdcard || hideAndroid) {
            String rel = sdcardRelative(p);
            if (rel != null && !rel.isEmpty()) {
                int slash = rel.indexOf('/');
                String top = (slash < 0 ? rel : rel.substring(0, slash)).toLowerCase(Locale.ROOT);

                if (hideRecovery && RECOVERY_DIRS_LC.contains(top)) return true;

                if (hideSdcard && !STANDARD_SDCARD_LC.contains(top) && !allowedFolders.contains(top)) return true;

                if (hideAndroid && slash >= 0 && top.equals("android")) {
                    String rest = rel.substring(slash + 1);
                    int s2 = rest.indexOf('/');
                    String sub = (s2 < 0 ? rest : rest.substring(0, s2)).toLowerCase(Locale.ROOT);
                    if (!sub.isEmpty() && !STANDARD_ANDROID_LC.contains(sub)) return true;
                }
            }
        }
        return false;
    }

    /**
     * Folders that give away an installed package: /data/data/<pkg>, /data/user[_de]/<n>/<pkg>,
     * /data/app/.../<pkg>-<hash>, and Android/{data,obb,media}/<pkg> on internal storage.
     */
    private boolean isHiddenAppPath(String p) {
        if (p.startsWith("/data/")) {
            String r = p.substring(6);
            if (r.startsWith("data/")) {
                return hiddenApps.contains(segment(r, 5));
            }
            if (r.startsWith("user/") || r.startsWith("user_de/")) {
                int s = r.indexOf('/') + 1;
                int e = r.indexOf('/', s);
                return e > 0 && isDigits(r.substring(s, e)) && hiddenApps.contains(segment(r, e + 1));
            }
            if (r.startsWith("app/")) {
                // /data/app/<pkg>-<n> (old) or /data/app/~~<rnd>/<pkg>-<rnd> (Android 11+)
                int from = 4;
                for (int depth = 0; depth < 2 && from < r.length(); depth++) {
                    String seg = segment(r, from);
                    int dash = seg.indexOf('-');
                    if (hiddenApps.contains(dash > 0 ? seg.substring(0, dash) : seg)) return true;
                    from += seg.length() + 1;
                }
            }
            return false;
        }
        String rel = sdcardRelative(p);
        if (rel == null) return false;
        int a = rel.indexOf('/');
        if (a < 0 || !rel.substring(0, a).equalsIgnoreCase("Android")) return false;
        int b = rel.indexOf('/', a + 1);
        if (b < 0) return false;
        String kind = rel.substring(a + 1, b).toLowerCase(Locale.ROOT);
        if (!STANDARD_ANDROID_LC.contains(kind)) return false;
        return hiddenApps.contains(segment(rel, b + 1));
    }

    /** The path segment of s that starts at index from (up to the next '/' or the end). */
    private static String segment(String s, int from) {
        if (from >= s.length()) return "";
        int e = s.indexOf('/', from);
        return e < 0 ? s.substring(from) : s.substring(from, e);
    }

    /** Returns the part after the internal-storage root ("" for the root itself), or null. */
    private static String sdcardRelative(String p) {
        for (String root : FIXED_ROOTS) {
            int n = root.length();
            if (p.startsWith(root)) {
                if (p.length() == n) return "";
                if (p.charAt(n) == '/') return p.substring(n + 1);
            }
        }
        for (String root : USER_ROOTS) {
            if (!p.startsWith(root)) continue;
            int start = root.length();
            int j = p.indexOf('/', start);
            String id = j < 0 ? p.substring(start) : p.substring(start, j);
            if (!isDigits(id)) continue;
            return j < 0 ? "" : p.substring(j + 1);
        }
        return null;
    }

    private static boolean isSameOrChild(String p, String base) {
        return p.startsWith(base) && (p.length() == base.length() || p.charAt(base.length()) == '/');
    }

    private static boolean isDigits(String s) {
        if (s.isEmpty()) return false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < '0' || c > '9') return false;
        }
        return true;
    }

    private static Set<String> lower(String[] in) {
        Set<String> out = new HashSet<>();
        for (String s : in) out.add(s.toLowerCase(Locale.ROOT));
        return Collections.unmodifiableSet(out);
    }

    /** Collapses "//", "/./", "/../" and trailing slashes. */
    public static String normalize(String path) {
        if (path.indexOf("/.") < 0 && path.indexOf("//") < 0
                && !(path.length() > 1 && path.endsWith("/"))) {
            return path;
        }
        ArrayDeque<String> stack = new ArrayDeque<>();
        for (String part : path.split("/")) {
            if (part.isEmpty() || part.equals(".")) continue;
            if (part.equals("..")) {
                if (!stack.isEmpty()) stack.removeLast();
            } else {
                stack.addLast(part);
            }
        }
        if (stack.isEmpty()) return "/";
        StringBuilder sb = new StringBuilder();
        for (String s : stack) sb.append('/').append(s);
        return sb.toString();
    }

    public static String joinStandardSdcard() {
        return String.join(", ", Arrays.asList(STANDARD_SDCARD));
    }
}
