#!/bin/bash
# Only for a disposable, muted Android emulator with offline ASR and TTS installed.
set -euo pipefail
cd "$(dirname "$0")/../../.."
serial=${1:?Pass the serial of a disposable, offline emulator}
[[ "$serial" =~ ^emulator-[0-9]+$ ]] || exit 1
emulator_command() { adb -s "$serial" "$@"; }
[[ $(emulator_command shell getprop ro.kernel.qemu) == 1 ]]
[[ $(emulator_command shell settings get global airplane_mode_on) == 1 ]]
if emulator_command shell pm path org.ompmobile.voice | grep -q '^package:'; then
  echo "Use a fresh emulator without OMP Voice. Leaving the existing installation alone." >&2
  exit 1
fi
out=$(mktemp -d)
probe=voice/tests/emulator
b=$ANDROID_HOME/build-tools/36.0.0
sdk=$ANDROID_HOME/platforms/android-36/android.jar
classes=voice/build/intermediates/javac/personal/compilePersonalJavaWithJavac/classes
mkdir "$out/classes"
cleanup() {
  if [[ -n ${mock:-} ]]; then kill "$mock" 2>/dev/null || true; fi
  if [[ -n ${reversed:-} ]]; then emulator_command reverse --remove tcp:18766 || true; fi
  rm -rf "$out"
}
trap cleanup EXIT
javac --release 11 -cp "$sdk:$classes" -d "$out/classes" "$probe/Probe.java"
"$b/d8" --lib "$sdk" --classpath "$classes" --min-api 31 --output "$out" "$out/classes/org/ompmobile/voicetest/Probe.class"
"$b/aapt2" link -I "$sdk" --manifest "$probe/AndroidManifest.xml" -o "$out/uns.apk"
zip -qj "$out/uns.apk" "$out/classes.dex"
"$b/apksigner" sign --ks "$HOME/.android/debug.keystore" --ks-pass pass:android --out "$out/probe.apk" "$out/uns.apk"
python3 -B "$probe/mock_agent.py" > "$out/port" &
mock=$!
for i in {1..50}; do [[ -s "$out/port" ]] && break; sleep .1; done
[[ -s "$out/port" ]]
emulator_command reverse --no-rebind tcp:18766 "tcp:$(cat "$out/port")"
reversed=1
emulator_command install voice/build/outputs/apk/personal/voice-personal.apk
emulator_command install "$out/probe.apk"
printf '%064d' 0 | tr 0 a | emulator_command shell -T content write --user 0 --uri content://org.ompmobile.voice.setup/key
emulator_command shell pm grant org.ompmobile.voice android.permission.RECORD_AUDIO
emulator_command shell am instrument -w org.ompmobile.voicetest/.Probe | tee "$out/result"
grep -q 'test=PASS' "$out/result"
