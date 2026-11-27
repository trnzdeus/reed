# Session 2026-11-27 16:03, Mac (quiet mode), item 0: the cloud / Mac / GitHub setup

**Done:** item 0 — Reed now runs from docs/todo.md, with a test pack and model mirror for the cloud, CI that can't lie,
standing prompts, session and daily reports, and the folder sync (merge 390c1dd).
**Waiting:** nothing for the Mac. List items 3+ are ready for the first cloud session once item 1 is set up.
**Does Terry need to do anything?** Yes, item 1 (the cloud environment) and 5 small questions in docs/todo.md; none blocks
the next item.

## 1. What's happening now
The setup is merged and pushed. CI on main passed with every suite at its minimum (run 45986224174); the new emulator
workflow passed end to end too (hand-started run 45987186646, 24 min: app 78, data 145, 0 failed, both at their
minimums). No list item was
started (as asked).

## 2. Done
- 83f8f7c — Test pack v1 and model mirror. Releases on the private repo:
  - **testpack-v1**: the four public-domain books' aligner folders plus TEST 51, 5 files, the biggest 21 MB, SHA256SUMS;
  - **models-v1**: the 5 model files, the same SHA-256s as speech/build.gradle.kts.
  - tools/fetch-testpack.sh, tested two ways (gh; a token only).
  - The floors check the pack's format and fail instead of skipping when REED_REQUIRE_FLOORS=1.
  - Gradle falls back to the mirror, tested with REED_FORCE_MIRROR=1.
- 42f987e — Copyright guard (pre-commit hook + CI; tested: it refused a testdata file) and test minimums.
- 4cfe127 — New triggers:
  - CI: main, on demand, "[ci]"/"[floors]"; docs-only and tags skip.
  - Emulator job: main, on demand, "[emulator]"; at most 3 a day by themselves.
  - Both check the test minimums.
- ac51fcc — Pinned backups (one per database version, never rotated; v31 pinned now), docs/flaky-tests.md,
  `mac-check.sh --room`, tools/minutes.sh.
- 249e385 — tools/daily-report.sh + daily-report.yml (07:00 IST), tools/sync-laptop.sh.
- f949019 — docs/prompts/cloud.md, day.md, heavy.md; tools/heavy.sh; docs/inbox/; cloud-setup.sh installs the hooks and
  CMUdict.
- 5742086 — docs/todo.md and CLAUDE.md "Sessions: cloud, Mac and GitHub"; docs/decisions.md.
- 390c1dd — the merge. Then 18 merged branches deleted on GitHub (main keeps their history).
- c52926a / 179e335 — the folder sync shown working: an inbox file pushed to main, main fast-forwarded, the file applied.

## 3. Needs your input
All in docs/todo.md "Questions for Terry", with recommendations:
1. One line for exact GitHub minutes (`gh auth refresh -h github.com -s user`). Blocks nothing.
2. The minutes plan after a week. Recommendation: stay on Free. Decide by 4 Dec.
3. A scheduled morning cloud session. Recommendation: yes, once item 1 works.
4. An automatic night heavy run. Recommendation: after a week of manual heavy runs, with an allowlist (never "skip all
   permissions").
5. Let the folder sync run by itself. macOS blocks background jobs in Documents. Recommendation: give one dedicated copy
   of bash Full Disk Access.

Plus list item 1: set up the cloud environment "Reed".

## 4. Problems found and how they were solved
- **The sync agent is blocked by macOS.**
  - Cause: the Reed folder is in Documents, and privacy protection blocks background jobs there.
  - Fix: question 5. Until then, Mac sessions run the sync at their start and end.
  - Next time: any new launchd job that touches the Reed folder needs the same access.
- **Creating the two releases made tags, and CI ran on them** (2 wasted runs).
  - Cause: CI ran on every push, tags included.
  - Fix: tags start nothing now.
- **A cap-skipped emulator run shows green on GitHub** (its test job is "skipped").
  - Cause: GitHub shows a workflow as green when a job is skipped.
  - Fix: the gate writes a notice, and reports must say "skipped by the daily cap".
  - The new emulator workflow was started once by hand to prove it end to end: run 45985956389.
- **A cap-skipped run cancelled the hand-started emulator run** (45985956389).
  - Cause: the "cancel older runs" rule covered the whole workflow, so even a run the cap then skipped cancelled it.
  - Fix: the rule is on the test job only (commit after d182b4c).
  - Proof: a new hand-started run, 45987186646: green, app 78 + data 145 tests, at their minimums.
- **CI's minimums step ran on a cancelled run and correctly refused 0 tests**; the next run passed with every suite at its
  minimum (CI 45986224174: app 243, archive 15, data 68, epub 64, sync-engine 166).
- **The billing API can't be read by this login.**
  - Fix: tools/minutes.sh estimates from this month's runs (about 570 of 2,000) and says so; question 1 makes it exact.
- **A test-pack download failed once.**
  - Cause: a passing network problem.
  - Fix: fetch-testpack.sh retries gh once before trying a token.

## 5. Process corrections
- Cloud sessions test for free, so GitHub runs only where it adds something (main, "[ci]", "[floors]", "[emulator]").
- No green without tests: every suite has a minimum; with REED_REQUIRE_FLOORS=1 the floors must really run (this session:
  5 books ran, including Dawnshard on the Mac).
- A backup of every database version is pinned forever (the v30 copy was lost once).
- Every session writes its own report; the daily report collects them.

## 6. Waiting for the Mac
Nothing.

## 7. Health
- GitHub minutes: about 570 used, about 1,430 left of 2,000 this month (estimate; question 1).
- Test counts against minimums, last CI on main: app 243, archive 15, data 68, epub 64, sync-engine 166; emulator: app 78,
  data 145. All at their minimums.
- Floors on the Mac this session: 5 of 5 books ran, all at their levels.
- Flaky tests: 1 in the last 7 days (ArchiveImportTest, 27 Nov).
- Open branches on GitHub: none besides main.
- Disk: 228 GB free.

## 8. Next
- Terry: item 1, the cloud environment.
- The first cloud session: item 3, 52d part 1, the contents fix (~1½ h).

Lesson you can reuse: write the rule down in the tool, not just in the notes ("a suite must run at least N tests", "only
these files may live here"), so the next session can't forget it.
