# Đo độ giống bản Office

Mục đích: biết placeholder trong PDF của mình có cùng trang, cùng vị trí với PDF do Word/Excel xuất không — đó là thứ workflow-module dùng để đặt chữ ký.

## Thành phần

| Thành phần | Vị trí | Vai trò |
|---|---|---|
| `PlaceholderBoxes` | `fisca-pdf-maker-core/src/test/java/.../core/` | chép đúng cách `PdfPreviewAnalyzer` của workflow đọc placeholder: `PDFTextStripper` sort theo vị trí, regex `\{\{([A-Za-z_][A-Za-z0-9_.]{0,127})}}`, hộp = hợp các glyph (`getYDirAdj - getHeightDir` .. `getYDirAdj`), đánh số lần xuất hiện theo code |
| `OfficeReferenceComparison` | cùng chỗ | so số trang, trang/lề trái/baseline của từng placeholder, lệch đỉnh hộp (median), % dòng Office xuất hiện nguyên văn |
| `PlaceholderGeometryE2eTest` | cùng chỗ | chạy trên `fixtures/corpus/{docx,xlsx}/*-TPL-*`, sai số 2pt, danh sách `KNOWN_OFFSETS` |
| `PdfGridLines` | cùng chỗ | đọc lưới ô của một PDF (toạ độ mọi nét dọc/ngang, gộp các nét cùng một viền); có `main` để xem nhanh |
| `XlsxPrintGeometryE2eTest` | cùng chỗ | so lưới ô của `XLSX-TPL-002` với PDF Excel — nói rõ *vì sao* placeholder lệch |
| `XlsxPrintFixtureWorkbook` | `.../core/tools/` | sinh lại `XLSX-TPL-002/input.xlsx` (fixture tổng hợp, không có dữ liệu thật) |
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

## <a id="probe"></a>Quy trình C — đo một quy tắc in của Excel

Dùng khi nghi ngờ Excel tính khác mình (bề rộng cột, chiều cao hàng, tỉ lệ `fitToPage`, phần đệm ô). Đừng đoán từ tài liệu Microsoft: tự sinh file có kích thước biết trước rồi đo PDF Excel xuất ra.

1. **Sinh probe**: một `main` nhỏ dùng POI, để trong thư mục nháp (chỉ commit khi thành fixture), mỗi sheet một biến thể — ví dụ mỗi sheet một bề rộng cột, hoặc 20 hàng cùng chiều cao để đo dồn. Viền `THIN` quanh mọi ô để có lưới mà đo.
2. **Xuất PDF**: `tools\export-office-reference.ps1 -Path <thư mục probe> -OutputDirectory <thư mục ra>`.
3. **Đo**: `java -cp "fisca-pdf-maker-core/target/test-classes;<classpath>" vn.fisca.pdfmaker.core.PdfGridLines <pdf>` in toạ độ từng nét. Hiệu hai nét liền nhau là bề rộng cột / chiều cao hàng **đã nhân tỉ lệ**.
4. **Suy quy tắc**: chia cho 0,12 để ra đơn vị thiết bị (lưới 600 DPI của Excel) — ra số nguyên là mô hình đúng hướng. Tìm hằng số dạng `trunc(x × m)` thì mỗi phép đo cho một khoảng của `m`, giao các khoảng lại; giao rỗng nghĩa là mô hình sai dạng chứ không phải đo sai.
5. **Bẫy**: nét viền ngoài cùng lệch ~0,5pt so với nét trong (Excel vẽ viền thành hình chữ nhật tô, mình vẽ nét) — đừng lấy hàng/cột đầu tiên làm chuẩn. Hàng không có `customHeight` bị Excel tính lại theo font máy in nên không dùng để đo.

Ví dụ đã làm: quét bề rộng cột 131,00 → 134,00 ký tự (13 sheet) để tìm đúng chỗ Excel tụt tỉ lệ fit từ 75% xuống 74%, từ đó ra phần vùng in mà Excel chừa lại. Kết quả ghi ở [ENGINEERING_NOTES.md](ENGINEERING_NOTES.md#excel).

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
