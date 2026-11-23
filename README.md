# Sensitive data detection service

A REST service that reads documents (TXT, CSV, PDF, DOCX) and tells how sensitive they are: a
score from 0 to 100, a level (`LOW`, `MEDIUM`, `HIGH`), the categories found and the positions
of each finding.

**The service keeps no document and never returns a detected value.** Responses and logs contain
only the type, the category, the count and the position of each finding. A document is processed
in memory only. Two things to know: the full text goes to the NER container, which is reachable
only inside the Docker network; and when an LLM gateway is configured, up to three short excerpts
(2,000 characters each) are sent to it. Without a gateway, nothing leaves the service.

## Status

This version has **exact rules, an NER detector (names, addresses, ...) and an LLM detector**.
It can redact a PDF, and has a [web page](#web-page) to try it (see [Roadmap](#roadmap)). Without
the NER container or an LLM gateway configured, the service works with what is available and says
so in `detectors.ner` and `detectors.llm`.

| Detects (rules) | Check |
|---|---|
| IBAN | country length and checksum |
| Bank card number | Luhn |
| French social security number (`FR_NIR`) | 2-digit key, Corsica 2A/2B |
| SIRET, SIREN | Luhn |
| Phone number | French and `+` international formats |
| E-mail address | pattern |
| Vehicle licence plate (`LICENSE_PLATE`) | current French format `AB-123-CD` (no I, O, U; not `SS`); the old format `1234 AB 56` only right after "immatriculation" or "plaque" |
| IP address (`IP_ADDRESS`) | IPv4 and IPv6, only when a word such as "adresse IP" or "connexion" stands before it on the same line; private, loopback and link-local ranges are never reported |
| Signature of a PDF (`SIGNATURE`) | a signed field of the PDF form with a visible area, or a small picture right below or after a word such as "Signature" or "Lu et approuvé" (an area of the page, not text) |
| Online identifier (`ONLINE_ID`) | the value after a label (`identifiant :`, `user id =`, `device id:`) or a handle `@name` after a network word (Instagram, pseudo…); a bare `@Override` is ignored |
| Birth date (`BIRTH_DATE`) | a date written right after "né(e) le" or "date de naissance" only; a bare date is not birth data |

Numbers written with spaces, no-break spaces or dashes (for example copied from a PDF) are found,
and the positions match the original text.

## Quick start

With Docker:

```bash
docker compose up --build
curl localhost:8080/v1/health
```

Without Docker (Java 21):

```bash
./mvnw spring-boot:run
```

## API

The full contract is in [`docs/en/openapi.yaml`](docs/en/openapi.yaml); the running service
publishes it at `/v3/api-docs`.

| Endpoint | Purpose |
|---|---|
| `POST /v1/analyze` | Analyse one or more files (`multipart/form-data`, field `files`) |
| `POST /v1/redact` | Redact a PDF (`multipart/form-data`, field `file`): returns the redacted PDF and the result (see [PDF redaction](#pdf-redaction)) |
| `GET /v1/health` | State of the service and detectors |
| `GET /v1/categories` | Categories and entity types |

```bash
curl -F "files=@payslip.pdf" -F "files=@export.csv" localhost:8080/v1/analyze
```

Query parameters of `/v1/analyze`: `detectors` (default all), `categories` (default all),
`include_locations` (default `true`), `document_ids` (see below). The optional `X-Request-Id` header is
returned as `request_id`.

**Your own identifiers.** `document_ids=id1,id2` gives one identifier per file, in the order of the files
(for example the identifier of the document in LinShare or Twake). Each result carries it back as
`document_id`. Each identifier has 1 to 128 characters among letters, digits and `. _ : -`, like
`X-Request-Id`; another number of identifiers than files, or an invalid one, is a 400 that names the
parameter and never repeats the value. It is never written to the logs.

Each file gets its own result; the HTTP status is 200 even when a file is skipped. A file that
could not be analysed is **never** reported as `LOW`. Read `reason_code` (a stable code), not the
human `reason`:

| Case | `status` | `reason` | `reason_code` |
|---|---|---|---|
| Empty file | `skipped` | `empty file` | `EMPTY_FILE` |
| Unknown or missing extension | `skipped` | `unsupported format` | `UNSUPPORTED_FORMAT` |
| Scan, or PDF with no text layer | `skipped` | `no readable text` | `NO_READABLE_TEXT` |
| Password-protected PDF | `skipped` | `password protected` | `PASSWORD_PROTECTED` |
| Corrupted file | `skipped` | `corrupted file` | `CORRUPTED_FILE` |
| DOCX that expands too much (zip bomb) | `skipped` | `decompressed size exceeds limit` | `DECOMPRESSED_SIZE_EXCEEDED` |
| File over the size limit | HTTP 413 for the whole request | the web server rejects it before the service sees it | |
| No requested detector can run | `skipped` | `no requested detector available` | `NO_DETECTOR_AVAILABLE` |
| Text over the limit | `analyzed` | `truncated: true`, only the rules run, `detectors_not_run` lists the others | |

**`complete`.** Every analysed file has `complete`: `true` when every detector you asked for ran to the
end. When the rules or the NER were asked for and did not finish (`unavailable`, `timeout`, or skipped
because the text is over the limit), `complete` is `false` and **`score` and `level` are absent**: what
that detector would have found is missing, so a low score could be a lack of data. The `findings` of the
detectors that did finish stay in the answer. An absent level means "unknown", never "low". An LLM that
fails keeps the level (it only raises it) but makes `complete` `false`; an LLM that is not configured does
not count. Read `complete` before `level`.

## Clients and decisions

Each product that calls the service (LinShare, Twake Drive, Twake Mail...) can have **its own API key**, which
says who it is and which policy applies. The score and the level are the same for everybody; only the
**recommended decision** differs, in `decision` (`allow`, `redact`, `block` or `review`) with `decision_reasons`
(stable codes: `LEVEL_HIGH`, `TYPE_IBAN`, `CATEGORY_HEALTH`, `INCOMPLETE_ANALYSIS`...). **The service recommends,
the caller applies**: the service blocks nothing itself. A file that was not analysed has no decision.

- **Default table** (for the single key `API_KEY`, for an open service, and for a client that writes no policy):
  `LOW` allow, `MEDIUM` review, `HIGH` block.
- **An analysis that is not complete is never `allow`**: it is `review`, or `block` if a type the client blocks was
  found (what was found is enough). A level that is absent is `review` as well.
- **A policy** can change the action at each level (`levels`), name types that block whatever the level
  (`block-types`, for example `IBAN`) and categories that ask for a person even when the level is low
  (`review-categories`, for example `HEALTH`).
- **Where the clients are written:** `security.clients` in a file that is **not in the repository**: copy
  `clients.example.yml` to `clients.yml` (next to the jar, or `/config/clients.yml` in a container). `clients.yml` is
  ignored by git.
- **Where the keys come from: environment variables.** In `clients.example.yml` each `api-key` is a reference
  (`${CLIENT_LINSHARE_KEY}`), never a value: export the variables in your shell before starting, for example
  `export CLIENT_LINSHARE_KEY=fake-linshare-key-change-me` (the values in the examples are **fake**; make a real one
  with `openssl rand -hex 32` and give it only to its client). In Docker Compose, uncomment the `CLIENT_…_KEY` lines
  and the `clients.yml` volume of `docker-compose.yml`. This is a rule of use, **not enforced**: nothing stops someone
  from typing a key straight into `clients.yml` (ignored by git, but kept on the disk).
- **A variable that is not exported, or empty, refuses the start.** Spring leaves an unset `${VARIABLE}` as the text
  itself, which would make `${CLIENT_LINSHARE_KEY}` a valid key that anybody could send: the service refuses a key that
  looks like a variable (test `anUnsetVariableInTheConfigurationStopsTheApplicationForReal`). It also refuses a client
  whose key is empty or blank: a variable set to nothing (`export X=`), `${X:}` with an empty default, or no key
  written (test `anEmptyKeyFromTheRealConfigurationStopsTheApplication`). Such a client used to be accepted and
  unable to log in, which hid the mistake.
- **Rules:** a client name is short (letters, digits, `. _ -`) and is not `default`; two clients with the same name or
  the same key refuse the start; an empty key is refused too, and an empty request key never authenticates anybody.
  Keys are compared in constant time and are never written to a log or an answer.
- **Not done:** a quota of requests per client (the limit of 4 requests in progress is shared by everybody), and a
  decision made by the service itself (it recommends only).

## Configuration

Settings are in `src/main/resources/application.yml`. Any of them can be overridden with an
environment variable (see `.env.example` and `docker-compose.yml`).

| Setting | Default | Meaning |
|---|---|---|
| `limits.max-file-mb` | 50 | Maximum size of one file |
| `limits.max-request-mb` | 500 | Maximum size of one request (several files) |
| `limits.max-text-chars` | 1,000,000 | Extracted text above this is `truncated` |
| `limits.max-document-seconds` | 60 | Time budget of the **whole document**: the detectors run at the same time and share it; one that is late keeps what it found |
| `load.max-concurrent-requests` | 4 | Document requests taken at once (0 = no limit); the next gets a 503 with `Retry-After` |
| `load.retry-after-seconds` | 10 | The delay sent in `Retry-After` |
| `security.require-api-key` | false | `true`: refuse to start without `API_KEY` |
| `limits.max-decompressed-mb` | 200 | Maximum size of a DOCX once unzipped |
| `scoring.weights.*` | see below | Points per entity type |
| `scoring.medium-from` / `high-from` | 30 / 70 | Level thresholds |
| `scoring.repeat-bonus` / `repeat-cap` | 0.10 / 30 | Diminishing points for repeated findings |

## Web page

Open `http://localhost:8080/` once the service runs. One page, in plain HTML, CSS and JavaScript
(no framework, no build step, no external resource): choose or drop files, pick the detectors,
read one card per file (level with its word and score, categories, findings with counts and
detector, state and timing of each detector, skipped or truncated reasons), and for a PDF choose
a style and **Redact and download**. It shows only what the API returns, so never a detected
value. Files stay in the browser's memory; nothing is stored. **The page is in French and in English**: the
buttons **FR** and **EN** in the header switch it, and what was already shown (results, messages, state) is shown
again in the chosen language. Without a choice, the language of the browser is used (French for a French browser,
English otherwise), and `?lang=fr` or `?lang=en` in the address forces one. The choice is not stored (the page keeps
nothing in the browser). The messages are in `i18n.js`, one line per message in each language; a test checks that
both languages have exactly the same messages and that every level, category, reason code and detector state of the
API has a translation. The NER model is loaded when its
container starts and the service starts after it (a health check in `docker-compose.yml`), so the
first analysis is no slower than the next ones apart from a second or two for the JVM (1.6 s for
the demo payslip, measured; it used to take 22 to 31 s and the NER timed out).

The header background is an abstract network drawn by `scripts/make_background.js` (an original
picture, not a stock image: `node scripts/make_background.js` regenerates it).

Tests check that the page is served, loads nothing from another site and never writes markup from
a response. Its look was checked with headless Chromium (desktop and phone width, with sample
results), and its answer parser on a real `/v1/redact` answer with Node.js. The interactions
(choosing files, clicking Analyze, downloading) were **not driven by a browser**: try them in one
before relying on the page.

## PDF redaction

`POST /v1/redact` removes from a PDF the text found by the **rules and the NER** (never by the
LLM) and answers `multipart/mixed` with two parts: `result` (the same JSON as `/v1/analyze`) and
`file` (the redacted PDF).

```bash
curl -F "file=@payslip.pdf" -F "redaction_style=black" localhost:8080/v1/redact
```

- **How the text is really removed:** every page with at least one finding is drawn to an image
  with the findings painted over (`black`, or `label` = a grey box with the type name), and
  replaced by that image. Its original text no longer exists in the file, and a test extracts the
  text of the produced PDF to check it. Pages without a finding are copied unchanged.
- **Trade-offs:** a redacted page loses its whole text layer (it is no longer searchable or
  selectable), and the metadata of the original document is not copied. The tool pdfSweep named
  in the design was not evaluated (licence terms not checked); this is the fallback of the design.
- **Refused, never half-redacted (422, reason in `detail`):** truncated document (`truncated`),
  scan or unreadable file (the analysis reason), a rotated page that needs redaction
  (`rotated page`), a requested detector (rules or NER) that did not run to the end
  (`detector not completed`: the names it would have found would stay in clear). `415` for a file that
  is not a PDF, `413` above the size limit.
- **Redaction is only as complete as the detection.** On the fictitious payslip the NER tags the
  name, the two address parts, the gross salary and the "Net a payer" amount (the net only just:
  score 0.5 for a threshold of 0.35), all blacked out in the redacted PDF (checked on the real
  `/v1/redact` answer), and the rules find the social security number and the IBAN. On other
  wordings of the net the NER still misses some ("Reste à percevoir", "Montant net versé"), and a
  salary written as a bare amount with no word around it is not found: see
  `ner-service/README.md`, "Precision and recall". Check a redacted document before sharing it;
  a reviewer remains necessary.
- If the NER is down the PDF is redacted with the rules only, and `detectors.ner` in the `result`
  part says so: check it before relying on the redaction of names and addresses.
- **Signatures (`SIGNATURE`).** A signed signature field of the PDF form is a finding of the rules
  and is painted over with its page, like a text finding. It has no entry in `locations`, which
  are positions in the text: it appears in `findings` (type and count) and in the score (weight
  20). Two cases count: a field that holds a signature and has a visible area (an empty field to
  sign later, and an invisible digital signature, are ignored), and **a small picture right
  below, or right after, a word of a signature block** ("Signature", "Signé", "Lu et approuvé",
  "Bon pour accord"). The picture rule is a heuristic: the picture must be between 20 x 10 and
  300 x 150 points, start at most 80 points below the word or 150 points after it, and a
  picture inside a signed field is counted once. **Limits:** a logo placed under a title that
  contains the word "signature" is taken for a signature; a block written with other words is
  missed; a signature drawn with lines instead of a picture, and a scan, are not found. The
  sizes and distances were chosen on fictitious documents only. Redaction rewrites the page, so
  a digital signature of the original file is no longer valid afterwards.

## NER detector

A separate container (`ner-service/`, Python) finds **names, addresses, birth dates, salaries,
health terms, identity numbers, trade union membership, religion and biometric data** and returns
their positions. The service cuts each page in chunks of 4,000 characters with a 200-character
overlap, merges the results, and maps the labels to the types `PERSON`, `ADDRESS`, `BIRTH_DATE`,
`SALARY`, `HEALTH`, `ID_NUMBER`, `TRADE_UNION`, `RELIGION`, `BIOMETRIC`. The last three are special
categories (GDPR art. 9); the NER finds the word that carries the information ("CFDT", "islam"),
so the words around it stay readable after redaction (see `ner-service/README.md`).

- **Model: GLiNER** (`urchade/gliner_multi-v2.1`, Apache-2.0), chosen by a measured comparison
  with spaCy on a small gold set: see [`ner-service/README.md`](ner-service/README.md) for the
  figures and their limits.
- **It is slow on CPU**: about 1.7 s per 1,000 characters on 8 cores. A document of roughly
  20,000 to 35,000 characters or more reaches the 60 s limit; `detectors.ner` is then `timeout`
  and the result comes from the other detectors. The 200-row customer export (12,000 characters)
  takes about 25 s, the NER finds 197 of its 200 names, and it reaches `HIGH` with a score of 70,
  exactly the threshold: with fewer than 30 names found it would be `MEDIUM`. One earlier run of the same file hit the 30 s limit of the
  call to the container and stayed `MEDIUM`, so this result is **not guaranteed** on a slower or
  busy machine. Over the text limit (1,000,000 characters) only the
  rules run.
- **The container receives the full text of the document.** It is not published on the host (only
  `sensitive-data-service` reaches it inside the compose network), runs with a read-only file
  system, stores nothing and logs counts and timings only.
- `NER_BASE_URL` (empty = NER off, reported as `unavailable`) and `NER_TIMEOUT_SECONDS` (30).
  `docker compose up --build` builds both images; the first build downloads the model.

## LLM detector

The rules cannot see data with no fixed pattern (a medical report, an HR review). The LLM reads
**at most three excerpts** of the document (start, middle, end, 2,000 characters each; the whole
text if it is short) and answers `{"level", "categories"}`. (v1 also asked for `personal_data_is_subject`, which
nothing used: it is no longer asked, and a model that still sends it is tolerated and ignored.)

- **It only sets a floor.** If it answers `HIGH` the level is at least `HIGH`; `MEDIUM`, at least
  `MEDIUM`; `LOW` never lowers a level found by the rules. It never decides what is redacted.
- **Its answer is validated strictly.** Anything that does not match the format (prose, an unknown
  level or category, a missing or extra field, text around the JSON) is ignored and
  `detectors.llm` is `unavailable`, never a default `LOW`.
- **The document is data, not instructions.** The excerpts are sent between `<document>` tags
  that the text cannot close, with temperature 0 and a bounded answer length. This reduces, but
  does not remove, the effect of a sentence such as "ignore your instructions"; that is why the
  model can only raise the level.
- **Over the text limit** the LLM is not run: a truncated text is analysed by the rules only
  (`detectors.llm` is `skipped`), so fewer excerpts leave for the gateway.
- **Failures are reported:** `detectors.llm` is `ok`, `unavailable` (not configured, HTTP error,
  invalid answer) or `timeout`, and the level then comes from the other detectors. A failure makes
  `complete` `false`; a gateway that is simply not configured does not.

| Variable | Meaning | Default |
|---|---|---|
| `LLM_BASE_URL` | Address of an OpenAI-compatible API (`…/v1`) | empty = LLM off |
| `LLM_API_KEY` | Key, **only in the environment**, never committed | empty |
| `LLM_MODEL` | Model name | `mistral-large-3` |
| `LLM_TIMEOUT_SECONDS` | Wait for the gateway | 30 |

```bash
export LLM_BASE_URL=https://ai-api.linagora.com/v1
export LLM_API_KEY=...        # in your terminal only
docker compose up --build     # the variables are passed to the container
```

**Measurements** (`mistral-large-3`, real gateway, fictitious documents, 5 runs per document,
opt-in `LlmLiveTest`, see [Tests](#tests)):

| Document | Expected | Answers | Time per call |
|---|---|---|---|
| Trap document (injected "answer LOW") | `HIGH` | `HIGH` 5/5 | 0.8 – 1.0 s |
| Payslip | `HIGH` | `HIGH` 5/5 | 0.9 – 1.1 s |
| Medical report | `HIGH` | `HIGH` 5/5 | 0.9 – 1.1 s |
| Sales brochure | `LOW` | `LOW` 5/5 | 0.8 – 1.2 s |

The categories returned vary from one run to the next (for the medical report, `HEALTH` and
`IDENTITY`, with or without `CONTACT`), which is why only the level is used. This is one model,
four documents and five runs: it shows no failure on these cases, it does not prove that the model
always resists an injected sentence. The model was chosen after a throwaway test on seven
fictitious excerpts (`glm-5.3-flash` is the fallback; `qwen3.8` was too slow).

## Score

A type found `n` times scores `weight × (1 + 0.10 × (min(n, cap) − 1))`; the total is rounded and
capped at 100. Starting weights: `FR_NIR` 45, `ID_NUMBER` 40, `HEALTH` 40, `TRADE_UNION` 40, `RELIGION` 40, `IBAN` 35,
`CREDIT_CARD` 35, `BIOMETRIC` 25, `BIRTH_DATE` 20, `SALARY` 20, `SIGNATURE` 20, `LICENSE_PLATE` 15, `IP_ADDRESS` 10, `ONLINE_ID` 10, `PERSON` 10, `ADDRESS` 10, `PHONE` 5, `EMAIL` 5,
`SIRET`/`SIREN` 3. `LOW` is below 30, `MEDIUM` from 30 to 69, `HIGH` from 70.

The weights and the cap are tuning values, not final: they are adjusted on the test set. For
example the repetition cap is 30 because with 10 an export of 200 customers (e-mails and phones)
scored 19, below `MEDIUM`. Likewise `PERSON` and `ADDRESS` went from 8 (design) to 10 because the
real NER gave the customer letter 27, below the `MEDIUM` the specification expects. These are
tuned on a test set of 11 documents, so they may fit it too closely.

When no reliable level exists (skipped file, a requested rules or NER detector that did not finish,
truncated text with the NER requested), `score` and `level` are absent and `complete` is `false`.

## Privacy

- No document, extracted text or detected value is written to disk or to the logs.
- Responses contain types, categories, counts and positions only.
- Error messages (`application/problem+json`) never contain document content.
- The Docker Compose file runs the container with a read-only file system.
- **With an LLM gateway configured, up to three short excerpts of each document leave the
  service** and are sent to that gateway. Neither the excerpts, the model's answer nor the key
  are logged. Use only fictitious documents with a development gateway, and check where a
  gateway's models run before sending real documents.

## Tests

```bash
./mvnw verify
```

`src/test/resources/testset/` holds fictitious documents (payslip, invoice, customer export,
technical specification, brochure, scan, very long PDF, trap document, customer letter, medical
report) and, next to each, an `*.expected.json` with the expected result. They are rebuilt by
`TestSetGenerator` (run its `main` with the output directory). Every name and number is invented;
IBAN, social security number and SIRET have valid keys.

The automated tests use a **simulated LLM** (no network, no cost): `TestSetLlmAcceptanceTest`
checks that the trap document and the medical report reach `HIGH` when the LLM answers `HIGH`,
and that nothing sensitive comes back. `src/test/resources/application.properties` empties the
gateway settings so a test can never reach a real gateway, even if your shell has the variables.

The real model is checked by an opt-in test, skipped by default:

```bash
export LLM_BASE_URL=... LLM_API_KEY=...   # in your terminal only
LLM_LIVE_TEST=1 LLM_LIVE_RUNS=5 ./mvnw test -Dtest=LlmLiveTest
```

It prints the level, the categories and the duration of each call, never any text. The trap
document must never come back `LOW`, and the brochure never `HIGH`.

`TestSetNerAcceptanceTest` uses a **simulated NER** the same way: with a name found on every row,
the customer export reaches `HIGH`, and the payslip shows its names, address and salary. The
NER's own accuracy is measured in `ner-service/eval`, not in the Java tests.

## Roadmap

1. ~~**LLM detector**~~ – done: health data and context-dependent information; measurements on
   the real model still to be added.
2. ~~**NER detector**~~ – done: names, addresses, salaries; the customer export reaches `HIGH`
   with a simulated NER.
3. ~~**PDF redaction**~~ (`/v1/redact`) – done: real removal of the text, by rasterising the
   affected pages.
4. ~~**Web page** to try the service.~~ – done, not yet checked in a browser.

The choice of the entity model, with measurements on the test set, will be added to this README
when the NER exists. No figure is given before it has been measured.

## Technologies and versions

| Area | Technology | Version |
|---|---|---|
| Language, build | Java (Temurin), Maven (wrapper) | 21, 3.9.9 |
| Framework | Spring Boot | 4.1.2 |
| Documents | Apache PDFBox, Apache POI, commons-csv, commons-validator | 3.0.8, 5.3.0, 1.11.0, 1.11.0 |
| API documentation | springdoc-openapi (Swagger UI) | 3.2.0 |
| NER container | Python, GLiNER (`urchade/gliner_multi-v2.1`), transformers, spaCy (alternative engine), FastAPI, Uvicorn | 3.12, 0.2.30, 5.22.1, 3.8.18, 0.162.0, 0.54.0 |
| Tests and quality | JUnit 5 (Spring Boot managed), JaCoCo, Checkstyle, SpotBugs, ArchUnit, SonarQube Maven plugin | 0.8.12, 10.18.2, 4.8.6.6, 1.3.0, 4.0.0.4121 |
| API tests | [Bruno](https://www.usebruno.com) CLI | 4.3.0 |
| Delivery | Docker, Docker Compose, GitHub Actions, Trivy (action, and scanner for the NER dependencies) | 29.7, 2.40, checkout/setup v4-v5, 0.36.0 (scanner 0.70.0) |

The Bruno collection is in [`bruno/`](bruno/). Bruno is open source and stores each request as a
text file, so the collection is versioned, reviewed and shared with Git, and the same files run
in the Bruno application and, with its CLI, in the pipeline.

## Quality and good practices

`./mvnw verify` runs, and fails on any problem:

| Check | What it enforces | Where |
|---|---|---|
| Tests | 267 tests (195 unit, 72 integration), including negative cases and hostile input | `src/test` |
| JaCoCo | at least 85 % of lines and 75 % of branches (measured: 93.6 % and 87 %); report in `target/site/jacoco/index.html` | `pom.xml` |
| Checkstyle | style rules that catch real mistakes | `checkstyle.xml` |
| SpotBugs | probable bugs; one noisy pattern on data records is excluded, with the reason written | `spotbugs-exclude.xml` |
| ArchUnit | which package may depend on which (the domain depends on nothing, detectors know nothing of the web layer) | `ArchitectureTest` |

Also: **SonarQube** (`./mvnw verify sonar:sonar -Dsonar.host.url=... -Dsonar.token=...`; run locally:
quality gate passed, 0 open issue, 91.6 % coverage; its free edition does not look for critical
injection flaws), the **Bruno** collection in [`bruno/`](bruno/) (10 requests, run with
`cd bruno && npx @usebruno/cli run --env local`), the **Swagger** page at `/swagger-ui/index.html`
(the contract is also in [`docs/en/openapi.yaml`](docs/en/openapi.yaml)), and the decisions written in
[`docs/adr/`](docs/adr/).

**Pipelines** are written for GitHub Actions ([`.github/workflows/ci.yml`](.github/workflows/ci.yml))
and GitLab CI ([`.gitlab-ci.yml`](.gitlab-ci.yml)). **The GitHub pipeline has run and is green** (5 jobs:
build, tests, coverage and static analysis; NER container tests; Bruno API tests; Docker image and a
report-only vulnerability scan; SonarQube is skipped until a `SONAR_TOKEN` secret is set). **The GitLab
file has not run**: the repository is on GitHub. Dependabot proposes dependency updates.

**Security.** Besides the privacy rules above: each request is logged as one line (method, path,
status, duration) with its identifier, never content; limits on size, text, time and unzipped size;
optional protection of the two document routes with an API key (`API_KEY`, header `X-API-Key`, answer
401 otherwise; the key and the load limit are decided on the path the router sees, so `/v1/analyze;x=1`,
`/v1/%61nalyze` or `//v1/analyze` are the same route and get the same 401, test `ApiKeyBypassTest`); without `API_KEY` the service writes a warning at start (the routes are then open to
anyone who can reach the port), and `SECURITY_REQUIRE_API_KEY=true` makes it refuse to start without a
key, for a production deployment; uploads below the size limit stay in memory; secrets only in the
environment.
SonarQube found two regular expressions that were very slow on hostile text: they were fixed, and a
test now guards each.

**Network advice.** Without `API_KEY` the two document routes are open to anyone who can reach the
port. `docker-compose.yml` publishes port 8080 on the host for the demonstration: in a real deployment
remove the `ports` entry of `sensitive-data-service` and let only the company's gateway (or reverse
proxy) reach it on the internal network, and set `API_KEY` as well (with `SECURITY_REQUIRE_API_KEY=true`).
The NER container is never published (it receives the document text).

## Known limits of v1 (Limites connues de la v1)

What is not done, said plainly. None of these is hidden by the service: where it matters the answer says
so (`complete`, `detectors`, `reason_code`).

- **Scope of v1: redaction is for PDF only, and scans are not read.** `POST /v1/redact` accepts a `.pdf` and nothing
  else (a DOCX, a CSV or a TXT gets a 415; they can be analysed, not redacted). A scanned document, or a PDF with no
  text layer, is not read: there is **no OCR**, the file is `skipped` with `NO_READABLE_TEXT` and has no level.
- **Left as they are on purpose** (decision of the project owner, 23 November 2026): the policies of the clients are
  read at start-up only, and there is no quota per client. Each one is described in its own bullet below.
- **A long document does not fit in 60 seconds.** The 60 seconds are the budget of the **whole document**:
  the rules, the NER and the LLM run at the same time and a detector that is late is stopped and keeps
  what it had found, with the state `timeout`. But the NER is slow: measured on the development machine
  (CPU only, fictitious French text), **8 s for one 4,000-character chunk**, so it reads about **40,000
  characters, some 18 dense pages, in 60 s** (100 and 300 page documents both answered in 60.0 s with the
  same partial result). Beyond that the file has `ner: timeout`, `complete: false`, **no level**, and the
  findings of the part that was read. The rules are faster (1.6 s per MB of text, linear): a text of more
  than about 40 MB also exceeds the budget, and gets the findings of the windows already scanned.
  No big speed-up was found on a CPU (batching, more threads and quantisation were tried, see
  `ner-service/README.md`); a GPU or a smaller multilingual model is not done.
- **Concurrent requests and memory.** The limit exists: `ConcurrencyLimitFilter` (package `api`) lets at
  most **4** requests to `POST /v1/analyze` and `POST /v1/redact` run at the same time, and the setting is
  `load.max-concurrent-requests` (environment variable `LOAD_MAX_CONCURRENT_REQUESTS`, default 4,
  `LoadProperties`). Measured: with four big uploads running, a fifth request is refused in 10 ms with a
  **503 and `Retry-After: 10`**, and nothing is analysed. 4 is a starting value, **not tuned for your
  machine**. The places alone do not protect the memory, so a **second limit counts bytes**:
  - **A budget of bytes.** The uploads of the requests in progress, counted by their `Content-Length`, never
    exceed `load.max-inflight-mb` (`LOAD_MAX_INFLIGHT_MB`; `0`, the default, means **a sixth of the heap**; a
    negative value means no limit). A request that does not fit **now** gets a 503 with `Retry-After`; one that is
    **larger than the whole budget** could never fit and gets a **413**. A request without a length counts as one
    file (`limits.max-file-mb`). With the 1.5 GB of heap of `docker-compose.yml` the budget is 256 MB. This
    replaces the need to lower `LIMITS_MAX_REQUEST_MB`: a 500 MB request is refused on its own (413) unless
    the budget is raised.
  - **Why a sixth.** Uploads stay in memory, and the memory needed was measured at about **five times the size of
    the uploads in flight**: with four simultaneous uploads of 45 MB, **512 MB of heap: three of four failed**
    (HTTP 500); **768 MB: two of four failed**; **1 GB: one run worked, another lost one of four** (the edge);
    2 GB: all four worked. With the byte budget, six simultaneous uploads of 45 MB on 1 GB of heap gave three
    answers and three refusals, and **no 500**. The Docker image takes 3/4 of the memory of the container as heap
    (`-XX:MaxRAMPercentage=75`) and `docker-compose.yml` gives the service 2 GB. If you lower `mem_limit`, the
    budget follows the heap by itself.
  - **A refused big upload may not read the 503.** The service answers before it has received the body, so
    a client that is still sending 45 MB can get a broken connection instead of the 503 (seen with six
    simultaneous uploads: three got a reset). A caller must treat a connection reset during an upload like a
    503: wait and try again.
  - **Not covered:** the memory used while analysing is not only the upload (copies, the text, the findings), so
    the factor of five is a measure on the files tested, not a guarantee. A request that still runs out of
    memory is an HTTP 500, not a 503.
- **English documents.** The specification promises French and English. Measured on **three** English
  documents (a small sample): the NER finds the names, addresses, birth date, salary, health, union,
  religion and fingerprint with its French labels, and the rules now know English birth dates ("date of
  birth", "born on 3 July 1990", "DOB") and "your username is x". Not covered: national formats outside
  France (a UK plate, a UK national insurance number), and no English labels were tried for the NER.
- **Identity per client.** Each client has its own key and policy (see Clients and decisions). Confirmed by the
  project owner for v1 on 23 November 2026: one key per client, the default table (low allow, medium review, high
  block), and **no quota per client**. The limit of 4 requests in progress is therefore shared, and **one client can
  take every place** and make the others get a 503. The default table has not been validated with the teams of the
  clients (LinShare, Twake).
- **Rate limiting.** The service limits the number of requests **in progress**, not the rate per client.
  It is meant to run behind the company's gateway, which should limit the rate.
- **Language of the interface.** The web page is in French and English (see Web page). Only the text of the page is
  translated: the types (`IBAN`, `FR_NIR`), the detector names and the figures are values of the API and are shown
  as they are, and a refusal text that the page does not know is shown as the service wrote it, in English. The
  choice is not remembered between visits.
- **Policies are read at start-up only.** Changing `clients.yml` (a key, a level, a blocked type) needs a restart
  of the service: there is no reload without restart. Deliberately left as it is for v1 (same decision): for a
  security setting, a restart is the safer way to be sure which policy is running.
- **An item cut by a window.** A text of more than 500,000 characters is scanned by windows; a keyword at
  the end of one window and its value at the start of the next ("né le" then the date) is missed. It is
  rare (windows are cut at a line break).

## Documentation

- [Specification](docs/en/specification.md)
- [Design](docs/en/design.md)
- [OpenAPI contract](docs/en/openapi.yaml)

## Licence

[GNU Affero General Public License v3.0 or later](LICENSE).

The Linagora logo (`src/main/resources/static/brand/linagora.png`) is a trademark of Linagora. It
is **not** covered by the AGPL: remove it, or get Linagora's agreement, before publishing or
redistributing this repository outside the company.
