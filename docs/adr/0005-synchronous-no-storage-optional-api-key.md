# ADR 0005: synchronous, nothing stored, an optional API key

**Status:** accepted. **Date:** 2026-11-04, completed 2026-11-07.

## Context
The service will be called by other applications (LinShare, Twake) and handles sensitive documents.
It must not become a place where those documents or the data found in them stay.

## Decision
- **Synchronous processing** in memory: one request, one answer. No queue, no database, no file kept.
  Uploads below the size limit stay in memory (Spring's default would write each upload to a temporary
  file); the container file system is read-only.
- **Nothing sensitive in answers or logs:** types, categories, counts and positions only. Each request
  is logged as one line (method, path, status, duration) carrying its identifier, never the query,
  the file names or any content.
- **Authentication optional:** the service is meant to run behind the company's own gateway, so there
  is no built-in user model. When `API_KEY` is set, `POST /v1/analyze` and `/v1/redact` require the
  `X-API-Key` header (compared in constant time, never logged); otherwise they are open.
- **Limits:** 50 MB per file, 1,000,000 characters of text, 60 s per document, 200 MB for a DOCX once
  unzipped (zip-bomb guard). Over a limit the answer says `skipped` or `truncated`.

## Consequences
- No 403: there are no roles. If callers must be told apart, an identity from the company's
  single sign-on has to be added.
- A very large batch is analysed one file after the other: a long request.
