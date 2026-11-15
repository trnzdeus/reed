# Ear check: does the narrator start each sentence at its saved time?

Uses Whisper (offline speech-to-text, `brew install whisper-cpp`, model `ggml-base.en.bin` in `~/.cache/whisper`).
Nothing is uploaded. The clips are copyrighted book audio: they live in a temporary folder and are deleted at the end.

## Run it
```
tools/earcheck/run.sh            # 80 sentences per synced chapter, spread evenly
OFFSET=0.5 tools/earcheck/run.sh # a fresh sample: the sentences halfway between those (for checking tuned settings)
RESYNC=false tools/earcheck/run.sh # check the saved times as they are (don't first redo chapters an older engine synced)
```
It runs the on-phone helper `EarCheckClips` through `tools/device-test.sh` (which protects Reed's data), so:
1. Chapters synced by an older engine are synced again first.
2. A 6 s clip is cut around each checked sentence's saved start (2 s before, 4 s after), plus `sentences.tsv` and
   `names.txt` (the book's character names).
3. `earcheck.py` listens with Whisper, prompted with the names (plus `--extra-names`), and reports per chapter:
   correct / early / late / not recognised, and a diagnosis of every miss.

## How it decides
- Whisper says which words are spoken when. Its word times run ~110 ms behind the real voice onset, so the time is
  refined with the clip's loudness (the nearest point where quiet turns into voice).
- Whisper often stamps a clip's first word near 0 s. So anything that looks more than 0.5 s off is re-checked by
  listening to part of the clip only:
  - looks late: only the 2 s before Reed's time (late only if the sentence's first words are heard there);
  - looks early: only from Reed's time (early only if something else is heard first).

## Tuning the aligner on real chapters
- `EarCheckClips#exportAlignerInput` (`-e aligndata true`) exports each synced chapter's loudness per 10 ms and its
  sentences' syllable units, paragraph flags and (since Step 40) spoken text: no sound. Into git-ignored testdata/ only.
- `earcheck.py --truth truth.tsv` writes the measured true starts.
- `REED_TUNING_DIR=<folder> ./gradlew :sync-engine:test --tests '*RealChapterTuning*' --rerun` scores settings against
  them (`REED_TUNING_GRID=1` for the full grid).

## Word starts (Step 40: how well the sweep follows the voice)
- `WORDS=file tools/earcheck/run.sh …` (`earcheck.py --word-truth`) also writes the word starts Whisper hears inside
  each clip's sentence: audio chapter, sentence, the character where the word starts, true ms. A word counts only in a
  run of 3+ exactly matched words (edges left out); Whisper's ~110 ms delay is taken off.
- `python3 -I tools/earcheck/wordtimes.py <aligner folder> <whisper folder>`: the same from whole-file transcripts (one
  DTW transcript per audio chapter, `01.json` = chapter 0), e.g. Jekyll & Hyde.
- `REED_PHONEMES=tune|judge|scale ./gradlew :sync-engine:test --tests '*PhonemeStudy*' -i --rerun` compares syllables
  and phonemes (docs/results-phonemes.md). Tune only on the tuning set (`truth.tsv`, `words.tsv`).

## A whole book's answer key from transcripts (Step 40c)
`python3 -I tools/earcheck/transcript_truth.py <aligner folder> <whisper folder> <audio files…>` measures EVERY
sentence it can find (one DTW transcript per audio file / chapter), with the same rule as the clips: Whisper − 110 ms,
snapped to the voice onset at 1 ms, no calibration. Re-measure the whole key whenever the method changes, never only
the sentences that look wrong.

