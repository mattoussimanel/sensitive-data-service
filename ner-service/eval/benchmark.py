"""Compares NER engines on the fictitious gold set: counts, precision, recall and F1 per type.

Usage (from ner-service/):  python eval/benchmark.py gliner spacy [--details]
--details also lists every missed and every false entity. Only use it with this fictitious set:
it prints the matched text.
An expected entity is found when the predictions of the same type cover at least half of it
together (the service only needs the area, not exact boundaries). A prediction is false only when
it touches no expected entity of its type.
"""
import json
import os
import sys
import time
from collections import defaultdict

sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))

from engines import LABELS, load_engine  # noqa: E402

GOLD = os.environ.get("GOLD_FILE", os.path.join(os.path.dirname(__file__), "gold.json"))


def gold_spans(item):
    spans = []
    for label, value in item["spans"]:
        start = item["text"].index(value)
        spans.append({"label": label, "start": start, "end": start + len(value)})
    return spans


def evaluate(engine, items):
    counts = {label: defaultdict(int) for label in LABELS}
    chars, seconds = 0, 0.0
    problems = []
    for item in items:
        begin = time.perf_counter()
        predicted = engine.extract(item["text"])
        seconds += time.perf_counter() - begin
        chars += len(item["text"])
        gold = gold_spans(item)
        for span in gold:
            if covered(span, [p for p in predicted if p["label"] == span["label"]]):
                counts[span["label"]]["found"] += 1
            else:
                counts[span["label"]]["miss"] += 1
                problems.append((item["id"], "MISSED", span["label"], item["text"][span["start"]:span["end"]]))
        for p in predicted:
            if p["label"] in counts and not any(touches(p, g) for g in gold if g["label"] == p["label"]):
                counts[p["label"]]["false"] += 1
                problems.append((item["id"], "FALSE", p["label"], item["text"][p["start"]:p["end"]]))
    return counts, chars, seconds, problems


def touches(a, b):
    return min(a["end"], b["end"]) > max(a["start"], b["start"])


def covered(span, same_label):
    """True when the entities of the same type cover at least half of the expected span (together)."""
    length = span["end"] - span["start"]
    marked = set()
    for p in same_label:
        marked.update(range(max(p["start"], span["start"]), min(p["end"], span["end"])))
    return len(marked) * 2 >= length


def ratio(numerator, denominator):
    return numerator / denominator if denominator else float("nan")


def f1(precision, recall):
    return 2 * precision * recall / (precision + recall) if precision + recall else float("nan")


def main(names, details=False):
    with open(GOLD, encoding="utf-8") as handle:
        items = json.load(handle)
    total = sum(len(item["spans"]) for item in items)
    print(f"gold set: {len(items)} texts, {total} expected entities")
    for name in names:
        load_begin = time.perf_counter()
        engine = load_engine(name)
        engine.extract("warm up")
        load_seconds = time.perf_counter() - load_begin
        counts, chars, seconds, problems = evaluate(engine, items)
        print(f"\n== {name} (load {load_seconds:.1f} s, {seconds * 1000 / (chars / 1000):.0f} ms per 1,000 chars)")
        print(f"{'type':<11}{'expected':>9}{'found':>7}{'missed':>8}{'false':>7}{'precision':>11}{'recall':>8}{'F1':>6}")
        for label in LABELS:
            c = counts[label]
            row(label, c["found"] + c["miss"], c["found"], c["miss"], c["false"])
        found = sum(c["found"] for c in counts.values())
        false = sum(c["false"] for c in counts.values())
        row("ALL", total, found, total - found, false)
        if details:
            print("\nMISSED = expected but not found, FALSE = found but not expected (fictitious texts only)")
            for item_id, kind, label, value in problems:
                print(f"  {item_id:<22}{kind:<8}{label:<11}{value!r}")


def row(label, expected, found, missed, false):
    precision = ratio(found, found + false)
    recall = ratio(found, expected)
    print(f"{label:<11}{expected:>9}{found:>7}{missed:>8}{false:>7}"
          f"{precision:>11.2f}{recall:>8.2f}{f1(precision, recall):>6.2f}")


if __name__ == "__main__":
    arguments = [a for a in sys.argv[1:] if not a.startswith("--")]
    main(arguments or ["gliner"], details="--details" in sys.argv)
