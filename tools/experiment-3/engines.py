"""Experiment 3: the open-source OCR engines on the Mac, with one output shape for every engine.

Each engine turns one picture into lines, in its reading order:
    [{"text": str, "box": [x0, y0, x1, y1], "conf": float, "words": [{"text": str, "box": [...]}]}]

B: PaddleOCR PP-OCRv5 mobile, run here exactly as Reed would run it on onnxruntime (1.28.0, the same version as Reed):
   the detector (DB) finds text lines, each line is cut out straight and read by the recogniser (CTC), and the lines are
   put in reading order by `reading_order` (PaddleOCR itself only sorts top to bottom).
C: Tesseract 5 (Homebrew 5.5.4, LSTM engine) through its command line, with tessdata_fast or tessdata_best; its own
   page-layout analysis decides the reading order.
"""
import math
import os
import subprocess
import time

import cv2
import numpy as np
import pyclipper
import yaml

HERE = os.path.dirname(os.path.abspath(__file__))
MODELS = os.path.join(HERE, "models")


# ------------------------------------------------------------------ reading order (used for B; also offered to C)

def reading_order(lines):
    """Recursive XY-cut for one picture's lines:
    1. columns first: if a clear vertical gutter (≥ 0.8 line heights, no line crossing it) splits the region and every
       side's lines are prose-wide (median ≥ 5 line heights), read the columns left to right (a newspaper's columns);
       narrow "columns" (a ledger's dates, prices) are not columns: they belong to their rows;
    2. else cut at the WIDEST horizontal gap (a headline above columns, paragraphs, ledger rows) and read top to bottom;
    3. lines that overlap in height (one row): left to right."""
    if len(lines) <= 1:
        return list(lines)
    hs = sorted(l["box"][3] - l["box"][1] for l in lines)
    lh = max(4.0, hs[len(hs) // 2])

    def split(lo, hi, min_gap):
        order = sorted(lines, key=lambda l: l["box"][lo])
        out, cur, end, gaps = [], [order[0]], order[0]["box"][hi], []
        for l in order[1:]:
            g = l["box"][lo] - end
            if g >= min_gap:
                out.append(cur)
                gaps.append(g)
                cur = []
            cur.append(l)
            end = max(end, l["box"][hi])
        return out + [cur], gaps

    cols, _ = split(0, 2, 0.8 * lh)
    if len(cols) > 1 and all(sorted(l["box"][2] - l["box"][0] for l in g)[len(g) // 2] >= 5 * lh for g in cols):
        return [l for g in cols for l in reading_order(g)]
    rows, gaps = split(1, 3, 0.0)
    if len(rows) > 1:
        i = max(range(len(gaps)), key=lambda k: gaps[k])
        top = [l for g in rows[:i + 1] for l in g]
        bottom = [l for g in rows[i + 1:] for l in g]
        return reading_order(top) + reading_order(bottom)
    # boxes that overlap in height: one row, or turned lines (a note lying askew, a sign seen at an angle) whose
    # boxes overlap; group by the lines' centres (a new row when the centre drops by > 0.6 line heights)
    by_y = sorted(lines, key=lambda l: (l["box"][1] + l["box"][3]) / 2)
    out, row, last = [], [by_y[0]], (by_y[0]["box"][1] + by_y[0]["box"][3]) / 2
    for l in by_y[1:]:
        c = (l["box"][1] + l["box"][3]) / 2
        if c - last > 0.6 * lh:
            out += sorted(row, key=lambda q: q["box"][0])
            row = []
        row.append(l)
        last = c
    return out + sorted(row, key=lambda q: q["box"][0])


# ------------------------------------------------------------------ B: PaddleOCR PP-OCRv5 mobile

class Paddle:
    def __init__(self, rec="en_PP-OCRv5_mobile_rec_onnx", det="PP-OCRv5_mobile_det_onnx", limit=960, threads=4):
        import onnxruntime as ort
        t0 = time.perf_counter()
        so = ort.SessionOptions()
        so.intra_op_num_threads = threads
        so.log_severity_level = 3
        self.det = ort.InferenceSession(f"{MODELS}/{det}/inference.onnx", so, providers=["CPUExecutionProvider"])
        self.rec = ort.InferenceSession(f"{MODELS}/{rec}/inference.onnx", so, providers=["CPUExecutionProvider"])
        y = yaml.safe_load(open(f"{MODELS}/{rec}/inference.yml"))
        self.chars = ["<blank>"] + [str(c) for c in y["PostProcess"]["character_dict"]] + [" "]
        self.limit = limit
        self.load_s = time.perf_counter() - t0

    # -- detection
    def detect(self, img):
        h, w = img.shape[:2]
        r = self.limit / max(h, w)
        nh, nw = max(32, int(round(h * r / 32)) * 32), max(32, int(round(w * r / 32)) * 32)
        x = cv2.resize(img, (nw, nh)).astype(np.float32) / 255.0
        x = (x - [0.485, 0.456, 0.406]) / [0.229, 0.224, 0.225]
        pred = self.det.run(None, {"x": x.transpose(2, 0, 1)[None].astype(np.float32)})[0][0, 0]
        boxes = []
        mask = (pred > 0.3).astype(np.uint8)
        contours, _ = cv2.findContours(mask, cv2.RETR_LIST, cv2.CHAIN_APPROX_SIMPLE)
        for c in contours[:1000]:
            pts, side = self._mini_box(c)
            if side < 3:
                continue
            if self._score(pred, c) < 0.6:
                continue
            poly = self._unclip(pts, 1.5)
            if poly is None:
                continue
            pts, side = self._mini_box(poly.reshape(-1, 1, 2))
            if side < 5:
                continue
            pts[:, 0] = np.clip(pts[:, 0] / nw * w, 0, w)
            pts[:, 1] = np.clip(pts[:, 1] / nh * h, 0, h)
            boxes.append(pts.astype(np.float32))
        return boxes

    @staticmethod
    def _mini_box(contour):
        rect = cv2.minAreaRect(contour)
        p = sorted(cv2.boxPoints(rect).tolist(), key=lambda q: q[0])
        left = sorted(p[:2], key=lambda q: q[1])
        right = sorted(p[2:], key=lambda q: q[1])
        return np.array([left[0], right[0], right[1], left[1]], np.float32), min(rect[1])

    @staticmethod
    def _score(pred, contour):
        h, w = pred.shape
        c = contour.reshape(-1, 2)
        x0, x1 = np.clip(c[:, 0].min(), 0, w - 1), np.clip(c[:, 0].max(), 0, w - 1)
        y0, y1 = np.clip(c[:, 1].min(), 0, h - 1), np.clip(c[:, 1].max(), 0, h - 1)
        m = np.zeros((y1 - y0 + 1, x1 - x0 + 1), np.uint8)
        cv2.fillPoly(m, [(c - [x0, y0]).astype(np.int32)], 1)
        return cv2.mean(pred[y0:y1 + 1, x0:x1 + 1], m)[0]

    @staticmethod
    def _unclip(box, ratio):
        area = cv2.contourArea(box)
        length = cv2.arcLength(box, True)
        if length == 0:
            return None
        off = pyclipper.PyclipperOffset()
        off.AddPath(box.astype(np.int64).tolist(), pyclipper.JT_ROUND, pyclipper.ET_CLOSEDPOLYGON)
        out = off.Execute(area * ratio / length)
        return np.array(out[0], np.float32) if out else None

    # -- recognition
    def _crop(self, img, pts):
        w = int(max(np.linalg.norm(pts[0] - pts[1]), np.linalg.norm(pts[2] - pts[3])))
        h = int(max(np.linalg.norm(pts[0] - pts[3]), np.linalg.norm(pts[1] - pts[2])))
        dst = np.array([[0, 0], [w, 0], [w, h], [0, h]], np.float32)
        M = cv2.getPerspectiveTransform(pts, dst)
        crop = cv2.warpPerspective(img, M, (w, h), borderMode=cv2.BORDER_REPLICATE, flags=cv2.INTER_CUBIC)
        turned = h / max(w, 1) >= 1.5
        if turned:
            crop = np.rot90(crop)
        return crop, np.linalg.inv(M), turned, (w, h)

    def recognise(self, crop):
        h, w = crop.shape[:2]
        nw = max(16, int(math.ceil(48 * w / max(h, 1))))
        x = cv2.resize(crop, (nw, 48)).astype(np.float32) / 255.0
        x = (x - 0.5) / 0.5
        prob = self.rec.run(None, {"x": x.transpose(2, 0, 1)[None].astype(np.float32)})[0][0]  # (T, classes)
        ids, conf = prob.argmax(1), prob.max(1)
        text, frames, confs, last = [], [], [], 0
        for t, i in enumerate(ids):
            if i != last and i != 0:
                text.append(self.chars[i])
                frames.append(t)
                confs.append(conf[t])
            last = i
        return text, frames, len(ids), (float(np.mean(confs)) if confs else 0.0)

    def run(self, path):
        img = cv2.imread(path)  # BGR, as PaddleOCR reads pictures
        lines = []
        for pts in self.detect(img):
            if min(np.linalg.norm(pts[0] - pts[1]), np.linalg.norm(pts[0] - pts[3])) < 2:
                continue  # a box with no width or height (a speck)
            crop, Minv, turned, (cw, ch) = self._crop(img, pts)
            chars, frames, T, conf = self.recognise(crop)
            text = "".join(chars).strip()
            if not text or conf < 0.5:  # PaddleOCR's drop_score
                continue
            words, cur = [], []
            for c, f in zip(chars, frames):
                if c == " ":
                    if cur:
                        words.append(cur)
                    cur = []
                else:
                    cur.append((c, f))
            if cur:
                words.append(cur)
            wl = []
            for wd in words:
                # a word spans from just before its first letter's frame to just after its last's, along the line
                x0 = max(0.0, (wd[0][1] - 0.5) / T * cw)
                x1 = min(float(cw), (wd[-1][1] + 1.5) / T * cw)
                if turned:  # a line standing on its side (rare in books): its words share the line's box
                    x0, x1 = 0.0, float(cw)
                q = np.array([[[x0, 0], [x1, 0], [x1, ch], [x0, ch]]], np.float32)
                p = cv2.perspectiveTransform(q, Minv)[0]
                wl.append({"text": "".join(c for c, _ in wd), "box": [float(p[:, 0].min()), float(p[:, 1].min()),
                                                                      float(p[:, 0].max()), float(p[:, 1].max())]})
            lines.append({"text": text, "conf": conf, "words": wl,
                          "box": [float(pts[:, 0].min()), float(pts[:, 1].min()), float(pts[:, 0].max()), float(pts[:, 1].max())]})
        return reading_order(lines)


# ------------------------------------------------------------------ C: Tesseract

class Tesseract:
    def __init__(self, data="tessdata_fast", psm=3):
        self.data, self.psm = os.path.join(MODELS, data), psm
        self.load_s = None  # a new process per picture: loading is inside each picture's time

    def run(self, path):
        out = subprocess.run(["tesseract", path, "-", "--tessdata-dir", self.data, "-l", "eng", "--oem", "1",
                              "--psm", str(self.psm), "-c", "tessedit_create_tsv=1"], capture_output=True, text=True, timeout=120).stdout
        lines, order = {}, []
        for row in out.splitlines()[1:]:
            f = row.split("\t")
            if len(f) < 12 or f[0] != "5":
                continue
            text, conf = f[11].strip(), float(f[10])
            if not text or conf < 0 or not any(ch.isalnum() for ch in text):
                continue
            k = (f[2], f[3], f[4])  # block, paragraph, line
            if k not in lines:
                lines[k] = {"words": [], "confs": []}
                order.append(k)
            x, y, w, h = map(int, f[6:10])
            lines[k]["words"].append({"text": text, "box": [x, y, x + w, y + h]})
            lines[k]["confs"].append(conf / 100)
        res = []
        for k in order:
            ws = lines[k]["words"]
            res.append({"text": " ".join(w["text"] for w in ws), "conf": float(np.mean(lines[k]["confs"])), "words": ws,
                        "box": [min(w["box"][0] for w in ws), min(w["box"][1] for w in ws),
                                max(w["box"][2] for w in ws), max(w["box"][3] for w in ws)]})
        return res
