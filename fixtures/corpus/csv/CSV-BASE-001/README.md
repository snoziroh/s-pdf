# CSV-BASE-001

Status: BLOCKED_REFERENCE  
Phase R use: DEFERRED_AFTER_R5 (CSV is deferred behind the three OOXML formats)  
Format: CSV  
Encoding: UTF-8 without BOM  
Sensitivity: synthetic  
Redistribution: permitted for project and test distribution


> **Phase R note.** `BLOCKED_REFERENCE` above refers to the *reference PDF*,
> which is deferred to Phase F. It does not block development. See
> `docs/DEVELOPMENT_PLAN.md` section 4 and `docs/README.md`.

## Purpose

This fixture establishes the first CSV corpus baseline for:

- COMMON-004
- COMMON-005
- CSV-001
- CSV-002
- CSV-004
- CSV-006

It covers:

- a header record;
- quoted fields;
- an embedded comma;
- escaped double quotes;
- a multiline field;
- Vietnamese UTF-8 text;
- identifiers with leading zeroes;
- formula-like text that must not be evaluated;
- decimal-looking values that remain text.

## Render profile

Use:

`fixtures/corpus/profiles/csv-base-v1.json`

Every column in this fixture is text. The independent reference must preserve
the exact visible values, including leading zeroes.

## Reference preparation

Blocked. The fonts are pinned in STEP-02.e but are not installed on this
machine, and no reference PDF has been produced.

When unblocked, create `reference.pdf` through an independent CSV reference
workflow that does not contain or call Fisca PDF Maker code.

Before export:

1. Import all six columns as text.
2. Confirm there are three data records.
3. Confirm the second record contains one multiline `note` field.
4. Confirm formula-like values remain visible text.
5. Apply the exact page and column settings from the render profile.
6. Confirm the header repeats if the data crosses a page boundary.
7. Confirm no automatic date or number conversion occurred.

Record in this file before changing the manifest to `READY`:

- reference application and full version;
- operating system version;
- confirmation that the installed Noto Sans faces match the SHA-256 values
  in `fixtures/corpus/fonts/README.md`;
- input CSV SHA-256;
- reference PDF SHA-256;
- independent reviewer identity or review record.

The implementation under test must not generate the reference PDF.