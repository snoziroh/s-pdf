# HTML-BASE-001

Status: BLOCKED_REFERENCE  
Phase R use: DEFERRED_AFTER_R5 (HTML is not an OOXML priority format)  
Format: HTML  
Encoding: UTF-8 without BOM  
Sensitivity: synthetic  
Redistribution: permitted for project and test distribution


> **Phase R note.** `BLOCKED_REFERENCE` above refers to the *reference PDF*,
> which is deferred to Phase F. It does not block development. See
> `docs/DEVELOPMENT_PLAN.md` section 4 and `docs/README.md`.

## Purpose

This fixture establishes the first HTML corpus baseline for:

- COMMON-004
- COMMON-005
- HTML-001
- HTML-002

It covers deterministic document text order, Vietnamese Unicode, HTML entity
decoding, paragraphs and an explicit line break.

## Render profile

Use:

`fixtures/corpus/profiles/html-base-v1.json`

The CSS `@page` declaration and the profile must agree. A disagreement invalidates
the reference instead of allowing either source to override the other silently.

## Resource rules

- Networking must be disabled.
- No JavaScript is required.
- No external image, stylesheet or web font is permitted.
- The required Noto Sans font is pinned in `fixtures/corpus/fonts/`. Those exact
  files must be installed on the machine that prints the reference, or the
  browser substitutes a different face.
- Browser fallback to a machine font invalidates the reference.

## Reference preparation

Blocked. The fonts are pinned in STEP-02.e, but the browser is still undecided
(decision 2 in `docs/contracts/product-requirements-v1.md` section 10) and the
pinned fonts are not installed on this machine.

When unblocked, generate `reference.pdf` using the browser and full version
selected for the project reference environment.

Record in this file before changing the manifest to `READY`:

- browser name and full version;
- operating system version;
- confirmation that the installed Noto Sans faces match the SHA-256 values
  in `fixtures/corpus/fonts/README.md`;
- input HTML SHA-256;
- reference PDF SHA-256;
- confirmation that print headers and footers were disabled;
- confirmation that networking was disabled;
- independent reviewer identity or review record.

The implementation under test must not generate the reference PDF.