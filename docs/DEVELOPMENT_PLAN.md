# Kế hoạch phát triển — thay Gotenberg bằng Fisca PDF Maker

Cập nhật: 06/10/2026. Nhánh làm việc: `main` (repo chỉ dùng một nhánh).

## 1. Mục tiêu

Thay hoàn toàn Gotenberg (LibreOffice qua HTTP) trong `workflow-module` bằng thư viện Java chạy trong JVM, cho DOCX và XLSX. PPTX giữ mức MVP.

Workflow-module dùng converter ở một chỗ duy nhất: `PdfConverter.convert(fileName, mediaType, bytes)` (`template/infrastructure/conversion`), cho 3 luồng:

1. Tạo template: preview PDF, rồi `PdfPreviewAnalyzer` đọc toạ độ `{{placeholder}}` để đặt vị trí ký.
2. Preview tô sáng: `DocxTemplateHighlighter` (docx4j, `w:highlight`) / `XlsxTemplateHighlighter` (fill pattern), rồi convert.
3. Preview runtime: `DocxTemplateRenderer` / `XlsxTemplateRenderer` điền giá trị, rồi convert. Bản preview này được "consume" thành **chính tài liệu đem đi ký** (`WorkflowPersistenceService`), và `WorkflowSignaturePlanService` tính vị trí ký trên nó.

Gotenberg chỉ được gọi qua route mặc định `/forms/libreoffice/convert`, không dùng tuỳ chọn nào (PDF/A, gộp file, khổ giấy…).

Vì vậy tiêu chí nghiệm thu là **placeholder cùng trang và cùng vị trí với bản Office**, *và* **không mất hay sai nội dung** vì PDF runtime có giá trị pháp lý sau khi ký. Cách đo: [FIDELITY_MEASUREMENT.md](FIDELITY_MEASUREMENT.md).

### Quyết định 21/09/2026: bỏ hẳn Gotenberg, không fallback

Sau khi tích hợp, Gotenberg bị loại bỏ hoàn toàn khỏi workflow-module; pdf-maker làm mọi việc Gotenberg đang làm. Không có cờ chọn converter, không fallback, không chạy shadow trong production. Hệ quả:

- Mọi rủi ro phải được chứng minh **trước khi tích hợp**, bằng so sánh hàng loạt offline trên template thật (bước 4–6).
- Template cũ có ô ký đặt theo bản LibreOffice **phải** được chuyển đổi (A4), không bỏ qua được.
- Rollback chỉ còn cách deploy lại bản workflow cũ; container Gotenberg chỉ gỡ sau khoảng quan sát.

Những thứ phải gỡ khỏi workflow-module khi tích hợp: `GotenbergConfiguration`, `GotenbergProperties`, `GotenbergPdfConverter`, `workflow.converter.gotenberg` trong `workflow.yml`, `WORKFLOW_GOTENBERG_URL` trong `.env.example`, các `Reason.REMOTE_*` của `PdfConversionException` và cách `TemplateProcessingApiExceptionHandler` đổi chúng ra 503/502, `GotenbergPdfConverterTest` / `GotenbergPdfConverterIntegrationTest` và mock converter trong các test khác, README, Postman, `docs/api-document.html`, comment nhắc Gotenberg, container Gotenberg ở hạ tầng.

## 2. Lộ trình và trạng thái

Ký hiệu: ✅ xong · 🔶 xong một phần · ⬜ chưa làm.

### Bước 1 — Gỡ chặn tích hợp

| Mục | Trạng thái | Ghi chú |
|---|---|---|
| A1 Commit toàn bộ thay đổi | ✅ | mọi việc đã xong đều commit trên `main`. `origin/main` mới tới `460b396`: các commit sau đó (A2, F30, F31, C19, C20, D22, D23/D25) **chưa push** — chờ người dùng yêu cầu. Việc D23/D25 (bước 5) cũng đã commit |
| A2 Publish GitLab Package Registry | ✅ | `0.1.0` (api, core, parent) đã publish 21/09/2026 lên project `86560954` từ commit `c6da908`; đã kiểm tra bằng cách tải lại từ registry về local repo trống. Xem [SETUP.md](SETUP.md#publish). Bản này **chưa có** các sửa F30/F31/C20/D22 |
| A3 Tương thích phiên bản workflow | ✅ | bản workflow đã commit ghim POI 5.4.1 / PDFBox 3.0.7, cũng dùng `poi-ooxml-full`; `mvn test -Pworkflow-deps` xanh. Workflow đang có thay đổi chưa commit nâng lên Spring Boot 4.1.1, POI 5.5.1, PDFBox 3.0.8, docx4j 17.1.0, commons-io 2.22.0 — xem **A10** |
| D19 Font cho server không có font Microsoft | ✅ | Liberation Serif/Sans/Mono + Carlito đóng gói trong core jar (Caladea bị loại: thiếu chữ tiếng Việt) |
| D20 Tắt tải font qua mạng bằng cấu hình | ✅ | `FiscaPdfMaker.builder().downloadFonts(false)...` |

### Bước 2 — Thước đo

| Mục | Trạng thái | Ghi chú |
|---|---|---|
| F29 So toạ độ placeholder với PDF Office | ✅ | `PlaceholderGeometryE2eTest`, `OfficeReferenceReportTest` |
| F28 Mở rộng bộ file thật | ✅ | Chốt phạm vi ở bước 4 (F28) |

Số đo trên bộ fixture (font đóng gói, không font máy, không mạng). Sai số = lớn nhất của lề trái, baseline và **đỉnh hộp** placeholder. `KNOWN_OFFSETS` hiện rỗng.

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
8. ✅ **B8** Text box/group DrawingML: `DocxShapeReader.parts()` đọc `wps:wsp`, `wpg:wgp` và `pic:pic`; `DocxCanvas` dàn trang nội dung text box lúc vẽ. Khoá bằng `DocxTextBoxE2eTest`. Quy tắc: [ENGINEERING_NOTES.md](ENGINEERING_NOTES.md#shape). Text box VML (`v:textbox`) vẫn chỉ warning; shape/nhóm `wp:inline` đã vẽ (F31).
9. ✅ **C18** E2E với file do `XlsxTemplateHighlighter` sinh ra: `XlsxHighlightedTemplateE2eTest` tô vàng đúng như highlighter rồi so từng hộp placeholder với bản không tô (lệch ≤ 0.01pt), và kiểm nền vàng có được vẽ thật. `SOLID_FOREGROUND` không sinh `XLSX_FILL_PATTERN_SIMPLIFIED`.
10. ✅ **Khổ giấy mặc định**: sheet không khai báo `paperSize` nay in A4 thay vì Letter, như Excel và LibreOffice. Phát hiện khi đo header: sheet 60 hàng không `pageSetup` bị Letter cắt mất 3 hàng mỗi trang. Khoá bằng `XlsxFeatureE2eTest`.
11. ✅ **Lề header/footer XLSX**: đo 12 biến thể bằng Excel — header/footer **không** đẩy vùng ô, nên bỏ qua `PageMargin.HEADER/FOOTER` là đúng; đã ghi rõ trong code và [ENGINEERING_NOTES.md](ENGINEERING_NOTES.md#excel) để khỏi "sửa" nhầm.
12. ✅ **Đoạn văn ẩn**: đoạn rỗng có dấu kết đoạn `w:vanish` bị Word nhập vào đoạn sau nên không chiếm dòng nào; mình vẽ một dòng trống. Đây là phần còn lại của 20.7pt trên trang 3 `DOCX-TPL-005` sau khi sửa B6. `DocxBlockLayouter` bỏ hẳn đoạn; khoá bằng `DocxHiddenParagraphE2eTest`. Sau hai mục này `KNOWN_OFFSETS` **rỗng**: cả 76 placeholder của bộ fixture nằm trong 2pt.

### Bước 4 — Chứng minh trên dữ liệu thật ✅ xong 22/09/2026 (chỉ trong pdf-maker)

| Mục | Trạng thái | Việc |
|---|---|---|
| F28 Bộ template thật | ✅ | Chốt 21/09/2026: bộ nghiệm thu trước mắt là các **file đang dùng thực tế** trong `D:\Workplace\TestFiles` (riêng tư, không commit) — ban đầu 33 file, nay **32 file (29 DOCX, 3 XLSX) → 44 tài liệu** sau khi `Task_Report_010726-280826.docx` rời khỏi thư mục. 5 file có placeholder (`gdk`, `gdk_01_2`, `guq_03`, `gxn`, `HD-CA`) đã có bản ẩn danh `DOCX-TPL-001…005` (khớp 1–1 danh sách placeholder); `BG_FPT…xlsx` là gốc của `XLSX-TPL-001`. 26 file còn lại không có placeholder (đa số là tài liệu đã điền giá trị) — dùng làm biến thể "đã điền" và để bắt mất nội dung/số trang. Không có bộ giá trị runtime riêng. Mở rộng sang toàn bộ template version trên MinIO/DB để sau |
| F30 Công cụ so sánh hàng loạt | ✅ | `CorpusComparisonReportTest` (quy trình E trong [FIDELITY_MEASUREMENT.md](FIDELITY_MEASUREMENT.md#corpus)): mỗi file có placeholder chạy 3 biến thể (gốc, tô sáng, đã điền — `WorkflowTemplateVariants` chép logic highlighter/renderer của workflow), so với PDF Word/Excel và PDF Gotenberg (`tools/export-gotenberg-reference.ps1`): số trang, placeholder, chữ thiếu (`TextCoverage`), warning bỏ nội dung, tần suất warning. Đã xuất đủ **44/44** reference bằng `gotenberg/gotenberg:8.34.0-libreoffice`; báo cáo nay có phân bố dịch chuyển cạnh trái/cạnh dưới đúng theo A4. Chốt `T = 6pt`: tự cập nhật được cụm dịch chuyển nhỏ 128/154 placeholder, còn `guq_03` (tối đa 13,1pt) và `HD-CA` (42,2pt) cần xác nhận |
| F31 Sửa theo tần suất | ✅ | Nghiệm thu 22/09/2026 (F31-CORPUS-ACCEPTANCE): đạt mọi ngưỡng bên dưới; ngoại lệ duy nhất là số trang `BACK THẬT…xlsx` 39/41, đã chứng minh là do môi trường tham chiếu (hệ số in hàng ở DPI 200%: thử với hệ số đó ra 41/41), không sửa hằng số (DECISION-009, mục 5). Cùng bước: chữ tràn qua ngắt trang cột và trang trắng trong lưới trang như Excel. Ứng viên (chỉ làm khi bộ file thật dùng tới): B9 ảnh nổi có wrap, ~~B10 nhiều cột~~ (✅ điền cột tuần tự, chưa cân cột), B11 footnote, B12 viền trang/số dòng, C15 header/footer XLSX, C16 rich text trong ô, C17 xoay chữ/conditional formatting/biểu đồ, E26 metadata + hyperlink bấm được, E27 PDF/A nếu bên ký số yêu cầu |
| C19 E2E DOCX tô sáng | ✅ | `DocxHighlightedTemplateE2eTest`: cả 5 `DOCX-TPL-*` tô vàng như `DocxTemplateHighlighter` (tách run + `w:highlight`), mọi hộp placeholder trùng bản không tô trong 0,01pt, nền vàng được vẽ |
| C20 E2E giá trị runtime | ✅ | `DocxRuntimeValuesE2eTest`: giá trị dài/nhiều dòng tiếng Việt ở thân bài (placeholder vắt qua 2 run), ô bảng, header, footer; không mất/dính chữ, không `?`, đẩy phần ký sang trang sau, header/footer có giá trị trên mọi trang. Phát hiện kèm: **xuống dòng trong `w:t`** (workflow ghi thẳng giá trị nhiều dòng vào `w:t`) Word vẽ thành một dấu cách, mình từng xoá như ký tự điều khiển → dính chữ ("Hà NộiChi nhánh"); đã sửa. Text box sau khi điền: đã khoá riêng ở `DocxTextBoxE2eTest` (placeholder trong text box) |

**Ngưỡng nghiệm thu trên bộ file thật (F28):** 100% file render không lỗi; 100% placeholder cùng trang và lệch ≤ 2pt (5 template có placeholder); cùng số trang với Word/Excel và không mất nội dung (cả bộ file); không còn warning thuộc loại bỏ nội dung.

**F30: baseline và hiện tại (font đóng gói, đủ PDF Word/Excel):**

| Tiêu chí | Baseline 21/09 (33 file → 45 tài liệu) | Hiện tại (32 file → 44 tài liệu) | Ngưỡng |
|---|---|---|---|
| Render không lỗi | 44 / 45 | **44 / 44** | ✅ |
| Cùng số trang với Word/Excel | 32 / 44 | **43 / 44** (`BACK THẬT…xlsx` 39/41 do môi trường tham chiếu; với hệ số in hàng của môi trường đó 41/41) | ✅ có điều kiện |
| Placeholder cùng trang và ≤ 2pt | 128 / 154 | **154 / 154** (lệch lớn nhất 1.1pt) | ✅ |
| Không thiếu ký tự nào của Word/Excel | 24 / 44 | **44 / 44** | ✅ |
| Không có warning bỏ nội dung | 38 / 44 | **44 / 44** | ✅ |

Số "hiện tại" lấy từ lần chạy `CorpusComparisonReportTest` đầy đủ ngày 22/09/2026 (F31-CORPUS-ACCEPTANCE), với đủ PDF Word/Excel và Gotenberg cho 44/44 tài liệu; placeholder lệch lớn nhất 1.1pt.

**So với preview Gotenberg cũ (21/09/2026, đủ 44/44 reference):** cả 154 placeholder đều còn nguyên và cùng trang. Dịch chuyển dùng cho A4 là `max(|dx|, |dy|)` trên cạnh trái/cạnh dưới: p50 0,8pt, p90 19,3pt, p95 21,3pt, tối đa 42,2pt; 128/154 nằm trong 6pt. Theo template: `gxn` 0,6pt, `gdk` 1,7pt, `gdk_01_2` 3,2pt, `Certificate_Flow_Design` 4,7pt, `guq_03` 13,1pt, `HD-CA` 42,2pt. Phân bố có khoảng trống rõ giữa 4,7 và 13,1pt, nên **ngưỡng migration `T = 6pt`**: tự tịnh tiến bốn template đầu khi các neo còn nhất quán trong 2pt; hai template sau bắt người dùng xác nhận.

5 template thật `gdk`, `gdk_01_2`, `guq_03`, `gxn` (bản gốc và tô sáng) đạt hết placeholder ≤ 2pt; tô sáng không làm lệch gì. Việc cho F31, xếp theo mức ảnh hưởng:

1. ✅ **Crash XLSX**: `eContract_Quotation…xlsx` — ô có ký tự tab → `No glyph for U+0009 in font LiberationSerif`. Đo bằng Excel: tab không chiếm chỗ khi vẽ → `XlsxRenderer` bỏ tab (`XlsxFeatureE2eTest.tabsInCellTextTakeNoRoom`). Sau sửa: render 45/45, cùng số trang 33/45, không thiếu ký tự 25/45, không warning bỏ nội dung 39/45 (file này 1/1 trang, 100% chữ).
2. **Placeholder lệch trên file thật**: ✅ `HD-CA.docx` `chuc_vu#1`, `nguoi_dai_dien_phap_luat#1` lệch dọc 20.7pt trang 3 — do widow/orphan control: Word mặc định bật và áp cả trong ô bảng, mình mặc định tắt (xem [ENGINEERING_NOTES](ENGINEERING_NOTES.md#quy-tắc-bố-cục-word-đo-từ-pdf-word-khoá-bằng-test)); sau sửa placeholder 132/154, cả 5 template thật đạt ≤ 2pt. ✅ `Certificate_Flow_Design.docx` — dòng ảnh inline bị nhân hệ số giãn dòng (sơ đồ 665pt tràn trang) và khoảng cách đoạn bị mang sang đầu trang; sau sửa **placeholder 154/154** (lệch lớn nhất 1.1pt). Trước đó: lệch 22–27pt từ trang 4, một placeholder sang trang khác.
3. **Sai số trang DOCX**: ✅ nhóm giấy đăng ký và `gxn-bidvNTB` — đoạn `sectPr` rỗng sau bảng vẫn chiếm một dòng (xem ENGINEERING_NOTES); sau sửa cùng số trang **39/45**, không thiếu ký tự 30/45. ✅ `YeuCauTamDung…` — cỡ chữ mặc định 10pt khi có `styles.xml`, nhãn bullet font không cài dùng font dấu đoạn (hết `?` cho `▪`). ✅ `hd-daukhi`/`hd-hkd`/`hd-jtk` (8/8 như Word): nhiều cột được dàn (B10, ngắt cột sang cột kế thay vì sang trang), ngắt trang trong ô bảng bị bỏ qua, font thiếu dùng `w:altName` ("Arial MT" → Arial), số đo Microsoft Sans Serif cho nhãn `□` → cùng số trang **42/44**. ✅ `hd_dongduong_cn` (10/10): đoạn `sectPr` rỗng không vừa cuối trang không mở trang trắng → cùng số trang **43/44**, mọi DOCX đã khớp Word. Còn: `BACK THẬT…xlsx`. (21/09/2026: `Task_Report_010726-280826.docx` đã rời khỏi TestFiles → bộ còn 32 file, 44 tài liệu.) Mô tả ban đầu: nhóm giấy đăng ký `gdk-hkd`, `gdk-pasona`, `gdk-phong cong chung so 1`, `giấy đk- JTK` và `gdk.docx` **bản đã điền** ra 1 trang, Word ra 2 (mất footer "Confidential 1/2, 2/2" của trang 2) — với bản điền đây là tài liệu đem ký; `hd-daukhi`/`hd-hkd`/`hd-jtk` (nhiều cột, `DOCX_COLUMNS_NOT_RENDERED`) 9 trang so với 8; `hd_dongduong_cn` 11/10; `YeuCauTamDung…` 2/1; `gxn-bidvNTB` 1/2.
4. **Chữ thiếu**: ✅ chữ "ti" mất khi trích — PDFBox tự áp ligature GSUB, nay tắt (không thiếu ký tự 33/44). ✅ `▪` (xem mục 3). ✅ Dòng chấm dẫn: tab `w:leader` nay được vẽ theo lưới của Word (xem ENGINEERING_NOTES), hết thiếu ở `gxn-bidvNTB`, `gxn-hkd`, `CSG_HĐ_2026_v2`, `hd-phong cong chung so 1`, `hd_dongduong_cn` → không thiếu ký tự **38/44**, placeholder vẫn 154/154. ✅ `☐ ☒`: font dự phòng theo glyph (Segoe UI Symbol nếu có, không thì DejaVu Sans đóng gói) thay cho `?` — hết `DOCX_MISSING_GLYPHS_REPLACED` ở `Huong_dan…`, `HĐ Cường Quốc` (không warning bỏ nội dung **41/44**). ✅ `PHẦN` in hoa: nhãn số theo `w:caps` của đoạn. ✅ Số trang footer `Huong_dan…`: field PAGE không có `separate` → không thiếu ký tự **40/44**. ✅ `HD-CA` — REF trỏ vào ô bảng: Word dán cả hàng ("Tổng cộng 1.375.000") thành bảng riêng trên lưới cột của bảng gốc; nay mình dựng đúng bảng đó (xem [ENGINEERING_NOTES](ENGINEERING_NOTES.md#ref-bang)) → HD-CA 100% chữ Word (cả `fp`/`f pt.` cũng hết), không thiếu ký tự **43/44**. ✅ `BACK THẬT…xlsx`: chữ tràn qua ngắt trang cột được in tiếp ở trang dải sau như Excel (mục 5) → **44/44**. Mô tả ban đầu: dòng chấm dẫn (tab leader) không có trong text (`gxn-bidvNTB`, `gxn-hkd`, `CSG_HĐ_2026_v2`, `hd-phong cong chung so 1`); chữ "ti" mất khi trích text (`crea on`, `cer ficates` — `Certificate_Flow_Design`, `Huong_dan…`), nguy hiểm nếu mã placeholder chứa "ti"; ký hiệu `▪ ☐ ☒ →` ra `?` (`DOCX_MISSING_GLYPHS_REPLACED`, 3 file).
5. ✅ **XLSX nhiều trang** `BACK THẬT THÁNG 4,5.xlsx`: ✅ ngày built-in 14 ra `6/4/2026`, số 0 kế toán ra "-", cột mặc định làm tròn 8px như ECMA-376. Trước bước này còn 57 trang so với 41. ✅ Đã chốt môi trường tham chiếu (Excel 16.0.14334, en-US, DPI hệ thống 200%, Microsoft Print to PDF 600 DPI A4; script xuất ghi kèm môi trường, xem [FIDELITY_MEASUREMENT](FIDELITY_MEASUREMENT.md#môi-trường-tham-chiếu-excel-chốt-21092026)) và xuất lại reference: vẫn 41 trang. DPI cửa sổ không ảnh hưởng. Nguyên nhân không phải DPI mà là sheet `EPAY` có `ht` **cũ**: số dòng wrap gần gấp đôi nội dung cần; các sheet khác, kể cả `FSMS` cùng file, lệch ≤ 2,6pt mỗi hàng. Ghi chiều cao Excel đã khớp vào bản sao thì pdf-maker ra 39/41. Quyết định: giữ `ht`, chỉ khớp lại hàng không `customHeight` lệch nội dung từ một dòng trở lên. ✅ Đã cài (F31-XLSX-STALE-ROW-HEIGHT): chiều cao dòng tính như GDI ở 192 DPI, khớp Excel đúng 103/106 hàng `EPAY`; không hàng nào của sheet/fixture khác bị khớp lại → **39/41 trang** (trước 57). Phần còn thiếu ~2 trang là hàng in cao hơn ở DPI hệ thống 200%, không phải `ht`. Khoá bằng `XLSX-ROWFIT-001` + `XlsxRowHeightFitE2eTest` (xem ENGINEERING_NOTES, Excel). ✅ Nghiệm thu (22/09/2026): `C26TAB`×104 hoá ra là **mất nội dung thật** — số hoá đơn tràn qua ngắt trang cột, Excel in phần còn lại ở đầu trang dải sau, mình cắt mất; nay vẽ như Excel (`XLSX-SPILL-001`) → 100% chữ Excel. Hai trang còn thiếu: (1) Excel in cả trang trắng trước trang cuối có nội dung (hàng tổng `G106` tạo dải hàng thứ 10 → trang 22 trắng, trang 32 chỉ có tổng) — đã cài như Excel (`XLSX-PAGEGRID-001`, người dùng chọn giống Excel kể cả khi ô lạc xa tạo nhiều trang trắng); (2) ở DPI hệ thống 200% Excel in hàng ~8,48 đơn vị/pt thay vì 8,072. Thử tạm hệ số 8,48 thì pdf-maker ra **41/41**, 40/41 trang cùng nội dung. Giữ 8,072 (mốc hiệu chỉnh `XLSX-TPL-001/002`), chấp nhận 39/41 là lệch môi trường (DECISION-009).
6. ✅ `DOCX_UNSUPPORTED_DRAWING` ở 3 hợp đồng (`CSG_HĐ_2026_v2`, `hd-phong cong chung so 1`, `hd_dongduong_cn`): ô tick là nhóm `wp:inline` chứa một hình vuông; nay chiếm chỗ trong dòng và được vẽ → không warning bỏ nội dung **44/44**.

### Bước 5 — Chạy bền trong JVM của workflow

| Mục | Trạng thái | Việc |
|---|---|---|
| D25 Font tất định | ✅ | Cấu hình production tất định: `systemFonts(false)`, `downloadFonts(false)`, `bundledFonts(true)`, không thư mục font — đúng cấu hình đã đo 154/154 placeholder. Kiểm kê font bộ file thật (22/09/2026, `CorpusFontInventoryReportTest` → `font-inventory.md`, 32 file): font không đóng gói gồm Times New Roman (30 file), Arial (18), Calibri (5), Microsoft Sans Serif (3) — cả bốn vẽ bằng Liberation/Carlito **cùng số đo**; không cùng số đo chỉ có Consolas (2 file, khối code → Liberation Mono), Aptos (1 file hướng dẫn, Word máy gốc cũng không có Aptos và vẽ Cambria), MS Gothic và Segoe UI Symbol (1 file, chỉ ô ☐☒ — vẽ bằng DejaVu Sans dự phòng) — không file nào có placeholder bị ảnh hưởng. Server **không cần cài font**. Khoá bằng `FontDeterminismE2eTest`: SHA-256 của 21 font đóng gói (đổi font giữa lúc tạo template và lúc ký là lệch ô ký) và mọi fixture chỉ cần font đóng gói hoặc font cùng số đo. Template mới dùng font khác thì chạy lại kiểm kê; font không có bản cùng số đo phải đóng gói qua `fontDirectories` |
| D21 Giới hạn tài nguyên | ✅ | Đo 22/09/2026 bằng `RenderResourceProfileReportTest` (`resource-profile.md`, renderer production DECISION-011, Java 21, 16 CPU): 32 file thật, 172 trang, **4,5 s CPU** đơn luồng; nặng nhất là 3 hợp đồng watermark `hd-daukhi`/`hd-hkd`/`hd-jtk` (~0,4 s, ~195 MB cấp phát, **heap tối thiểu 56 MB**), `BACK THẬT…xlsx` 39 trang 0,3 s. Cả corpus trên renderer dùng chung: 1/2/4/8 luồng → 6,7/14,2/23,0/28,8 render/s, p95 429/413/474/776 ms, heap tối thiểu 88/112/272/440 MB; riêng file nặng nhất 8 render đồng thời 392 MB (~50 MB mỗi render). Profile cuối sau D22 (DECISION-012..014, áp dụng ở A5): tối đa **4** render song song, **512 MB** heap render, timeout 60 s, `maxInputBytes` 15 MB, `maxXmlBytes` 2 MB, `maxPages` 300, `maxOutputBytes` 100 MB. |
| D22 File độc/hỏng | ✅ | `OoxmlHostileInputE2eTest` + `OoxmlInputFailureE2eTest` + `LargeHostileInputE2eTest`. XML lồng sâu → `DocumentSecurityException`; file có mật khẩu → `DocumentSecurityException`; sai đuôi nhận theo nội dung; zip bomb/DOCTYPE/gói hỏng bị chặn. Profile 4 render/JVM con `-Xmx512m`: ô lạc XFD1048576 dừng ở PAGES thay vì dựng lưới OOM; PNG/GIF/BMP quá 4096×4096 điểm bị chặn trước decode; XLSX Zip64/SXSSF đọc bằng Commons Compress. DECISION-013 thêm `maxXmlBytes` 2 MB và hạ `maxPages` 300: file sát giới hạn (DOCX chữ → PAGES 300, bảng 166 trang, XLSX 196 trang) chạy 4 đồng thời. DECISION-014 hạ `maxInputBytes` 15 MB: DOCX ảnh 15.020.971 byte render 4 đồng thời (chậm nhất 1,82 s), 19.526.592 byte → INPUT_BYTES trước parse (≤37 ms). `LargeInputProfileReportTest` không còn OOM. |
| D23 Tải và đa luồng | ✅ | Đã làm: (1) `ConcurrentRenderingE2eTest`: một renderer dùng chung, 8 luồng × 4 vòng × 7 template phải ra đúng hộp placeholder của lần render đơn luồng. (2) Hiệu năng ảnh: `PdfImages` ghi PNG có alpha thành RGB + soft mask nén thẳng, bỏ bước thử mọi bộ lọc PNG của `LosslessFactory` (watermark RGBA 987×1533 của `hd-daukhi`/`hd-hkd`/`hd-jtk` chiếm ~1,2/1,5 giây render); dùng cho DOCX/XLSX/PPTX; khoá bằng `PdfImagesTest`. (3) `DocxCanvas` cache ảnh theo nội dung thay vì theo identity mảng byte — POI trả bản sao mới mỗi lần nên watermark header bị nhúng lại ở mọi trang; khoá bằng `DocxOfficeFidelityE2eTest.headerPictureIsEmbeddedOnceForAllPages`. (4) Chạy lâu, đo 22/09/2026 bằng `LongRunPerformanceReportTest` (`long-run-performance.md`): 150 vòng cả corpus (4.800 render) trên một renderer dùng chung, 4 render đồng thời, `-Xmx512m` (DECISION-012) — heap còn giữ sau full GC cuối mỗi vòng 45,4 → 45,6 MB (+0,2 MB, min/max 45,2/45,6), **không rò rỉ**; 23 render/s, p50/p95 105/461 ms. Khoá trong `mvn test` bằng `RenderResourceProfileTest.sharedRendererRetainsNoHeapAcrossManyRounds` (60 vòng, 2 luồng, 128 MB, tăng < 2 MB). (5) p50/p95 một chuyển đổi so với Gotenberg 8.34.0 local (container dev của workflow, gọi `/forms/libreoffice/convert` không tuỳ chọn như workflow, mỗi file 3 lần): 1 yêu cầu đồng thời — pdf-maker **104/452 ms**, Gotenberg **728/2713 ms**; 4 đồng thời — pdf-maker **147/589 ms** (18,8/s), Gotenberg **3398/8081 ms** (1,0/s: LibreOffice xử lý tuần tự, yêu cầu xếp hàng) |

### Bước 6 — Phát hành thư viện

| Mục | Trạng thái | Việc |
|---|---|---|
| A2 Publish GitLab Package Registry | ✅ | `0.1.0` đã publish (từ `c6da908`). 22/09/2026: `pom.xml` nâng lên **`0.2.0`**, rồi **`0.2.1`** ở A7 (tách warning font cùng số đo) — bản chứa toàn bộ sửa bước 4–5 (F30/F31, D25, D21, D23, D22, A10); minor vì API thêm `RenderOptions.maxXmlBytes` / `Limit.XML_BYTES`. Cả ba profile (`mặc định`, `workflow-deps`, `workflow-deps-next`) xanh. `0.2.0` không publish (chỉ cài local). **`0.2.1` đã publish 22/09/2026** (parent, api, core) từ commit `7c01cac` bằng `mvnw -B deploy` (277 + 8 test xanh); đã kiểm tra bằng cách tải `fisca-pdf-maker-core:0.2.1` về local repo trống, jar api/core trùng SHA-256 với bản build |
| A10 Tương thích dependency thật | ✅ | 22/09/2026. `mvn dependency:list` của workflow cho thấy nó mediate commons khác build này (commons-lang3 3.20.0 so với 3.16.0), nên profile `workflow-deps` giờ ghim **toàn bộ** cây runtime chung với workflow đã commit (Spring Boot 3.5.16): POI 5.4.1, PDFBox 3.0.7, commons-compress 1.27.1, commons-io 2.18.0, commons-codec 1.18.0, commons-collections4 4.4, commons-lang3 3.20.0, commons-logging 1.3.5, log4j-api 2.24.3, xmlbeans 5.3.0 — 17/17 artifact khớp. Profile mới `workflow-deps-next` ghim cây của thay đổi Spring Boot 4.1.1 **chưa commit** của workflow (POI 5.5.1, PDFBox 3.0.8, commons-io 2.22.0, commons-codec 1.21.0, commons-logging 1.3.6, log4j-api 2.25.5…) — 17/17 khớp; khi workflow commit bản nâng cấp đó thì chuyển số sang `workflow-deps` và bỏ profile này. `WorkflowDependencyVersionsTest` kiểm từng class được nạp từ đúng jar/phiên bản pom truyền vào (đột biến commons-lang3 3.16.0 → fail). Cả ba profile xanh |

### Bước 7 — Tích hợp workflow-module một lần, không cờ ✅ xong 22/09/2026 (workflow `main` chưa push)

| Mục | Trạng thái | Việc |
|---|---|---|
| Mốc workflow (S4-WORKFLOW-BASELINE) | ✅ | 22/09/2026. Người dùng chốt mốc tích hợp là commit `9a0f7b1` ("before add pdf-maker") trên `main` của workflow-module — đã chứa nâng cấp Spring Boot 4.1.1, tách exception handler, `SignatureSlotRelocationPlanner` (A4); working tree sạch, trùng `origin/main`. Chính sách workflow: commit thẳng `main` theo từng step, **không push** khi chưa được yêu cầu. `0.2.0` (parent/api/core) cài vào `~/.m2` bằng `mvnw install -DskipTests`, **không publish**. Cây runtime workflow ở mốc này khớp profile **`workflow-deps-next`** (POI 5.5.1, PDFBox 3.0.8, commons-codec 1.21.0, commons-collections4 4.5.0, commons-compress 1.28.0, commons-io 2.22.0, commons-lang3 3.20.0, commons-logging 1.3.6, log4j-api 2.25.5, xmlbeans 5.3.0). Nền test workflow (`mvnw -B test`, Docker/Testcontainers chạy được): 378 test, 0 failure, **1 error có sẵn**, 0 skipped — `TemplateWorkflowPostmanSampleTest` thiếu `docs/postman/samples/TemplateWorkflowSample.docx` (file bị xoá ở commit `762ea7d`, không liên quan pdf-maker); A5–A8 không được thêm lỗi mới so với nền này |
| A5 `FiscaPdfConverter` | ✅ | 22/09/2026, workflow `32ed769` (main, chưa push). Dependency `vn.fisca:fisca-pdf-maker-core:0.2.0` từ `~/.m2`; cây runtime workflow không đổi ngoài 2 jar pdf-maker (vẫn khớp `workflow-deps-next`). `FiscaPdfConverter` là bean `PdfConverter` duy nhất (`FiscaPdfConverterConfiguration`; `GotenbergConfiguration` không còn là cấu hình Spring, code Gotenberg còn lại chờ A8): một renderer dùng chung chỉ font đóng gói (DECISION-011), semaphore công bằng `min(4, vCPU)` — chờ quá `timeout` thì `REMOTE_UNAVAILABLE` — và `RenderOptions` 60 s / 15 MB / 2 MB XML / 300 trang / 100 MB từ `workflow.converter.pdf-maker` (thiếu thuộc tính thì dùng đúng profile). `OutOfMemoryError` đi thẳng ra ngoài, permit vẫn trả. Tạm thời lỗi thư viện → `REMOTE_REJECTED` (vượt `OUTPUT_BYTES` → `OUTPUT_TOO_LARGE`), nguyên nhân giữ trong `cause`; A6 đổi `Reason`/HTTP. Warning render mới chỉ ghi log (mã warning), A7 đưa tới người dùng. `workflow.upload.max-file-size` 20 MB → **15 MB**. Test: `FiscaPdfConverterTest` 12/12 (DOCX/XLSX fixture ẩn danh cùng số trang reference, 4 giới hạn, semaphore, hết chỗ, OOM, cấu hình yml = profile), `TemplatePdfMakerPreviewIntegrationTest` 5/5 (upload → preview → `PdfPreviewAnalyzer` trên `DOCX-TPL-002`/`XLSX-TPL-002` chép vào `src/test/resources/pdf-maker-fixtures`: placeholder cùng trang, lề trái và baseline ≤ 2 pt so với Word/Excel; DOCX đúng 15 MB được nhận, 15 MB + 1 byte → 413 `FILE_TOO_LARGE`). `mvnw -B test` workflow: 395 test, 0 failure, chỉ 1 error có sẵn của nền |
| A6 Lỗi và HTTP | ✅ | 22/09/2026, workflow `aeae1e8` (main, chưa push). `PdfConversionException.Reason` chỉ còn `INVALID_INPUT` / `TIMEOUT` / `LIMIT_EXCEEDED` / `BUSY` / `RENDER_FAILED`. `FiscaPdfConverter`: `RenderTimeoutException` → TIMEOUT, `RenderLimitExceededException` → LIMIT_EXCEEDED (message tự soạn nêu giới hạn đã chạm, ví dụ "more than 300 pages"), `ImportException`/`DocumentSecurityException`/`UnsupportedFormatException` → INVALID_INPUT, lỗi thư viện khác → RENDER_FAILED, hết chỗ semaphore/interrupt → BUSY. `TemplateProcessingApiExceptionHandler` + `ApiErrorCode` mới: 422 `PDF_CONVERSION_INPUT_INVALID`, 413 `PDF_CONVERSION_LIMIT_EXCEEDED`, 504 `PDF_CONVERSION_TIMEOUT`, 503 `PDF_CONVERSION_BUSY`, 500 `PDF_CONVERSION_FAILED`; `docs/api-document.html` cập nhật (kèm upload 15 MB, sơ đồ tuần tự pdf-maker thay Gotenberg). Code Gotenberg còn lại (chờ A8) dùng Reason mới để còn biên dịch |
| A7 Warning tới người dùng | ✅ | 22/09/2026. `PdfConverter.convertWithWarnings` (default: không warning) trả PDF kèm warning; `TemplateCreationService` thêm warning của preview thường vào `warnings` của response dạng `"MÃ: mô tả"` (không lấy lại từ bản tô sáng). Luồng runtime preview gọi `convert`, warning chỉ ghi log. Thư viện **0.2.1** (cài `~/.m2`, chưa publish; người dùng chọn nâng patch) tách `*_METRIC_COMPATIBLE_FONT_SUBSTITUTED` (Times New Roman → Liberation Serif, Arial → Liberation Sans, Calibri → Carlito…: cùng số đo, workflow chỉ log INFO, không trả người dùng) khỏi `*_FONT_SUBSTITUTED` (thay thế thật, trả người dùng); câu chữ chỉ nêu nguồn đã tra ("not found in the library" khi production tắt font máy và Google Fonts). Test: tạo template từ `DOCX-TPL-002` bật đánh số dòng trả `DOCX_LINE_NUMBERS_NOT_RENDERED` trong response, không có warning cùng số đo. `mvnw -B test` workflow: 411 test, 0 failure, chỉ 1 error có sẵn của nền; pdf-maker 298 test xanh cả ba profile |
| A4 Chuyển đổi template cũ | ✅ | 22/09/2026, workflow `ad241f2` (main, chưa push). `SignatureSlotMigrationService` (`template/application/signatureslot`) render lại mọi version còn preview LibreOffice bằng `PdfConverter` (pdf-maker), đọc placeholder bằng `PdfPreviewAnalyzer`, gọi `SignatureSlotRelocationPlanner` với **T = 6pt** từ `workflow.template.signature-slot-migration.max-shift` (ba neo nhất quán trong 2pt giữ nguyên). **Tất cả hoặc không** (người dùng chốt 22/09/2026): mọi ô ký tự tịnh tiến được thì thay cùng lúc preview, highlight (render lại bằng pdf-maker), `template_preview_page`, `TemplateVariableBox` và toạ độ ô ký → `MIGRATED`; chỉ cần một ô cần xác nhận thì cả version giữ nguyên preview LibreOffice → `NEEDS_REVIEW`. Version đã publish cập nhật bằng SQL (`SignatureSlotMigrationStore`), entity vẫn bất biến; bảng `tmpl.template_preview_migration` (Flyway `V2`) ghi trạng thái, T, khoá/hash preview cũ–mới, trang và hộp placeholder cũ, toạ độ ô ký cũ/mới/độ dịch/lý do từng ô, và cho `revert` (→ `REVERTED`). PDF LibreOffice giữ nguyên khoá cũ; bản pdf-maker ghi ở `templates/{id}/v{n}/pdf-maker/{migrationId}/`. Lỗi render/dữ liệu → `FAILED`, lần chạy sau thử lại; `NEEDS_REVIEW`/`MIGRATED`/`REVERTED` không chạy lại. Runtime preview và `WorkflowSignatureSlot` không đụng tới. Chạy lúc khởi động (`SignatureSlotMigrationRunner`) khi `WORKFLOW_SIGNATURE_SLOT_MIGRATION_ENABLED=true` (mặc định tắt; bật cho lần deploy đầu dùng pdf-maker). Test `SignatureSlotMigrationIntegrationTest` 5/5 trên `DOCX-TPL-001/003/005` ẩn danh kèm `libreoffice.pdf` xuất bằng Gotenberg 8.34.0 từ chính bản ẩn danh: gdk (version PUBLISHED) tự chuyển và hoàn tác được, guq_03 và HD-CA bị đánh dấu không đổi gì (HD-CA: ô trang 1 tịnh tiến được vẫn giữ nguyên), lỗi rồi thử lại. **Xác nhận thủ công trên file thật** (`D:\Workplace\TestFiles` so với PDF Gotenberg của F30, ô ký thử đặt ngay dưới từng placeholder, không commit): `guq_03` — ô cạnh `ngay/thang/nam/ten_ca_nhan#2` `SHIFT_TOO_LARGE` → cả version `NEEDS_REVIEW`; `HD-CA` — trang 1–2 `INCONSISTENT_SHIFT`, trang 3 `SHIFT_TOO_LARGE` → `NEEDS_REVIEW`; `gdk`, `gdk_01_2`, `gxn`, `Certificate_Flow_Design` mọi ô `SMALL_SHIFT` (lớn nhất 4,66pt) → `MIGRATED`. `mvnw -B test` workflow: 416 test, 0 failure, chỉ 1 error có sẵn của nền. Chi tiết quy tắc: [Quyết định A4](#quyết-định-21092026-a4-tự-cập-nhật-ô-ký-khi-lệch-nhỏ) |
| A8 Gỡ Gotenberg | ✅ | 22/09/2026, workflow `50153bc` (main, chưa push). Xoá `GotenbergConfiguration`, `GotenbergProperties`, `GotenbergPdfConverter`, `GotenbergPdfConverterTest`, `GotenbergPdfConverterIntegrationTest` (container `gotenberg/gotenberg`), `workflow.converter.gotenberg` trong `workflow.yml`, `WORKFLOW_GOTENBERG_URL` trong `.env.example`, `remoteStatus` của `PdfConversionException` (chỉ Gotenberg dùng). Không có dependency nào chỉ Gotenberg dùng: `spring-boot-starter-restclient` còn phục vụ `CorrelationIdConfig`. README (bỏ yêu cầu Gotenberg, ghi pdf-maker trong JVM từ `~/.m2`), Postman và comment code cập nhật; `docs/api-document.html` đã sạch từ A6. `PdfConverter` duy nhất là `FiscaPdfConverter`, không cờ/fallback/shadow. Test luồng thật không mock converter: `TemplatePdfMakerPreviewIntegrationTest.signaturePlanLandsOnThePlaceholderOfTheRenderedDocument` — upload `DOCX-TPL-002` ẩn danh → preview → ô ký đặt đúng hộp placeholder → publish → runtime preview (các biến khác nhận lại chữ placeholder, biến neo nhận `ZQXW`) → yêu cầu ký → `signature-plan`; tài liệu ký cùng số trang, ô ký cùng trang, lề trái và baseline của chữ thay placeholder ≤ 2 pt (đột biến x + 0,01 → fail). Test unit giữ mock `PdfConverter` là có chủ đích; `FiscaPdfConverterTest` là test unit của converter thật. `grep -ri gotenberg` trên `src/`, `pom.xml`, README, `.env.example`, `postman/`, `docs/` chỉ còn ghi chú lịch sử có chủ đích: preview cũ là PDF LibreOffice/Gotenberg (`SignatureSlotRelocationPlanner`, Flyway `V2` — đã áp dụng nên không sửa, `SignatureSlotMigrationIntegrationTest`, nguồn gốc `libreoffice.pdf` trong `pdf-maker-fixtures/README.md`). `mvnw -B test` workflow: 412 test, 0 failure, chỉ 1 error có sẵn của nền (`TemplateWorkflowPostmanSampleTest`); 416 − 5 test Gotenberg + 1 test luồng mới. Container Gotenberg ở hạ tầng nằm ngoài task (DECISION-015) |

#### Quyết định 21/09/2026 (A4): tự cập nhật ô ký khi lệch nhỏ

Trong workflow-module, ô ký (`TemplateSignatureSlot`, `placementMode = COORDINATE`) là hình chữ nhật người dùng tự vẽ trên preview, lưu toạ độ chuẩn hoá theo trang, **không gắn với placeholder nào**. Thứ duy nhất đo được độ trôi là hộp placeholder (`TemplateVariableBox`) đã lưu từ bản LibreOffice. Vì vậy job A4, với mỗi template version đang dùng:

1. Render lại bằng pdf-maker, chạy `PdfPreviewAnalyzer` ra hộp placeholder mới; ghép cũ–mới theo (field, `occurrenceIndex`).
2. Với mỗi ô ký, lấy placeholder **neo**: các placeholder cùng trang với ô ký, gần ô ký nhất.
3. **Lệch nhỏ → tự cập nhật**, khi đủ cả:
   - mọi placeholder của trang đó vẫn ở cùng trang, không thiếu không thừa;
   - dịch chuyển của placeholder neo ≤ ngưỡng `T`, và các placeholder neo dịch chuyển nhất quán (chênh nhau ≤ 2pt) để phép tịnh tiến có nghĩa;
   - ô ký sau khi tịnh tiến vẫn nằm trong trang.

   Cập nhật = tịnh tiến `x`, `y` của ô ký đúng bằng dịch chuyển của neo, giữ `width`/`height`.
4. Ngược lại (khác trang, lệch > `T`, dịch chuyển không nhất quán, trang không có placeholder nào để neo) → **không sửa**, đánh dấu version cần người dùng xác nhận lại.

Lõi quyết định `SignatureSlotRelocationPlanner` (21/09/2026, commit cùng mốc `9a0f7b1`) cùng `SignatureSlotGeometry`, `SignatureSlotRelocation` và `SignatureSlotRelocationPlannerTest` (15 test). Chi tiết đã chốt trong code:

- Neo = **3** placeholder gần ô ký nhất (khoảng hở giữa hai hình chữ nhật, theo điểm PDF); ô ký tịnh tiến theo neo gần nhất.
- Độ dịch đo ở **lề trái và cạnh dưới** hộp placeholder: cạnh trên phụ thuộc cách từng engine tính chiều cao font (xem FontBBox kiểu Word ở bước 3).
- Toạ độ đổi ra điểm theo kích thước trang lưu trong `template_preview_page`; trang đổi khổ (chênh > 0.5pt) hoặc đổi hướng xoay → đánh dấu. Kích thước ô ký giữ theo điểm PDF, nên giá trị chuẩn hoá có thể đổi chút khi khổ trang pdf-maker lệch LibreOffice dưới 0,5pt.
- Ngưỡng `T` là tham số khởi tạo; **giá trị production 6pt** (F30, DECISION-005) đặt ở `workflow.template.signature-slot-migration.max-shift`. Không tăng ngưỡng để cố tự động hoá `guq_03`/`HD-CA`.

Job (A4, xong 22/09/2026, xem bảng trên) đã giải quyết các việc còn mở: truyền T = 6pt từ cấu hình; version vừa có ô tự cập nhật vừa có ô bị đánh dấu thì **giữ nguyên cả version** (người dùng chọn); version đã publish đi qua thao tác migration riêng bằng SQL, ghi toạ độ cũ/mới để kiểm tra và hoàn tác.

Đã chốt cùng ngày: job **thay PDF preview của template và `TemplateVariableBox` bằng bản pdf-maker**, nếu không ô ký mới sẽ lệch so với preview người dùng nhìn thấy. Bản LibreOffice cũ giữ lại làm lưu trữ. Runtime preview đã consume (tài liệu đem ký, `WorkflowSignatureSlot`) **không đụng tới**.

### Bước 8 — Chuyển sang dùng thật (ngoài task, DECISION-015)

Người dùng chốt 22/09/2026: task kết thúc sau bước 7. Publish thư viện (bước 6), staging, production, gỡ container Gotenberg ở hạ tầng và push cả hai repo **nằm ngoài task**, làm riêng khi người dùng yêu cầu.

| Mục | Trạng thái | Việc |
|---|---|---|
| D24 Staging | ⏸ ngoài task | Deploy staging, chạy lại toàn bộ bộ template qua API; theo dõi thời gian render, lỗi, heap; đo lại profile DECISION-012..014 trên node thật |
| A9 Production và gỡ hạ tầng | ⏸ ngoài task | Lên production với `WORKFLOW_SIGNATURE_SLOT_MIGRATION_ENABLED=true` cho lần deploy đầu (A4); gỡ container Gotenberg sau khoảng quan sát. Rollback = deploy lại bản workflow cũ |

### Việc tiếp theo (ngoài task, chỉ khi người dùng yêu cầu)

1. Push `main` của pdf-maker và workflow-module.
2. Staging → production → gỡ container Gotenberg (bước 8).
3. (Tuỳ chọn, nếu cần số trang XLSX khớp tuyệt đối) hiệu chỉnh lưới in XLSX theo một môi trường Excel duy nhất: xuất lại mọi reference XLSX ở cùng DPI hệ thống rồi đo lại hệ số hàng/cột (DECISION-009).

## 3. Lịch sử

- 16/09/2026 — CODE-01..05 (MVP): DOCX → XLSX → PPTX qua cùng `DocumentRenderer`, consumer test chỉ dùng API public.
- 17/09/2026 — CODE-06 fidelity theo file thật: engine DOCX viết lại (styles, paragraph/block/table layouter, page composer), quy tắc layout Word đo từ PDF Word; giới hạn an toàn `RenderOptions` (timeout, kích thước, số trang); chuỗi tra font thư viện → máy → Google Fonts → gần nhất.
- 17/09/2026 — Đánh giá khả năng thay Gotenberg, bước 1 và bước 2 ở trên.
- 19/09/2026 — E25 và B8: chuẩn hoá NFC trước khi vẽ; text box, nhóm và shape tô ảnh của DrawingML được vẽ thay vì bỏ qua, nên placeholder trong text box không còn mất.
- 18/09/2026 — C13: đo lưới in của Excel bằng probe workbook (xem [FIDELITY_MEASUREMENT.md](FIDELITY_MEASUREMENT.md#probe)) rồi sửa `XlsxRenderer`; placeholder của cả hai fixture XLSX vào trong 2pt (trước là 10–47pt).
- 20/09/2026 — bước 3: bỏ chặn "Zip bomb" của POI; tính lại công thức XLSX theo cờ của workbook; FontBBox kiểu Word cho font nhúng; A4 cho sheet không khai khổ giấy; E2E cho file đã tô sáng; B7 viền bảng của REF bookmark.
- 20/09/2026 — **hết bước 3**: B6 ngắt dòng JUSTIFY giải xong bằng probe quét lề phải (1.663 đoạn Word xuất), cộng lỗi đoạn văn ẩn `w:vanish`; `KNOWN_OFFSETS` rỗng.
- 21/09/2026 — Quyết định bỏ hẳn Gotenberg, không fallback/shadow; lộ trình viết lại thành bước 4–8 (chứng minh trên dữ liệu thật → chạy bền → phát hành → tích hợp → chuyển sang dùng thật).
- 21/09/2026 — A4: chốt tự cập nhật ô ký của template cũ khi lệch nhỏ, neo theo placeholder cùng trang; preview template và hộp placeholder thay bằng bản pdf-maker. Planner viết trong workflow-module, chưa commit.
- 21/09/2026 — A2: publish `0.1.0`. F28: chốt bộ file thật trong TestFiles. F30: báo cáo so sánh hàng loạt.
- 21/09/2026 — F31: placeholder 128 → 154/154, cùng số trang 32 → 43/44, không thiếu ký tự 24 → 40/44, không warning bỏ nội dung 38 → 44/44 (widow/orphan, ảnh inline, đoạn `sectPr`, cỡ chữ mặc định, ligature, tab leader, font dự phòng ký hiệu, shape `wp:inline`, nhiều cột, ngày/kế toán XLSX). C19, C20: E2E DOCX tô sáng và đã điền. D22: XML lồng sâu, file có mật khẩu.
- 22/09/2026 — D22 theo profile production: ô lạc XFD1048576, bom điểm ảnh, XLSX Zip64 (SXSSF) không còn OOM/bị từ chối; đo thấy file lớn trong giới hạn DECISION-012 vẫn OOM với 4 render đồng thời (chờ quyết định).
- 22/09/2026 — D22/DECISION-013: `maxXmlBytes` 2 MB (option mới) và `maxPages` 300 cho production; file chữ/bảng lớn bị từ chối trước khi parse, file sát giới hạn vừa 4 render trong 512 MB.
- 22/09/2026 — D22/DECISION-014: `maxInputBytes` production 15 MB; DOCX ảnh ngay dưới ngưỡng chạy 4 đồng thời trong 512 MB, file trên ngưỡng bị INPUT_BYTES trước parse; bảng file lớn không còn OOM. Bước 5 hoàn tất.
- 22/09/2026 — A10: profile `workflow-deps` ghim toàn bộ cây runtime workflow; A2: nâng phiên bản lên `0.2.0` (chưa publish).
- 22/09/2026 — A6/A7: lỗi chuyển đổi có HTTP/mã riêng theo `Reason`; warning render tới người tạo template; `0.2.1` tách warning font cùng số đo và bỏ "Google Fonts" khỏi câu chữ khi tắt tải.
- 21/09/2026 — D23/D25: test render đa luồng với font đóng gói; nhúng ảnh PNG có alpha nhanh hơn; watermark header nhúng một lần.
- 21/09/2026 — F30: xuất đủ 44/44 PDF Gotenberg 8.34.0, thêm thống kê dịch chuyển phục vụ A4; chốt `T = 6pt` từ khoảng trống 4,7→13,1pt trong phân bố corpus.
- 21/09/2026 — F31: REF trỏ bookmark bọc ô bảng được dán thành bảng gồm cả hàng như Word (HD-CA "Tổng cộng 1.375.000"); không thiếu ký tự 40 → 43/44, placeholder vẫn 154/154.
- 22/09/2026 — F31: hàng XLSX không `customHeight` có `ht` cũ (lệch nội dung từ một dòng) được khớp lại theo chiều cao dòng Excel; `BACK THẬT…xlsx` 57 → 39/41 trang, placeholder vẫn 154/154. Fixture `XLSX-ROWFIT-001`.
- 22/09/2026 — **Nghiệm thu corpus F31**: render 44/44, placeholder 154/154 (≤ 1.1pt), không thiếu ký tự 43 → **44/44**, không warning bỏ nội dung 44/44, cùng số trang 43/44 (`BACK THẬT` 39/41 do môi trường tham chiếu, DECISION-009). Sửa kèm: chữ XLSX tràn qua ngắt trang cột in tiếp ở trang sau (`XLSX-SPILL-001`); trang trắng trong lưới trang in như Excel (`XLSX-PAGEGRID-001`).
- 22/09/2026 — **Hết bước 7**, A8: gỡ toàn bộ code/cấu hình/test Gotenberg khỏi workflow (`50153bc`); test luồng thật upload → preview → kế hoạch ký với fixture ẩn danh, ô ký trùng chữ thay placeholder ≤ 2 pt. Publish, staging, production, gỡ container Gotenberg nằm ngoài task (DECISION-015).

## 4. Nguyên tắc

- Mỗi thay đổi có code production hoặc công cụ đo kèm test; `mvn test` xanh trước khi commit.
- Sửa lệch fidelity: thêm/dùng fixture tái hiện → test đỏ → sửa → xoá mục trong `KNOWN_OFFSETS`.
- Không đo trên file thật trong repo; file thật chỉ ở máy người dùng (xem [FIDELITY_MEASUREMENT.md](FIDELITY_MEASUREMENT.md)).
- Chưa làm: HTML, XLS, CSV, Spring auto-configuration, CI/release pipeline, abstraction không phục vụ việc thay Gotenberg.
- 22/09/2026 — D25: kiểm kê font bộ file thật; chỉ font đóng gói là đủ (4 family Office thường gặp đều có bản cùng số đo), khoá SHA-256 font đóng gói và font của fixture bằng `FontDeterminismE2eTest`.
- 22/09/2026 — D21: đo CPU/heap corpus thật bằng JVM con tìm `-Xmx` tối thiểu; chốt 4 render song song, 512 MB heap cho render, timeout 60 s, đầu vào 20 MB, 1000 trang, đầu ra 100 MB.
- 22/09/2026 — D23: chạy lâu 4.800 render corpus thật trên renderer dùng chung trong giới hạn production, heap giữ lại sau GC phẳng (+0,2 MB); p50/p95 pdf-maker 104/452 ms so với Gotenberg 728/2713 ms (4 đồng thời: 147/589 so với 3398/8081 ms).
- 22/09/2026 — A4: job chuyển template cũ sang pdf-maker trong workflow (`ad241f2`), T = 6pt, tất cả hoặc không theo version (người dùng chốt), bảng `template_preview_migration` ghi toạ độ cũ/mới và hoàn tác; `guq_03`, `HD-CA` bị đánh dấu cả trên fixture ẩn danh lẫn file thật, 4 template còn lại tự chuyển.
- 22/09/2026 — A2: publish `0.2.1` lên GitLab Package Registry (project `86560954`) từ `7c01cac`; workflow không còn cần `mvnw install` pdf-maker.
- 06/10/2026 — Nền móng thay PDFBox, phase 1 (nằm ngoài lộ trình Gotenberg, PDFBox vẫn là backend mặc định): thêm 4 module `fisca-pdf-core` (object model), `fisca-pdf-backend-api` (`PdfBackend`/`PdfCanvas`…), `fisca-pdf-writer` (serializer, xref, content stream, `FiscaPdfBackend`, không PDFBox/FontBox), `fisca-pdf-backend-pdfbox` (`PdfBoxBackend`), và `PdfBackendFactory` trong core (mặc định `PDFBOX`). **Chưa nối** `DocxPageComposer`/`XlsxRenderer`/`PptxRenderer` vào abstraction: chúng còn dùng thẳng `PDDocument`/`PDPageContentStream`/`PDType0Font`, vì font (đo advance, glyph fallback, embed) gắn với `PDType0Font` — cần Font Engine trước. Fisca backend mới có font standard-14 (WinAnsi), ảnh RGB, path, transform.
- 06/10/2026 — Font Engine phase 1: module `fisca-font-engine` (chỉ JDK, không PDFBox/FontBox/POI/AWT) đọc TrueType: SFNT directory, head, maxp, hhea, hmtx, cmap (format 4 và 12, chọn subtable theo ưu tiên), name, OS/2, loca, glyf header; `FontFace`/`TrueTypeFontFace`, `TextMeasurer`, `FontFaces.load`. Đối chiếu FontBox (test scope) trên 8 font đóng gói: toàn bộ code point U+0000–U+10FFFF, advance/LSB và bounds mọi glyph khớp. Chưa nối vào writer/renderer; chưa có subsetting, Type0/CIDFont, ToUnicode, kerning/GSUB/GPOS, CFF, collection.
- 06/10/2026 — Font Engine phase 2A: `fisca-pdf-writer` phụ thuộc `fisca-font-engine` và nhúng nguyên font TrueType thành Type0/CIDFontType2 (CIDToGIDMap, W/DW, FontDescriptor, FontFile2, ToUnicode); `PdfDocumentHandle.embedTrueTypeFont`, `MissingGlyphException`. PDFBox đọc lại và trích đúng tiếng Việt; font dùng lại giữa các trang, nhiều font cùng tài liệu. Chưa subset (phase 2B) và renderer vẫn dùng PDFBox.
- 06/10/2026 — Font Engine phase 2B: subset TrueType trong `fisca-font-engine` (`vn.fisca.font.subset.TrueTypeSubsetter`): đóng bao composite glyph, đánh số lại GID, dựng lại glyf/loca/hmtx/cmap/name/post, sửa head/hhea/maxp/OS/2, checksum và `checkSumAdjustment`. Writer subset lúc `write` từ glyph của mọi CID đã gán; `CIDToGIDMap` trỏ GID mới, `BaseFont`/`FontName` = `ABCDEF+Tên` (tag tất định từ SHA-256). PDF tiếng Việt ngắn nhỏ hơn bản nhúng nguyên font ~20 lần (10 KB so với ~215 KB). Giới hạn còn lại: chỉ glyf TrueType (không CFF/TTC/WOFF/biến thiên), không giữ GSUB/GPOS/kern, một font nhúng hai lần vẫn thành hai object. Renderer chưa chuyển (phase 3).

## Phase 3A — DOCX renderer migration (06/10/2026)

Trạng thái: ✅ hoàn thành renderer/font/canvas/image bridge; bảng verification và số đo đầy đủ ở
[PHASE3A_DOCX_BACKEND.md](PHASE3A_DOCX_BACKEND.md). DOCX đi qua cùng layout tới PDFBox/Fisca,
PDFBOX vẫn mặc định; không fallback backend. XLSX/PPTX chưa migrate.

- FontFace/TextMeasurer.pdfAdvance đo chữ và kiểm tra glyph, giữ cách làm tròn 1/1000 em của layout cũ.
- PdfCanvas có Bézier/closePath/fillAndStroke/character spacing; TransformMatrix/PdfColor không lộ kiểu thư viện.
- Font resource cache theo bytes trong document; FontProgram cache parsed face, không chia sẻ PDF handle giữa document.
- PNG alpha có SMask, JPEG RGB/gray giữ original bytes; ảnh được nén theo hàng và cache theo content.
- Frozen baseline tại production commit 5c1cee4: 8 DOCX, 34 trang; cả hai backend cùng số trang/khổ giấy/text,
  **0 pixel khác biệt ở 96 DPI**, gồm bảng, header/footer, ảnh và tài liệu 13 trang.
- Architecture guard khóa toàn bộ DOCX classes và font/image bridge khỏi raw PDFBox/FontBox.
- Giới hạn TTC giữ ngoài phase: DOCX báo font substitution nếu gặp collection face; nhánh TTC legacy XLSX/PPTX còn trong adapter.

Next phase **chỉ đề xuất**: 3B XLSX, sau đó 3C PPTX. Sau 3C mới đánh giá bỏ PDFBox production runtime.
Không push, publish hoặc sửa workflow-module trong phase này.

Verification cuối: `.\mvnw.cmd test`, `clean test -Pworkflow-deps`, `clean test -Pworkflow-deps-next` đều 459 tests (453 pass, 6 báo cáo opt-in skip), 0 failure/error. Lần `clean test` mặc định trước hai test bổ sung cũng xanh (457 tests).


## Phase 3B — XLSX renderer migration (06/10/2026)

Trạng thái: ✅ hoàn thành; số đo và bảng verification ở [PHASE3B_XLSX_BACKEND.md](PHASE3B_XLSX_BACKEND.md).
`XlsxRenderer` vẽ qua `PdfBackend` (PDFBox hoặc Fisca) với cùng bố cục spreadsheet; PDFBOX vẫn mặc định, không fallback.
PPTX đi đường PDFBox cũ cho tới phase 3C (đã xong, xem dưới).

- `PdfCanvas` có thêm `clip()` và `setLineDash()` (cả hai backend, có test mức backend); không có API riêng cho Excel.
- Chiều rộng chữ = `TextMeasurer.pdfAdvance` (giữ làm tròn `/W`), chiều cao dòng/ascent/capHeight/win metrics tính từ `FontFace`
  theo quy tắc FontDescriptor của PDFBox; test so exact với PDFBox trên 21 font.
- Frozen baseline `fixtures/backend-baseline/xlsx` từ `72c21c6`: 18 workbook (6 corpus + 12 fixture tính năng), 53 trang;
  cả hai backend khớp số trang/khổ giấy/text/warning và **0 pixel khác biệt** ở 96 DPI (106 lượt trang).
- Ảnh dùng `RenderImages` và cache theo nội dung trong document (cùng ảnh vẽ nhiều lần là một XObject).
- Architecture guard ngược: ngoài `PptxRenderer`, `PdfFontKit`, `PdfImages` không file nào trong core được import PDFBox/FontBox.
- Giới hạn: TTC trên XLSX (đường PDFBox mặc định) nay thay bằng font mặc định + `XLSX_FONT_SUBSTITUTED`, như DOCX ở 3A.

Next phase **chỉ đề xuất**: 3C PPTX (opacity/ExtGState, transform hình, xoay, nhóm). Sau 3C mới đánh giá bỏ PDFBox production runtime.
Không push, publish hoặc sửa workflow-module trong phase này.

## Phase 3C — PPTX renderer migration (06/10/2026)

Trạng thái: ✅ hoàn thành; số đo và bảng verification ở [PHASE3C_PPTX_BACKEND.md](PHASE3C_PPTX_BACKEND.md).
`PptxRenderer` vẽ qua `PdfBackend` (PDFBox hoặc Fisca) với cùng bố cục slide; PDFBOX vẫn mặc định, không fallback.
**Không còn renderer DOCX/XLSX/PPTX nào, và không class nào trong `fisca-pdf-maker-core` main, import PDFBox/FontBox**;
`PdfFontKit` và `PdfImages` đã xoá. PDFBox/FontBox production chỉ còn ở `fisca-pdf-backend-pdfbox`.

- `PdfCanvas` có thêm `fillEvenOdd`, `setLineCap`, `setLineJoin`, `setFillAlpha`, `setStrokeAlpha`, `drawImage(PdfImage, TransformMatrix)`.
  Alpha = ExtGState `/ca` / `/CA` cache theo document, tên `/GSn` theo thứ tự dùng đầu tiên mỗi trang; ngoài [0,1] bị từ chối, không clamp.
- Ma trận: `TransformMatrix.multiply` theo đúng thứ tự `Matrix` của PDFBox (so từng thành phần trong test, 28 tổ hợp xoay/lật + nhóm + chuỗi 4 cấp).
- Frozen oracle `fixtures/backend-baseline/pptx` từ `3748844`: 17 deck (corpus + 16 fixture: opacity, transform, nhóm lồng, ảnh, bảng, stress cache), 24 trang;
  cả hai backend khớp số trang/khổ trang/text/warning, tối đa 0,0012% pixel khác ở 96 DPI (45/48 lượt trang-backend **0 pixel**).
- Giới hạn: TTC trên PPTX nay thay bằng font mặc định + `PPTX_FONT_SUBSTITUTED` (như DOCX/XLSX). Core vẫn khai báo `pdfbox`/`fontbox` trực tiếp và gọi `PdfBoxBackend`, `InstalledFontDiscovery`.

Next phase **chỉ đề xuất**: Phase 4 — PDFBox runtime removal readiness audit (cây dependency production, caller còn lại, chiến lược backend mặc định,
test dùng PDFBox chỉ làm oracle, `InstalledFontDiscovery`, TTC, tương thích API, có thể làm `fisca-pdf-backend-pdfbox` optional hay đổi mặc định sang FISCA không).
Không push, publish hoặc sửa workflow-module trong phase này.

## Phase 4 — PDFBox runtime removal readiness audit (06/10/2026)

Trạng thái: ✅ hoàn thành; báo cáo đầy đủ ở [PHASE4_PDFBOX_REMOVAL_AUDIT.md](PHASE4_PDFBOX_REMOVAL_AUDIT.md). Verdict: **READY WITH BLOCKERS**.
Foundation nhỏ đã làm: SPI `PdfBackendProvider`/`PdfBackends` (core không còn import adapter), `InstalledFontScanners` + `TrueTypeInstalledFontScanner`
(font-engine, parity với FontBox trên font Windows của máy), module `fisca-pdf-maker-fisca-only-test` chạy DOCX/XLSX/PPTX không PDFBox/FontBox/adapter. Mặc định vẫn `PDFBOX`.
Blocker còn lại: TTC discovery awareness (họ chia đôi TTC/TTF như Cambria rơi im lặng khi không có adapter), đổi mặc định rồi mới gỡ adapter khỏi core.

Next phase **chỉ đề xuất**: Phase 5 — TTC awareness, đổi mặc định sang `FISCA`, gỡ adapter khỏi dependency compile của core, release notes.

## Phase 5 — PDFBox thành tuỳ chọn ở production (07/10/2026)

Trạng thái: ✅ hoàn thành; báo cáo ở [PHASE5_PDFBOX_OPTIONAL.md](PHASE5_PDFBOX_OPTIONAL.md). Verdict: **SUCCESS** — PDFBox không còn là dependency production bắt buộc (vẫn còn ở adapter tuỳ chọn và làm oracle test).
Đã làm: TTC discovery (không FontBox, không render TTC), sửa Cambria rơi im lặng sang Italic, mặc định `FISCA`, adapter/pdfbox/fontbox chuyển `scope=test` ở core, enforcer guard, module `pdfbox-consumer-test`, test tải/đồng thời/heap giới hạn cho Fisca.
Next phase **chỉ đề xuất**: Phase 6 — Fisca PDF Engine Expansion (PDF reader + manipulation core trước).

## Phase 6A — PDF Reader foundation (07/10/2026)

Trạng thái: ✅ hoàn thành; báo cáo ở [PHASE6A_PDF_READER.md](PHASE6A_PDF_READER.md). Module mới `fisca-pdf-reader` (production chỉ phụ thuộc `fisca-pdf-core`, không PDFBox).
Đọc classic xref, xref stream, object stream, hybrid, incremental `/Prev`, Flate + predictor PNG, catalog, page tree (kế thừa MediaBox/CropBox/Rotate/Resources), content stream/resources, metadata, `/ID`; từ chối `/Encrypt`; filter khác Flate báo lỗi rõ. Không đổi đường DOCX/XLSX/PPTX → PDF.
Next phase **chỉ đề xuất**: 6B — page manipulation (copy object, extract/reorder/delete, merge, split, save).

## Phase 6B — PDF page manipulation (07/10/2026)

Trạng thái: ✅ hoàn thành; báo cáo ở [PHASE6B_PDF_MANIPULATION.md](PHASE6B_PDF_MANIPULATION.md). Module mới `fisca-pdf-manipulation` (reader → manipulation → writer, không PDFBox).
Import đồ thị đối tượng (remap tham chiếu theo nguồn+số+generation, BFS không đệ quy, chia sẻ font/ảnh, stream thô không decode, cách ly page tree) → `extract`, `delete`, `reorder`, `duplicate`, `merge`, `split`. Parity với PDFBox: 0 pixel khác ở 96 DPI, text/box/rotation/annotation khớp, trên PDF Fisca, backend PDFBox, baseline đóng băng, PDFBox có object/xref stream, hybrid, incremental. Forms và optional content mặc định bị từ chối; outlines/names/tagging không import (ghi ở `PdfImportPolicy`).
Next phase **chỉ đề xuất**: 6C — overlay/watermark/số trang/header-footer/stamp/sửa metadata trên PDF có sẵn.

## Phase 6C — PDF overlay / watermark / metadata (07/10/2026)

Trạng thái: ✅ hoàn thành; báo cáo ở [PHASE6C_PDF_EDITING.md](PHASE6C_PDF_EDITING.md). Mở rộng `fisca-pdf-manipulation` (không module mới, không PDFBox).
`PdfManipulation.edit(source)` → `PdfOutputDocument.page(i)` (`PdfPageEditor`): underlay/overlay bằng canvas trên `ContentStreamBuilder`, `/Contents = [U… q gốc… Q O…]` (stream gốc tham chiếu nguyên, byte không đổi), resources copy-on-write với tên `FiscaF/FiscaIm/FiscaGS` không đụng tên cũ, cache font/ảnh/ExtGState theo document, hình học VISUAL đúng Rotate/CropBox/gốc MediaBox, watermark chữ Unicode + ảnh PNG alpha/JPEG, số trang, header/footer, tem, `PdfMetadataEditor` (giữ khoá tuỳ ý, không tự gán ModDate), version bump 1.4 khi dùng trong suốt.
Next phase **chỉ đề xuất**: 7A — PDF Encryption / Standard Security Handler, sau đó 7B AcroForm, 7C chữ ký số lõi, 7D PAdES/timestamp/validation.

## Phase 6D — Trích chữ và ảnh từ PDF (13/12/2026)

Trạng thái: ✅ hoàn thành; báo cáo ở [PHASE6D_6F_EXTRACT_OPTIMIZE_DOCX.md](PHASE6D_6F_EXTRACT_OPTIMIZE_DOCX.md). Reader thêm LZW/ASCIIHex/ASCII85/RunLength/TIFF predictor 2 và `PdfContentParser`.
Module mới `fisca-pdf-extract` (chỉ phụ thuộc core + reader): diễn giải content stream (q/Q, cm, toán tử chữ, màu, Form XObject, ảnh inline), mô hình font Type1/TrueType/Type3/Type0 (ToUnicode, encoding + Differences, AGL, cmap TrueType, CMap dựng sẵn), vị trí glyph khớp PDFBox trong 0,05 pt, `TextLayout` (dòng, cột, bảng, chữ in đậm giả), `PdfImageDecoder` (DCT, raw 1–16 bpc, Indexed/CMYK/Lab/Separation, SMask/Mask, stencil).

## Phase 6E — Nén PDF (13/12/2026)

Trạng thái: ✅ hoàn thành; cùng báo cáo trên. Writer thêm `PdfCompressedFileWriter` (object stream + xref stream, PDF ≥ 1.5).
Module mới `fisca-pdf-optimize`: `PdfOptimizer.optimize(bytes, OptimizeOptions)` chép đồ thị đối tượng đạt tới được, nén lại mọi stream giải mã được ở mức Flate cao nhất (giữ bản nhỏ hơn), gộp stream trùng, giảm độ phân giải ảnh vượt DPI mục tiêu và chuyển ảnh chụp sang JPEG theo preset LOW/MEDIUM/HIGH, bỏ `/PieceInfo` và thumbnail. Trả lại file gốc nếu không nhỏ hơn; báo khi file có chữ ký số (mọi lần ghi lại đều làm chữ ký mất hiệu lực).

## Phase 6F — PDF → Word (13/12/2026)

Trạng thái: ✅ hoàn thành; cùng báo cáo trên. Module mới `fisca-pdf-docx` (core + reader + extract, không POI/PDFBox ở production): dựng lại đoạn văn, kiểu chữ, bảng, ảnh và ngắt trang từ `TextLayout`; trang scan giữ ảnh và được đếm.
Next phase **chỉ đề xuất**: hình vẽ vector sang DOCX (đường kẻ bảng, khung), danh sách đánh số, OCR cho trang scan (ngoài phạm vi thư viện thuần Java hiện tại), font subset khi nén.

## Phase 6G — Font tiếng Việt và font quốc tế (13/12/2026)

Trạng thái: ✅ hoàn thành phần dưới; ghi chú kỹ thuật ở ENGINEERING_NOTES ("Font tiếng Việt và font quốc tế").

- **Font tiếng Việt kiểu cũ**: `vn.fisca.font.vietnamese` nhận diện TCVN3/ABC (`.VnTime`, `.VnArial`, chữ hoa `.VnTimeH`), VNI (`VNI-Times`, `VNI-Helve`…), VPS và VISCII theo tên font, đổi chữ sang Unicode. Dùng ở DOCX/XLSX/PPTX → PDF (vẽ bằng Times New Roman/Arial/Courier New tương ứng, có cảnh báo thay font), ở trích chữ PDF và PDF → Word.
- **Font trong `.ttc`**: `TrueTypeCollection.extract` tách một thành viên thành `.ttf` độc lập; Cambria (cambria.ttc) và font Trung/Nhật/Hàn hệ thống được nhúng thay vì bị thay bằng Noto Sans. Thành viên CFF (lúc đó chưa hỗ trợ) đã làm ở Phase 6J.
- **Bảng thay thế**: font của các hãng Việt (`UTM`, `SVN-`, `iCiel`, `VNF-`…) thử tên không tiền tố; thêm Arial Unicode MS, Segoe UI Semibold/Light, SF Pro, Avenir, Myriad Pro, Bahnschrift; tên font serif Trung/Hàn (SimSun, Batang, MingLiU…) vào nhóm serif.
- **Font dự phòng theo hệ chữ**: chuỗi font dự phòng thay cho một font duy nhất (ký hiệu → Trung/Nhật/Hàn → Thái/Lào/Khmer/Myanmar → ký hiệu/toán), dùng cho DOCX, XLSX và PPTX; khi bật tải font, tải Noto theo hệ chữ từ Google Fonts. Ả Rập, Do Thái và các hệ chữ Ấn Độ **cố ý không** vẽ bằng font dự phòng (cần shaping/phải sang trái), vẫn báo thiếu ký tự.

Next phase **chỉ đề xuất**: ~~hỗ trợ font CFF/OpenType~~ (xong ở Phase 6J), shaping cho Ả Rập/Ấn Độ và bidi, dò font cũ theo nội dung khi tên font đã bị đổi.

## Phase 6H — Sửa chữ có sẵn trong PDF (13/12/2026)

Trạng thái: ✅ hoàn thành phần dưới; ghi chú kỹ thuật ở ENGINEERING_NOTES ("Sửa chữ có sẵn trong PDF").

- **Nhận diện đoạn văn**: `TextBlocks.blocks(PageContent)` trả các khối chữ (dòng, khung, cỡ, font, màu, khoảng dòng, căn lề) để giao diện cho sửa từng đoạn như Word.
- **Xoá chữ thật**: `PdfTextEraser` viết lại luồng nội dung, bỏ glyph trong các vùng đã chọn mà không xê dịch chữ còn lại; `PdfPageEditor.eraseText` đưa kết quả vào trang (kể cả chữ trong form XObject, form dùng chung chỉ đổi ở trang được sửa).
- Chữ mới được vẽ bằng lớp overlay sẵn có, nên lớp ứng dụng tự chọn font và ngắt dòng.

Next phase **chỉ đề xuất**: xoá chữ trong annotation/ô form, giữ font gốc khi chữ mới chỉ dùng các glyph đã có trong font nhúng.


## Phase 6I — Nén PDF nhỏ hơn mà vẫn nét (13/12/2026)

Trạng thái: ✅ hoàn thành trên nhánh `nen-pdf-tot-hon` (theo yêu cầu của chủ repo cho dự án ky-so-online). Đo trên 10 file mẫu (scan màu/xám/đen trắng, ảnh, Word, Excel, LibreOffice, PowerPoint, file đã ký); độ nét là SSIM khi render 300 dpi so với bản gốc.
- **Reader**: chấp nhận mục xref tự do có generation 65536 (Pillow ghi như vậy ở đầu danh sách tự do); mục đang dùng vẫn bị từ chối.
- **JPEG**: bảng Huffman tối ưu, cùng điểm ảnh, nhỏ hơn 2–12%.
- **Ảnh xám**: ảnh xám nhiều hơn 64 mức và nền không phải trắng/đen tuyệt đối được coi là ảnh chụp/scan và nén JPEG (trước đây ảnh xám không bao giờ qua phép thử màu). Trang scan bỏ điều kiện nền.
- **Trang scan**: ảnh phủ ≥ 70% trang dùng `scanDpi`/`scanJpegQuality` riêng (MEDIUM 200 dpi q0,6; HIGH 150 dpi q0,5) vì độ phân giải cao hơn ở chất lượng thấp hơn giữ chữ và dấu tiếng Việt nét hơn ở cùng dung lượng. Scan màu mẫu: MEDIUM 522 KB SSIM 0,935 → 530 KB 0,956; HIGH 209 KB 0,858 (dấu nhoè) → 329 KB 0,924.
- **Font nhúng** (`TrueTypeSlimmer`, MEDIUM/HIGH): bỏ hinting (`fpgm`, `prep`, `cvt `, lệnh trong từng glyph), bảng thiết bị và bảng layout (`hdmx`, `VDMX`, `LTSH`, `gasp`, `kern`, `GSUB`/`GPOS`/…), `DSIG`; tên glyph (`post` format 3) chỉ bỏ ở CIDFontType2. Glyph, số hiệu glyph, metric và `cmap` giữ nguyên; font "tricky" cần hinting (MingLiU, DFKai…) để nguyên. Word mẫu −8% → −45%, Excel −7% → −59%, LibreOffice −29% → −57%. Chỉ khác với bản gốc ở renderer có chạy hinting (Ghostscript), hình chữ như nhau.
- **File đã ký**: nếu nén giảm dưới 5% thì trả lại file gốc (`unchanged`) để chữ ký còn hiệu lực.
- `OptimizeOptions` thêm `scanDpi`, `scanJpegQuality`, `slimFonts`; constructor 5 tham số cũ vẫn dùng được (scan như ảnh thường, không đụng font).

Next phase **chỉ đề xuất**: subset font thật (bỏ glyph không dùng, cần đánh số lại CID), JBIG2/CCITT cho scan đen trắng, MRC (tách nền/chữ) cho scan màu.


## Phase 6J — Font CFF/OpenType (13/12/2026)

Trạng thái: ✅ hoàn thành trên nhánh `font-cff-otf` (theo yêu cầu của chủ repo cho dự án ky-so-online); ghi chú kỹ thuật ở ENGINEERING_NOTES ("Font CFF/OpenType").
- Đọc font `.otf` có outline CFF (name-keyed và CID-keyed), cả thành viên CFF trong `.ttc`/`.otc` (Noto Sans CJK), và quét chúng trong thư mục font.
- Subset ra CFF CID-keyed và nhúng dạng CIDFontType0C; Noto Sans CJK SC 16 MB ra PDF 90 KB.
- Noto Sans CJK SC/JP/KR/TC thêm vào chuỗi font dự phòng.
- Fixture `fixtures/cff-fonts/Inter-Regular.otf` (OFL) cho test; FontBox chỉ dùng làm đối chứng trong test.

Next phase **chỉ đề xuất**: CFF2/font biến thiên, `seac`.
