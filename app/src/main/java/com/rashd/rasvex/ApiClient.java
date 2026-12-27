package com.rashd.rasvex;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Minimal OpenAI-compatible chat completions client (works with OpenAI, OpenRouter,
 * Groq, DeepSeek, Gemini's OpenAI endpoint, Ollama, LM Studio and other compatible servers).
 */
public class ApiClient {

    public static class ToolCall {
        public final String id;
        public final String name;
        public final String arguments;

        public ToolCall(String id, String name, String arguments) {
            this.id = id;
            this.name = name;
            this.arguments = arguments == null || arguments.trim().isEmpty() ? "{}" : arguments;
        }
    }

    public static class ChatResponse {
        public String content = "";
        public String finishReason = "";
        public final List<ToolCall> toolCalls = new ArrayList<>();
    }

    public static class ApiException extends Exception {
        public final int httpCode;
        /** Seconds the server asked us to wait (Retry-After / retry_after / "retry in Ns"); 0 if unknown. */
        public int retryAfterSeconds = 0;

        public ApiException(int httpCode, String message) {
            super(message);
            this.httpCode = httpCode;
        }
    }

    private volatile HttpURLConnection active;

    /** Disconnect any in-flight request (called from another thread on Cancel). */
    public void cancelCurrent() {
        HttpURLConnection c = active;
        if (c != null) {
            try { c.disconnect(); } catch (Exception ignored) { }
        }
    }

    private String endpoint(String baseUrl) {
        String b = Prefs.normalizeBaseUrl(baseUrl);
        if (!b.startsWith("http://") && !b.startsWith("https://")) b = "https://" + b;
        return b + "/chat/completions";
    }

    private JSONObject post(String baseUrl, String apiKey, JSONObject body)
            throws IOException, ApiException {
        String url = endpoint(baseUrl);
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(url).openConnection();
            active = conn;
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(30000);
            conn.setReadTimeout(240000);
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            conn.setRequestProperty("Accept", "application/json");
            conn.setRequestProperty("User-Agent", "RASVEX-AI/1.0 (Android)");
            if (apiKey != null && !apiKey.trim().isEmpty()) {
                conn.setRequestProperty("Authorization", "Bearer " + apiKey.trim());
            }
            byte[] payload = body.toString().getBytes(StandardCharsets.UTF_8);
            conn.setFixedLengthStreamingMode(payload.length);
            try (OutputStream os = conn.getOutputStream()) {
                os.write(payload);
            }
            int code = conn.getResponseCode();
            InputStream is = (code >= 200 && code < 300) ? conn.getInputStream() : conn.getErrorStream();
            String text = readAll(is);
            if (code < 200 || code >= 300) {
                ApiException ex = new ApiException(code, friendlyError(code, text));
                ex.retryAfterSeconds = parseRetryAfter(conn.getHeaderField("Retry-After"), text);
                throw ex;
            }
            try {
                return new JSONObject(text);
            } catch (JSONException e) {
                throw new ApiException(code, "Invalid JSON response from API: " + snippet(text, 300));
            }
        } finally {
            active = null;
            if (conn != null) {
                try { conn.disconnect(); } catch (Exception ignored) { }
            }
        }
    }

    private JSONObject doChat(String baseUrl, String apiKey, String model, JSONArray messages,
                              JSONArray tools) throws IOException, ApiException, JSONException {
        JSONObject body = new JSONObject();
        body.put("model", model);
        body.put("messages", messages);
        if (tools != null && tools.length() > 0) {
            body.put("tools", tools);
            body.put("tool_choice", "auto");
        }
        return post(baseUrl, apiKey, body);
    }

    /**
     * Sends the conversation and returns the assistant message. If the provider rejects
     * the request because of tool support, retries once without tools.
     */
    public ChatResponse chat(String baseUrl, String apiKey, String model, JSONArray messages,
                             JSONArray tools) throws IOException, ApiException, JSONException {
        try {
            return parseChat(doChat(baseUrl, apiKey, model, messages, tools));
        } catch (ApiException e) {
            boolean toolRelated = tools != null && tools.length() > 0
                    && e.getMessage() != null
                    && e.getMessage().toLowerCase(Locale.US).matches(".*(tool|function).*")
                    && (e.httpCode == 400 || e.httpCode == 404 || e.httpCode == 422 || e.httpCode == 500);
            if (!toolRelated) throw e;
            ChatResponse cr = parseChat(doChat(baseUrl, apiKey, model, messages, null));
            if (cr.content == null || cr.content.trim().isEmpty()) {
                cr.content = "(The model answered without tool support; no text was returned.)";
            }
            return cr;
        }
    }

    /** Quick end-to-end check of base URL, key and model. */
    public String testConnection(String baseUrl, String apiKey, String model)
            throws IOException, ApiException, JSONException {
        JSONArray msgs = new JSONArray();
        msgs.put(new JSONObject().put("role", "user").put("content", "Reply with exactly: OK"));
        JSONObject body = new JSONObject();
        body.put("model", model);
        body.put("messages", msgs);
        JSONObject resp = post(baseUrl, apiKey, body);
        ChatResponse cr = parseChat(resp);
        String c = cr.content == null ? "" : cr.content.trim();
        return c.isEmpty() ? "(connected — empty reply)" : snippet(c.replace('\n', ' '), 120);
    }

    /**
     * Lists models available for the configured provider. OpenRouter results are filtered
     * to free models (":free" suffix or $0 pricing). Pollinations returns its anonymous-tier
     * (keyless) models. Result is capped at 100 entries, free models first.
     */
    public List<String> listModels(String baseUrl, String apiKey)
            throws IOException, ApiException, JSONException {
        String b = Prefs.normalizeBaseUrl(baseUrl);
        if (!b.startsWith("http://") && !b.startsWith("https://")) b = "https://" + b;
        boolean pollinations = false;
        boolean openrouter = false;
        boolean llm7 = false;
        try {
            URL u = new URL(b);
            String host = u.getHost() == null ? "" : u.getHost().toLowerCase(Locale.US);
            pollinations = host.equals("text.pollinations.ai");
            openrouter = host.contains("openrouter.ai");
            llm7 = host.endsWith("llm7.io");
        } catch (Exception e) {
            throw new ApiException(0, "Invalid Base URL: " + baseUrl);
        }
        String urlStr = pollinations ? "https://text.pollinations.ai/models"
                : (b.endsWith("/models") ? b : b + "/models");
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(urlStr).openConnection();
            active = conn;
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(20000);
            conn.setReadTimeout(30000);
            conn.setRequestProperty("Accept", "application/json");
            conn.setRequestProperty("User-Agent", "RASVEX-AI/1.0 (Android)");
            if (apiKey != null && !apiKey.trim().isEmpty()) {
                conn.setRequestProperty("Authorization", "Bearer " + apiKey.trim());
            }
            int code = conn.getResponseCode();
            String text = readAll(code >= 200 && code < 300 ? conn.getInputStream() : conn.getErrorStream());
            if (code < 200 || code >= 300) throw new ApiException(code, friendlyError(code, text));
            List<String> out = new ArrayList<>();
            String trimmed = text.trim();
            if (trimmed.startsWith("[")) {
                JSONArray arr = new JSONArray(trimmed);
                for (int i = 0; i < arr.length(); i++) {
                    Object o = arr.opt(i);
                    if (o instanceof JSONObject) {
                        JSONObject m = (JSONObject) o;
                        if (pollinations) {
                            String tier = m.optString("tier", "");
                            if (!tier.isEmpty() && !tier.equalsIgnoreCase("anonymous")) continue;
                        }
                        String id = m.optString("name", "");
                        if (id.isEmpty()) id = m.optString("id", "");
                        if (!id.isEmpty()) out.add(id);
                    } else if (o instanceof String) {
                        out.add((String) o);
                    }
                }
            } else {
                JSONObject root = new JSONObject(trimmed);
                JSONArray data = root.optJSONArray("data");
                if (data == null) data = root.optJSONArray("models");
                if (data != null) {
                    for (int i = 0; i < data.length(); i++) {
                        Object o = data.opt(i);
                        if (!(o instanceof JSONObject)) continue;
                        JSONObject m = (JSONObject) o;
                        String id = m.optString("id", "");
                        if (id.isEmpty()) id = m.optString("name", "");
                        if (id.isEmpty()) continue;
                        if (openrouter && !isFreeOpenRouterModel(id, m)) continue;
                        if (llm7 && m.optBoolean("usage_based_only", true)) continue;
                        out.add(id);
                    }
                }
            }
            List<String> unique = new ArrayList<>();
            for (String id : out) {
                if (!unique.contains(id)) unique.add(id);
            }
            Collections.sort(unique, new Comparator<String>() {
                @Override
                public int compare(String a, String b) {
                    boolean fa = a.endsWith(":free"), fb = b.endsWith(":free");
                    if (fa != fb) return fa ? -1 : 1;
                    return a.compareToIgnoreCase(b);
                }
            });
            if (unique.size() > 100) return new ArrayList<>(unique.subList(0, 100));
            return unique;
        } finally {
            active = null;
            if (conn != null) {
                try { conn.disconnect(); } catch (Exception ignored) { }
            }
        }
    }

    private static boolean isFreeOpenRouterModel(String id, JSONObject m) {
        if (id.endsWith(":free")) return true;
        JSONObject pricing = m.optJSONObject("pricing");
        if (pricing == null) return false;
        double p = parsePrice(pricing.optString("prompt", "1"));
        double c = parsePrice(pricing.optString("completion", "1"));
        return p == 0.0 && c == 0.0;
    }

    private static double parsePrice(String s) {
        try {
            return Double.parseDouble(s.trim());
        } catch (Exception e) {
            return -1;
        }
    }

    private ChatResponse parseChat(JSONObject resp) throws ApiException {
        ChatResponse out = new ChatResponse();
        JSONArray choices = resp.optJSONArray("choices");
        if (choices == null || choices.length() == 0) {
            String msg = null;
            Object err = resp.opt("error");
            if (err instanceof JSONObject) msg = ((JSONObject) err).optString("message", err.toString());
            else if (err != null) msg = String.valueOf(err);
            throw new ApiException(200, "API returned no choices" + (msg == null ? ": " + snippet(resp.toString(), 300) : ": " + msg));
        }
        JSONObject ch = choices.optJSONObject(0);
        if (ch == null) throw new ApiException(200, "API returned an empty choice.");
        out.finishReason = ch.optString("finish_reason", "");
        JSONObject msg = ch.optJSONObject("message");
        if (msg == null) msg = ch.optJSONObject("delta");
        if (msg == null) return out;
        out.content = contentToString(msg.opt("content"));
        JSONArray tcs = msg.optJSONArray("tool_calls");
        if (tcs != null) {
            for (int i = 0; i < tcs.length(); i++) {
                JSONObject tc = tcs.optJSONObject(i);
                if (tc == null) continue;
                String id = tc.optString("id", "");
                if (id.isEmpty()) id = "call_" + i;
                JSONObject fn = tc.optJSONObject("function");
                if (fn == null) continue;
                String name = fn.optString("name", "");
                if (name.isEmpty()) continue;
                Object argObj = fn.opt("arguments");
                String arguments;
                if (argObj instanceof JSONObject) arguments = argObj.toString();
                else if (argObj == null || argObj == JSONObject.NULL) arguments = "{}";
                else arguments = String.valueOf(argObj);
                out.toolCalls.add(new ToolCall(id, name, arguments));
            }
        }
        return out;
    }

    private static String contentToString(Object content) {
        if (content == null || content == JSONObject.NULL) return "";
        if (content instanceof String) return (String) content;
        if (content instanceof JSONArray) {
            StringBuilder sb = new StringBuilder();
            JSONArray arr = (JSONArray) content;
            for (int i = 0; i < arr.length(); i++) {
                Object part = arr.opt(i);
                if (part instanceof JSONObject) {
                    JSONObject o = (JSONObject) part;
                    String t = o.optString("text", "");
                    if (t.isEmpty()) t = o.optString("content", "");
                    if (t.isEmpty() && "text".equals(o.optString("type", ""))) t = o.optString("value", "");
                    sb.append(t);
                } else if (part != null && part != JSONObject.NULL) {
                    sb.append(String.valueOf(part));
                }
            }
            return sb.toString();
        }
        return String.valueOf(content);
    }

    private static String friendlyError(int code, String text) {
        String detail = "";
        try {
            JSONObject o = new JSONObject(text);
            Object err = o.opt("error");
            if (err instanceof JSONObject) detail = ((JSONObject) err).optString("message", err.toString());
            else if (err != null) detail = String.valueOf(err);
            if (detail.isEmpty()) detail = o.optString("message", "");
            if (detail.isEmpty()) detail = o.optString("detail", "");
        } catch (Exception ignored) {
        }
        if (detail == null || detail.trim().isEmpty()) detail = snippet(text, 400);
        detail = detail.trim();
        String prefix;
        if (code == 401) prefix = "Authentication failed (401 — check your API key)";
        else if (code == 403) prefix = "Access denied (403)";
        else if (code == 404) prefix = "Endpoint or model not found (404 — check Base URL and Model)";
        else if (code == 429) prefix = "Rate limit / quota exceeded (429)";
        else if (code == 400) prefix = "Bad request (400)";
        else if (code == 413) prefix = "Request too large (413)";
        else if (code >= 500) prefix = "Provider server error (" + code + ")";
        else prefix = "API error (" + code + ")";
        if (detail.isEmpty()) return prefix;
        return prefix + ": " + snippet(detail, 500);
    }

    private static int parseRetryAfter(String header, String body) {
        int sec = 0;
        if (header != null) {
            try { sec = Integer.parseInt(header.trim()); } catch (Exception ignored) { }
        }
        if (body != null) {
            try {
                JSONObject o = new JSONObject(body);
                JSONObject err = o.optJSONObject("error");
                if (err != null) sec = Math.max(sec, err.optInt("retry_after", 0));
                sec = Math.max(sec, o.optInt("retry_after", 0));
            } catch (Exception ignored) { }
            if (sec <= 0) {
                Matcher m = Pattern.compile("(?i)retry(?:\\s+again)?\\s+(?:after|in)\\s+(\\d+)\\s*(?:sec|s\\b)").matcher(body);
                if (m.find()) {
                    try { sec = Integer.parseInt(m.group(1)); } catch (Exception ignored) { }
                }
            }
        }
        return Math.max(0, Math.min(sec, 24 * 3600));
    }

    private static String readAll(InputStream is) throws IOException {
        if (is == null) return "";
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        int cap = 4 * 1024 * 1024;
        try {
            while (bos.size() < cap && (n = is.read(buf)) != -1) {
                bos.write(buf, 0, Math.min(n, cap - bos.size()));
            }
        } finally {
            try { is.close(); } catch (Exception ignored) { }
        }
        return new String(bos.toByteArray(), StandardCharsets.UTF_8);
    }

    static String snippet(String s, int max) {
        if (s == null) return "";
        s = s.replaceAll("\\s+", " ").trim();
        return s.length() <= max ? s : s.substring(0, max) + "…";
    }
}
