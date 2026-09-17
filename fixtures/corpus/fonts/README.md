# Pinned corpus fonts

Status: pinned
Owning step: STEP-02.e
Resolves: decision 4 in `docs/contracts/product-requirements-v1.md` section 10
Related: COMMON-004, `docs/contracts/visual-acceptance-v1.md` section 7

## Why these files exist

Every render profile in `fixtures/corpus/profiles/` declares Noto Sans. Before
this step no Noto Sans existed anywhere: the authoring machine had 262 installed
font families and none of them was a Noto face, nor any other libre family.

Office still recorded the requested font name in the fixture inputs, so the
inputs were correct, but any reference exported in that state would have used a
substituted font and would have been invalid under `REFERENCE_PROCEDURE.md`.

These are the exact bytes every fixture, reference export and future
implementation run must use.

## Files

| File | Bytes | SHA-256 |
|---|---|---|
| `NotoSans-Regular.ttf` | 621572 | `478c558ea716033cd60c03438f628dfa75694dcf6b5f6d505a2f05fd2b4f3823` |
| `NotoSans-Bold.ttf` | 631484 | `1df075a380fc7cb898acf64c1f7b3b4dd780de3caa860178bf929de35817a913` |
| `NotoSans-Italic.ttf` | 639124 | `467e3f89eeca4108bb8710a2b9e0cf2281ac56d5b0609211a83776d0505eecb5` |
| `NotoSans-BoldItalic.ttf` | 646092 | `1b602a9d6353be42c91df097a4857b69fa2696f26703d7a33b54a15d87c2622c` |
| `OFL.txt` | 4396 | `cee9892f9f0cc8fe882c9e9537ee6a89621d86ee7ceaf70b02e2b2b1c25c061a` |

Verify from the repository root:

```powershell
Set-Location 'D:\Workplace\pdf-maker'
Get-ChildItem 'fixtures\corpus\fonts' | Sort-Object Name | ForEach-Object {
  '{0}  {1}' -f (Get-FileHash -Algorithm SHA256 -LiteralPath $_.FullName).Hash.ToLower(), $_.Name
}
```

## Provenance

| Item | Value |
|---|---|
| Family | Noto Sans |
| Version | 2.015 |
| Unique ID | `2.015;GOOG;NotoSans-<face>` |
| Hinting | ttfautohint v1.8.4.7-5d5b, hinted build |
| Vendor string | Monotype Imaging Inc. |
| Outline format | TrueType, sfnt signature `00 01 00 00` |
| Font files source | `notofonts/notofonts.github.io`, commit `53486abe78fc4d44acde82d4b2d6e902f298e016`, path `fonts/NotoSans/hinted/ttf/` |
| Licence source | `google/fonts`, commit `1ac2012c34919f5fa2675aacf723fa98edb30b5f`, path `ofl/notosans/OFL.txt` |
| Retrieved | 16/09/2026 |

Both sources are pinned to a commit, not to a branch, so the exact bytes can be
retrieved again later. The static instances were chosen over the variable font
because a variable font makes the rendered outline depend on the instancing
logic of whatever consumes it, which is the opposite of what a reference corpus
needs.

## Licence

SIL Open Font License 1.1, full text in `OFL.txt`.

The OFL permits bundling, embedding and redistribution, including inside this
repository and inside generated PDFs. The reserved font name is `Noto`, so a
modified derivative may not keep that name. These files are unmodified.

The `fsType` embedding bits report `Installable`, so there is no technical
restriction on embedding these faces in PDF output either.

`OFL.txt` must travel with the font files. Do not delete it. STEP-65 covers the
SBOM and licence inventory for release.

## Verified coverage

Checked against every distinct character used across all six fixture inputs.

| Check | Result |
|---|---|
| Distinct characters, NFC | 97 |
| Missing in Regular, Bold, Italic, Bold Italic | 0, 0, 0, 0 |
| Distinct characters after NFD decomposition | 63 |
| Missing in Regular, NFD | 0 |
| Glyph count | 3884 upright, 3895 italic |
| cmap entries | 2965 upright, 2962 italic |

Full Vietnamese coverage in both precomposed and decomposed form matters
directly for `visual-acceptance-v1` section 7, which fails a fixture when NFC and
NFD inputs produce unexpectedly different text or when combining marks attach
incorrectly.

Coverage was measured with `System.Windows.Media.GlyphTypeface`, reading
`CharacterToGlyphMap` directly. A visual check in an application is not a
substitute, because an application silently falls back to another font.

## Installing them for reference exports

Pinning the bytes is not enough. Microsoft Word, Excel and PowerPoint resolve
fonts from the operating system, so **these exact files must be installed on the
machine that produces a reference PDF**. Without that, Office substitutes a
different face, the export does not match the profile, and the result is
`INVALID_REFERENCE` under `visual-acceptance-v1` section 10.

Install all four faces, then confirm inside Word that `Noto Sans` appears in the
font list and that opening a fixture produces no font substitution notice.

After installing, verify the installed bytes still match the table above. A font
installer may rewrite or rename the file.

## Rules

- Do not replace these files with a different version. A new version is a new
  pin, and it invalidates every reference PDF produced with the old bytes.
- Do not add a face here that no profile declares.
- Do not rely on a font installed on a developer machine. Everything that reads
  a font in this project reads it from this directory by path and hash.
- Do not subset or re-hint these files in place.
