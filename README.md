# RASVEX AI Agent

**V4Z RASHED** · Root-enabled, on-device AI agent for Android — chat with any OpenAI-compatible model and let it actually *do* things on your phone.

> বাংলা ডকুমেন্টেশন: [README_BN.md](README_BN.md)

---

## Features

- **Agentic tool use** — the model calls tools, sees the results, and keeps going until the task is done (unlimited steps by default; Stop button always available).
- **Attach any file (`+` button)** — pick one or multiple files of any type (APK, TXT, JSON, images, archives…) from the system file picker. They are copied to the app cache and passed to the agent by absolute path; the agent inspects/processes them with shell/file tools (APKs via `apktool` / `aapt2` / `apksigner`). Tap the attachment bar to clear.
- **Bangla / Banglish native** — understands Bangla (বাংলা) and Banglish requests and replies in Bangla when you write Bangla/Banglish; English stays English.
- **Self-update (`self_update` tool)** — checks the latest GitHub release of `v4zrashd/RASVEX`, downloads the new APK and installs it over itself with root (`pm install -r`) then reopens. Just say “নিজেকে আপডেট করো” / “update yourself”. Needs root mode.
- **APK modding workflow** — in root mode Termux tools (`apktool`, `aapt2`, `apksigner`, `zip`, `unzip`, `java`, `keytool`, `python3`) are on `PATH` for `run_shell`; finished files are saved to `/sdcard/Download/`.
- **Root shell (`run_shell`)** — executes commands through `su` when root is available (falls back to normal shell). Every shell/write action asks **Allow / Deny** by default (can be turned off in Settings).
- **File tools** — `read_file`, `write_file`, `list_files` on `/sdcard`, Termux home (`~/`) or any path.
- **Web fetch (`web_fetch`)** — pulls any HTTP(S) page/API and converts HTML to readable text.
- **Device info (`device_info`)** — battery, RAM, storage, network, IPs, uptime, root status.
- **Many providers, free-first** — keyless public endpoints work out of the box; free tiers and paid providers supported; custom OpenAI-compatible Base URL for anything else.
- **Model picker** — `FETCH MODELS` lists live models from the configured endpoint; on OpenRouter it filters to free (`:free` / $0) models.
- **Rate-limit auto-retry** — on HTTP 402/429 the agent reads `Retry-After` / `retry_after` and automatically retries (up to 2 times, max 90 s wait) with a `NOTICE` card in chat.
- **Typewriter chat UI** — assistant replies type out character-by-character with a `▍` cursor (Unicode/Bangla combining marks stay intact), and an animated `● ● ●` bubble shows while the model is thinking.
- **Premium Black + Neon Red theme** — animated RASVEX “R” logo, tool cards (tap for full output), status badges (`READY` / `WORKING` / `SETUP`, `ROOT ✓`).
- **Zero AndroidX / Material dependencies** — pure Java + XML + framework views, ~230 KB APK, minSdk 23, targetSdk 34.

---

## Free models / providers

| Provider | Key needed | Default model | Notes |
|---|---|---|---|
| **Pollinations** (default) | No | `openai-fast` | Keyless & free; anonymous tier is rate-limited (1 reply / 45 s per network). Auto-retry built in. |
| **LLM7 (no key)** | No | `gpt-oss:20b` | Keyless free endpoint (`api.llm7.io`) with tool calling; rate-limited, auto-retry built in. |
| **FreeLLMAPI (LAN)** | Yes — its own Unified API Key | `ovh:Qwen3.8-27B` | Use the **FreeLLMAPI** app's local server (`http://127.0.0.1:8080/v1`). Start its LAN server → copy the Unified API Key from its *Server* tab → paste in RASVEX → **FETCH MODELS**. Many free providers behind one local key. |
| **OpenRouter Free** | Yes (free OpenRouter key) | `z-ai/glm-5.3:free` | **FETCH MODELS** lists live `:free` / $0 models. |
| **Gemini Free** | Yes (Google AI Studio key) | `gemini-2.5-flash` | Free tier quota. |
| **Groq Free** | Yes (Groq key) | `llama-3.3-70b-versatile` | Free tier, very fast. |
| **Mistral Free** | Yes (Mistral key) | `mistral-small-latest` | “Experiment for free” plan. |
| **Cerebras Free** | Yes (Cerebras key) | `gpt-oss-120b` | Free tier. |
| **GitHub Models** | Yes (GitHub PAT) | `openai/gpt-4o-mini` | Free, rate-limited. |
| **Ollama (Local)** | No | `llama3.1` | Fully offline & unlimited if you run Ollama on `127.0.0.1:11434`. |
| **OpenAI / DeepSeek** | Yes (paid) | — | Paid options. |
| **Custom** | Depends | — | Any OpenAI-compatible endpoint (LM Studio, vLLM, etc.). |

> **Honest note:** no cloud “free” API is truly unlimited — free tiers have rate limits or quotas. RASVEX makes the most of them with auto-retry, multiple free providers and a live model picker; for literally unlimited use, run a local model (Ollama) or route through the FreeLLMAPI local server.

### How to configure
1. Tap the **settings** icon (top-right).
2. Pick a provider chip (keyless providers need no key; for others paste your API key).
3. Tap **FETCH MODELS** and choose a model (or type one).
4. Tap **TEST CONNECTION** to verify, then **Save**.
5. Type your request in the chat box and send. Tool calls appear as cards — tap a card to read the full output.

---

## Install

- **GitHub Releases:** download the signed APK `RASVEX-AI-Agent.apk` from the [Releases](../../releases) page.
- **From this phone (root):**
  ```bash
  su -c "cp app/build/outputs/apk/RASVEX-AI-Agent.apk /data/local/tmp/ && pm install -r /data/local/tmp/RASVEX-AI-Agent.apk"
  ```
- A copy is also placed at `/storage/emulated/0/Download/RASVEX-AI-Agent.apk` after building.

Package: `com.rashd.rasvex` · minSdk 23 · targetSdk 34 · compileSdk 36

---

## Build from source

### Termux manual pipeline (what this project ships with)
Requirements: `aapt2`, JDK (`javac`, `keytool`), `d8`, `apksigner`, `zip`, `python3` and Android’s `android.jar` (API 36) at `$HOME/android-sdk/platforms/android-36/android.jar`.

```bash
cd /storage/emulated/0/AppProjects/RASVEX
bash build.sh
```

What `build.sh` does:
1. Patches the manifest with `package="com.rashd.rasvex"`.
2. `aapt2 compile` → `aapt2 link` (generates `R.java`, links resources).
3. `javac --release 11` against `android.jar`.
4. `d8 --release` → `classes.dex`.
5. Adds the dex, aligns the APK with `scripts/zipalign.py` (uncompressed `resources.arsc`, 4-byte alignment).
6. Signs with `apksigner` (v1+v2+v3) using `$HOME/.android/rasvex-release.jks` and verifies the signature.

If `android.jar` is missing:
```bash
curl -LO https://dl.google.com/android/repository/platform-36_r02.zip
unzip -p platform-36_r02.zip android-36/android.jar > "$HOME/android-sdk/platforms/android-36/android.jar"
```

Signing keystore: created automatically on first build at `$HOME/.android/rasvex-release.jks` (not stored in the repo). Override with `RASVEX_KEYSTORE`, `RASVEX_KS_PASS`, `RASVEX_KS_ALIAS`.

### Gradle (optional)
`build.gradle`, `settings.gradle`, `app/build.gradle` are included for Android Studio / AGP 8.13 with SDK 36. On this phone the manual pipeline is used because the full SDK is not installed.

---

## Project structure

```
app/src/main/
  AndroidManifest.xml
  java/com/rashd/rasvex/
    MainActivity.java      UI wiring, chat list, typewriter animation, confirmations
    AgentEngine.java       Agent loop: model call → tool execution → repeat
    ToolExecutor.java      run_shell, read_file, write_file, list_files, web_fetch, device_info
    ApiClient.java         OpenAI-compatible HTTP client, model listing, retry-after parsing
    Prefs.java             Settings + provider presets
    RootShell.java         su / shell execution with timeout
    DeviceInfo.java        Battery/RAM/storage/network diagnostics
    SettingsDialog.java    Provider chips, API key, model picker, connection test
    ChatAdapter.java       Chat bubbles, tool cards, error cards
    ChatItem.java          Chat item model
    ui/AnimatedLogoView.java
  res/                     Layouts, drawables, colors, styles, launcher icons
build.sh                   Manual Termux APK build script
scripts/
  make_icons.py            Launcher icon generator (PIL)
  zipalign.py              Pure-Python zipalign
  mock_api_server.py       Local mock OpenAI-compatible server for testing tool flow
```

---

## Security & privacy

- API keys are stored only in the app’s private SharedPreferences and sent directly to the Base URL you configure — there is no intermediate server.
- `allowBackup="false"` so keys are not included in backups.
- Shell and file-write tool calls require **Allow / Deny** confirmation by default (disable in Settings → *Confirm actions*).
- `usesCleartextTraffic="true"` is enabled only to support local HTTP endpoints (Ollama / LM Studio / FreeLLMAPI); remote providers use HTTPS.
- The system prompt instructs the agent never to run destructive commands unless explicitly asked.

---

## Credits

**RASVEX / V4Z RASHED** — [github.com/v4zrashd](https://github.com/v4zrashd)
