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

## XLSX-TPL-002

`fixtures/corpus/xlsx/XLSX-TPL-002`: fixture **tổng hợp**, không có dữ liệu thật, nên sinh lại được từ mã nguồn — khác mọi `*-TPL-*` còn lại. Hai sheet:

- `quote`: rộng gấp đôi A4 nên Excel phải thu về vừa một trang ngang (74%); có ô canh trái, canh giữa, canh phải và canh phải **chữ nghiêng**; chiều cao hàng lẫn lộn.
- `plain`: 25 hàng ở 100%, đủ các chiều cao Excel làm tròn khác nhau (12; 15,6; 20; 25,5; 30; 34,05; 40) — sai quy tắc hàng là thấy dồn ở cuối trang.

Khoá bởi `PlaceholderGeometryE2eTest` (10 placeholder) và `XlsxPrintGeometryE2eTest` (cả lưới ô).

```powershell
.\mvnw.cmd test-compile -pl fisca-pdf-maker-core -am
java -cp fisca-pdf-maker-core/target/test-classes vn.fisca.pdfmaker.core.tools.XlsxPrintFixtureWorkbook `
  fixtures\corpus\xlsx\XLSX-TPL-002\input.xlsx
.\tools\export-office-reference.ps1 -Path fixtures\corpus\xlsx\XLSX-TPL-002 -FixtureLayout
```

## DOCX-JUSTIFY-001 — probe ngắt dòng canh đều

Fixture **tổng hợp**, không có dữ liệu thật, sinh lại được từ mã nguồn. 199 đoạn canh đều: mỗi đoạn kéo lề phải thêm một bước nhỏ so với đoạn trước, nên cả loạt đi qua đúng chỗ Word phải ngắt dòng. Bảy loạt phủ từ 3, 5, 8 ký tự và từ dài ngẫu nhiên, ở 10/12/14pt, với hai bề rộng dòng. Đầu mỗi đoạn là số hiệu của nó nên dòng ngắt sai lộ ra ngay ở nội dung dòng.

File khai `compatibilityMode` 15 và giãn dòng đơn cho từng đoạn — thiếu hai thứ đó Word dùng engine cũ (không nén dấu cách) và style Normal của chính nó. Xem [ENGINEERING_NOTES.md](../../../docs/ENGINEERING_NOTES.md#ngat-dong-justify).

Khoá bởi `DocxJustifiedLineBreakE2eTest` (cả 398 dòng và số trang).

```powershell
.\mvnw.cmd test-compile -pl fisca-pdf-maker-core -am
java -cp fisca-pdf-maker-core/target/test-classes vn.fisca.pdfmaker.core.tools.JustifiedBreakProbe `
  fixtures\corpus\docx\DOCX-JUSTIFY-001\input.docx
.\tools\export-office-reference.ps1 -Path fixtures\corpus\docx\DOCX-JUSTIFY-001 -FixtureLayout
```
