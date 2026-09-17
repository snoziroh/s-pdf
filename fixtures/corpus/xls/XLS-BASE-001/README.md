# XLS-BASE-001

Status: BLOCKED_REFERENCE
Phase R use: DEFERRED_AFTER_R5 (XLS is deferred behind the three OOXML formats)  
Format: XLS, binary BIFF8 workbook in an OLE2 compound file
Sensitivity: synthetic content, see section "Recorded metadata"
Redistribution: permitted for project and test distribution
Authoring rules: `docs/corpus/OFFICE_FIXTURE_AUTHORING.md`


> **Phase R note.** `BLOCKED_REFERENCE` above refers to the *reference PDF*,
> which is deferred to Phase F. It does not block development. See
> `docs/DEVELOPMENT_PLAN.md` section 4 and `docs/README.md`.

## Purpose

This fixture establishes the first XLS corpus baseline for:

- COMMON-004
- COMMON-005
- XLS-001
- XLS-002
- XLS-003
- XLS-005

## Relationship to XLSX-BASE-001

`REFERENCE_PROCEDURE.md` section 7 requires the XLS and XLSX baselines to express
equivalent visible content so their semantic models and PDFs can be compared
without assuming identical file internals.

This fixture is the same workbook saved through Excel's `Excel 97-2003 Workbook`
writer. The cell values, styles, geometry and print setup are defined in
`fixtures/corpus/xlsx/XLSX-BASE-001/README.md`, which is the single source for
them. This file records only what is specific to the binary variant, so the two
documents cannot drift apart.

Equivalent visible content does not mean equivalent bytes, equivalent internal
records or an identical hash. The two files are independent inputs and each needs
its own reference PDF.

## How this input was produced

| Item | Value |
|---|---|
| Authoring engine | Microsoft Excel desktop |
| Application version | 16.0 |
| Build | 16.0.14334.20848, Office LTSC Professional Plus 2021, x64, en-us |
| Route | the in-memory workbook was saved twice: `xlOpenXMLWorkbook` (51) to `input.xlsx`, then `xlExcel8` (56) to `input.xls` |
| Operating system | Windows 11 Home 10.0.26200 |
| Generator script | `make-xls.ps1`, session scratchpad, not committed |

No compatibility loss was reported. The workbook uses no feature that BIFF8
lacks.

This file was produced by Excel's binary writer. It is not a renamed ZIP. Feature
XLS-001 exists to prove the detector distinguishes a real binary workbook, so a
renamed package would make this fixture prove the opposite of what it claims.

## Container verification

The first eight bytes are `D0-CF-11-E0-A1-B1-1A-E1`, the OLE2 compound file
signature, confirmed after saving. Section 5 of
`docs/corpus/OFFICE_FIXTURE_AUTHORING.md` has the command.

An OLE2 signature proves the container, not the payload. Distinguishing a
workbook from any other OLE2 document is the importer's job under XLS-001 and is
tested in STEP-38, not here.

### Open this file read-only

Opening `input.xls` read-write and closing it without saving still rewrites the
OLE2 container and changes the SHA-256, while leaving `LastWriteTime` unchanged.
This was measured on the authoring build and it silently invalidated the first
hash recorded for this fixture.

Always pass `ReadOnly` when inspecting it:

```powershell
$wb = $excel.Workbooks.Open($path, 0, $true)
$wb.Close($false)
```

Verified read-only: the bytes are stable across repeated open and close cycles.
The Open XML fixtures do not have this problem. See section 6 of
`docs/corpus/OFFICE_FIXTURE_AUTHORING.md`.

## Recorded metadata

The OLE2 `SummaryInformation` stream carries the same author fields as the XLSX
variant, including the signed-in account name. The project owner reviewed this on
16/09/2026 and decided to keep it. This is a deliberate, recorded deviation from
`REFERENCE_PROCEDURE.md` section 4.1. Re-evaluate it before this repository is
shared, published or handed outside the project.

Unlike the Open XML formats, this stream cannot be inspected by unzipping. Read
it through `File` then `Info` inside Excel.

The cell data itself is synthetic.

## Render profile

Use:

`fixtures/corpus/profiles/spreadsheet-base-v1.json`

The same profile serves both spreadsheet baselines. Its `formats` field lists
`XLSX` and `XLS`.

## Verified after saving

Read back from `input.xls` itself, not from the XLSX it was derived from.

| Check | Result |
|---|---|
| `FileFormat` | 56, `xlExcel8` |
| Sheet order and visibility | `DuLieu` visible, `ThamChieu` visible, `An` hidden |
| `A3` display, `ISTEXT` | `0001`, TRUE |
| `C3` display, `ISNUMBER` | `2026-01-15`, TRUE |
| `D12` display | `9,876,543.21` |
| `E3` `ISLOGICAL` | TRUE |
| `F3` display, `ISERROR`, `HasFormula` | `#N/A`, TRUE, False |
| `A1:F1` merged, title text | TRUE, `Bảng dữ liệu cơ sở` |
| `B4` wrap, row 4 height | TRUE, 48 pt |
| Print area, repeat rows, zoom | `$A$1:$F$13`, `$1:$2`, 100 |
| `DuLieu` horizontal breaks, vertical breaks | above row 12, 0 |
| `DuLieu` page count | 2 |
| `ThamChieu` page count, fit-to-pages, print area | 1, 1 wide by 1 tall, `$A$1:$J$4` |
| `ThamChieu` `J4` | `R4C10` |
| Formula cells in the workbook | 0 |
| `Normal` style font | Noto Sans 11 pt |

Every one of these matches `XLSX-BASE-001`, so the equivalence requirement in
`REFERENCE_PROCEDURE.md` section 7 holds at the semantic level.

## Important anchors

The anchors are the same five anchors defined in
`fixtures/corpus/xlsx/XLSX-BASE-001/README.md`, measured on this fixture's own
reference PDF.

An additional cross-fixture check applies once both references exist: the
`XLSX-BASE-001` and `XLS-BASE-001` reference PDFs must agree on page count, page
order and extracted text content. A difference between them is a finding about
the reference environment and must be recorded here before either fixture becomes
`READY`.

## Reference preparation

Blocked. The reference build and the font files are now pinned, but two
operational conditions are open:

1. The pinned Noto Sans faces in `fixtures/corpus/fonts/` are not installed on
   the machine that will export the reference. Office resolves fonts from the
   operating system, not from this repository, so without installing them the
   export silently substitutes a different face and the result is
   `INVALID_REFERENCE` under `visual-acceptance-v1` section 10.
2. No independent reference PDF has been produced.

Pinned in STEP-02.e: Microsoft Office LTSC Professional Plus 2021,
16.0.14334.20848, x64, en-us, perpetual channel, recorded in
`docs/contracts/product-requirements-v1.md` section 10.1. Noto Sans 2.015
hinted, recorded in `fixtures/corpus/fonts/README.md`.

When unblocked, follow the same export procedure as `XLSX-BASE-001`: select
`DuLieu` and `ThamChieu`, leave `An` hidden and unselected, export with Excel's
PDF export, PDF/A disabled.

Record here before changing the manifest to `READY`:

- Microsoft Excel edition, version and complete build number used for the export;
- operating system version and locale;
- workbook calculation mode and confirmation that no recalculation was performed;
- the exact sheets selected for export;
- confirmation that the installed Noto Sans faces match the SHA-256 values
  in `fixtures/corpus/fonts/README.md`;
- input XLS SHA-256;
- reference PDF SHA-256;
- observed page count and per-page dimensions;
- the cross-fixture comparison result against `XLSX-BASE-001`;
- independent reviewer identity or review record.

The implementation under test must not generate the reference PDF.
