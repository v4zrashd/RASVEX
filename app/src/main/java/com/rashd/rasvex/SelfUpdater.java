package com.rashd.rasvex;

import android.content.Context;
import android.content.pm.PackageInfo;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * Self-update: checks the latest GitHub release of RASVEX, downloads the APK and installs it
 * over the running app with root (pm install -r).
 */
public class SelfUpdater {

    public static final String REPO = "v4zrashd/RASVEX";
    private static final String LATEST_API = "https://api.github.com/repos/" + REPO + "/releases/latest";

    public static String update(Context ctx, Prefs prefs) {
        if (!prefs.isRootEnabled() || !RootShell.isRootAvailable()) {
            return "Self-update needs root mode. Enable Root in Settings and make sure su is granted, then ask again.";
        }
        HttpURLConnection conn = null;
        try {
            String current = currentVersion(ctx);
            conn = (HttpURLConnection) new URL(LATEST_API).openConnection();
            conn.setConnectTimeout(20000);
            conn.setReadTimeout(30000);
            conn.setRequestProperty("Accept", "application/vnd.github+json");
            conn.setRequestProperty("User-Agent", "RASVEX-AI/" + current);
            int code = conn.getResponseCode();
            String body = readAll(code >= 200 && code < 300 ? conn.getInputStream() : conn.getErrorStream());
            if (code < 200 || code >= 300) {
                return "GitHub API error (" + code + "): " + ApiClient.snippet(body, 300);
            }
            JSONObject rel = new JSONObject(body);
            String tag = rel.optString("tag_name", "");
            String latest = tag.startsWith("v") ? tag.substring(1) : tag;
            if (latest.equals(current)) {
                return "RASVEX is already up to date (v" + current + ").";
            }
            String downloadUrl = null;
            JSONArray assets = rel.optJSONArray("assets");
            if (assets != null) {
                for (int i = 0; i < assets.length(); i++) {
                    JSONObject a = assets.optJSONObject(i);
                    if (a == null) continue;
                    String name = a.optString("name", "");
                    if (name.endsWith(".apk")) {
                        String u = a.optString("browser_download_url", "");
                        if (!u.isEmpty()) {
                            downloadUrl = u;
                            break;
                        }
                    }
                }
            }
            if (downloadUrl == null) {
                return "No APK asset found in the latest GitHub release (" + tag + ").";
            }
            conn.disconnect();
            conn = null;

            File dir = new File(ctx.getCacheDir(), "update");
            if (!dir.exists() && !dir.mkdirs()) return "Cannot create update folder.";
            File apk = new File(dir, "RASVEX-latest.apk");
            conn = (HttpURLConnection) new URL(downloadUrl).openConnection();
            conn.setInstanceFollowRedirects(true);
            conn.setConnectTimeout(30000);
            conn.setReadTimeout(180000);
            conn.setRequestProperty("User-Agent", "RASVEX-AI/" + current);
            int dcode = conn.getResponseCode();
            if (dcode < 200 || dcode >= 300) return "Download failed (HTTP " + dcode + ").";
            InputStream in = conn.getInputStream();
            long total = 0;
            try (InputStream is = in; OutputStream os = new FileOutputStream(apk)) {
                byte[] buf = new byte[65536];
                int n;
                while ((n = is.read(buf)) != -1) {
                    os.write(buf, 0, n);
                    total += n;
                }
            }
            if (total < 10000) return "Downloaded APK looks too small (" + total + " bytes); aborted.";
            conn.disconnect();
            conn = null;

            // Root can read the app cache; copy to /data/local/tmp so pm/system can install it.
            String cmd = "cp " + RootShell.q(apk.getAbsolutePath())
                    + " /data/local/tmp/rasvex-update.apk && chmod 644 /data/local/tmp/rasvex-update.apk"
                    + " && pm install -r /data/local/tmp/rasvex-update.apk"
                    + " && am start -n com.rashd.rasvex/.MainActivity";
            RootShell.Result r = RootShell.exec(cmd, true, 180);
            String out = r.output == null ? "" : r.output.trim();
            if (r.exitCode == 0 && out.contains("Success")) {
                return "Updated RASVEX to " + tag + " (" + (total / 1024) + " KB). The app will close — open RASVEX again to use the new version.";
            }
            return "Install failed (exit " + r.exitCode + "): " + ApiClient.snippet(out, 500);
        } catch (Exception e) {
            return "Self-update error: " + (e.getMessage() == null ? e.toString() : e.getMessage());
        } finally {
            if (conn != null) {
                try { conn.disconnect(); } catch (Exception ignored) { }
            }
        }
    }

    private static String currentVersion(Context ctx) {
        try {
            PackageInfo pi = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0);
            return pi.versionName == null ? "?" : pi.versionName;
        } catch (Exception e) {
            return "?";
        }
    }

    private static String readAll(InputStream is) throws IOException {
        if (is == null) return "";
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        try {
            while ((n = is.read(buf)) != -1) bos.write(buf, 0, n);
        } finally {
            try { is.close(); } catch (Exception ignored) { }
        }
        return new String(bos.toByteArray(), StandardCharsets.UTF_8);
    }
}
