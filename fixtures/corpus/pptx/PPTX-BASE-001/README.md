# PPTX-BASE-001

Status: BLOCKED_REFERENCE
Current use: CODE-04 PPTX -> PDF end-to-end test input  
Format: PPTX, transitional Open XML
Sensitivity: synthetic content, see section "Recorded metadata"
Redistribution: permitted for project and test distribution
Authoring rules: `docs/corpus/OFFICE_FIXTURE_AUTHORING.md`


> `BLOCKED_REFERENCE` refers only to a future independent visual reference.
> It does not block CODE-04; expected results are asserted in test code.

## Purpose

This fixture establishes the first PPTX corpus baseline for:

- COMMON-004
- COMMON-005
- PPTX-001
- PPTX-002
- PPTX-003
- PPTX-004
- PPTX-007

It covers slide size and order, a hidden slide, theme and layout inheritance,
text box runs with bullets at two outline levels, three basic shapes with an
explicit z-order, and one PDF page per exported slide with searchable text.

It deliberately contains no picture, no group, no table and no chart. Those
belong to PPTX-005, PPTX-006, PPTX-008 and PPTX-009 and will get their own
fixtures.

## How this input was produced

| Item | Value |
|---|---|
| Authoring engine | Microsoft PowerPoint desktop |
| Application version | 16.0 |
| Build | 16.0.14334.20848, Office LTSC Professional Plus 2021, x64, en-us |
| Save format | `ppSaveAsOpenXMLPresentation` (24) |
| Operating system | Windows 11 Home 10.0.26200 |
| Generator script | `make-pptx.ps1`, session scratchpad, not committed |

## Recorded metadata

`docProps/core.xml` records `dc:creator` and `cp:lastModifiedBy` as
`Quyền Trần Mạnh`. The project owner reviewed this on 16/09/2026 and decided to
keep the real name rather than change the Office configuration or post-process
the saved bytes. This is a deliberate, recorded deviation from
`REFERENCE_PROCEDURE.md` section 4.1. Re-evaluate it before this repository is
shared, published or handed outside the project.

The slide content itself is synthetic.

## Render profile

Use:

`fixtures/corpus/profiles/presentation-base-v1.json`

## Measured structure

Every value below was read back from the saved presentation.

| Property | Value |
|---|---|
| Slides | 4 authored, 3 exported |
| Slide size | 960 x 540 pt, 16:9 |
| Theme major latin font | Noto Sans |
| Theme minor latin font | Noto Sans |

| Slide | Layout | Hidden | Shapes |
|---|---|---|---|
| 1 | Title Slide | no | 2 |
| 2 | Title and Content | no | 2 |
| 3 | Blank | no | 3 |
| 4 | Title Only | yes | 1 |

### Font resolution

The theme font scheme is overridden so both the major and minor latin fonts are
Noto Sans. No slide, layout, placeholder or run carries a direct typeface.

This was confirmed by inspecting the saved package: `ppt/slides/slide1.xml`,
`slide2.xml` and `slide4.xml` contain no `a:latin`, `a:ea` or `a:cs` element at
all, and `ppt/theme/theme1.xml` declares
`<a:latin typeface="Noto Sans"/>` for both `majorFont` and `minorFont`.

Reading `TextRange.Font.Name` from a live PowerPoint object can report
`Times New Roman` for placeholder text on some slides. That is a property of the
live object model, not of the saved file. The package XML is authoritative and
shows clean theme inheritance, which is exactly what PPTX-002 requires.

## Content

### Slide 1, layout `Title Slide`

| Placeholder | Text |
|---|---|
| Title | `Bản trình bày cơ sở` |
| Subtitle | `Fisca corpus PPTX-BASE-001` |

Both placeholders sit at their layout positions and were not moved or resized.
Measured: title at left 120, top 88.375, 720 x 188 pt; subtitle at left 120,
top 283.625, 720 x 130.375 pt.

### Slide 2, layout `Title and Content`

Title: `Danh sách dấu đầu dòng`

Content placeholder, five bulleted paragraphs. Measured indent levels are
`1, 1, 2, 2, 1`.

| Paragraph | Level | Text |
|---|---|---|
| 1 | 1 | `Mục thứ nhất` |
| 2 | 1 | `Mục thứ hai` |
| 3 | 2 | `Mục con hai một` |
| 4 | 2 | `Mục con hai hai` |
| 5 | 1 | `Mục thứ ba` |

Autofit is switched off on the content placeholder. Autofit would make the
rendered font size depend on the measuring engine, which would make the reference
irreproducible.

### Slide 3, layout `Blank`

Three objects, listed from back to front. All positions were set numerically and
verified after saving.

| z | Name | Kind | Left | Top | Width | Height | Fill | Outline |
|---|---|---|---|---|---|---|---|---|
| 1 | `BaseRectangle` | rectangle | 72 | 108 | 288 | 144 | RGB `2E5E9E` | none |
| 2 | `MiddleOval` | oval | 216 | 180 | 288 | 144 | RGB `F2C200` | black, 2 pt |
| 3 | `TopTextBox` | text box | 360 | 252 | 360 | 72 | none | none |

All values are points. The text box contains `Lớp trên cùng` at 24 pt, left
aligned, autofit off, with no direct font name.

The three objects overlap deliberately. The overlap is the only way a reference
PDF can prove z-order, which is what PPTX-004 tests.

`Shapes.AddTextbox` shrink-wraps the box to its text at creation time, which
gives a height of about 36.35 pt. The declared height of 72 pt is restored after
autofit is switched off. A regenerated fixture that reports 36.35 pt has skipped
that step and does not match anchor A6.

### Slide 4, layout `Title Only`, hidden

Title: `Slide ẩn không được xuất`

## Hidden slide expectation

The profile declares `"hiddenSlidePolicy": "exclude"`, so the exported PDF must
contain 3 pages.

If the pinned PowerPoint build exports 4 pages, the export does not match this
profile. Record the observed behaviour here and redo the export with the correct
option. Do not accept the 4 page PDF and do not edit the profile to match the
tool. `visual-acceptance-v1` classifies that situation as `INVALID_REFERENCE`.

## Important anchors

| Anchor | Location | Measured property |
|---|---|---|
| A1 | slide 1 title first glyph | left edge x and baseline y |
| A2 | slide 2 level 2 bullet glyph of paragraph 3 | left edge x, proving indent inheritance |
| A3 | slide 2 paragraph 5 first glyph | baseline y, proving line and paragraph spacing |
| A4 | slide 3 rectangle | all four edges |
| A5 | slide 3 oval | all four edges, and visible occlusion of the rectangle |
| A6 | slide 3 text box first glyph | left edge x and baseline y, drawn above both shapes |
| A7 | every page media box | width and height, expected 960 x 540 points |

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

When unblocked, use `File` then `Export` then `Create PDF/XPS`. In `Options` set
publish what to `Slides`, slide range to all, frame slides off, comments off, ink
markup off, document structure tags off, and PDF/A off.

Record here before changing the manifest to `READY`:

- Microsoft PowerPoint edition, version and complete build number used for the
  export;
- operating system version;
- confirmation that no font substitution warning appeared;
- the exact export options selected;
- whether the hidden slide was excluded, and the observed page count;
- confirmation that the installed Noto Sans faces match the SHA-256 values
  in `fixtures/corpus/fonts/README.md`;
- input PPTX SHA-256;
- reference PDF SHA-256;
- observed per-page dimensions;
- independent reviewer identity or review record.

The implementation under test must not generate the reference PDF.
