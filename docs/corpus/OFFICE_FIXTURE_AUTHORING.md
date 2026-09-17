# Office Binary Fixture Authoring

Status: **SKIPPED in Phase R** (kept for Phase F)  
Owning step: STEP-02.c (SKIPPED)  
Depends on: STEP-02.b Done  
Related: `REFERENCE_PROCEDURE.md`, `docs/contracts/visual-acceptance-v1.md`

> **No new corpus fixtures are authored in Phase R.** The four Office baseline
> inputs (`DOCX-BASE-001`, `XLSX-BASE-001`, `XLS-BASE-001`, `PPTX-BASE-001`)
> already exist and are enough to drive the runnable pipeline.
>
> If a Phase R STEP needs a harder input, the fastest path is for the user to
> drop a real DOCX/XLSX/PPTX into `fixtures/corpus/<format>/<id>/input.<ext>`
> and say so in the reply. No reference PDF, no hash record and no manifest row
> are required to use it as a smoke input — only to use it as fidelity evidence,
> which is Phase F.
>
> This document stays in the repository unchanged so Phase F can resume it.

## 1. Purpose

DOCX, XLSX, XLS and PPTX inputs are binary. Their bytes cannot be delivered as
text in a handoff packet. This document defines how the fixture author produces
those bytes locally so the result is reproducible and auditable.

This document does not make any fixture `READY`. It only defines the authoring
half of the procedure. The reference half remains blocked until the pinned
Microsoft Office build, the pinned font files and the independently exported
reference PDFs exist.

## 2. What is still blocked

The four Office baseline inputs now exist, so all four entries sit at
`BLOCKED_REFERENCE`.

Resolved in STEP-02.e on 16/09/2026:

- The reference build is pinned: Microsoft Office LTSC Professional Plus 2021,
  16.0.14334.20848, x64, en-us, perpetual channel. See
  `docs/contracts/product-requirements-v1.md` section 10.1.
- The font files are pinned: Noto Sans 2.015 hinted, four faces plus the OFL
  licence, in `fixtures/corpus/fonts/`. No profile contains `NOT_AVAILABLE` any
  more. See `fixtures/corpus/fonts/README.md`.

Still open, recorded here so no later step can quietly skip them:

1. **The pinned fonts are not installed on this machine.** Office resolves fonts
   from the operating system, so an export made now would silently substitute a
   different face. Install all four faces before producing any reference.
2. No independently exported reference PDF exists for any Office fixture.

Authoring the input alone moves a fixture from `BLOCKED_INPUT_AND_REFERENCE` to
`BLOCKED_REFERENCE`. It never produces `READY` and never produces `VERIFIED`.
Pinning a build and a font does not change that either.

## 3. Before authoring anything

### 3.1 Prevent personal information from entering the corpus

Microsoft Office stamps the signed-in user name into document properties as
`Author` and `Last modified by`. That is personal information and must not enter
the corpus.

In Word, Excel and PowerPoint, before creating any fixture:

1. Open `File` then `Options` then `General`.
2. Set `User name` to `Fisca corpus`.
3. Set `Initials` to `FC`.
4. Select `Always use these values regardless of sign in to Office`.

Step 4 is not optional. Setting only the user name is **not** enough. Measured on
Office 16.0.14334: with that checkbox clear, Office overrides `cp:lastModifiedBy`
with the signed-in account display name on every save, and Word and PowerPoint
also override `dc:creator`. Excel honoured `Application.UserName` for
`dc:creator` but still overrode `cp:lastModifiedBy`. The checkbox corresponds to
`PreferUserName` under
`HKCU\Software\Microsoft\Office\16.0\Common\General`.

Do not enable `Remove personal information from file properties on save`,
because the spreadsheet fixture deliberately records workbook metadata for
feature `XLSX-001`.

After saving, verify the recorded author. The command is in section 7.

### Current project decision

The four Office baseline fixtures in this corpus were authored **without** step 4
and therefore carry the project owner's real name in their metadata. The owner
reviewed this on 16/09/2026 and chose to keep it rather than reconfigure Office
or post-process the saved bytes.

This is a recorded, deliberate deviation from `REFERENCE_PROCEDURE.md`
section 4.1, noted in each fixture README and flagged in the manifest
`sensitivity` column as `author-metadata-retained`. It must be re-evaluated
before this repository is shared, published or handed to anyone outside the
project. Any fixture added later should follow step 4.

### 3.2 Disable automatic content changes

1. Turn off AutoCorrect behavior that would rewrite the authored text:
   `File` then `Options` then `Proofing` then `AutoCorrect Options`, and clear
   `Replace text as you type` on the `AutoFormat As You Type` tab.
2. Do not accept any automatic hyperlink conversion.
3. Do not insert linked images, linked workbooks or linked media.
4. Work offline. No fixture requires a network resource.

### 3.3 Font expectation

Each fixture profile declares `Noto Sans`, pinned in `fixtures/corpus/fonts/`.

If Noto Sans is not installed, Office still records the requested font name
inside the saved file, so the input bytes remain correct. Only the display uses a
substituted font. This was measured: when the four baseline inputs were authored,
the machine had 262 installed font families and **zero** Noto faces, yet all four
inputs correctly request `Noto Sans`.

A substituted font is acceptable while authoring an input. It is never acceptable
when producing a reference PDF, because the reference is a picture of whatever
font was actually used. `REFERENCE_PROCEDURE.md` requires the absence of font
substitution warnings before an Office export becomes a reference.

Before exporting any reference, install the four pinned faces from
`fixtures/corpus/fonts/`, then confirm in the application's font list that
`Noto Sans` is present. Installing the font is not a repository change and has to
be repeated on every machine that produces references.

## 4. Save formats

The save format matters as much as the content. Use exactly these entries in the
`Save as type` list.

| Fixture | Required `Save as type` entry | Resulting container |
|---|---|---|
| DOCX-BASE-001 | `Word Document (*.docx)` | OPC ZIP package |
| XLSX-BASE-001 | `Excel Workbook (*.xlsx)` | OPC ZIP package |
| XLS-BASE-001 | `Excel 97-2003 Workbook (*.xls)` | OLE2 compound file |
| PPTX-BASE-001 | `PowerPoint Presentation (*.pptx)` | OPC ZIP package |

Rules:

- Do not select any `Strict Open XML` variant. The transitional variant is what
  `DOCX-001` and the importer spike target.
- Do not select a macro-enabled variant. No fixture contains macros.
- Do not produce `XLS-BASE-001` by renaming an `.xlsx` file. Feature `XLS-001`
  requires a genuine binary workbook, and a renamed ZIP would make the detector
  fixture meaningless.
- Do not encrypt or password-protect any fixture.
- Save the input before exporting any reference, as required by
  `REFERENCE_PROCEDURE.md` section 4.

## 5. Container verification

Run from the repository root. The first bytes identify the real container and
catch a wrong `Save as type` selection immediately.

```powershell
Set-Location 'D:\Workplace\pdf-maker'
$expected = @{
  'fixtures\corpus\docx\DOCX-BASE-001\input.docx' = '50-4B-03-04'
  'fixtures\corpus\xlsx\XLSX-BASE-001\input.xlsx' = '50-4B-03-04'
  'fixtures\corpus\pptx\PPTX-BASE-001\input.pptx' = '50-4B-03-04'
  'fixtures\corpus\xls\XLS-BASE-001\input.xls'    = 'D0-CF-11-E0-A1-B1-1A-E1'
}
foreach ($path in $expected.Keys) {
  if (-not (Test-Path -LiteralPath $path)) { 'MISSING  ' + $path; continue }
  $want  = $expected[$path]
  $count = ($want -split '-').Count
  $bytes = Get-Content -LiteralPath $path -Encoding Byte -TotalCount $count
  $got   = ($bytes | ForEach-Object { '{0:X2}' -f $_ }) -join '-'
  if ($got -eq $want) { 'OK       ' + $path } else { 'WRONG    ' + $path + '  got ' + $got }
}
```

`50-4B-03-04` is a ZIP local file header and confirms an OPC package.
`D0-CF-11-E0-A1-B1-1A-E1` is the OLE2 compound file signature and confirms a
genuine binary workbook.

An OLE2 signature alone does not prove the file is a workbook. That is exactly
the distinction feature `XLS-001` must enforce later in the importer, so the
signature check here is a necessary condition and not a sufficient one.

## 6. Hashing

Run only after the final input bytes exist and the file is closed in Office.

```powershell
Set-Location 'D:\Workplace\pdf-maker'
'fixtures\corpus\docx\DOCX-BASE-001\input.docx',
'fixtures\corpus\xlsx\XLSX-BASE-001\input.xlsx',
'fixtures\corpus\xls\XLS-BASE-001\input.xls',
'fixtures\corpus\pptx\PPTX-BASE-001\input.pptx' |
  ForEach-Object {
    if (Test-Path -LiteralPath $_) {
      '{0}  {1}' -f (Get-FileHash -Algorithm SHA256 -LiteralPath $_).Hash.ToLower(), $_
    } else {
      'MISSING  {0}' -f $_
    }
  }
```

Store the lowercase hexadecimal value in `fixture-manifest.csv`.

Office rewrites metadata on every save. Any re-save changes the hash, and a
changed input invalidates any previously produced reference, as stated in
`REFERENCE_PROCEDURE.md` section 4.

### Always open a fixture read-only when inspecting it

Measured on Office 16.0.14334: opening `input.xls` read-write and closing it with
`SaveChanges` set to false still rewrote the OLE2 container and changed the
SHA-256, **while leaving `LastWriteTime` untouched**. A timestamp check will not
catch this.

Opening the same file read-only left the bytes identical, and the Open XML
formats were unaffected either way.

Inspect a fixture with an explicit read-only open:

```powershell
$wb = $excel.Workbooks.Open($path, 0, $true)   # third argument is ReadOnly
$wb.Close($false)
```

If a hash ever disagrees with the manifest, re-verify the content before
assuming the file is corrupt. A silent OLE2 rewrite changes the bytes without
changing the visible content.

## 7. Recorded author verification

Confirms that section 3.1 worked and no personal name entered the corpus. The
OPC formats store properties in `docProps/core.xml`.

```powershell
Set-Location 'D:\Workplace\pdf-maker'
Add-Type -AssemblyName System.IO.Compression.FileSystem
'fixtures\corpus\docx\DOCX-BASE-001\input.docx',
'fixtures\corpus\xlsx\XLSX-BASE-001\input.xlsx',
'fixtures\corpus\pptx\PPTX-BASE-001\input.pptx' |
  ForEach-Object {
    if (-not (Test-Path -LiteralPath $_)) { 'MISSING  ' + $_; return }
    $full = (Resolve-Path -LiteralPath $_).Path
    $zip  = [System.IO.Compression.ZipFile]::OpenRead($full)
    try {
      $entry = $zip.GetEntry('docProps/core.xml')
      $reader = New-Object System.IO.StreamReader($entry.Open())
      try { $xml = [xml]$reader.ReadToEnd() } finally { $reader.Dispose() }
      '{0}  creator={1}  lastModifiedBy={2}' -f $_, $xml.coreProperties.creator, $xml.coreProperties.lastModifiedBy
    } finally { $zip.Dispose() }
  }
```

Both values must read `Fisca corpus`. Any other value means a real user name
leaked into the fixture and the file must be re-authored after fixing the Office
user name.

`XLS-BASE-001` is not an OPC package and is not covered by this command. Verify
its properties through `File` then `Info` inside Excel instead.

## 8. Forbidden shortcuts

- Never generate an Office input or a reference PDF with Fisca PDF Maker.
- Never use LibreOffice, Google Docs, an online converter or a print-to-PDF
  driver as the reference engine for an Office fixture. The profile names the
  Microsoft Office desktop export path, and a different engine produces a
  different layout.
- Never substitute a viewer screenshot for a reference PDF.
- Never mark a fixture `READY` because the input now exists. The reference and
  the independent review are separate requirements.
- Never edit an input to make implementation output match it.

## 9. Order of work

1. Apply section 3.
2. Author each input following its fixture README.
3. Run section 5 and section 7 verification.
4. Run section 6 hashing and report the four hashes.
5. Record the hashes in the manifest and move the four rows from
   `BLOCKED_INPUT_AND_REFERENCE` to `BLOCKED_REFERENCE`.
6. Reference export remains blocked until the decisions in section 2 are made.

Steps 1 to 5 are complete for the four baseline fixtures as of 16/09/2026, with
the section 3.1 deviation recorded above. Step 6 is open.

Regenerating any input produces different bytes, because Office rewrites
timestamps on every save. A regenerated input needs a new hash in the manifest
and invalidates any reference produced from the previous bytes.