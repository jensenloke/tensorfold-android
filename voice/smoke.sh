#!/bin/bash
# Run three read-only checks on each phone profile without microphone or speaker.
set -euo pipefail
cd "$(dirname "$0")/.."
: "${ANDROID_HOME:?Set ANDROID_HOME to the SDK root}"
host=${1:-oppo-find-n5}
out=$(mktemp -d)
trap 'rm -rf "$out"' EXIT
sdk="$ANDROID_HOME/platforms/android-36/android.jar"
pkg=com/thinkoff/tensorfold
javac --release 11 -cp "$sdk" -d "$out" "voice/src/main/java/$pkg/PhoneChat.java" \
    "app/src/main/java/$pkg/SpeechText.java" voice/tests/PhoneSmoke.java
"$ANDROID_HOME/build-tools/36.0.0/d8" --lib "$sdk" --min-api 31 --output "$out/client.jar" "$out/$pkg/"*.class
ssh "$host" 'set -e
cd ~/.local/share/local-ai-mobile
f=$(mktemp --suffix=.jar)
trap "rm -f $f" EXIT
cat > "$f"
chmod 400 "$f"
CLASSPATH="$f" /system/bin/app_process /system/bin com.thinkoff.tensorfold.PhoneSmoke "$PWD/omp.key"' <"$out/client.jar"
