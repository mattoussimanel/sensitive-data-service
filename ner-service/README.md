# NER container

Finds names, addresses, birth dates, salaries, health terms, identity numbers and, since the
special categories work, trade union membership, religion and biometric data in a text and
returns **positions only** (`label`, `start`, `end`, `score`), never the matched string. It stores
nothing and logs counts and timings only. It is reached by `sensitive-data-service` inside the
compose network and is not published on the host.

```
GET  /health    -> {"status":"ok","engine":"gliner"}
POST /entities  {"text": "..."} -> {"entities":[{"label":"PERSON","start":8,"end":22,"score":0.93}]}
```

The engine is chosen at build time (`NER_ENGINE=gliner|spacy`, default `gliner`) and its model is
downloaded during the build, so the running container needs no network.

The model is loaded, and one extraction of a constant text runs, **when the container starts**,
before the first request is accepted (27 s measured on 8 cores). Until then the connection is refused, which is
what the health check of `docker-compose.yml` waits for before starting the service. A model that
cannot be loaded stops the container (exit code 3) instead of failing request after request.

**Logs** (`docker compose logs ner-service`): one line at the start, `model ready ms=25251` (the
model took 25 s here), then one line per request, for example `entities=6 chars=292 ms=651`. They
hold **numbers only**, never the text of a request nor of an entity: the tests fix the exact format
(`entities=<n> chars=<n> ms=<n>`). Until this was fixed the logger had no level of its own, it
inherited the root level (WARNING) and none of these lines was ever shown, although this README
said so. Each request used to be preceded by two uvicorn warnings ("Unsupported upgrade request", "No
supported WebSocket library"): the Java HTTP client asked for an HTTP/2 upgrade. It now speaks HTTP/1.1
only (`NerDetector`, fixed by a test), so these warnings are no longer expected: if they come back,
something calls the container with another client.

## Speed, and what was tried

On the development machine (8 cores, CPU only) one chunk of 4,000 characters (11 windows of 400) takes
about **8 s**, so about 10 pages of text in the 60 s budget of a document. Measured on 20 November 2026 with
the real model, on fictitious text; the machine is noisy (about 20 % between two identical runs):

| Tried | Result |
|---|---|
| `batch_predict_entities` (batches of 1 to 32) | No gain (8.0 to 8.3 s against 9.1 s for the loop), same result. |
| More torch threads | 1 thread 14.9 s, 2 threads 9.7 s, 4 threads 10.2 s, **8 threads 85 s** (oversubscription). Nothing above 2. |
| Dynamic int8 quantisation (the whole model, or the encoder only) | 1.4 to 1.8 times faster, but the model **finds nothing** (0 entities out of 132). Rejected. |
| Several windows at the same time, one torch thread each | 1.4 times faster in an isolated loop (34 windows), **5 % to 16 % in the service** (8.06 s against 8.47 s per chunk; 45 s against 54 s for two clients), same result: within the noise, kept because it is at least as fast and bounded. |

What the container does now:
- **The windows of all the requests go through one pool** of `NER_WORKERS` threads (4 by default), each
  window with `NER_TORCH_THREADS` torch threads (1 by default). Several requests at once never use more
  than `NER_WORKERS` cores. To go back to the old way: `NER_WORKERS=1 NER_TORCH_THREADS=4`.
- **A request abandoned by its client stops.** When the Java service gives up (its time budget passed) it
  closes the connection; the container notices within a quarter of a second, does not start the windows
  that have not begun, answers nothing, and logs `abandoned chars=<n> ms=<n>` (numbers only). Before, it
  went on computing for a client that was gone, which slowed the next requests down.

What would really make it faster, and is not done: a GPU, a smaller multilingual model (none is published
for GLiNER at this size), or an ONNX export with a calibrated quantisation.

## Dependencies and their security

The CI scans the Python dependencies with Trivy (`requirements*.txt`) and fails on a HIGH or CRITICAL
vulnerability that has a fix. Two limits to know:
- Trivy only reads files named exactly `requirements.txt`: the CI adds a pattern for
  `requirements-gliner.txt` and `requirements-spacy.txt`. Without it the scan reported "0" while
  `transformers` was never read.
- **Not covered**: `torch` (installed from the PyTorch index, no version pinned), the dependencies of
  the dependencies, and the base image `python:3.12-slim`.

`transformers` went from 4.57.6 to **5.22.1** because 4.57.6 had three HIGH vulnerabilities
(CVE-2026-4372 and CVE-2026-5241, code execution through `trust_remote_code`; CVE-2026-9856, file
write by path traversal), fixed in 5.10.0 at the latest. The container loads one fixed model offline
and never a model chosen by a user, so these were probably not exploitable here, but the fix was
available. `gliner` 0.2.30 requires `transformers` below 5.23.0, so 5.22.1 is the newest one
allowed: the next upgrade needs a new `gliner` first.
**Checked before accepting it**: the benchmark on the five fictitious sets (`gold`, `gold_unseen`,
`gold_special`, `gold_special_unseen`, `gold_special_accents`) gives the same counts as with 4.57.6,
and the 14 demo documents keep their level and their types (`scripts/live_check.py`). Run the same
measures before any upgrade of `transformers`, `gliner` or `torch`: a model library can change the
scores without any test failing.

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

## Special categories: trade union, religion, biometric data

Three more labels (`TRADE_UNION`, `RELIGION`, `BIOMETRIC`) were added to GLiNER, with their own
fictitious sets built by `python eval/make_special_gold.py`: `eval/gold_special.json` (72 texts, 48
expected entities, used to choose the labels) and `eval/gold_special_unseen.json` (67 texts, 45
entities, other wordings, not used to choose the labels). Each set has harmless sentences that reuse
the words ("syndicat d'initiative", "empreinte carbone", "temple grec") and company names
("Employeur: Atelier Exemple SAS", "SARL", "SA") to count false detections. Before the labels the NER
found none of these, since it had no label for them.

| | Tuning set | Held-out set |
|---|---|---|
| `TRADE_UNION` found / precision | 12 of 15, 1.00 | 12 of 15, 1.00 |
| `RELIGION` found / precision | 15 of 15, 0.88 | 9 of 15, 0.82 |
| `BIOMETRIC` found / precision | 12 of 18, 0.86 | 6 of 15, 1.00 |

What was learned, in the order it happened:
- **Describe the thing, not the person.** A label such as "délégué syndical ou syndiqué" tagged the
  person's name instead: person recall fell from 51/51 to 34/51. The labels kept are the plain words
  "centrale syndicale", "religion", "empreinte digitale" and "reconnaissance faciale ou vocale".
- **The model finds the word that carries the information, not the phrase around it.** It tags
  "CFDT" in "délégué syndical CFDT" and "islam" in "converti à l'islam". The expected span of the
  sets was changed to that word after a first measurement had counted every phrase as missed
  (trade union 0 of 15, religion 1 of 15 with the whole phrase expected). So **the words around the
  name stay readable after masking** ("délégué syndical ██"): a human review is needed.
- A "donnée biométrique" label found nothing the other two did not, so it was removed.
- **Company names were tagged as unions, twice.** First, running the whole service on the fictitious
  demo documents (`scripts/live_check.py`) showed the invoice and the brochure at `HIGH` and
  `MEDIUM`: "Atelier Exemple SAS" and "Fournitures Exemple SARL" were unions (0.47 to 0.60). A
  minimum score of 0.65 for `TRADE_UNION` (`MIN_SCORE`) hid that, but not the employer of the demo
  payslip: **"Employeur: Atelier Exemple SAS" scored 0.80**, higher than some real unions, so no
  minimum score can separate them. The `live_check.py` table only showed the level, which stayed
  `HIGH`, so the extra `TRADE_UNION` went unnoticed until the types were read. The cause is the
  label: the union acronyms in "syndicat ouvrier (CGT, CFDT, FO)" attract company forms (SAS, SARL).
- **Choosing another label.** Six wordings were compared on the 40 sentences with a union of the
  three special sets (found at a minimum score of 0.65), the company names, and the other texts:

  | Label | Unions found | Worst company name | Other false (>= 0.65) |
  |---|---|---|---|
  | "syndicat ouvrier (CGT, CFDT, FO)" (before) | 32 | 0.85 | 0 |
  | "syndicat de salariés" | 34 | 0.67 | 6 |
  | "syndicat de travailleurs" | 34 | 0.58 | 6 |
  | **"centrale syndicale"** (kept) | 33 | **0.37** | 6 |
  | "confédération syndicale des travailleurs" | 22 | at most 0.63 (companies and others together) | 0 |

  The other false detections of the new label are the homonyms "syndicat d'initiative" and
  "syndicat des copropriétaires". A company name is far more frequent than these in an HR document
  (every payslip has an employer), so the label with no company name was kept, and the homonyms are
  dropped by a short exclusion list on the text of the detection (`NOT_A_UNION`: "d'initiative",
  "mixte", "intercommunal", "de/des copropriété"), tested with a fake model. The simple label
  "syndicat" had been worse. The comparison used the three sets, so none of them is held-out for
  this choice.
- **No special minimum for `SALARY`.** With the previous union label the total of the invoice was
  tagged `SALARY` at 0.37 (the threshold went from 0.4 to 0.35 for the net pay and the health
  terms), which moved the invoice from 38 to 58. A minimum of 0.40 would have removed it, but also
  two real salaries ("68 500 EUR", "2 500 EUR"): for a redaction tool, missing a salary is worse
  than blacking out an invoice total. With the current labels the total is no longer tagged and the
  invoice is back to `MEDIUM` 38, but only because the labels compete: it can come back with the next
  label change, so `scripts/live_check.py` now prints the types found in each document.

**Accents.** The first two sets are written without accents, which real French documents have. A
third set, `eval/gold_special_accents.json` (47 texts, 30 entities, "délégué", "témoin de Jéhovah",
"données biométriques"), finds `TRADE_UNION` 8 of 10 (precision 1.00), `RELIGION` 6 of 10 (0.86)
and `BIOMETRIC` 8 of 10 (0.80), with the same misses as without accents ("syndiqué" without a name,
"synagogue", "baptisé"). No visible effect of the accents, but 10 entities per type is too small to
exclude one, and these are still fictitious templates.

**What is still wrong**
- A union written without a name ("est syndiqué") is not found (3 of 3 missed on the tuning set),
  nor are some religion wordings ("synagogue", "baptisé": 6 of 6 missed on the held-out set), nor
  biometric terms such as "empreintes digitales" in the plural, "forme de la main" or "modèle
  biométrique du visage" (9 of 15 missed on the held-out set).
- A few false detections remain: "empreinte carbone" as biometric, "temple grec" and "Saint-Pierre"
  as religion.
- **The labels compete, so each change moves the other types.** With the current labels the old sets
  find 223 of 282 (`gold.json`) and 193 of 254 (`gold_unseen.json`), the same as before the special
  categories; with the previous union label it was 220 and 192. The price is a few false `PERSON`
  detections (2 and 1) that the sets did not show before, and one more false `RELIGION`
  ("La mosquée de la ville") on the tuning set.
- **A false detection weighs a lot**: `TRADE_UNION` and `RELIGION` have a weight of 40 in the Java
  service, so one false detection already scores `MEDIUM`. `BIOMETRIC` has 25 because it is the
  least reliable (12 of 18, 6 of 15, and "empreinte carbone"): one detection alone stays `LOW`, which
  also means a single true mention of a fingerprint, with no name beside it, is not flagged.
- Sets of 45 to 48 entities are small and written by one person from templates: each figure moves by
  several points with one sentence.
- The Java service maps these labels to the types `TRADE_UNION`, `RELIGION` and `BIOMETRIC`
  (weight 40, 40 and 25): a document that states a union or a religion scores at least `MEDIUM`.

**Choice: GLiNER**, because it covers all six types and the specification needs more than names.
**Its limit is speed:** at about 1.7 s per 1,000 characters (CSV, 8 cores), a document of roughly
20,000 to 35,000 characters uses the 60 s allowed per document. Longer documents get `detectors.ner: timeout` and
the result comes from the rules and the LLM, which is reported, never hidden. spaCy is a possible
faster engine for names only (`--build-arg NER_ENGINE=spacy`). The ai4privacy token classifier
named in the specification was not evaluated, for lack of time.
