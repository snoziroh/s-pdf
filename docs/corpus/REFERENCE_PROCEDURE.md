# Corpus and Independent Reference Procedure

Status: **SKIPPED in Phase R** (kept for Phase F)  
Owning step: STEP-02 (SKIPPED)  
Depends on: STEP-01 Done  
Related contract: `docs/contracts/visual-acceptance-v1.md`

> **Do not execute this procedure now.** Phase R (see
> `docs/DEVELOPMENT_PLAN.md`) prioritises a runnable DOCX/XLSX/PPTX → PDF
> pipeline. Producing independent reference PDFs requires a pinned Office
> install, pinned fonts installed on the export machine and an independent
> review — none of which produce runnable code, and all of which are currently
> blocked.
>
> What Phase R still uses from this directory:
>
> - the **input** files under `fixtures/corpus/<format>/<fixture-id>/input.*`,
>   as smoke inputs for end-to-end tests;
> - the render profiles under `fixtures/corpus/profiles/`, as the page size,
>   margin and font settings a test passes to the renderer;
> - the font files under `fixtures/corpus/fonts/`, as the deterministic fonts
>   the shaper and the PDF backend embed.
>
> What Phase R does **not** do: export reference PDFs, hash them, review them,
> or move any fixture out of `BLOCKED_REFERENCE`. Expected results in Phase R
> are written as assertions in test code, not as golden PDFs.
>
> This document stays in the repository unchanged so Phase F can resume it.

## 1. Purpose

This procedure defines how an input fixture and its independent reference PDF
enter the Fisca PDF Maker compatibility corpus.

A fixture is not evidence until its input, profile and reference PDF are
available, hashed and reproducible. Output produced by Fisca PDF Maker must
never be used as its own reference.

## 2. Required layout

Each fixture uses this layout:

```text
fixtures/corpus/<format>/<fixture-id>/
  input.<extension>
  reference.pdf
  README.md
```

Versioned profiles use:

```text
fixtures/corpus/profiles/<profile-name>.json
```

Generated comparison artifacts are not authoritative references:

```text
target/corpus-report/<fixture-id>/
  actual.pdf
  page-001.png
  reference-page-001.png
  diff-page-001.png
  overlay-page-001.png
  report.json
```

## 3. Manifest states

Allowed manifest states are:

- `BLOCKED_INPUT_AND_REFERENCE`: neither usable input nor reference is present.
- `BLOCKED_REFERENCE`: input and profile exist, but independent reference is missing.
- `READY`: input, profile, reference and hashes exist; acceptance has not run.
- `VERIFIED`: all required gates passed for the recorded environment.
- `REJECTED`: fixture or reference is invalid and must not be used.

A missing hash is represented by `NOT_AVAILABLE`. It is valid only in a blocked
state.

## 4. Common preparation rules

For every fixture:

1. Use synthetic data without personal, financial, credential or customer information.
2. Record the authoring tool and exact version in the fixture README.
3. Record operating system, locale, timezone, installed fonts and application print settings.
4. Embed or package every redistributable font and image required by the fixture.
5. Disable automatic content updates before producing the reference.
6. Do not fetch remote resources while producing or testing the fixture.
7. Save the input before exporting the reference.
8. Compute SHA-256 for the final input and reference bytes.
9. Record all covered feature IDs from `docs/compatibility-matrix.csv`.
10. Move the manifest entry to `READY` only after every required artifact exists.

If an input is regenerated or edited, its old reference is invalid until it has
been independently regenerated and reviewed.

## 5. HTML reference

The selected browser version must be pinned before an HTML fixture becomes
`READY`.

Reference preparation:

1. Open the local fixture with networking disabled.
2. Use print media.
3. Use the viewport, DPI, paper, scale and margins declared by the fixture profile.
4. Disable browser-added headers and footers unless the fixture specifically tests them.
5. Confirm that every font and resource resolves locally.
6. Print directly to PDF.
7. Reopen the PDF and visually compare it with the browser print preview.
8. Record browser name, full version and operating system in the fixture README.

Dynamic network content is forbidden. JavaScript behavior is outside the
current version 1.0 scope and must not be needed to construct the reference.

## 6. DOCX reference

Use the pinned Microsoft Word desktop build.

Before export:

- confirm page size, orientation, margins and section boundaries;
- update fields only according to the fixture profile;
- confirm tracked-change display policy;
- confirm font substitution warnings are absent;
- confirm linked resources have been converted to local or embedded resources.

Export using Word's PDF export with PDF/A disabled unless a fixture explicitly
tests PDF/A. Record all export options and the complete Word build number.

## 7. XLSX and XLS reference

Use the pinned Microsoft Excel desktop build.

Before export:

- record workbook calculation mode;
- recalculate only according to the fixture formula policy;
- record cached formula state;
- confirm sheet selection, print area, page order, repeat titles and manual breaks;
- confirm scaling, fit-to-page, paper size, orientation and margins;
- confirm hidden row, column and sheet policy;
- inspect print preview for every exported page.

Export using Excel's PDF export and record the complete Excel build number and
all selected sheets.

The XLS and XLSX baseline fixtures should express equivalent visible content so
their semantic models and PDFs can be compared without assuming identical file
internals.

## 8. CSV reference

CSV uses the versioned Fisca CSV profile because CSV itself has no canonical
print layout.

The independent reference reviewer must:

1. Import every field as text unless the profile declares a column type.
2. Verify escaped quotes, embedded newlines and leading zeroes against the raw input.
3. Confirm formula-like text is not executed.
4. Apply exactly the profile's widths, wrapping, page size, margins, orientation and locale.
5. Export a PDF through the reference tool recorded in the fixture README.
6. Audit each source record against the visible reference PDF.

The reference tool must not contain or call Fisca PDF Maker code.

## 9. PPTX reference

Use the pinned Microsoft PowerPoint desktop build.

Before export:

- confirm slide size and slide order;
- record whether hidden slides are included;
- confirm theme and master resolution;
- confirm font substitutions are absent;
- verify image crop, rotation, transparency, grouping and z-order;
- exclude animations, transitions and audio playback from static PDF expectations.

Export one PDF page per selected slide and record the complete PowerPoint build
number.

## 10. Hashing

Run from the repository root after the final bytes exist:

```powershell
Get-FileHash -Algorithm SHA256 -LiteralPath '<input-path>'
Get-FileHash -Algorithm SHA256 -LiteralPath '<reference-pdf-path>'
```

Store lowercase hexadecimal hashes in `fixture-manifest.csv`.

Do not hash screenshots or temporary viewer output as substitutes for the input
and reference PDF hashes.

## 11. Independent review

A fixture becomes `READY` only after someone other than the implementation
author confirms:

- the input contains the intended feature IDs;
- the reference was generated by the documented independent engine;
- no required content is missing;
- the profile and environment are sufficient to reproduce the reference;
- hashes match the committed bytes.

A fixture becomes `VERIFIED` only through the acceptance process defined in
`docs/contracts/visual-acceptance-v1.md`.

## 12. Initial corpus gate

STEP-02 requires at least one `READY` fixture for each of:

- HTML
- DOCX
- XLSX
- XLS
- CSV
- PPTX

If an input, pinned reference engine or reference PDF is unavailable, the entry
remains blocked. A blocked entry does not satisfy the gate and must not be
described as verified.