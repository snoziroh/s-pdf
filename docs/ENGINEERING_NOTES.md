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

<a id="shape"></a>Shape, text box, nhóm:

- `mc:AlternateContent`: chọn Choice `Requires="wps"` hoặc `Requires="wpg"`, không có thì lấy Fallback.
- `DocxShapeReader.parts(frame, w, h)` trả các phần vẽ được của một `wp:anchor`/`wp:inline`: `wps:wsp`, `wpg:wgp` (đệ quy, giới hạn 8 tầng) và `pic:pic` trong nhóm. Ảnh thường (graphicData chỉ có `pic:pic`) trả danh sách rỗng để đi đường cũ.
- Hình vẽ được: wps line/rect/roundRect/ellipse, VML `v:line/rect/oval`. `lnRef` idx 1..3 = 0.5/1/1.5pt. `wps:spPr` có `a:blipFill` (shape tô bằng ảnh) được vẽ như ảnh, không như shape.
- **Text box** (`wps:txbx/w:txbxContent`) được dàn trang và vẽ. Geometry không nhận ra nhưng có chữ thì vẫn vẽ chữ trong khung chữ nhật, không bỏ nội dung.
  - Lề mặc định của `wps:bodyPr`: `lIns`/`rIns` 91440 EMU (7.2pt), `tIns`/`bIns` 45720 EMU (3.6pt); `anchor` = `t`/`ctr`/`b` canh dọc phần chữ trong khung.
  - Nội dung dàn trang **lúc vẽ**, không lúc phân trang: text box không tự ngắt trang, nó nằm nguyên chỗ anchor đặt. Vì vậy `DocxCanvas` giữ tham chiếu `DocxBlockLayouter`, và text box trong ô bảng (`drawCellAnchors`) dùng chung đường đó.
  - Text box xoay: vẽ chữ trong cùng phép xoay quanh tâm khung như shape.
- **Nhóm** (`wpg:wgp`): mỗi thành viên thành một anchor riêng. Toạ độ con đổi từ không gian con sang khung nhóm: `x' = off.x + (childX − chOff.x) × ext.cx / chExt.cx`. `DocxAnchor` do đó mang thêm `frameWidth/frameHeight` (dùng cho `align`) và `dx/dy` (vị trí trong khung); shape đơn lẻ có dx = dy = 0 nên đường cũ không đổi.
- Anchor trong ô bảng vẽ theo ô (column = vùng chữ của ô); paragraph-relative đo từ đỉnh đoạn TRƯỚC space-before.
- Vẫn warning: text box VML (`v:textbox`), text box/shape `wp:inline` (chưa chiếm chỗ trong dòng), chart, SmartArt.
- Nội dung trong `w:txbxContent` được `DocxUnsupportedFeatureDetector` quét như nội dung thân bài, nên công thức hay footnote trong text box vẫn ra warning.

## Excel

- `XSSFSheet.getRowBreaks()/getColumnBreaks()` trả chỉ số dòng/cột *trước* ngắt → trang mới bắt đầu ở index + 1.

### Lưới in của Excel (đo 18/09/2026, khoá bằng `XLSX-TPL-002`)

Bản in **không phải** bản phóng của màn hình. Mọi kích thước nằm trên lưới thiết bị 600 DPI (1 đơn vị = 0,12pt: bề rộng cột, chiều cao hàng, cả cỡ chữ — Calibri 11 in ra 11,04pt = 92 đơn vị). Cách đo: xem [FIDELITY_MEASUREMENT.md](FIDELITY_MEASUREMENT.md#probe).

- **Bề rộng cột** = `trunc(số ký tự × MDW)` đơn vị, với MDW = bề rộng chữ số rộng nhất của font Normal **đo ở cỡ chữ đã làm tròn lên lưới**: Calibri 11 → làm tròn 11pt thành 92 đơn vị, 0,507 em × 92 = 46,6 → **47 đơn vị**. Đo ở 11pt rồi mới đổi sang đơn vị cho 46,48 → 46, lệch đúng một đơn vị và làm cả trang sai ~1%.
  - Công thức pixel màn hình (`trunc((256w + trunc(128/MDW))/256 × MDW)` với MDW là pixel nguyên ở 96 DPI) cho cột **hẹp hơn ~7%**. Phần đệm `trunc(128/MDW)` chỉ có ở màn hình; bản in không có.
- **Chiều cao hàng** = `trunc(ht × 8,072)` đơn vị, trong khi lưới cho 600/72 = 8,3333 đơn vị mỗi point → hàng in ra **thấp hơn `ht` ~3%**. Là hệ số nhân chứ không phải phần bù cố định (một hàng 300pt in ra đúng gấp 10 lần hàng 30pt). Chưa biết vì sao.
  - Không có hằng số nào khớp cả 7 chiều cao đo được (12; 15,6; 20; 25,5; 30; 34,05; 40 → 96; 125; 161; 205; 242; 275; 322 đơn vị): `34,05` đòi ≥ 8,0764 còn `40` đòi < 8,075. Khoảng 8,0667–8,075 khớp 6/7, lệch 1 đơn vị (0,12pt) ở hàng 34,05. Đo thêm chiều cao khác (21 → 169; 22,95 → 184; 31,95 → 257) vẫn tản mát ±1 đơn vị quanh mọi mô hình tuyến tính, nên đây là giới hạn của dạng công thức, không phải sai số đo.
- **Tỉ lệ in luôn là số phần trăm nguyên**, và `fitToPage` **cắt xuống** (không làm tròn): tính ra 61,98% thì in 61%. Thuộc tính `scale` lưu trong file có thể cũ (mẫu báo giá lưu 79 nhưng Excel in 80) → phải tự tính lại.
- Khi tính tỉ lệ fit, Excel chừa **9 đơn vị (1,08pt)** của vùng in. Đo bằng cách quét bề rộng cột 131,00 → 134,00 ký tự và xem tỉ lệ Excel chọn tụt ở đâu; không chừa thì mẫu `XLSX-TPL-002` ra 75% trong khi Excel in 74%.
- **Chữ nghiêng canh phải** lùi thêm phần nhô của nét nghiêng: `tan(italicAngle) × capHeight × cỡ chữ` (Times New Roman Italic 12pt: 2,2pt). Chữ đứng chỉ lùi đúng phần đệm ô (~1,9pt). Canh trái thì hai loại bắt đầu cùng chỗ.
- Hàng **không có `customHeight`** được Excel tính lại theo font máy in (mẫu báo giá: `ht=15.6` in ra như 15,45pt) — mình vẫn dùng `ht`, lệch ~0,1pt mỗi hàng.
- **Khổ giấy**: worksheet chỉ mang `paperSize` khi có người chọn; OOXML mặc định thuộc tính này là Letter còn Excel in theo giấy của máy in hiện tại (LibreOffice cũng vậy). Sheet không khai báo thì dùng **A4**, đúng nhánh dự phòng sẵn có cho mã giấy lạ. Đo: sheet 60 hàng không có `pageSetup`, Excel in hàng 0..49 trên A4 — Letter chỉ chứa 47, đủ để đẩy placeholder sang trang khác.
- **Header/footer không đẩy ô**: Excel in header/footer *bên trong* lề trên/dưới và không bao giờ dịch vùng ô vì chúng. Đo 12 biến thể (1/2/3/5 dòng header, header 36pt và 72pt, `headerMargin` 0.9" > `topMargin` 0.75", footer 5 dòng): hàng đầu luôn ở đúng một chỗ; chỉ `topMargin` làm nó đổi. Nên `XlsxRenderer` đọc `PageMargin.LEFT/RIGHT/TOP/BOTTOM` và **cố ý** bỏ `HEADER`/`FOOTER`.
- Excel lượng tử hoá bề rộng cột **sau khi nhân tỉ lệ**, mình nhân tỉ lệ cả trang nên lệch ≤ 0,1pt mỗi cột (dồn ~0,6pt qua 9 cột).
- **Tính lại công thức**: ô công thức lưu kèm giá trị tính lần cuối, và `setCellValue` của POI **không** xoá cache của các ô công thức đọc nó. Ai tính lại là do cờ `calcPr/@fullCalcOnLoad` quyết định — Excel và LibreOffice đều theo cờ này, LibreOffice mặc định *không* tự tính lại file xlsx khi mở. `XlsxTemplateRenderer` của workflow chỉ ghi ô STRING và không bật cờ, nên Gotenberg cũng in giá trị cũ; vì vậy `FormulaRecalculation.AUTO` (mặc định) theo đúng cờ thay vì luôn tính lại, và có `ALWAYS`/`NEVER` cho bên gọi. Ô có công thức mà **không** có `<v>` thì Excel chờ người đọc tự tính → mình tính lười lúc cần chữ của ô đó. POI không cài đủ hàm Excel (vd `BAHTTEXT`), nên tính lại là best effort: hỏng thì giữ giá trị đã lưu và cảnh báo `XLSX_FORMULAS_NOT_RECALCULATED`.

## PowerPoint

- `XSLFTextParagraph.isBullet()` coi `buFont` đơn lẻ là có bullet; PowerPoint chỉ hiện khi `buChar`/`buAutoNum`/`buBlip` hiệu lực → tự resolve chuỗi kế thừa.
- Dòng đơn = 1.2 × cỡ chữ, chia ascent/descent theo tỉ lệ ascender/descender của font; khớp `PPTX-BASE-001/reference.pdf` trong 1.4pt.

## <a id="hộp-placeholder"></a>Hộp placeholder và font descriptor

`PdfPreviewAnalyzer` lấy đỉnh hộp = `getYDirAdj() - getHeightDir()`. PDFBox tính `heightDir` = min(FontBBox chiều cao / 2, CapHeight) × cỡ chữ / 1000 từ font descriptor **đã nhúng trong PDF**, nên descriptor quyết định vị trí signature slot chứ không chỉ baseline.

**Word ghi FontBBox theo trục y đúng bằng `[Descent, CapHeight]`**, không phải hộp thật của font program (đo trên `reference.pdf` của cả 5 fixture DOCX):

| Font trong PDF Word | FontBBox y | CapHeight | Descent |
|---|---|---|---|
| TimesNewRomanPS-BoldMT | −216..677 | 677 | −216 |
| TimesNewRomanPSMT | −216..693 | 693 | −216 |
| ArialMT | −210..728 | 728 | −210 |

PDFBox thì chép nguyên hộp của font program (Liberation Serif Bold: −303..1008, cao 1311, trùm cả dấu phụ và ký tự kẻ khung), nên `heightDir` ra 7.86pt thay vì 5.36pt của Word ở 12pt — baseline trùng nhưng đỉnh hộp cao hơn ~2.5pt.

`PdfFontKit.useWordsTypographicBoundingBox` ghi lại FontBBox thành `[descent, capHeight]` ngay sau khi nhúng (subsetting của PDFBox **không** ghi đè descriptor, đã kiểm bằng cách đọc lại PDF đã lưu). Sau khi sửa: lệch đỉnh hộp còn +0.3..−1.0pt, phần dư là do Liberation Serif có cap height 655 trong khi Times New Roman là 677 — không sửa được nếu không có font Microsoft. Lệch trung vị của cả bộ fixture từ 2.2–3.5pt xuống ≤ 0.8pt, và `OfficeReferenceComparison.distance()` nay tính cả `dTop` nên sai số 2pt khoá luôn đỉnh hộp.

Đánh đổi: FontBBox này hẹp hơn hộp thật của glyph, giống Word chứ không đúng nghĩa đen của đặc tả PDF. Nếu sau này làm PDF/A (E27) thì kiểm tra lại veraPDF.

Lưu ý: toạ độ các template đã lưu trong workflow được tính từ PDF LibreOffice, có thể khác cả Word lẫn mình.

## <a id="ref-bang"></a>REF trỏ vào nguyên một ô bảng (B7, đo 20/09/2026)

`DOCX-TPL-005` có bookmark `TongCongThanhTien` bọc **nguyên một `w:tc`** (bookmarkStart nằm ngay dưới `w:tr`, không nằm trong `w:p`), và một REF field ở trang 2 chèn nó vào giữa đoạn văn. Word không chèn thành chữ inline mà thành **một bảng một ô**, nên đoạn bị tách làm ba khối và **viền trên/dưới của bảng cộng thêm vào chiều cao**.

Đo bằng cách xuất `DOCX-TPL-005` qua Word bốn lần, mỗi lần đổi viền của đúng bảng đó (khoảng cách baseline quanh nội dung chèn):

| Viền bảng | trước → nội dung | nội dung → sau | Dôi mỗi phía |
|---|---|---|---|
| bỏ hẳn viền | 20.76pt | 20.64pt | **0** — đúng bằng 20.70pt của mình |
| `single sz=4` (0.5pt) | 21.12pt | 21.24pt | ~0.5pt = 1 × bề rộng |
| `double sz=4` (bản gốc) | 22.20pt | 22.20pt | ~1.5pt = 3 × bề rộng |
| `double sz=24` (3pt) | 29.76pt | 29.64pt | ~9pt = 3 × bề rộng |

Quy tắc: **viền `double` tính 3 lần `w:sz`/8, các kiểu khác tính 1 lần, `none`/`nil` tính 0.** Bỏ viền thì bố cục của mình đã khớp Word sẵn, nên không cần dựng khối bảng thật: `DocxBookmarks.tableBorders` lấy `tblPr/tblBorders` của bảng bao ngoài và gắn chiều cao vào hai token `BREAK` kẹp nội dung; `DocxInlineCollector.Break.space` chuyển tiếp, `LineBuilder.finishLine` cộng vào chiều cao dòng. Sau khi sửa, 6 placeholder trang 2 từ lệch 3.02pt còn 0.2pt. Lưu ý mình **không vẽ** viền đó, chỉ chừa chỗ — đủ cho tiêu chí toạ độ placeholder.

## <a id="ngat-dong-justify"></a>Ngắt dòng JUSTIFY (B6, đo 20/09/2026 — chưa giải được)

Word xếp được **nhiều chữ hơn** mỗi dòng canh đều, nên một đoạn 5 dòng của Word thành 6 dòng của mình và đẩy mọi thứ phía dưới xuống đúng một dòng (`DOCX-TPL-005` trang 3, 20.7pt). `DocxParagraphLayouter.JUSTIFIED_SPACE_SHRINK = 0.125` là hằng số khớp dữ liệu: cho phép dòng tràn phải thêm 12,5% bề rộng các dấu cách rồi mới ngắt.

Đo trên 364 dòng canh đều của cả 5 `reference.pdf` (khoảng hở thật tại **từng dấu cách**, tách riêng khỏi kerning — kerning chỉ −0,2% nên không phải nguyên nhân):

| Phân vị | Nén khoảng trắng |
|---|---|
| nhiều nhất | −16,2% |
| p1 | −12,1% |
| p2 | −11,2% |
| p5 | −7,4% |
| trung vị | +4,1% (giãn) |

**Hai giả thuyết đã bị bác bỏ bằng số đo** (đừng thử lại):

1. *Nới hằng số nén.* Dù Word nén tới 16,2%, tăng `JUSTIFIED_SPACE_SHRINK` làm **tệ đi đều đặn** — tỉ lệ dòng khớp Word của `DOCX-TPL-005`: 0,125 → 86%, 0,145 → 83%, 0,155 → 83%, 0,165 → 80%, 0,175 → 76%, 0,200 → 69%; hai placeholder lệch vẫn y nguyên ở mọi giá trị. Nghĩa là 16,2% kia là *hệ quả* của thuật toán Word, không phải *ngưỡng quyết định* của nó. 0,125 vẫn là giá trị tốt nhất.
2. *Lượng tử hoá bề rộng glyph như lưới in Excel.* Làm tròn advance từng glyph về lưới thiết bị trước khi cộng: 1440 DPI (twip) không đổi gì (98,2% → 98,3% toàn bộ, `TPL-005` vẫn 86%), 600 DPI → 96,2%, 300 → 96,4%, 240 → 97,6%, 96 → 93,3%. Không có lưới nào cải thiện.

Còn lại: quy tắc quyết định của Word nằm ở chỗ khác (ứng viên: Word cân nhắc cả dòng kế tiếp thay vì tham lam từng dòng, hoặc bề rộng khả dụng khác ở một chi tiết chưa thấy). Cần bộ dòng đo có kiểm soát như đã làm với lưới in Excel.

## Chuẩn hoá chữ

- `PdfFontKit.sanitize` là cổng duy nhất mọi chữ đi qua trước khi đo và vẽ (DOCX, XLSX, PPTX) → chuẩn hoá **NFC** ở đây. Chữ Việt do editor không phải Word lưu thường ở NFD ("ộ" = 3 code point); vẽ nguyên dạng thì mỗi dấu thành một glyph và `PdfPreviewAnalyzer` tìm `{{placeholder}}` dạng tổ hợp không thấy.
- Word cắt run tuỳ ý, nên một chữ cái có thể nằm vắt qua hai run (chữ nền ở run trước, dấu ở run sau). Chuẩn hoá từng run không gộp được → `DocxInlineCollector` dời dấu phụ mở đầu run về cuối item `Text` liền trước.
- Test phải đọc glyph (`processTextPosition`), không đọc chuỗi của `PDFTextStripper`: reader có thể tự tổ hợp và che mất lỗi.

## Bẫy thư viện

- `poi-ooxml-lite` thiếu schema cho kiểu Word hay dùng (vd `CTTblPrBase` của style "Table Grid") → `SchemaTypeLoaderException`; core dùng `poi-ooxml-full` (workflow cũng vậy).
- DOM của XmlBeans không hỗ trợ `Node.getTextContent()` → tự gom text node.
- XmlBeans **không** gán kiểu cho nội dung bên trong `a:graphicData` (nội dung lax): cursor trên `w:txbxContent` chỉ trả `XmlAnyTypeImpl`, nên `DocxBlockLayouter.blocksOf` không thấy `CTP` nào. Cách chạy được: `XmlBeans.nodeToXmlObject(node).copy().changeType(CTTxbxContent.type)`. Lưu ý `copy()` ném `ConcurrentModificationException` nếu còn cursor đang select trên cùng store, và `CTP.Factory.parse(XmlBeans.nodeToXmlStreamReader(node))` trả về CTP **rỗng** (không lỗi) — đừng dùng.
- `XWPFParagraph` dựng lại từ CTP đã copy vẫn lấy đúng part qua `IBody` truyền vào, nên `r:embed` của ảnh trong text box vẫn tra được.
- `PDFTextStripper` vẫn trích text bị clip → ô ẩn phải bỏ hẳn, không chỉ clip.
- `getFontSizeInPt` trên PDF Word có thể báo sai cỡ (12 thay 13) → so bề rộng glyph, đừng tin cỡ.
- POI `ZipSecureFile` chặn entry có tỉ lệ nén > 100× ("Zip bomb detected"). Ảnh lớn một màu nén DEFLATE vượt ngưỡng → pdf-maker từng từ chối file mà Gotenberg vẫn chuyển được. Đã sửa trong `OoxmlPackageGuard.open`: **không** hạ `ZipSecureFile.setMinInflateRatio()` vì đó là biến static toàn JVM dùng chung với workflow-module, mà nén lại gói bằng `Deflater.NO_COMPRESSION` rồi mở lần hai. An toàn vì `inspect` đã bơm từng entry và chặn theo số byte thật + tỉ lệ giãn của cả gói trước đó. POI báo lỗi này bằng **message** chứ không bằng kiểu exception riêng, nên phải dò chuỗi "Zip bomb detected" trên cả chuỗi cause.
- POI `XSSFColor` của `IndexedColors` tra được RGB vì cell style mang theo bảng màu của workbook → nền vàng `XlsxTemplateHighlighter` tô vẫn ra đúng (1,1,0), không cần tự dựng bảng màu indexed.
- Word báo "tệp bị hỏng" nếu `customXml/*` hoặc ngày (W3CDTF), boolean trong `docProps/*` bị sửa.

## Bẫy môi trường (Windows, máy gốc)

- Bash heredoc/perl nuốt `\\` trong Java string và biến `\t` trong đường dẫn thành tab → viết file có backslash bằng editor, không bằng heredoc.
- Python 3.14: đặt `PYTHONIOENCODING=utf-8` khi in tiếng Việt.
- Word COM: `Documents.Open` với đủ 15 tham số, `ReadOnly=false` trên bản copy trong `%TEMP%`; gọi thẳng từng bị treo → mỗi file một `Start-Job` + timeout.
- Excel COM trả `RPC_E_SERVERCALL_RETRYLATER` (0x8001010A) lúc khởi động → phải thử lại.
- Maven `clean` thất bại nếu một shell đang đứng trong thư mục `target`.
