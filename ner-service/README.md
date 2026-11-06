# NER container

Finds names, addresses, birth dates, salaries, health terms and identity numbers in a text and
returns **positions only** (`label`, `start`, `end`, `score`), never the matched string. It stores
nothing and logs counts and timings only. It is reached by `sensitive-data-service` inside the
compose network and is not published on the host.

```
GET  /health    -> {"status":"ok","engine":"gliner"}
POST /entities  {"text": "..."} -> {"entities":[{"label":"PERSON","start":8,"end":22,"score":0.93}]}
```

The engine is chosen at build time (`NER_ENGINE=gliner|spacy`, default `gliner`) and its model is
downloaded during the build, so the running container needs no network.

## Comparison on the gold set

`eval/gold.json`: 14 fictitious French texts, 28 expected entities (`python eval/benchmark.py
gliner spacy`). A prediction counts when the label is equal and it covers at least half of the
expected span. Machine: 8 CPU cores, no GPU. The set is small and written for this project, so the
figures are indicative, not a benchmark.

| Engine | Found / 28 | Missed | False detections | Time per 1,000 chars | Licence |
|---|---|---|---|---|---|
| GLiNER `urchade/gliner_multi-v2.1` | 26 | 2 | 11 | about 1.6 s | Apache-2.0 |
| spaCy `fr_core_news_md` | 12 | 16 | 5 | about 0.06 s | LGPL-LR |

Per type, GLiNER found all persons (12/12), addresses (3/3), birth dates (3/3), salaries (4/4) and
the identity number (1/1), and 3 of 5 health terms. spaCy found all persons (12/12) and nothing
else: it only knows persons among our six types. Most false detections of GLiNER are salary and
address lines that the gold set does not mark (for example a net pay next to the gross salary), so
the real false-detection rate is probably lower; the gold set was not corrected to hide this.

**Choice: GLiNER**, because it covers all six types and the specification needs more than names.
**Its limit is speed:** at about 1.6 s per 1,000 characters, a document of roughly 35,000
characters uses the 60 s allowed per document. Longer documents get `detectors.ner: timeout` and
the result comes from the rules and the LLM, which is reported, never hidden. spaCy is a possible
faster engine for names only (`--build-arg NER_ENGINE=spacy`). The ai4privacy token classifier
named in the specification was not evaluated, for lack of time.
