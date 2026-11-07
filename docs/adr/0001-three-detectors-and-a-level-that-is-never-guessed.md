# ADR 0001: three detectors, and a level that is never guessed

**Status:** accepted. **Date:** 2026-11-04.

## Context
The service must tell how sensitive a document is. Some data has an exact shape (an IBAN has a
checksum), some does not (a name, a diagnosis), and some is only sensitive by context (an HR review).
No single technique does all three well.

## Options
1. Only exact rules: cheap, precise, but blind to names and health data.
2. Only an LLM: understands context, but slow, variable from one run to the next, and steerable by
   the text it reads.
3. Rules, a named-entity model (NER) and an LLM, combined.

## Decision
Option 3. The rules find what has an exact shape and give positions. The NER finds names, addresses,
salaries, health terms and gives positions. The LLM gives an overall level only.
A file that could not be analysed (scan, corrupted, password, detector timeout) has **no level**: it
is never reported as `LOW`.

## Consequences
- Each detector can fail alone: the answer says which ran (`detectors.rules/ner/llm`), and the level
  comes from the others.
- More moving parts than a single model, and a score whose weights are tuned on 11 documents (they may
  fit that set too closely).
