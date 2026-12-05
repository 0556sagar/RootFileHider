package com.rootfilehider.app;

import android.app.Activity;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.checkbox.MaterialCheckBox;
import com.google.android.material.chip.Chip;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.TextInputEditText;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Searchable multi-select dialog of installed apps. */
final class AppPicker {

    interface Callback {
        void onDone(Set<String> selected);
    }

    private static final class Item {
        final String pkg;
        final String label;
        final String labelLc;
        final boolean system;

        Item(String pkg, String label, boolean system) {
            this.pkg = pkg;
            this.label = label;
            this.labelLc = label.toLowerCase(Locale.ROOT);
            this.system = system;
        }
    }

    private AppPicker() {}

    static void show(final Activity activity, Set<String> current, final Callback callback) {
        final PackageManager pm = activity.getPackageManager();
        final Set<String> selected = new HashSet<>(current);
        final View view = LayoutInflater.from(activity).inflate(R.layout.dialog_app_picker, null);
        final RecyclerView list = view.findViewById(R.id.pickerList);
        final View progress = view.findViewById(R.id.pickerProgress);
        final TextView empty = view.findViewById(R.id.pickerEmpty);
        final TextInputEditText search = view.findViewById(R.id.pickerSearch);
        final Chip system = view.findViewById(R.id.pickerSystem);

        final Adapter adapter = new Adapter(pm, selected, empty);
        list.setLayoutManager(new LinearLayoutManager(activity));
        list.setAdapter(adapter);

        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) {
                adapter.filter(s.toString(), system.isChecked());
            }
        });
        system.setOnCheckedChangeListener((b, checked) -> {
            Editable q = search.getText();
            adapter.filter(q == null ? "" : q.toString(), checked);
        });

        final androidx.appcompat.app.AlertDialog dialog = new MaterialAlertDialogBuilder(activity)
                .setTitle("Select apps to hide")
                .setView(view)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Done", (d, w) -> callback.onDone(new HashSet<>(selected)))
                .create();
        dialog.setOnDismissListener(d -> adapter.shutdown());
        dialog.show();

        // Load the app list off the main thread.
        final Handler main = new Handler(Looper.getMainLooper());
        new Thread(() -> {
            final List<Item> items = new ArrayList<>();
            final Set<String> seen = new HashSet<>();
            try {
                for (ApplicationInfo ai : pm.getInstalledApplications(0)) {
                    if (ai.packageName.equals(activity.getPackageName())) continue;
                    boolean sys = (ai.flags & (ApplicationInfo.FLAG_SYSTEM
                            | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0;
                    items.add(new Item(ai.packageName, String.valueOf(pm.getApplicationLabel(ai)), sys));
                    seen.add(ai.packageName);
                }
            } catch (Throwable ignored) {
                // leave whatever was loaded
            }
            // Previously selected packages that are no longer visible stay in the list.
            for (String pkg : selected) {
                if (!seen.contains(pkg)) items.add(new Item(pkg, pkg, false));
            }
            Collections.sort(items, (a, b) -> {
                boolean sa = selected.contains(a.pkg), sb = selected.contains(b.pkg);
                if (sa != sb) return sa ? -1 : 1;
                return a.labelLc.compareTo(b.labelLc);
            });
            main.post(() -> {
                progress.setVisibility(View.GONE);
                Editable q = search.getText();
                adapter.setItems(items);
                adapter.filter(q == null ? "" : q.toString(), system.isChecked());
            });
        }, "app-picker-load").start();
    }

    private static final class Adapter extends RecyclerView.Adapter<Adapter.VH> {
        private final PackageManager pm;
        private final Set<String> selected;
        private final TextView empty;
        private final ExecutorService iconLoader = Executors.newSingleThreadExecutor();
        private final Handler main = new Handler(Looper.getMainLooper());
        private final android.util.LruCache<String, Drawable> icons = new android.util.LruCache<>(200);
        private List<Item> all = new ArrayList<>();
        private List<Item> shown = new ArrayList<>();

        Adapter(PackageManager pm, Set<String> selected, TextView empty) {
            this.pm = pm;
            this.selected = selected;
            this.empty = empty;
        }

        void shutdown() {
            iconLoader.shutdownNow();
        }

        void setItems(List<Item> items) {
            all = items;
        }

        void filter(String query, boolean showSystem) {
            String q = query.trim().toLowerCase(Locale.ROOT);
            List<Item> out = new ArrayList<>();
            for (Item it : all) {
                // system apps appear on demand, but anything already selected is always listed
                if (it.system && !showSystem && !selected.contains(it.pkg)) continue;
                if (q.isEmpty() || it.labelLc.contains(q) || it.pkg.toLowerCase(Locale.ROOT).contains(q)) {
                    out.add(it);
                }
            }
            shown = out;
            notifyDataSetChanged();
            empty.setVisibility(out.isEmpty() && !all.isEmpty() ? View.VISIBLE : View.GONE);
        }

        @NonNull
        @Override
        public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new VH(LayoutInflater.from(parent.getContext())
                    .inflate(R.layout.item_app_pick, parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull VH h, int position) {
            final Item item = shown.get(position);
            h.pkg = item.pkg;
            h.name.setText(item.label);
            h.pkgText.setText(item.pkg);
            h.check.setChecked(selected.contains(item.pkg));
            h.itemView.setOnClickListener(v -> {
                if (!selected.remove(item.pkg)) selected.add(item.pkg);
                h.check.setChecked(selected.contains(item.pkg));
            });

            Drawable cached = icons.get(item.pkg);
            if (cached != null) {
                h.icon.setImageDrawable(cached);
                return;
            }
            h.icon.setImageDrawable(null);
            try {
                iconLoader.execute(() -> {
                    Drawable d;
                    try {
                        d = pm.getApplicationIcon(item.pkg);
                    } catch (PackageManager.NameNotFoundException e) {
                        d = pm.getDefaultActivityIcon();
                    }
                    final Drawable icon = d;
                    icons.put(item.pkg, icon);
                    main.post(() -> {
                        if (item.pkg.equals(h.pkg)) h.icon.setImageDrawable(icon);
                    });
                });
            } catch (RuntimeException ignored) {
                // dialog already closed
            }
        }

        @Override
        public int getItemCount() {
            return shown.size();
        }

        static final class VH extends RecyclerView.ViewHolder {
            final ImageView icon;
            final TextView name, pkgText;
            final MaterialCheckBox check;
            String pkg;

            VH(@NonNull View v) {
                super(v);
                icon = v.findViewById(R.id.appIcon);
                name = v.findViewById(R.id.appName);
                pkgText = v.findViewById(R.id.appPkg);
                check = v.findViewById(R.id.appCheck);
            }
        }
    }
}
