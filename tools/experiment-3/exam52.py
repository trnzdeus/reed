#!/usr/bin/env python3
"""Step 52's sealed exam (27 Nov 2026): Experiment 3's code and the "path and ears" rule, FROZEN as merged at caa95ee,
run once on a book none of it has seen: Just So Stories (Gutenberg #32488, the illustrated 1912 edition) with Reynard T.
Fox's solo LibriVox reading (docs/test-material.md).

    tools/experiment-3/.venv/bin/python -I tools/experiment-3/exam52.py pictures   # OCR every picture (B and C)
    tools/experiment-2/.venv/bin/python -I tools/experiment-3/exam52.py decide     # the read / not-read decision + judge

Nothing in real_pictures.py, real_decide.py, decide.py, optalign.py or engines.py is changed: this script only points
their own main() at the exam book and at a folder of its own (work/exam52/), so Experiment 3's results stay as they were.
Needs (testdata/just-so-stories/, git-ignored): the EPUB, the 12 MP3s, sentences.tsv (AlignerTextTool#allSentences),
whisper/NN.json and truth-files.tsv (tools/earcheck/transcript_truth.py --book), and
work/exam52/work/real/places-jss.tsv (EXP3_PLACES=1 EXP3_EXAM=1, PicturePlacesExport).
"""
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
EXAM = os.path.join(HERE, "work/exam52")
os.makedirs(os.path.join(EXAM, "work/real"), exist_ok=True)

if sys.argv[1:] == ["pictures"]:
    import real_pictures
    real_pictures.BOOKS = {"jss": "testdata/just-so-stories/just-so-stories-gutenberg.epub"}
    real_pictures.HERE = EXAM
    real_pictures.main()
elif sys.argv[1:2] == ["decide"]:
    import real_decide
    real_decide.BOOKS = {"jss": ("just-so-stories", "just_so_stories_{:02d}_kipling_reynard_64kb.mp3")}
    real_decide.HERE = EXAM
    sys.argv = [sys.argv[0]] + sys.argv[2:]
    real_decide.main()
else:
    sys.exit(__doc__)
