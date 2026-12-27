package com.rashd.rasvex;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Tool definitions (OpenAI function-calling schema) and their device-side implementation.
 */
public class ToolExecutor {

    public interface Confirmer {
        /** Called from a background thread; must block until the user allows or denies. */
        boolean confirm(String title, String detail);
    }

    private final Context ctx;
    private final Prefs prefs;

    public ToolExecutor(Context context, Prefs prefs) {
        this.ctx = context.getApplicationContext();
        this.prefs = prefs;
    }

    // ---------------------------------------------------------------------
    // Tool schemas
    // ---------------------------------------------------------------------

    private static JSONObject prop(String type, String desc) {
        JSONObject o = new JSONObject();
        try {
            o.put("type", type);
            o.put("description", desc);
        } catch (JSONException ignored) { }
        return o;
    }

    private static JSONObject fn(String name, String desc, JSONObject props, String[] required) {
        JSONObject params = new JSONObject();
        JSONArray req = new JSONArray();
        try {
            params.put("type", "object");
            params.put("properties", props);
            if (required != null) {
                for (String r : required) req.put(r);
            }
            params.put("required", req);
            JSONObject function = new JSONObject();
            function.put("name", name);
            function.put("description", desc);
            function.put("parameters", params);
            return new JSONObject().put("type", "function").put("function", function);
        } catch (JSONException e) {
            return new JSONObject();
        }
    }

    public static JSONArray toolDefinitions() {
        JSONArray arr = new JSONArray();
        try {
            JSONObject shellProps = new JSONObject();
            shellProps.put("command", prop("string", "Shell command to execute on the Android device. Can use pipes, redirects, multiple commands, etc."));
            shellProps.put("timeout_seconds", prop("integer", "Optional timeout in seconds (1-120). Default 30."));
            arr.put(fn("run_shell",
                    "Execute a shell command on this Android device. When root mode is enabled and su is available the command runs as root (uid 0); otherwise it runs as the app user. Returns exit code and combined stdout/stderr. Relative paths in the shell start at '/'. In root mode Termux tools (apktool, aapt2, apksigner, zip, unzip, java, keytool, python3) are ALREADY on PATH — call them directly, never search / for them and never run 'find /' (very slow). 'which' and 'command -v' both work.",
                    shellProps, new String[]{"command"}));

            JSONObject readProps = new JSONObject();
            readProps.put("path", prop("string", "Absolute file path. Relative paths resolve against /sdcard. '~/' resolves to the Termux home directory."));
            readProps.put("max_chars", prop("integer", "Maximum characters to return (500-30000). Default 8000."));
            arr.put(fn("read_file",
                    "Read a text file from the device and return its contents.",
                    readProps, new String[]{"path"}));

            JSONObject writeProps = new JSONObject();
            writeProps.put("path", prop("string", "Absolute file path. Relative paths resolve against /sdcard."));
            writeProps.put("content", prop("string", "The full text content to write."));
            writeProps.put("append", prop("boolean", "If true, append to the file instead of overwriting. Default false."));
            arr.put(fn("write_file",
                    "Create or overwrite (or append to) a text file on the device. Parent directories are created automatically. Returns the number of bytes written.",
                    writeProps, new String[]{"path", "content"}));

            JSONObject listProps = new JSONObject();
            listProps.put("path", prop("string", "Directory path. Defaults to /sdcard."));
            arr.put(fn("list_files",
                    "List the files and folders in a directory with sizes and permissions.",
                    listProps, new String[]{}));

            JSONObject fetchProps = new JSONObject();
            fetchProps.put("url", prop("string", "HTTP or HTTPS URL to fetch."));
            fetchProps.put("max_chars", prop("integer", "Maximum characters to return (500-30000). Default 6000."));
            arr.put(fn("web_fetch",
                    "Fetch a web page or API over HTTP(S) and return its text content. HTML is converted to plain text. Use this for documentation, web pages, or simple public APIs.",
                    fetchProps, new String[]{"url"}));

            arr.put(fn("device_info",
                    "Get live diagnostics for this Android device: model, Android version, root status, battery, RAM, storage, network and IP addresses. Takes no arguments.",
                    new JSONObject(), new String[]{}));

            arr.put(fn("self_update",
                    "Update the RASVEX app itself to the latest version: checks GitHub repo " + SelfUpdater.REPO
                            + " for the newest release APK, downloads it and installs it over this app using root (su). Requires root mode; the app restarts after a successful install. Takes no arguments.",
                    new JSONObject(), new String[]{}));
        } catch (JSONException ignored) { }
        return arr;
    }

    public static String summarize(String name, String rawArgs) {
        JSONObject args = null;
        try {
            args = new JSONObject(rawArgs == null || rawArgs.trim().isEmpty() ? "{}" : rawArgs);
        } catch (Exception ignored) { }
        String s;
        if ("run_shell".equals(name)) s = args == null ? rawArgs : args.optString("command", "");
        else if ("read_file".equals(name)) s = args == null ? rawArgs : args.optString("path", "");
        else if ("write_file".equals(name)) s = args == null ? rawArgs : args.optString("path", "") + " (" + args.optString("content", "").length() + " chars" + (args.optBoolean("append", false) ? ", append" : "") + ")";
        else if ("list_files".equals(name)) s = args == null ? "/sdcard" : args.optString("path", "/sdcard");
        else if ("web_fetch".equals(name)) s = args == null ? rawArgs : args.optString("url", "");
        else if ("device_info".equals(name)) s = "device diagnostics";
        else if ("self_update".equals(name)) s = "download & install the latest release from GitHub";
        else s = rawArgs == null ? "" : rawArgs;
        if (s == null) s = "";
        s = s.replace('\n', ' ').replace('\r', ' ').trim();
        return s.length() <= 120 ? s : s.substring(0, 120) + "…";
    }

    // ---------------------------------------------------------------------
    // Execution
    // ---------------------------------------------------------------------

    public String execute(String name, String rawArgs, Confirmer confirmer) {
        JSONObject args;
        try {
            args = new JSONObject(rawArgs == null || rawArgs.trim().isEmpty() ? "{}" : rawArgs);
        } catch (Exception e) {
            return "Error: invalid tool arguments (not valid JSON): " + e.getMessage();
        }
        try {
            if ("run_shell".equals(name)) return runShell(args, confirmer);
            if ("read_file".equals(name)) return readFile(args);
            if ("write_file".equals(name)) return writeFile(args, confirmer);
            if ("list_files".equals(name)) return listFiles(args);
            if ("web_fetch".equals(name)) return webFetch(args);
            if ("device_info".equals(name)) return DeviceInfo.full(ctx, prefs);
            if ("self_update".equals(name)) return selfUpdate(confirmer);
            return "Error: unknown tool '" + name + "'.";
        } catch (Exception e) {
            return "Tool error (" + name + "): " + e.getMessage();
        }
    }

    private String selfUpdate(Confirmer confirmer) {
        if (prefs.isConfirmActions()) {
            String detail = "Download the latest RASVEX release from GitHub (" + SelfUpdater.REPO
                    + ") and install it over this app with root. RASVEX will close and need to be reopened.";
            if (!confirmer.confirm("Update RASVEX?", detail)) {
                return "User denied the update.";
            }
        }
        return SelfUpdater.update(ctx, prefs);
    }

    private String runShell(JSONObject args, Confirmer confirmer) {
        String command = args.optString("command", "").trim();
        if (command.isEmpty()) return "Error: 'command' is required.";
        int timeout = clamp(args.optInt("timeout_seconds", 30), 1, 120);
        boolean wantRoot = prefs.isRootEnabled();
        boolean root = wantRoot && RootShell.isRootAvailable();
        if (prefs.isConfirmActions()) {
            String title = "Run " + (root ? "root shell" : "shell") + " command?";
            if (!confirmer.confirm(title, command)) {
                return "User denied this command. Do not retry it without asking the user.";
            }
        }
        RootShell.Result r = RootShell.exec(command, root, timeout);
        StringBuilder sb = new StringBuilder();
        sb.append("exit_code: ").append(r.exitCode);
        if (r.timedOut) sb.append(" (timed out after ").append(timeout).append("s)");
        sb.append("\nmode: ").append(root ? "root (su)" : (wantRoot ? "non-root (su unavailable)" : "non-root (root disabled in settings)"));
        sb.append('\n');
        sb.append(r.output == null || r.output.isEmpty() ? "(no output)" : r.output);
        return clampOutput(sb.toString(), 6000);
    }

    private String readFile(JSONObject args) {
        String path = resolvePath(args.optString("path", ""));
        if (path.isEmpty()) return "Error: 'path' is required.";
        int maxChars = clamp(args.optInt("max_chars", 8000), 500, 30000);
        boolean root = prefs.isRootEnabled() && RootShell.isRootAvailable();
        String content;
        if (root) {
            RootShell.Result r = RootShell.exec(
                    "if [ -d " + RootShell.q(path) + " ]; then echo '__RASVEX_DIR__'; "
                            + "elif [ ! -e " + RootShell.q(path) + " ]; then echo '__RASVEX_MISSING__'; "
                            + "else head -c " + (maxChars * 4) + " -- " + RootShell.q(path) + "; fi",
                    true, 25);
            String out = r.output == null ? "" : r.output;
            String trimmed = out.trim();
            if ("__RASVEX_MISSING__".equals(trimmed)) return "Error: file not found: " + path;
            if ("__RASVEX_DIR__".equals(trimmed)) return "Error: path is a directory (use list_files): " + path;
            if (r.exitCode != 0) return "Error reading file (exit " + r.exitCode + "): " + out;
            content = out;
        } else {
            File f = new File(path);
            if (!f.exists()) return "Error: file not found: " + path;
            if (f.isDirectory()) return "Error: path is a directory (use list_files): " + path;
            try (FileInputStream in = new FileInputStream(f)) {
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int cap = maxChars * 4;
                int total = 0;
                int n;
                while (total < cap && (n = in.read(buf)) != -1) {
                    int take = Math.min(n, cap - total);
                    bos.write(buf, 0, take);
                    total += take;
                }
                content = new String(bos.toByteArray(), StandardCharsets.UTF_8);
            } catch (Exception e) {
                return "Error reading file: " + e.getMessage()
                        + (prefs.isRootEnabled() ? "" : " (enable root mode for protected paths)");
            }
        }
        if (content.indexOf('\u0000') >= 0) return "Error: binary file (text read aborted).";
        boolean truncated = content.length() > maxChars;
        if (truncated) content = content.substring(0, maxChars);
        return content + (truncated ? "\n… [truncated at " + maxChars + " chars]" : "");
    }

    private String writeFile(JSONObject args, Confirmer confirmer) {
        String path = resolvePath(args.optString("path", ""));
        if (path.isEmpty()) return "Error: 'path' is required.";
        if (!args.has("content") || args.isNull("content")) return "Error: 'content' is required.";
        String content = args.optString("content", "");
        boolean append = args.optBoolean("append", false);
        boolean root = prefs.isRootEnabled() && RootShell.isRootAvailable();
        if (prefs.isConfirmActions()) {
            String detail = (append ? "APPEND " : "WRITE ") + content.length() + " characters to:\n" + path;
            if (!confirmer.confirm(append ? "Append to file?" : "Write file?", detail)) {
                return "User denied this file write.";
            }
        }
        byte[] data = content.getBytes(StandardCharsets.UTF_8);
        if (root) {
            File tmp = new File(ctx.getCacheDir(), "rasvex_write.tmp");
            try (FileOutputStream fos = new FileOutputStream(tmp)) {
                fos.write(data);
            } catch (Exception e) {
                return "Error preparing write: " + e.getMessage();
            }
            String parent = new File(path).getParent();
            String cmd = (parent != null ? "mkdir -p " + RootShell.q(parent) + " && " : "")
                    + "cat " + RootShell.q(tmp.getAbsolutePath()) + (append ? " >> " : " > ") + RootShell.q(path);
            RootShell.Result r = RootShell.exec(cmd, true, 30);
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            if (r.exitCode != 0) return "Error writing file (exit " + r.exitCode + "): " + r.output;
            return (append ? "Appended " : "Wrote ") + data.length + " bytes to " + path + " (root).";
        }
        try {
            File f = new File(path);
            File parent = f.getParentFile();
            if (parent != null && !parent.exists()) {
                //noinspection ResultOfMethodCallIgnored
                parent.mkdirs();
            }
            try (FileOutputStream fos = new FileOutputStream(f, append)) {
                fos.write(data);
            }
            return (append ? "Appended " : "Wrote ") + data.length + " bytes to " + path + " (non-root).";
        } catch (Exception e) {
            return "Error writing file: " + e.getMessage();
        }
    }

    private String listFiles(JSONObject args) {
        String raw = args.optString("path", "").trim();
        String path = raw.isEmpty() ? "/sdcard" : resolvePath(raw);
        boolean root = prefs.isRootEnabled() && RootShell.isRootAvailable();
        if (root) {
            RootShell.Result r = RootShell.exec(
                    "if [ ! -e " + RootShell.q(path) + " ]; then echo '__RASVEX_MISSING__'; "
                            + "else ls -la -- " + RootShell.q(path) + " 2>&1 | head -n 200; fi", true, 25);
            String out = r.output == null ? "" : r.output.trim();
            if ("__RASVEX_MISSING__".equals(out)) return "Error: path not found: " + path;
            return clampOutput("Directory listing of " + path + ":\n" + out, 6000);
        }
        File dir = new File(path);
        if (!dir.exists()) return "Error: path not found: " + path;
        if (!dir.isDirectory()) return "Error: not a directory: " + path;
        File[] files = dir.listFiles();
        if (files == null) return "Error: cannot list " + path + " (permission denied; enable root mode or grant storage access).";
        Arrays.sort(files, new Comparator<File>() {
            @Override
            public int compare(File a, File b) {
                if (a.isDirectory() != b.isDirectory()) return a.isDirectory() ? -1 : 1;
                return a.getName().compareToIgnoreCase(b.getName());
            }
        });
        StringBuilder sb = new StringBuilder("Directory listing of ").append(path)
                .append(" (").append(files.length).append(" entries):\n");
        int count = Math.min(files.length, 200);
        for (int i = 0; i < count; i++) {
            File f = files[i];
            sb.append(f.isDirectory() ? "d " : "- ").append(f.getName());
            if (!f.isDirectory()) sb.append(" (").append(f.length()).append(" bytes)");
            sb.append('\n');
        }
        if (files.length > count) sb.append("… and ").append(files.length - count).append(" more entries");
        return clampOutput(sb.toString(), 6000);
    }

    private String webFetch(JSONObject args) {
        String urlStr = args.optString("url", "").trim();
        if (urlStr.isEmpty()) return "Error: 'url' is required.";
        if (!urlStr.startsWith("http://") && !urlStr.startsWith("https://")) {
            return "Error: URL must start with http:// or https://";
        }
        int maxChars = clamp(args.optInt("max_chars", 6000), 500, 30000);
        HttpURLConnection conn = null;
        try {
            URL url = new URL(urlStr);
            conn = (HttpURLConnection) url.openConnection();
            conn.setInstanceFollowRedirects(true);
            conn.setConnectTimeout(20000);
            conn.setReadTimeout(30000);
            conn.setRequestMethod("GET");
            conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) RASVEX-Agent/1.0");
            conn.setRequestProperty("Accept", "text/html,application/json,text/plain,*/*");
            int code = conn.getResponseCode();
            InputStream is = code >= 400 ? conn.getErrorStream() : conn.getInputStream();
            if (is == null) return "HTTP " + code + " with empty response body.";
            String contentType = conn.getContentType() == null ? "" : conn.getContentType().toLowerCase(Locale.US);
            String charset = "UTF-8";
            Matcher m = Pattern.compile("charset=([A-Za-z0-9_\\-]+)").matcher(contentType);
            if (m.find()) charset = m.group(1);
            StringBuilder sb = new StringBuilder();
            int cap = 200000;
            try (InputStreamReader r = new InputStreamReader(is, charset)) {
                char[] buf = new char[8192];
                int n;
                while (sb.length() < cap && (n = r.read(buf)) != -1) {
                    sb.append(buf, 0, Math.min(n, cap - sb.length()));
                }
            } catch (Exception e) {
                try { is.close(); } catch (Exception ignored) { }
            }
            String body = sb.toString();
            boolean isHtml = contentType.contains("html");
            if (isHtml) body = htmlToText(body);
            boolean textLike = isHtml || contentType.isEmpty() || contentType.contains("text")
                    || contentType.contains("json") || contentType.contains("xml")
                    || contentType.contains("javascript") || contentType.contains("x-www-form-urlencoded");
            if (!textLike) {
                return "HTTP " + code + " · content-type: " + contentType + " · "
                        + body.length() + " chars fetched (looks like binary/non-text content; body omitted).";
            }
            String out = "HTTP " + code + " · content-type: " + (contentType.isEmpty() ? "unknown" : contentType)
                    + (isHtml ? " (HTML converted to text)" : "") + "\n" + body.trim();
            return clampOutput(out, maxChars);
        } catch (Exception e) {
            return "Error fetching URL: " + e.getMessage();
        } finally {
            if (conn != null) {
                try { conn.disconnect(); } catch (Exception ignored) { }
            }
        }
    }

    // ---------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------

    static String resolvePath(String raw) {
        String p = raw == null ? "" : raw.trim();
        if (p.isEmpty()) return "";
        if (p.equals("~")) return "/data/data/com.termux/files/home";
        if (p.startsWith("~/")) return "/data/data/com.termux/files/home/" + p.substring(2);
        if (p.startsWith("sdcard/") || p.startsWith("storage/")) return "/" + p;
        if (!p.startsWith("/")) return "/sdcard/" + p;
        return p;
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    static String clampOutput(String s, int max) {
        if (s == null) return "";
        if (s.length() <= max) return s;
        int head = (int) (max * 0.7);
        int tail = max - head;
        int removed = s.length() - max;
        return s.substring(0, head) + "\n… [truncated " + removed + " chars] …\n" + s.substring(s.length() - tail);
    }

    static String htmlToText(String html) {
        String s = html.replaceAll("(?is)<script[^>]*>.*?</script>", " ");
        s = s.replaceAll("(?is)<style[^>]*>.*?</style>", " ");
        s = s.replaceAll("(?is)<noscript[^>]*>.*?</noscript>", " ");
        s = s.replaceAll("(?is)<svg[^>]*>.*?</svg>", " ");
        s = s.replaceAll("(?s)<[^>]+>", " ");
        s = s.replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<")
                .replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'")
                .replace("&apos;", "'").replace("&mdash;", "—").replace("&ndash;", "–");
        s = s.replaceAll("[ \\t\\x0B\\f\\r]+", " ");
        s = s.replaceAll(" *\\n *", "\n");
        s = s.replaceAll("\\n{3,}", "\n\n");
        return s.trim();
    }
}
