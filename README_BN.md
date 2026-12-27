# RASVEX AI Agent (V4Z RASHED)

রুটেড অ্যান্ড্রয়েড ফোনের জন্য অন-ডিভাইস AI এজেন্ট অ্যাপ। API key দিয়ে যেকোনো OpenAI-compatible মডেল চলবে, আর **ফ্রি মডেল/প্রোভাইডার** বিল্ট-ইন আছে — ডিফল্ট হিসেবে কোনো key ছাড়াই Pollinations দিয়ে কাজ করে।

## ফ্রি মডেল ও প্রোভাইডার (Settings → Provider chips)

| Provider | Key লাগবে? | ডিফল্ট মডেল | নোট |
|---|---|---|---|
| **Pollinations** (ডিফল্ট) | না | `openai-fast` | সম্পূর্ণ keyless, ফ্রি; প্রতি ৪৫ সেকেন্ডে ১ রিপ্লাই (rate limit); অটো-রিট্রাই বিল্ট-ইন |
| **LLM7 (no key)** | না | `gpt-oss:20b` | keyless ফ্রি এন্ডপয়েন্ট (api.llm7.io), টুল কলিং সাপোর্ট; রেট লিমিটে অটো-রিট্রাই |
| **FreeLLMAPI (LAN)** | হ্যাঁ (FreeLLMAPI অ্যাপের Unified API Key) | `ovh:Qwen3.8-27B` | ফোনে ইনস্টল করা **FreeLLMAPI** অ্যাপের লোকাল সার্ভার (`http://127.0.0.1:8080/v1`) — অনেক ফ্রি প্রোভাইডার একসাথে, FETCH MODELS দিয়ে সব মডেল লিস্ট |
| **OpenRouter Free** | হ্যাঁ (ফ্রি OpenRouter key) | `z-ai/glm-5.3:free` | শুধু `:free` মডেল; **FETCH MODELS** চাপলে লাইভ ফ্রি মডেল লিস্ট আসে |
| **Gemini Free** | হ্যাঁ (Google AI Studio key) | `gemini-2.5-flash` | ফ্রি টিয়ার কোটা |
| **Groq Free** | হ্যাঁ (Groq key) | `llama-3.3-70b-versatile` | ফ্রি টিয়ার, খুব ফাস্ট |
| **Mistral Free** | হ্যাঁ (Mistral key) | `mistral-small-latest` | "Experiment for free" প্ল্যান |
| **Cerebras Free** | হ্যাঁ (Cerebras key) | `gpt-oss-120b` | ফ্রি টিয়ার |
| **GitHub Models** | হ্যাঁ (GitHub PAT) | `openai/gpt-4o-mini` | ফ্রি, rate-limited |
| **Ollama (Local)** | না | `llama3.1` | নিজের ফোন/PC-তে Ollama চললে সম্পূর্ণ আনলিমিটেড ও অফলাইন |
| OpenAI / DeepSeek | হ্যাঁ (পেইড) | — | পেইড অপশন |
| Custom | আপনার সেটআপ | — | যেকোনো OpenAI-compatible base URL |

> **সত্যি কথা:** দুনিয়ার কোনো ফ্রি API সার্ভিস আসলে "আনলিমিটেড" না — ফ্রি টিয়ারে rate limit/quota থাকে (যেমন OpenRouter free-এর দৈনিক লিমিট, Pollinations-এর rate limit)। তাই:
> - বেশি ফ্রি ব্যবহারের জন্য একাধিক ফ্রি প্রোভাইডারের key সেটিংসে বদলে বদলে ব্যবহার করুন, অথবা
> - **Ollama (Local)** ব্যবহার করুন — নিজের ডিভাইসে মডেল চললে কোনো লিমিট নেই।
> - কোনো মডেলে 429/limit error এলে RASVEX নিজে থেকেই `Retry-After` অনুযায়ী (সর্বোচ্চ ৯০ সেকেন্ড, ২ বার) অটো-রিট্রাই করে — চ্যাটে `NOTICE` কার্ড দেখাবে; Settings থেকে অন্য ফ্রি মডেল/প্রোভাইডারও সিলেক্ট করা যায়।
> - ফোনে **FreeLLMAPI** অ্যাপ (v1.2.0, `co.freellmapi.app`) থাকলে সেটির LAN Server চালু করুন (port 8080), Server tab-এর **Unified API Key** কপি করুন, RASVEX Settings → **FreeLLMAPI (LAN)** → key পেস্ট → **FETCH MODELS** → মডেল সিলেক্ট → Save। এতে একটি লোকাল key দিয়েই অনেক ফ্রি প্রোভাইডারের মডেল পাওয়া যায় (লোকালhost, তাই ডেটা ফোনের বাইরে যায় না)।
> - Pollinations-এর মেসেজ অনুযায়ী তাদের নিজের API key নিলে রিপ্লাই লিমিট তুলে যায় (enter.pollinations.ai)।

### ফ্রি মডেল লিস্ট কীভাবে দেখবেন
1. Settings খুলুন (উপরের ডানদিকে গিয়ার আইকন)।
2. Provider হিসেবে **OpenRouter Free** সিলেক্ট করুন (key না দিলেও চলে)।
3. **FETCH MODELS** চাপুন — OpenRouter-এর লাইভ `/models` থেকে শুধু ফ্রি (`:free` / $0) মডেলগুলো এনে লিস্ট দেখাবে; ট্যাপ করলেই মডেল সেট।
4. **TEST CONNECTION** চেপে key+URL+model ঠিক আছে কিনা দেখুন, তারপর **Save**।

## এজেন্ট কী কী করতে পারে
- **যেকোনো ফাইল attach (`+` বাটন)** — সিস্টেম ফাইল পিকার থেকে এক বা একাধিক ফাইল (APK, TXT, JSON, ছবি, zip…) বেছে নিন। ফাইলগুলো অ্যাপ ক্যাশে কপি হয়ে এজেন্টকে absolute path সহ পাঠানো হয়; এজেন্ট শেল/ফাইল টুল দিয়ে বিশ্লেষণ বা প্রসেস করে (APK হলে `apktool` / `aapt2` / `apksigner`)। উপরের অ্যাটাচমেন্ট বার ট্যাপ করলে ক্লিয়ার হয়।
- **বাংলা / Banglish** — বাংলা বা Banglish-এ লিখলে এজেন্ট বাংলায় বুঝে বাংলাতেই উত্তর দেয়; English লিখলে English-এ উত্তর দেয়।
- **self-update** — “নিজেকে আপডেট করো” / “update yourself” বললে এজেন্ট GitHub (`v4zrashd/RASVEX`)-এর সর্বশেষ release APK ডাউনলোড করে root দিয়ে নিজের উপর install (`pm install -r`) করে আবার নিজে থেকেই খুলে যায়। root mode লাগবে।
- **APK mod** — root mode-এ `run_shell`-এ Termux টুল (`apktool`, `aapt2`, `apksigner`, `zip`, `unzip`, `java`, `keytool`, `python3`) PATH-এ থাকে; কাজ শেষে ফাইল `/sdcard/Download/`-এ সেভ করে।
- **run_shell** — `su` দিয়ে রুট কমান্ড (Root চালু থাকলে), নাহলে সাধারণ শেল। প্রতিটা কমান্ডের আগে Allow/Deny ডায়ালগ (Settings থেকে বন্ধ করা যায়)।
- **read_file / write_file / list_files** — `/sdcard`, Termux home (`~/`), যেকোনো পাথ পড়া/লেখা/লিস্ট করা।
- **web_fetch** — যেকোনো HTTP(S) পেজ/API এনে টেক্সট দেয় (HTML → text)।
- **device_info** — ব্যাটারি, RAM, স্টোরেজ, নেটওয়ার্ক, IP, রুট স্ট্যাটাস ইত্যাদি।
- মাল্টি-স্টেপ এজেন্ট লুপ — ডিফল্টে **আনলিমিটেড** (যতক্ষণ না কাজ শেষ হয় ততক্ষণ চলবে, Settings-এ ০ = unlimited), Stop বাটন দিয়ে যেকোনো সময় থামানো যায়, New Chat বাটন দিয়ে হিস্ট্রি রিসেট। প্রতিটা টুল স্টেপ চ্যাটে কার্ড আকারে দেখা যায় (ট্যাপ করলে পুরো আউটপুট)।

## UI
- Premium Black + Neon Red (RASVEX / V4Z RASHED), অ্যানিমেটেড R লোগো, চ্যাট বাবল, টুল কার্ড (ট্যাপ করলে পুরো আউটপুট), হেডারে `ROOT ✓` ও `READY/WORKING/SETUP` ব্যাজ, মডেল/হোস্ট স্ট্রিপ।
- **টাইপিং অ্যানিমেশন:** মডেলের রিপ্লাই টাইপরাইটার স্টাইলে অক্ষর ধরে ধরে আসে (বাংলা যুক্তাক্ষর/মাত্রা না ভেঙে, শেষে কার্সর `▍` ঝিকমিক করে); মডেলের উত্তরের অপেক্ষায় চ্যাটে অ্যানিমেটেড `● ● ●` টাইপিং বাবল দেখায়। নতুন মেসেজ পাঠালে/Stop চাপলে চলমান অ্যানিমেশন সাথে সাথে সম্পূর্ণ হয়ে যায়।

## বিল্ড (Termux, এই প্রজেক্টে যেভাবে বানানো হয়েছে)
```bash
cd /storage/emulated/0/AppProjects/RASVEX
bash build.sh
```
- আউটপুট APK: `app/build/outputs/apk/RASVEX-AI-Agent.apk`
- দরকার: `aapt2`, `javac` (JDK 17/21), `d8`, `apksigner`, `keytool`, `python3` এবং `android.jar` (`$HOME/android-sdk/platforms/android-36/android.jar`)।
- `android.jar` নেই হলে: https://dl.google.com/android/repository/platform-36_r02.zip → `android-36/android.jar` এক্সট্রাক্ট করুন।
- সাইনিং কী: `$HOME/.android/rasvex-release.jks` (প্রজেক্টের ভেতরে রাখা হয়নি)। পাসওয়ার্ড বদলাতে `RASVEX_KS_PASS=... bash build.sh`.
- এই ফোনে ইনস্টল করতে:
```bash
su -c "cp app/build/outputs/apk/RASVEX-AI-Agent.apk /data/local/tmp/ && pm install -r /data/local/tmp/RASVEX-AI-Agent.apk"
```
- Gradle ফাইল (`build.gradle`, `settings.gradle`, `app/build.gradle`) Android Studio/AGP 8.13 + SDK থাকলে ব্যবহারের জন্য রাখা আছে (`bash ./gradlew assembleDebug`)। বর্তমান ফোনে full SDK না থাকায় ম্যানুয়াল `build.sh` পথ ব্যবহার করা হয়েছে।

## টেস্টিং
- `scripts/mock_api_server.py` — লোকাল মক OpenAI-compatible সার্ভার (`127.0.0.1:11434`, Ollama প্রিসেটের URL)। ফ্রি key ছাড়া টুল-কলিং ফ্লো টেস্ট করার জন্য।
- `scripts/make_icons.py` — লঞ্চার আইকন জেনারেটর।
- `scripts/zipalign.py` — পিওর-পাইথন zipalign (uncompressed entry align + `resources.arsc` uncompressed)।

## সিকিউরিটি
- API key শুধু অ্যাপের প্রাইভেট SharedPreferences-এ থাকে, সরাসরি আপনার দেওয়া base URL-এ পাঠানো হয়; কোনো মিডলসার্ভার নেই।
- `usesCleartextTraffic="true"` শুধু লোকাল HTTP (Ollama/LM Studio) সাপোর্টের জন্য; রিমোট প্রোভাইডার সবই HTTPS।
- রুট কমান্ড ও ফাইল রাইটের আগে Allow/Deny কনফার্মেশন ডিফল্টে চালু; Settings থেকে বন্ধ করা যায়।
- `allowBackup="false"` — key ব্যাকআপে যায় না।

— RASVEX / V4Z RASHED
