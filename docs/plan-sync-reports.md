# Sync problem reports inside Reed (W10): DRAFT, waiting for the brief

**Status: BLOCKED (night 2026-12-05 RUN 4).** W10 says "write this plan first (parts a–f of the weekend brief, copied into
the plan)", but the weekend brief's parts a–f are not on this Mac: not in docs/, docs/inbox/, local/, the git history or
any commit message. Only the cap table in docs/plan-weekend.md names the pieces ("plan, DB, UI, logging, export, fetch
tool") and the weekend rules name one script, `tools/fetch-reports.sh` (run only when Terry types it). Nothing was built
and no branch was made: a reporting feature has a screen users see, so it isn't guessed.

To unblock: put the brief's parts a–f into docs/inbox/ (Claude in the Reed chat can write them there, or paste them into
a comment on the weekend issue). The next run copies them in below, replaces the draft outline and builds W10 in parts.

## Draft outline (from the cap table only; to be replaced by the real parts a–f)
This is only a guess at the shape, so the real brief can be checked against it quickly. Every point is open.
- **a. Where the user starts a report:** e.g. "Report a sync problem" in the long-press menu or the player sheet (needs
  a look decision; the design round or the brief decides).
- **b. What a report holds:** numbers only, never book text: book id, chapter (section) number, sentence IDs around the
  place, audio position, playback speed, sync offset, engine / finder / landmark / word-rule versions, the chapter's
  state (confident, unsure, guess, re-paired), the opening-check verdict, a short choice of what was wrong ("highlight
  ahead / behind / wrong chapter / other") and optional words from the user.
- **c. Database:** one additive table (would take DB v33, the next free version), a migration test and a pinned backup.
- **d. Logging:** a small rolling log of sync events for the book (chapter prepared, re-paired, starts moved, jumps),
  attached to each report; capped in size.
- **e. Export:** reports written as plain files (e.g. JSON) under Reed's own folder, optionally shared through Android's
  share sheet; no network.
- **f. Fetch tool:** `tools/fetch-reports.sh` copies the reports from the phone to the Mac over USB into local/
  (git-ignored), only when Terry types it; night runs never touch the phone.
