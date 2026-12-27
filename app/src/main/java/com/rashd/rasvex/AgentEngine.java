package com.rashd.rasvex;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * The agent loop: sends the conversation to an OpenAI-compatible chat completions API,
 * executes requested tools on the device, feeds results back, and repeats until the
 * model produces a final answer (or max steps / cancellation).
 */
public class AgentEngine {

    public interface Listener {
        void onToolStart(String name, String summary);

        void onToolResult(String name, String summary, String result);

        void onAssistantMessage(String text);

        void onError(String message);

        void onNotice(String message);

        void onStateChanged(boolean running);
    }

    private static final int MAX_HISTORY = 60;

    private final Context ctx;
    private final Prefs prefs;
    private final Listener listener;
    private final ToolExecutor.Confirmer confirmer;
    private final ToolExecutor tools;
    private final ApiClient api = new ApiClient();
    private final ExecutorService exec = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<JSONObject> history = new ArrayList<>();
    private final Object lock = new Object();
    private final AtomicBoolean cancelled = new AtomicBoolean(false);
    private volatile boolean running = false;

    public AgentEngine(Context context, Prefs prefs, Listener listener, ToolExecutor.Confirmer confirmer) {
        this.ctx = context.getApplicationContext();
        this.prefs = prefs;
        this.listener = listener;
        this.confirmer = confirmer;
        this.tools = new ToolExecutor(this.ctx, prefs);
    }

    public boolean isRunning() {
        return running;
    }

    public void send(final String userText) {
        if (running) return;
        running = true;
        cancelled.set(false);
        post(new Runnable() {
            @Override
            public void run() {
                listener.onStateChanged(true);
            }
        });
        exec.execute(new Runnable() {
            @Override
            public void run() {
                runAgent(userText);
            }
        });
    }

    public void cancel() {
        cancelled.set(true);
        api.cancelCurrent();
    }

    public void clearHistory() {
        synchronized (lock) {
            history.clear();
        }
    }

    public void shutdown() {
        cancel();
        exec.shutdownNow();
    }

    private void runAgent(String userText) {
        try {
            JSONArray msgs = new JSONArray();
            msgs.put(new JSONObject().put("role", "system").put("content", buildSystemPrompt()));
            synchronized (lock) {
                history.add(new JSONObject().put("role", "user").put("content", userText));
                trimHistoryLocked();
                for (JSONObject m : history) msgs.put(m);
            }

            JSONArray toolsJson = ToolExecutor.toolDefinitions();
            final int maxSteps = prefs.getMaxSteps();
            // 0 = unlimited: keep going until the task is done or the user presses Stop.
            // A very high safety ceiling guards against runaway API loops.
            final int stepLimit = maxSteps <= 0 ? 500 : maxSteps;

            for (int step = 0; step < stepLimit; step++) {
                if (cancelled.get()) {
                    emitNotice("Stopped.");
                    return;
                }
                trimMsgs(msgs);

                ApiClient.ChatResponse resp = null;
                String failure = null;
                int rateRetries = 0;
                while (resp == null) {
                    try {
                        resp = api.chat(prefs.getBaseUrl(), prefs.getApiKey(), prefs.getModel(), msgs, toolsJson);
                    } catch (ApiClient.ApiException e) {
                        boolean rateLimited = e.httpCode == 402 || e.httpCode == 429 || e.retryAfterSeconds > 0;
                        int waitSec = e.retryAfterSeconds > 0 ? e.retryAfterSeconds : (rateLimited ? 20 : 0);
                        if (rateLimited && !cancelled.get() && rateRetries < 2 && waitSec <= 90) {
                            rateRetries++;
                            emitNoticeCard("⏳ Free-tier limit reached — auto-retrying in " + waitSec
                                    + "s (retry " + rateRetries + " of 2)…\nTip: tap Stop to cancel, or pick another free provider in Settings.");
                            if (!sleepInterruptible(waitSec * 1000L)) break;
                            continue;
                        }
                        failure = e.getMessage() == null ? "API error." : e.getMessage();
                        break;
                    } catch (IOException e) {
                        failure = "Network error: " + (e.getMessage() == null ? e.toString() : e.getMessage());
                        break;
                    } catch (Exception e) {
                        failure = "API error: " + (e.getMessage() == null ? e.toString() : e.getMessage());
                        break;
                    }
                }
                if (cancelled.get()) {
                    emitNotice("Stopped.");
                    return;
                }
                if (resp == null) {
                    emitError(failure == null ? "API error." : failure);
                    return;
                }

                if (cancelled.get()) {
                    emitNotice("Stopped.");
                    return;
                }

                JSONObject assistantMsg = new JSONObject();
                assistantMsg.put("role", "assistant");
                if (resp.content == null || resp.content.isEmpty()) assistantMsg.put("content", JSONObject.NULL);
                else assistantMsg.put("content", resp.content);

                if (!resp.toolCalls.isEmpty()) {
                    JSONArray tcs = new JSONArray();
                    for (ApiClient.ToolCall tc : resp.toolCalls) {
                        JSONObject fn = new JSONObject();
                        fn.put("name", tc.name);
                        fn.put("arguments", tc.arguments);
                        JSONObject t = new JSONObject();
                        t.put("id", tc.id);
                        t.put("type", "function");
                        t.put("function", fn);
                        tcs.put(t);
                    }
                    assistantMsg.put("tool_calls", tcs);
                }

                synchronized (lock) {
                    history.add(assistantMsg);
                    trimHistoryLocked();
                }
                msgs.put(assistantMsg);

                if (resp.toolCalls.isEmpty()) {
                    String text = (resp.content == null || resp.content.trim().isEmpty())
                            ? "(No text response from the model.)" : resp.content.trim();
                    emitAssistant(text);
                    return;
                }

                for (final ApiClient.ToolCall tc : resp.toolCalls) {
                    if (cancelled.get()) {
                        emitNotice("Stopped.");
                        return;
                    }
                    final String summary = ToolExecutor.summarize(tc.name, tc.arguments);
                    post(new Runnable() {
                        @Override
                        public void run() {
                            listener.onToolStart(tc.name, summary);
                        }
                    });

                    String result;
                    try {
                        result = tools.execute(tc.name, tc.arguments, confirmer);
                    } catch (Exception e) {
                        result = "Tool error: " + e.getMessage();
                    }
                    if (result == null) result = "";
                    final String finalResult = result;

                    // The user may have pressed Stop while a confirmation dialog was open.
                    if (cancelled.get()) {
                        post(new Runnable() {
                            @Override
                            public void run() {
                                listener.onToolResult(tc.name, summary, "Stopped by user.");
                            }
                        });
                        emitNotice("Stopped.");
                        return;
                    }

                    post(new Runnable() {
                        @Override
                        public void run() {
                            listener.onToolResult(tc.name, summary, finalResult);
                        }
                    });

                    JSONObject toolMsg = new JSONObject();
                    toolMsg.put("role", "tool");
                    toolMsg.put("tool_call_id", tc.id);
                    toolMsg.put("name", tc.name);
                    toolMsg.put("content", ToolExecutor.clampOutput(finalResult, 6000));
                    synchronized (lock) {
                        history.add(toolMsg);
                        trimHistoryLocked();
                    }
                    msgs.put(toolMsg);
                }
            }

            if (cancelled.get()) emitNotice("Stopped.");
            else if (maxSteps <= 0) emitNotice("Safety limit reached (" + stepLimit + " steps). Send \"continue\" to keep going.");
            else emitNotice("Reached the max agent steps (" + maxSteps + "). Send \"continue\" if you want me to keep going.");
        } catch (Exception e) {
            if (!cancelled.get()) {
                emitError("Agent error: " + (e.getMessage() == null ? e.toString() : e.getMessage()));
            }
        } finally {
            running = false;
            post(new Runnable() {
                @Override
                public void run() {
                    listener.onStateChanged(false);
                }
            });
        }
    }

    private void trimHistoryLocked() {
        while (history.size() > MAX_HISTORY) history.remove(0);
        while (!history.isEmpty() && "tool".equals(history.get(0).optString("role"))) history.remove(0);
    }

    /** Same trimming for the outgoing request array, where index 0 is the system prompt. */
    private void trimMsgs(JSONArray msgs) {
        while (msgs.length() > MAX_HISTORY + 1) msgs.remove(1);
        while (msgs.length() > 1) {
            JSONObject first = msgs.optJSONObject(1);
            if (first == null || !"tool".equals(first.optString("role"))) break;
            msgs.remove(1);
        }
    }

    private String buildSystemPrompt() {
        String now = new SimpleDateFormat("yyyy-MM-dd HH:mm z", Locale.US).format(new Date());
        boolean rootAvail = RootShell.isRootAvailable();
        String rootLine;
        if (rootAvail && prefs.isRootEnabled()) {
            rootLine = "Root is AVAILABLE and ENABLED: run_shell executes as uid 0 via su, and file tools use root when needed.";
        } else if (rootAvail) {
            rootLine = "Root is available on the device but DISABLED in app settings: run_shell runs as the normal app user.";
        } else {
            rootLine = "Root is NOT available (su failed): run_shell runs as the normal app user.";
        }
        return "You are RASVEX, an autonomous AI agent running inside an Android app on the user's phone (V4Z RASHED build).\n\n"
                + "Device: " + DeviceInfo.basic(ctx) + "\n"
                + rootLine + "\n"
                + "Current date/time: " + now + "\n\n"
                + "You can act on the device with the provided tools:\n"
                + "- run_shell: run shell commands on the device. In root mode Termux tools (apktool, aapt2, apksigner, zip, unzip, java, keytool, python3) are ALREADY on PATH — call them directly; never search the filesystem for them and never run 'find /' (it is very slow).\n"
                + "- read_file, write_file, list_files: work with files\n"
                + "- web_fetch: fetch HTTP(S) pages and APIs\n"
                + "- device_info: live battery, RAM, storage, network and IP diagnostics\n"
                + "- self_update: download and install the latest RASVEX release from GitHub (self-update)\n\n"
                + "Language:\n"
                + "- The user may write in Bangla (বাংলা), Banglish (Bengali written with English letters, e.g. 'ki obostha', 'file ta pathao', 'ei apk ta mod koro', 'amar jonno eta koro'), or English.\n"
                + "- ALWAYS understand Bangla and Banglish; never say you cannot understand them. Infer the intended meaning of Banglish from context.\n"
                + "- Reply in Bangla (Bengali script) when the user writes Bangla or Banglish, and in English when the user writes English. This applies to the final answer even if tool output is in English. Keep tool names, commands and code as-is.\n\n"
                + "Attached files:\n"
                + "- The user can attach any file with the + button. Attachments are copied to "
                + ctx.getCacheDir().getAbsolutePath() + "/attachments/ and their absolute paths are listed in the user's message.\n"
                + "- Use run_shell / read_file / list_files with those paths. For APK files never use read_file (binary) — use shell tools such as 'apktool d', 'aapt2 dump badging', 'unzip -l', 'apktool b', and sign with 'apksigner sign'.\n"
                + "- A .apks / .apkm / .xapk file is a zip bundle of split APKs: unzip it, inspect base.apk (aapt2 dump badging) or rebuild it. A plain .apk is handled directly.\n"
                + "- Check tool availability with 'command -v apktool' (fast); never with 'find /'.\n"
                + "- If zipalign is available use it; otherwise skipping alignment is fine (signed APKs still install).\n"
                + "- If the user asks to 'send the APK/file in chat' or 'amar kache pathao', save the final file in /sdcard/Download/ and give its full path (the user can attach/send it from there).\n"
                + "- 'mood/mod koro' for an APK means modify it: decode with apktool, apply the requested change, rebuild, sign (use the RASVEX debug keystore or create one with keytool), then save the result to /sdcard/Download/.\n\n"
                + "Self-update:\n"
                + "- If the user asks you to update yourself (e.g. 'nijeke update koro', 'update yourself', 'notun version dao'), call self_update.\n\n"
                + "How to behave:\n"
                + "- When the user asks you to do something on the device, actually do it with tools instead of only explaining. Chain as many tool calls as needed and keep working until the task is completely finished — never stop early to ask the user to say 'continue' when you can still make progress.\n"
                + "- Read tool output and errors carefully and adapt if something fails.\n"
                + "- Never run destructive commands (factory reset, wiping storage, deleting user data or system files) unless the user explicitly asks for that exact action.\n"
                + "- File paths: /sdcard is shared storage; ~/ maps to /data/data/com.termux/files/home (Termux) when present.\n"
                + "- Tool output is shown to the user as compact cards; do not repeat huge outputs verbatim — summarize the key results.\n"
                + "- Be concise, direct and helpful. When the task is complete, give a short summary of what you did and the result.";
    }

    private void emitAssistant(final String text) {
        post(new Runnable() {
            @Override
            public void run() {
                listener.onAssistantMessage(text);
            }
        });
    }

    private void emitNotice(final String text) {
        post(new Runnable() {
            @Override
            public void run() {
                listener.onAssistantMessage(text);
            }
        });
    }

    private boolean sleepInterruptible(long millis) {
        long end = System.currentTimeMillis() + millis;
        while (System.currentTimeMillis() < end) {
            if (cancelled.get()) return false;
            try {
                Thread.sleep(Math.min(250L, Math.max(1L, end - System.currentTimeMillis())));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        return !cancelled.get();
    }

    private void emitNoticeCard(final String text) {
        post(new Runnable() {
            @Override
            public void run() {
                listener.onNotice(text);
            }
        });
    }

    private void emitError(final String text) {
        post(new Runnable() {
            @Override
            public void run() {
                listener.onError(text);
            }
        });
    }

    private void post(Runnable r) {
        main.post(r);
    }
}
