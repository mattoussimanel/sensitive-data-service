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

The first comparison below used the **14 original fictitious French texts, 28 expected entities**
(the first 14 texts of `eval/gold.json`, which now has 78; see "Precision and recall" further
down). It was measured with the first matching rule: a prediction counts when the label is equal
and it covers at least half of the expected span. Machine: 8 CPU cores, no GPU. The set is small
and written for this project, so the figures are indicative, not a benchmark.

| Engine | Found / 28 | Missed | False detections | Time per 1,000 chars | Licence |
|---|---|---|---|---|---|
| GLiNER `urchade/gliner_multi-v2.1` | 26 | 2 | 11 | 1.6 to 3.1 s (two runs on the gold set); about 1.7 s on a 12,000-character CSV | Apache-2.0 |
| spaCy `fr_core_news_md` | 12 | 16 | 5 | about 0.06 s | LGPL-LR |

Per type, GLiNER found all persons (12/12), addresses (3/3), birth dates (3/3), salaries (4/4) and
the identity number (1/1), and 3 of 5 health terms. spaCy found all persons (12/12) and nothing
else: it only knows persons among our six types. Most false detections of GLiNER are salary and
address lines that the gold set does not mark (for example a net pay next to the gross salary), so
the real false-detection rate is probably lower; the gold set was not corrected to hide this.

**Window size matters.** GLiNER keeps at most 384 tokens and silently drops the rest. On the
fictitious 200-row customer export (200 names), windows of 1,000 characters found 25 names,
600 found 75, 400 found 189 and 250 found 213 (some of them wrong), in 18 to 26 s. The engine
uses **400-character windows with a 40-character overlap**; the gold set gives the same counts
with 400 as with 1,000 (26 found, 11 false), because its texts are short.

## Precision and recall

`python eval/benchmark.py gliner --details` on `eval/gold.json`: 78 fictitious texts, 282 expected
entities (the 14 originals plus 64 generated: 12 payslips with six wordings of the net, customer
letters, medical notes, HR notes, passports, 16 texts with no personal data, 4 long salary lists).
A second set, `eval/gold_unseen.json` (64 texts, 254 entities, other names and amounts and six
wordings of the net that the first set does not contain), checks that a change is not tuned to the
first one: `GOLD_FILE=eval/gold_unseen.json python eval/benchmark.py gliner`.

The matching rule is by **covered area**, because the service only needs the area to mask: an
expected entity is found when the predictions of its type cover at least half of it together, and a
prediction is false only when it touches no expected entity of its type. (The first rule counted a
split address, "street" and "postcode city", as one miss and two false detections.)

| | Found | Precision | Recall |
|---|---|---|---|
| Labels as first written, `eval/gold.json` | 206 / 282 | 0.85 | 0.73 |
| Labels as first written, `eval/gold_unseen.json` | 179 / 254 | 0.87 | 0.70 |
| **Current labels, `eval/gold.json`** | **223 / 282** | 0.84 | **0.79** |
| **Current labels, `eval/gold_unseen.json`** | **193 / 254** | 0.85 | **0.76** |

Per type, current labels on `eval/gold.json`: persons 112/112, birth dates 19/19, identity numbers
7/7, addresses 36/37, health 13/15, salaries 36/92.

What changed, and what each step did:
- **A label for the net pay** ("montant net à payer sur un bulletin de paie"): the net of a payslip
  was missed 12 times out of 12, now 0 of 12 on the first set and **3 of 12** on the unseen set
  (the wordings "Montant net versé" and "Reste à percevoir" still escape).
- **Two more health labels** ("maladie", "blessure, pathologie ou traitement") and a threshold of
  0.35: health recall 0.60 to 0.87 on the first set, 0.50 to 0.90 on the unseen one.
- **A generic salary-amount label made things worse.** GLiNER chooses between the labels, so they
  compete: adding "montant d'une rémunération en euros" lowered both salary and health recall. The
  order of the labels also moves the result a little (5 or 3 missed nets on the unseen set).

**What is still wrong**
- **A salary written as a bare amount** ("Name ; 45,000.00 EUR", no word such as "salary" around
  it) is not found: 56 of 56 in the four long lists, with every label tried. This is the whole
  remaining salary recall gap on the first set. A rule that links an amount to a person on the
  same line would be needed.
- **The label words themselves** ("Salaire brut", "Rémunération annuelle brute") and the amount of
  the employee contributions are sometimes tagged as a salary: salary precision is 0.48.
- Both sets are written and generated by the same person from templates: they show where the
  service is wrong, they do not give a rate for real documents.

**Choice: GLiNER**, because it covers all six types and the specification needs more than names.
**Its limit is speed:** at about 1.7 s per 1,000 characters (CSV, 8 cores), a document of roughly
20,000 to 35,000 characters uses the 60 s allowed per document. Longer documents get `detectors.ner: timeout` and
the result comes from the rules and the LLM, which is reported, never hidden. spaCy is a possible
faster engine for names only (`--build-arg NER_ENGINE=spacy`). The ai4privacy token classifier
named in the specification was not evaluated, for lack of time.
