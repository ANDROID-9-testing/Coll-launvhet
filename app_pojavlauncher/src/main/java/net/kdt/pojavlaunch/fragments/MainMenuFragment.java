package net.kdt.pojavlaunch.fragments;

import static net.kdt.pojavlaunch.Tools.dialogOnUiThread;
import static net.kdt.pojavlaunch.Tools.hasMods;
import static net.kdt.pojavlaunch.Tools.hasNoOnlineProfileDialog;
import static net.kdt.pojavlaunch.Tools.openPath;
import static net.kdt.pojavlaunch.Tools.runOnUiThread;
import static net.kdt.pojavlaunch.Tools.shareLog;

import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.regex.Pattern;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;

import com.kdt.mcgui.mcVersionSpinner;

import net.kdt.pojavlaunch.BuildConfig;
import net.kdt.pojavlaunch.CustomControlsActivity;
import net.kdt.pojavlaunch.PojavApplication;
import net.kdt.pojavlaunch.R;
import net.kdt.pojavlaunch.Tools;
import net.kdt.pojavlaunch.extra.ExtraConstants;
import net.kdt.pojavlaunch.extra.ExtraCore;
import net.kdt.pojavlaunch.modloaders.LWJGL3ifyUtils;
import net.kdt.pojavlaunch.prefs.LauncherPreferences;
import net.kdt.pojavlaunch.progresskeeper.ProgressKeeper;
import net.kdt.pojavlaunch.value.launcherprofiles.LauncherProfiles;
import net.kdt.pojavlaunch.value.launcherprofiles.MinecraftProfile;

import java.io.File;
import java.util.List;

public class MainMenuFragment extends Fragment {
    public static final String TAG = "MainMenuFragment";

    private static final String UPDATE_CHECK_PREFS = "sunshine_updates";
    private static final String UPDATE_REPO_API = "https://api.github.com/repos/ANDROID-9-testing/Sunshine-Launcher/releases/latest";
    private static final long UPDATE_CHECK_INTERVAL_MS = 6 * 60 * 60 * 1000L;

    private mcVersionSpinner mVersionSpinner;
    private boolean mUpdateCheckStarted = false;

    public MainMenuFragment(){
        super(R.layout.fragment_launcher);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        Button mGithubButton = view.findViewById(R.id.github_button);
        Button mCustomControlButton = view.findViewById(R.id.custom_control_button);
        Button mInstallJarButton = view.findViewById(R.id.install_jar_button);
        Button mDownloadModsButton = view.findViewById(R.id.download_mods_button);
        Button mShareLogsButton = view.findViewById(R.id.share_logs_button);
        Button mOpenDirectoryButton = view.findViewById(R.id.open_files_button);

        ImageButton mEditProfileButton = view.findViewById(R.id.edit_profile_button);
        Button mPlayButton = view.findViewById(R.id.play_button);
        mVersionSpinner = view.findViewById(R.id.mc_version_spinner);

        mGithubButton.setOnClickListener(v -> Tools.openURL(requireActivity(), Tools.URL_GITHUB_REPO));
        mCustomControlButton.setOnClickListener(v -> startActivity(new Intent(requireContext(), CustomControlsActivity.class)));
        mInstallJarButton.setOnClickListener(v -> runInstallerWithConfirmation(false));
        mInstallJarButton.setOnLongClickListener(v -> {
            runInstallerWithConfirmation(true);
            return true;
        });
        mEditProfileButton.setOnClickListener(v -> mVersionSpinner.openProfileEditor(requireActivity()));
        // Null-guarded: layout variants (e.g. landscape) may not all contain
        // every button; a missing optional button must never crash the menu.
        if(mDownloadModsButton != null) mDownloadModsButton.setOnClickListener(v -> openModDownloader());

        mPlayButton.setOnClickListener(v -> {
            if (Tools.hasMods("sodium") && !(LauncherPreferences.DEFAULT_PREF.getBoolean("sodium_override", false))) {
                AlertDialog sodiumWarningDialog = new AlertDialog.Builder(requireContext())
                        .setTitle(R.string.sodium_warning_title)
                        .setMessage(R.string.sodium_warning_message)
                        .setNeutralButton(R.string.delete_sodium, (d,w)-> {
                            Tools.deleteSodiumMods();
                            ExtraCore.setValue(ExtraConstants.LAUNCH_GAME, true);
                        })
                        .create();
                sodiumWarningDialog.show();
            } else ExtraCore.setValue(ExtraConstants.LAUNCH_GAME, true);
        });

        mShareLogsButton.setOnClickListener((v) -> shareLog(requireContext()));

        mOpenDirectoryButton.setOnClickListener((v)-> {
            if (Tools.isDemoProfile(v.getContext())){ // Say a different message when on demo profile since they might see the hidden demo folder
                hasNoOnlineProfileDialog(getActivity(), getString(R.string.demo_unsupported), getString(R.string.change_account));
            } else openPath(v.getContext(), getCurrentProfileDirectory(), false);

        });


        mGithubButton.setOnLongClickListener((v)->{
            Tools.swapFragment(requireActivity(), GamepadMapperFragment.class, GamepadMapperFragment.TAG, null);
            return true;
        });
    }

    private void openModDownloader() {
        String currentProfile = LauncherPreferences.DEFAULT_PREF.getString(LauncherPreferences.PREF_KEY_CURRENT_PROFILE, null);
        LauncherProfiles.load();
        MinecraftProfile profileObject = (currentProfile != null && LauncherProfiles.mainProfileJson != null)
                ? LauncherProfiles.mainProfileJson.profiles.get(currentProfile) : null;
        if (profileObject == null) profileObject = LauncherProfiles.getCurrentProfile();

        String mcVersion = Tools.getMcVersionFromProfile(profileObject);
        String modloader = Tools.getModLoaderFromProfile(profileObject);
        String profileName = profileObject == null ? "" : profileObject.name;

        Bundle args = new Bundle();
        args.putBoolean(SearchModFragment.ARG_MODE_MOD, true);
        args.putString(SearchModFragment.ARG_MC_VERSION, mcVersion);
        args.putString(SearchModFragment.ARG_MODLOADER, modloader);
        args.putString(SearchModFragment.ARG_INSTANCE_NAME, profileName);
        Tools.swapFragment(requireActivity(), SearchModFragment.class, SearchModFragment.TAG, args);
    }

    private File getCurrentProfileDirectory() {
        String currentProfile = LauncherPreferences.DEFAULT_PREF.getString(LauncherPreferences.PREF_KEY_CURRENT_PROFILE, null);
        if(!Tools.isValidString(currentProfile)) return new File(Tools.DIR_GAME_NEW);
        LauncherProfiles.load();
        MinecraftProfile profileObject = LauncherProfiles.mainProfileJson.profiles.get(currentProfile);
        if(profileObject == null) return new File(Tools.DIR_GAME_NEW);
        return Tools.getGameDirPath(profileObject);
    }

    @Override
    public void onResume() {
        super.onResume();
        mVersionSpinner.reloadProfiles();
        checkForUpdate();
    }

    /** Best-effort check (at most every 6 hours) whether a newer GitHub release exists; popup once per new version. */
    private void checkForUpdate() {
        if(mUpdateCheckStarted) return;
        mUpdateCheckStarted = true;
        Context context = getContext();
        if(context == null) return;
        SharedPreferences prefs = context.getSharedPreferences(UPDATE_CHECK_PREFS, Context.MODE_PRIVATE);
        long lastCheck = prefs.getLong("last_check_ms", 0);
        if(System.currentTimeMillis() - lastCheck < UPDATE_CHECK_INTERVAL_MS) return;
        prefs.edit().putLong("last_check_ms", System.currentTimeMillis()).apply();
        PojavApplication.sExecutorService.execute(() -> {
            try {
                HttpURLConnection conn = (HttpURLConnection) new URL(UPDATE_REPO_API).openConnection();
                conn.setConnectTimeout(10000);
                conn.setReadTimeout(15000);
                conn.setRequestProperty("User-Agent", "SunshineLauncher-UpdateCheck");
                conn.setRequestProperty("Accept", "application/vnd.github+json");
                if(conn.getResponseCode() != 200) return;
                String body;
                try (InputStream in = conn.getInputStream()) {
                    body = Tools.read(in);
                }
                JSONObject json = new JSONObject(body);
                String tag = json.optString("tag_name", "");
                String htmlUrl = json.optString("html_url", "");
                java.util.regex.Matcher matcher = Pattern.compile("release-(\\d+)").matcher(tag);
                if(!matcher.find()) return;
                int remoteBuild = Integer.parseInt(matcher.group(1));
                if(remoteBuild <= BuildConfig.SUNSHINE_BUILD_NUMBER) return;
                if(tag.equals(prefs.getString("dismissed_update_tag", ""))) return;
                String releaseName = json.optString("name", tag);
                runOnUiThread(() -> {
                    if(!isAdded() || getActivity() == null) return;
                    new AlertDialog.Builder(requireContext())
                            .setTitle(R.string.update_available_title)
                            .setMessage(getString(R.string.update_available_message, releaseName))
                            .setPositiveButton(R.string.global_download, (dialog, which) -> {
                                prefs.edit().putString("dismissed_update_tag", tag).apply();
                                Tools.openURL(requireActivity(), htmlUrl);
                            })
                            .setNegativeButton(R.string.update_later, (dialog, which) ->
                                    prefs.edit().putString("dismissed_update_tag", tag).apply())
                            .setCancelable(true)
                            .show();
                });
            } catch (Exception ignored) {
                // Update check is best-effort; stay silent on network/parse failures.
            }
        });
    }

    private void runInstallerWithConfirmation(boolean isCustomArgs) {
        if (ProgressKeeper.getTaskCount() == 0)
            Tools.installMod(requireActivity(), isCustomArgs);
        else
            Toast.makeText(requireContext(), R.string.tasks_ongoing, Toast.LENGTH_LONG).show();
    }
}
