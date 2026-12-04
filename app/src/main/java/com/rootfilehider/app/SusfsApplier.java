package com.rootfilehider.app;

import android.content.SharedPreferences;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** Sends the configured rules to the kernel via `ksu_susfs add_sus_path` (needs root + SuSFS). */
public final class SusfsApplier {
    private SusfsApplier() {}

    private static final String PREAMBLE =
            "echo RFH_ROOT_OK\n"
            + "SUSFS=/data/adb/ksu/bin/ksu_susfs\n"
            + "[ -x \"$SUSFS\" ] || SUSFS=ksu_susfs\n";

    public static final class Status {
        public boolean root;
        public boolean susfs;
        public String version = "";
    }

    public static final class Result {
        public boolean root;
        public boolean susfs;
        public int ok;
        public int skipped;

        public String summary() {
            if (!root) {
                return "Root access is not available.\n\nGrant root to Root File Hider in the "
                        + "KernelSU Next Superuser tab and try again. Java-level hiding (LSPosed) "
                        + "works without it.";
            }
            if (!susfs) {
                return "ksu_susfs was not found, so kernel-level hiding was skipped.\n\n"
                        + "Java-level hiding (LSPosed) is still active.";
            }
            String s = ok + " path(s) sent to SuSFS.";
            if (skipped > 0) s += "\n" + skipped + " skipped (usually already hidden).";
            return s + "\n\nRestart the target apps to refresh their hooks.";
        }
    }

    public static Status status() {
        Status st = new Status();
        String out = runSu(PREAMBLE
                + "if command -v \"$SUSFS\" >/dev/null 2>&1; then echo SUSFS_BIN; "
                + "\"$SUSFS\" show version 2>/dev/null; else echo NO_SUSFS; fi\n", 8000);
        if (out == null) return st;
        st.root = out.contains("RFH_ROOT_OK");
        st.susfs = out.contains("SUSFS_BIN");
        String[] lines = out.trim().split("\n");
        if (st.susfs && lines.length > 0) {
            String last = lines[lines.length - 1].trim();
            if (!last.equals("SUSFS_BIN") && !last.equals("RFH_ROOT_OK")) st.version = last;
        }
        return st;
    }

    public static Result apply(SharedPreferences prefs) {
        Result r = new Result();
        String out = runSu(buildScript(Config.load(prefs)), 30000);
        if (out == null) return r;
        r.root = out.contains("RFH_ROOT_OK");
        r.susfs = r.root && !out.contains("NO_SUSFS");
        for (String line : out.split("\n")) {
            if (line.startsWith("OK ")) r.ok++;
            else if (line.startsWith("ERR ")) r.skipped++;
        }
        return r;
    }

    static String buildScript(HideRules rules) {
        StringBuilder s = new StringBuilder(PREAMBLE);
        s.append("command -v \"$SUSFS\" >/dev/null 2>&1 || { echo NO_SUSFS; exit 0; }\n");
        s.append("add() { if \"$SUSFS\" add_sus_path \"$1\" >/dev/null 2>&1; "
                + "then echo \"OK $1\"; else echo \"ERR $1\"; fi; }\n");

        for (String p : rules.customPaths) {
            s.append("[ -e ").append(q(p)).append(" ] && add ").append(q(p)).append('\n');
        }

        if (rules.hideRecovery) {
            for (String d : HideRules.RECOVERY_SDCARD_DIRS) {
                s.append("[ -e ").append(q("/data/media/0/" + d)).append(" ] && add ")
                        .append(q("/sdcard/" + d)).append('\n');
            }
            for (String p : HideRules.RECOVERY_ABS_PATHS) {
                s.append("[ -e ").append(q(p)).append(" ] && add ").append(q(p)).append('\n');
            }
        }

        if (rules.hideSdcard) {
            Set<String> keep = new LinkedHashSet<>();
            for (String n : HideRules.STANDARD_SDCARD) keep.add(n.toLowerCase(Locale.ROOT));
            keep.addAll(rules.allowedFolders);
            if (rules.hideRecovery) {
                for (String n : HideRules.RECOVERY_SDCARD_DIRS) keep.add(n.toLowerCase(Locale.ROOT)); // done above
            }
            s.append("ls -1A /data/media/0 2>/dev/null | while IFS= read -r f; do\n")
                    .append("  l=$(printf '%s' \"$f\" | tr 'A-Z' 'a-z')\n")
                    .append("  case \"$l\" in ").append(patterns(keep)).append(") ;; *) add \"/sdcard/$f\" ;; esac\n")
                    .append("done\n");
        }

        if (rules.hideAndroid) {
            Set<String> keep = new LinkedHashSet<>();
            for (String n : HideRules.STANDARD_ANDROID) keep.add(n);
            s.append("ls -1A /data/media/0/Android 2>/dev/null | while IFS= read -r f; do\n")
                    .append("  case \"$f\" in ").append(patterns(keep)).append(") ;; *) add \"/sdcard/Android/$f\" ;; esac\n")
                    .append("done\n");
        }

        if (rules.hideLocalTmp) {
            s.append("[ -e /data/local/tmp ] && add /data/local/tmp\n");
        }

        if (rules.hidePty) {
            s.append("ls -1 /dev/pts 2>/dev/null | while IFS= read -r n; do\n")
                    .append("  case \"$n\" in ''|*[!0-9]*) ;; *) add \"/dev/pts/$n\" ;; esac\n")
                    .append("done\n");
        }
        return s.toString();
    }

    private static String patterns(Set<String> names) {
        StringBuilder b = new StringBuilder();
        for (String n : names) {
            if (b.length() > 0) b.append('|');
            b.append(q(n));
        }
        return b.toString();
    }

    /** Single-quote a string for sh. */
    private static String q(String s) {
        return "'" + s.replace("'", "'\\''") + "'";
    }

    /** Runs a script in a root shell. Returns combined output, or null if su could not be run / timed out. */
    private static String runSu(String script, long timeoutMs) {
        Process p = null;
        ExecutorService ex = Executors.newSingleThreadExecutor();
        try {
            p = new ProcessBuilder("su").redirectErrorStream(true).start();
            final Process proc = p;
            OutputStream os = proc.getOutputStream();
            os.write((script + "\nexit\n").getBytes(StandardCharsets.UTF_8));
            os.flush();
            Future<String> f = ex.submit(() -> readAll(proc.getInputStream()));
            try {
                return f.get(timeoutMs, TimeUnit.MILLISECONDS);
            } catch (TimeoutException e) {
                proc.destroy();
                return null;
            }
        } catch (Exception e) {
            if (p != null) p.destroy();
            return null;
        } finally {
            ex.shutdownNow();
        }
    }

    private static String readAll(InputStream in) throws java.io.IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        byte[] b = new byte[4096];
        int n;
        while ((n = in.read(b)) != -1) buf.write(b, 0, n);
        return buf.toString("UTF-8");
    }
}
