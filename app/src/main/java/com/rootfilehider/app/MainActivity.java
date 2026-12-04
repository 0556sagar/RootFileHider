package com.rootfilehider.app;

import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.snackbar.Snackbar;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;

public class MainActivity extends AppCompatActivity {

    /** FileHideHook replaces this with `true` when the module is enabled in LSPosed. */
    public static boolean isModuleActive() {
        return System.currentTimeMillis() < 0; // never true unless hooked; avoids constant inlining
    }

    private static final class Toggle {
        final String key, title, summary;
        final boolean def;

        Toggle(String key, String title, String summary, boolean def) {
            this.key = key;
            this.title = title;
            this.summary = summary;
            this.def = def;
        }
    }

    private SharedPreferences prefs;
    private View root;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        setContentView(R.layout.activity_main);

        root = findViewById(R.id.root);
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return WindowInsetsCompat.CONSUMED;
        });

        prefs = Config.open(this);

        buildToggles();
        new PathSection(findViewById(R.id.customCard), Config.KEY_PATHS,
                "Custom paths",
                "Any file or folder. The path and everything below it is hidden.",
                "Path (e.g. /data/adb/magisk)", true);
        new PathSection(findViewById(R.id.allowedCard), Config.KEY_ALLOWED,
                "Allowed /sdcard folders",
                "Top-level folders that stay visible when \"Hide Non-standard /sdcard Paths\" is on.",
                "Folder name (e.g. MyAppFolder)", false);

        final ExtendedFloatingActionButton fab = findViewById(R.id.applyFab);
        fab.setOnClickListener(v -> applyToKernel(fab));
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshStatus();
    }

    // ---------------------------------------------------------------- status

    private void refreshStatus() {
        final MaterialCardView card = findViewById(R.id.statusCard);
        final TextView title = findViewById(R.id.statusTitle);
        final TextView module = findViewById(R.id.statusModule);
        final TextView rootLine = findViewById(R.id.statusRoot);

        boolean active = isModuleActive();
        int bg = MaterialColors.getColor(card, active
                ? com.google.android.material.R.attr.colorPrimaryContainer
                : com.google.android.material.R.attr.colorErrorContainer);
        int fg = MaterialColors.getColor(card, active
                ? com.google.android.material.R.attr.colorOnPrimaryContainer
                : com.google.android.material.R.attr.colorOnErrorContainer);
        card.setCardBackgroundColor(bg);
        for (TextView t : new TextView[]{title, module, rootLine}) t.setTextColor(fg);

        title.setText(active ? "Module active" : "Module not active");
        module.setText(active
                ? "LSPosed hooks are enabled. Select the apps to protect in the module scope."
                : "Enable Root File Hider in LSPosed and select the apps to protect, then reopen this screen.");
        rootLine.setText("Root / SuSFS: checking…");

        new Thread(() -> {
            final SusfsApplier.Status st = SusfsApplier.status();
            runOnUiThread(() -> {
                if (isFinishing()) return;
                String s;
                if (!st.root) s = "Root / SuSFS: root not granted (needed for kernel-level hiding)";
                else if (!st.susfs) s = "Root / SuSFS: root OK, ksu_susfs not found";
                else s = "Root / SuSFS: ready" + (st.version.isEmpty() ? "" : " (" + st.version + ")");
                rootLine.setText(s);
            });
        }).start();
    }

    // ---------------------------------------------------------------- toggles

    private void buildToggles() {
        Toggle[] toggles = {
                new Toggle(Config.KEY_RECOVERY, "Hide Custom Recovery",
                        "TWRP, OrangeFox", Config.DEF_RECOVERY),
                new Toggle(Config.KEY_SDCARD, "Hide Non-standard /sdcard Paths",
                        "Standard paths: " + HideRules.joinStandardSdcard()
                                + ". Use \"Allowed /sdcard folders\" below for exceptions.", Config.DEF_SDCARD),
                new Toggle(Config.KEY_ANDROID, "Hide Non-standard /sdcard/Android Paths",
                        "Standard paths: data, media, obb", Config.DEF_ANDROID),
                new Toggle(Config.KEY_LOCAL_TMP, "Hide /data/local/tmp Paths",
                        null, Config.DEF_LOCAL_TMP),
                new Toggle(Config.KEY_PTY, "Hide Suspicious PTYs",
                        "Entries in /dev/pts", Config.DEF_PTY),
                new Toggle(Config.KEY_BOOT, "Apply on boot",
                        "Re-send kernel (SuSFS) rules after every reboot", Config.DEF_BOOT),
        };

        LinearLayout box = findViewById(R.id.togglesContainer);
        LayoutInflater inflater = getLayoutInflater();
        for (final Toggle t : toggles) {
            View row = inflater.inflate(R.layout.item_toggle, box, false);
            ((TextView) row.findViewById(R.id.toggleTitle)).setText(t.title);
            TextView sum = row.findViewById(R.id.toggleSummary);
            if (t.summary == null) sum.setVisibility(View.GONE);
            else sum.setText(t.summary);

            final MaterialSwitch sw = row.findViewById(R.id.toggleSwitch);
            sw.setChecked(prefs.getBoolean(t.key, t.def));
            sw.setOnCheckedChangeListener((b, checked) ->
                    prefs.edit().putBoolean(t.key, checked).apply());
            row.setOnClickListener(v -> sw.toggle());
            box.addView(row);
        }
    }

    // ---------------------------------------------------------------- apply

    private void applyToKernel(final ExtendedFloatingActionButton fab) {
        fab.setEnabled(false);
        fab.setText("Applying…");
        new Thread(() -> {
            final SusfsApplier.Result r = SusfsApplier.apply(prefs);
            runOnUiThread(() -> {
                fab.setEnabled(true);
                fab.setText("Apply to kernel (SuSFS)");
                if (isFinishing()) return;
                new MaterialAlertDialogBuilder(this)
                        .setTitle("Apply to kernel")
                        .setMessage(r.summary())
                        .setPositiveButton("OK", null)
                        .show();
            });
        }).start();
    }

    // ---------------------------------------------------------------- list cards

    /** One card with an input field, an Add button and a removable list of entries. */
    private final class PathSection {
        private final String key;
        private final boolean absolute;
        private final LinearLayout rows;
        private final TextView empty;
        private final TextInputLayout inputLayout;
        private final TextInputEditText input;
        private final ArrayList<String> items;

        PathSection(View card, String key, String title, String hint, String inputHint, boolean absolute) {
            this.key = key;
            this.absolute = absolute;
            ((TextView) card.findViewById(R.id.sectionTitle)).setText(title);
            ((TextView) card.findViewById(R.id.sectionHint)).setText(hint);
            rows = card.findViewById(R.id.rows);
            empty = card.findViewById(R.id.emptyText);
            inputLayout = card.findViewById(R.id.inputLayout);
            input = card.findViewById(R.id.input);
            inputLayout.setHint(inputHint);

            items = new ArrayList<>(prefs.getStringSet(key, new HashSet<>()));
            Collections.sort(items);

            MaterialButton add = card.findViewById(R.id.addBtn);
            add.setOnClickListener(v -> submit());
            input.setOnEditorActionListener((tv, actionId, ev) -> {
                if (actionId == EditorInfo.IME_ACTION_DONE) {
                    submit();
                    return true;
                }
                return false;
            });
            render();
        }

        private String clean(String raw) {
            String s = raw.trim();
            if (s.isEmpty()) return null;
            if (absolute) {
                if (!s.startsWith("/")) return null;
                s = HideRules.normalize(s);
                return s.equals("/") ? null : s;
            }
            return s.contains("/") ? null : s;
        }

        private void submit() {
            String v = clean(input.getText() == null ? "" : input.getText().toString());
            if (v == null) {
                inputLayout.setError(absolute ? "Enter an absolute path starting with /"
                        : "Enter a single folder name (no /)");
                return;
            }
            if (items.contains(v)) {
                inputLayout.setError("Already in the list");
                return;
            }
            inputLayout.setError(null);
            items.add(v);
            Collections.sort(items);
            save();
            render();
            input.setText("");
        }

        private void remove(final String item) {
            items.remove(item);
            save();
            render();
            Snackbar.make(root, "Removed " + item, Snackbar.LENGTH_LONG)
                    .setAction("UNDO", v -> {
                        items.add(item);
                        Collections.sort(items);
                        save();
                        render();
                    }).show();
        }

        private void save() {
            prefs.edit().putStringSet(key, new HashSet<>(items)).apply();
        }

        private void render() {
            rows.removeAllViews();
            LayoutInflater inflater = getLayoutInflater();
            for (final String item : items) {
                View row = inflater.inflate(R.layout.item_path, rows, false);
                ((TextView) row.findViewById(R.id.pathText)).setText(item);
                ((ImageButton) row.findViewById(R.id.removeBtn)).setOnClickListener(v -> remove(item));
                rows.addView(row);
            }
            empty.setVisibility(items.isEmpty() ? View.VISIBLE : View.GONE);
        }
    }
}
