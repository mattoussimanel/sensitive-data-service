# ADR 0003: the NER is GLiNER, in a separate container, read in windows of 400 characters

**Status:** accepted. **Date:** 2026-11-06.

## Context
Names, addresses, salaries and health terms need a model. The service is Java; the good models are in
Python. The model must be chosen by measurement and have a licence compatible with the AGPL.

## Options (measured on 14 fictitious French texts, 28 expected entities, 8 CPU cores)
| Option | Found | False detections | Speed | Licence |
|---|---|---|---|---|
| GLiNER `gliner_multi-v2.1` | 26 of 28 | 11 | about 1.7 s per 1,000 characters | Apache-2.0 |
| spaCy `fr_core_news_md` | 12 of 28 (persons only) | 5 | about 0.06 s | LGPL-LR |
The ai4privacy classifier named in the specification was not evaluated.

## Decision
GLiNER, in its own container (Python), called over HTTP from the Java service. Windows of **400**
characters: on a 200-row customer export the model found 25 names with 1,000-character windows and 189
with 400, because it silently drops what exceeds 384 tokens.

## Consequences
- It is slow on CPU: a document of 20,000 to 35,000 characters or more can reach the 60 s limit; the
  answer then says `detectors.ner: timeout`.
- The container receives the full text. It is not published on the host, stores nothing and logs only
  counts and timings.
- The gold set is small and written for this project: the figures are indicative.
