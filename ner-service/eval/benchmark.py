"""Compares NER engines on the fictitious gold set. Prints counts only, never the texts.

Usage (from ner-service/):  python eval/benchmark.py gliner spacy
A predicted entity matches a gold span when the labels are equal and the overlap is at least half
of the gold span (partial boundaries are tolerated: the service only needs the area).
"""
import json
import os
import sys
import time
from collections import defaultdict

sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))

from engines import LABELS, load_engine  # noqa: E402

GOLD = os.path.join(os.path.dirname(__file__), "gold.json")


def gold_spans(item):
    spans = []
    for label, value in item["spans"]:
        start = item["text"].index(value)
        spans.append({"label": label, "start": start, "end": start + len(value)})
    return spans


def overlaps(a, b):
    overlap = min(a["end"], b["end"]) - max(a["start"], b["start"])
    return overlap > 0 and overlap * 2 >= (b["end"] - b["start"])


def evaluate(engine, items):
    counts = {label: defaultdict(int) for label in LABELS}
    chars, seconds = 0, 0.0
    for item in items:
        begin = time.perf_counter()
        predicted = engine.extract(item["text"])
        seconds += time.perf_counter() - begin
        chars += len(item["text"])
        gold = gold_spans(item)
        used = set()
        for span in gold:
            hit = next((i for i, p in enumerate(predicted)
                        if i not in used and p["label"] == span["label"] and overlaps(p, span)), None)
            if hit is None:
                counts[span["label"]]["miss"] += 1
            else:
                used.add(hit)
                counts[span["label"]]["found"] += 1
        for i, p in enumerate(predicted):
            if i not in used and p["label"] in counts:
                counts[p["label"]]["false"] += 1
    return counts, chars, seconds


def main(names):
    with open(GOLD, encoding="utf-8") as handle:
        items = json.load(handle)
    total = sum(len(item["spans"]) for item in items)
    print(f"gold set: {len(items)} texts, {total} expected entities")
    for name in names:
        load_begin = time.perf_counter()
        engine = load_engine(name)
        engine.extract("warm up")
        load_seconds = time.perf_counter() - load_begin
        counts, chars, seconds = evaluate(engine, items)
        print(f"\n== {name} (load {load_seconds:.1f} s, {seconds * 1000 / (chars / 1000):.0f} ms per 1,000 chars)")
        print(f"{'type':<11}{'expected':>9}{'found':>7}{'missed':>8}{'false':>7}")
        for label in LABELS:
            c = counts[label]
            print(f"{label:<11}{c['found'] + c['miss']:>9}{c['found']:>7}{c['miss']:>8}{c['false']:>7}")
        found = sum(c["found"] for c in counts.values())
        false = sum(c["false"] for c in counts.values())
        print(f"{'ALL':<11}{total:>9}{found:>7}{total - found:>8}{false:>7}")


if __name__ == "__main__":
    main(sys.argv[1:] or ["gliner"])
