# DOCX-TPL-* — anonymized workflow templates

Real signing templates with `{{placeholder}}` variables, anonymized so their
structure can be committed. They lock what workflow-module depends on:
placeholders on the same page and position as Word (`PlaceholderGeometryE2eTest`).

| Fixture | Shape of the original | Pages |
|---|---|---|
| DOCX-TPL-001 | Registration form, one page, logo, bordered tables | 1 |
| DOCX-TPL-002 | Registration form with an individual annex | 2 |
| DOCX-TPL-003 | Letter of authorization, scanned-stamp image | 2 |
| DOCX-TPL-004 | Certificate information confirmation, header watermark | 1 |
| DOCX-TPL-005 | Service contract, numbered articles, signature table, REF bookmarks | 13 |

## How they were made (17/09/2026)

1. `tools/OoxmlAnonymizer` on the original: every letter/digit replaced by a
   random one of the same kind, placeholders kept, images replaced by flat
   images of the same pixel size, author/title properties and external link
   targets scrambled. Checked afterwards: no word of 3+ letters from the
   original text survives apart from generated numbering ("III").
2. `tools/export-office-reference.ps1 -FixtureLayout` exported `reference.pdf`
   with Microsoft Word (Microsoft 365) from the **anonymized** `input.docx`.

The originals are the user's documents and are not in the repository.

## Regenerating a reference

```powershell
Set-Location 'D:\Workplace\pdf-maker'
.\tools\export-office-reference.ps1 -Path fixtures\corpus\docx\DOCX-TPL-005 -FixtureLayout
```

## XLSX-TPL-001

`fixtures/corpus/xlsx/XLSX-TPL-001`: a one-page price quote (landscape,
`fitToPage`, logo, merged cells). The original has no placeholders, so after
anonymizing, three shared strings were given workflow placeholders: the
addressee (`{{ten_khach_hang}}`), the date (`{{ngay}}/{{thang}}/{{nam}}`) and the
signer label (`{{nguoi_dai_dien_phap_luat}}`). Numbers in cells, including cached
formula results, are scrambled too. `reference.pdf` was exported by Excel.
