#!/bin/bash
# Use the same phone for Termux SSH and USB. Stream the key directly from SSH into a shell-only Android provider.
set -euo pipefail
cd "$(dirname "$0")/.."
apk=voice/build/outputs/apk/personal/voice-personal.apk
app=org.ompmobile.voice
host=${1:-oppo-find-n5}
expected=$(shasum -a 256 "$apk" | cut -d ' ' -f 1)
path=$(adb -d shell pm path "$app" | tr -d '\r' | sed -n 's/^package://p')
[[ "$path" == /data/app/*/base.apk && "$path" != *$'\n'* ]] || exit 1
actual=$(adb -d shell sha256sum "$path" | cut -d ' ' -f 1)
[[ "$expected" == "$actual" ]] || { echo "Installed build does not match local APK." >&2; exit 1; }
# Check both transports resolve to the same boot before provisioning.
boot=$(adb -d shell cat /proc/sys/kernel/random/boot_id | tr -d '\r')
[[ -n "$boot" && "$boot" == "$(ssh "$host" cat /proc/sys/kernel/random/boot_id)" ]] || { echo "USB / Termux device mismatch." >&2; exit 1; }
ssh "$host" 'cd ~/.local/share/local-ai-mobile && python omp_api.py ensure && grep -Ex "[0-9a-f]{64}" omp.key' | \
    adb -d shell -T content write --user 0 --uri content://org.ompmobile.voice.setup/key
adb -d shell am start -W -n org.ompmobile.voice/com.thinkoff.tensorfold.VoiceActivity
