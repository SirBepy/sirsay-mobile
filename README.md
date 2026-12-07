<p align="center">
  <img src="app-icon.png" width="128" alt="ParakeetFlow icon">
</p>
<h1 align="center">ParakeetFlow</h1>
<p align="center">
  <a href="https://github.com/gafiatulin/parakeet-flow/releases/latest">
    <img src="https://img.shields.io/badge/Download-Latest%20Release-1a1a3e?style=for-the-badge" alt="Latest Release">
  </a>
</p>

On-device voice dictation with LLM post-processing. Hold a hotkey (or tap a bubble) to record, release to transcribe and insert cleaned-up text at the cursor. All processing happens locally — no cloud APIs.

> **Note:** This project is an ongoing experiment with agentic coding flows — almost one-shotting entire apps and features. Expect rough edges.

## Features

- **Push-to-talk and hands-free** — hold a hotkey to record, or quick-tap for hands-free mode (macOS); tap or long-press the floating bubble (Android)
- **Broad model catalog** — Apple Speech, Parakeet v2/Ultra, Bark 3.0/3.0 Clean, Qwen3-ASR 0.6B, and Nemotron 3.5 Streaming on macOS; Parakeet v2/v3 and SenseVoice Small on Android
- **Backtrack correction** — say "actually", "scratch that", or "no wait" to revise what you just said ("coffee at 2 actually 3" → "coffee at 3")
- **Stutter and false start removal** — repeated words and immediate restarts are cleaned up ("I I think" → "I think")
- **Voice formatting commands** — "new line", "new paragraph", "comma", "period", etc. are converted to punctuation (macOS)
- **Numbered list formatting** — dictate items with numbers and they're formatted as a list (macOS)
- **Speech VAD and chunking** — Silero VAD gates silence; Android transcribes completed speech segments while recording, then joins them at stop
- **Live partial text** — Parakeet and Nemotron dictation stream partial text as you speak (macOS)
- **Performance history and benchmark** — per-dictation latency/RTF, an aggregate Performance pane, and an active-model benchmark on generated speech (macOS)
- **History export** — Markdown/JSON on macOS, optional Markdown + WAV folder export on Android
- **Shortcut modes and update checks** — hold/tap-lock or toggle on macOS, plus a GitHub-release update check on both platforms
- **Fine-tuned cleanup** — the macOS MLX default is a Qwen3.5-0.8B Parakeet transcript-cleanup fine-tune
- **Filler word removal**: strips um, uh, er and similar sounds via regex before the LLM, which also drops filler uses of "like" or "you know" (toggleable; Android rules in [docs/cleanup-rules.md](docs/cleanup-rules.md))
- **Custom dictionary** — add names, technical terms, or frequently misheard words; fuzzy matching (Levenshtein + Soundex) auto-corrects ASR errors before LLM cleanup, and dictionary words are injected into the LLM prompt as preferred spellings (macOS)
- **Context-aware cleanup** — reads the active app, window title, and surrounding text; adapts tone (casual for Slack, formal for Mail, technical for Xcode) (macOS)
- **Recording overlay** — animated waveform indicator while recording (macOS)
- **Transcription history** — log of past dictations with full pipeline visibility (raw ASR → filtered → dictionary → LLM output), stored in SwiftData (macOS)

## Platforms

### [macOS](mac/)

Menu bar app for macOS 26+ (Tahoe). Uses Apple SpeechAnalyzer for streaming ASR and Apple FoundationModels for LLM cleanup. Alternative backends via FluidAudio (Parakeet TDT) and MLX (Qwen, Phi, Llama).

**Quick start** — requires [XcodeGen](https://github.com/yonaskolb/XcodeGen) (`brew install xcodegen`):

```bash
cd mac
xcodegen generate
xcodebuild build -scheme ParakeetFlow -configuration Debug
```

See the [macOS README](mac/README.md) for detailed build instructions, prerequisites, permissions, and configuration options.

### [Android](android/)

Floating bubble overlay for Android 8+. Uses Sherpa-ONNX with NVIDIA Parakeet TDT 0.6B (int8) for ASR and LiteRT-LM with Qwen3 0.6B (int4) for LLM cleanup.

**Quick start** — requires JDK 17+ and Android SDK with API 36:

```bash
cd android
./gradlew assembleRelease -x lintVitalRelease
```

See the [Android README](android/README.md) for detailed build instructions, permissions, and architecture.

## Architecture

Both platforms share the same pipeline:

```
Audio capture -> ASR -> Filler filter -> Dictionary correction -> LLM cleanup -> Text insertion
                         (optional)         (optional)             (optional)
```

| Component | macOS | Android |
|---|---|---|
| ASR | Apple Speech, Parakeet v2/Ultra, Bark 3.0, Qwen3-ASR 0.6B, Nemotron 3.5 Streaming | Sherpa-ONNX Parakeet v2/v3, SenseVoice Small |
| VAD | Silero VAD via FluidAudio | Silero VAD via Sherpa-ONNX + energy fallback |
| LLM | Apple FoundationModels / MLX (Qwen3.5-0.8B cleanup default) | LiteRT-LM Qwen3 0.6B |
| Trigger | Hotkey (Option hold/release) | Floating bubble (tap/hold) |
| Text insertion | Clipboard + Cmd+V | AccessibilityService |
| Context | AXUIElement + NSWorkspace | AccessibilityService |

## License

MIT
