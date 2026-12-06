#!/usr/bin/env python3
"""W10: a plain summary of one unzipped "Export reports" file from Reed (tools/fetch-reports.sh prints it).

    python3 -I tools/sync-reports-summary.py local/reports/reed-sync-reports-2026-12-06

Per report: book, chapter, choice, note, what Reed tried, what changed, status; the pairing entries (listening verdicts
with scores) of that audio chapter; and the jumps, corrections and sync results within 5 minutes of the reported time.
Only numbers come from the logs (Reed never writes book text into them).
"""
import json
import os
import sys
import time

CHOICES = {"ahead": "the highlight is AHEAD of the voice", "behind": "the highlight is BEHIND the voice",
           "wrong_text": "wrong chapter or wrong text", "other": "something else"}
STATUS = {"fixed": "fixed on the phone", "still_wrong": "STILL WRONG", "exported": "exported (not fixed)", "trying": "fix didn't finish"}
KINDS = ["NOT_HEARD", "NO_TEXT", "CLEAR", "UNSURE"]  # OpeningCheck.Kind in order (the log stores its ordinal)
STATES = {1: "preparing", 2: "synced", 3: "unsure", 4: "guess", 5: "failed"}
NEAR_MS = 5 * 60 * 1000


def clock(ms):
    if ms is None:
        return "?"
    s = int(ms) // 1000
    return "%d:%02d:%02d" % (s // 3600, s // 60 % 60, s % 60)


def day(ms):
    return time.strftime("%d %b %Y %H:%M", time.localtime(int(ms) / 1000)) if ms else "?"


def read_log(path):
    out = []
    if not os.path.exists(path):
        return out
    with open(path, encoding="utf-8") as f:
        for line in f:
            if line.startswith("#") or line.startswith("id\t") or not line.strip():
                continue
            parts = line.rstrip("\n").split("\t")
            if len(parts) < 4:
                continue
            data = {}
            for kv in parts[3].split(";"):
                if "=" in kv:
                    k, v = kv.split("=", 1)
                    try:
                        data[k] = float(v)
                    except ValueError:
                        pass
            out.append({"id": int(parts[0]), "at": int(parts[1]), "kind": parts[2], "data": data})
    return out


def num(d, k):
    v = d.get(k)
    if v is None:
        return None
    return int(v) if float(v).is_integer() else v


def describe(e):
    d = e["data"]
    k = e["kind"]
    if k == "pairing":
        kind = num(d, "kind")
        kind = KINDS[kind] if isinstance(kind, int) and 0 <= kind < len(KINDS) else kind
        return "heard: %s, best section %s (%.2f), runner-up %s (%.2f), %s words; paired with section %s%s" % (
            kind, num(d, "best"), d.get("score", 0), num(d, "second"), d.get("second_score", 0), num(d, "heard_words"),
            num(d, "section") if "section" in d else num(d, "to_section"), " · DOUBTED" if d.get("doubted") == 1 else "")
    if k == "jump":
        return "jump %s → %s (sentence %s/%s)" % (clock(d.get("from_ms")), clock(d.get("to_ms")), num(d, "to_ch"), num(d, "to_s"))
    if k == "correction":
        return "Narrator is here at %s on sentence %s/%s (its start was %s, %d s away); highlight was on %s/%s" % (
            clock(d.get("at_ms")), num(d, "ch"), num(d, "s"), clock(d.get("old_start_ms")), int(d.get("away_ms", 0)) // 1000,
            num(d, "hl_ch"), num(d, "hl_s"))
    if k == "status":
        return "chapter %s %s%s" % (num(d, "audio_ch"), STATES.get(num(d, "state"), num(d, "state")),
                                     " in %d ms" % d["took_ms"] if "took_ms" in d else "")
    return k + " " + ", ".join("%s=%s" % (a, num(d, a)) for a in d)


def main(folder):
    about_path = os.path.join(folder, "about.json")
    if not os.path.exists(about_path):
        print("Not a Reed export (no about.json): " + folder)
        return 1
    about = json.load(open(about_path, encoding="utf-8"))
    print("\n== %s: %s reports from %s, Android %s, Reed %s (exported %s)" % (
        os.path.basename(folder), about.get("reports"), about.get("device_model"), about.get("android"),
        about.get("reed_version"), day(about.get("created_at"))))
    reports = sorted((json.load(open(os.path.join(folder, n), encoding="utf-8"))
                      for n in os.listdir(folder) if n.startswith("report-") and n.endswith(".json")),
                     key=lambda r: r.get("created_at", 0))
    for r in reports:
        log = read_log(os.path.join(folder, r.get("log_file") or ""))
        ch = r.get("audio_chapter")
        print("\n-- Report %s · %s · audio chapter %s (section %s) at %s · %s" % (
            r["id"], r.get("book_title"), ch, r.get("section"), clock(r.get("audio_ms")), day(r.get("created_at"))))
        print("   What's wrong: " + CHOICES.get(r.get("choice"), r.get("choice")))
        if r.get("note"):
            print("   Note: " + r["note"])
        changed = []
        if r.get("repaired_to") is not None or r.get("repaired_from") is not None:
            changed.append("re-paired section %s → %s" % (r.get("repaired_from"), r.get("repaired_to")))
        if r.get("starts_moved") is not None:
            changed.append("%s sentence starts moved" % r["starts_moved"])
        print("   Reed tried: %s; %s; outcome %s; status: %s" % (
            r.get("tried") or "nothing", ", ".join(changed) or "nothing changed", r.get("outcome"), STATUS.get(r.get("status"), r.get("status"))))
        pairing = [e for e in log if e["kind"] == "pairing" and num(e["data"], "audio_ch") == ch]
        if pairing:
            print("   Pairing of this chapter:")
            for e in pairing:
                print("     %s  %s" % (day(e["at"]), describe(e)))
        at = r.get("audio_ms")
        near = [e for e in log if e["kind"] in ("jump", "correction", "status", "playback", "output", "fix")
                and (at is None or any(abs(v - at) <= NEAR_MS for k, v in e["data"].items() if k.endswith("_ms") and k != "took_ms")
                     or num(e["data"], "audio_ch") == ch)]
        if near:
            print("   Around the reported time / this chapter (%d entries, last 25):" % len(near))
            for e in near[-25:]:
                print("     %s  %s" % (day(e["at"]), describe(e)))
        print("   Log: %d entries for this book" % len(log))
    return 0


if __name__ == "__main__":
    if len(sys.argv) != 2:
        print(__doc__)
        sys.exit(2)
    sys.exit(main(sys.argv[1]))
