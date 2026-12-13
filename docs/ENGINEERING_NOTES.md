# Ghi chú kỹ thuật đã kiểm chứng

Những điều không suy ra được từ code: quy tắc bố cục Office đo từ PDF thật, bẫy của thư viện, và lý do của các quyết định. Đọc trước khi sửa layout.

## Kiến trúc tóm tắt

- Module: `fisca-pdf-maker-api` (hợp đồng public, không lộ kiểu POI/PDFBox), `fisca-pdf-maker-core` (engine), `fisca-pdf-maker-consumer-test` (dùng thư viện như ứng dụng ngoài; test kiểm tra chỉ import `api.*` và `FiscaPdfMaker`).
- Entry point: `FiscaPdfMaker.createRenderer()` (JVM-wide, cấu hình bằng system property) hoặc `FiscaPdfMaker.builder()...build()`.
- `DefaultDocumentRenderer` dispatch DOCX → engine DOCX (`DocxStyles`, `DocxParagraphLayouter`, `DocxBlockLayouter`, `DocxTableLayouter`, `DocxPageComposer`...), XLSX → `XlsxRenderer`, PPTX → `PptxRenderer`. `OoxmlFormatDetector` nhận diện theo nội dung package.
- `OoxmlPackageGuard` chạy trước POI: giới hạn số entry ZIP, dung lượng giải nén, cấm DOCTYPE, **độ sâu phần tử XML ≤ 512** (`NestingDepth` quét byte thô theo chunk, bỏ qua chuỗi trong nháy, comment, PI); bọc lỗi mở thành `ImportException`. Lý do giới hạn độ sâu: mọi bộ duyệt DOM của mình (collector, detector…) đệ quy theo tầng, nên XML lồng rất sâu làm `StackOverflowError` — một `Error`, workflow không bắt được như exception. File có mật khẩu là OLE2 chứa stream `EncryptedPackage` → `DocumentSecurityException`.
- `RenderOptions`: `timeout`, `maxInputBytes`, `maxPackageEntries`, `maxUncompressedBytes`, `maxPages`, `maxOutputBytes` → `RenderTimeoutException` / `RenderLimitExceededException(limit)` qua `RenderBudget` (ThreadLocal, checkpoint trong vòng lặp; interrupt cũng dừng).
- Tính năng chưa hỗ trợ sinh `RenderWarning` có mã, ví dụ `DOCX_COLUMNS_APPROXIMATED`, `DOCX_PAGE_BORDERS_NOT_RENDERED`, `DOCX_LINE_NUMBERS_NOT_RENDERED`, `DOCX_VERTICAL_TEXT_DRAWN_HORIZONTALLY`, `DOCX_FRAME_LAID_OUT_INLINE`, `*_FONT_SUBSTITUTED`, `*_METRIC_COMPATIBLE_FONT_SUBSTITUTED`, `XLSX_FILL_PATTERN_SIMPLIFIED`.

## Font

Thứ tự tra một family tài liệu yêu cầu (`FontLibrary`):

1. Font thư viện: Noto Sans (mặc định), thư mục `fontDirectories`, rồi Liberation Serif/Sans/Mono + Carlito đóng gói (đọc lazy từ classpath).
2. Font cài trên máy (gồm `%LOCALAPPDATA%\Microsoft\FontCache\4\CloudFonts` nơi Office tải Aptos).
3. Google Fonts, cache đĩa.
4. Font gần nhất: bảng thay thế cùng số đo (Times New Roman → Liberation Serif/Tinos, Arial → Liberation Sans/Arimo, Calibri → Carlito, Courier New → Liberation Mono/Cousine...), rồi serif/mono/sans chung. Thay bằng font cùng số đo trong bảng → warning `*_METRIC_COMPATIBLE_FONT_SUBSTITUTED` (bố cục giữ nguyên); thay bằng font khác số đo → `*_FONT_SUBSTITUTED`. Câu chữ chỉ nêu các nguồn đã bật (`FontLibrary.searchedSources()`).

Quyết định và lý do:

- Ứng viên chỉ được nhận khi mặt Regular mã hoá được toàn bộ chữ tiếng Việt — nếu không chữ thành `?`. Vì vậy Caladea (Cambria) không được đóng gói: thiếu 46 chữ.
- Font thay thế cùng số đo cho baseline trùng font thật: đo trên 5 template, dùng Liberation Serif hay Times New Roman thật đều cho lệch baseline như nhau.
- Google Fonts: chỉ nhận URL `fonts.gstatic.com/s/`. Đường `/l/font?kit=` là bản Calibri rút gọn 228 glyph, không có tiếng Việt, license riêng. CSS API phân biệt hoa thường tên family và trả TTF khi User-Agent không phải trình duyệt.
- Test core tắt font máy, font đóng gói và mạng (surefire system properties) → layout test đo bằng Noto Sans, kết quả không phụ thuộc máy. `PlaceholderGeometryE2eTest` bật riêng font đóng gói. Consumer test chỉ tắt tải mạng.
- Tải Google Fonts là ngoại lệ có chủ đích với nguyên tắc "không mạng"; server production tắt bằng `downloadFonts(false)`.
- **Font dự phòng theo glyph** (21/09/2026): Word vẽ ký tự mà font của run không có (☐ ☒ của run MS Gothic/Segoe UI Symbol, → của run Cambria) bằng **Segoe UI Symbol** (đọc từ PDF Word của `Huong_dan…docx`, `HĐ Cường Quốc.docx`). `FontLibrary.glyphFallback()` lấy Segoe UI Symbol nếu có (thư viện/máy), không thì **DejaVu Sans** đóng gói (chỉ mặt Regular, ~740KB, phủ ☐☒☑✓■▪●→…). `DocxParagraphLayouter.inlines` tách mỗi `Text` thành các đoạn theo glyph; đoạn thiếu glyph mang cờ `ResolvedRunStyle.glyphFallback` → vẽ bằng font dự phòng nhưng **chiều cao dòng vẫn theo font của run** (`metrics()` theo `fontFamily`), và các đoạn vẫn là một từ. Font thư viện cố định (test core) không có dự phòng nên vẫn ra `?` + warning như cũ. Chưa làm cho XLSX/PPTX (vẫn `?` + warning). Liberation Serif/Sans/Mono và Carlito có sẵn `→`, nên → chỉ rơi vào dự phòng khi run dùng font mặc định Noto Sans.
- **Font tất định cho production** (D25, 22/09/2026): ô ký đặt trên preview lúc tạo template phải trùng tài liệu render lúc ký, có thể trên máy khác và sau một lần deploy. Vì vậy production chỉ dùng font đóng gói (`systemFonts(false)`, `downloadFonts(false)`): font cài trên server khác nhau giữa các máy (cài Consolas thật là đổi ngắt dòng khối code), Google Fonts có thể trả bản khác theo thời gian. `FontDeterminismE2eTest` khoá SHA-256 của 21 file font trong jar.
- **Kiểm kê font bộ file thật** (32 file, `CorpusFontInventoryReportTest`): render chỉ với font đóng gói thì mọi family không đóng gói đều hiện trong `*_FONT_SUBSTITUTED`; `FontInventory` gom theo tài liệu và phân loại bằng `FontLibrary.available()` (có bản cùng số đo hay không). Kết quả: Times New Roman 30 file, Arial 18, Calibri 5, Microsoft Sans Serif 3 — cùng số đo. Không cùng số đo: Consolas (2 file, chỉ khối code; không có font mở cùng số đo, Liberation Mono rộng hơn 0,6 so với 0,55 em), Aptos (Normal của 1 file hướng dẫn không có theme/fontTable; Word máy gốc không có Aptos, vẽ **Cambria** — mình vẽ Noto Sans, vẫn cùng số trang và đủ chữ; Cambria không đóng gói được vì Caladea thiếu tiếng Việt), MS Gothic và Segoe UI Symbol (chỉ ô ☐☒ của content control checkbox, vẽ bằng DejaVu Sans dự phòng). Không family nào trong nhóm này chứa placeholder.
- Warning font (0.2.1, A7): trước đây `*_FONT_SUBSTITUTED` có ở 41/44 tài liệu corpus vì Times New Roman → Liberation Serif (cùng số đo) cũng tính là thay thế, và câu chữ luôn nói "not found … on Google Fonts" kể cả khi tắt tải. Nay cặp cùng số đo (theo bảng `SUBSTITUTES`, cùng tiêu chí `FontLibrary.available()`) có mã riêng `*_METRIC_COMPATIBLE_FONT_SUBSTITUTED`; cả hai mã vẫn kết thúc bằng `_FONT_SUBSTITUTED` và giữ định dạng `(A -> B)` nên `FontInventory` không đổi. Workflow chỉ trả người dùng `*_FONT_SUBSTITUTED` thật.

## Quy tắc bố cục Word (đo từ PDF Word, khoá bằng test)

Khoá bằng `DocxWordLayoutRulesE2eTest`, `DocxWordReferenceLayoutE2eTest`, `DocxOfficeFidelityE2eTest`.

Dòng và đoạn:

- Chiều cao dòng = max ascent + max descent qua mọi font trên dòng, dùng metric của font **được yêu cầu** (useTypo ? typo : win, cộng phần gap hhea dư). Bullet Symbol nâng ascent dòng đầu.
- Line spacing auto bội số: phần giãn thêm nằm DƯỚI chữ (baseline = top + ascent).
- **Dòng có ảnh inline** (đo 21/09/2026, probe ảnh 100pt/30pt × line 240/276/480, có/không chữ): phần giãn thêm = (bội số − 1) × chiều cao dòng **chữ** (chữ trên dòng, không có chữ thì font dấu đoạn), **không** nhân chiều cao ảnh — ảnh 100pt và 30pt đều cao thêm 1,92pt khi 1.15, 13,3pt khi 2.0. Dòng single = max(ảnh, ascent chữ) + descent chữ; baseline ở đáy ảnh. Nhân cả ảnh làm sơ đồ 665pt của `Certificate_Flow_Design` tràn trang. Còn dư ~0,3pt chưa giải thích. Khoá bằng `DocxInlinePictureLineSpacingE2eTest`.
- **Khoảng cách đoạn không vừa cuối trang bị bỏ**, không mang sang đầu trang sau (ngắt trang tự nhiên): `Certificate_Flow_Design` trang 3 bắt đầu bằng Heading 1 (before 18pt) ngay ở lề trên. Sau ngắt trang thủ công thì chưa đo. Khoá bằng `DocxPageTopSpacingE2eTest`.
- Khoảng cách giữa 2 đoạn = max(after đoạn trước, before đoạn sau); `contextualSpacing` bỏ cả hai khi cùng style.
- **Cỡ chữ mặc định**: không có `w:sz` nào trong chuỗi style → **10pt** nếu gói có `styles.xml` (đo trên `YeuCauTamDungDungChuKySo-CSG-2.docx`: dòng TNR giãn 1.3 cách 15.0pt = 10pt, không phải 16.4pt = 11pt); không có `styles.xml` thì Word dùng Normal của chính nó (Calibri 11). Khoá bằng `DocxOfficeFidelityE2eTest.textWithoutASizeIsTenPointWhenTheDocumentHasStyles`.
- **Font không có ở đâu cả → `w:altName` của font table**: Word vẽ "Arial MT" (không máy nào có; `fontTable.xml` ghi `altName="Arial"`) bằng Arial — đoạn rỗng 12pt giãn 1,5 cao 20,7pt, mình vẽ bằng Noto Sans cao 24,5pt. `DocxStyles.effectiveFont` thay family bằng altName khi family không vẽ được (`PdfFontKit.available`) **và** không phải font Office đã biết số đo (`DocxFontMetrics.known`) — Aptos, MS Gothic… có trên máy Word nên giữ nguyên. Không suy từ `w:family`/panose (chưa đo). Khoá bằng `missingFontUsesTheFontTableAlternative`.
- Số đo dọc đọc từ font Windows bằng fontTools (winAscent/winDescent + phần gap hhea dư, như công thức ở trên) cho Microsoft Sans Serif, Segoe UI Symbol, MS Gothic: nhãn bullet `□` Microsoft Sans Serif của `hd-hkd` trước đây dùng số đo Noto Sans, mỗi dòng cao thêm 3,8pt.
- **Nhãn bullet có font không cài**: Word vẽ nhãn bằng font dấu đoạn, cả glyph lẫn chiều cao dòng (bullet `▪` font "Noto Sans Symbols" in ra bằng Times New Roman). Mình chỉ làm vậy khi font level không có bản thật hay bản thay thế cùng metric (`FontLibrary.available`) và font dấu đoạn có glyph; font symbol giữ đường cũ.
- Thứ tự style: docDefaults → table style → Normal/paragraph style → numbering → direct formatting (Normal `line=259` thắng TableGrid `240`).
- Viền dưới đoạn: đỉnh viền ≈ đáy dòng + space − 0.2pt; nhô ra ~1.5pt hai bên. Underline Aptos 9pt: dày 0.25pt, cách baseline ~0.5pt.
- Đoạn JUSTIFY: Word giữ từ trên dòng nếu phần tràn ≤ 1/8 tổng bề rộng khoảng trắng của dòng, rồi co khoảng trắng (kể cả dòng cuối đoạn). Đoạn LEFT tràn 1pt vẫn xuống dòng. Tỉ lệ 1/8 chọn theo % dòng trùng nguyên văn với PDF Word trên 5 file: 0% → 61%, 8% → 81%, 12.5% → 86%, 20% → 70%. Đừng tối ưu theo từng quyết định ngắt riêng lẻ — hiệu ứng dây chuyền làm nhiễu.
- Đoạn rỗng chỉ chứa `sectPr`, section sau là `continuous` → cao 0 (space-after của đoạn trước vẫn giữ) **chỉ khi ngay trước nó là một đoạn cùng section**. Sau bảng, hoặc khi nó là đoạn duy nhất của section (đứng sau một đoạn `sectPr` khác), nó chiếm một dòng như đoạn rỗng thường. Đo 21/09/2026 trên `gdk-hkd.docx` (bảng → 2 đoạn `sectPr` → đoạn rỗng): chèn đoạn chữ trước một đoạn `sectPr` thì đoạn sau nó lên đúng một dòng; bỏ bớt một đoạn `sectPr` thì đoạn cuối về trang 1. Lề/header của section sau không ảnh hưởng. Mình trước đây cho mọi đoạn như vậy cao 0 → 5 giấy đăng ký mất trang 2 (và footer "Confidential 2/2").
- **Widow/orphan control mặc định BẬT** khi cả chuỗi style không khai báo (đo 21/09/2026 trên `HD-CA.docx`, file không có `w:widowControl` nào ngoài Heading2 `w:val="0"`): Word đẩy dòng đầu đứng một mình cuối trang sang trang sau; thêm `w:widowControl w:val="0"` vào đoạn đó thì Word để yên. Word chỉ ghi dạng tắt, không bao giờ ghi "bật" — đừng đọc spec mà để mặc định `false`. Quy tắc (cùng keepLines) áp **cả khi hàng bảng bị chia sang trang** (`RowPiece.split`): HD-CA dàn gần như cả thân bài trong một ô. Khoá bằng `DocxWidowControlE2eTest`.

Section, header/footer:

- Section `continuous` không sang trang; trang giữ header/footer của section nơi trang bắt đầu.
- **Nhiều cột** (`w:cols`, 21/09/2026): `DocxPageComposer` điền từng cột từ cùng một đỉnh (đỉnh trang, hoặc chỗ section `continuous` bắt đầu), hết cột cuối mới sang trang; `w:br w:type="column"` sang cột kế (trước đây coi là ngắt trang → `hd-daukhi`/`hd-hkd`/`hd-jtk` dư một trang). Section sau bắt đầu dưới cột thấp nhất. Cột bằng nhau = (bề rộng chữ − khe × (n−1)) / n, khe mặc định 0,5in; cột không đều theo `w:col`. Giới hạn: đoạn được dàn trang trước khi biết nó rơi vào cột nào, nên cột không đều dàn theo **cột rộng nhất** (đúng cho 3 hợp đồng: cột 1 rộng 54pt bị nhảy qua bằng ngắt cột), và **chưa cân cột** khi section `continuous` theo sau — cả hai trường hợp sinh `DOCX_COLUMNS_APPROXIMATED` (không bỏ nội dung). Khoá bằng `DocxOfficeFidelityE2eTest.columnsAreFilledOneAfterAnotherOnThePage`.
- **Đoạn rỗng mang ngắt section sang trang mới, không vừa trang → bỏ**, không mở trang trắng cho nó: `hd_dongduong_cn.docx` lấp trang 3 tới dòng "Confidential 3/9" sát đáy rồi mới tới đoạn `sectPr` rỗng; Word sang section sau ở trang 4. `DefaultDocumentRenderer.flush` tách dòng trống cuối (và Gap trước nó) cho `DocxPageComposer.addIfItFits`. Chỉ áp cho dòng không có glyph/ảnh/anchor. Khoá bằng `emptySectionBreakParagraphThatDoesNotFitAddsNoPage`.
- **Đoạn rỗng mang `sectPr` không hiện số**: `hd-hkd.docx` kết thúc section 2 cột bằng Heading 2 rỗng (có đánh số) — PDF Word không có "5.". Khoá bằng `emptySectionBreakParagraphShowsNoNumber`.
- Watermark là VML `v:shape` + `v:imagedata` trong header; rotation "Nfd" = N/65536 độ, xoay quanh tâm; z-index âm = sau chữ.

Bảng:

- `trHeight`/chiều cao nội dung là khoảng GIỮA các viền ngang; mỗi viền ngang cộng thêm bề rộng của nó (kể cả viền dưới hàng cuối); chỗ 2 hàng gặp nhau lấy viền dày hơn. (Trước khi sửa, template lệch dồn tới −17pt.)
- Bảng có `tblW` dxa lớn hơn vùng chữ giữ nguyên lưới (tràn lề).
- `beforeAutospacing` ở đầu ô bảng = 0.
- **Ngắt trang/cột trong ô bảng bị bỏ qua hoàn toàn** (không sang trang, không thành dòng trống): ô tiêu đề "ĐẠI DIỆN NHẬN BÀN GIAO" của `hd-hkd.docx` mở đầu bằng `w:br w:type="page"`; mình từng vẽ thành một dòng trống 20,7pt. Khoá bằng `pageBreakInsideATableCellIsIgnored`.
- Viền double = 2 nét w + khe w (tổng 3w).
- Đoạn rỗng cuối ô ngay sau bảng lồng → cao 0.
- Ô bọc trong `w:sdt` (`CTSdtCell`) bị `getTableCells()` của POI bỏ qua → dùng `DocxTableLayouter.rowsOf/cellsOf`.

Tab, đánh số, field:

- Tab tuỳ chỉnh vượt lề phải vẫn được dùng.
- Word ghi tab thành glyph space trong PDF → so sánh text thấy lệch x ở chỗ tab là giả.
- **Tab leader** (`w:leader`, đo 21/09/2026 trên `gxn-hkd.docx`, lề trái 50,4pt): Word lấp khoảng tab bằng ký tự **nguyên** (`dot` `.`, `hyphen` `-`, `underscore`/`heavy` `_`, `middleDot` `·`) đặt trên lưới bước = bề rộng ký tự đó (3pt cho `.` Times 12pt) **tính từ mép trang**, không từ lề: ký tự đầu ở bội số đầu tiên ≥ điểm bắt đầu tab, ký tự cuối kết thúc ≤ tab stop. Ba tab một dòng: chấm từ 132, 246, 345pt (37, 22, 69 chấm). Tab phải/giữa lấp đến chữ được căn. `DocxParagraphLayouter` thêm `Glyphs.leader` (không tính vào chiều cao dòng), `DocxCanvas` tính lưới lúc vẽ vì cần toạ độ tuyệt đối. Khoá bằng `DocxOfficeFidelityE2eTest.dotLeadersFillTabsOnAGridFromThePageEdge`. Chuỗi chấm "lệch lưới" trong PDF Word là chấm gõ tay, không phải leader.
- **Nhãn số theo `w:caps` của đoạn**: rPr của dấu đoạn/style có `caps` thì Word in nhãn bằng chữ hoa (`Phần %1.` của Heading 4 có caps ra "PHẦN 1." trong `HĐ Cường Quốc.docx`). Khoá bằng `DocxOfficeFidelityE2eTest.numberingLabelFollowsTheParagraphCaps`.
- **Field không có `separate`** (begin, instrText, end — không có kết quả lưu sẵn): Word vẫn tính khi dàn trang. Footer `Huong_dan…docx` là "Trang " + PAGE kiểu này; trước đây mình bỏ trống số trang. `DocxInlineCollector` nay tính PAGE/NUMPAGES/REF ở `end` khi field chưa `separate`. Khoá bằng `DocxOfficeFidelityE2eTest.pageFieldWithoutAStoredResultIsStillNumbered`.
- Bộ đếm số theo `abstractNum` (nhiều `w:num` chung abstractNum nối tiếp nhau); `startOverride`/lvl override chỉ reset ở lần đầu num đó được dùng. Ví dụ HD-CA: "ĐỊNH NGHĨA" numId 37 (override) rồi Heading1 style numId 2 → ĐIỀU 2, 3...
- **Xuống dòng trong `w:t`** (LF, CR LF): Word vẽ thành **một dấu cách** (đo bằng Word: "Alpha\nBeta" → "Alpha Beta"). workflow-module ghi giá trị runtime nhiều dòng thẳng vào `w:t` nên đây là đường thường gặp. `DocxInlineCollector.lineFeedsAsSpaces`; trước đây `PdfFontKit.sanitize` xoá như ký tự điều khiển → dính chữ. Khoá bằng `DocxRuntimeValuesE2eTest`.
- Field `REF <bookmark>`: Word hiển thị nội dung bookmark (bỏ kết quả cache, có thể rỗng); bookmark bao đoạn → nội dung đứng dòng riêng (`DocxBookmarks`); bookmark bao ô bảng → Word dán cả hàng thành bảng riêng, mình dựng lại đúng bảng đó (xem [REF bảng](#ref-bang)).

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
- **Shape/nhóm `wp:inline`** (21/09/2026): chiếm chỗ trong dòng như một ảnh cỡ `wp:extent` (`DocxPicture` không có bytes, mang danh sách `shapes`), và các thành viên được vẽ bằng `DocxCanvas.drawAnchor` trong khung đó, đáy khung trên baseline. Ô tick của `CSG_HĐ_2026_v2`, `hd-phong cong chung so 1`, `hd_dongduong_cn` là nhóm inline 9,4pt chứa một hình vuông (33 cái mỗi file) — trước đây bị bỏ và báo `DOCX_UNSUPPORTED_DRAWING`. `effectExtent` chưa cộng vào bề rộng (ảnh inline cũng vậy). Khoá bằng `DocxOfficeFidelityE2eTest.inlineGroupTakesItsSlotInTheLineAndIsDrawn`.
- Vẫn warning: text box VML (`v:textbox`), chart, SmartArt.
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
- **Tab trong ô không chiếm chỗ khi vẽ** (đo 21/09/2026, Times New Roman): Excel vẽ tab bằng glyph .notdef rồi lùi đúng bề rộng đó (`[(X)-5(\t)778(Y)] TJ`, `Widths[9]=778`), nên `Y` của `X\tY` nằm đúng chỗ `Y` của `XY`. `XlsxRenderer` bỏ tab (trước đây đưa thẳng vào `showText` → `No glyph for U+0009`, crash cả file). Chưa làm: khi **canh phải** Excel vẫn tính tab vào bề rộng chuỗi (`X\tY` canh phải bắt đầu sớm hơn `XY` 8,64pt ≈ 0,78 em) — mình tính 0.
- **Bề rộng cột mặc định** (sheet không có `defaultColWidth`): theo ECMA-376 — `baseColWidth` (mặc định 8) × bề rộng chữ số lớn nhất tính bằng **pixel 96 DPI** (Calibri 11 = 7px, lấy phần nguyên của đơn vị lưới × 96/600) + 5px, **làm tròn lên bội số 8px**, rồi đổi ra ký tự: 61 → 64px = 9,140625 ký tự. Trước đây thiếu bước làm tròn → 8,66 ký tự = 407 đơn vị, Excel in 426 (`BACK THẬT…xlsx`), mình nay 429. `XlsxRenderer.defaultColumnCharacters`.
- **Định dạng số POI in khác Excel** (`XlsxRenderer.excelFormat`): built-in 14 là ngày ngắn của Excel en-US `m/d/yyyy` ("6/4/2026"), POI ra `m/d/yy`; 22 tương tự. `?` trong phần số 0 của định dạng kế toán (`_(* "-"??_)`) là khoảng trắng rộng một chữ số → Excel in "-", POI in "- 0" — đổi `?` thành `\ ` trong phần đó trước khi gọi POI. Lưu ý 14 phụ thuộc locale Windows (vi-VN sẽ là dd/MM/yyyy); bản tham chiếu là en-US.
- **Chiều cao hàng không `customHeight` phụ thuộc môi trường Excel** (đo 21/09/2026 bằng probe): Excel bỏ `ht` đã lưu và tự khớp hàng theo nội dung lúc mở/in (hàng lưu 5/40/60/100pt chỉ có một dòng đều in bằng chiều cao mặc định; ô wrap n dòng in n × chiều cao dòng của font). Nhưng kết quả khớp **phụ thuộc máy** (DPI màn hình — máy gốc nay chạy 200%): xuất lại `XLSX-TPL-002` hôm nay ra hàng custom cao hơn bản tham chiếu 19/09 ~5% (8,47 so với 8,072 đơn vị/pt), và `XLSX-TPL-001` xuất hôm nay khớp lại hàng non-custom khác bản 19/09. `ht` đã lưu thường chính là kết quả khớp trên máy **tác giả**, nên mình **giữ `ht`** (thử tự khớp theo số đo hôm nay làm `XLSX-TPL-001` lệch 10,7pt → đã bỏ).
- **`ht` cũ khác với lệch do DPI** (đo 21/09/2026, môi trường ở [FIDELITY_MEASUREMENT](FIDELITY_MEASUREMENT.md#môi-trường-tham-chiếu-excel-chốt-21092026)). So `ht` đã lưu với `RowHeight` Excel tự khớp cho mọi hàng không `customHeight` của corpus: 8/9 sheet lệch tối đa 2,6pt mỗi hàng (đây là phần do DPI: tác giả `BACK THẬT…xlsx` lưu 13,2pt mỗi dòng Times New Roman 10 = 22px ở 125%, máy này khớp 13,125pt = 35px ở 200%). Riêng sheet `EPAY` của `BACK THẬT…xlsx` lệch **105/105 hàng, tối đa 119,5pt**: `ht` ghi số dòng wrap gần **gấp đôi** số dòng nội dung cần ở bề rộng cột hiện tại (hàng 17: lưu 13 dòng, Excel khớp 7). Sheet `FSMS` cùng workbook, cùng tác giả thì khớp trong 0,6pt, nên phần lệch này là `ht` đã cũ, không phải do DPI. Đổi DPI không tạo ra hệ số 2.
  - Phân rã số trang (Excel 41 / pdf-maker 57 / Gotenberg 29): `FSMS` 12/12, `EPAY` 29/45. Ghi `RowHeight` Excel đã khớp vào bản sao (thành hàng custom) thì pdf-maker ra **39** so với 41. Phần dư 2 trang là hàng in cao hơn ~5% ở DPI hệ thống 200% cộng quy tắc in trang trắng của Excel (đo 22/09/2026, xem "Trang trắng trong lưới trang" và "Hệ số in chiều cao hàng" dưới).
  - **Quyết định**: vẫn dùng `ht` làm mặc định (tất định, mọi placeholder XLSX đạt ≤ 2pt). Chỉ khớp lại hàng không `customHeight` khi `ht` **cũ**, tức lệch chiều cao tính từ nội dung (số dòng wrap × chiều cao dòng của font cao nhất trong hàng) từ **một dòng trở lên**; phần lệch nhỏ hơn một dòng là DPI, giữ `ht`. ✅ Đã cài (22/09/2026, `XlsxRenderer.storedOrFittedHeight`), xem mục dưới.
- **Chiều cao Excel tự khớp cho một hàng** (đo 22/09/2026 bằng `Rows.AutoFit` qua COM trên mọi hàng của corpus XLSX, DPI hệ thống 192): hàng cao bằng ô chữ cao nhất, mỗi ô = số dòng × chiều cao dòng của font ô đó. Chiều cao dòng tính như GDI: em làm tròn thành pixel nguyên (`round(cỡ × DPI / 72)`), `winAscent` và `winDescent` (bảng OS/2) mỗi phần **làm tròn lên**, cộng đệm **2px mỗi 96 DPI**. Times New Roman 10 ở 192 DPI: em 27px, 25 + 6 + 4 = 35px = 13,125pt; cỡ 12: 29 + 7 + 4 = 40px = 15pt — khớp đúng số Excel đo; ở 96 DPI cùng quy tắc ra 12,75pt và 15,75pt quen thuộc. (Làm tròn gần nhất thay vì làm tròn lên thì sai TNR 12; không làm tròn em thì sai TNR 10 ở 192 DPI.) Liberation Serif có cùng `winAscent/winDescent` với Times New Roman nên font đóng gói cho đúng số.
  - `XlsxRenderer` khớp ở **192 DPI** (DPI môi trường tham chiếu, DECISION-006). Số dòng lấy từ chính bộ ngắt dòng khi vẽ, ở bề rộng cột **in**; Excel khớp theo màn hình nhưng trên corpus chỉ 3 hàng lệch số dòng (xem dưới), và cả 3 không theo hướng cột màn hình hẹp hơn.
  - Không khớp (giữ `ht`) khi hàng có ô chữ nằm trong vùng **merge** hoặc **chữ xoay** (Excel bỏ qua ô merge khi khớp, chưa mô hình hoá), hoặc hàng **không có chữ**. Ô ở cột ẩn bị bỏ qua (bề rộng 0 sẽ ngắt mỗi ký tự một dòng).
  - Kết quả: sheet `EPAY` 103/106 hàng đúng bằng Excel (±0,1pt), 3 hàng lệch đúng một dòng (hàng 0 Excel cao 25,5pt, mình một dòng 13,125pt; hàng 56, 80 mình ngắt thêm một dòng); 105 hàng được khớp lại. Các sheet khác và mọi fixture: **không** hàng nào bị khớp lại. `BACK THẬT…xlsx` 57 → **39**/41 trang; phần còn thiếu là quy tắc trang trắng của Excel (đã cài) cộng hệ số in hàng ~8,48 đơn vị/pt ở DPI hệ thống 200% (xem "Hệ số in chiều cao hàng" dưới), không phải `ht`. Khoá bằng `XLSX-ROWFIT-001` + `XlsxRowHeightFitE2eTest` (so với PDF Excel sau khi chia tỉ lệ theo hàng custom, và ranh giới 12,6pt giữ / 13,2pt khớp lại với dòng 13,125pt).
  - Excel trên máy gốc đã tự cập nhật lên **16.0.14334.20918** (22/09/2026; DECISION-006 ghi .20848). Reference `XLSX-ROWFIT-001` xuất bằng bản mới, xem `office-environment.txt` cạnh nó.
- **Chữ tràn qua ngắt trang cột** (đo 22/09/2026 bằng `XLSX-SPILL-001`, khoá bằng `XlsxTextSpillE2eTest`): chữ không wrap tràn qua ô rỗng vượt mép dải cột thì Excel vẽ **cả chuỗi** lên cả hai trang, đúng vị trí theo toạ độ sheet (trang sau: x = vị trí trên trang trước − bề rộng dải trước, nên thường âm), mỗi trang cắt theo các ô rỗng nó tràn vào: trang trước tới mép dải, trang sau từ mép trái dải tới ô không rỗng đầu tiên (glyph bị cắt dở vẫn vẽ). Ô đầu dải sau không rỗng thì không có phần nối. Canh phải tràn ngược về dải trước, canh giữa tràn cả hai phía; `GENERAL` với chữ là canh trái. Trước đây mình cắt ở mép dải và không vẽ phần nối → `BACK THẬT…xlsx` sheet `EPAY` cột `HD` chỉ còn `C26TAB 00` của `C26TAB 00001412` (×104): **mất nội dung thật**, không phải giả do cách trích như ghi trước đó. `PageCanvas.drawSpilledInText` vẽ phần nối cho ô chữ (STRING) không wrap, không merge, không xoay, không shrink-to-fit ở dải cột kề bên; số quá rộng thì Excel in `###` chứ không tràn nên bỏ qua. Sau sửa `BACK THẬT` 95,50% → 100% chữ Excel; chữ thấy được (cắt theo clip) khớp Excel trừ 3 glyph bị cắt dở.
- **Trang trắng trong lưới trang** (đo 22/09/2026 bằng probe, khoá bằng `XLSX-PAGEGRID-001` + `XlsxPageGridE2eTest`): Excel in **toàn bộ lưới trang** (dải hàng × dải cột) của vùng in theo thứ tự trang, kể cả trang trắng — cả dải hàng trắng hoàn toàn (ô ở A1 và A201: 5 trang, 3 trang trắng) — và chỉ bỏ các trang trắng **sau** trang cuối có nội dung. Ở `BACK THẬT…xlsx`, hàng tổng `G106` của `EPAY` tạo dải hàng thứ 10: dải cột 1 in trang trắng (trang 22), dải cột 2 in riêng `52,100,000` (trang 32), dải cột 3 là trang trắng cuối nên bị bỏ. Trước đây mình bỏ mọi trang trắng (như LibreOffice mặc định "bỏ trang trống"), nên mọi trang sau một trang trắng lệch số trang so với Excel. Hệ quả chấp nhận (người dùng chọn 22/09/2026): sheet có một ô lạc rất xa in nhiều trang trắng như Excel (ô ở hàng 60 001: 1.200 trang); `maxPages` của bên gọi chặn trường hợp này.
- **Hệ số in chiều cao hàng phụ thuộc DPI hệ thống** (đo 22/09/2026 trên `EPAY` của `BACK THẬT…xlsx`, reference 200%): Excel in hàng 52,5pt thành 445 đơn vị, 78,75pt thành 668, 39,375pt thành 334 → **~8,48 đơn vị/pt**, cao hơn ~5% so với 8,072 của các reference 19/09 mà `ROW_UNITS_PER_POINT` hiệu chỉnh theo. Thử tạm `ROW_UNITS_PER_POINT = 8,48` (không commit) cùng quy tắc trang trắng: pdf-maker ra **đúng 41/41 trang**, 40/41 trang cùng nội dung với Excel (trang 33 chỉ khác cách tách từ); 8,47 vẫn ra 39 vì hàng 93 vừa khít lề dưới (còn 0,8pt). Vậy toàn bộ chênh 39/41 còn lại là môi trường tham chiếu, không phải lỗi bố cục. **Không** đổi hằng số: `XLSX-TPL-001/002` và `XlsxPrintGeometryE2eTest` khoá lưới in theo reference 19/09, và bề rộng cột cũng tính theo pixel DPI; hiệu chỉnh lại theo một môi trường là việc riêng (DECISION-009).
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

## Migration toạ độ từ Gotenberg sang pdf-maker

`CorpusComparisonReportTest` đo riêng dịch chuyển dùng cho A4: `max(abs(dx), abs(dy))` trên cạnh trái và cạnh dưới hộp placeholder. Không dùng cạnh trên vì nó phụ thuộc chiều cao glyph mà PDFBox suy ra từ font descriptor, trong khi planner migration cũng cố ý bỏ chỉ số này.

Đo ngày 21/09/2026 trên 44 tài liệu/biến thể, Gotenberg 8.34.0 LibreOffice, font đóng gói cho pdf-maker:

| So sánh | Placeholder | p50 | p90 | p95 | Tối đa | ≤ 6pt |
|---|---:|---:|---:|---:|---:|---:|
| pdf-maker ↔ Gotenberg | 154 | 0,8pt | 19,3pt | 21,3pt | 42,2pt | 128 |
| pdf-maker ↔ Word/Excel | 154 | 0,7pt | 1,0pt | 1,1pt | 1,1pt | 154 |
| Gotenberg ↔ Word/Excel | 154 | 0,8pt | 19,3pt | 21,4pt | 42,2pt | 128 |

Theo template, mức lớn nhất pdf-maker ↔ Gotenberg là: `gxn` 0,6pt, `gdk` 1,7pt, `gdk_01_2` 3,2pt, `Certificate_Flow_Design` 4,7pt, `guq_03` 13,1pt, `HD-CA` 42,2pt. Đây là phân bố hai cụm với khoảng trống 4,7→13,1pt, không phải một dải liên tục.

Quyết định: **`T = 6pt`** cho `SignatureSlotRelocationPlanner`. Ngưỡng này nhận cụm nhỏ (128/154 placeholder, khoảng 83,1%) với khoảng đệm 1,3pt trên mẫu xấu nhất của cụm; `guq_03` và `HD-CA` phải xác nhận thủ công. Không tăng `T` để lấy thêm hai template vì đó là thay đổi bố cục lớn. Điều kiện độc lập "ba placeholder neo dịch chuyển nhất quán trong 2pt" vẫn bắt buộc trước khi tịnh tiến ô ký.

## <a id="ref-bang"></a>REF trỏ vào nguyên một ô bảng (B7, đo 20/09/2026)

`DOCX-TPL-005` có bookmark `TongCongThanhTien` bọc **nguyên một `w:tc`** (bookmarkStart nằm ngay dưới `w:tr`, không nằm trong `w:p`), và một REF field ở trang 2 chèn nó vào giữa đoạn văn. Word không chèn thành chữ inline mà thành **một bảng một ô**, nên đoạn bị tách làm ba khối và **viền trên/dưới của bảng cộng thêm vào chiều cao**.

Đo bằng cách xuất `DOCX-TPL-005` qua Word bốn lần, mỗi lần đổi viền của đúng bảng đó (khoảng cách baseline quanh nội dung chèn):

| Viền bảng | trước → nội dung | nội dung → sau | Dôi mỗi phía |
|---|---|---|---|
| bỏ hẳn viền | 20.76pt | 20.64pt | **0** — đúng bằng 20.70pt của mình |
| `single sz=4` (0.5pt) | 21.12pt | 21.24pt | ~0.5pt = 1 × bề rộng |
| `double sz=4` (bản gốc) | 22.20pt | 22.20pt | ~1.5pt = 3 × bề rộng |
| `double sz=24` (3pt) | 29.76pt | 29.64pt | ~9pt = 3 × bề rộng |

Quy tắc: **viền `double` tính 3 lần `w:sz`/8, các kiểu khác tính 1 lần, `none`/`nil` tính 0.** Bỏ viền thì bố cục của mình đã khớp Word sẵn. Bản B7 chỉ chừa chỗ viền quanh nội dung ô; nay thay bằng bảng thật (dưới đây), `DocxTableLayouter` tự cộng viền theo đúng quy tắc này.

**Word dán cả hàng** (đo 21/09/2026 trên `HD-CA.docx` = `DOCX-TPL-005`, bookmark chỉ bọc ô giá trị của hàng "Tổng cộng"): PDF Word có một bảng mới giữa hai nửa đoạn, gồm **mọi ô của hàng** (ô trống, "Tổng cộng", "1.375.000"), đúng lưới cột và `tblPr` của bảng gốc ("Tổng cộng" x=275.9, "1.375.000" x=486.1 như hàng gốc), viền đôi trên 291.2–292.6 và dưới 313.4–314.8 (TPL-005 trang 2); chữ theo định dạng ô (số không đậm) chứ không theo run của field.

Cài đặt: `DocxBookmarks.content` trả một token `ROWS` (bảng + chỉ số hàng đầu/cuối, đếm `w:tr` con trực tiếp) khi `bookmarkStart` nằm ngay dưới `w:tr`; `DocxParagraphLayouter` kết thúc dòng đang có chữ và ghi `PastedRows` (chèn trước dòng thứ mấy); `DocxBlockLayouter.addPastedRows` chép bảng gốc bằng `CTBody.Factory.parse(tbl)` (parse thẳng thành `CTTbl` thì `w:tbl` bị lồng vào trong bản sao và mất hết hàng), xoá các hàng ngoài khoảng rồi cho `DocxTableLayouter` dàn như bảng thường. Sau sửa: hàng dán y khớp Word 0,02pt, viền ≤0,1pt, placeholder trang 2 TPL-005 vẫn 0,2pt; HD-CA 100% chữ Word. Field nằm trong chính bảng được bookmark thì rơi về dạng chữ, để bản sao không tự dán lại chính nó. Khoá bằng `DocxOfficeFidelityE2eTest.refFieldToTableCellsPastesTheirWholeRow` và `PlaceholderGeometryE2eTest` (TPL-005).

## <a id="ngat-dong-justify"></a>Ngắt dòng JUSTIFY (B6, giải xong 20/09/2026)

**Quy tắc của Word**: khi từ kế tiếp vượt lề phải, Word nén các dấu cách để giữ nó lại **khi và chỉ khi** phần nén thoả cả hai điều kiện:

1. mỗi dấu cách nén không quá **1/4 bề rộng của chính nó** (dấu cách còn tối thiểu 75%), và
2. phần nén không quá **một nửa phần giãn mà nó tránh được** — tức là so với phương án ngắt luôn, để dòng ngắn hơn phải giãn dấu cách ra.

`DocxParagraphLayouter.narrowsToKeep` cài đúng hai điều kiện này (`JUSTIFIED_SPACE_SHRINK = 0.25`, `NARROWING_TO_WIDENING = 0.5`). Điều kiện 2 là thứ trước đây thiếu: nó giải thích vì sao chỉ nới hằng số nén lại làm tệ đi — Word **không** nén tối đa mọi lúc, mà chỉ nén khi ngắt dòng còn xấu hơn gấp đôi.

Đo bằng probe có kiểm soát (quy trình D trong [FIDELITY_MEASUREMENT.md](FIDELITY_MEASUREMENT.md#probe-word)): 1.663 đoạn canh đều do Word xuất, mỗi đoạn kéo lề phải thêm một bước nhỏ để đi qua điểm ngắt. Mỗi đoạn cho hai ràng buộc (từ cuối dòng *được giữ*, từ kế tiếp *bị đẩy xuống*); bộ tham số (1/4; 1/2) đúng 3.311/3.326 ràng buộc, và là cực tiểu duy nhất khi quét lưới tham số.

Hệ quả đo được:

- `DOCX-TPL-005` từ 86% lên 97% số dòng trùng nguyên văn Word; `DOCX-JUSTIFY-001` trùng cả 398 dòng.
- 2 placeholder cuối của `DOCX-TPL-005` ra khỏi `KNOWN_OFFSETS` (cùng với lỗi đoạn ẩn bên dưới), danh sách nay rỗng.

Hai giả thuyết cũ **vẫn sai** (đừng thử lại): nới hằng số nén đơn thuần, và lượng tử hoá bề rộng glyph theo lưới thiết bị.

### Bẫy: không có `compatibilityMode` thì Word không nén dấu cách

File do POI sinh có `word/settings.xml` rỗng, Word hiểu là chế độ tương thích cũ và **không bao giờ nén dấu cách** — probe đầu tiên đo ra "Word không chịu nén dù chỉ 0,6%", trái ngược hẳn với file thật. Thêm `<w:compatSetting w:name="compatibilityMode" w:val="15"/>` (như mọi file Word 2013+ thật) thì nén xuất hiện tới 1/4 dấu cách. Mọi probe DOCX phải khai báo mode 15, nếu không là đo nhầm engine.

Bẫy kèm theo: file không có `styles.xml` thì Word dùng style Normal của riêng nó (giãn dòng 1,08), nên probe phải ghi rõ `w:spacing w:line="240" w:lineRule="auto"` cho từng đoạn, nếu không số trang lệch dù ngắt dòng đúng.

### Phần chỉnh dấu cách rơi vào lưới 1/600 inch

Khoảng chỉnh tại mỗi dấu cách trong PDF Word luôn là bội số của **0,12pt = 1/600 inch** — đúng lưới thiết bị 600 DPI đã thấy ở Excel. Không cần cài phần này (mình phân phối đều phần dư, lệch dưới 0,12pt mỗi dấu cách), nhưng nó là dấu hiệu nhận ra dòng nào Word thật sự canh đều khi đo.

## <a id="chu-an"></a>Chữ ẩn (`w:vanish`)

Run ẩn đã bị `DocxInlineCollector` bỏ qua từ trước. Thiếu nốt: **đoạn văn rỗng có dấu kết đoạn ẩn** — Word nhập đoạn đó vào đoạn sau nên nó **không chiếm dòng nào**, còn mình vẽ một dòng trống. `DOCX-TPL-005` có đúng một đoạn như vậy giữa trang 2 (`<w:rPr><w:vanish/></w:rPr>` trong `w:pPr`), làm mọi thứ sau đó tụt một dòng và đẩy 2 placeholder chữ ký sang chỗ khác. `DocxParagraphLayouter.hidden` nhận ra (dấu kết đoạn ẩn + không còn inline nào nhìn thấy được) và `DocxBlockLayouter` bỏ hẳn đoạn, kể cả spacing của nó. Đoạn **có** nội dung nhìn thấy nhưng dấu kết đoạn ẩn thì Word nối với đoạn sau — chưa làm, chưa gặp trong bộ file thật.

## Chuẩn hoá chữ

- `PdfFontKit.sanitize` là cổng duy nhất mọi chữ đi qua trước khi đo và vẽ (DOCX, XLSX, PPTX) → chuẩn hoá **NFC** ở đây. Chữ Việt do editor không phải Word lưu thường ở NFD ("ộ" = 3 code point); vẽ nguyên dạng thì mỗi dấu thành một glyph và `PdfPreviewAnalyzer` tìm `{{placeholder}}` dạng tổ hợp không thấy.
- Word cắt run tuỳ ý, nên một chữ cái có thể nằm vắt qua hai run (chữ nền ở run trước, dấu ở run sau). Chuẩn hoá từng run không gộp được → `DocxInlineCollector` dời dấu phụ mở đầu run về cuối item `Text` liền trước.
- Test phải đọc glyph (`processTextPosition`), không đọc chuỗi của `PDFTextStripper`: reader có thể tự tổ hợp và che mất lỗi.
- Mã placeholder của workflow (`PlaceholderSyntax.CODE_REGEX`) cho phép cả `-`: `[A-Za-z_][A-Za-z0-9_.-]{0,127}`. `PlaceholderBoxes.TOKEN` phải dùng đúng regex này.
- Text do `PDFTextStripper` trích từ PDF Word có NBSP/em space; `\s` của Java không khớp các ký tự đó → tách từ bằng `[\s\p{Z}]+` (`TextCoverage`).

## Tài nguyên render (D21, đo 22/09/2026)

`RenderResourceProfile` đo hai thứ khác nhau. Trong tiến trình: thời gian, CPU và byte cấp phát của luồng render (`com.sun.management.ThreadMXBean`), trung vị 5 lần sau 2 lần khởi động. Cấp phát **không** phải heap cần: phần lớn là rác sống ngắn (195 MB cấp phát chỉ cần heap 56 MB). Heap cần đo bằng **JVM con** `-Xmx<n>m -XX:+ExitOnOutOfMemoryError`, tìm nhị phân bước 8 MB. Bẫy: Windows làm hỏng tham số dòng lệnh không ASCII ("HĐ Cường Quốc" → `H? C??ng`), nên danh sách file truyền qua file UTF-8; `mvnw.cmd` qua cmd.exe tách `-Dtest=A,B` ở dấu phẩy — chạy từng test.

Kết quả corpus thật (32 file, renderer production, Java 21, 16 CPU, G1 mặc định):

- Chi phí: tổng 172 trang, 4,5 s CPU đơn luồng; trung vị mỗi file 40–420 ms. Nặng nhất là 3 hợp đồng có watermark RGBA 987×1533 (`hd-daukhi`/`hd-hkd`/`hd-jtk`: 0,4 s, 195 MB cấp phát, heap tối thiểu 56 MB), rồi `CSG_HĐ_2026_v2`, `HĐ Cường Quốc`, `hd_dongduong_cn` (40–48 MB). File to nhất theo byte (`gdk*`, 1,7 MB ảnh) chỉ 0,1 s.
- Song song trên renderer dùng chung (JVM con, sau một lượt render khởi động mỗi file): cả corpus với 1 / 2 / 4 / 8 luồng — heap tối thiểu 88 / 112 / 272 / 440 MB, 6,7 / 14,2 / 23,0 / 28,8 render/s, p95 một render 429 / 413 / 474 / 776 ms. Riêng file nặng nhất: 56 / 96 / 184 / 392 MB, p95 686 / 733 / 803 / 1165 ms — **~50 MB mỗi render đồng thời** cộng nền ~40 MB (font, cache PDFBox). Heap tối thiểu dao động cỡ một bước G1 giữa các lần chạy (lần đo lạnh trước: 104 / 128 / 272 / 248 MB).
- 4 luồng tăng thông lượng gần tuyến tính mà p95 gần như không đổi; 8 luồng chỉ thêm 25% thông lượng nhưng p95 +64% và heap gấp 1,6 (máy 16 CPU logic; GC và băng thông bộ nhớ là giới hạn).

Chốt ban đầu (DECISION-012): 4 render song song mỗi node (node ít hơn 4 vCPU thì bằng số vCPU) — quá 4 chỉ tăng độ trễ và heap, và workflow render theo thao tác người dùng chứ không theo lô; heap dành cho render 512 MB (~1,9× 272 MB đo cho 4 luồng, chừa file lớn hơn corpus); timeout 60 s (p95 dưới 0,5 s với 4 luồng, file nặng nhất 0,8 s); `maxInputBytes` 20 MB, `maxPages` 1000, `maxOutputBytes` 100 MB. D22 sau đó thay `maxPages` bằng 300 (DECISION-013) và `maxInputBytes` bằng 15 MB (DECISION-014).

## File lớn và file độc theo profile production (D22, đo 22/09/2026)

`LargeHostileInputE2eTest` chạy từng file trong JVM con `-Xmx512m` với `RenderResourceProfile.productionOptions()` (DECISION-012), 4 render cùng file một lúc (`RenderResourceProfile.outcomes`); kết quả phải là số trang hoặc exception của thư viện, không bao giờ `OutOfMemoryError`.

- Lưới trang XLSX không được dựng thành danh sách: một ô ở XFD1048576 cho lưới ~21.000 × 2.000 = 42 triệu trang, danh sách `Band[]` đã OOM trước khi `RenderBudget.pageAdded` kịp ném PAGES. `PageGrid` tính dải hàng/cột từ số trang.
- Kích thước ảnh lấy từ header, không tin dữ liệu nén: PNG 20.000×20.000 toàn số 0 chỉ 5 KB nhưng `PdfImages` (PNG alpha) giải mã ra 1,6 GB. `OoxmlPackageGuard` đọc 32 byte đầu mỗi entry nhị phân, PNG/GIF/BMP quá 4096×4096 điểm → `DocumentSecurityException`. JPEG không giới hạn vì PDFBox chép thẳng (`JPEGFactory` chỉ đọc header); `pictureSize` của DOCX (khi drawing không khai kích thước) nay cũng chỉ đọc header thay vì `ImageIO.read`.
- `java.util.zip.ZipInputStream` đọc sai Zip64 data descriptor (8 byte kích thước, local header không có extra Zip64) mà SXSSF của POI và các bộ ghi dạng stream tạo ra → "invalid entry size (expected 0 but got N bytes)". Guard và `OoxmlFormatDetector` dùng `ZipArchiveInputStream` của Commons Compress — chính reader POI mở gói.

Heap theo kích thước file (renderer production, `LargeInputProfileReportTest`, máy dev 16 CPU):

| File tổng hợp | Byte vào | 1 render | 4 đồng thời |
|---|---|---|---|
| DOCX 4 ảnh nhiễu 1500×1000 | 19,5 MB | 2 trang, 1,6 s (heap tối thiểu 176 MB) | OOM |
| DOCX 60.000 đoạn | 171 KB | PAGES sau 3,7 s | OOM |
| DOCX 20.000 đoạn | 59 KB | 417 trang (heap tối thiểu 128 MB) | 417 trang |
| XLSX số 10 cột | 2 MB | 898 trang, 10 s | OOM |
| XLSX số 10 cột | 19 MB | OOM | OOM |

Heap một render DOCX tăng ~0,28 MB mỗi trang (5.000 đoạn/105 trang 48 MB, 20.000 đoạn/417 trang 128 MB), gấp ~40 lần XML; DOCX ảnh cần ~9 lần byte vào (gói POI, bản sao ảnh, stream PDF, bộ đệm đầu ra). Corpus thật: XML giải nén tối đa 1,0 MB mỗi file, heap tối thiểu tối đa 56 MB. Vậy `maxInputBytes` 20 MB và `maxPages` 1000 cho phép file cần 150–300 MB mỗi render (XLSX dày còn hơn), trong khi 512 MB / 4 render chỉ chừa ~115 MB mỗi render.

Chốt (DECISION-013): giới hạn theo **byte XML giải nén** thay vì byte vào — XML là thứ POI dựng thành DOM và layout biến thành trang, còn ảnh được chép thẳng. Quét 4 render đồng thời trong 512 MB: DOCX chữ 2,5 MB XML/417 trang được, 3,8 MB/625 trang OOM; XLSX 4,2 MB/400 trang được, 8,5 MB/800 trang OOM. `maxXmlBytes` = 2 MB (~2× template thật lớn nhất) và `maxPages` = 300 (~7× corpus). Guard đếm XML khi inflate nên file bị từ chối trong ~0,2 s, trước khi POI parse. Kiểm bằng file sát giới hạn: DOCX chữ 16.000 đoạn (2,0 MB XML) dừng ở PAGES 300, DOCX bảng 4 cột 7.800 hàng 166 trang, XLSX 4.900 hàng 196 trang — cả ba chạy 4 đồng thời.

Giới hạn XML không chạm ảnh: DOCX ảnh nhiễu 10,5 / 15,0 MB chạy 4 đồng thời, 19,5 MB OOM (~9× byte vào mỗi render: gói POI, bản sao ảnh, stream PDF, bộ đệm đầu ra). Chốt (DECISION-014): hạ `maxInputBytes` production từ 20 xuống **15 MB**; giới hạn workflow upload template phải hạ tương ứng ở A5. Đo lại: DOCX 15.020.971 byte (3 ảnh) render 4 đồng thời trong `-Xmx512m`, chậm nhất 1,82 s; DOCX 19.526.592 byte (4 ảnh) bị `INPUT_BYTES` trước parse trong tối đa 37 ms. Toàn bộ bảng `LargeInputProfileReportTest` kết thúc bằng số trang hoặc `INPUT_BYTES`/`XML_BYTES`, không còn OOM.

## Chạy lâu và so với Gotenberg (D23, đo 22/09/2026)

Rò rỉ đo bằng heap **còn giữ sau full GC** (`System.gc()` hai lần rồi `MemoryMXBean` heap used) ở cuối mỗi vòng render cả tập file, trong JVM con (`RenderResourceProfile.soak`) — không đo heap used lúc đang chạy (rác sống ngắn lên xuống hàng trăm MB) và không đo trong JVM test (Surefire/JUnit giữ đồ riêng). Renderer giữ lại thứ gì theo mỗi render thì con số này tăng đều theo vòng rồi OOM ở `-Xmx` production.

Corpus thật (32 file, renderer production, 4 render đồng thời, `-Xmx512m`): 150 vòng, 4.800 render, heap giữ lại 45,4 → 45,6 MB (+0,2 MB, ~40 byte mỗi render, không tăng dần) — nền ~45 MB là font đóng gói và cache PDFBox/POI dùng chung, không phụ thuộc số render. Không cần cơ chế làm mới renderer định kỳ ở workflow.

Gotenberg 8.34.0 (image `-libreoffice`, cấu hình mặc định như container dev của workflow) xử lý **tuần tự**: thông lượng 1,0 chuyển đổi/s dù 1 hay 4 yêu cầu đồng thời, nên với 4 đồng thời độ trễ chủ yếu là xếp hàng (p50/p95 3,4/8,1 s). pdf-maker cùng file: p50/p95 104/452 ms (1 luồng), 147/589 ms (4 luồng, 18,8/s). Độ trễ Gotenberg tính cả upload/download HTTP trên localhost; pdf-maker là một render trong JVM, không tính đọc file.

## Bẫy thư viện

- **PDFBox 3 tự áp GSUB** (`ccmp`, `liga`, `clig` cho chữ Latin) trong `showText` với font Type0 có bảng GSUB. Word mặc định không dùng ligature, và glyph ligature trích ra không có chữ: Carlito (thay Calibri) biến "ti" thành một glyph nên "creation" trích thành "crea on" — placeholder chứa "ti" sẽ không tìm thấy. `PdfFontKit` tự parse TTF và gọi `TrueTypeFont.setEnableGsub(false)` (có từ fontbox 3.0.7) trước `PDType0Font.load`. Khoá bằng `DocxOfficeFidelityE2eTest.textKeepsEveryCharacterWithoutLigatures`.

- `poi-ooxml-lite` thiếu schema cho kiểu Word hay dùng (vd `CTTblPrBase` của style "Table Grid") → `SchemaTypeLoaderException`; core dùng `poi-ooxml-full` (workflow cũng vậy).
- Chỉ đổi `poi.version`/`pdfbox.version` **không** tái hiện classpath của workflow: Maven mediate theo độ sâu nên workflow (khai commons-lang3 trực tiếp, Spring Boot quản lý thêm) nhận commons-lang3 3.20.0 trong khi build này nhận 3.16.0 bắc cầu từ cây POI 5.4.1; bản Spring Boot 4 còn đổi commons-io/codec/logging, log4j-api. Profile `workflow-deps`/`workflow-deps-next` ghim cả cây qua `dependencyManagement` trong profile (không đặt ở `dependencyManagement` chính để không áp phiên bản lên ứng dụng dùng thư viện). Jar xmlbeans ghi `Implementation-Version` trong section theo package chứ không ở main attributes.
- DOM của XmlBeans không hỗ trợ `Node.getTextContent()` → tự gom text node.
- XmlBeans **không** gán kiểu cho nội dung bên trong `a:graphicData` (nội dung lax): cursor trên `w:txbxContent` chỉ trả `XmlAnyTypeImpl`, nên `DocxBlockLayouter.blocksOf` không thấy `CTP` nào. Cách chạy được: `XmlBeans.nodeToXmlObject(node).copy().changeType(CTTxbxContent.type)`. Lưu ý `copy()` ném `ConcurrentModificationException` nếu còn cursor đang select trên cùng store, và `CTP.Factory.parse(XmlBeans.nodeToXmlStreamReader(node))` trả về CTP **rỗng** (không lỗi) — đừng dùng.
- `XWPFParagraph` dựng lại từ CTP đã copy vẫn lấy đúng part qua `IBody` truyền vào, nên `r:embed` của ảnh trong text box vẫn tra được.
- `PDFTextStripper` vẫn trích text bị clip → ô ẩn phải bỏ hẳn, không chỉ clip.
- `getFontSizeInPt` trên PDF Word có thể báo sai cỡ (12 thay 13) → so bề rộng glyph, đừng tin cỡ.
- POI `ZipSecureFile` chặn entry có tỉ lệ nén > 100× ("Zip bomb detected"). Ảnh lớn một màu nén DEFLATE vượt ngưỡng → pdf-maker từng từ chối file mà Gotenberg vẫn chuyển được. Đã sửa trong `OoxmlPackageGuard.open`: **không** hạ `ZipSecureFile.setMinInflateRatio()` vì đó là biến static toàn JVM dùng chung với workflow-module, mà nén lại gói bằng `Deflater.NO_COMPRESSION` rồi mở lần hai. An toàn vì `inspect` đã bơm từng entry và chặn theo số byte thật + tỉ lệ giãn của cả gói trước đó. POI báo lỗi này bằng **message** chứ không bằng kiểu exception riêng, nên phải dò chuỗi "Zip bomb detected" trên cả chuỗi cause.
- PDFBox `LosslessFactory` mã hoá lại PNG có alpha bằng predictor thử **mọi** bộ lọc PNG trên từng hàng: watermark RGBA 987×1533 của `hd-daukhi`/`hd-hkd`/`hd-jtk` chiếm ~1,2 trong 1,5 giây render. Công tắc tắt predictor là static toàn JVM (dùng chung với workflow) nên không bật; `PdfImages` tự giải mã PNG có alpha (colour type 4/6) rồi ghi RGB + soft mask nén Flate thẳng. Mọi renderer tạo ảnh qua `PdfImages.create`. Khoá bằng `PdfImagesTest`.
- POI trả **bản sao mới** của byte ảnh mỗi lần gọi → cache ảnh theo identity mảng (`IdentityHashMap<byte[], …>`) không bao giờ trúng; watermark header bị nhúng lại ở mọi trang. `DocxCanvas` cache theo nội dung (`ByteBuffer.wrap`). Khoá bằng `DocxOfficeFidelityE2eTest.headerPictureIsEmbeddedOnceForAllPages`.
- POI `XSSFColor` của `IndexedColors` tra được RGB vì cell style mang theo bảng màu của workbook → nền vàng `XlsxTemplateHighlighter` tô vẫn ra đúng (1,1,0), không cần tự dựng bảng màu indexed.
- Word báo "tệp bị hỏng" nếu `customXml/*` hoặc ngày (W3CDTF), boolean trong `docProps/*` bị sửa.

## Bẫy môi trường (Windows, máy gốc)

- Bash heredoc/perl nuốt `\\` trong Java string và biến `\t` trong đường dẫn thành tab → viết file có backslash bằng editor, không bằng heredoc.
- Python 3.14: đặt `PYTHONIOENCODING=utf-8` khi in tiếng Việt.
- Word COM: `Documents.Open` với đủ 15 tham số, `ReadOnly=false` trên bản copy trong `%TEMP%`; gọi thẳng từng bị treo → mỗi file một `Start-Job` + timeout.
- Excel COM trả `RPC_E_SERVERCALL_RETRYLATER` (0x8001010A) lúc khởi động → phải thử lại.
- Maven `clean` thất bại nếu một shell đang đứng trong thư mục `target`.
- PowerShell 5.1 `Get-Content -Raw` đọc file UTF-8 không BOM theo cp1252 và `Set-Content -Encoding utf8` ghi thêm BOM → sửa file Java bằng PowerShell làm hỏng chữ tiếng Việt và ký tự như `‐`. Sửa file bằng editor/Python (`encoding='utf8'`).

## Font engine (`fisca-font-engine`)

- Giới hạn input không tin cậy: font ≤ 64 MiB (`SfntFont.MAX_FONT_BYTES`), ≤ 512 table, `unitsPerEm` 16..16384, mọi mảng cấp phát theo độ dài table đã kiểm tra với kích thước file (không theo số đếm trong file). Mọi lỗi là `FontFormatException`; CFF2 (font biến thiên) và `ttcf` truyền thẳng vào `FontFaces.load` là `UnsupportedFontFormatException`. Font `OTTO` có bảng `CFF ` được `CffFontFace` đọc (xem "Font CFF/OpenType"). Checksum table không kiểm.
- Bẫy đã gặp: kiểm tra biên `offset + length > size` tràn số với offset gần `Long.MAX_VALUE` — viết `offset > size - length`.
- cmap chọn theo ưu tiên (3,10) > (0,4)/(0,6) > (3,1) > (0,0..3), format 12 thắng khi bằng hạng; subtable hỏng thì thử cái kế, hết thì lỗi. Ánh xạ trỏ ra ngoài `numGlyphs` coi như không hỗ trợ.
- `supportsCodePoint` = cmap cho glyph trong 1..glyphCount-1; glyph 0 (.notdef) không bao giờ là ký tự thật. `TextMeasurer` đo ký tự thiếu bằng advance của .notdef.
- `name` tên Mac Roman giải mã ISO-8859-1 (chỉ đúng phần ASCII); bản ghi name hỏng bị bỏ qua thay vì làm hỏng font.
- Test oracle FontBox chạy cả với `-Pworkflow-deps` (FontBox 3.0.7).

## Nhúng font Unicode trong Fisca writer (phase 2A; subset từ phase 2B, xem mục sau)

- Luồng: `PdfDocumentHandle.embedTrueTypeFont(bytes)` → `TrueTypePdfFont` (font engine + CID) → Type0 (Identity-H, ToUnicode) → CIDFontType2 (W, DW, CIDToGIDMap) → FontDescriptor → FontFile2 (từ phase 2B là TTF đã subset, `/Length1`, Flate khi writer nén). Các object này dựng lúc `write` (`PdfDocumentWriter.addDeferred`) từ các CID đã gán đến thời điểm đó; gọi `write` lại sau khi vẽ thêm sẽ phản ánh chữ mới.
- CID: gán theo thứ tự dùng đầu tiên, CID 0 = .notdef, mỗi code point một CID riêng (kể cả khi chung glyph, để ToUnicode trả đúng ký tự), tối đa 0xFFFF (mã 2 byte), vượt thì `IllegalStateException`. Mã hoá theo code point; ký tự font không có ném `MissingGlyphException` và không gán CID nào (cả với font standard-14, theo WinAnsi).
- Số trong FontDescriptor (`FontDescriptorValues`), thang 1000 đơn vị/em, làm tròn nửa lên bằng số nguyên: BBox từ `head`; Ascent/Descent ưu tiên OS/2 typo (nếu có và không cùng bằng 0) → hhea → OS/2 win (winDescent là độ lớn, đổi dấu); CapHeight: OS/2 sCapHeight (v2+) → đỉnh glyph 'H' → Ascent; ItalicAngle từ `post`; StemV **ước lượng** `50 + (weight/65)²` vì TTF không có dữ liệu stem (chỉ là gợi ý khi thay font). Flags: Nonsymbolic luôn bật, không bao giờ Symbolic; FixedPitch từ `post`; Serif nếu family class 1–5 hoặc 7; Script nếu 10; Italic nếu fsSelection bit 0 hoặc góc ≠ 0; không đặt ForceBold/AllCap/SmallCap.
- `/W` liệt kê rõ `0 [w0 w1 … wN]` cho mọi CID đã gán (advance từ hmtx của font engine); `/DW` = advance của .notdef, chỉ là dự phòng.
- ToUnicode: `bfchar` mỗi CID, khối ≤ 100 dòng, đích UTF-16BE (code point > U+FFFF thành cặp surrogate).
- Bẫy: PDFTextStripper chỉ đọc đúng tiếng Việt nhờ ToUnicode; `PDType0Font.getWidth(cid)` đọc `/W` nên dùng để đối chiếu độ rộng.
- Font engine bổ sung `post` (italicAngle, isFixedPitch) và OS/2 familyClass/xHeight/capHeight để không phải đoán.

## Subset TrueType (phase 2B, `vn.fisca.font.subset`)

- Luồng: GID đã dùng (+ GID 0) → đóng bao composite (`GlyphDependencyResolver`) → đánh số lại → dựng bảng → `SfntSubsetWriter`. Writer gọi `TrueTypeSubsetter.subset(...)` trong `TrueTypePdfFont.build` (lúc `write`, sau khi biết toàn bộ glyph của cả tài liệu); không cache nên `write` lần hai sau khi thêm chữ sinh subset mới. Widths/ToUnicode vẫn theo CID và metrics font gốc (advance không đổi); chỉ `CIDToGIDMap` đổi sang GID mới.
- GID mới: glyph giữ lại sắp tăng dần theo GID gốc, đánh 0,1,2,… (.notdef luôn là 0); tất định, không phụ thuộc thứ tự gọi.
- glyf: simple glyph copy nguyên byte; composite copy nguyên byte (flags, đối số, transform, instructions) chỉ thay `glyphIndex` từng component bằng GID mới. Mỗi glyph căn 4 byte (đệm 0x00), glyph rỗng không chiếm chỗ. loca luôn dạng dài (uint32) → `head.indexToLocFormat = 1`. hmtx: mỗi glyph một cặp (advance, lsb) copy từ gốc → `hhea.numberOfHMetrics` = số glyph. `maxp.numGlyphs` đúng; các giới hạn maxp khác giữ nguyên (vẫn là cận trên hợp lệ). `head.checkSumAdjustment` tính lại cuối cùng (`0xB1B0AFBA − tổng checksum cả file`); checksum bảng `head` trong directory tính với adjustment = 0.
- cmap dựng mới từ (code point → GID mới) mà tài liệu dùng: (3,1) format 4 cho BMP (bỏ U+FFFF vì dành cho segment kết), thêm (3,10) format 12 nếu có code point > U+FFFF, hoặc nếu format 4 vượt 65535 byte thì chỉ format 12. Không bao giờ giữ cmap gốc (trỏ GID cũ).
- name: giữ mọi bản ghi gốc, thay PostScript name (ID 6) bằng `ABCDEF+Tên`; thêm bản ghi Windows nếu thiếu; bỏ bản ghi language-tag (≥0x8000). post: format 3.0 (không tên glyph), giữ italicAngle/underline/isFixedPitch. OS/2: `usFirstCharIndex/usLastCharIndex` lấy từ cmap mới; các bit Unicode range, xAvgCharWidth, metrics giữ nguyên của font gốc (bao hàm subset, không sai). hhea giữ các metrics khác.
- Bảng giữ nguyên byte: `cvt `, `fpgm`, `prep`, `gasp` (hinting, không chứa GID). **Mọi bảng khác bị bỏ** (allow-list): GSUB/GPOS/GDEF/kern/hdmx/LTSH/VDMX/vhea/vmtx/VORG/COLR/CPAL/SVG/sbix/CBDT/CBLC/DSIG/biến thiên… vì tham chiếu GID cũ hoặc chữ ký sẽ sai. Subset không có shaping/kerning; PDF không cần vì chữ đã được layout trước.
- Tag: 6 chữ A–Z từ SHA-256(font) ⊕ GID giữ lại ⊕ (code point, GID) của cmap; không dùng random/thời gian/hashCode. Cùng input → cùng byte; thêm glyph → tag khác (trường hợp thường).
- Giới hạn (input không tin cậy): lồng composite ≤ 32 (`MAX_COMPOSITE_DEPTH`), ≤ 512 component/glyph, glyph ≤ 65535, font vào/ra ≤ 64 MiB. Chu trình composite, component GID ngoài font, loca sai/giảm/vượt glyf, glyph cụt, instructions vượt glyph, bảng thiếu/ngắn đều là `FontFormatException`; GID/code point/tên do caller đưa sai là `IllegalArgumentException`. Đệ quy bị chặn bởi độ sâu nên không `StackOverflowError`. Test fuzz 400 font hỏng (`CompositeAndMalformedFontTest`) chỉ cho phép hai loại exception này.
- Bẫy test: `loca` của font mini tự dựng có độ dài glyph đã đệm → so byte phải bỏ phần đệm; FontBox `getUnicodeCmapLookup()` ném `IOException` (không dùng trong lambda).
- Chưa làm (lúc phase 1; CFF và TTC đã làm sau, xem dưới): CFF2, WOFF/WOFF2, font biến thiên, GSUB/GPOS/kern, màu (COLR/SVG), nhúng cùng font hai lần vẫn hai object.

## PDF backend (phase 1 thay PDFBox)

- Ranh giới PDFBox: chỉ `fisca-pdf-backend-pdfbox` được dùng kiểu vẽ của PDFBox trong module mới; `NoPdfboxInFiscaModulesTest` (module writer) khoá việc core/backend-api/writer không import `org.apache.pdfbox|fontbox` và pom của chúng không khai báo PDFBox (writer chỉ có test scope để làm oracle).
- Sau phase 3C, DOCX, XLSX và PPTX đều đi qua PdfBackend; core không còn import PDFBox/FontBox (chỉ `fisca-pdf-backend-pdfbox`). Xem PHASE3A/3B/3C_*_BACKEND.md.
- Writer: xref offset lấy từ `CountingOutputStream` (byte thực ghi), mỗi entry đúng 20 byte; object đánh số theo thứ tự tạo (catalog = 1, page tree = 2, trang/content thêm lúc `write`) nên cùng input cho cùng byte. Stream nén Flate mặc định, `new FiscaPdfBackend(false)` để đọc operator khi debug.
- `Charset.forName("windows-1252")` là WinAnsi cho standard-14; ký tự ngoài bảng (vd. tiếng Việt) ném `IllegalArgumentException`, không bỏ im lặng — chờ Font Engine (Type0/CIDFont, ToUnicode).

## DOCX backend bridge (phase 3A, 06/10/2026)

- **Giữ advance đã làm tròn**, không lấy design-unit width chính xác rồi cho rằng layout sẽ giống cũ.
  PDFBox ghi /W làm tròn từng glyph về 1/1000 em; width chưa làm tròn làm đổi điểm ngắt dòng DOCX-TPL-005.
  TextMeasurer.pdfAdvance (font engine) giữ quy tắc này, trong khi measure/measureCodePoint vẫn trả width chính xác.
  Frozen PDFs từ 5c1cee4 không được ghi lại khi chạy test.
- DOCX dùng RenderFontResource (FontFace + PdfFont handle); layout không đo bằng handle writer.
  FontProgram cache FontFace; document font handle cache SHA-256 bytes, có ownership guard, không cache global.
- embedDocumentFont nhúng subset và ghi FontBBox [descent,capHeight] trên cả hai backend để giữ hộp placeholder.
  API embedTrueTypeFont generic vẫn có semantics của phase trước; không thay descriptor của mọi caller một cách âm thầm.
- Một ảnh RGBA 4096x4096 cần khoảng 64 MiB để decode. Không giữ thêm raw RGB+alpha toàn ảnh cho mỗi render:
  nén theo hàng, đưa các stream Flate vào document API. Test tài nguyên 512 MB/4 render của renderer mặc định vẫn xanh.
- JPEG pass-through phải kiểm source SOF (precision/components); số component của ImageIO output có thể là 3
  dù JPEG source là CMYK. Chỉ pass-through RGB/gray 8-bit; encoding khác dùng đường decode, lỗi reader phải visible.
- PNG alpha phải ghi SMask; không vẽ lên nền trắng trước rồi bỏ alpha. Test đọc alpha=128/0 từ PDF và đối chiếu bitmap.
- TransformMatrix.multiply là A×B (áp B trước A); giữ các phép xoay quanh tâm và toạ độ bottom-left hiện có.
- DOCX TTC chưa hỗ trợ bởi font engine: báo font substitution sang default TTF. Discovery/probe TTC cũ nằm trong
  InstalledFontDiscovery (adapter) để giữ behavior XLSX/PPTX; không thêm TTC/CFF/shaping vào engine trong phase này.
- Parity 8 tài liệu/34 trang: cả PDFBox adapter và Fisca **0 different pixels, 0 MAE, 0 max-tile MAE** ở 96 DPI.
  Ngưỡng test 0.5% / 0.25 / 4 cho metric cuối là MAE trong vùng 64x64, tránh chữ lệch bị lề trắng che.
  Đây là parity với renderer cũ trên fixture đã commit, không phải một lần nghiệm thu mới của corpus riêng tư/Office.

## XLSX backend bridge (phase 3B, 06/10/2026)

- XLSX layout đã hiệu chỉnh theo số của PDFBox, không theo font gốc: `getStringWidth` (advance làm tròn 1/1000 em, nên dùng
  `TextMeasurer.pdfAdvance` như 3A) và FontDescriptor (`ascent/descent` = hhea × 1000/upem trong float, `capHeight`, `italicAngle`)
  cộng win metrics từ OS/2 cho độ cao dòng fit. `RenderFontResource.width/vertical` tái tạo đúng các phép float này;
  `XlsxBackendBridgeTest.measurementAndVerticalMetricsMatchPdfbox` so exact với PDFBox/FontBox, nên đổi công thức sẽ đỏ ngay.
- PDFBox `capHeight` khi OS/2 < v2 (DejaVuSans là v1, dài 86 byte) = đỉnh glyph `H` (729,0039), không phải typoAscender + typoDescender.
- Ảnh trong sheet chỉ in nếu ô neo nằm trong used range; used range tính từ ô có giá trị/fill/viền, không tính từ ảnh. Fixture ảnh cần
  một ô có chữ bên dưới ảnh. (Hành vi cũ, giữ nguyên.)
- PDFBox ghi `/ID` ngẫu nhiên ở trailer mỗi lần save: so byte hai lần render cùng backend phải che `/ID`; so bitmap/text thì không cần.
- `PdfCanvas.clip()` ghi `W n` (kết thúc path không tô); `setLineDash` ghi `[a b] phase d`. Dash/clip là state của đồ hoạ nên
  nằm trong `q … Q`; viền phải đặt lại dash `[] 0 d` sau mỗi nét, như renderer cũ.
- Cache ảnh theo nội dung (POI trả bản sao byte mới mỗi lần gọi `getData()`); PDFBox adapter của XLSX giờ nhúng ảnh lặp một lần.
- Harness capture oracle (render bằng renderer cũ) chạy ở bản sao `git archive 72c21c6`, không commit; inputs sinh bằng `XlsxBackendFixtures`.

## PPTX backend bridge (phase 3C, 06/10/2026)

- `Matrix` của PDFBox **tiền nhân**: `T(c).rotate(r).scale(s).translate(-c)` áp `translate(-c)` lên điểm trước. `TransformMatrix.multiply` là "áp other trước", nên cùng phép đó viết `T(c)·R·S·T(-c)`; đảo thứ tự cho ra hình khác (`PptxBackendBridgeTest.transformCompositionMatchesPdfboxMatrixOrder` khoá).
- Alpha là state đồ hoạ (`gs`): chỉ an toàn vì renderer bọc mỗi fill/stroke trong `q … Q`. Renderer cũ tạo ExtGState mới cho mỗi shape; giờ cache theo (loại, giá trị) trong document. Một ExtGState chỉ mang một khoá (`/ca` hoặc `/CA`), như cũ, để fill alpha không đổi stroke alpha.
- Shape xoay cho vài pixel antialias khác khi cộng dồn ma trận bằng double thay vì float của `Matrix`: dưới 0,0012%, không cần mô phỏng float.
- `RenderFontKit.load` nhúng font mặc định ngay cả khi slide không dùng, nên file Fisca có thể nặng hơn 1 font so với số font dùng thật (PDFBox cũ cũng vậy).
- PPTX không đọc opacity của ảnh/shape qua `alphaModFix`; chỉ alpha của màu solid (`a:alpha`). Giữ nguyên, thêm sẽ là tính năng mới.
- Capture oracle chạy trên cây sạch `3748844` bằng test tạm (đã xoá); inputs sinh bằng `PptxBackendFixtures`. Chạy hai `mvnw` song song trên cùng cây làm `clean` đè nhau và sinh lỗi ảo: luôn chạy tuần tự.
- `LargeHostileInputE2eTest.imageHeavyDocumentsAreBoundedByTheProductionInputLimit` (DOCX, `-Xmx512m`) từng OOM một lần ở profile `workflow-deps-next` rồi pass khi chạy lại; nhạy với bộ nhớ máy.

## Phase 4 — tách PDFBox khỏi runtime (06/10/2026)

- Khai báo trực tiếp dependency `scope=test` **thắng** scope compile transitive của cùng artifact: đừng khai báo lại `pdfbox` test trong core, consumer sẽ mất PDFBox. Tests nhận PDFBox qua adapter.
- Backend được tìm bằng ServiceLoader theo type (TCCL, rồi loader của backend-api); trùng type là lỗi, không dựa thứ tự. `LinkageError` khi tạo backend → `PdfBackendUnavailableException`.
- `FontFamilyFaces.face` cho mặt Regular thiếu rơi về Italic/Bold. Họ chia giữa TTC và TTF (Cambria trên Windows: Regular trong `cambria.ttc`) nên rơi **im lặng** khi `.ttc` không được index. Họ chỉ có trong TTC (Microsoft YaHei) vẫn có warning.
- Scanner TTF mới đọc bảng directory + name/OS-2/head, không đọc cả file; bằng đúng `InstalledFontDiscovery` trên toàn bộ `C:\Windows\Fonts` (Mac Roman giải mã ISO-8859-1).
- `mvnw install` ghi đè `~/.m2/.../vn/fisca/*:0.2.1`; workflow-module có thể đọc các bản này.

## Phase 5 — PDFBox tuỳ chọn (07/10/2026)

- Mặc định backend là `FISCA`; core chỉ có adapter/`pdfbox`/`fontbox` ở `scope=test` (oracle). Enforcer `no-pdfbox-at-runtime` giữ cho cây production sạch; module nào cần guard phải khai báo plugin (cấu hình nằm ở pluginManagement của parent).
- TTC: member được index nhưng `renderable()==false`. `FontLibrary.usable` loại họ có Regular trong TTC để thay cả họ + warning; đừng để `FontFamilyFaces.face` tự chọn Italic cho Regular thiếu.
- `mvnw -pl <module> test` (không `-am`) đọc jar `0.2.1` cũ trong `~/.m2`, không phải code đang sửa: kiểm dependency/test cross-module dùng `-am`.
- Test nạp lớp bằng child JVM `-verbose:class`; `PdfBoxBackendProvider` được ServiceLoader nạp nhưng không chạm PDFBox.

## PDF reader (Phase 6A)

- `PdfCursor` đệm 8 KiB trên `PdfSource`; tokenizer/parser tạo cursor riêng cho mỗi lần đọc nên đọc `/Length` gián tiếp giữa chừng không làm hỏng vị trí.
- Xref entry COMPRESSED dùng `offset` làm số object stream và `generation` làm chỉ số trong stream; so khớp generation của tham chiếu phải coi là 0 (đã từng làm mọi object nén thành null).
- Hybrid: đối tượng nén được đánh dấu `f` trong bảng classic; thứ tự gộp trong một revision là classic in-use → `/XRefStm` → classic free.
- Offset trong PDF tính từ `%PDF-`, không phải đầu file (`OffsetPdfSource`).
- Test nào cần `fisca-pdf-core` mới (vd `PdfRectangle`) phải chạy với `-am`: `-pl fisca-pdf-reader` đơn lẻ dùng bản core đã cài trong `~/.m2`.

## PDF manipulation (Phase 6B)

- Khoá ánh xạ phải gồm **tài liệu nguồn**: merge hai file đều có `12 0 R` là hai object khác nhau. Dùng identity `PdfReadDocument` (WeakHashMap), không dùng số object.
- Không bao giờ sao chép chung `/Page` hay `/Pages` qua tham chiếu (annotation `/P`, Dest, `/Parent`): sẽ kéo cả page tree nguồn vào. Trang chỉ được import qua `importPage`; tham chiếu tới trang chưa import được cấp một slot và bị `null` khi ghi nếu trang đó không có trong output (mảng Dest bắt đầu bằng ref chết → cả mảng thành null).
- Ghi lại phải **nén số** (chỉ object đạt tới từ catalog/info): slot dành chỗ cho trang bị xoá, object chỉ nguồn cũ, `/Length` gián tiếp đều biến mất; thứ tự khám phá cố định nên output tất định (test so byte).
- `PdfStream.of` copy mảng byte và cấm `/Length`; stream đọc từ file mang `/Length` gián tiếp → dùng `PdfStream.withDictionary` (không copy, từ điển đã bỏ Length).
- `-Pworkflow-deps-next`: `LargeHostileInputE2eTest` (child JVM `-Xmx512m`, 4 render song song) OOM **ngắt quãng** trên máy này, kể cả ở HEAD aecdccb chưa sửa gì (2/2 lần chạy baseline 07/10/2026 lỗi, lần chạy đầy đủ sau Phase 6B qua); bộ nhớ tuỳ tải máy, không liên quan manipulation.

## PDF editing (Phase 6C)

- Bọc nội dung gốc bằng `q`…`Q` (hai stream dùng chung) chứ không sửa nó: nội dung gốc có thể để lại CTM/clip/màu/alpha; overlay phải chạy trong state mặc định. Stream gốc giữ nguyên object nên không cần decode (filter lạ vẫn sửa được).
- Resources phải copy-on-write ở tầng category: `/Resources 20 0 R` có thể dùng chung nhiều trang; sửa object 20 sẽ làm trang khác nhận watermark. Tên mới chỉ cần không đụng tên có sẵn trong đúng category.
- Font TTF của writer dựng object lúc `write()` (CID chỉ biết khi hết văn bản): `PdfOutputDocument` giữ chỗ và dựng vào bản sao danh sách object mỗi lần ghi, nên `write()` gọi nhiều lần không nhân đôi object. Font trùng nội dung (SHA-256) phải dùng **cùng một** `TrueTypePdfFont` kể cả khi người gọi tạo nhiều `PdfOverlayFont` (`canonicalFont`), nếu không hai bảng CID tách nhau.
- ImageIO trả `TYPE_INT_ARGB` cho mọi PNG có kênh alpha, kể cả alpha 255 hết: phải phát hiện alpha đặc để không tạo SMask (và không ép PDF 1.4).
- PDFBox trích văn bản kiểu `sortByPosition` sẽ trộn chữ overlay xoay vào chữ gốc; kiểm "chữ gốc còn nguyên" bằng trích theo thứ tự stream (`setSortByPosition(false)`), và coi chữ xoay 45° là bị cắt dòng (bỏ khoảng trắng rồi so).
- `UserUnit` không đổi hệ toạ độ user-space; PDFBox bỏ qua nó khi render, nên test vị trí dựa vào kích thước ảnh render, không dựa số tuyệt đối.

## PDF extract (Phase 6D)

- Ma trận hiển thị theo `/Rotate`: 0 → (1,0,0,-1,-llx,ury); 90 → (0,1,1,0,-lly,-llx); 180 → (-1,0,0,1,urx,-lly); 270 → (0,-1,-1,0,ury,urx) (y hướng xuống, gốc góc trên trái của trang đã xoay).
- Font subset do PDFBox nhúng **không có bảng `cmap`**; test Type0 không ToUnicode phải nhúng font đầy đủ (`PDType0Font.load(doc, stream, false)`).
- PDFBox đổi CMYK qua ICC; ta dùng công thức thô, nên test CMYK so với công thức chứ không so PDFBox.
- `appendRawCommands` của PDFBox ghi ASCII: byte ngoài ASCII thành `?`. Test ảnh inline dùng `/F [/AHx /Fl]`.
- Kết quả surefire in ra file báo cáo, không ra console khi chạy `-q`.

## PDF optimize (Phase 6E)

- Chỉ khử trùng stream có từ điển không chứa tham chiếu gián tiếp: hai stream giống byte nhưng trỏ tới resources khác nhau không phải là một.
- Không đụng `/Type /Metadata` (XMP phải đọc được dạng thô), ảnh có `/Mask` mảng (colour-key cần màu chính xác), `ImageMask`, JPX/JBIG2/CCITT.
- DPI của ảnh lấy theo lần vẽ **nhỏ nhất** trên mọi trang (`PdfContentExtractor`), nên ảnh vẽ to ở một chỗ không bị làm mờ.
- Ảnh nét (biểu đồ, chữ quét) giữ lossless: “ảnh chụp” khi lưới mẫu 64×64 có > max(256, ¼ số mẫu) màu khác nhau.
- File Word/Excel xuất sẵn chủ yếu là font: tiết kiệm 5–15% (mẫu corpus); ảnh chụp 600 dpi giảm > 99% ở MEDIUM.

## PDF → DOCX (Phase 6F)

- Nối dòng dựa trên "dòng trước đã bị ngắt": từ đầu của dòng sau không vừa phần còn lại tới mép phải của cột. Mép phải chỉ tính từ các dòng gần (±4,5 em theo chiều dọc) chồng lên theo chiều ngang, nếu không đoạn có thụt phải riêng sẽ bị tách từng dòng.
- `<w:pageBreakBefore/>` không có `w:val` nghĩa là bật (ECMA-376), nhưng `XWPFParagraph.isPageBreak()` của POI đọc thành tắt: test kiểm `isSetPageBreakBefore()`.
- Khoảng cách trước đoạn tính theo baseline: `spaceBefore = Δbaseline − cỡ chữ × 1,15 × hệ số giãn dòng` (Word đặt dòng đơn ≈ 1,15 em với Arial/Times).
- Section không được kết thúc bằng bảng: luôn ghi một `<w:p/>` trước `sectPr`.

## Font tiếng Việt và font quốc tế (Phase 6G)

- Văn bản gõ bằng font TCVN3/VNI được lưu dưới dạng ký tự cp1252/Latin-1 của byte font (`Céng hoµ`), có khi ở vùng riêng U+F0xx (font symbol). Bảng mã sinh từ bảng của vietunicode.sourceforge.net; test round-trip mọi chữ cho cả 4 bảng mã.
- VNI là hai byte cho một chữ: nguyên âm rồi byte dấu; byte dấu của chữ hoa = byte dấu chữ thường − 0x20, nên giải mã theo cặp và lấy hoa/thường theo nguyên âm. Ở trích chữ PDF, chỉ giải mã khi cả span đã ghép xong (nguyên âm và dấu có thể là hai glyph liền nhau).
- TCVN3 chỉ có chữ thường (cộng 7 chữ hoa cơ bản); font `.VnTimeH` vẽ chính các byte đó thành chữ hoa, nên tên kết thúc bằng `H` sau chữ thường → viết hoa sau khi giải mã. Đừng cắt hậu tố `Black/Medium…` khi dò tên (`.VnBlack` là một font).
- Văn bản đã chuyển sang Unicode nhưng vẫn giữ tên font cũ: nếu chữ đã có ký tự Việt Unicode (U+1EA0–1EF9, Ă Đ Ơ Ư…) thì để nguyên.
- Thành viên `.ttc` được tách thành `.ttf` độc lập (bảng chép lại, căn 4 byte, sửa offset) lúc `FontProgram.bytes()`; bảng dùng chung giữa các thành viên bị chép mỗi lần, chấp nhận được vì chỉ thành viên được dùng mới bị tách. Scanner index thành viên có `glyf` hoặc `CFF `; thành viên CFF được tách thành `.otf` theo cùng cách.
- Font dự phòng được đọc lười: chỉ khi ký tự không có trong các font trước nó; kết quả theo từng code point được cache trong `RenderFontKit`. Dấu kết hợp đi theo chữ trước nó để không bị tách khỏi chữ ở font khác. Ký tự điều khiển không bao giờ đi tìm font dự phòng (PPTX dùng VT làm xuống dòng).
- Ký tự Ả Rập/Do Thái/Ấn Độ không đi qua font dự phòng: vẽ từng ký tự trái sang phải là sai chữ; `?` kèm cảnh báo trung thực hơn. Font chính của run vẫn vẽ chúng nếu có (không đổi so với trước).
- `LargeHostileInputE2eTest.imageHeavyDocumentsAreBoundedByTheProductionInputLimit` từng OOM một lần khi chạy cả bộ test cùng lúc trên máy 512 MB heap và qua khi chạy lại; nếu lặp lại trên CI cần xem lại.


## Sửa chữ có sẵn trong PDF (Phase 6H)

- `PdfContentOperation.end()` là vị trí byte ngay sau toán tử (sau `EI` với ảnh inline); khoảng byte của một toán tử chạy từ `end` của toán tử trước tới `end` của nó, nên ghép lại các khoảng ra đúng luồng gốc. Bộ xoá chỉ thay khoảng của toán tử có glyph bị xoá, phần còn lại giữ nguyên từng byte.
- Glyph bị xoá thành số trong `TJ`: `n = -advance*1000/Tfs`, với `advance = w0*Tfs + Tc (+ Tw nếu mã 1 byte 32)`; `Th` triệt tiêu vì cả glyph lẫn số TJ đều nhân `Th`. `'` viết lại thành `T* [..] TJ`, `"` thành `aw Tw ac Tc T* [..] TJ` để giữ đúng tác dụng phụ.
- Glyph thuộc vùng khi tâm của nó (nửa advance theo baseline, cao 0,3 em) nằm trong vùng. Glyph cỡ 0 (dùng làm khoảng trắng ẩn) không bị xoá.
- Form XObject có chữ bị xoá được chép thành form mới `FiscaEr<n>` và chỉ toán tử `Do` của trang đó được đổi tên: form dùng chung giữa nhiều trang (header/footer) vẫn nguyên ở trang khác. Form lồng nhau được chép theo chuỗi.
- `PdfPageEditor.eraseText` thay toàn bộ luồng nội dung gốc của trang bằng một luồng Flate mới; đây là ngoại lệ duy nhất của quy tắc "không viết lại nội dung gốc", và rollback khi lỗi.
- `TextBlocks` gom dòng theo cỡ chữ (±15%), bước dòng (0,9–1,7 em, đều ±20%), lề trái/nằm trong bề rộng/căn giữa, và tách dòng toàn chữ đậm khỏi chữ thường. Với văn bản căn đều không có khoảng cách đoạn, `splitJustified` tách sau dòng không phải dòng cuối mà ngắn hơn lề phải quá 2 em (khi phần lớn dòng chạm lề phải).
- Không xoá được: chữ trong appearance của annotation (ô form), chữ trong ảnh quét, chữ xoay.


## Font CFF/OpenType (`.otf`, Noto CJK)

- `FontFaces.parse` chọn `CffFontFace` khi font không có `glyf` mà có `CFF ` (bảng `CFF2` vẫn là `UnsupportedFontFormatException`). Metric, cmap, name, OS/2 đọc như TrueType; số glyph là min(`maxp`, CharStrings).
- `vn.fisca.font.cff`: `CffIndex`/`CffDict` đọc/ghi INDEX và DICT (số thực, int 28/29, toán tử 2 byte là 1200+b1); `CffFont` đọc Top DICT, Private DICT, Subrs cục bộ, FDArray/FDSelect (format 0/3); `Type2CharStringScanner` chạy charstring để lấy hộp bao (gồm cả điểm điều khiển, nên hơi rộng hơn đường cong thật) và tập subr dùng tới. Giới hạn chống input xấu: sâu 10, stack 48, 200k phép.
- Bounds glyph nhân `FontMatrix` × `unitsPerEm`; tỉ lệ lệch 1 dưới 1e-3 được làm tròn về 1 (Inter có FontMatrix 0.000488281 với upem 2048).
- Subset luôn ra CFF **CID-keyed**: ROS Adobe/Identity/0 (phải là mục đầu Top DICT), charset identity (format 2) nên CID = GID mới, FDSelect format 3, chỉ giữ Font DICT có dùng. Offset ghi dạng 5 byte cố định (op 29) để dàn trang hai lượt. Subr không dùng được thay bằng một byte `return` (11) để giữ số hiệu; glyph không quét được thì giữ mọi subr nó có thể gọi. FontMatrix khác mặc định giữ ở Top DICT, Font DICT chỉ mang FontMatrix riêng của FD.
- PDF: Type0 (Identity-H, ToUnicode) → CIDFontType0 (không có CIDToGIDMap) → FontFile3 `/Subtype /CIDFontType0C`; `/W` lấy từ hmtx. Tag subset là SHA-256 của tên PDF + danh sách glyph.
- Thử với NotoSansCJKsc-Regular.otf (16 MB, 65535 glyph, nhiều FD): đọc 40 ms, PDF 90 KB, Trung/Nhật/Hàn/Việt vẽ đúng ở poppler và PDFBox, pdftotext ra đúng chữ.
- Không hỗ trợ: CFF2/biến thiên; `seac` (dấu ghép kiểu Type 1) và toán tử số học làm scanner dừng, glyph đó giữ mọi subr và có thể vẽ sai dấu. Backend PDFBox (tuỳ chọn, không phải mặc định) không nhúng được CFF nên `RenderFontKit` thay bằng font mặc định.
