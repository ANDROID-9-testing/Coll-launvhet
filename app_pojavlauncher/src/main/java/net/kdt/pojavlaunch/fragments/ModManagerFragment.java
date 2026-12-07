package net.kdt.pojavlaunch.fragments;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.ImageButton;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import net.kdt.pojavlaunch.R;
import net.kdt.pojavlaunch.Tools;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Lists the mod jars installed in an instance's "mods" folder so they can be
 * enabled/disabled (via the ".jar.disabled" convention understood by
 * Fabric/Forge/Quilt/NeoForge) or deleted. Opened from the profile editor.
 */
public class ModManagerFragment extends Fragment {
    public static final String TAG = "ModManagerFragment";
    public static final String ARG_GAME_DIR = "game_dir";
    private static final String DISABLED_SUFFIX = ".disabled";

    private File mModsDir;
    private final List<File> mModFiles = new ArrayList<>();
    private ModFileAdapter mAdapter;
    private TextView mEmptyText;

    public ModManagerFragment() {
        super(R.layout.fragment_mod_manager);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        String gameDirPath = getArguments() != null ? getArguments().getString(ARG_GAME_DIR) : null;
        File gameDir = gameDirPath != null ? new File(gameDirPath) : new File(Tools.DIR_GAME_NEW);
        mModsDir = new File(gameDir, "mods");

        TextView pathText = view.findViewById(R.id.mod_manager_path);
        pathText.setText(mModsDir.getAbsolutePath());
        mEmptyText = view.findViewById(R.id.mod_manager_empty);

        RecyclerView recyclerView = view.findViewById(R.id.mod_manager_list);
        recyclerView.setLayoutManager(new LinearLayoutManager(getContext()));
        mAdapter = new ModFileAdapter();
        recyclerView.setAdapter(mAdapter);
        reload();
    }

    private void reload() {
        mModFiles.clear();
        File[] files = mModsDir.listFiles((dir, name) -> {
            String lower = name.toLowerCase(Locale.ROOT);
            return lower.endsWith(".jar") || lower.endsWith(".jar" + DISABLED_SUFFIX);
        });
        if(files != null) {
            Arrays.sort(files, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
            mModFiles.addAll(Arrays.asList(files));
        }
        mEmptyText.setVisibility(mModFiles.isEmpty() ? View.VISIBLE : View.GONE);
        if(mAdapter != null) mAdapter.notifyDataSetChanged();
    }

    private static boolean isEnabled(File file) {
        return file.getName().toLowerCase(Locale.ROOT).endsWith(".jar");
    }

    private void setModEnabled(File file, boolean enabled) {
        String name = file.getName();
        String lower = name.toLowerCase(Locale.ROOT);
        File target;
        if(enabled) {
            if(!lower.endsWith(".jar" + DISABLED_SUFFIX)) return;
            target = new File(file.getParent(), name.substring(0, name.length() - DISABLED_SUFFIX.length()));
        } else {
            if(!lower.endsWith(".jar")) return;
            target = new File(file.getParent(), name + DISABLED_SUFFIX);
        }
        if(target.exists()) {
            reload();
            return;
        }
        if(file.renameTo(target)) {
            reload();
        } else {
            Tools.showErrorRemote(new IOException("Failed to rename " + name));
            reload();
        }
    }

    private void confirmDelete(File file) {
        new AlertDialog.Builder(requireContext())
                .setTitle(file.getName())
                .setMessage(R.string.mod_manager_delete_confirm)
                .setPositiveButton(R.string.global_delete, (dialog, which) -> {
                    if(file.delete()) reload();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private static String formatSize(long bytes) {
        if(bytes < 1024) return bytes + " B";
        if(bytes < 1024 * 1024) return String.format(Locale.US, "%.1f KB", bytes / 1024.0);
        return String.format(Locale.US, "%.1f MB", bytes / 1048576.0);
    }

    private static class ViewHolder extends RecyclerView.ViewHolder {
        final CheckBox enabledCheckbox;
        final TextView nameText;
        final TextView sizeText;
        final ImageButton deleteButton;

        ViewHolder(View itemView) {
            super(itemView);
            enabledCheckbox = itemView.findViewById(R.id.mod_manager_enabled);
            nameText = itemView.findViewById(R.id.mod_manager_name);
            sizeText = itemView.findViewById(R.id.mod_manager_size);
            deleteButton = itemView.findViewById(R.id.mod_manager_delete);
        }
    }

    private class ModFileAdapter extends RecyclerView.Adapter<ViewHolder> {
        @NonNull
        @Override
        public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_mod_manager, parent, false);
            return new ViewHolder(view);
        }

        @Override
        public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
            File file = mModFiles.get(position);
            holder.nameText.setText(file.getName());
            holder.sizeText.setText(formatSize(file.length()));
            holder.enabledCheckbox.setOnCheckedChangeListener(null);
            holder.enabledCheckbox.setChecked(isEnabled(file));
            holder.enabledCheckbox.setOnCheckedChangeListener((button, checked) -> setModEnabled(file, checked));
            holder.deleteButton.setOnClickListener(v -> confirmDelete(file));
        }

        @Override
        public int getItemCount() {
            return mModFiles.size();
        }
    }
}
