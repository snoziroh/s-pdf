# Visual and Semantic Acceptance Contract v1

Status: Proposed, **DEFERRED to Phase F**  
Contract version: visual-acceptance-v1  
Owning step: STEP-02 (SKIPPED in Phase R)  
Depends on: product-requirements-v1

> **Not active in Phase R.** Every gate in this document requires an
> independently produced reference PDF. No such reference exists yet
> (`docs/corpus/fixture-manifest.csv` reports `BLOCKED_REFERENCE` for all six
> fixtures), so these gates cannot decide whether code may advance.
>
> While Phase R runs:
>
> - Progress is gated by **Gate R** in `docs/DEVELOPMENT_PLAN.md` section 4.1:
>   build green, PDF produced and reloadable, expected text extracted, no block
>   of content lost without a warning.
> - STEP-09 (testkit, rasterizer, SSIM, diff and overlay reports) is **SKIPPED**.
>   Do not build image-diff infrastructure in Phase R.
> - This document keeps full force for one thing only: a feature may be written
>   as `verified` in `docs/compatibility-matrix.csv` **only** when the gates below
>   pass. Phase R may write `implemented` at most.
>
> Reopen this contract when Phase R reaches Gate R5 and reference PDFs exist.

## 1. Scope

This contract defines the initial acceptance thresholds for comparing a Fisca
PDF Maker result with an independently produced reference PDF.

These thresholds are release gates, not claims about the current implementation.
The testkit and reporting mechanism belong to Phase F.

## 2. Fixed comparison environment

Unless a fixture overrides a value explicitly:

- rasterization resolution: 144 DPI;
- color space: sRGB;
- background: opaque white;
- page comparison: corresponding page numbers only;
- comparison crop: full PDF media box;
- timestamp and PDF object identifiers: ignored for visual comparison;
- reference and actual PDF are rasterized by the same pinned testkit rasterizer;
- no viewer screenshot may be used in place of deterministic rasterization.

The rasterizer implementation and version must be pinned in STEP-09.

## 3. Structural gates

All of the following must pass:

- identical page count;
- identical page order;
- page width and height difference no greater than 0.01 point;
- every expected page can be opened and rasterized;
- no unexpected blank page;
- no partial PDF is accepted after an error;
- required document metadata defined by the fixture profile is present.

A structural failure fails the fixture regardless of image similarity.

## 4. Content gates

All required content must be present exactly once unless the fixture explicitly
expects repetition.

Checks include:

- normalized extracted text sequence;
- Unicode code points after the fixture's declared normalization policy;
- numbers, dates and displayed formula values;
- image and drawing count where the source feature requires them;
- sheet, slide and section ordering;
- hyperlinks and targets when covered by the fixture;
- absence of tofu or replacement characters.

Whitespace normalization may ignore line-ending encoding differences, but must
not hide missing words, duplicated text or incorrect word order.

## 5. Geometry gates

For anchors identified by the fixture:

- position error must not exceed 0.5 point on either axis;
- width or height error must not exceed 0.5 point;
- baseline error must not exceed 0.5 point;
- accumulated transform error must not be hidden by comparing only the final page average.

Each fixture README must identify its important anchors before implementation
output is reviewed.

## 6. Image gates

Initial thresholds per page are:

- SSIM must be at least 0.995;
- mismatched pixel area must not exceed 0.5 percent after the defined tolerance;
- antialias tolerance is at most 8 levels per 8-bit color channel;
- isolated connected mismatch regions covering required small text or objects
  fail even when the total mismatch percentage remains below threshold;
- a missing object, duplicated object or incorrect page break always fails.

Both a diff image and a 50-percent overlay must be retained in the report for
every failing page.

The thresholds may be recalibrated in STEP-02 only with independent reference
evidence. They must not be relaxed merely to make implementation output pass.

## 7. Font and text gates

A fixture fails when:

- a required glyph is missing;
- Vietnamese combining marks attach incorrectly;
- NFC and NFD inputs produce semantically different text unexpectedly;
- grapheme clusters are split incorrectly;
- bidirectional runs appear in the wrong visual order;
- fallback uses an unapproved font;
- searchable text or ToUnicode mapping is incorrect;
- layout measurement and PDF glyph placement use different glyph data.

Font identity and font-file hash must be present in the report when text is
rendered.

## 8. Spreadsheet gates

In addition to common gates:

- formula display follows the selected policy;
- leading zeroes and text fields are preserved;
- merged cells do not duplicate content;
- hidden rows, columns and sheets follow the profile;
- print areas, repeat titles, breaks and page order match;
- unused sparse ranges do not generate unbounded blank pages;
- conditional formatting and chart data are checked when their feature IDs are covered.

## 9. Presentation gates

In addition to common gates:

- each selected slide maps to one PDF page;
- page aspect ratio matches the slide size;
- shape z-order and nested transforms match;
- text remains searchable;
- image crop, rotation and clipping match;
- hidden-slide behavior follows the profile.

Animation timing and media playback are not visual PDF gates.

## 10. Result classification

A fixture result is one of:

- `PASS`: every required gate passes.
- `FAIL`: at least one required gate fails.
- `BLOCKED`: required input, reference, profile, font or environment is unavailable.
- `INVALID_REFERENCE`: the reference or its reproduction record is defective.

Warnings cannot convert `FAIL` or `BLOCKED` to `PASS`.

## 11. Required report data

Every comparison report must include:

- fixture ID and covered feature IDs;
- input, reference and actual SHA-256 hashes;
- renderer and testkit versions;
- operating system, JDK, locale and timezone;
- font identities and hashes;
- page count and dimensions;
- extracted-content result;
- anchor measurements;
- SSIM and mismatch area for every page;
- paths to diff and overlay artifacts;
- diagnostics emitted during processing;
- final classification and reviewer.

A feature may move from `implemented` to `verified` only when all associated
required fixtures pass and the independent review is recorded.