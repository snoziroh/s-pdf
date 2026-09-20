# Kế hoạch phát triển — thay Gotenberg bằng Fisca PDF Maker

Cập nhật: 20/09/2026. Nhánh làm việc: `main` (repo chỉ dùng một nhánh).

## 1. Mục tiêu

Thay hoàn toàn Gotenberg (LibreOffice qua HTTP) trong `workflow-module` bằng thư viện Java chạy trong JVM, cho DOCX và XLSX. PPTX giữ mức MVP.

Workflow-module dùng converter ở một chỗ duy nhất: `PdfConverter.convert(fileName, mediaType, bytes)` (`template/infrastructure/conversion`), cho 3 luồng:

1. Tạo template: preview PDF, rồi `PdfPreviewAnalyzer` đọc toạ độ `{{placeholder}}` để đặt vị trí ký.
2. Preview tô sáng: `DocxTemplateHighlighter` (docx4j, `w:highlight`) / `XlsxTemplateHighlighter` (fill pattern), rồi convert.
3. Preview runtime: `DocxTemplateRenderer` / `XlsxTemplateRenderer` điền giá trị, rồi convert.

Vì vậy tiêu chí nghiệm thu chính là **placeholder cùng trang và cùng vị trí với bản Office**, không chỉ "ra được PDF". Cách đo: [FIDELITY_MEASUREMENT.md](FIDELITY_MEASUREMENT.md).

## 2. Lộ trình và trạng thái

Ký hiệu: ✅ xong · 🔶 xong một phần · ⬜ chưa làm.

### Bước 1 — Gỡ chặn tích hợp

| Mục | Trạng thái | Ghi chú |
|---|---|---|
| A1 Commit toàn bộ thay đổi | ✅ | trên `main`, đã push lên `origin/main` |
| A2 Publish GitLab Package Registry | 🔶 | `distributionManagement` id `gitlab-maven` có sẵn; thiếu project ID (`gitlab.project.id` đang là `SET_GITLAB_PROJECT_ID`) và token trong `settings.xml`. Xem [SETUP.md](SETUP.md#publish) |
| A3 Tương thích phiên bản workflow | ✅ | workflow ghim POI 5.4.1 / PDFBox 3.0.7, cũng dùng `poi-ooxml-full`; `mvn test -Pworkflow-deps` xanh |
| D19 Font cho server không có font Microsoft | ✅ | Liberation Serif/Sans/Mono + Carlito đóng gói trong core jar (Caladea bị loại: thiếu chữ tiếng Việt) |
| D20 Tắt tải font qua mạng bằng cấu hình | ✅ | `FiscaPdfMaker.builder().downloadFonts(false)...` |

### Bước 2 — Thước đo

| Mục | Trạng thái | Ghi chú |
|---|---|---|
| F29 So toạ độ placeholder với PDF Office | ✅ | `PlaceholderGeometryE2eTest`, `OfficeReferenceReportTest` |
| F28 Mở rộng bộ file thật | 🔶 | mới có 5 DOCX + 1 XLSX thật + 1 XLSX tổng hợp (`*-TPL-*`); cần 20–30 template đang dùng thật |

Số đo hiện tại (font đóng gói, không font máy, không mạng; lệch = lề trái + baseline):

Sai số = lớn nhất của lề trái, baseline và **đỉnh hộp** placeholder.

| Fixture | Placeholder | Cùng trang | ≤ 2pt | Lệch lớn nhất | Đỉnh hộp (trung vị) | Nguyên nhân |
|---|---|---|---|---|---|---|
| DOCX-TPL-001 | 13 | 13 | 13 | 1.1pt | −0.8pt | |
| DOCX-TPL-002 | 14 | 14 | 14 | 1.3pt | 0.2pt | |
| DOCX-TPL-003 | 12 | 12 | 12 | 0.9pt | 0.2pt | |
| DOCX-TPL-004 | 10 | 10 | 10 | 0.3pt | 0.1pt | |
| DOCX-TPL-005 | 17 | 17 | 17 | 0.2pt | 0.2pt | |
| XLSX-TPL-001 | 5 | 5 | 5 | 1.0pt | 0.2pt | |
| XLSX-TPL-002 | 10 | 10 | 10 | 1.5pt | −0.5pt | |

Đỉnh hộp trước đây cao hơn Word 2.2–3.5pt dù baseline trùng; đã sửa bằng FontBBox kiểu Word (xem [ENGINEERING_NOTES.md](ENGINEERING_NOTES.md#hộp-placeholder)).

### Bước 3 — Sửa những gì làm lệch/mất placeholder ✅ xong 20/09/2026

Thứ tự đề xuất:

1. ✅ **C13** XLSX `fitToPage`: lưới in của Excel (600 DPI, bề rộng cột theo font Normal đo trên lưới, hàng ~0.968×`ht`, tỉ lệ fit cắt xuống số nguyên phần trăm, chừa 9 đơn vị). `XLSX-TPL-001` đã ra khỏi `KNOWN_OFFSETS`; thêm fixture tổng hợp `XLSX-TPL-002` và `XlsxPrintGeometryE2eTest` so cả lưới ô với Excel. Quy tắc: [ENGINEERING_NOTES.md](ENGINEERING_NOTES.md#excel). Còn lệch ≤ 0.2pt mỗi hàng vì Excel lượng tử hoá sau khi nhân tỉ lệ, mình nhân tỉ lệ cả trang.
2. ✅ **Hộp placeholder**: Word ghi FontBBox = `[Descent, CapHeight]`; `PdfFontKit` ghi lại descriptor như vậy sau khi nhúng, `heightDir` của PDFBox còn lệch ≤ 1pt thay vì 2.5pt. `OfficeReferenceComparison.distance()` nay tính cả đỉnh hộp nên `PlaceholderGeometryE2eTest` khoá luôn chỉ số này.
3. ✅ **B7** REF bookmark bao cả ô: Word chèn thành bảng một ô và cộng viền trên/dưới vào chiều cao. Đo bằng 4 bản xuất Word với viền khác nhau — bỏ viền thì bố cục mình đã khớp sẵn, nên chỉ cần chừa chiều cao viền (`double` = 3 × `w:sz`) quanh nội dung chèn. 6 placeholder trang 2 `DOCX-TPL-005` từ 3.02pt còn 0.2pt và đã ra khỏi `KNOWN_OFFSETS`. Quy tắc: [ENGINEERING_NOTES.md](ENGINEERING_NOTES.md#ref-bang).
4. ✅ **B6** Ngắt dòng JUSTIFY. Word nén dấu cách để giữ từ lại khi và chỉ khi phần nén ≤ **1/4 bề rộng dấu cách** *và* ≤ **một nửa phần giãn mà nó tránh được** — điều kiện thứ hai là thứ trước đây thiếu, và nó giải thích vì sao chỉ nới hằng số nén lại làm tệ đi. Đo bằng probe quét lề phải: 1.663 đoạn Word xuất, bộ tham số (1/4; 1/2) đúng 3.311/3.326 ràng buộc. `DOCX-TPL-005` từ 86% lên 97% dòng trùng Word. Fixture `DOCX-JUSTIFY-001` + `DocxJustifiedLineBreakE2eTest` khoá cả 398 dòng. Quy tắc và bẫy `compatibilityMode`: [ENGINEERING_NOTES.md](ENGINEERING_NOTES.md#ngat-dong-justify); cách đo: [FIDELITY_MEASUREMENT.md](FIDELITY_MEASUREMENT.md#probe-word).
5. ✅ Ảnh lớn một màu bị POI chặn "Zip bomb detected" (tỉ lệ nén) trong khi Gotenberg vẫn chuyển được. `OoxmlPackageGuard.open` nén lại gói không nén rồi mở lần hai, thay vì hạ ngưỡng static toàn JVM của POI. Khoá bằng `OoxmlInputFailureE2eTest`, cạnh test khẳng định gói giãn thật sự vẫn bị từ chối.
6. ✅ **C14** Tính lại công thức XLSX. Theo đúng cờ `fullCalcOnLoad` như Excel và LibreOffice (`FormulaRecalculation.AUTO`, mặc định), cộng `ALWAYS`/`NEVER` trong `RenderOptions`; ô công thức không có giá trị lưu sẵn thì tính lười. Khoá bằng `XlsxFormulaRecalculationE2eTest`.
7. ✅ **E25** Chuẩn hoá NFC ở `PdfFontKit.sanitize` (cổng chung của cả DOCX/XLSX/PPTX) kèm gộp dấu phụ mở đầu run vào run trước trong `DocxInlineCollector`. Khoá bằng `OoxmlNfcNormalizationE2eTest` (đọc glyph, không đọc chuỗi trích, vì reader có thể tự tổ hợp).
8. ✅ **B8** Text box/group DrawingML: `DocxShapeReader.parts()` đọc `wps:wsp`, `wpg:wgp` và `pic:pic`; `DocxCanvas` dàn trang nội dung text box lúc vẽ. Khoá bằng `DocxTextBoxE2eTest`. Quy tắc: [ENGINEERING_NOTES.md](ENGINEERING_NOTES.md#shape). Text box VML (`v:textbox`) vẫn chỉ warning; text box `wp:inline` cũng vậy vì chưa chiếm chỗ trong dòng.
9. ✅ **C18** E2E với file do `XlsxTemplateHighlighter` sinh ra: `XlsxHighlightedTemplateE2eTest` tô vàng đúng như highlighter rồi so từng hộp placeholder với bản không tô (lệch ≤ 0.01pt), và kiểm nền vàng có được vẽ thật. `SOLID_FOREGROUND` không sinh `XLSX_FILL_PATTERN_SIMPLIFIED`.
10. ✅ **Khổ giấy mặc định**: sheet không khai báo `paperSize` nay in A4 thay vì Letter, như Excel và LibreOffice. Phát hiện khi đo header: sheet 60 hàng không `pageSetup` bị Letter cắt mất 3 hàng mỗi trang. Khoá bằng `XlsxFeatureE2eTest`.
11. ✅ **Lề header/footer XLSX**: đo 12 biến thể bằng Excel — header/footer **không** đẩy vùng ô, nên bỏ qua `PageMargin.HEADER/FOOTER` là đúng; đã ghi rõ trong code và [ENGINEERING_NOTES.md](ENGINEERING_NOTES.md#excel) để khỏi "sửa" nhầm.
12. ✅ **Đoạn văn ẩn**: đoạn rỗng có dấu kết đoạn `w:vanish` bị Word nhập vào đoạn sau nên không chiếm dòng nào; mình vẽ một dòng trống. Đây là phần còn lại của 20.7pt trên trang 3 `DOCX-TPL-005` sau khi sửa B6. `DocxBlockLayouter` bỏ hẳn đoạn; khoá bằng `DocxHiddenParagraphE2eTest`. Sau hai mục này `KNOWN_OFFSETS` **rỗng**: cả 76 placeholder của bộ fixture nằm trong 2pt.

### Bước 4 — Tích hợp workflow-module (**đang tới**; cần người dùng đồng ý trước khi sửa workflow)

- ⬜ **A5** `FiscaPdfConverter implements PdfConverter`; đổi `RenderTimeoutException` / `RenderLimitExceededException` / `ImportException` sang `PdfConversionException.Reason`; log warning; bỏ qua riêng `*_FONT_SUBSTITUTED` nếu bật `failOnWarnings`.
- ⬜ Cờ cấu hình `gotenberg | fisca | fisca-with-fallback`.
- ⬜ **A4** Template đã lưu có toạ độ tính từ LibreOffice: lưu converter theo version template hoặc tính lại toạ độ.
- ⬜ **D21–D24** Semaphore giới hạn render song song, đo heap, test file "độc" với timeout, test nhiều luồng, health/metrics.
- ⬜ **F30** Chạy shadow cả hai converter, so số trang + toạ độ, rồi mới tắt Gotenberg.

### Bước 5 — Phần còn lại theo tần suất trong bộ file thật

B9 ảnh nổi có wrap, B10 nhiều cột, B11 footnote, B12 viền trang/số dòng, C15 header/footer XLSX, C16 rich text trong ô, C17 xoay chữ/conditional formatting/biểu đồ, E26 metadata + hyperlink bấm được, E27 PDF/A nếu bên ký số yêu cầu.

## 3. Lịch sử

- 16/09/2026 — CODE-01..05 (MVP): DOCX → XLSX → PPTX qua cùng `DocumentRenderer`, consumer test chỉ dùng API public.
- 17/09/2026 — CODE-06 fidelity theo file thật: engine DOCX viết lại (styles, paragraph/block/table layouter, page composer), quy tắc layout Word đo từ PDF Word; giới hạn an toàn `RenderOptions` (timeout, kích thước, số trang); chuỗi tra font thư viện → máy → Google Fonts → gần nhất.
- 17/09/2026 — Đánh giá khả năng thay Gotenberg, bước 1 và bước 2 ở trên.
- 18/09/2026 — C13: đo lưới in của Excel bằng probe workbook (xem [FIDELITY_MEASUREMENT.md](FIDELITY_MEASUREMENT.md#probe)) rồi sửa `XlsxRenderer`; placeholder của cả hai fixture XLSX vào trong 2pt (trước là 10–47pt).
- 20/09/2026 — bước 3: bỏ chặn "Zip bomb" của POI; tính lại công thức XLSX theo cờ của workbook; FontBBox kiểu Word cho font nhúng; A4 cho sheet không khai khổ giấy; E2E cho file đã tô sáng; B7 viền bảng của REF bookmark.
- 20/09/2026 — **hết bước 3**: B6 ngắt dòng JUSTIFY giải xong bằng probe quét lề phải (1.663 đoạn Word xuất), cộng lỗi đoạn văn ẩn `w:vanish`; `KNOWN_OFFSETS` rỗng.
- 19/09/2026 — E25 và B8: chuẩn hoá NFC trước khi vẽ; text box, nhóm và shape tô ảnh của DrawingML được vẽ thay vì bỏ qua, nên placeholder trong text box không còn mất.

## 4. Nguyên tắc

- Mỗi thay đổi có code production hoặc công cụ đo kèm test; `mvn test` xanh trước khi commit.
- Sửa lệch fidelity: thêm/dùng fixture tái hiện → test đỏ → sửa → xoá mục trong `KNOWN_OFFSETS`.
- Không đo trên file thật trong repo; file thật chỉ ở máy người dùng (xem [FIDELITY_MEASUREMENT.md](FIDELITY_MEASUREMENT.md)).
- Chưa làm: HTML, XLS, CSV, Spring auto-configuration, CI/release pipeline, abstraction không phục vụ việc thay Gotenberg.
