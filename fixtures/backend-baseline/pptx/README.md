# Frozen PPTX rendering oracle for Phase 3C

Generated on 2026-10-06 from production sources at `3748844` (the PPTX renderer that drew straight through PDFBox,
before the backend migration). Configuration: bundled fonts enabled; system fonts and font downloads disabled;
default PDFBox backend. Default dependency versions (POI 5.5.1 / PDFBox 3.0.8).

Inputs:

- `pptx-*.pptx` are written by `PptxBackendFixtures` (test sources) and committed here; the committed files, not the
  builders, are the oracle input. They cover plain text and alignment, Vietnamese (NFC, NFD, mixed runs), several font
  families (including an unknown one), twelve preset shapes plus a freeform with curves, dashed lines/arrow
  decorations/outline-only/fill-only shapes, fill and stroke alpha (including opaque-transparent-opaque sequences and a
  translucent PNG), rotation/flip/rotated text, nested and rotated/flipped groups, PNG alpha/JPEG pictures with crop,
  rotation, flip, border and repetition, slide background, multiple slides with a hidden one, a table with merged
  cells, bullets and numbering, z-order overlap, resource-cache stress (100 shapes with one alpha, 40 boxes with one
  font) and a 4:3 slide size.
- `PPTX-BASE-001.pdf` is the oracle for the corpus input `fixtures/corpus/pptx/PPTX-BASE-001/input.pptx`.

`capture-3748844.log` records page count, size and warning codes of each oracle render.

The parity test reads these PDFs; it never rewrites them. Checksum manifest: `sha256.txt`.
