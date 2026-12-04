package com.rootfilehider.app;

import android.content.SharedPreferences;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;

public class MainActivity extends AppCompatActivity {

    private static final String PREFS_NAME = "PathPrefs";
    private static final String KEY_PATHS = "saved_paths";

    private EditText editTextPath;
    private Button buttonAdd;
    private ListView listViewPaths;
    private ArrayList<String> pathList;
    private ArrayAdapter<String> adapter;
    private SharedPreferences preferences;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        editTextPath = findViewById(R.id.editTextPath);
        buttonAdd = findViewById(R.id.buttonAdd);
        listViewPaths = findViewById(R.id.listViewPaths);

        preferences = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);

        pathList = new ArrayList<>(loadPaths());
        adapter = new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, pathList);
        listViewPaths.setAdapter(adapter);

        buttonAdd.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String path = editTextPath.getText().toString().trim();
                if (!TextUtils.isEmpty(path)) {
                    if (!pathList.contains(path)) {
                        pathList.add(path);
                        adapter.notifyDataSetChanged();
                        savePaths();
                        editTextPath.setText("");
                    } else {
                        Toast.makeText(MainActivity.this, "Path already exists", Toast.LENGTH_SHORT).show();
                    }
                }
            }
        });

        listViewPaths.setOnItemClickListener((parent, view, position, id) -> {
            pathList.remove(position);
            adapter.notifyDataSetChanged();
            savePaths();
            Toast.makeText(MainActivity.this, "Path removed", Toast.LENGTH_SHORT).show();
        });
    }

    private Set<String> loadPaths() {
        return preferences.getStringSet(KEY_PATHS, new HashSet<>());
    }

    private void savePaths() {
        SharedPreferences.Editor editor = preferences.edit();
        editor.putStringSet(KEY_PATHS, new HashSet<>(pathList));
        editor.apply();
    }
}
