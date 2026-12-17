# OMP Voice for Android

A hands-free, on-device edition of [LocalFrontier for Android v0.5](https://github.com/ThinkOffApp/tensorfold-android/tree/v0.5). This fork builds the original SpeechLoop and SpeechText directly into a small Android app with a new interface and icon. Version 0.3.1 sends recognized text to a dedicated OMP agent in Termux. OMP uses the phone's existing models and mobile tools. It does not bundle an engine, download model weights, or replace Termux, OMP, or the original Android app.

Thanks to Petrus Pennanen and ThinkOff for LocalFrontier, Ash Hart and the TensorFold contributors, the Qwen team for both models, and the llama.cpp, Termux and OMP communities. This fork follows the upstream [AGPL-3.0 licence](../LICENSE) and [trademark terms](../TRADEMARKS.md). It is independent of the upstream Connect tool-call PR.

## Talk

1. Open **OMP Voice**. Start with Qwen3.5 4B on Hexagon. Switch to Qwen4 35B on TensorFold Fast between conversations. Both profiles use the existing 32K workers. Only one model generates at a time.
2. Tap **Start voice**, allow the microphone while using the app and wait for **Listening**. Try “Show my phone stats”, then “How much storage do I have left?” Look for **1 tool** next to the model. A tool count records an invocation, not a guarantee that Android allowed it. Typed questions take the same path with text replies.
3. Pause mid-question and continue when you see **Keep talking**. Android sometimes closes recognition early. The app reopens it and joins the parts before submitting. Tap **Send now** to skip the wait. After a reply, wait for **Listening** before speaking. The microphone is closed while generating and speaking.
4. Say “Stop listening”, tap **Stop**, or leave the foreground. No wake word or background recording. Stop also cancels an in-flight request. It cannot undo actions that already ran.
5. Tap **New** to clear the display and begin a new conversation. Changing models also starts a fresh OMP conversation, even if previous messages are still visible. Each session is separate from interactive Termux sessions. The listener drops its OMP process after 15 minutes of inactivity. Cancellation, errors and restarting the app can reset context.

### Conversation pace

While stopped, tap the pace name at the top. The selection persists. The first delay starts at Android's end-of-speech event, which can itself come after a silence. The second starts after speech playback finishes. Recognition startup adds some delay. When silence times out during a possible utterance, the app allows up to 12 more seconds for that phrase to finish. Empty speech detections do not restart the timer.

| Pace | Finish speaking | After reply | Pause after silence |
| --- | ---: | ---: | ---: |
| Quick | 1.8 s | 0.9 s | 30 s |
| Relaxed (default) | 3.2 s | 1.8 s | 45 s |
| Unhurried | 4.8 s | 2.8 s | 60 s |

For airplane mode, install your Android offline speech and TTS language data while connected first. If Singapore English is unavailable the app retries US English. If Android offers **Get offline speech pack**, tap it and approve the language download. Then retry. No audio is sent to either Qwen model. The app uses Android's on-device speech recognizer and a voice marked offline. Use already-installed Android speech data to test with Wi-Fi and mobile data off.

## Build and link

This edition assumes a configured Termux installation with Python 3, the mobile OMP extension, the `omp-termux` launcher with `phone` and `35b` profiles, and the existing model service on 127.0.0.1 port 18765. The launcher and its 64-character hex `omp.key` belong in `~/.local/share/local-ai-mobile/`. The original Android build remains under `app/`.

The listener in `termux/voice_agent.py` binds to 127.0.0.1 port 18766 and verifies both sides using a challenge and HMAC before accepting a question. It launches OMP in RPC mode with `--no-session` and a voice-specific tool gate. It does not attach to an existing terminal or route to DGX. The listener does not log transcripts. OMP and the inference service manage their own logs and caches.

Common device questions are normalized into short prompts for OMP's local workbench. Supported reads can run immediately, including device stats, app inventory and permitted file reads. Expect spoken replies to be audible to anyone nearby. Review any Bash approval or phone-lab change on screen. The app can approve once or decline and times out after 60 seconds. Voice alone cannot accept a prompt. Access is limited to what the configured tools and Android permissions allow.

From the repository root with JDK 17, SDK 36 and a single authorized Android device over USB, run the following. Replace the SSH alias with your Termux host. Use your own local signing key and retain it for sideload updates. The personal variant uses the local developer signing configuration and disables debugging.

```sh
./gradlew :voice:assemblePersonal
bash voice/install-agent.sh oppo-find-n5
adb -d install -r voice/build/outputs/apk/personal/voice-personal.apk
bash voice/link.sh oppo-find-n5
```

On first install, the link script compares the installed APK hash and device boot IDs. It streams the local inference token through SSH and ADB to a write-only shell provider. No key in the APK, shell arguments, clipboard or shared storage. The phone app stores it in its private no-backup folder. Use only a trusted USB host. Reopen the app after provisioning if it was already visible. Re-link after clearing app data or changing the adapter key. Updating from 0.2 with the same signing key retains the link. If the Termux boot directory exists, the installer adds a startup script. For manual startup run `bash ~/.local/share/local-ai-mobile/voice/start` in Termux. The companion launcher also starts it on `omp phone`. Installing new listener files does not restart a live agent. USB and SSH are unnecessary for normal use after provisioning.

## Test

Run `JSON_JAR=/absolute/path/json-20240303.jar sh voice/test.sh` with org.json from Maven Central and `python3 -B voice/tests/test_voice.py` for the RPC, approval and prompt tests. Run `bash voice/smoke.sh oppo-find-n5` with ANDROID_HOME set for a live test using the app's Java client from Termux. It starts a new voice session on each model, so run it between conversations.

To reproduce the timing test after building, use a disposable Android emulator with no OMP Voice installation, audio input disabled, Android offline English recognition and TTS installed, and airplane mode enabled. Run `bash voice/tests/emulator/run.sh emulator-XXXX` with its real emulator serial. The test provisions a dummy key, uses an ADB reverse port to a local mock, and leaves the test apps on the disposable emulator.

On the Find N5, the 0.3 Java client verified a workbench call for each of three questions on both profiles. Device stats took 2.91 s (4B) and 3.61 s (35B), battery took about 1 s and storage about 0.2 s. These measure tool requests, excluding speech, and do not benchmark model generation. An Android 15 emulator in airplane mode used simulated recognition callbacks and a mock agent with Android TTS. Two fragments 1.5 seconds apart became one question. Relaxed submitted about 3.25 s after the final fragment and returned to listening about 1.93 s after playback. Version 0.3.1 paused after 44.88 s of silence. Check real microphone behavior on each device.

## Historical 0.2 chat-only checks, 17 December 2026

The personal 0.2 APK was installed over USB on Android 17. The shell-only provider worked after Android denied the first prototype's cross-app Unix socket. The APK was approximately 2.13 MB. Both profiles used the phone's existing weights.

| Check | Qwen3.5 4B | Qwen4 35B |
| --- | --- | --- |
| Installed app, first text after switching or loading | 6.44 s, typed question, correct answer | 20.23 s, voice question, spoke and reopened microphone |
| Same Java client in Termux, initial text suitable for speech | 8.99 s | 23.37 s |
| Same client, short follow-up text suitable for speech | 0.74 s | 2.34 s |

These are individual observations with different prompts in the app. They do not measure end-of-speech to first audible sound. Both identified the fictional dog as Pepper in the standalone streaming check. Only 4B spelled the name correctly on the second turn. The separate Android 15 emulator test in airplane mode used two simulated transcripts and a synthetic response stream. Android TTS completed and the app returned to listening after each response, then stopped on request. The OPPO stayed connected for debugging.
