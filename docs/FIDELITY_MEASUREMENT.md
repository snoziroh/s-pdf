# Đo độ giống bản Office

Mục đích: biết placeholder trong PDF của mình có cùng trang, cùng vị trí với PDF do Word/Excel xuất không — đó là thứ workflow-module dùng để đặt chữ ký.

## Thành phần

| Thành phần | Vị trí | Vai trò |
|---|---|---|
| `PlaceholderBoxes` | `fisca-pdf-maker-core/src/test/java/.../core/` | chép đúng cách `PdfPreviewAnalyzer` của workflow đọc placeholder: `PDFTextStripper` sort theo vị trí, regex `\{\{([A-Za-z_][A-Za-z0-9_.]{0,127})}}`, hộp = hợp các glyph (`getYDirAdj - getHeightDir` .. `getYDirAdj`), đánh số lần xuất hiện theo code |
| `OfficeReferenceComparison` | cùng chỗ | so số trang, trang/lề trái/baseline của từng placeholder, lệch đỉnh hộp (median), % dòng Office xuất hiện nguyên văn |
| `PlaceholderGeometryE2eTest` | cùng chỗ | chạy trên `fixtures/corpus/{docx,xlsx}/*-TPL-*`, sai số 2pt, danh sách `KNOWN_OFFSETS` |
| `OfficeReferenceReportTest` | cùng chỗ | báo cáo trên thư mục file riêng, không assert fidelity |
| `OoxmlAnonymizer` | `.../core/tools/` | ẩn danh DOCX/XLSX/PPTX để đưa vào repo |
| `export-office-reference.ps1` | `tools/` | xuất PDF bằng Word/Excel qua COM (chỉ Windows + Office) |

## Vì sao đo baseline chứ không đo đỉnh hộp

Baseline phản ánh bố cục. Đỉnh hộp còn phụ thuộc chiều cao glyph mà PDFBox suy ra từ font descriptor đã nhúng, nên cùng một vị trí chữ vẫn cho đỉnh hộp khác nhau giữa PDF Word và PDF của mình. Báo cáo vẫn in "Box top offset" để theo dõi riêng. Chi tiết: [ENGINEERING_NOTES.md](ENGINEERING_NOTES.md#hộp-placeholder).

## Quy trình A — đo nhanh trên file riêng (không commit gì)

```powershell
Set-Location <repo>
# 1. PDF Office cho từng file (tạo <tên file>.reference.pdf)
.\tools\export-office-reference.ps1 -Path D:\Workplace\TestFiles -OutputDirectory $env:TEMP\office-refs

# 2. Báo cáo (font đóng gói như server; thêm -Dfisca.pdfmaker.referenceFonts=system để dùng font máy)
.\mvnw.cmd test -pl fisca-pdf-maker-core -am -Dtest=OfficeReferenceReportTest `
  "-Dsurefire.failIfNoSpecifiedTests=false" `
  "-Dfisca.pdfmaker.referenceDir=D:\Workplace\TestFiles" `
  "-Dfisca.pdfmaker.referencePdfDir=$env:TEMP\office-refs"
```

Kết quả: `fisca-pdf-maker-core/target/office-reference-report.md` và PDF của mình ở `fisca-pdf-maker-core/target/office-reference/`.

Lưu ý: các `*.pdf` có sẵn trong `TestFiles` trên máy gốc là output của pdf-maker, **không phải** PDF Word.

## Quy trình B — đưa một template thật vào bộ fixture

1. Ẩn danh:

```powershell
.\mvnw.cmd test-compile -pl fisca-pdf-maker-core -am
java -cp fisca-pdf-maker-core/target/test-classes vn.fisca.pdfmaker.core.tools.OoxmlAnonymizer `
  D:\Workplace\TestFiles\hop-dong.docx fixtures\corpus\docx\DOCX-TPL-006\input.docx
```

2. Kiểm tra không còn nội dung thật: mở `input.docx`, xem text, header/footer, ảnh, thuộc tính tài liệu. Có thể so tập từ ≥ 3 ký tự giữa PDF gốc và PDF ẩn danh (chỉ nên trùng chữ số La Mã do Word tự sinh).
3. XLSX không có placeholder: sau khi ẩn danh, mở bằng Excel và gõ placeholder vào vài ô (hoặc sửa `xl/sharedStrings.xml`), lưu lại. `XLSX-TPL-001` được làm như vậy (người nhận, ngày, người đại diện).
4. Xuất reference từ **bản đã ẩn danh**:

```powershell
.\tools\export-office-reference.ps1 -Path fixtures\corpus\docx\DOCX-TPL-006 -FixtureLayout
```

5. Chạy `PlaceholderGeometryE2eTest`. Placeholder lệch > 2pt sẽ làm test đỏ: sửa layout, hoặc — nếu chưa sửa ngay — thêm vào `KNOWN_OFFSETS` kèm chú thích nguyên nhân.
6. Ghi nguồn gốc vào `fixtures/corpus/docx/TEMPLATES.md`.

## Công cụ ẩn danh làm gì

- Mỗi chữ/số → ký tự ngẫu nhiên cùng loại (ASCII, chữ tiếng Việt có dấu, hoa/thường, số); khoảng trắng và dấu câu giữ nguyên nên độ dài dòng tương đương.
- Placeholder giữ nguyên kể cả khi Word tách qua nhiều run (ghép text cả part rồi mới đánh dấu).
- Giữ tên bookmark (field REF trỏ tới), mã `%1` của `w:lvlText`, mã `&P`/`&"Font"` của header/footer Excel.
- Số trong ô XLSX (hằng và giá trị cache của công thức) bị xáo, giữ số chữ số; công thức, boolean, chỉ số shared string giữ nguyên.
- Ảnh raster → ảnh trơn màu xám cùng kích thước pixel, ghi `STORED` (không nén; xem bẫy zip bomb trong ENGINEERING_NOTES).
- Link ngoài → `https://example.invalid/`; `dc:title/creator/...`, `cp:lastModifiedBy`, `Company`, alt text, tác giả comment bị xáo.
- **Không** đụng `customXml/` và ngày/boolean/số đếm trong `docProps/` — Word báo file hỏng nếu các phần này sai.
- Tất định với cùng input.

## Script xuất reference

- Mở bản copy trong `%TEMP%`, mỗi file một `Start-Job` có timeout (COM đôi khi treo).
- Tự thử lại khi Office trả `RPC_E_SERVERCALL_RETRYLATER` (Excel đang khởi động).
- Nếu còn tiến trình `EXCEL`/`WINWORD` không cửa sổ do script để lại sau timeout: `Get-Process EXCEL | Where-Object { $_.MainWindowTitle -eq '' } | Stop-Process` (chỉ khi chắc chắn không phải Office người dùng đang mở).
