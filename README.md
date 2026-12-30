# Suishouyi (随手译)

English | [简体中文](README.zh-CN.md)

Type or talk on your Android phone, and the translation shows up in VRChat's chatbox on your PC. The phone and the PC only need to be on the same local network. There is nothing to install on the PC.

It uses the prompts, request settings and context format of [PuriPuly](https://github.com/kapitalismho/PuriPuly-heart), and translates into 35 languages. The app itself speaks English, Japanese (日本語), Korean (한국어), Simplified Chinese (简体中文) and Traditional Chinese (繁體中文).

## Install

1. On your phone, open [this download link](https://github.com/Ghroth-follower/suishouyi/releases/latest/download/suishouyi.apk), then open the downloaded file. Android asks whether to allow apps from this source. Allow it. You need Android 8.0 or newer.
2. On the PC, open VRChat, then the Action Menu (the round one) → Options → OSC, and make sure it's Enabled.
3. Open Suishouyi. When the top left says "VRChat at 192.168.x.x", it has found your PC, and you can start typing.

If it can't find the PC, tap that line at the top left. There is a short checklist, and you can also enter the PC's IP address yourself.

If your phone won't install the app because the developer isn't verified: in the course of 2027, Google will require all apps on phones with Google services to come from developers who have registered with it, and this app isn't registered. You can still install it. Turn on "Allow apps from unverified developers" in Settings → System → Developer options, as [Google explains here](https://support.google.com/android/answer/17588095). You have to wait 24 hours, but only once. When you are asked how long to keep it on, choose indefinitely, because updates need it too.

## Use your own API

Go to Settings → Current service, choose one, paste your key and tap "Test translation". You pick the model from a list, so there are no names to look up.

| Service | Models |
| --- | --- |
| Free (default, no key) | bilibili Index-Translate |
| DeepSeek | V4.1 Flash (default), V4 Pro, or any other from DeepSeek's list |
| Qwen (Alibaba Cloud) | Qwen3.8 Flash (default), Qwen3.7 Plus, Qwen4 Max, or any other from Alibaba Cloud's list |
| OpenAI | GPT-6 Luna |
| OpenRouter | Gemma 4, DeepSeek V4.1 Flash or GPT-6 Luna |
| Other | Any OpenAI-compatible API, such as Google Gemini, Groq, or Ollama on your own PC. Enter its address and key, then pick from its list |

Keys are kept only on the phone and are left out of backups. What you type is sent to the translation service you chose. With the free one, that is bilibili.

## Voice input

Tap the microphone next to the text field and speak. The first time, Android asks whether the app may use the microphone. When you have finished, you have two choices:

- Tap send, and it's translated and sent right away.
- Tap the square, and the text goes into the text field first, so you can correct it.

You can speak for up to 60 seconds at a time. If the recognition fails, tap the message to try again. You don't have to repeat what you said.

You choose who recognizes your speech in Settings → Speech recognition:

| Service | Key |
| --- | --- |
| Built into the phone | None |
| DeepSeek | Same as for the translation, pay for what you use |
| Qwen (Qwen-Audio 3.1 ASR) | Same as for the translation, pay for what you use |
| OpenAI (GPT Transcribe) | Same as for the translation, pay for what you use |
| OpenRouter (Qwen-Audio 3.1 ASR) | Same as for the translation, pay for what you use |
| SiliconFlow (SenseVoice) | A key of its own from their site for mainland China, free for now. Understands English, Chinese, Cantonese, Japanese and Korean |
| Other | Any API with `/audio/transcriptions`, including one on your own PC |

Until you choose one, the app uses your translation service if that can recognize speech, and otherwise the phone's own recognition. Some phones don't let apps use theirs. If yours doesn't, choose another one from the table.

Recordings are sent only to the recognition service you chose and are not stored on the phone.

## Languages

- **The app** follows the phone's language, and is in English on phones in any other language. To choose yourself, go to Settings → Language and memory → App language.
- **What you type and speak** is set to the phone's language at first. You can change it in the same place, or choose "Detect automatically".
- **What it translates into** is chosen with the buttons above the text field. "More…" has all 35 languages.

## Memory

With each line, the app also sends the lines you wrote before it, so that the translation fits the conversation. By default, these are the last 8 lines from the last 10 minutes. You can change both in the settings. The app still remembers them after you close it. "Clear the chat history and memory" makes it forget everything.

## Differences from PuriPuly

- It only knows what you type and say yourself. It can't hear anybody else.
- It remembers more by default. PuriPuly remembers 4 lines from the last 60 seconds, but typing is slower than speaking.
- When a translation fails, it doesn't send the original by itself. You choose between "Try again" and "Send original".
- When the large model of the free service doesn't answer, it waits 4 seconds before it asks the small one. PuriPuly waits 2.
- With OpenRouter, the limit for the answer grows with the length of the line, so long lines aren't cut off. PuriPuly always allows 100 tokens.

## Build it yourself

You need JDK 21 and Android SDK 36. Write the location of the SDK into `local.properties` (`sdk.dir=...`).

```
./gradlew :app:assembleRelease
./gradlew :app:testDebugUnitTest :app:lintDebug
```

Without the signing files, the app built by `assembleRelease` can't be installed. Use `./gradlew :app:assembleDebug` instead.

The signing files for releases, `suishouyi.jks` and `signing.properties`, are not in this repository and need a backup of their own. Without them, later versions can't be installed over earlier ones.

When PuriPuly changes its prompts, create the reference data again with `tools/reference.py`, then run the tests.

The texts of the app are in `app/src/main/res/values*/strings.xml`, one file for each language. If something sounds wrong in yours, please open an issue.

## License

[AGPL-3.0-or-later](LICENSE). The prompts in `app/src/main/resources/puripuly` come from PuriPuly (commit f4adab3) and are under AGPL-3.0-or-later as well. If you give the APK to others, you have to offer them this source code too.
