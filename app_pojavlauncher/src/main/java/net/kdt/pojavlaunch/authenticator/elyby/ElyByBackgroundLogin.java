package net.kdt.pojavlaunch.authenticator.elyby;

import static net.kdt.pojavlaunch.PojavApplication.sExecutorService;

import android.util.Log;

import androidx.annotation.Nullable;

import com.kdt.mcgui.ProgressLayout;

import net.kdt.pojavlaunch.Tools;
import net.kdt.pojavlaunch.authenticator.listener.DoneListener;
import net.kdt.pojavlaunch.authenticator.listener.ErrorListener;
import net.kdt.pojavlaunch.authenticator.listener.ProgressListener;
import net.kdt.pojavlaunch.value.MinecraftAccount;

import org.json.JSONObject;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

public class ElyByBackgroundLogin {
    private static final String AUTH_URL = "https://authserver.ely.by/auth/authenticate";
    private static final String REFRESH_URL = "https://authserver.ely.by/auth/refresh";
    private static final String VALIDATE_URL = "https://authserver.ely.by/auth/validate";

    private final String mUsername;
    private final String mPassword;
    private final MinecraftAccount mAccountToRefresh;
    private final boolean mIsRefresh;

    public ElyByBackgroundLogin(String username, String password) {
        mIsRefresh = false;
        mUsername = username;
        mPassword = password;
        mAccountToRefresh = null;
    }

    public ElyByBackgroundLogin(MinecraftAccount accountToRefresh) {
        mIsRefresh = true;
        mUsername = null;
        mPassword = null;
        mAccountToRefresh = accountToRefresh;
    }

    public void performLogin(@Nullable final ProgressListener progressListener,
                             @Nullable final DoneListener doneListener,
                             @Nullable final ErrorListener errorListener) {
        sExecutorService.execute(() -> {
            try {
                notifyProgress(progressListener, 1);
                JSONObject response = mIsRefresh ? refresh() : authenticate();

                String accessToken = response.optString("accessToken", null);
                String clientToken = response.optString("clientToken", mIsRefresh && mAccountToRefresh != null ? mAccountToRefresh.clientToken : UUID.randomUUID().toString());
                JSONObject selectedProfile = response.optJSONObject("selectedProfile");
                if (selectedProfile == null) throw new IOException("No selected profile in Ely.by response");
                String mcName = selectedProfile.optString("name", null);
                String mcUuid = selectedProfile.optString("id", null);

                if (accessToken == null || mcName == null || mcUuid == null) {
                    throw new IOException("Incomplete Ely.by response");
                }

                notifyProgress(progressListener, 2);
                MinecraftAccount acc = MinecraftAccount.load(mcName);
                if (acc == null) acc = new MinecraftAccount();
                if (mIsRefresh && mAccountToRefresh != null) {
                    // keep existing account identity if names match differently
                    acc = mAccountToRefresh;
                }
                acc.accessToken = accessToken;
                acc.clientToken = clientToken;
                acc.username = mcName;
                acc.profileId = normalizeUuid(mcUuid);
                acc.isMicrosoft = false;
                acc.isElyBy = true;
                acc.msaRefreshToken = "0";
                acc.xuid = null;
                acc.expiresAt = System.currentTimeMillis() + 24L * 60L * 60L * 1000L;
                acc.updateSkinFace();
                acc.save();

                if (doneListener != null) {
                    MinecraftAccount finalAcc = acc;
                    Tools.runOnUiThread(() -> doneListener.onLoginDone(finalAcc));
                }
            } catch (Exception e) {
                Log.e("ElyByAuth", "Exception thrown during authentication", e);
                if (errorListener != null) Tools.runOnUiThread(() -> errorListener.onLoginError(e));
            }
            ProgressLayout.clearProgress(ProgressLayout.AUTHENTICATE_MICROSOFT);
        });
    }

    private JSONObject authenticate() throws Exception {
        JSONObject agent = new JSONObject();
        agent.put("name", "Minecraft");
        agent.put("version", 1);

        JSONObject req = new JSONObject();
        req.put("agent", agent);
        req.put("username", mUsername);
        req.put("password", mPassword);
        req.put("clientToken", UUID.randomUUID().toString());
        req.put("requestUser", false);
        return postJson(AUTH_URL, req);
    }

    private JSONObject refresh() throws Exception {
        if (mAccountToRefresh == null) throw new IOException("No Ely.by account to refresh");
        // If token is still valid, keep it.
        if (validate(mAccountToRefresh)) {
            JSONObject fake = new JSONObject();
            fake.put("accessToken", mAccountToRefresh.accessToken);
            fake.put("clientToken", mAccountToRefresh.clientToken);
            JSONObject profile = new JSONObject();
            profile.put("name", mAccountToRefresh.username);
            profile.put("id", mAccountToRefresh.profileId.replace("-", ""));
            fake.put("selectedProfile", profile);
            return fake;
        }

        JSONObject req = new JSONObject();
        req.put("accessToken", mAccountToRefresh.accessToken);
        req.put("clientToken", mAccountToRefresh.clientToken);
        req.put("requestUser", false);
        return postJson(REFRESH_URL, req);
    }

    private boolean validate(MinecraftAccount account) {
        try {
            JSONObject req = new JSONObject();
            req.put("accessToken", account.accessToken);
            req.put("clientToken", account.clientToken);
            URL url = new URL(VALIDATE_URL);
            HttpURLConnection conn = (HttpURLConnection) url.openConnection();
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(10000);
            conn.setDoOutput(true);
            try (OutputStream os = conn.getOutputStream()) {
                os.write(req.toString().getBytes(StandardCharsets.UTF_8));
            }
            int code = conn.getResponseCode();
            return code == 204 || code == 200;
        } catch (Exception e) {
            return false;
        }
    }

    private JSONObject postJson(String urlStr, JSONObject req) throws Exception {
        URL url = new URL(urlStr);
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
        conn.setRequestProperty("Accept", "application/json");
        conn.setRequestMethod("POST");
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(15000);
        conn.setDoOutput(true);

        try (OutputStream os = conn.getOutputStream()) {
            os.write(req.toString().getBytes(StandardCharsets.UTF_8));
        }

        int code = conn.getResponseCode();
        String body = "";
        InputStream is = null;
        try {
            is = (code >= 200 && code < 300) ? conn.getInputStream() : conn.getErrorStream();
            if (is != null) body = Tools.read(is);
        } catch (Exception ignored) {
        } finally {
            if (is != null) try { is.close(); } catch (Exception ignored) {}
        }

        if (code >= 200 && code < 300) {
            if (body == null || body.isEmpty()) return new JSONObject();
            return new JSONObject(body);
        }

        String message = "HTTP " + code;
        try {
            JSONObject err = new JSONObject(body);
            String errMsg = err.optString("errorMessage", err.optString("error", message));
            if (errMsg != null && !errMsg.isEmpty()) message = errMsg;
        } catch (Exception ignored) {}
        throw new IOException(message);
    }

    private static String normalizeUuid(String uuid) {
        if (uuid == null) return null;
        if (uuid.contains("-")) return uuid;
        if (uuid.length() != 32) return uuid;
        return uuid.substring(0, 8) + "-" + uuid.substring(8, 12) + "-" + uuid.substring(12, 16) + "-" + uuid.substring(16, 20) + "-" + uuid.substring(20);
    }

    private void notifyProgress(@Nullable ProgressListener listener, int step) {
        if (listener != null) Tools.runOnUiThread(() -> listener.onLoginProgress(step));
        ProgressLayout.setProgress(ProgressLayout.AUTHENTICATE_MICROSOFT, step * 50);
    }
}
