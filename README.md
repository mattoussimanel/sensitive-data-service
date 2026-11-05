# Sensitive data detection service

A REST service that reads documents (TXT, CSV, PDF, DOCX) and tells how sensitive they are: a
score from 0 to 100, a level (`LOW`, `MEDIUM`, `HIGH`), the categories found and the positions
of each finding.

**The service stores nothing and never returns a detected value.** Responses and logs contain
only the type, the category, the count and the position of each finding.

## Status

This is the first version: **exact rules only**. The NER and LLM detectors, PDF redaction and the
web page are planned as separate steps (see [Roadmap](#roadmap)).

| Detects (rules) | Check |
|---|---|
| IBAN | country length and checksum |
| Bank card number | Luhn |
| French social security number (`FR_NIR`) | 2-digit key, Corsica 2A/2B |
| SIRET, SIREN | Luhn |
| Phone number | French and `+` international formats |
| E-mail address | pattern |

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
| `POST /v1/redact` | Declared in the contract, **not implemented yet** (answers 501) |
| `GET /v1/health` | State of the service and detectors |
| `GET /v1/categories` | Categories and entity types |

```bash
curl -F "files=@payslip.pdf" -F "files=@export.csv" localhost:8080/v1/analyze
```

Query parameters of `/v1/analyze`: `detectors` (default all), `categories` (default all),
`include_locations` (default `true`). The optional `X-Request-Id` header is returned as
`request_id`.

Each file gets its own result; the HTTP status is 200 even when a file is skipped. A file that
could not be analysed is **never** reported as `LOW`:

| Case | `status` | `reason` |
|---|---|---|
| Empty file | `skipped` | `empty file` |
| Unknown or missing extension | `skipped` | `unsupported format` |
| Scan, or PDF with no text layer | `skipped` | `no readable text` |
| Password-protected PDF | `skipped` | `password protected` |
| Corrupted file | `skipped` | `corrupted file` |
| DOCX that expands too much (zip bomb) | `skipped` | `decompressed size exceeds limit` |
| File over the size limit | HTTP 413 for the whole request | the web server rejects it before the service sees it |
| Text over the limit | `analyzed` | `truncated: true`, the rules still run on all of it, `detectors_not_run` lists the others |

## Configuration

Settings are in `src/main/resources/application.yml`. Any of them can be overridden with an
environment variable (see `.env.example` and `docker-compose.yml`).

| Setting | Default | Meaning |
|---|---|---|
| `limits.max-file-mb` | 50 | Maximum size of one file |
| `limits.max-request-mb` | 500 | Maximum size of one request (several files) |
| `limits.max-text-chars` | 1,000,000 | Extracted text above this is `truncated` |
| `limits.max-document-seconds` | 60 | Time allowed to the detectors per document |
| `limits.max-decompressed-mb` | 200 | Maximum size of a DOCX once unzipped |
| `scoring.weights.*` | see below | Points per entity type |
| `scoring.medium-from` / `high-from` | 30 / 70 | Level thresholds |
| `scoring.repeat-bonus` / `repeat-cap` | 0.10 / 30 | Diminishing points for repeated findings |

## Score

A type found `n` times scores `weight × (1 + 0.10 × (min(n, cap) − 1))`; the total is rounded and
capped at 100. Starting weights: `FR_NIR` 45, `ID_NUMBER` 40, `HEALTH` 40, `IBAN` 35,
`CREDIT_CARD` 35, `BIRTH_DATE` 20, `SALARY` 20, `PERSON` 8, `ADDRESS` 8, `PHONE` 5, `EMAIL` 5,
`SIRET`/`SIREN` 3. `LOW` is below 30, `MEDIUM` from 30 to 69, `HIGH` from 70.

The weights and the cap are tuning values, not final: they are adjusted on the test set. For
example the repetition cap is 30 because with 10 an export of 200 customers (e-mails and phones)
scored 19, below `MEDIUM`.

When no reliable level exists (skipped file, detector timeout, truncated text with no finding),
`score` and `level` are absent.

## Privacy

- No document, extracted text or detected value is written to disk or to the logs.
- Responses contain types, categories, counts and positions only.
- Error messages (`application/problem+json`) never contain document content.
- The Docker Compose file runs the container with a read-only file system.

## Tests

```bash
./mvnw verify
```

`src/test/resources/testset/` holds fictitious documents (payslip, invoice, customer export,
technical specification, brochure, scan, very long PDF, trap document, customer letter) and,
next to each, an `*.expected.json` with the expected result. They are rebuilt by
`TestSetGenerator` (run its `main` with the output directory). Every name and number is invented;
IBAN, social security number and SIRET have valid keys.

Not judged by the rules alone, so only partly asserted for now: names, addresses, salaries, health
data and the trap document (they need the NER and the LLM).

## Roadmap

1. **LLM detector** – health data and context-dependent information; the trap document must stay `HIGH`.
2. **NER detector** – names, addresses; the customer export reaches `HIGH`.
3. **PDF redaction** (`/v1/redact`) – real removal of the text.
4. **Web page** to try the service.

The choice of the entity model and of the LLM, with measurements on the test set, will be added
to this README when those two detectors exist. No figure is given before they have been measured.

## Documentation

- [Specification](docs/en/specification.md)
- [Design](docs/en/design.md)
- [OpenAPI contract](docs/en/openapi.yaml)

## Licence

[GNU Affero General Public License v3.0 or later](LICENSE).
