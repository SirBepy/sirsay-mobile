<p align="center">
  <img src="docs/readme/banner.png" alt="SirSay Mobile: talk into any text box, nothing leaves your phone" width="100%">
</p>

<h1 align="center">SirSay Mobile</h1>

<p align="center"><b>Voice dictation for any Android app, with speech recognition and cleanup on the phone.</b></p>

<p align="center">
  <a href="https://github.com/SirBepy/sirsay-mobile/releases/latest">Download</a> ·
  <a href="https://github.com/SirBepy/sirsay-desktop">SirSay Desktop</a> ·
  <a href="docs/cleanup-rules.md">Cleanup rules</a> ·
  <a href="https://github.com/gafiatulin/parakeet-flow">Upstream project</a>
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Android-8%2B-4F46E5?style=flat-square&logo=android&logoColor=white" alt="Android 8 or newer">
  <img src="https://img.shields.io/badge/CPU-arm64-4F46E5?style=flat-square" alt="arm64 only">
  <img src="https://img.shields.io/badge/Kotlin-Compose-4F46E5?style=flat-square&logo=kotlin&logoColor=white" alt="Kotlin and Jetpack Compose">
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-MIT-4F46E5?style=flat-square" alt="MIT license"></a>
  <a href="https://github.com/gafiatulin/parakeet-flow"><img src="https://img.shields.io/badge/Fork_of-parakeet--flow-2b2580?style=flat-square&logo=github&logoColor=white" alt="Fork of gafiatulin/parakeet-flow"></a>
</p>

> [!NOTE]
> SirSay Mobile is a fork of **[ParakeetFlow](https://github.com/gafiatulin/parakeet-flow) by Victor Gafiatulin** (MIT). The hard part, on-device dictation behind a floating bubble, is theirs. [What SirSay adds](#-what-sirsay-adds) is listed below.

## 📸 Screenshots

<table>
  <tr>
    <td width="25%" align="center"><img src="docs/readme/look.png" alt="Look screen with a preview of the dictation card" width="100%"><br><sub>Colour each dictation moment</sub></td>
    <td width="25%" align="center"><img src="docs/readme/history.png" alt="History screen with today's word count" width="100%"><br><sub>History and today's word count</sub></td>
    <td width="25%" align="center"><img src="docs/readme/words.png" alt="Words screen with custom spellings" width="100%"><br><sub>Your own spellings</sub></td>
    <td width="25%" align="center"><img src="docs/readme/settings.png" alt="Settings screen" width="100%"><br><sub>One page per settings group</sub></td>
  </tr>
</table>

## 🎙️ How it works

1. Focus a text box in any app. A bubble appears.
2. Tap it (or hold it) and talk.
3. Your words show in a card as you talk, and stay there while the cleanup model rewrites them. Tap **Use mine** to skip the rewrite.
4. The text is typed into the box.

```mermaid
flowchart LR
  A[Bubble] --> B[Speech recognition] --> C[Your spellings] --> D[Filler filter] --> E[Cleanup model] --> F[Your text box]
  classDef core fill:#4F46E5,stroke:#4F46E5,color:#fff
  classDef step fill:#2b2580,stroke:#4F46E5,color:#fff
  class A,F core
  class B,C,D,E step
```

Audio and text are processed on the phone. The app goes online to download its models from Hugging Face and, when you tap **Check for updates**, to ask GitHub for the latest release.

## ✨ What SirSay adds

<table>
  <tr>
    <td width="33%" valign="top">💬 <b>Live words card</b><br>Your words appear while you talk, then the same card turns into the result, with <b>Use mine</b> and, if it is slow, <b>Cancel</b>.</td>
    <td width="33%" valign="top">🧠 <b>Gemma 4 cleanup</b><br>Handles self-corrections and spoken lists. If the reply looks like an answer, or takes over 30 s, your own words are used.</td>
    <td width="33%" valign="top">📖 <b>Words tab</b><br>"When it hears X, write Y" rules for names and terms.</td>
  </tr>
  <tr>
    <td valign="top">✂️ <b>Careful filtering</b><br>Only um, uh, erm, ah and er are always removed, so "I like it" stays whole.</td>
    <td valign="top">⚡ <b>Short messages skip the model</b><br>A short, clean sentence is typed straight away.</td>
    <td valign="top">⏱️ <b>Better long recordings</b><br>Audio is cut at the quietest point, so pieces are transcribed while you talk.</td>
  </tr>
  <tr>
    <td valign="top">⌨️ <b>No clipboard typing</b><br>On Android 13+ text goes in through the input connection. Password text is never copied.</td>
    <td valign="top">🎨 <b>New look</b><br>Words, History and Settings tabs, a colour for each dictation moment, a new name and icon.</td>
    <td valign="top">🔒 <b>Privacy hardening</b><br>App backup is off and the text around your cursor is no longer read into the prompt.</td>
  </tr>
  <tr>
    <td valign="top">🔤 <b>Spelled corrections</b><br>Spell a word out after it was misheard and the spelling replaces it.</td>
    <td valign="top">🔁 <b>Ready after a restart</b><br>Listening starts with the phone once it is unlocked, with a switch on the Models page.</td>
    <td valign="top">🛟 <b>No lost text</b><br>Text that cannot be typed stays copied, a field's content is never replaced, and the card says why.</td>
  </tr>
  <tr>
    <td valign="top">➖ <b>No em dashes</b><br>They become commas or hyphens unless you allow them.</td>
    <td valign="top">🔕 <b>Quiet by default</b><br>Sound and vibration are off until you turn them on.</td>
    <td valign="top">🗑️ <b>Safer deleting</b><br>Delete one dictation from History; deleting a model asks first.</td>
  </tr>
</table>

The filtering and cleanup behaviour is written down in [docs/cleanup-rules.md](docs/cleanup-rules.md), shared with [SirSay Desktop](https://github.com/SirBepy/sirsay-desktop).

## 📦 Install

1. Download `SirSay-v*.apk` from the [latest release](https://github.com/SirBepy/sirsay-mobile/releases/latest) and open it on an arm64 phone running Android 8 or newer.
2. Grant microphone, display over other apps, notifications and the accessibility service.
3. Download the speech and cleanup models in the app. They take a few GB of storage, and the loaded models use a few GB of memory.

## 🛠️ Build

Requires JDK 17+ and the Android SDK with API 37.

```bash
cd android
./gradlew testDebugUnitTest
./gradlew assembleRelease -x lintVitalRelease
```

Architecture, permissions and tests are in the [Android README](android/README.md). Releasing and signing are in [docs/SIGNING.md](docs/SIGNING.md).

The `mac/` folder is upstream's macOS app, kept unchanged so upstream changes still merge. SirSay does not release it: for macOS, see [upstream](https://github.com/gafiatulin/parakeet-flow).

## 🙏 Credits and license

- [ParakeetFlow](https://github.com/gafiatulin/parakeet-flow) by Victor Gafiatulin, the project this is forked from
- [Sherpa-ONNX](https://github.com/k2-fsa/sherpa-onnx) and [NVIDIA Parakeet](https://huggingface.co/nvidia/parakeet-tdt-0.6b-v2) for speech recognition
- [LiteRT-LM](https://github.com/google-ai-edge/LiteRT-LM) and [Gemma](https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm) for cleanup

[MIT](LICENSE), copyright Victor Gafiatulin.
