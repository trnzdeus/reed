#!/usr/bin/env python3
"""The one-rerun rule's helpers for tools/device-test.sh and tools/ci-emulator-tests.sh (W10b, 5 Dec 2026).

  python3 -I tools/rerun-check.py failed <mark-file> <results-dir>
      The failed tests ("Class#method", comma-separated) in the result files written after <mark-file>.
  python3 -I tools/rerun-check.py verdict <mark-file> <results-dir>
      Judges a rerun from its result files: exit 0 only if at least one test really ran and none failed. A rerun in
      which every test was skipped (an on-request test whose argument was missing) ran nothing: exit 1, never a pass.
  python3 -I tools/rerun-check.py keep-args <the original arguments...>
      The arguments a rerun must keep (one per line): every option of the first run (e.g. the on-request
      "-Pandroid.testInstrumentationRunnerArguments.w7=true"), but not the Gradle tasks and not an earlier class /
      package filter (the rerun sets its own class filter).

Why: before W10b the rerun passed only "-P…class=<failed>", so an on-request test lost its argument, skipped itself on
the rerun and counted as "passed on its rerun" (TitleBreakRun, PicturePassRun and ImportTestBookRun in
docs/flaky-tests.md were real failures, not flaky tests).
"""
import os
import sys
import xml.etree.ElementTree as ET

FILTERS = ("-Pandroid.testInstrumentationRunnerArguments.class=",
           "-Pandroid.testInstrumentationRunnerArguments.package=")


def result_files(mark, folder):
    since = os.path.getmtime(mark)
    for root, _, names in os.walk(folder):
        for n in names:
            p = os.path.join(root, n)
            if n.endswith(".xml") and os.path.getmtime(p) > since:
                yield p


def cases(mark, folder):
    for f in result_files(mark, folder):
        try:
            tree = ET.parse(f)
        except ET.ParseError:
            continue
        for tc in tree.getroot().iter("testcase"):
            yield tc


def name(tc):
    return f'{tc.get("classname")}#{tc.get("name")}'


def failed(mark, folder):
    out = {name(tc) for tc in cases(mark, folder)
           if tc.find("failure") is not None or tc.find("error") is not None}
    print(",".join(sorted(out)))
    return 0


def verdict(mark, folder):
    ran = skipped = bad = 0
    for tc in cases(mark, folder):
        if tc.find("failure") is not None or tc.find("error") is not None:
            bad += 1
        elif tc.find("skipped") is not None:
            skipped += 1
        else:
            ran += 1
    print(f"rerun: {ran} passed, {skipped} skipped, {bad} failed")
    if bad:
        return 1
    if ran == 0:
        print("rerun: no test really ran (all skipped or no results): it counts as failed again, not a pass")
        return 1
    return 0


def keep_args(args):
    for a in args:
        if a.startswith("-") and not a.startswith(FILTERS):
            print(a)
    return 0


def main(argv):
    if len(argv) >= 3 and argv[0] in ("failed", "verdict"):
        return (failed if argv[0] == "failed" else verdict)(argv[1], argv[2])
    if argv and argv[0] == "keep-args":
        return keep_args(argv[1:])
    print(__doc__, file=sys.stderr)
    return 2


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
