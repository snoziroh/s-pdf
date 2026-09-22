# Đo độ giống bản Office

Mục đích: biết placeholder trong PDF của mình có cùng trang, cùng vị trí với PDF do Word/Excel xuất không — đó là thứ workflow-module dùng để đặt chữ ký.

## Thành phần

| Thành phần | Vị trí | Vai trò |
|---|---|---|
| `PlaceholderBoxes` | `fisca-pdf-maker-core/src/test/java/.../core/` | chép đúng cách `PdfPreviewAnalyzer` của workflow đọc placeholder: `PDFTextStripper` sort theo vị trí, regex `\{\{([A-Za-z_][A-Za-z0-9_.-]{0,127})}}` (đúng `PlaceholderSyntax.CODE_REGEX` của workflow, có cả dấu `-`), hộp = hợp các glyph (`getYDirAdj - getHeightDir` .. `getYDirAdj`), đánh số lần xuất hiện theo code |
| `OfficeReferenceComparison` | cùng chỗ | so số trang, trang/lề trái/baseline của từng placeholder, lệch đỉnh hộp (median), % dòng Office xuất hiện nguyên văn |
| `PlaceholderGeometryE2eTest` | cùng chỗ | chạy trên `fixtures/corpus/{docx,xlsx}/*-TPL-*`, sai số 2pt, danh sách `KNOWN_OFFSETS` |
| `PdfGridLines` | cùng chỗ | đọc lưới ô của một PDF (toạ độ mọi nét dọc/ngang, gộp các nét cùng một viền); có `main` để xem nhanh |
| `XlsxPrintGeometryE2eTest` | cùng chỗ | so lưới ô của `XLSX-TPL-002` với PDF Excel — nói rõ *vì sao* placeholder lệch |
| `XlsxPrintFixtureWorkbook` | `.../core/tools/` | sinh lại `XLSX-TPL-002/input.xlsx` (fixture tổng hợp, không có dữ liệu thật) |
| `XlsxRowHeightFitE2eTest` | `.../core/` | hàng không `customHeight` có `ht` cũ được khớp lại như Excel: so `XLSX-ROWFIT-001` với PDF Excel (chia tỉ lệ theo hàng custom vì reference xuất ở DPI 200%), và ranh giới một dòng |
| `XlsxRowFitFixtureWorkbook` | `.../core/tools/` | sinh lại `XLSX-ROWFIT-001/input.xlsx` (tổng hợp) |
| `XlsxTextSpillE2eTest` | `.../core/` | chữ tràn qua ngắt trang cột được in tiếp ở trang dải sau như Excel: so vị trí từng chuỗi trên từng trang và tập ký tự với PDF Excel của `XLSX-SPILL-001` |
| `XlsxSpillFixtureWorkbook` | `.../core/tools/` | sinh lại `XLSX-SPILL-001/input.xlsx` (tổng hợp) |
| `XlsxPageGridE2eTest` | `.../core/` | trang trắng trong lưới trang in như Excel (bỏ trang trắng sau trang cuối có nội dung): so chữ từng trang với PDF Excel của `XLSX-PAGEGRID-001` |
| `XlsxPageGridFixtureWorkbook` | `.../core/tools/` | sinh lại `XLSX-PAGEGRID-001/input.xlsx` (tổng hợp) |
| `JustifiedBreakProbe` | `.../core/tools/` | sinh lại `DOCX-JUSTIFY-001/input.docx`: 199 đoạn canh đều quét lề phải qua điểm ngắt dòng |
| `DocxJustifiedLineBreakE2eTest` | `.../core/` | khoá từng dòng của `DOCX-JUSTIFY-001` đúng như Word ngắt |
| `OfficeReferenceReportTest` | cùng chỗ | báo cáo trên thư mục file riêng, không assert fidelity |
| `CorpusComparisonReportTest` | cùng chỗ | **F30**: so sánh hàng loạt bộ file thật với Word/Excel và Gotenberg, cả 3 biến thể — xem quy trình E |
| `CorpusComparison` | cùng chỗ | dựng biến thể, so một tài liệu, viết báo cáo; quyết định warning nào là "bỏ nội dung" |
| `WorkflowTemplateVariants` | cùng chỗ | chép logic `DocxTemplateHighlighter`/`XlsxTemplateHighlighter` (tô vàng) và `DocxTemplateRenderer`/`XlsxTemplateRenderer` (điền giá trị) của workflow, bằng DOM/POI thay docx4j |
| `TextCoverage` | cùng chỗ | chữ của PDF Word/Excel có đủ trong PDF của mình không (multiset ký tự, không phụ thuộc chỗ ngắt dòng) |
| `export-gotenberg-reference.ps1` | `tools/` | gọi Gotenberg `/forms/libreoffice/convert` không tuỳ chọn, đúng như workflow |
| `OoxmlAnonymizer` | `.../core/tools/` | ẩn danh DOCX/XLSX/PPTX để đưa vào repo |
| `export-office-reference.ps1` | `tools/` | xuất PDF bằng Word/Excel qua COM (chỉ Windows + Office), ghi kèm môi trường xuất ([môi trường tham chiếu](#môi-trường-tham-chiếu-excel-chốt-21092026)) |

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

## <a id="corpus"></a>Quy trình E — so sánh hàng loạt bộ file thật (F30)

Bộ nghiệm thu là các file đang dùng thật trong `D:\Workplace\TestFiles` (riêng tư, không commit). Mỗi file có placeholder được chạy thành 3 tài liệu như workflow: bản gốc, bản tô sáng (preview khi tạo template), bản đã điền giá trị (tài liệu đem đi ký). Giá trị điền lấy từ `<tên file>.values.properties` (UTF-8, cạnh file) nếu có, còn lại sinh theo tên mã (`WorkflowTemplateVariants.sampleValues`).

```powershell
$work = "fisca-pdf-maker-core\target\corpus-comparison"
$run = { .\mvnw.cmd test -pl fisca-pdf-maker-core -am -Dtest=CorpusComparisonReportTest `
  "-Dsurefire.failIfNoSpecifiedTests=false" "-Dfisca.pdfmaker.corpusDir=D:\Workplace\TestFiles" }

# 1. Sinh biến thể vào $work\inputs (và báo cáo chưa có reference)
& $run
# 2. PDF Word/Excel cho mọi biến thể
.\tools\export-office-reference.ps1 -Path $work\inputs -OutputDirectory $work\office
# 3. (tuỳ chọn) PDF Gotenberg — cần Gotenberg chạy, ví dụ: docker run --rm -p 3003:3000 gotenberg/gotenberg:8
.\tools\export-gotenberg-reference.ps1 -Path $work\inputs -OutputDirectory $work\gotenberg
# 4. Báo cáo đầy đủ
& $run
```

Kết quả: `$work
eport.md`, PDF của mình ở `$work\pdf-maker`. Đổi thư mục bằng `-Dfisca.pdfmaker.corpusWorkDir=...` (nên đặt ngoài `target` để `mvn clean` không xoá các PDF Office xuất lâu). Font như quy trình A.

Báo cáo gồm:

- **Acceptance**: đối chiếu ngưỡng nghiệm thu của bước 4 — render không lỗi, cùng số trang với Word/Excel, placeholder cùng trang và ≤ 2pt, không thiếu ký tự nào của Word/Excel, không có warning bỏ nội dung.
- **Documents**: từng tài liệu; hai cột cuối so với Gotenberg: mình so với LibreOffice, và LibreOffice so với Word — cho biết ô ký đã lưu từ preview cũ lệch bao nhiêu (đầu vào của A4).
- **Warnings by frequency**: thứ tự sửa cho F31.
- **Word/Excel text not found**: chữ Word/Excel có mà mình thiếu (và chữ thừa) — bắt mất nội dung.
- **Placeholder relocation evidence**: phân bố dịch chuyển cạnh trái/cạnh dưới giữa pdf-maker, Gotenberg và Office; đây là số đo dùng để chốt ngưỡng `T` của job A4, không dùng cạnh trên phụ thuộc font descriptor.

Kiểm kê font (D25): cùng `-Dfisca.pdfmaker.corpusDir`, `-Dtest=CorpusFontInventoryReportTest` ghi `$work\font-inventory.md` — mỗi family tài liệu dùng mà font đóng gói không có, số file, family vẽ thay khi chỉ có font đóng gói, có cùng số đo hay không, và máy hiện tại có cài không. Chạy lại khi thêm template mới.

Tài nguyên (D21): `-Dtest=RenderResourceProfileReportTest` ghi `$work\resource-profile.md` — thời gian, CPU, cấp phát từng file và heap tối thiểu (JVM con, tìm nhị phân `-Xmx`) theo file và theo số luồng. Mất khoảng 15–20 phút.

Chạy lâu và so với Gotenberg (D23): `-Dtest=LongRunPerformanceReportTest` ghi `$work\long-run-performance.md` — heap còn giữ sau full GC qua `-Dfisca.pdfmaker.soakRounds` vòng cả corpus (mặc định 150) trong giới hạn DECISION-012 (fail nếu tăng ≥ 16 MB), và p50/p95 một chuyển đổi của pdf-maker với 1 và 4 đồng thời; thêm `-Dfisca.pdfmaker.gotenbergUrl=http://localhost:3003` để đo cùng bộ file qua Gotenberg như workflow (`GotenbergBenchmark`). Mất khoảng 9 phút.

File lớn tổng hợp (D22, không cần corpus): `-Dtest=LargeInputProfileReportTest -Dfisca.pdfmaker.largeInputProfile=true` ghi `fisca-pdf-maker-core\target\large-input-profile.md` — DOCX ảnh 10,5/15/19,5 MB, DOCX 20.000/60.000 đoạn, XLSX 2/19 MB render 1 và 4 đồng thời trong JVM con `-Xmx512m` với `RenderOptions` production (15 MB input, 2 MB XML, 300 trang); test fail nếu còn OOM. Mất khoảng 1 phút.

"Bỏ nội dung" = `*_NOT_RENDERED` (trừ cột, viền trang, số dòng: nội dung vẫn đủ), `DOCX_UNSUPPORTED_*`, `*_MISSING_GLYPHS_REPLACED`.

Khác biệt có chủ đích với workflow: workflow sửa DOCX bằng docx4j; ở đây sửa cùng các part (body, header, footer) bằng DOM, cùng cách tách run và thay chữ, nên chỉ khác chi tiết serialize. Chỉ `w:t` được tính là chữ (docx4j còn tính `w:instrText`/`w:delText`), và không gộp run trước khi điền (`RunNormalizer` của workflow chỉ gộp run cùng định dạng, không đổi thứ được vẽ).

## <a id="probe"></a>Quy trình C — đo một quy tắc in của Excel

Dùng khi nghi ngờ Excel tính khác mình (bề rộng cột, chiều cao hàng, tỉ lệ `fitToPage`, phần đệm ô). Đừng đoán từ tài liệu Microsoft: tự sinh file có kích thước biết trước rồi đo PDF Excel xuất ra.

1. **Sinh probe**: một `main` nhỏ dùng POI, để trong thư mục nháp (chỉ commit khi thành fixture), mỗi sheet một biến thể — ví dụ mỗi sheet một bề rộng cột, hoặc 20 hàng cùng chiều cao để đo dồn. Viền `THIN` quanh mọi ô để có lưới mà đo.
2. **Xuất PDF**: `tools\export-office-reference.ps1 -Path <thư mục probe> -OutputDirectory <thư mục ra>`.
3. **Đo**: `java -cp "fisca-pdf-maker-core/target/test-classes;<classpath>" vn.fisca.pdfmaker.core.PdfGridLines <pdf>` in toạ độ từng nét. Hiệu hai nét liền nhau là bề rộng cột / chiều cao hàng **đã nhân tỉ lệ**.
4. **Suy quy tắc**: chia cho 0,12 để ra đơn vị thiết bị (lưới 600 DPI của Excel) — ra số nguyên là mô hình đúng hướng. Tìm hằng số dạng `trunc(x × m)` thì mỗi phép đo cho một khoảng của `m`, giao các khoảng lại; giao rỗng nghĩa là mô hình sai dạng chứ không phải đo sai.
5. **Bẫy**: nét viền ngoài cùng lệch ~0,5pt so với nét trong (Excel vẽ viền thành hình chữ nhật tô, mình vẽ nét) — đừng lấy hàng/cột đầu tiên làm chuẩn. Hàng không có `customHeight` bị Excel tính lại theo font máy in nên không dùng để đo.

Ví dụ đã làm: quét bề rộng cột 131,00 → 134,00 ký tự (13 sheet) để tìm đúng chỗ Excel tụt tỉ lệ fit từ 75% xuống 74%, từ đó ra phần vùng in mà Excel chừa lại. Kết quả ghi ở [ENGINEERING_NOTES.md](ENGINEERING_NOTES.md#excel).

## <a id="probe-word"></a>Quy trình D — đo một quy tắc ngắt dòng của Word

Dùng khi Word xếp chữ vào dòng khác mình. Cùng ý tưởng với quy trình C: đừng đoán ngưỡng từ số đo trên file thật (mỗi dòng một kiểu), mà sinh dòng có kích thước biết trước rồi **quét** qua chỗ Word đổi quyết định.

1. **Sinh probe**: mỗi đoạn là một bước quét — cùng nội dung, `w:ind w:right` tăng dần từng bước nhỏ (5–20 twip). Bước quét nhân số bước phải phủ hơn một lần bề rộng "từ + dấu cách" thì mới chắc chắn bắt được điểm ngắt. Đầu mỗi đoạn ghi số hiệu bằng **chữ số** (chữ số Times đều 500/1000 em nên mọi đoạn có phần đầu rộng như nhau). Dùng từ ghép từ `n`, `u`, `m` để không dính kerning. Xem `JustifiedBreakProbe`.
2. **Khai `compatibilityMode` 15 và giãn dòng của từng đoạn**, nếu không Word chạy engine cũ (không nén dấu cách) hoặc style Normal của riêng nó (1,08 dòng). Xem bẫy ở [ENGINEERING_NOTES.md](ENGINEERING_NOTES.md#ngat-dong-justify).
3. **Xuất PDF**: `tools\export-office-reference.ps1`.
4. **Đo**: với mỗi đoạn lấy dòng đầu — bề rộng tự nhiên (tổng advance của glyph), bề rộng khả dụng (khổ giấy − lề − indent), số dấu cách, khoảng chỉnh thật tại từng dấu cách (hiệu toạ độ x hai glyph liền nhau trừ advance), và từ đầu dòng sau. **Dấu cách cuối dòng thò ra ngoài lề, không tính vào dòng.**
5. **Suy quy tắc**: mỗi đoạn cho hai ràng buộc — từ cuối cùng *được giữ* (ngưỡng ≥ mức nén đó) và từ kế tiếp *bị đẩy xuống* (ngưỡng < mức nén cần). Gom hết rồi quét lưới tham số, đếm số ràng buộc bị vi phạm. Nếu ràng buộc "giữ" và "bỏ" chồng lên nhau trong cùng một nhóm thì mô hình thiếu biến, không phải đo sai — chính chỗ đó lộ ra điều kiện thứ hai (so với phần giãn) của Word.

Ví dụ đã làm: 1.663 đoạn ở 3 cỡ chữ, 4 độ dài từ và 3 bề rộng dòng → quy tắc nén 1/4 dấu cách và ≤ 1/2 phần giãn. Kết quả ghi ở [ENGINEERING_NOTES.md](ENGINEERING_NOTES.md#ngat-dong-justify).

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
- In môi trường xuất (phiên bản Word/Excel, locale, DPI hệ thống, máy in mặc định với độ phân giải và khổ giấy) và ghi vào `<OutputDirectory>\office-environment.txt`, hoặc với `-FixtureLayout` vào `office-environment.txt` cạnh từng `reference.pdf` (từ 22/09/2026; các reference fixture cũ hơn không có file này). Excel khớp chiều cao hàng theo DPI hệ thống và in qua máy in mặc định, nên một reference XLSX chỉ đem so được khi đi kèm môi trường của nó.

### Môi trường tham chiếu Excel (chốt 21/09/2026)

| | |
|---|---|
| Office | Word/Excel 16.0.14334.20848, locale en-US |
| Windows | 10.0.26200, **DPI hệ thống 192 (200%)** ở màn hình chính; màn hình phụ 100% |
| Máy in mặc định | Microsoft Print to PDF, 600×600 DPI, A4 |

Đây là môi trường của mọi reference corpus trong `target/corpus-comparison/office` (xuất lại `BACK THẬT…xlsx` ngày 21/09/2026: 41 trang, như bản trước). Đã đo được:

- **DPI của cửa sổ không ảnh hưởng.** Excel nhận per-monitor DPI, nhưng khi đặt cửa sổ lên màn hình 100% (cửa sổ báo 96 DPI) thì kết quả vẫn là 41 trang và cùng chiều cao hàng. Chỉ **DPI hệ thống** (đặt lúc đăng nhập) mới có tác dụng; ép `__COMPAT_LAYER=DPIUNAWARE` thì Excel bỏ qua.
- **Tác động của DPI hệ thống trên corpus nhỏ**: chiều cao Excel tự khớp cho hàng không `customHeight` lệch `ht` đã lưu tối đa 2,6pt mỗi hàng, trên mọi sheet trừ `EPAY` (xem ENGINEERING_NOTES, Excel). Hàng in ra cao hơn khoảng 5% so với các reference fixture ngày 19/09 (xem ENGINEERING_NOTES).
- **Hệ số in chiều cao hàng** ở môi trường này là ~8,48 đơn vị/pt (đo 22/09/2026 trên `EPAY`), còn mô hình lưới in (`ROW_UNITS_PER_POINT` = 8,072) hiệu chỉnh theo reference 19/09. Vì vậy so số trang XLSX nhiều trang với reference của môi trường này có thể lệch vài trang dù bố cục đúng: `BACK THẬT…xlsx` 39/41, thử với hệ số 8,48 ra 41/41 (DECISION-009). Khi đánh giá chênh số trang XLSX, thử lại với hệ số của môi trường trước khi coi là lỗi.
- Muốn xuất ở DPI hệ thống 100% thì người dùng phải tự đổi display scale rồi đăng xuất và đăng nhập lại. Chưa làm: không cần để quyết định F31, và các reference fixture đã commit vẫn là mốc hiệu chỉnh của mô hình lưới in.
- Nếu còn tiến trình `EXCEL`/`WINWORD` không cửa sổ do script để lại sau timeout: `Get-Process EXCEL | Where-Object { $_.MainWindowTitle -eq '' } | Stop-Process` (chỉ khi chắc chắn không phải Office người dùng đang mở).
