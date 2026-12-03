# Third-party notices

This project is released under the MIT License (see [LICENSE](LICENSE)). It contains, or is built together with, the third-party components below. Their notices must stay with any copy or binary you distribute.

## Source code included in this repository

| Component | Where | License | Notes |
|---|---|---|---|
| **whisper.cpp** and **ggml** (ggml-org) | `src/`, `include/`, `ggml/`, `cmake/`, `CMakeLists.txt` | MIT, Copyright (c) 2023-2026 The ggml authors | Snapshot of commit `79b11911d9d38c4be2fc7dc8b4efeff3324c090f`. Upstream: <https://github.com/ggml-org/whisper.cpp> |
| **whisper.android** example app | `examples/whisper.android/` | MIT (same upstream) | Used as the starting point and then extended (see [Changes to upstream](#changes-to-upstream)). |
| `samples/jfk.wav` | `samples/`, copied to `app/src/main/assets/samples/` | Taken from the upstream whisper.cpp repository | The upstream files included here do not state a separate license for this recording. See "To verify" below. |
| llamafile `sgemm` kernels | `ggml/src/ggml-cpu/llamafile/sgemm.cpp` | MIT-style notice, Copyright 2024 Mozilla Foundation | Header kept in the file. |
| KleidiAI integration | `ggml/src/ggml-cpu/kleidiai/` | MIT (SPDX header), Copyright Arm Limited and/or its affiliates | Source files only. The option `GGML_CPU_KLEIDIAI` is OFF by default and this project does not enable it, so the KleidiAI library is not downloaded or linked. |
| SYCL header | `ggml/include/ggml-sycl.h` | MIT (SPDX header), Copyright (C) 2024 Intel Corporation | Not used by the Android build. |
| YaRN RoPE function | `ggml/src/ggml-cpu/ops.cpp` | MIT, Copyright (c) 2023 Jeffrey Quesnelle and Bowen Peng | Noted in a code comment. |
| `FindFFmpeg.cmake` | `cmake/FindFFmpeg.cmake` | **Not stated in the file** | Copied upstream from <https://github.com/snikulov/cmake-modules>. Not used by the Android build. See "To verify" below. |

## Libraries downloaded by Gradle and packaged in the APK

These are not stored in this repository. Gradle fetches them from Google Maven / Maven Central when you build, and they end up inside the APK.

| Library | Version in `build.gradle` | License |
|---|---|---|
| AndroidX Activity (activity-compose) | 1.7.2 | Apache-2.0 |
| AndroidX Compose (ui, ui-tooling-preview, material3, material-icons-core) | 1.5.0 / material3 1.1.1 | Apache-2.0 |
| AndroidX Lifecycle (viewmodel-compose) | 2.6.1 | Apache-2.0 |
| AndroidX Core KTX, AppCompat | 1.9.0 / 1.6.1 | Apache-2.0 |
| Material Components for Android | 1.8.0 | Apache-2.0 |
| Accompanist Permissions | 0.28.0 | Apache-2.0 |
| kotlinx.coroutines | 1.7.2 | Apache-2.0 |
| Kotlin standard library (pulled in by the Kotlin plugin 1.9.0) | 1.9.x | Apache-2.0 |

The Apache-2.0 text is available at <https://www.apache.org/licenses/LICENSE-2.0>.

## Speech models (not included)

No model is stored in this repository or inside the APK. The app downloads `ggml-*.bin` files on request from `https://huggingface.co/ggerganov/whisper.cpp`, or loads files you choose yourself. The ggml conversions are of the OpenAI Whisper models. Check the model card and terms of the repository you download from.

## Changes to upstream

Everything in `examples/whisper.android/` beyond the upstream demo is new work in this project: live transcription, file queue, recorder, history, dictionary, snippets, export, floating microphone, monitor, and the new UI. In the native library, `jni.c` and `LibWhisper.kt` gained `fullTranscribeEx()` (language, translate, live mode, audio context). Build settings were changed as described in the README (ABI, signing, Gradle flags).

The feature ideas for dictation and file/meeting transcription were inspired by a desktop transcription app; only ideas were used, no source code was copied from it.

## To verify before a public release

1. `cmake/FindFFmpeg.cmake` has no license statement in the file. It is not part of the Android build, so the safest option is to delete it from this repository.
2. `samples/jfk.wav` is needed by the Monitor tab's "Transcribe sample" button. Confirm you are comfortable redistributing it, or replace it with a recording you own.
3. Re-check the Apache-2.0 attributions above against the dependency versions you actually ship, and include this file with your release.

## Trademarks

"Whisper" is the name of OpenAI's speech-recognition model. This is an independent, unofficial app and is not affiliated with or endorsed by OpenAI.
