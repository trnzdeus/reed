# Ear check: does the narrator start each sentence at its saved time?

Uses Whisper (offline speech-to-text, `brew install whisper-cpp`, model `ggml-base.en.bin` in `~/.cache/whisper`).
Nothing is uploaded. Clips are copyrighted book audio: they stay in a temporary folder and are deleted afterwards.

1. Cut clips on the emulator (2 s before → 4 s after each checked sentence's saved start; synced chapters only):
   `./gradlew :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.earcheck=true -Pandroid.testInstrumentationRunnerArguments.class=com.trnzdeus.reed.audio.EarCheckClips`
2. `adb pull /sdcard/Android/data/com.trnzdeus.reed/files/earcheck <tmp>/clips`
3. `cd <tmp>/clips && ls *.wav | xargs -n 60 whisper-cli -m ~/.cache/whisper/ggml-base.en.bin -ojf -np -nfa --dtw base.en -t 8`
4. `python3 -I score.py <tmp>/clips` (which words are heard when), then `python3 -I onset.py <tmp>/clips` (compares with
   the exact voice onset in the loudness; Whisper's word times run ~110 ms behind the real onset).
5. Delete `<tmp>/clips` and `adb shell rm -rf /sdcard/Android/data/com.trnzdeus.reed/files/earcheck`.

Whisper often stamps the first word of a clip near 0 s: for sentences that look >0.5 s late, re-check by transcribing
only the 2 s before the saved time (late only if the sentence's first words are heard there).
