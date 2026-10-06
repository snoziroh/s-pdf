# Phase 3B — XLSX renderer backend migration

Ngày đo: 06/10/2026. Baseline production: `72c21c6` (phase 3A), working tree sạch lúc bắt đầu.
Không đổi dependency version, thuật toán bố cục spreadsheet, PPTX hay workflow-module. PDFBox vẫn là mặc định;
lỗi backend trả `RenderException`, không có fallback sang PDFBox.

## Dependency audit

`XlsxRenderer` (một file, ~2250 dòng) là nơi duy nhất của đường XLSX gọi PDFBox/FontBox; không có helper XLSX riêng.
Trừ `PdfFontKit` (font) và `PdfImages` (ảnh) là helper dùng chung với PPTX.

| Kiểu PDFBox/FontBox trước migration | Mục đích | Thay bằng | Thiếu trong abstraction |
|---|---|---|---|
| PDDocument | Tạo document, `getNumberOfPages`, `save` | `PdfBackend.createDocument()` → `PdfDocumentHandle`, `write`; số trang đếm trong renderer | không |
| PDPage, PDRectangle | Trang theo khổ giấy | `PdfDocumentHandle.addPage(w,h)` | không |
| PDPageContentStream | fill, chữ, đường, ảnh, viền, gridline | `PdfCanvas` | **`clip()` (`W n`), `setLineDash` (`d`)** |
| Matrix | một phép `scale` + dịch gốc toạ độ mỗi trang | `TransformMatrix` | không |
| PDType0Font (width) | `getStringWidth` để ngắt dòng, tràn chữ, độ rộng cột | `RenderFontResource.width` = `TextMeasurer.pdfAdvance` cộng lại | không |
| PDType0Font/PDFontDescriptor | ascent, descent, capHeight, italicAngle | `RenderFontResource.vertical()` từ `FontFace.metrics()` | không |
| PDCIDFontType2 + FontBox `OS2WindowsMetricsTable` | winAscent/winDescent cho độ cao dòng fit | cùng `vertical()` (OS/2 win metrics của font engine) | không |
| PDImageXObject | ảnh | `RenderImages` + `PdfDocumentHandle.createJpegImage/createFlateImage` | không |
| PdfFontKit | resolve/embed font, phủ glyph, cảnh báo | `RenderFontKit` (đã có từ 3A) | không |
| PdfImages | decode/embed ảnh | `RenderImages` | không |

Không có API kiểu `drawExcelCell`; backend chỉ biết primitive. Hai primitive mới là generic.

## Pipeline

Trước: Workbook (POI) → bố cục print job trong `SheetPrinter` (band hàng/cột, scale, ngắt trang, tiêu đề lặp) →
`PageCanvas` → `PDPageContentStream` của PDFBox.

Sau: giống hệt, chỉ khác đầu ra: `PageCanvas` → `PdfCanvas` của `PdfDocumentHandle` do `PdfBackend` tạo
(`PdfBoxBackend` hoặc `FiscaPdfBackend`). Backend không quyết định phân trang, kích thước hay vị trí; chỉ nhận toạ độ
PDF cuối cùng. Giữ nguyên đơn vị float của renderer cũ (float → double là phép nới rộng chính xác; adapter PDFBox
ép về float, nên chuỗi toán tử y hệt).

`DefaultDocumentRenderer` truyền cùng `PdfBackend` cho DOCX và XLSX; PPTX còn đường PDFBox cũ cho tới phase 3C.

## Thay đổi

File mới:

- `fixtures/backend-baseline/xlsx/` — oracle đóng băng (README, `sha256.txt`, 12 input `xlsx-*.xlsx`, 18 PDF, log capture).
- Test: `XlsxBackendFixtures`, `XlsxBackendParityTest`, `XlsxBackendBridgeTest`.

File sửa:

- `PdfCanvas` (+`clip`, `setLineDash`), `PdfBoxBackend`, `FiscaPdfBackend`, `ContentStreamBuilder`;
  test mức backend ở `PdfBoxBackendTest` và `FiscaPdfBackendTest` (clip khoanh vùng đến `Q`; dash `[3 1.5] 0.5 d` và
  `[] 0 d` đọc lại bằng PDFBox).
- `XlsxRenderer` (không còn import PDFBox/FontBox), `RenderFontResource` (`width`, `vertical`), `DefaultDocumentRenderer`,
  `FiscaPdfMaker` (comment), `PdfFontKit`/`PdfImages` (chỉ ghi chú legacy).

## Font và đo chữ

- `PdfFontKit` → `RenderFontKit`: cùng thứ tự family/substitute/glyph fallback (FontLibrary), cùng `sanitize` NFC,
  cùng `printable` thay `?` và warning. Subset + FontBBox kiểu Word do `embedDocumentFont` như DOCX.
- **Chiều rộng**: `RenderFontResource.width` = tổng `TextMeasurer.pdfAdvance` / 1000 × cỡ chữ, giữ phép làm tròn 1/1000 em
  của `/W` mà `getStringWidth` của PDFBox dùng. Test so với PDFBox trên 21 font × 9 chuỗi × 4 cỡ: bằng nhau tuyệt đối.
- **Chiều cao dòng**: ascent/descent (hhea), capHeight, italicAngle và winAscent/winDescent trước đây đọc từ
  FontDescriptor/FontBox. Nay tính từ `FontFace.metrics()` theo đúng quy tắc PDFBox, test so exact với descriptor thật.
  Phát hiện: OS/2 version < 2 (DejaVuSans, v1) không có `sCapHeight`; PDFBox lấy đỉnh glyph `H` (729,0039 cho DejaVu)
  chứ không phải tổng typoAscender+typoDescender (519,5). Quy tắc này nay nằm trong `vertical()`.
- Layout không còn giữ `PDType0Font`; chỉ `RenderFontResource` (FontFace + PdfFont handle thuộc document).

## Màu, viền, clip, dash, transform

- Màu: `rgb()` trả `PdfColor` (RGB [0,1]); fill/stroke/chữ dùng `setFillColor/setStrokeColor(PdfColor)`.
- Viền: giữ nguyên độ dày (hair 0.25 … thick 2.25), màu và mẫu dash theo style (thin, medium, thick, dashed, dotted, double,
  dash-dot, dash-dot-dot và biến thể medium/slanted). Double vẫn là hai nét 0.5pt lệch ±0.75pt. Không đơn giản hoá.
- Dash: thêm `PdfCanvas.setLineDash(double[], phase)`; mảng rỗng = nét liền. Cả hai backend, có test backend.
- Clip: thêm `PdfCanvas.clip()` (`W n`) cho vùng cắt chữ trong ô (chữ tràn/spill). `saveState`/`restoreState` đã có.
- Transform: một `TransformMatrix.translation(origin).multiply(scale)` mỗi trang, cùng giá trị với `Matrix` cũ.
  XLSX không vẽ chữ xoay (cảnh báo `XLSX_TEXT_ROTATION_IGNORED`, như trước); không thêm tính năng xoay.

## Ảnh

`Output.image` dùng `RenderImages` (PNG/RGBA có SMask, JPEG RGB/gray giữ nguyên byte) và cache theo nội dung trong document.
Renderer cũ nhúng mỗi picture riêng dù cùng byte; nay cùng ảnh dùng một XObject (fixture `xlsx-images`: 3 lần vẽ, 2 image
object; PDFBox 12196 → 10873 byte). Vị trí/kích thước ảnh và quy tắc "chỉ in trong used range" giữ nguyên.
Phát hiện (đã có từ trước, không đổi): ảnh neo ngoài used range của ô có giá trị/fill/viền không được in; fixture có ô cuối.

## Giữ nguyên (không đổi trong phase này)

Độ rộng cột/chiều cao hàng (đơn vị 1/600 inch), cột mặc định, fit-to-page/scale, lề, hướng giấy, khổ giấy
(A4 mặc định, mã 99 cảnh báo), vùng in, tiêu đề lặp, ngắt trang tay, thứ tự over-then-down, gridline, merge, fill pattern→solid +
cảnh báo, rich text flatten, tab, cache công thức. Header/footer, chart/shape, comment in, conditional format: vẫn chỉ cảnh báo,
không vẽ (không thêm tính năng).

## Frozen baseline và corpus

`fixtures/backend-baseline/xlsx` tạo từ production `72c21c6` trước khi sửa code (bản sao nguyên trạng, harness capture chỉ
nằm ngoài repo). Cấu hình: bundled fonts bật, system/download tắt, dependency mặc định. Test chỉ đọc oracle và kiểm SHA-256;
không có cờ ghi lại baseline.

Corpus 18 workbook: 6 fixture ẩn danh sẵn có (`XLSX-BASE/PAGEGRID/ROWFIT/SPILL/TPL-001/TPL-002`) và 12 workbook POI nhỏ cho
từng nhóm tính năng: `simple` (chữ, số, công thức có cache, boolean, lỗi), `formatting` (số/ngày/giờ/%/tiền/âm, family, cỡ,
đậm/nghiêng, màu, gạch chân/gạch ngang), `vietnamese` (NFC, NFD, hỗn hợp, wrap), `merged` (ngang, dọc, khối lớn + viền + fill +
căn), `borders` (mọi style + màu + ô trống), `background` (trắng, đen, RGB, pattern), `wrapped` (wrap, xuống dòng, shrink,
indent, lưới căn ngang×dọc, xoay), `multipage` (120×14, tiêu đề lặp hàng+cột, ngắt tay, over-then-down), `multisheet` (sheet
ẩn/very hidden, vùng in, giấy khác nhau), `images` (PNG alpha, JPEG, ảnh lặp, offset), `orientation` (landscape, scale 75,
fit-to-page, lề, căn giữa), `paper` (A3, Legal, A5, mã lạ).

## Kết quả đối chiếu

| Hạng mục | Kết quả |
|---|---|
| Renderer mới + PDFBox adapter so với oracle cũ | 18/18 workbook, 53/53 trang: số trang, MediaBox, text (chuẩn hoá whitespace, giữ dấu/NFC), warning code và bitmap 96 DPI đều khớp |
| Fisca so với oracle cũ | 18/18 workbook, 53/53 trang khớp như trên |
| Visual regression | cả ba metric = **0** cho 106 lượt trang (53 × 2 backend). Ngưỡng cố định 0.5% / 0.25 / 4 giữ nguyên, không nới |
| Font Fisca | Type0/CIDFontType2, tag subset 6 chữ cái, FontFile2, ToUnicode ở mọi font mọi trang |
| Font cache | 400 ô cùng hai face → đúng 2 font program mỗi document, cả hai backend |
| Image cache | cùng PNG vẽ hai lần → 1 XObject; tổng 2 image object |
| Ownership | handle font/ảnh của document khác bị từ chối (`FiscaCanvas.own`, `PdfBoxCanvas.own`; test từ 3A) |
| Toạ độ | ô A1 nằm đúng lề trái/trên (0.5in, 0.75in) và cùng pixel trên hai backend |
| Concurrent Fisca | một renderer, 4 worker, 8 lượt XLSX có ảnh: cùng byte và số trang |
| Lỗi backend | `RenderException` với cause gốc; `createDocument` gọi đúng một lần, không có đường PDFBox thứ hai |
| Chọn backend | `FiscaPdfMaker.builder().backend(PdfBackendType.FISCA)` áp dụng cho DOCX và XLSX; mặc định PDFBOX; PPTX luôn PDFBox |

Output đại diện nằm ở `target/generated-pdf/` (không commit): `xlsx-{simple,vietnamese,formatting,merged,images,multipage,...}-{pdfbox,fisca}.pdf`,
`XLSX-*-{pdfbox,fisca}.pdf` cho corpus, và `xlsx-backend-comparison.csv`.

Số đo đại diện (một lượt warmup + một lượt đo, dependency mặc định; font bytes = tổng FontFile2 giải nén, duy nhất):

| Fixture | Trang | PDFBox bytes | Fisca bytes | PDFBox font | Fisca font | PDFBox ms | Fisca ms |
|---|---:|---:|---:|---:|---:|---:|---:|
| XLSX-BASE-001 | 3 | 21925 | 24545 | 24540 | 28572 | 60.5 | 42.9 |
| XLSX-PAGEGRID-001 | 12 | 8582 | 15316 | 6008 | 7524 | 28.2 | 24.8 |
| XLSX-TPL-001 | 1 | 47965 | 63031 | 61388 | 71944 | 60.6 | 54.1 |
| XLSX-TPL-002 | 2 | 20626 | 32988 | 18408 | 24968 | 40.4 | 39.5 |
| xlsx-simple | 1 | 8773 | 13861 | 9224 | 10892 | 17.6 | 14.9 |
| xlsx-formatting | 1 | 32312 | 40585 | 38504 | 51984 | 31.2 | 30.6 |
| xlsx-vietnamese | 1 | 53100 | 70432 | 65764 | 87472 | 36.3 | 28.7 |
| xlsx-merged | 2 | 8272 | 13458 | 8172 | 9768 | 17.7 | 17.7 |
| xlsx-images | 1 | 10873 | 15986 | 7764 | 9360 | 24.1 | 19.1 |
| xlsx-multipage | 12 | 42146 | 50182 | 12892 | 16004 | 128.6 | 124.3 |

Không suy ra backend nào nhanh hơn từ một sample. Fisca lớn hơn PDFBox vì giữ hinting/metadata theo allow-list của phase 2B.

## Architecture guard

`XlsxBackendBridgeTest.onlyPptxLegacyCodeStillImportsPdfboxOrFontbox` khoá theo chiều ngược: mọi file trong
`fisca-pdf-maker-core/src/main/java/vn/fisca/pdfmaker/core` trừ `PptxRenderer`, `PdfFontKit`, `PdfImages` không được chứa
`org.apache.pdfbox` / `org.apache.fontbox`; `XlsxRenderer` và mọi file khác không được nhắc `PdfFontKit.`/`PdfImages.`.
Class mới nào chạm PDFBox cũng làm test đỏ.

Raw PDFBox production còn lại: `fisca-pdf-backend-pdfbox` (`PdfBoxBackend`, `InstalledFontDiscovery`) và PPTX legacy
(`PptxRenderer` + hai helper `PdfFontKit`, `PdfImages` mà chỉ còn PPTX gọi).

## Giới hạn

- **TTC trên XLSX (mặc định PDFBox)**: trước phase này XLSX nhúng được thành viên TrueType Collection qua `PdfFontKit`;
  `RenderFontKit` (như DOCX ở 3A) không hỗ trợ TTC, nên font TTC được thay bằng font mặc định và có cảnh báo
  `XLSX_FONT_SUBSTITUTED`. Parity chỉ đo với TTF standalone. Không thêm TTC vào font engine trong phase này.
- Không CFF/OTF, shaping, kerning. Chart/shape/header/footer/xoay chữ vẫn không vẽ (chỉ cảnh báo).
- Parity chứng minh trên corpus đã commit (18 workbook), không chạy lại corpus riêng tư `D:\Workplace\TestFiles` hay xuất
  Office/Gotenberg mới.
- Tất cả canvas PDFBox adapter mở tới `write`; trang XLSX rất nhiều giữ stream trong bộ nhớ đến lúc ghi (như DOCX 3A).
  Test tài nguyên/large-hostile sẵn có vẫn xanh.

## Maven

| Giai đoạn | Lệnh tại gốc repo | Tests run | Passed | Skipped | Failure/error |
|---|---|---:|---:|---:|---:|
| Baseline `72c21c6` | `.\mvnw.cmd clean test` | 459 | 453 | 6 | 0 |
| Baseline, workflow | `.\mvnw.cmd clean test -Pworkflow-deps` | 459 | 453 | 6 | 0 |
| Baseline, next | `.\mvnw.cmd clean test -Pworkflow-deps-next` | 459 | 453 | 6 | 0 |
| Sau migration | `.\mvnw.cmd clean test` | 472 | 466 | 6 | 0 |
| Sau migration, workflow (POI 5.4.1 / PDFBox 3.0.7) | `.\mvnw.cmd clean test -Pworkflow-deps` | 472 | 466 | 6 | 0 |
| Sau migration, next | `.\mvnw.cmd clean test -Pworkflow-deps-next` | 472 | 466 | 6 | 0 |

Cả sáu lượt `BUILD SUCCESS`. Baseline chạy trên bản sao `git archive 72c21c6` trước khi sửa code. +13 test so với baseline:
2 test backend ở `fisca-pdf-backend-pdfbox` (clip, dash), 2 ở `fisca-pdf-writer`, 1 `XlsxBackendParityTest`, 8 `XlsxBackendBridgeTest`.
6 skip không đổi: báo cáo opt-in (`CorpusComparisonReportTest`, `CorpusFontInventoryReportTest`, `LargeInputProfileReportTest`,
`LongRunPerformanceReportTest`, `OfficeReferenceReportTest`, `RenderResourceProfileReportTest`). Oracle sinh với dependency mặc định
(POI 5.5.1 / PDFBox 3.0.8) vẫn khớp 0 pixel khi chạy lại với PDFBox 3.0.7. Log lưu ngoài repo; `git diff --check` sạch.
Commit trực tiếp `main`, không push.
