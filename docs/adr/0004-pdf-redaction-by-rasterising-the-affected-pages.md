# ADR 0004: PDF redaction by rasterising the affected pages

**Status:** accepted. **Date:** 2026-11-06.

## Context
Redaction must really remove the text, not draw a rectangle over it: the specification forbids a
box on top of selectable text. A half-redacted document is more dangerous than a refusal.

## Options
1. A commercial or AGPL library built for it (the design named pdfSweep): its licence terms were not
   checked.
2. Rewrite the PDF content streams to delete the matching text operators: precise, but a lot of work
   and risk (fonts, encodings, text split over several operators).
3. Draw each affected page to an image with the findings painted over and replace the page by it.

## Decision
Option 3 (the fallback written in the design). Pages without a finding are copied unchanged. The
original metadata is not copied. A test extracts the text of the produced PDF and checks the redacted
values are gone.

## Consequences
- A redacted page loses its whole text layer (no search, no selection).
- Refused with 422, never half-redacted: truncated document, scan, rotated page to redact.
- Redaction is only as complete as the detection. The NER first missed the "net a payer" amount of
  the fictitious payslip; a dedicated label now finds it, but other wordings and bare salary
  amounts still escape (`ner-service/README.md`, "Precision and recall"). A human review stays
  necessary.
