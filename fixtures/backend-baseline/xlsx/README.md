# Frozen XLSX rendering oracle for Phase 3B

Generated on 2026-10-06 from production sources at `72c21c6` (the XLSX renderer that drew straight through PDFBox,
before the backend migration). Configuration: bundled fonts enabled; system fonts and font downloads disabled;
default PDFBox backend. Default dependency versions (POI 5.5.1 / PDFBox 3.0.8).

Inputs:

- `xlsx-*.xlsx` are written by `XlsxBackendFixtures` (test sources) and committed here; the committed files, not the
  builders, are the oracle input. They cover simple cells and formulas, number/date/percent/currency formats,
  Vietnamese (NFC, NFD, mixed), merged cells, every border style, solid and pattern fills, wrapping/alignment/
  shrink/indent/rotation, multi-page print titles and manual breaks, several sheets (hidden, print area, differing
  paper), PNG alpha/JPEG pictures, orientation/scale/fit/margins/centring, and paper codes (A3, Legal, A5, unknown).
- `XLSX-*.pdf` are the oracle for the anonymized corpus inputs under `fixtures/corpus/xlsx/<name>/input.xlsx`.

`capture-72c21c6.log` records page count, size and warning codes of each oracle render.

The parity test reads these PDFs; it never rewrites them. Checksum manifest: `sha256.txt`.
