#!/bin/bash
# Stops everything Reed-related on the Mac in one go and prints how much memory came back (quiet mode, Terry 27 Nov 2026).
#   tools/free-memory.sh
# Stops: the Pixel_8 emulator (tools/emulator.sh stop: it saves its quick-boot snapshot; Reed's data on the emulator's
# disk is never touched), adb's server, Gradle's and Kotlin's daemons, and Python processes started from this project
# (Whisper / the ear check, Kokoro, the experiment scripts): matched by this folder's path or the project's virtual envs.
# Nothing is deleted. Safe to run at any time; running it twice does nothing the second time.
cd "$(dirname "$0")/.." || exit 1
ROOT=$(pwd)
export PATH="$PATH:$HOME/Library/Android/sdk/platform-tools"
page=$(sysctl -n hw.pagesize)
used_mb() {  # memory in use: active + wired + compressed (what Activity Monitor calls "Memory Used", roughly)
  vm_stat | awk -v p="$page" '/Pages active/ {a=$3} /Pages wired/ {w=$4} /occupied by compressor/ {c=$5}
    END { gsub("\\.","",a); gsub("\\.","",w); gsub("\\.","",c); printf "%d", (a+w+c)*p/1048576 }'
}
reed_python() {
  pgrep -i python 2>/dev/null | while read -r pid; do
    ps -o command= -p "$pid" 2>/dev/null | grep -qF -e "$ROOT" -e ".venv-tts" -e "tools/experiment-" -e "tools/earcheck" && echo "$pid"
  done
}
before=$(used_mb)
echo "Memory in use before: ${before} MB"

if pgrep -f "qemu-system.*-avd" >/dev/null; then tools/emulator.sh stop; fi
pids=$(reed_python)
if [ -n "$pids" ]; then echo "Stopping Reed's Python processes: $(echo $pids)"; kill $pids 2>/dev/null; sleep 3; kill -9 $pids 2>/dev/null; fi
if pgrep -f 'GradleDaemon|GradleWrapperMain' >/dev/null; then ./gradlew --stop -q 2>/dev/null; echo "Gradle daemons stopped."; fi
if pgrep -f 'KotlinCompileDaemon|kotlin-daemon' >/dev/null; then pkill -f 'KotlinCompileDaemon|kotlin-daemon'; echo "Kotlin daemon stopped."; fi
if pgrep -x adb >/dev/null; then adb kill-server 2>/dev/null; echo "adb server stopped."; fi
sleep 3

after=$(used_mb)
echo "Memory in use after:  ${after} MB  (came back: $((before - after)) MB)"
left=$(pgrep -fl 'qemu-system|GradleDaemon|KotlinCompileDaemon' ; reed_python)
[ -n "$left" ] && { echo "Still running:"; echo "$left"; exit 1; }
echo "Nothing Reed-related is running."
