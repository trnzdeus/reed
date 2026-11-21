# Step 47: sentence starts from word timings

Step 46 found that in 3–10% of sentences the first word (forced alignment) starts more than 0.3 s from the sync map's
sentence start. This step checks who is right there, and lets well-supported word times correct sentence starts.

## 1. Diagnosis: method and stop gate (written 21 Nov 2026, BEFORE running it)
- **Which sentences:** every sentence with a measured true start (the ear-check keys) whose first word has a word time
  more than 0.3 s from today's sync map start (the sync map after landmarks, as in the app).
- **The word times:** today's word pass (Step 46, word rules v1), run on the Mac with the app's Kotlin path.
- **Each such sentence is counted as:**
  - **word right:** the word time is within 0.3 s of the true start and closer than the sync map;
  - **map right:** the sync map is within 0.3 s and closer than the word time;
  - **neither:** both are more than 0.3 s off.
- **Also shown:** the same with the word time snapped to the voice onset (the landmark snap, `Landmarks.onsetNear`),
  because the sentence keys are snapped to the voice onset.
- **Books:** Dawnshard (held-out keys judged; tuning-set keys shown), Jekyll, The Call of the Wild, A Christmas Carol,
  Pride and Prejudice.
- **Stop gate:** go on to build the rule only if, pooled over the five books (Dawnshard by its held-out keys), the word
  time is right in at least 60% of these sentences AND it is right more often than the sync map on at least 4 of the 5
  books. Otherwise stop and report.
- **Small samples:** only a few % of ~500–1,100 keyed sentences per book disagree, so each book has only a few dozen.
