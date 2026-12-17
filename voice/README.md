# OMP Voice for Android

A hands-free, on-device edition of [LocalFrontier for Android v0.5](https://github.com/ThinkOffApp/tensorfold-android/tree/v0.5). This fork builds the original SpeechLoop and SpeechText directly into a small Android app with a new interface and icon. It uses the existing authenticated Termux inference service. It does not bundle an engine, download model weights, or replace Termux, OMP, or the original Android app.

Thanks to Petrus Pennanen and ThinkOff for LocalFrontier, Ash Hart and the TensorFold contributors, the Qwen team for both models, and the llama.cpp, Termux and OMP communities. This fork follows the upstream [AGPL-3.0 licence](../LICENSE) and [trademark terms](../TRADEMARKS.md). It is independent of the upstream Connect tool-call PR.

## Talk

1. Open **OMP Voice**. Start with Qwen3.5 4B on Hexagon. Switch to Qwen4 35B on TensorFold Fast between conversations. Both profiles use the existing 32K workers. Only one model generates at a time.
2. Tap **Start voice**, allow the microphone while using the app and wait for **Listening**. Say “My imaginary dog is called Pepper. What is her name?” After the reply finishes, wait for Listening and ask “What was her name again?” No second tap is needed.
3. Tap **Stop** or leave the foreground to end the voice loop. Silence can pause it too. The microphone is closed while generating and speaking. There is no wake word or background recording. Typed questions use text replies.
4. **New** clears the visible thread and the short in-memory conversation. The last six completed exchanges go to the model so prompt processing stays short. Changing models keeps this context. The app doesn't persist transcripts. The Termux inference service controls its own caches.

For airplane mode, install your Android offline speech and TTS language data while connected first. If Singapore English is unavailable the app retries US English. If Android offers **Get offline speech pack**, tap it and approve the language download. Then retry. No audio is sent to either Qwen model. The app uses Android's on-device speech recognizer and a voice marked offline. Use already-installed Android speech data to test with Wi-Fi and mobile data off.

## Build and link

This edition requires a preconfigured phone running the OMP phone adapter on 127.0.0.1 port 18765, its 64-character hex bearer at ~/.local/share/local-ai-mobile/omp.key in Termux and the model IDs in PhoneChat.java. It is chat-only. It cannot execute shell commands, access OMP's agent tools or connect to DGX. The original Android build and its tools remain under app/.

From the repository root with JDK 17, SDK 36 and a single authorized Android device over USB, run the following. Replace the SSH alias with your Termux host. Use your own local signing key and retain it for sideload updates. The personal variant uses the local developer signing configuration and disables debugging.

```sh
./gradlew :voice:assemblePersonal
adb -d install -r voice/build/outputs/apk/personal/voice-personal.apk
bash voice/link.sh oppo-find-n5
```

The link script compares the installed APK hash and device boot IDs. It streams the local inference token through SSH and ADB to a write-only shell provider. No key in the APK, shell arguments, clipboard or shared storage. The phone app stores it in its private no-backup folder. Use only a trusted USB host. Reopen the app after provisioning if it was already visible. Re-link after clearing app data or changing the adapter key. For a stopped Termux API, start `omp phone` once. USB and SSH are unnecessary for normal use after provisioning.

## Test

Run `JSON_JAR=/absolute/path/json-20240303.jar sh voice/test.sh` with org.json from Maven Central. These tests cover stream parsing, interruptions, history, model selection and upstream text splitting. PhoneSmoke.java is an optional on-device test of the same Java streaming client with fictional text. First speakable text is measured before Android synthesizes any audio. An actual two-turn microphone and speaker check is still required on each phone.

## Find N5 check, 17 December 2026

The personal 0.2 APK was installed over USB on Android 17. The shell-only provider worked after Android denied the first prototype's cross-app Unix socket. The APK was approximately 2.13 MB. Both profiles used the phone's existing weights.

| Check | Qwen3.5 4B | Qwen4 35B |
| --- | --- | --- |
| Installed app, first text after switching or loading | 6.44 s, typed question, correct answer | 20.23 s, voice question, spoke and reopened microphone |
| Same Java client in Termux, initial text suitable for speech | 8.99 s | 23.37 s |
| Same client, short follow-up text suitable for speech | 0.74 s | 2.34 s |

These are individual observations with different prompts in the app. They do not measure end-of-speech to first audible sound. Both identified the fictional dog as Pepper in the standalone streaming check. Only 4B spelled the name correctly on the second turn. The separate Android 15 emulator test in airplane mode used two simulated transcripts and a synthetic response stream. Android TTS completed and the app returned to listening after each response, then stopped on request. The OPPO stayed connected for debugging.
