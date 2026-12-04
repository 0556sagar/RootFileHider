package com.rootfilehider.app;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import java.io.DataOutputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;

public class MainActivity extends AppCompatActivity {

    private static final String PREFS_NAME = "hidden_files_prefs";
    private static final String KEY_PATHS = "hidden_paths";

    private SharedPreferences prefs;
    private ArrayList<String> pathList;
    private ArrayAdapter<String> adapter;

    @SuppressLint("WorldReadableFiles")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        try {
            // LSPosed XSharedPreferences ke liye world-readable mode
            prefs = getSharedPreferences(PREFS_NAME, Context.MODE_WORLD_READABLE);
        } catch (SecurityException e) {
            // Agar LSPosed module abhi enable nahi hai
            prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            Toast.makeText(this, "Enable module in LSPosed first!", Toast.LENGTH_LONG).show();
        }

        EditText pathInput = findViewById(R.id.pathInput);
        Button addBtn = findViewById(R.id.addBtn);
        ListView listView = findViewById(R.id.hiddenListView);

        Set<String> savedSet = prefs.getStringSet(KEY_PATHS, new HashSet<>());
        pathList = new ArrayList<>(savedSet);

        adapter = new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, pathList);
        listView.setAdapter(adapter);

        // Naya file/folder path hide list me add karna
        addBtn.setOnClickListener(v -> {
            String rawPath = pathInput.getText().toString().trim();
            if (rawPath.isEmpty() || !rawPath.startsWith("/")) {
                Toast.makeText(this, "Valid root path dalein (e.g. /data/local/tmp/file)", Toast.LENGTH_SHORT).show();
                return;
            }
            // Trailing slash hatana (agar sirf "/" nahi hai)
            if (rawPath.length() > 1 && rawPath.endsWith("/")) {
                rawPath = rawPath.substring(0, rawPath.length() - 1);
            }

            if (!pathList.contains(rawPath)) {
                pathList.add(rawPath);
                savePaths();
                applySusfsPath(rawPath); // Kernel level hiding (agar SuSFS hai)
                adapter.notifyDataSetChanged();
                pathInput.setText("");
                Toast.makeText(this, "Hidden: " + rawPath, Toast.LENGTH_SHORT).show();
            } else {
                Toast.makeText(this, "Already in hide list", Toast.LENGTH_SHORT).show();
            }
        });

        // List item par tap karke unhide (remove) karna
        listView.setOnItemClickListener((parent, view, position, id) -> {
            String removed = pathList.remove(position);
            savePaths();
            adapter.notifyDataSetChanged();
            Toast.makeText(this, "Unhidden: " + removed + " (Reboot if SuSFS was used)", Toast.LENGTH_SHORT).show();
        });
    }

    private void savePaths() {
        prefs.edit().putStringSet(KEY_PATHS, new HashSet<>(pathList)).apply();
    }

    // KernelSU + SuSFS support: Kernel level par bhi path hide karne ke liye
    private void applySusfsPath(String path) {
        new Thread(() -> {
            try {
                Process p = Runtime.getRuntime().exec("su");
                DataOutputStream os = new DataOutputStream(p.getOutputStream());
                os.writeBytes("ksu_susfs add_sus_path \"" + path + "\"\n");
                os.writeBytes("exit\n");
                os.flush();
                p.waitFor();
            } catch (Exception ignored) {
                // Non-SuSFS devices par LSPosed hook fallback kaam karega
            }
        }).start();
    }
}
