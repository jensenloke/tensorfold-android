#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
: "${JSON_JAR:?Set JSON_JAR to the full path to org.json 20240303}"
out=$(mktemp -d)
trap 'rm -rf "$out"' EXIT
javac --release 11 -cp "$JSON_JAR" -d "$out" \
    app/src/main/java/com/thinkoff/tensorfold/SpeechText.java \
    voice/src/main/java/com/thinkoff/tensorfold/PhoneChat.java voice/tests/*.java
java -cp "$out:$JSON_JAR" com.thinkoff.tensorfold.PhoneChatTest
sh scripts/test-voice-text.sh
