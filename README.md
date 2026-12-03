<div align="center">

# 🎙️ Whisper Live for Android

**Offline speech-to-text on your phone: live transcription, audio-file transcription, meeting recording and a floating dictation microphone, all powered by whisper.cpp. No cloud, no account, no root.**

[![Release](https://img.shields.io/github/v/release/ELECTRO-GAMMA/whisper-android?style=for-the-badge&label=release)](https://github.com/ELECTRO-GAMMA/whisper-android/releases)
[![Downloads](https://img.shields.io/github/downloads/ELECTRO-GAMMA/whisper-android/total?style=for-the-badge)](https://github.com/ELECTRO-GAMMA/whisper-android/releases)
![Platform](https://img.shields.io/badge/Android-8.0%2B%20(arm64--v8a)-3DDC84?style=for-the-badge&logo=android&logoColor=white)
![Language](https://img.shields.io/badge/Kotlin%20%2B%20C%2FC%2B%2B-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white)
![Version](https://img.shields.io/badge/version-4.0-blue?style=for-the-badge)
[![License](https://img.shields.io/github/license/ELECTRO-GAMMA/whisper-android?style=for-the-badge)](LICENSE)

[**⬇️ Download the APK**](https://github.com/ELECTRO-GAMMA/whisper-android/releases) · [Quick start](#-quick-start) · [Build from source](#-build-from-source) · [Troubleshooting](#-troubleshooting)

</div>

---

## 🤔 Why this project

Most dictation and transcription apps send your voice to a server. That is a problem when the audio is private, when you have no signal, or when you do not want another account and subscription.

Whisper Live runs OpenAI's Whisper models **entirely on the phone** (through [whisper.cpp](https://github.com/ggml-org/whisper.cpp)) and solves four everyday problems:

- **"I want to see my words while I talk."** The Live tab shows text in real time. Grey text is still being refined, white text is final.
- **"I have a pile of voice notes and recordings."** Pick many audio files, or use Android's *Share* menu from WhatsApp or a recorder app. Each file is transcribed on the phone.
- **"I want to dictate into any app."** A floating microphone sits on top of every app and keyboard and types the result at your cursor. Your own keyboard is never replaced.
- **"I record meetings."** Recording continues with the screen off, then the audio is transcribed automatically.

The APK contains **no model**, so it stays small. Models live in `Download/WhisperModels`, so they survive uninstalling, reinstalling and rebuilding.

## 📍 Where you can use it

| Situation | How the app helps |
|---|---|
| Lectures, interviews, meetings | Record a *Meeting* (works with the screen off) and get a searchable transcript with timestamps |
| WhatsApp / Telegram-style voice notes | *Share → Whisper Live*, read the text instead of listening |
| Writing messages, emails, notes hands-free | Floating mic types the dictated text into the focused field of any app |
| No internet, roaming, sensitive audio | Everything runs on-device. The only network use is the optional model download |
| Subtitles for a video or audio file | Transcribe the file, then export **SRT** or **VTT** |
| Speaking Arabic, French, Spanish, etc. and reading English | *Translate to English* with a multilingual model |

## ✨ Features

| Tab | What it does |
|---|---|
| **Live** | Real-time transcription from the microphone. Language picker (Auto-detect, English, Arabic, French, Spanish, German, Italian, Portuguese, Dutch, Turkish, Russian, Chinese, Japanese, Korean, Hindi), *Translate to English*, *Speed boost*, Copy and Clear |
| **Files** | Record **voice notes** and **meetings**, pick **many audio files** at once, or receive files from the Android **Share** menu. Long audio is processed in short pieces cut at silences, with progress per file |
| **History** | Every session is saved on the phone: search, filter by type, play the stored audio (tap a line to jump), edit, rename, transcribe again, delete. **Export** as TXT, Markdown, SRT, VTT or JSON, or export the whole history as one JSON file |
| **Dictation** | Floating microphone, **dictionary** (custom words and "sounds like" spellings), **snippets / text replacements**, and an offline rule-based *Polish* (removes "um/uh", fixes spacing and capitals). The app can offer to learn the corrections you make in History |
| **Models** | Download models once from inside the app, or pick any `ggml-*.bin` file yourself. Load or delete models |
| **Monitor** | RAM, CPU and GPU information, live-transcription speed versus real time, a benchmark and a sample transcription |
| **Log** | System information and messages |

Audio import uses Android's built-in decoders (WAV is read directly), so formats such as mp3, m4a/aac, ogg/opus, amr, flac and the audio track of mp4 video work when your phone's decoders support them.

### ❌ Not supported

- **Not on Google Play.** The app requests *All files access* and is meant to be sideloaded as an APK.
- **CPU only.** The native engine is built with the ggml CPU backend. There is no GPU or NPU acceleration. (The Monitor tab can show GPU details, but the model does not use the GPU.)
- **`arm64-v8a` only by default.** 32-bit phones and x86 devices need a rebuild with another ABI (see [ABIs](#build-for-other-cpu-types)).
- **Translation goes to English only.** Whisper cannot translate into other languages. English-only models (`.en`) cannot translate or detect other languages.
- **No live transcription in the background.** Live mode stops when the app goes to the background because Android blocks microphone capture there. Recording a voice note or meeting from the Files tab continues with the screen off.
- **One microphone user at a time.** Stop a recording before dictating.
- **No speaker separation (diarization).**
- **Not an AI text rewriter.** *Polish* is a fixed set of offline rules.
- **Not a keyboard.** Dictation is inserted through an accessibility service and the floating bubble. If no text field is focused, or insertion is off, the text is copied to the clipboard instead.
- **No automated tests.** The project only contains the empty Android template test classes.

## 📱 Requirements

| | |
|---|---|
| **Phone** | Android **8.0 or newer** (`minSdk 26`), 64-bit ARM (`arm64-v8a`) |
| **Storage** | Space for the models you choose. In the in-app catalog: `tiny` ~31 MB (q5_1) to `small` ~466 MB (unquantized) |
| **Permissions** | Microphone, file access, notifications, display over other apps, accessibility (the last two only for the floating mic). See [Permissions](#-permissions-and-why-the-app-needs-them) |
| **Speed** | Depends on your phone and the model. If the status line says *slower than real time*, switch to a smaller model (`tiny`, or a `q5_1` version) |

**Tested devices:** none listed yet. If you try it, please open an issue with your phone, Android version and model.

## 🚀 Quick start

1. Download `WhisperLive-release.apk` from the [Releases page](https://github.com/ELECTRO-GAMMA/whisper-android/releases) and open it on your phone. Allow *install from this source* if Android asks.
2. Open **Whisper Live** → **Models** tab → **Allow file access**. Android 11+ opens the *All files access* screen: enable it for Whisper Live and come back.
3. Tap **Download** on a model. For a first test use `base.en (q5_1)` (~57 MB, English) or `base (q5_1)` (~57 MB, multilingual). It loads automatically when the download finishes.
4. Open the **Live** tab, tap the microphone, allow the microphone permission and speak. Tap the button again to stop.

> **Tip:** if Android says the app was "not installed" while another build is present, that build was signed with a different key. Uninstall it once (your models in `Download/WhisperModels` stay).

## 📖 Step-by-step guides

<details>
<summary><b>Live transcription</b></summary>

1. Load a model (Models tab).
2. Live tab → choose **Language** (or Auto-detect). English-only models (`.en`) always use English. For other languages use a model **without** `.en`.
3. Optional: **Translate to English** (multilingual models only) and **Speed boost**. Speed boost shortens Whisper's audio window to the length actually spoken: much faster, slightly less accurate on very short clips. Turn it off if you see odd words.
4. Tap the microphone and talk. After a short pause, grey text turns white and is kept.
</details>

<details>
<summary><b>Transcribe voice notes, recordings and audio files</b></summary>

- **Record:** Files tab → choose *Voice note* or *Meeting* → tap the microphone. A notification shows the timer and a Stop button. When you stop, the audio is saved and transcribed automatically.
- **Select audio files…** transcribes several files one after another.
- **Share:** in WhatsApp long-press a voice note → Share / Forward → **Whisper Live**. The same works from a file manager or voice recorder, and you can share several files at once. The app opens on the Files tab and shows each transcript as soon as it is finished. A model must be installed. The last used one loads automatically.
- Results can be copied, copied all together, or opened in History.
</details>

<details>
<summary><b>Dictate into any app with the floating microphone</b></summary>

1. Dictation tab → follow the three buttons at the top: **Allow microphone**, **Allow display over other apps**, **Turn on text insertion** (Android Accessibility settings → *Whisper Live text insertion*).
2. On Android 13+ a sideloaded app may show *Restricted setting*. Open **App info → ⋮ → Allow restricted settings**, then try again.
3. Switch on **Show the floating mic**. A bubble now floats over every app. Drag it anywhere. It snaps to the screen edge.
4. **Tap** it, speak, tap **Done** (or the bubble again). The text is typed at the cursor. **Cancel** or the **✕** under the bubble discards it.
5. **Hold** the bubble and **slide onto a row** (a language, *Translate to English*, or *Quick note*), then release to start with that setting.
6. After inserting, a bar offers **Use raw** (puts the unpolished text back) and **Flag** (marks the dictation in History).

The bubble keeps running while you use other apps. After a reboot, or if Android stops it, open Whisper Live once and it comes back.
</details>

<details>
<summary><b>Edit, search and export transcripts</b></summary>

History tab → open an entry to read it as text or with timestamps → **Edit**, rename, **Transcribe again** (for example after adding words to the dictionary or loading a better model) → **Export…** as TXT, Markdown, SRT, VTT or JSON. After you save an edit, the app lists the words you changed and offers to add them to your dictionary.
</details>

**Models are named `ggml-<name>.bin`:** `.en` = English only, `q5_1` = quantized (smaller and faster, slightly less accurate), no `.en` = multilingual. **Updating the app:** install the new APK and open it. It finds the models already in `Download/WhisperModels` and loads the one you used last.

## 🛠️ Troubleshooting

| Problem | Likely cause and fix |
|---|---|
| "App not installed" when updating | The installed build was signed with a different key. Uninstall once (models stay in `Download/WhisperModels`), or sign new builds with the same keystore |
| The Models tab cannot see my models after a reinstall | File access was not granted again. Models tab → **Allow file access** |
| Floating mic switch is greyed out or "Restricted setting" | Android 13+ blocks accessibility for sideloaded apps. App info → ⋮ → **Allow restricted settings**, then enable *Whisper Live text insertion* |
| Text is copied instead of typed | Text insertion is off, or no text field is focused. Tap into a text field first |
| "Slower than real time" | Use a smaller model (`tiny`, `q5_1`), turn on *Speed boost* |
| Wrong language or odd words | Use a model without `.en` and pick the language manually. Turn *Speed boost* off |
| Cannot record in the Files tab or dictate | Only one thing can use the microphone at a time. Stop the other recording |
| Live text stops when I switch apps | Expected: Android blocks microphone capture for apps in the background |
| An audio file is not accepted | Your phone's decoders may not support that format. Convert it to WAV, mp3 or m4a |
| Build fails (see [Build](#-build-from-source)) | Check JDK 17, NDK `25.2.9519653`, Android SDK 34. Re-run the build after a network drop |

## 🖼️ Screenshots and examples

<!-- Add the remaining screenshots to docs/screenshots/ and replace the placeholders below. -->

<div align="center">

| Live transcription | Model manager |
|:--:|:--:|
| <img src="docs/screenshots/live.jpg" width="300" alt="Live tab: real-time transcription with language picker, Translate to English, Speed boost and Save sessions to History"> | <img src="docs/screenshots/models.jpg" width="300" alt="Models tab: models stored in Download/WhisperModels, with Load, Download and Delete buttons"> |

</div>

| Files | History | Dictation + floating mic | Monitor |
|:--:|:--:|:--:|:--:|
| *placeholder: `docs/screenshots/files.png`* | *placeholder: `docs/screenshots/history.png`* | *placeholder: `docs/screenshots/dictation.png`* | *placeholder: `docs/screenshots/monitor.png`* |

Install over USB instead of tapping the file on the phone:

```bash
adb install WhisperLive-release.apk
```

## 🔨 Build from source

The project is a standard Android Studio / Gradle project (Kotlin, Jetpack Compose, JNI/CMake). It must stay inside this repository because the native build reads the whisper.cpp sources from the repository root.

### Requirements

| Tool | Version used by the project |
|---|---|
| JDK | 17 |
| Gradle | 8.2 (downloaded by `./gradlew`) |
| Android Gradle Plugin / Kotlin | 8.1.1 / 1.9.0 |
| Android SDK | Platform 34 (`compileSdk 34`), build-tools 33.0.1 |
| Android NDK | `25.2.9519653` (set in `lib/build.gradle`) |
| CMake | 3.22.1 (from the SDK Manager) |
| Memory | The build runs Gradle with `-Xmx4g` (see `gradle.properties`) |

The first build downloads Gradle dependencies and compiles the native engine, so expect a long first build. This project's build was scripted on Linux. Windows and macOS were not tested.

### Android Studio

1. Open the folder `examples/whisper.android` in Android Studio.
2. In *SDK Manager*, install Android 14 (API 34), NDK `25.2.9519653` and CMake `3.22.1`.
3. Choose the **release** build variant and run on a device, or use **Build → Build APK(s)**.

### Command line

```bash
git clone https://github.com/ELECTRO-GAMMA/whisper-android.git
cd whisper-android/examples/whisper.android

# tell Gradle where the Android SDK is
echo "sdk.dir=$ANDROID_HOME" > local.properties

./gradlew assembleRelease
# APK: app/build/outputs/apk/release/
```

### Sign the release APK

Android only installs an update over an existing app when both APKs use the **same key**. Create a keystore once and keep it (and its password) safe. **Never commit it** (`*.keystore` is already in `.gitignore`).

```bash
keytool -genkeypair -keystore whisperlive.keystore -alias whisperlive \
        -keyalg RSA -keysize 2048 -validity 10000

export WHISPER_KEYSTORE_PATH=/full/path/to/whisperlive.keystore
export WHISPER_KEYSTORE_PASSWORD='your-password'
export WHISPER_KEY_ALIAS=whisperlive
export WHISPER_KEY_PASSWORD='your-password'

./gradlew assembleRelease
```

If these variables are not set, the release build is signed with the debug key so that the project still builds.

### Build for other CPU types

In `lib/build.gradle`, change the `abiFilters` line (`'arm64-v8a'` by default):

- add `'armeabi-v7a'` for very old 32-bit phones
- add `'x86_64'` only for an Android emulator on a PC

Every extra ABI recompiles the native engine and makes the APK larger.

## 🔐 Permissions and why the app needs them

| Permission | Why |
|---|---|
| `RECORD_AUDIO` | Live transcription, recording, dictation |
| `INTERNET` | Only to download models you ask for (from `huggingface.co/ggerganov/whisper.cpp`). The app's Kotlin code contains no other network address |
| `MANAGE_EXTERNAL_STORAGE` (Android 11+) | Read and write the public `Download/WhisperModels` folder so models survive reinstalls |
| `READ/WRITE_EXTERNAL_STORAGE` (Android 8–10 only) | Same, using the classic storage permission |
| `FOREGROUND_SERVICE`, `..._MICROPHONE`, `..._DATA_SYNC` | Keep recording and transcribing with the screen off |
| `POST_NOTIFICATIONS` | Show the recording/transcription notification with its Stop button |
| `WAKE_LOCK` | Keep the CPU running while work is in progress |
| `SYSTEM_ALERT_WINDOW` | Draw the floating microphone over other apps |
| Accessibility service (user enables it) | Insert dictated text into the focused field. It reads only the focused field to place text at the cursor, and the app does not store or send screen content |

**Where your data lives:** transcripts, dictionary and snippets are in a local SQLite database, recordings in the app's private storage. Nothing is uploaded. Note that the manifest enables Android's automatic backup (`allowBackup="true"`) with default rules, so your device's own backup service may include app data.

## 📁 Project structure

```text
whisper-android/
├── examples/whisper.android/      Android Studio / Gradle project
│   ├── app/                       The app (Kotlin, Jetpack Compose), package com.whispercppdemo
│   │   └── src/main/java/com/whispercppdemo/
│   │       ├── ui/                Tabs: Live, Files, History, Dictation, Models, Monitor, Log
│   │       ├── live/              Real-time transcription from the microphone
│   │       ├── engine/ jobs/      One shared model, file queue
│   │       ├── record/ recorder/  Voice-note and meeting recording
│   │       ├── service/           Foreground service (screen-off work)
│   │       ├── overlay/           Floating mic, text insertion, text polish
│   │       ├── audio/             WAV and MediaCodec decoding, resampler, chunk splitter
│   │       ├── data/ text/        SQLite history, dictionary, snippets
│   │       ├── export/            TXT, MD, SRT, VTT, JSON
│   │       ├── models/            Model folder and download catalog
│   │       └── monitor/           RAM, CPU, GPU info
│   └── lib/                       Native bridge: Kotlin API + JNI (jni.c) + CMake
├── src/  include/                 whisper.cpp core
├── ggml/                          ggml tensor library (CPU backend is the one used)
├── cmake/  CMakeLists.txt         Build files read by the native build
├── samples/jfk.wav                Sample used by the Monitor tab
├── docs/screenshots/              README screenshots (live.jpg, models.jpg)
├── LICENSE
├── THIRD_PARTY_NOTICES.md
└── README.md
```

## ℹ️ Status and disclaimer

- Version **4.0** (`versionCode 4`). Built on whisper.cpp commit `79b11911d9d38c4be2fc7dc8b4efeff3324c090f`.
- A personal project that is shared as-is. Behaviour on specific phone models is not documented yet.
- Accuracy depends on the model, the language and the audio quality. Do not rely on transcripts for legal, medical or safety-critical decisions without checking them.
- The accessibility service and the floating microphone are powerful Android features. Install the APK only from a source you trust, and review the [permissions](#-permissions-and-why-the-app-needs-them).
- Independent and unofficial: not affiliated with or endorsed by OpenAI.

## 🙏 Credits

- [ggml-org/whisper.cpp](https://github.com/ggml-org/whisper.cpp) and [ggml](https://github.com/ggml-org/ggml): the inference engine and the Android example this app is built on
- [OpenAI Whisper](https://github.com/openai/whisper): the speech-recognition models
- Jetpack Compose, AndroidX, Material Components, Accompanist and kotlinx.coroutines
- Full attributions: [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)

## 📄 License

MIT. See [LICENSE](LICENSE). Third-party components keep their own notices.
