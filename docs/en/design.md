# Design — Sensitive Data Detection Service

Version: 1.0 (draft for review)
This document says **how** the service is built. **What** it must do is in `specification.md`.

## 1. Overview

The service receives files, extracts their text page by page with positions, runs three
detectors, combines their results into a score, and can redact a PDF.

```
Client ──► REST controllers ──► Input checks (size, type, decompression)
                                   │
                                   ▼
                      Text extraction per page + positions
                                   │
              ┌────────────────────┼─────────────────────┐
              ▼                    ▼                     ▼
        Rules detector       NER detector          LLM detector
        (Java, all text)     (HTTP container,      (OpenAI-compatible API,
                             all text, chunks)     excerpts)
              └────────────────────┼─────────────────────┘
                                   ▼
                       Score / level / categories
                                   ▼
                      (if /redact) Real PDF redaction
```

Principles:
- each detector is independent and may fail without failing the request;
- only the rules can never be unavailable;
- nothing is written to disk or to logs: everything stays in memory during the request. The text is
  sent to the NER container (internal network) and, if a gateway is configured, short excerpts go
  to the LLM gateway.

## 2. Technologies

| Need | Choice | Reason |
|---|---|---|
| Language, framework | Java 21, Spring Boot 4.1, Maven | Spring Boot required by the brief (the first plan said Boot 3; the service was moved to 4) |
| PDF text | Apache PDFBox | Character-level positions |
| DOCX text | Apache POI | Reads paragraphs and tables |
| TXT, CSV | Direct reading, `commons-csv` | Simple, positions under control |
| IBAN, card | Apache Commons Validator | Checksum and Luhn |
| Social security, SIRET | Own code | No obvious library |
| NER | Separate HTTP container | Quick to start; model chosen by comparison |
| LLM | Own client on the Java HTTP client, OpenAI-compatible (`/chat/completions`) | URL, model, key in configuration; no Spring AI dependency (the first plan named it, it was not used) |
| API documentation | springdoc-openapi | Published contract |
| Tests | JUnit 5, Mockito, Spring Boot Test | Standard |

Apache Tika is set aside: it simplifies formats but loses control over positions. Library versions
and licences are to be checked at the start (AGPL compatibility).

## 3. Code structure

Proposed root package: `com.linagora.sensitivedata`.

```
api/          REST controllers, response DTOs, error handling
input/        input checks (size, MIME type, decompression)
extraction/   TextExtractor + one implementation per format; DocumentText, PageText
detection/    Detector interface, DetectorResult, Finding
  rules/      RulesDetector + one rule per type (IbanRule, CreditCardRule, NirRule, ...)
  ner/        NerDetector (container client), chunking
  llm/        LlmDetector, prompt, response schema, validation
scoring/      ScoreCalculator, LevelPolicy, CategoryMapper
redaction/    Redactor (PDF), RedactionStyle
config/       typed properties (limits, LLM URL, thresholds)
web/          static page (upload, result, download)
```

Dependency rule: `api` calls an orchestration service (`AnalysisService`); detectors do not know
each other; `scoring` does not know the extraction libraries.

## 4. Flow of an `/v1/analyze` request

1. **Input**: for each file, check size (50 MB), type, and the size **after decompression** for
   DOCX. Otherwise `status: skipped` with a `reason`.
2. **Extraction**: produce a `DocumentText` = list of pages, each with its text and the
   character-to-position mapping. If no extractable text (scan): `skipped`, reason "no readable
   text".
3. **Text limit**: if the total exceeds ~1 million characters → truncated mode: only the rules
   run, `truncated: true`, `detectors_not_run` lists NER and LLM.
4. **Detectors**: run in parallel under a common timeout (60 s in total per document). Each returns
   its `Finding` objects (type, category, page, start, end, confidence) and a state.
5. **Score**: combination (§6).
6. **Response**: aggregate findings into counts per type, positions, detector states, durations.
   No text value is ever copied into the response.

Multiple files in one call are processed independently: one failing file does not block the others.

## 5. Detectors

### 5.1 Rules
- **IBAN**: pattern + checksum (Commons Validator).
- **Bank card**: 13 to 19 digits, tolerant to spaces and dashes, Luhn check.
- **Social security number**: 15 digits, key = 97 − (n mod 97), Corsica cases (2A/2B) handled.
- **SIREN/SIRET**: 9 and 14 digits, Luhn.
- **Phone**: common French and international formats.
- **E-mail**: simple pattern.

Each rule returns only type + position: the value is never kept after validation. Each rule has
tests with valid and invalid fictitious values.

### 5.2 Entity model (NER)
- Text is split into chunks with overlap so no entity is cut; positions are recomputed to page
  positions.
- HTTP call to the container, with a timeout; on failure the state is `unavailable` or `timeout`.
- Expected types: PERSON, ADDRESS, BIRTH_DATE, SALARY, HEALTH, ID_NUMBER.
- **Model chosen by comparison** (README): GLiNER, ai4privacy classifier, spaCy via Presidio.
  Criteria: misses and false detections per type, CPU time, AGPL-compatible licence.
- Prior art reviewed: `moteurNER` (Cour de cassation, Flair, models not published) and `sentinel`
  (GLiNER + Presidio rules). Neither is reusable as is.

### 5.3 LLM
- Input: three excerpts (start, middle, end) of bounded size, delimited as **data**.
- Required output: `{"level": "LOW|MEDIUM|HIGH", "categories": [...]}`. The former field `personal_data_is_subject`
  was never used: it is no longer asked, and an answer that still carries it is accepted (the field is ignored).
- Protection against injection:
  - the system prompt states that the delimited content is data to analyse;
  - temperature 0, no tools, bounded output length;
  - output validated against the schema (level, allowed categories, boolean); otherwise ignored and
    the state is `unavailable`, never a default LOW;
  - the LLM output **never** influences what is redacted.
- Configuration: `LLM_BASE_URL`, `LLM_API_KEY`, `LLM_MODEL`, timeout, excerpt size.
- Measurements so far (throwaway test, 7 fictitious excerpts, development gateway):
  mistral-large-3 about 1 s and valid JSON; glm-5.3-flash about 2 s; qwen3.8 too slow (average
  35 s, one call at 87 s). Answers vary slightly between runs.
- Repeated measurements on the test set (mistral-large-3, 5 runs per document, real gateway,
  fictitious documents, `LlmLiveTest`): the trap document `HIGH` 5/5, payslip `HIGH` 5/5, medical
  report `HIGH` 5/5, sales brochure `LOW` 5/5; 0.8 to 1.2 s per call. The categories returned for
  the medical report vary between runs (`HEALTH, IDENTITY`, with or without `CONTACT`), which is
  why only the level is used. This is one model, four documents and five runs: it shows no failure
  on these cases, it does not prove the model always resists an injected sentence.

## 6. Score

The score goes from 0 to 100. It relies on the findings of the rules and the NER; the LLM then acts
as a floor.

**Starting weights per type (points for the first occurrence):**

| Type | Points | Category |
|---|---|---|
| FR_NIR (social security number) | 45 | IDENTITY |
| ID_NUMBER (passport, ID) | 40 | IDENTITY |
| HEALTH | 40 | HEALTH |
| IBAN | 35 | FINANCIAL |
| CREDIT_CARD | 35 | FINANCIAL |
| BIRTH_DATE | 20 | IDENTITY |
| SALARY | 20 | HR |
| PERSON | 8 | IDENTITY |
| ADDRESS | 8 | CONTACT |
| PHONE | 5 | CONTACT |
| EMAIL | 5 | CONTACT |
| SIRET/SIREN | 3 | FINANCIAL |

Further occurrences of the same type add points with diminishing returns (for example +10 % per
occurrence, capped), so that an export of 200 customers reaches HIGH without 200 e-mails
outweighing everything else.

**Starting levels:** `LOW` below 30; `MEDIUM` from 30 to 69; `HIGH` from 70. A single IBAN (35)
therefore gives MEDIUM, as the brief requires.

**LLM floor:** if it answers `HIGH`, the level is at least HIGH; if it answers `MEDIUM`, at least
MEDIUM. An LLM answering `LOW` never lowers a level found by the rules or the NER.

**Cases with no reliable level.** One rule: a file is `complete` when every requested detector ran to
the end (state `ok`). When `complete` is `false`, `score` and `level` are `null` (absent in the JSON),
for every caller, and the `findings` found so far stay visible. A level computed from part of the
analysis could be `LOW` by lack of data, which the specification forbids (spec 3.5 and 6.2).
- `skipped`: no score, no level.
- A requested NER or rules detector in state `unavailable` or `timeout`: `complete: false`, no score, no
  level.
- `truncated` (only the rules run, the NER and the LLM are not run) with the NER requested: `complete:
  false`, no score, no level, whatever the rules found; `truncated: true` and the findings of the rules
  tell the caller what was seen. This replaces the earlier rule "level absent only without a rule
  finding, otherwise at least MEDIUM". A caller that asked for the rules only has a complete answer
  (the rules read the whole text); with no finding at all it still has no level, because "LOW" cannot
  vouch for a text this long that the other detectors did not read.
- The LLM only raises the level (floor, above): when it fails, the level is kept if everything else is
  `ok`, but `complete` is `false`. Whether a gateway that is simply not configured counts as a failure is
  decided in `decisions.md` (O4).

Weights and thresholds live in versioned configuration and are tuned on the 11 documents.

## 7. PDF redaction

Requirement: **real** removal of the text.

Options:
1. **iText pdfSweep**: does the job directly. AGPL licence: compatible with the project, but the
   exact conditions (version, usage) must be checked before choosing.
2. **PDFBox + content-stream processing**: remove the text operators matching the positions, then
   draw a rectangle or label. More work and more risk.
3. **Fallback**: rasterise the affected pages (image) and apply redaction on the image, which removes
   the text but loses the text layer of those pages.

Decision: check the pdfSweep licence first; otherwise use option 3 as the safe fallback.
Regression check: redacted text must no longer be extractable from the produced PDF.

Styles: `black` (solid black rectangle) and `label` (type label, for example `[NAME]`). Refused
with 422 if the document is truncated or the format is not PDF.

## 8. Security and privacy

- **Logs**: only `request_id`, durations, states, number of files, format types. Never text; file
  names to be decided if considered sensitive.
- **Automated test**: a test sends documents containing recognisable values and checks that they
  appear neither in the response nor in captured logs.
- **Memory**: no temporary files; in-memory streams; released after the response.
- **Decompression**: size and ratio limit before fully reading a DOCX.
- **Secrets**: LLM key only in an environment variable; `.env` ignored by git; `.env.example` with
  empty values.
- **Warning**: during development the provided key is used only with fictitious documents; before
  sending real documents, check where the gateway's models run.

## 9. Configuration

Environment variables (starting values, all adjustable):

| Variable | Role | Start |
|---|---|---|
| `LLM_BASE_URL` | OpenAI-compatible API address | empty |
| `LLM_API_KEY` | Key | empty, never committed |
| `LLM_MODEL` | Model | `mistral-large-3` (to confirm) |
| `LLM_TIMEOUT_SECONDS` | Call timeout | 30 |
| `NER_BASE_URL` | NER container address | empty |
| `LIMITS_MAX_FILE_MB` | File size | 50 |
| `LIMITS_MAX_TEXT_CHARS` | Extracted text | 1,000,000 |
| `LIMITS_MAX_DOCUMENT_SECONDS` | Time per document | 60 |
| `LIMITS_MAX_DECOMPRESSED_MB` | Unzipped size of a DOCX | 200 |
| `NER_TIMEOUT_SECONDS` | Timeout of one call to the NER container | 30 |
| `API_KEY` | Optional: when set, `/v1/analyze` and `/v1/redact` require the `X-API-Key` header | empty |

## 10. Deployment

- Docker image of the service (two-stage build: Maven compile, then JRE run).
- Second container for the NER, linked by docker-compose; if a single image is preferred, the NER
  moves into the JVM (ONNX Runtime) at the cost of extra work.
- Health probe: `/v1/health`.
- CI pipeline: build, tests, image build (template to be agreed).

## 11. Test strategy

| Level | Content |
|---|---|
| Unit | Each rule (valid, invalid, formats), score, NER chunking, LLM schema validation |
| Component | Extraction per format with positions; redaction (text not extractable afterwards) |
| Integration | `/v1/analyze` and `/v1/redact` with simulated NER and LLM |
| Test set | The 11 documents and their expected JSON, compared automatically |
| Security | No value in responses and logs; trap document stays HIGH; decompression |
| Robustness | LLM down, NER down, timeout exceeded, corrupted file |

The LLM is simulated in automated tests (no real call, no cost). A separate manual test compares the
real models.

## 12. Delivery plan

| # | Step | Verifiable output |
|---|---|---|
| 0 | Specification, design and OpenAPI validated | Contract approved by the project owner |
| 1 | Spring Boot skeleton, `/health`, `/categories`, Docker | Service starts in a container |
| 2 | Fictitious test set and expected JSON | 11 documents |
| 3 | Text extraction with positions (TXT, CSV, PDF, DOCX) | Tests per format |
| 4 | Rules detector | Unit tests |
| 5 | Score, levels, limits, truncation | Full `/v1/analyze` with rules only |
| 6 | LLM client, schema validation, anti-injection | Trap document HIGH |
| 7 | NER comparison and integration | Table in the README |
| 8 | PDF redaction | Text not extractable |
| 9 | Web page | Upload, result, download |
| 10 | README, CI, licence, demo | Delivery |

## 13. Risks

| Risk | Mitigation |
|---|---|
| Slow LLM on CPU | Short excerpts, strict timeout, flagged fallback, per-detector timing |
| Variable LLM answers | LLM only a floor for the level, never the decider; repeated measurements |
| Weak NER in French | Comparison on the test set, rules as a safety net |
| Redaction tool licence | Check before choosing, rasterisation fallback |
| Injection in the document | Validated schema, trap document in the tests |
| Leak through logs | Automated test, no content logged |
| One-week deadline | Short steps, demo possible from step 5 |
