#!/bin/bash
# Stops everything Reed-related on the Mac in one go and prints how much memory came back (quiet mode, Terry 27 Nov 2026).
#   tools/free-memory.sh
# Stops: the Pixel_8 emulator (tools/emulator.sh stop: it saves its quick-boot snapshot; Reed's data on the emulator's
# disk is never touched), adb's server, Gradle's and Kotlin's daemons, and Python processes started from this project
# (Whisper / the ear check, Kokoro, the experiment scripts): matched by this folder's path or the project's virtual envs.
# It also puts quiet mode back (the four Gradle lines in gradle.properties; tools/gradle-heavy.sh only passes its bigger caps
# on the command line, so stopping the daemons it started is all it takes) and ends with proof the Mac is light: the 5
# programs using the most memory, memory pressure, swap and free disk.
# Nothing is deleted. Safe to run at any time (also unattended, as a safety net); running it twice does nothing new.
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

if pgrep -f "qemu-system.*-avd" >/dev/null; then
  # emulator.sh stop = adb emu kill (saves the quick-boot snapshot); if that hangs for 90 s, ask qemu to quit, then force it
  ( tools/emulator.sh stop ) & stopper=$!
  for _ in $(seq 90); do pgrep -f "qemu-system.*-avd" >/dev/null || break; sleep 1; done
  if pgrep -f "qemu-system.*-avd" >/dev/null; then
    echo "The emulator didn't stop in 90 s: asking it to quit."; pkill -TERM -f "qemu-system.*-avd"; sleep 15
    pkill -KILL -f "qemu-system.*-avd" 2>/dev/null
  fi
  kill "$stopper" 2>/dev/null
fi
pids=$(reed_python)
if [ -n "$pids" ]; then echo "Stopping Reed's Python processes: $(echo $pids)"; kill $pids 2>/dev/null; sleep 3; kill -9 $pids 2>/dev/null; fi
if pgrep -f 'GradleDaemon|GradleWrapperMain' >/dev/null; then ./gradlew --stop -q 2>/dev/null; echo "Gradle daemons stopped."; fi
if pgrep -f 'GradleDaemon|GradleWorkerMain' >/dev/null; then sleep 5; pkill -f 'GradleDaemon|GradleWorkerMain'; fi
if pgrep -f 'KotlinCompileDaemon|kotlin-daemon' >/dev/null; then pkill -f 'KotlinCompileDaemon|kotlin-daemon'; echo "Kotlin daemon stopped."; fi
if pgrep -x adb >/dev/null; then adb kill-server 2>/dev/null; echo "adb server stopped."; fi
sleep 3

# quiet mode back: the four lines in gradle.properties (put back if anything changed them)
fix() { grep -qxF "$1=$2" gradle.properties || { sed -i '' "/^$1=/d" gradle.properties; echo "$1=$2" >> gradle.properties; echo "Put back: $1=$2"; }; }
fix org.gradle.jvmargs "-Xmx1536m -XX:MaxMetaspaceSize=512m -Dfile.encoding=UTF-8"
fix kotlin.daemon.jvmargs "-Xmx1g -XX:MaxMetaspaceSize=256m"
fix org.gradle.workers.max 2
fix org.gradle.daemon.idletimeout 60000
echo "Quiet mode: 2 workers, Gradle 1.5 GB, Kotlin 1 GB, daemons quit after 60 s idle (gradle.properties checked)."

after=$(used_mb)
echo "Memory in use after:  ${after} MB  (came back: $((before - after)) MB)"
left=$(pgrep -fl 'qemu-system|GradleDaemon|KotlinCompileDaemon' ; reed_python)
echo; echo "Top 5 memory users:"; ps -axo rss=,comm= | sort -rn | head -5 | awk '{printf "  %6d MB  %s\n", $1/1024, $2}'
echo "$(memory_pressure | tail -1)"; echo "Swap: $(sysctl -n vm.swapusage)"; echo "Free disk: $(df -h / | awk 'NR==2 {print $4}')"
[ -n "$left" ] && { echo "Still running:"; echo "$left"; exit 1; }
echo "Nothing Reed-related is running."
