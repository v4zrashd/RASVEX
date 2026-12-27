package com.rashd.rasvex;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;

import java.util.Locale;

/**
 * App configuration stored in app-private SharedPreferences.
 * Default provider is Pollinations (keyless, free) so the agent works out of the box.
 */
public class Prefs {

    public static class Provider {
        public final String name;
        public final String baseUrl;
        public final String defaultModel;
        /** Provider has a free tier (free models / free quota). */
        public final boolean freeTier;
        /** Works without an API key (keyless public endpoint or local server). */
        public final boolean keyless;
        /** User-defined custom endpoint. */
        public final boolean custom;

        Provider(String name, String baseUrl, String defaultModel,
                 boolean freeTier, boolean keyless, boolean custom) {
            this.name = name;
            this.baseUrl = baseUrl;
            this.defaultModel = defaultModel;
            this.freeTier = freeTier;
            this.keyless = keyless;
            this.custom = custom;
        }
    }

    /** Free options first, paid providers next, Custom last. */
    public static final Provider[] PROVIDERS = new Provider[]{
            // Keyless, no signup: free public OpenAI-compatible endpoints (rate-limited)
            new Provider("Pollinations", "https://text.pollinations.ai/openai", "openai-fast", true, true, false),
            new Provider("LLM7 (no key)", "https://api.llm7.io/v1", "gpt-oss:20b", true, true, false),
            // Free models tagged ":free" on OpenRouter (needs a free OpenRouter key)
            new Provider("OpenRouter Free", "https://openrouter.ai/api/v1", "z-ai/glm-5.3:free", true, false, false),
            // Google AI Studio free tier key
            new Provider("Gemini Free", "https://generativelanguage.googleapis.com/v1beta/openai", "gemini-2.5-flash", true, false, false),
            // Groq free tier key
            new Provider("Groq Free", "https://api.groq.com/openai/v1", "llama-3.3-70b-versatile", true, false, false),
            // Mistral "Experiment for free" plan key
            new Provider("Mistral Free", "https://api.mistral.ai/v1", "mistral-small-latest", true, false, false),
            // Cerebras free tier key
            new Provider("Cerebras Free", "https://api.cerebras.ai/v1", "gpt-oss-120b", true, false, false),
            // GitHub Models free with a GitHub PAT
            new Provider("GitHub Models", "https://models.github.ai/inference", "openai/gpt-4o-mini", true, false, false),
            // Local Ollama server: keyless and unlimited on-device
            new Provider("Ollama (Local)", "http://127.0.0.1:11434/v1", "llama3.1", true, true, false),
            // FreeLLMAPI app (installed on this phone): local LAN server aggregating many free providers.
            // Requires the Unified API Key shown in FreeLLMAPI -> Server tab (local server on port 8080).
            new Provider("FreeLLMAPI (LAN)", "http://127.0.0.1:8080/v1", "ovh:Qwen3.8-27B", true, false, false),
            // Paid providers
            new Provider("OpenAI", "https://api.openai.com/v1", "gpt-4o-mini", false, false, false),
            new Provider("DeepSeek", "https://api.deepseek.com/v1", "deepseek-chat", false, false, false),
            // Custom OpenAI-compatible endpoint
            new Provider("Custom", "", "", false, false, true)
    };

    public static final Provider DEFAULT_PROVIDER = PROVIDERS[0];

    private static final String FILE = "rasvex_prefs";
    private static final String K_PROVIDER = "provider";
    private static final String K_API_KEY = "api_key";
    private static final String K_BASE_URL = "base_url";
    private static final String K_MODEL = "model";
    private static final String K_ROOT = "root_enabled";
    private static final String K_CONFIRM = "confirm_actions";
    private static final String K_STEPS = "max_steps_v2";

    private final SharedPreferences sp;

    public Prefs(Context context) {
        this.sp = context.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    public String getProvider() {
        return sp.getString(K_PROVIDER, DEFAULT_PROVIDER.name);
    }

    public String getApiKey() {
        return sp.getString(K_API_KEY, "");
    }

    public String getBaseUrl() {
        return sp.getString(K_BASE_URL, DEFAULT_PROVIDER.baseUrl);
    }

    public String getModel() {
        return sp.getString(K_MODEL, DEFAULT_PROVIDER.defaultModel);
    }

    public boolean isRootEnabled() {
        return sp.getBoolean(K_ROOT, true);
    }

    public boolean isConfirmActions() {
        return sp.getBoolean(K_CONFIRM, true);
    }

    /** Max agent loop steps; 0 means unlimited (run until the task is done or the user stops). */
    public int getMaxSteps() {
        return clamp(sp.getInt(K_STEPS, 0), 0, 500);
    }

    public void saveConfig(String provider, String apiKey, String baseUrl, String model,
                           boolean rootEnabled, boolean confirmActions, int maxSteps) {
        sp.edit()
                .putString(K_PROVIDER, provider)
                .putString(K_API_KEY, apiKey == null ? "" : apiKey.trim())
                .putString(K_BASE_URL, normalizeBaseUrl(baseUrl))
                .putString(K_MODEL, model == null ? "" : model.trim())
                .putBoolean(K_ROOT, rootEnabled)
                .putBoolean(K_CONFIRM, confirmActions)
                .putInt(K_STEPS, clamp(maxSteps, 0, 500))
                .apply();
    }

    /** Configured if there is an API key, or the endpoint works without one (keyless/local). */
    public boolean isConfigured() {
        return !getApiKey().trim().isEmpty() || isKeylessUrl(getBaseUrl());
    }

    /** Endpoints that need no API key: local servers and Pollinations' free anonymous tier. */
    public static boolean isKeylessUrl(String url) {
        if (url == null) return false;
        try {
            String host = Uri.parse(url.trim()).getHost();
            if (host == null) return false;
            host = host.toLowerCase(Locale.US);
            if (host.equals("text.pollinations.ai")) return true;
            if (host.equals("api.llm7.io")) return true;
            boolean local = host.equals("localhost") || host.equals("127.0.0.1") || host.equals("::1")
                    || host.equals("10.0.2.2") || host.endsWith(".local");
            if (!local) return false;
            // FreeLLMAPI's local server on port 8080 requires its own Unified API Key
            int port = -1;
            try { port = Uri.parse(url.trim()).getPort(); } catch (Exception ignored) { }
            return port != 8080;
        } catch (Exception e) {
            return false;
        }
    }

    /** Kept for backwards compatibility with earlier code paths. */
    public static boolean isLocalUrl(String url) {
        return isKeylessUrl(url);
    }

    public static String normalizeBaseUrl(String raw) {
        String b = raw == null ? "" : raw.trim();
        while (b.endsWith("/")) b = b.substring(0, b.length() - 1);
        if (b.endsWith("/chat/completions")) {
            b = b.substring(0, b.length() - "/chat/completions".length());
        }
        return b;
    }

    /** Label shown on provider chips, e.g. "Pollinations · no key", "Gemini Free · free". */
    public static String chipLabel(Provider p) {
        if (p.keyless) return p.name + " · no key";
        if (p.freeTier && !p.name.toLowerCase(Locale.US).contains("free")) return p.name + " · free";
        return p.name;
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
