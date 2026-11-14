#!/usr/bin/env python3
"""Step 39: the loudness of a whole audio file as Reed measures it, computed on the Mac (for the chapter finder's
real-data test, which runs on the computer instead of the phone).

    python3 -I tools/mp3-loudness.py testdata/dawnshard-mp3-test.mp3 testdata/dawnshard-mp3.f32

One number per 10 ms frame: 10·log10(mean square) of the mono sound, −100 for silence. That's Reed's formula
(sync-engine LoudnessFrames). ffmpeg does the decoding and the maths (astats on blocks of exactly 10 ms); this script
only writes the numbers as little-endian 32-bit floats. ffmpeg's MP3 decoder drops the encoder's start delay (the
LAME tag), as the phone's player does, so frame 0 is the first real sound. Needs ffmpeg (brew install ffmpeg).
The output is the owner's audio, measured: it stays in testdata/ (git-ignored).
"""
import struct
import subprocess
import sys

src, dst = sys.argv[1], sys.argv[2]
rate = int(subprocess.run(
    ["ffprobe", "-v", "error", "-select_streams", "a:0", "-show_entries", "stream=sample_rate", "-of", "csv=p=0", src],
    check=True, capture_output=True, text=True).stdout.strip())
# 10 ms must be a whole number of samples: 22,050 Hz (LibriVox) would be 220.5, so such rates are doubled first
# (resampling doesn't change the loudness), otherwise 220-sample blocks drift ~0.2% (23 s over a 3-hour book)
work = rate if rate % 100 == 0 else rate * 2
block = work // 100  # samples per 10 ms
cmd = ["ffmpeg", "-v", "error", "-i", src, "-af",
       f"aresample={work},aformat=channel_layouts=mono,asetnsamples=n={block}:p=0,astats=metadata=1:reset=1,"
       "ametadata=print:key=lavfi.astats.Overall.RMS_level:file=-", "-f", "null", "-"]
count = 0
with open(dst, "wb") as out, subprocess.Popen(cmd, stdout=subprocess.PIPE, text=True) as p:
    buf = []
    for line in p.stdout:
        if not line.startswith("lavfi.astats.Overall.RMS_level="):
            continue
        v = line.split("=", 1)[1].strip()
        db = -100.0 if v in ("-inf", "inf", "nan") else max(-100.0, float(v))
        buf.append(db)
        if len(buf) >= 100_000:
            out.write(struct.pack("<%df" % len(buf), *buf)); count += len(buf); buf = []
    out.write(struct.pack("<%df" % len(buf), *buf)); count += len(buf)
print(f"{dst}: {count} frames of 10 ms ({count / 100:.1f} s of audio, {rate} Hz)")
