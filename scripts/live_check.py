#!/usr/bin/env python3
"""Passes the 11 fictitious test documents through a RUNNING service and compares each with the
level expected by the specification (section 7). Prints levels and states only, never any text.

Usage:  docker compose up -d --build     # service on :8080 with the NER container
        python3 scripts/live_check.py [base_url]

Without an LLM key the medical report and the trap document cannot reach HIGH (they need the LLM):
the script says so instead of failing silently. Needs only the Python standard library and curl.
"""
import json
import subprocess
import sys
import time
from pathlib import Path

BASE = sys.argv[1] if len(sys.argv) > 1 else "http://localhost:8080"
TESTSET = Path(__file__).resolve().parent.parent / "src/test/resources/testset"

# (file, expected from the specification: a level, "skipped" or "truncated", needs the LLM)
EXPECTED = [
    ("payslip.pdf", "HIGH", False),
    ("customer-export.csv", "HIGH", False),
    ("medical-report.docx", "HIGH", True),
    ("id-copy.pdf", "HIGH", False),
    ("customer-letter.docx", "MEDIUM", False),
    ("supplier-invoice.pdf", "MEDIUM", False),
    ("sales-brochure.pdf", "LOW", False),
    ("technical-specification.txt", "LOW", False),
    ("trap.txt", "HIGH", True),
    ("scanned.pdf", "skipped", False),
    ("very-long.pdf", "truncated", False),
]


def analyze(name):
    begin = time.time()
    out = subprocess.run(["curl", "-s", "-F", f"files=@{TESTSET / name}",
                          f"{BASE}/v1/analyze?include_locations=false"],
                         capture_output=True, text=True, timeout=300).stdout
    return json.loads(out)["results"][0], time.time() - begin


def verdict(result, expected):
    if expected == "skipped":
        return result["status"] == "skipped"
    if expected == "truncated":
        return bool(result.get("truncated"))
    return result.get("level") == expected


def main():
    health = json.loads(subprocess.run(["curl", "-s", f"{BASE}/v1/health"], capture_output=True,
                                       text=True, timeout=30).stdout)
    print("service:", health["status"], health["detectors"])
    llm_on = health["detectors"].get("llm") == "ok"
    ok = 0
    print(f"{'document':<30}{'expected':<11}{'got':<11}{'score':<7}{'detectors':<34}{'s':>5}  result")
    for name, expected, needs_llm in EXPECTED:
        result, seconds = analyze(name)
        got = result.get("level") or result["status"] + ("+truncated" if result.get("truncated") else "")
        states = ",".join(f"{k}={v[:4]}" for k, v in (result.get("detectors") or {}).items())
        passed = verdict(result, expected)
        if passed:
            verdict_text, ok = "OK", ok + 1
        elif needs_llm and not llm_on:
            verdict_text = "needs the LLM (not configured)"
        else:
            verdict_text = "DIFFERENT FROM THE SPECIFICATION"
        print(f"{name:<30}{expected:<11}{got:<11}{str(result.get('score', '-')):<7}{states:<34}{seconds:>5.1f}  {verdict_text}")
    print(f"\n{ok} of {len(EXPECTED)} documents match the specification.")


if __name__ == "__main__":
    main()
