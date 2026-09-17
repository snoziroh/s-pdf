# Product Requirements Contract v1

Status: Proposed, frozen  
Contract version: product-requirements-v1  
Owning step: STEP-01 (SKIPPED — contract is frozen, not extended)  
Runtime target: Java 21, Maven, JVM-only  
Output target: PDF

> **Phase R — Runnable first.** This contract still defines what version 1.0
> must eventually deliver. It is **not** the gate for day-to-day progress.
> The current phase implements **DOCX → XLSX → PPTX** end to end and is gated by
> Gate R in `docs/DEVELOPMENT_PLAN.md` section 4.1.
>
> What Phase R changes about this document:
>
> - Section 1 is unchanged: six input formats remain required for 1.0. HTML, XLS
>   and CSV are **deferred in ordering only**, never removed.
> - Section 2 is unchanged and binding: Gate R may raise a feature to
>   `implemented` at most. Only Gate F evidence may write `verified`.
> - Section 6 (independent reference policy) is **deferred to Phase F**. No STEP
>   in Phase R waits on a reference PDF.
> - Section 10 decisions 1, 2, 3, 7, 9 and 10 are **deferred**. They do not block
>   any Phase R STEP. Decisions 4 (fallback order), 5, 6 and 8 are answered by
>   the implementation STEPs that meet them.
>
> This contract is frozen: it is not extended during Phase R. Reopen it only when
> Phase R reaches Gate R5 or when a Phase R STEP proves one of its clauses wrong.

## 1. Required input formats

Version 1.0 must expose the following input formats through the public Java API:

- HTML
- DOCX
- XLSX
- XLS
- CSV
- PPTX

XML, XHTML and XSL-FO values currently present in `DocumentFormat` are not
implicitly supported. Their final API treatment belongs to STEP-07. Until then,
they must not be advertised as production capabilities.

## 2. Capability claims

A file extension is not a capability claim. Support is tracked by feature ID in
`docs/compatibility-matrix.csv`.

The allowed support states are:

- `planned`: designed or scheduled but not implemented end-to-end.
- `implemented`: implementation exists but has not passed the required independent reference gates.
- `verified`: implementation passed the specified structural, semantic and visual gates.
- `unsupported`: deliberately rejected with an explicit diagnostic.

Only `verified` features may be advertised as compatible.

Parser success, unit-test success or successful PDF creation alone does not
change a feature to `verified`.

## 3. Strict and lenient behavior

### 3.1 Strict mode

Strict mode must fail the render before returning a successful PDF when:

- a required source feature is unsupported;
- source content would be omitted, duplicated or materially changed;
- a required resource cannot be resolved;
- a formula value required for output is unavailable under the selected formula policy;
- an input exceeds a configured security or resource limit;
- format detection is ambiguous;
- the importer cannot determine a safe semantic representation.

The failure must identify a stable diagnostic code, severity, source location
when available, feature ID and processing stage.

### 3.2 Lenient mode

Lenient mode may continue only when it can produce an explicit, deterministic
fallback. It must emit a diagnostic containing the same information required by
strict mode.

Lenient mode must not silently:

- remove text, cells, images, shapes or pages;
- replace missing values with an empty value;
- execute active content;
- fetch an external resource;
- substitute a font without reporting it;
- treat an unknown Office object as successfully rendered.

When no safe fallback exists, lenient mode must fail as well.

### 3.3 Existing API

The current `failOnWarnings` option is retained as baseline behavior only. It
does not yet constitute the complete strict/lenient contract. STEP-07 will map
the final policy into public API types while preserving compatibility
deliberately.

## 4. Preliminary CSV policy

CSV has no canonical print layout. Rendering therefore requires a deterministic
render profile.

The preliminary profile is:

- UTF-8 is the default charset.
- A UTF-8 BOM may be detected and removed.
- Other charsets must be supplied explicitly.
- Delimiter, quote and escape behavior must be explicit or selected from a named profile.
- Header presence must be explicit; it must not be guessed from cell contents.
- Fields are imported as text by default to preserve leading zeroes and exact source data.
- Type conversion is allowed only when requested by an explicit column schema.
- CSV text beginning with `=`, `+`, `-` or `@` is data and must never be executed as a formula.
- Embedded newlines and escaped quotes must be preserved.
- Page size, margins, orientation, column widths, wrapping and locale belong to the render profile.
- Ambiguous AUTO format detection must request an explicit format instead of assuming CSV.

STEP-39 will finalize this policy in the API and importer contracts.

## 5. Preliminary spreadsheet formula policy

The default formula policy is `USE_CACHED_VALUE`.

- Formula source and cached result must both be retained in the semantic model when available.
- The renderer must never claim to implement complete Excel-compatible evaluation.
- A valid cached value may be rendered deterministically.
- A missing cached value fails strict mode.
- In lenient mode, a missing cached value is represented visibly as the formula text and emits a diagnostic; it is never rendered as an unexplained blank.
- A stale cached value emits a diagnostic when staleness can be detected.
- External workbook references and unsupported functions must be diagnosed.
- Formula-like CSV text is never evaluated.
- A future `EVALUATE_SUPPORTED_SUBSET` option may be added only with an explicit supported-function inventory and compatibility tests.

STEP-40 will finalize evaluation, cached-value and display-format behavior.

## 6. Reference and verification policy

**Deferred to Phase F.** Nothing in this section gates a Phase R STEP. The
corpus inputs under `fixtures/corpus/` are used in Phase R as smoke inputs with
in-code assertions (expected text, page count, object count); no reference PDF
is produced or awaited. The rules below take effect again when a feature is
proposed for `verified`.

Independent references are required:

- HTML: PDF printed by a pinned browser version with fixed print settings, viewport, DPI, fonts and resources.
- DOCX, XLSX, XLS and PPTX: PDF exported by a pinned Microsoft Office desktop build with fixed fonts, locale and print settings.
- CSV: PDF defined by the versioned Fisca CSV render profile.
- Golden references must not be generated by the implementation under test.
- Every fixture must record its source, redistribution permission, input hash, configuration, reference hash and covered feature IDs.
- Sensitive production documents must be sanitized before entering the corpus.
- A holdout corpus must remain separate from fixtures used during implementation.

Exact reference versions and initial fixtures are selected in STEP-02.

## 7. PDF output invariants

For verified features:

- required content is neither lost nor duplicated;
- page count, page order and page dimensions match the accepted reference;
- text remains searchable and has a valid Unicode mapping;
- fonts and fallback behavior are deterministic and reported;
- pages are not rasterized wholesale to hide layout or text defects;
- the output can be reopened by at least two independent PDF viewers;
- layout and PDF drawing use the same shaped glyph data;
- a failed operation does not return a partial PDF as a successful result.

## 8. Security and runtime boundaries

Production rendering must remain inside the JVM and must not require:

- Chromium or another browser;
- LibreOffice;
- Microsoft Office automation;
- a sidecar conversion service;
- a separately installed native rendering engine.

Input processing must apply bounded byte, ZIP, XML, image, recursion, URI and
temporary-file policies. External network resources are denied unless a future
explicit resource policy permits a specific resolver.

Macros, scripts and active content are never executed.

## 9. Preliminary requirement levels

The matrix uses these levels:

- `REQUIRED`: must be verified before version 1.0.
- `CANDIDATE`: not silently excluded; product decision and evidence are required before release planning is closed.
- `OUT_OF_SCOPE`: explicitly excluded from static PDF 1.0, but still detected and diagnosed when encountered.

Changing a requirement level requires a recorded product decision. An
implementation limitation alone is not sufficient reason to downgrade it.

## 10. Decisions still requiring confirmation

The following decisions remain explicit rather than being silently assumed:

1. Exact Microsoft Office edition, version and build used for reference exports.
   **Resolved 16/09/2026 in STEP-02.e**, see section 10.1.
2. Exact browser and version used for HTML references.
3. Required operating systems and JDK vendors for release qualification.
4. Redistributable production fonts and fallback order. **Font files resolved
   16/09/2026 in STEP-02.e**, see section 10.2. Fallback order is still open.
5. Whether HTML JavaScript execution is required or remains out of scope.
6. Which advanced features currently marked `CANDIDATE` must become `REQUIRED`.
7. Default paper size, locale and timezone for each render profile.
8. Whether encrypted Office inputs must be supported with caller-provided passwords or rejected explicitly.
9. Whether PDF/A, PDF/UA, digital signatures or tagged accessibility output are version 1.0 requirements.
10. Target Maven repository and organization release policy.

These decisions do not authorize narrowing the six required input formats.
They must be resolved in the owning STEP or by an accepted requirement change

### 10.1 Pinned Office reference build

| Item | Value |
|---|---|
| Product | Microsoft Office LTSC Professional Plus 2021 |
| Release IDs | `ProPlus2021Retail`, `ProPlus2021Volume` |
| Version | 16.0.14334.20848 |
| Platform | x64 |
| Client culture | en-us |
| Update channel | perpetual, `5030841d-c919-4594-8d2d-84ae4f96e58e` |
| Applications | Word, Excel and PowerPoint, all reporting the same file version |

This build produces every DOCX, XLSX, XLS and PPTX reference PDF.

A perpetual channel was chosen deliberately: it does not receive the feature
updates that a Current Channel installation receives, so layout drift between
reference exports is far less likely.

The build is pinned exactly, not at family level. If the installed build changes,
every Office reference PDF produced with the previous build must be re-exported
and re-reviewed, and the new build recorded here. A reference whose recorded
build does not match the build that produced it is `INVALID_REFERENCE` under
`visual-acceptance-v1` section 10.

Recording this build does not make any fixture `READY`. No Office reference PDF
has been produced yet.

### 10.2 Pinned corpus fonts

| Item | Value |
|---|---|
| Family | Noto Sans |
| Version | 2.015, hinted with ttfautohint v1.8.4.7-5d5b |
| Faces | Regular, Bold, Italic, Bold Italic |
| Licence | SIL Open Font License 1.1 |
| Location | `fixtures/corpus/fonts/` |
| Provenance and hashes | `fixtures/corpus/fonts/README.md` |

Noto Sans was selected because the OFL permits bundling, embedding and
redistribution, which Windows-supplied faces such as Calibri, Arial and Segoe UI
do not, and because it covers the corpus completely: zero missing glyphs across
all six fixtures in both NFC and NFD form.

Every render profile now records the path and SHA-256 of the faces it uses. No
profile contains `NOT_AVAILABLE` any more.

Two things remain open and must not be treated as settled:

- **Fallback order is undecided.** Noto Sans covers the current corpus, so no
  fallback is exercised yet. COMMON-004 requires fallback to be deterministic
  and reported, and that policy belongs to STEP-12 and STEP-13.
- **Installation on the reference machine is a separate step.** Office resolves
  fonts from the operating system, not from this repository. The pinned files
  must be installed before any Office or browser reference is exported, or the
  export silently uses a substituted face.
before the release gate.