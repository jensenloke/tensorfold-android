#!/bin/bash
# Install the Termux side. Does not replace the model API or edit OMP settings.
set -euo pipefail
cd "$(dirname "$0")"
host=${1:-oppo-find-n5}
ssh "$host" 'umask 077; mkdir -p ~/.local/share/local-ai-mobile/voice'
for file in voice_agent.py start gate.mjs probe.py; do
  ssh "$host" "set -e; umask 077; cd ~/.local/share/local-ai-mobile/voice; cat > $file.new; mv $file.new $file" < "termux/$file"
done
ssh "$host" 'set -e; umask 077; cd ~/.local/share/local-ai-mobile/voice
chmod 700 start
if test -d "$HOME/.termux/boot"; then
  cp start "$HOME/.termux/boot/omp-voice.sh"
fi
bash start'
