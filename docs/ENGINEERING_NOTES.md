# Ghi chú kỹ thuật đã kiểm chứng

Những điều không suy ra được từ code: quy tắc bố cục Office đo từ PDF thật, bẫy của thư viện, và lý do của các quyết định. Đọc trước khi sửa layout.

## Kiến trúc tóm tắt

- Module: `fisca-pdf-maker-api` (hợp đồng public, không lộ kiểu POI/PDFBox), `fisca-pdf-maker-core` (engine), `fisca-pdf-maker-consumer-test` (dùng thư viện như ứng dụng ngoài; test kiểm tra chỉ import `api.*` và `FiscaPdfMaker`).
- Entry point: `FiscaPdfMaker.createRenderer()` (JVM-wide, cấu hình bằng system property) hoặc `FiscaPdfMaker.builder()...build()`.
- `DefaultDocumentRenderer` dispatch DOCX → engine DOCX (`DocxStyles`, `DocxParagraphLayouter`, `DocxBlockLayouter`, `DocxTableLayouter`, `DocxPageComposer`...), XLSX → `XlsxRenderer`, PPTX → `PptxRenderer`. `OoxmlFormatDetector` nhận diện theo nội dung package.
- `OoxmlPackageGuard` chạy trước POI: giới hạn số entry ZIP, dung lượng giải nén, cấm DOCTYPE; bọc lỗi mở thành `ImportException`.
- `RenderOptions`: `timeout`, `maxInputBytes`, `maxPackageEntries`, `maxUncompressedBytes`, `maxPages`, `maxOutputBytes` → `RenderTimeoutException` / `RenderLimitExceededException(limit)` qua `RenderBudget` (ThreadLocal, checkpoint trong vòng lặp; interrupt cũng dừng).
- Tính năng chưa hỗ trợ sinh `RenderWarning` có mã, ví dụ `DOCX_COLUMNS_NOT_RENDERED`, `DOCX_PAGE_BORDERS_NOT_RENDERED`, `DOCX_LINE_NUMBERS_NOT_RENDERED`, `DOCX_VERTICAL_TEXT_DRAWN_HORIZONTALLY`, `DOCX_FRAME_LAID_OUT_INLINE`, `*_FONT_SUBSTITUTED`, `XLSX_FILL_PATTERN_SIMPLIFIED`.

## Font

Thứ tự tra một family tài liệu yêu cầu (`FontLibrary`):

1. Font thư viện: Noto Sans (mặc định), thư mục `fontDirectories`, rồi Liberation Serif/Sans/Mono + Carlito đóng gói (đọc lazy từ classpath).
2. Font cài trên máy (gồm `%LOCALAPPDATA%\Microsoft\FontCache\4\CloudFonts` nơi Office tải Aptos).
3. Google Fonts, cache đĩa.
4. Font gần nhất: bảng thay thế cùng số đo (Times New Roman → Liberation Serif/Tinos, Arial → Liberation Sans/Arimo, Calibri → Carlito, Courier New → Liberation Mono/Cousine...), rồi serif/mono/sans chung; kèm warning `*_FONT_SUBSTITUTED`.

Quyết định và lý do:

- Ứng viên chỉ được nhận khi mặt Regular mã hoá được toàn bộ chữ tiếng Việt — nếu không chữ thành `?`. Vì vậy Caladea (Cambria) không được đóng gói: thiếu 46 chữ.
- Font thay thế cùng số đo cho baseline trùng font thật: đo trên 5 template, dùng Liberation Serif hay Times New Roman thật đều cho lệch baseline như nhau.
- Google Fonts: chỉ nhận URL `fonts.gstatic.com/s/`. Đường `/l/font?kit=` là bản Calibri rút gọn 228 glyph, không có tiếng Việt, license riêng. CSS API phân biệt hoa thường tên family và trả TTF khi User-Agent không phải trình duyệt.
- Test core tắt font máy, font đóng gói và mạng (surefire system properties) → layout test đo bằng Noto Sans, kết quả không phụ thuộc máy. `PlaceholderGeometryE2eTest` bật riêng font đóng gói. Consumer test chỉ tắt tải mạng.
- Tải Google Fonts là ngoại lệ có chủ đích với nguyên tắc "không mạng"; server production tắt bằng `downloadFonts(false)`.

## Quy tắc bố cục Word (đo từ PDF Word, khoá bằng test)

Khoá bằng `DocxWordLayoutRulesE2eTest`, `DocxWordReferenceLayoutE2eTest`, `DocxOfficeFidelityE2eTest`.

Dòng và đoạn:

- Chiều cao dòng = max ascent + max descent qua mọi font trên dòng, dùng metric của font **được yêu cầu** (useTypo ? typo : win, cộng phần gap hhea dư). Bullet Symbol nâng ascent dòng đầu.
- Line spacing auto bội số: phần giãn thêm nằm DƯỚI chữ (baseline = top + ascent).
- Khoảng cách giữa 2 đoạn = max(after đoạn trước, before đoạn sau); `contextualSpacing` bỏ cả hai khi cùng style.
- Thứ tự style: docDefaults → table style → Normal/paragraph style → numbering → direct formatting (Normal `line=259` thắng TableGrid `240`).
- Viền dưới đoạn: đỉnh viền ≈ đáy dòng + space − 0.2pt; nhô ra ~1.5pt hai bên. Underline Aptos 9pt: dày 0.25pt, cách baseline ~0.5pt.
- Đoạn JUSTIFY: Word giữ từ trên dòng nếu phần tràn ≤ 1/8 tổng bề rộng khoảng trắng của dòng, rồi co khoảng trắng (kể cả dòng cuối đoạn). Đoạn LEFT tràn 1pt vẫn xuống dòng. Tỉ lệ 1/8 chọn theo % dòng trùng nguyên văn với PDF Word trên 5 file: 0% → 61%, 8% → 81%, 12.5% → 86%, 20% → 70%. Đừng tối ưu theo từng quyết định ngắt riêng lẻ — hiệu ứng dây chuyền làm nhiễu.
- Đoạn rỗng chỉ chứa `sectPr`, section sau là `continuous` → cao 0 (space-after của đoạn trước vẫn giữ).

Section, header/footer:

- Section `continuous` không sang trang; trang giữ header/footer của section nơi trang bắt đầu.
- Watermark là VML `v:shape` + `v:imagedata` trong header; rotation "Nfd" = N/65536 độ, xoay quanh tâm; z-index âm = sau chữ.

Bảng:

- `trHeight`/chiều cao nội dung là khoảng GIỮA các viền ngang; mỗi viền ngang cộng thêm bề rộng của nó (kể cả viền dưới hàng cuối); chỗ 2 hàng gặp nhau lấy viền dày hơn. (Trước khi sửa, template lệch dồn tới −17pt.)
- Bảng có `tblW` dxa lớn hơn vùng chữ giữ nguyên lưới (tràn lề).
- `beforeAutospacing` ở đầu ô bảng = 0.
- Viền double = 2 nét w + khe w (tổng 3w).
- Đoạn rỗng cuối ô ngay sau bảng lồng → cao 0.
- Ô bọc trong `w:sdt` (`CTSdtCell`) bị `getTableCells()` của POI bỏ qua → dùng `DocxTableLayouter.rowsOf/cellsOf`.

Tab, đánh số, field:

- Tab tuỳ chỉnh vượt lề phải vẫn được dùng.
- Word ghi tab thành glyph space trong PDF → so sánh text thấy lệch x ở chỗ tab là giả.
- Bộ đếm số theo `abstractNum` (nhiều `w:num` chung abstractNum nối tiếp nhau); `startOverride`/lvl override chỉ reset ở lần đầu num đó được dùng. Ví dụ HD-CA: "ĐỊNH NGHĨA" numId 37 (override) rồi Heading1 style numId 2 → ĐIỀU 2, 3...
- Field `REF <bookmark>`: Word hiển thị nội dung bookmark (bỏ kết quả cache, có thể rỗng); bookmark bao ô/đoạn → nội dung đứng dòng riêng (`DocxBookmarks`). Word chèn nội dung cả ô thành hàng bảng, cao hơn dòng ~3pt — **chưa làm** (lệch DOCX-TPL-005 trang 2).

Shape:

- `mc:AlternateContent`: chọn Choice `Requires="wps"` hoặc Fallback.
- Vẽ được: wps line/rect/roundRect/ellipse không chữ, VML `v:line/rect/oval` (`DocxShapeReader`). `lnRef` idx 1..3 = 0.5/1/1.5pt.
- Anchor trong ô bảng vẽ theo ô (column = vùng chữ của ô); paragraph-relative đo từ đỉnh đoạn TRƯỚC space-before.
- Text box, group, chart: vẫn warning.

## Excel

- `XSSFSheet.getRowBreaks()/getColumnBreaks()` trả chỉ số dòng/cột *trước* ngắt → trang mới bắt đầu ở index + 1.
- `fitToPage` (mẫu báo giá, `scale="79"` lưu sẵn): cột khớp Excel theo công thức pixel hiện tại, nhưng Excel in ở ~79–80% (chữ Times New Roman 12 → 9.6), hàng cao ~0.775×ht, bảng vẫn phủ kín bề ngang → Excel dùng bề rộng cột theo máy in (~5.70pt/ký tự ở 79%). Mình in ~86% nên chiều dọc cao hơn ~10%; placeholder lệch 10–47pt. **Chưa sửa** (bước 3).

## PowerPoint

- `XSLFTextParagraph.isBullet()` coi `buFont` đơn lẻ là có bullet; PowerPoint chỉ hiện khi `buChar`/`buAutoNum`/`buBlip` hiệu lực → tự resolve chuỗi kế thừa.
- Dòng đơn = 1.2 × cỡ chữ, chia ascent/descent theo tỉ lệ ascender/descender của font; khớp `PPTX-BASE-001/reference.pdf` trong 1.4pt.

## <a id="hộp-placeholder"></a>Hộp placeholder và font descriptor

`PdfPreviewAnalyzer` lấy đỉnh hộp = `getYDirAdj() - getHeightDir()`. PDFBox tính `heightDir` = min(FontBBox chiều cao / 2, CapHeight) × cỡ chữ / 1000 từ font descriptor **đã nhúng trong PDF**:

- PDF Word, Times New Roman Bold 12pt: FontBBox cao 893, CapHeight 677 → 5.36pt.
- PDF mình, Liberation Serif Bold 12pt: FontBBox cao 1311, CapHeight 655 → 7.86pt.

Baseline hai bên trùng (254.05 vs 254.09), nhưng đỉnh hộp của mình cao hơn ~2.5pt. Muốn signature slot khớp Word phải chỉnh FontBBox/CapHeight ghi vào descriptor (bước 3). Lưu ý: toạ độ các template đã lưu trong workflow được tính từ PDF LibreOffice, có thể khác cả Word lẫn mình.

## Bẫy thư viện

- `poi-ooxml-lite` thiếu schema cho kiểu Word hay dùng (vd `CTTblPrBase` của style "Table Grid") → `SchemaTypeLoaderException`; core dùng `poi-ooxml-full` (workflow cũng vậy).
- DOM của XmlBeans không hỗ trợ `Node.getTextContent()` → tự gom text node.
- `PDFTextStripper` vẫn trích text bị clip → ô ẩn phải bỏ hẳn, không chỉ clip.
- `getFontSizeInPt` trên PDF Word có thể báo sai cỡ (12 thay 13) → so bề rộng glyph, đừng tin cỡ.
- POI `ZipSecureFile` chặn entry có tỉ lệ nén > 100× ("Zip bomb detected"). Ảnh lớn một màu nén DEFLATE vượt ngưỡng → pdf-maker từ chối file mà Gotenberg vẫn chuyển được. **Chưa xử lý** (bước 3).
- Word báo "tệp bị hỏng" nếu `customXml/*` hoặc ngày (W3CDTF), boolean trong `docProps/*` bị sửa.

## Bẫy môi trường (Windows, máy gốc)

- Bash heredoc/perl nuốt `\\` trong Java string và biến `\t` trong đường dẫn thành tab → viết file có backslash bằng editor, không bằng heredoc.
- Python 3.14: đặt `PYTHONIOENCODING=utf-8` khi in tiếng Việt.
- Word COM: `Documents.Open` với đủ 15 tham số, `ReadOnly=false` trên bản copy trong `%TEMP%`; gọi thẳng từng bị treo → mỗi file một `Start-Job` + timeout.
- Excel COM trả `RPC_E_SERVERCALL_RETRYLATER` (0x8001010A) lúc khởi động → phải thử lại.
- Maven `clean` thất bại nếu một shell đang đứng trong thư mục `target`.
