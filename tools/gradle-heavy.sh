#!/bin/bash
# Heavy mode for Gradle (only when Terry has said heavy work is OK): runs ./gradlew with the caps from before quiet mode
# (Gradle 3 GB heap + 1 GB class data, Kotlin 1.5 GB + 512 MB, 4 workers, daemons idle 15 min).
#   tools/gradle-heavy.sh :app:assembleDebug
# Quiet mode (gradle.properties) is the default; see CLAUDE.md "Testing on devices".
cd "$(dirname "$0")/.." || exit 1
exec ./gradlew \
  "-Dorg.gradle.jvmargs=-Xmx3g -XX:MaxMetaspaceSize=1g -Dfile.encoding=UTF-8" \
  "-Pkotlin.daemon.jvmargs=-Xmx1536m -XX:MaxMetaspaceSize=512m" \
  -Dorg.gradle.workers.max=4 -Dorg.gradle.daemon.idletimeout=900000 "$@"
