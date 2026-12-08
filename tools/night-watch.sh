#!/bin/bash
# A live progress view of a night or weekend run (P1, Terry 8 Dec 2026: "why can't the terminal show a progress bar?").
#   tools/night-watch.sh          refreshes every 5 s until Ctrl+C; closing the window never affects the run
#   tools/night-watch.sh --once   prints the view once and exits (tests, or to paste somewhere)
# It only READS: the run's state folder (~/Library/Logs/reed-night-state, written by tools/night.sh), the run's log,
# docs/todo.md as it is on main (local git), the battery and the memory pressure. No network, nothing written.
# The jobs bar is exact (night.sh's own item rules); the time and cap bars are honest estimates ("about").
# The step line comes from tools/night-step.sh, which each Claude run calls at every step of its item.
# One Python process that sleeps between refreshes (macOS's own python3; nothing to install): ~1-3 ms of CPU each.
# Tests: tools/test/test-night-watch.sh (a fake state folder; also on CI).
cd "$(dirname "$0")/.." || exit 1
exec python3 -I -c '
import os, re, subprocess, sys, time

STATE = os.environ.get("REED_NIGHT_STATE") or os.path.expanduser("~/Library/Logs/reed-night-state")
BATT_FLOOR = int(os.environ.get("REED_BATT_FLOOR", "25"))   # as in tools/night.sh
STALE_S = 900                                              # a heartbeat older than 15 min is a warning
W, BARW = 80, 20

# the list, with tools/night.sh s own rules: this awk is identical to night.sh s items() (the test checks it)
ITEMS_SH = r"""awk '"'"'/^ *R?[A-Z]?[0-9]+[a-z]?\. /{if(it!="")print it; it=$0; next} /^   /{if(it!=""){it=it" "$0}; next} {if(it!="")print it; it=""} END{if(it!="")print it}'"'"' | grep '"'"'\[night\]'"'"' | sed -E '"'"'s/^ *([A-Za-z]*[0-9]+[a-z]?)\. /\1\t/'"'"'"""
NOT_RUNNABLE = re.compile(r"(^| )(DONE|BLOCKED) [0-9]")

def now(): return int(os.environ.get("REED_WATCH_NOW") or time.time())
def hm(t): return time.strftime("%a %H:%M", time.localtime(t))
def read(p, d=""):
    try:
        with open(p, encoding="utf-8", errors="replace") as f: return f.read()
    except OSError: return d
def st(name): return os.path.join(STATE, name)
def mtime(p):
    try: return int(os.stat(p).st_mtime)
    except OSError: return 0
def num(s, d=0):
    try: return int(s.strip())
    except (ValueError, AttributeError): return d
def run(cmd, inp=None):
    try: return subprocess.run(cmd, input=inp, capture_output=True, text=True, timeout=10).stdout
    except Exception: return ""
def words(s):
    s = max(0, int(s)); h, m = s // 3600, s % 3600 // 60
    return "%d min" % m if h == 0 else ("%d h" % h if m == 0 else "%d h %d min" % (h, m))
def bar(d, t):
    t = max(1, t); n = min(BARW, max(0, (max(0, d) * BARW + t // 2) // t))
    return "[" + "\u2588" * n + "\u2591" * (BARW - n) + "]"
def fit(l): return l if len(l) <= W else l[:W - 1] + "\u2026"

_items_cache = {}
def items(text):  # [(id, whole text)] of every [night] item
    if text not in _items_cache:
        out = run(["bash", "-c", ITEMS_SH], text)
        _items_cache.clear(); _items_cache[text] = [tuple(l.split("\t", 1)) for l in out.splitlines() if "\t" in l]
    return _items_cache[text]
def item_cap(line):
    m = re.search(r"Cap ([0-9.]+) ?h", line); return int(float(m.group(1) if m else 4) * 3600)
def item_title(line):
    t = re.sub(r"\[[a-z]+\]", "", line).strip()
    return re.sub(r"\.$", "", re.sub(r"\. .*", "", re.sub(r" \(.*", "", t)))

_main = {"rev": None, "text": ""}
def todo_now():
    if os.environ.get("REED_TODO"): return read(os.environ["REED_TODO"])
    rev = (mtime(".git/refs/heads/main"), mtime(".git/packed-refs"))   # main moved → read the list again
    if rev != _main["rev"]: _main.update(rev=rev, text=run(["git", "show", "main:docs/todo.md"]))
    return _main["text"]
_start = {"st": None, "ids": []}
def start_ids(t0):  # the runnable items when the run started (cached per run)
    if _start["st"] != t0:
        if os.environ.get("REED_TODO_AT_START"): text = read(os.environ["REED_TODO_AT_START"])
        elif os.environ.get("REED_TODO"): text = read(os.environ["REED_TODO"])
        else:
            c = run(["git", "rev-list", "-1", "--before=@%d" % t0, "main"]).strip()
            text = run(["git", "show", c + ":docs/todo.md"]) if c else ""
        _start.update(st=t0, ids=[i for i, l in items(text) if not NOT_RUNNABLE.search(l)])
    return _start["ids"]

_slow = {}
def every30(key, fn):  # battery and memory change slowly: asked at most every 30 s
    t = time.time()
    if key not in _slow or t - _slow[key][0] >= 30: _slow[key] = (t, fn())
    return _slow[key][1]
def power():
    f = os.environ.get("REED_FAKE_POWER_FILE")
    return read(f) if f else every30("power", lambda: run(["pmset", "-g", "batt"]))
def pressure():
    return os.environ.get("REED_FAKE_PRESSURE") or every30("mem", lambda: run(["sysctl", "-n", "kern.memorystatus_vm_pressure_level"]).strip())
def alive():
    pid = num(read(st("pid")), -1)
    if pid <= 0: return False
    try: os.kill(pid, 0); return True
    except PermissionError: return True
    except OSError: return False

def view():
    t = now(); out = []
    if not os.path.exists(st("started")): return ["Reed night run \u00b7 none has been started on this Mac yet"]
    s0 = num(read(st("started"))); until = num(read(st("until")), s0)
    log = os.environ.get("REED_NIGHT_LOG") or os.path.expanduser("~/Library/Logs/reed-night-%s.log" % time.strftime("%Y-%m-%d", time.localtime(s0)))
    lines = read(log).splitlines()
    starts = [i for i, l in enumerate(lines) if re.search(r" (night|weekend) run: start ", l)]
    runlog = lines[starts[-1]:] if starts else lines   # a day s log can hold several runs: only this one s part
    kind = "weekend" if runlog and " weekend run: start " in runlog[0] else "night"
    def last_match(pat):
        for l in reversed(runlog):
            m = re.search(pat, l)
            if m: return m
        return None

    if not alive():
        why = last_match(r"the item loop stopped: (.*)"); url = last_match(r"report issue: (.*)")
        return ["Reed %s run \u00b7 no run is going" % kind,
                "Last   started %s \u00b7 ended %s" % (hm(s0), read(st("ended")).strip() or "?"),
                "Why    " + (why.group(1) if why else "not in the log"),
                "Report " + (url.group(1) if url else "no report issue in the log"),
                "Start one: tools/night.sh 5   or   tools/night.sh --until \"Wed 06:30\""]

    every = items(todo_now()); text_of = dict(every)
    now_ids = [i for i, l in every if not NOT_RUNNABLE.search(l)]
    ids = list(dict.fromkeys(start_ids(s0) + now_ids))
    blocked = sum(1 for i in ids if i not in now_ids and re.search(r"(^| )BLOCKED [0-9]", text_of.get(i, "")))
    done = len(ids) - len(now_ids) - blocked

    out.append("Reed %s run \u00b7 started %s \u00b7 stops %s" % (kind, hm(s0), hm(until)))
    span, used, left = until - s0, min(t - s0, until - s0), until - t
    out.append("Time   %s  about %s used \u00b7 %s left" % (bar(used, span), words(used), words(left)) if left > 0
               else "Time   %s  the stop time has passed: winding down" % bar(1, 1))
    out.append("Jobs   %s  %d of %d done \u00b7 %d blocked" % (bar(done, len(ids)), done, len(ids), blocked))

    cur = read(st("current")).strip(); iid = ""
    if cur:
        iid = cur.split()[0]; t0 = mtime(st("current")); line = text_of.get(iid, "")
        cap = item_cap(line); usedi = num(read(st("used-" + iid))) + t - t0
        out.append("Now    %s %s" % (iid, item_title(line)))
        out.append("       %s  about %s of its %s cap" % (bar(usedi, cap), words(usedi), words(cap)))
        step = read(st("step")).strip().splitlines()
        if step and mtime(st("step")) >= t0:
            out.append("       " + re.sub(r"^([0-9]+)/([0-9]+) +", r"step \1 of \2: ", step[0]))
        else: out.append("       (no step written yet)")
    elif left <= 0: out.append("Now    winding down: the report, then a light Mac")
    else: out.append("Now    between items")
    nxt = [i for i in now_ids if i != iid]
    out.append("Next   " + (nxt[0] if nxt else "nothing after this"))
    m = last_match(r"^\S+ (\d\d:\d\d):\d\d run \d+ \(item ([^)]*)\) ended: .*status (\S+)")
    if m:
        what = {"item-done": "done", "part-done": "part done (continues later)"}.get(m.group(3), "ended: " + m.group(3))
        out.append("Last   %s %s %s" % (m.group(1), m.group(2), what))
    else: out.append("Last   nothing finished yet in this run")

    age = t - num(read(st("heartbeat")))
    pw = power(); pct = re.search(r"[0-9]+%", pw); pct = pct.group(0) if pct else ""
    warn = []
    if not pw.strip(): batt = "power unknown"
    elif "AC Power" in pw.splitlines()[0]: batt = ("on charger " + pct).strip()
    else:
        batt = ("on battery " + pct).strip()
        warn.append("! On battery (%s): below %d%% the run winds down by itself." % (pct or "?", BATT_FLOOR))
    mem = {"1": "memory OK", "2": "memory pressure: warning", "4": "memory pressure: CRITICAL"}.get(pressure(), "memory ?")
    out.append("Health heartbeat %s ago \u00b7 %s \u00b7 %s" % (words(age), batt, mem))
    if os.path.exists(st("paused")):
        warn.append("! PAUSED since %s (from the phone or tools/night.sh pause): comment resume to go on." % read(st("paused")).strip())
    if os.path.exists(st("waiting")): warn.append("! Waiting: %s; then the same item continues." % read(st("waiting")).strip())
    if age > STALE_S: warn.append("! The heartbeat is %s old: the run may have stopped. Check: tools/night.sh status" % words(age))
    req = read(st("request"))
    if req.startswith("stop:"): warn.append("! Stopping: " + req[5:].strip())
    return out + warn

def show(): return "\n".join(fit(l) for l in view())

args = sys.argv[1:]
if args[:1] == ["--once"]: print(show()); sys.exit(0)
if args[:1] == ["--bench"]:   # for the test: CPU per refresh in the loop (this process + what it starts), in ms
    n = int(args[1]); show(); c0 = sum(os.times()[:4])
    for _ in range(n): show()
    print("%.1f" % ((sum(os.times()[:4]) - c0) * 1000 / n)); sys.exit(0)
import signal
signal.signal(signal.SIGTERM, lambda *_: sys.exit(0))   # closing the window: a quiet exit
try:
    while True:
        sys.stdout.write("\033[H\033[2J" + show() + "\n\n(refreshes every 5 s \u00b7 Ctrl+C closes this view; the run goes on)\n")
        sys.stdout.flush(); time.sleep(5)
except KeyboardInterrupt:
    print()
' "$@"
