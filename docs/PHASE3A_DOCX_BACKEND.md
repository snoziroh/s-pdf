# Phase 3A — DOCX renderer backend migration

Ngày đo: 06/10/2026. Baseline production: `5c1cee4`, working tree sạch lúc bắt đầu.
Không sửa thuật toán bố cục, dependency version, XLSX/PPTX renderer hay workflow-module.
PDFBox vẫn là mặc định. Không có fallback từ backend Fisca sang backend PDFBox.

## Dependency audit và ranh giới

Audit lại toàn bộ main source bằng `rg` và đối chiếu `git grep` tại `5c1cee4`.

| Class trước migration | Kiểu PDFBox/FontBox | Mục đích | Độ khó | Ranh giới sau migration |
|---|---|---|---|---|
| DefaultDocumentRenderer | PDDocument | Lifecycle, tạo document, lưu PDF, số trang | Trung bình | PdfBackend → PdfDocumentHandle; số trang từ composer |
| DocxPageComposer | PDDocument, PDPage, PDRectangle, PDPageContentStream | Tạo trang, giữ page dimensions, mở canvas | Trung bình | PdfDocumentHandle, PdfPageHandle, PdfCanvas |
| DocxCanvas | PDPageContentStream, PDType0Font, PDImageXObject, Matrix | Text, ảnh, đường, nền, transform, color, state | Cao | PdfCanvas, RenderFontResource, PdfImage, TransformMatrix |
| DocxParagraphLayouter | PDType0Font | Advance width, chọn face, fallback | Cao | FontFace + TextMeasurer.pdfAdvance; RenderFontResource chỉ giữ handle để lúc vẽ dùng |
| PdfFontKit | PDDocument, PDType0Font, TTFParser, TrueTypeCollection, PDFontDescriptor, PDRectangle | Resolve/embed, glyph coverage, FontBBox Word, warning | Cao | DOCX dùng RenderFontKit; kit cũ chỉ còn XLSX/PPTX |
| FontLibrary | TTFParser, CmapLookup, TrueTypeCollection | Kiểm tra coverage tiếng Việt khi chọn family | Trung bình | FontProgram.face().supportsText; probe TTC cũ nằm trong adapter để giữ XLSX/PPTX |
| FontCatalog | TTFParser, NamingTable, OS2WindowsMetricsTable, HeaderTable, TrueTypeCollection | Index font máy, alias, license flags | Trung bình | InstalledFontDiscovery trong adapter trả record metadata của project |
| GoogleFontsDownloader | TTFParser, TrueTypeFont | Kiểm tra font đã tải/cache | Thấp | FontFaces.load |
| PdfImages | PDImageXObject, PDDeviceRGB/Gray, COSName | Decode/embed ảnh và soft mask | Trung bình | DOCX dùng RenderImages + document image API; helper cũ giữ cho XLSX/PPTX |
| XlsxRenderer | PDDocument/Page/ContentStream/Type0Font, Matrix, FontBox metrics | Toàn bộ renderer XLSX | Ngoài scope | Giữ nguyên |
| PptxRenderer | PDDocument/Page/ContentStream/Type0Font/ImageXObject, Matrix, PDExtendedGraphicsState | Toàn bộ renderer PPTX, opacity | Ngoài scope | Giữ nguyên |
| PdfBoxBackend | Các kiểu PDFBox vẽ/PDF resource | Adapter tham chiếu | Trong scope | Là nơi duy nhất DOCX dùng các kiểu PDFBox/FontBox |

Các nhóm có sử dụng: lifecycle, page, canvas, font/resource, measurement, coverage/fallback, image,
graphics/path, transform, color, graphics state. DOCX hiện không gọi clipping hoặc metadata API;
không thêm API cho hai nhóm đó trong phase này.

Trước: DOCX parser/model → layout chứa PDType0Font → DocxCanvas/PageComposer → PDFBox.

Sau: DOCX parser/model → layout dùng FontFace → DocxCanvas/PageComposer → backend API →
PdfBoxBackend hoặc FiscaPdfBackend. DefaultDocumentRenderer vẫn là entry point chung của cả ba định dạng.

## Files và API

Không tạo module mới. Thay đổi trong `fisca-font-engine`, `fisca-pdf-backend-api`,
`fisca-pdf-backend-pdfbox`, `fisca-pdf-writer`, `fisca-pdf-maker-core`.

File production mới:

- Backend API: `TransformMatrix.java`, `PdfColor.java`.
- Adapter: `InstalledFontDiscovery.java`.
- Core: `RenderFontResource.java`, `RenderFontKit.java`, `RenderImages.java`.

File production sửa:

- Font engine: `TextMeasurer.java`.
- Backend API: `PdfCanvas.java`, `PdfDocumentHandle.java`.
- PDFBox adapter: `PdfBoxBackend.java`.
- Writer: `ContentStreamBuilder.java`, `PdfDocumentWriter.java`, `FiscaPdfBackend.java`, `TrueTypePdfFont.java`.
- Core: `DefaultDocumentRenderer.java`, `DocxCanvas.java`, `DocxPageComposer.java`,
  `DocxParagraphLayouter.java`, `FiscaPdfMaker.java`, `FontProgram.java`, `FontLibrary.java`,
  `FontCatalog.java`, `GoogleFontsDownloader.java`, `pom.xml`.

Core khai báo trực tiếp dependency nội bộ `fisca-font-engine`, thay vì dựa vào dependency bắc cầu của writer.
Không đổi version nào.

PdfCanvas bổ sung đúng các operation DOCX đang dùng: `curveTo` (`c`), `closePath` (`h`),
`fillAndStroke` (`B`), `setCharacterSpacing` (`Tc`). State/text/image/line/rectangle đã có sẵn.
Thêm overload cho `TransformMatrix` và `PdfColor`; không clone các object PDFBox.

TransformMatrix bất biến, gồm identity/translation/scale/rotation/multiply.
`A.multiply(B)` là A × B, áp B trước rồi A. Adapter đổi sang Matrix; Fisca ghi `cm`.
PdfColor là RGB [0,1]; không thêm CMYK/graphics specification ngoài nhu cầu DOCX.
Gốc toạ độ vẫn là góc trái dưới PDF, đơn vị point; section/layout giữ cách đổi từ đỉnh trang như cũ.

Document API bổ sung `embedDocumentFont`, `createRgbaImage`, `createFlateImage`, `createJpegImage`.
`embedDocumentFont` dùng subset và FontBBox typographic cho placeholder; API nhúng font generic của phase trước vẫn tồn tại.

## Font bridge

RenderFontResource = FontFace bất biến để đo/coverage + PdfFont handle thuộc document để vẽ.
FontProgram cache bytes và FontFace sau lần parse đầu. RenderFontKit cache theo FontProgram và content bytes;
các backend cache handle document-font theo SHA-256 bytes trong từng document. Không dùng object identity
để khử trùng lặp và không giữ PDF handle global. Các trang dùng cùng resource; Fisca subset một lần lúc write.

Thứ tự family/substitute/glyph fallback vẫn theo FontLibrary. Coverage thực tế trong DOCX dùng
FontFace.supportsCodePoint; fallback segment vẫn được chia bởi layout cũ. Glyph không có ở mọi face
được thay `?` và báo warning như trước. NFC và xử lý tab/control giữ nguyên behavior.

PDFBox path tắt GSUB như kit cũ, nhúng subset, giữ descriptor bbox từ descent tới capHeight.
Fisca DOCX dùng cùng quy tắc bbox và subset engine phase 2B; không quay lại full embedding.

Phát hiện quan trọng: PDFBox width dictionary làm tròn từng advance về 1/1000 em. Đổi thẳng sang
advance chính xác theo TTF làm thay một điểm ngắt dòng trong DOCX-TPL-005. TextMeasurer.pdfAdvance
giữ phép làm tròn này trong font engine; không đổi layout algorithm và không sửa oracle.
Measurement chính xác của TextMeasurer.measure/measureCodePoint vẫn giữ nguyên cho caller khác.

TTC là giới hạn có chủ đích: không thêm TTC vào font engine/writer. DOCX gặp collection face sẽ
dùng default face cùng style và báo font substitution. Discovery/probe TTC cũ vẫn ở PDFBox adapter
để XLSX/PPTX giữ behavior. Bộ parity sử dụng standalone TTF; không tuyên bố parity cho tài liệu phụ thuộc TTC.

## Image bridge

RenderImages dùng ImageIO đọc metadata (width/height/format), decode một lần khi cần, còn DocxCanvas
cache resource theo content bytes (bao gồm ảnh header/watermark lặp lại). PdfImage mang pixel width/height;
layout vẫn dùng kích thước point từ DOCX extent. Trường hợp thiếu extent giữ đường đọc header ảnh cũ.

- RGB/RGBA PNG: ghi Flate RGB; nếu có alpha ghi soft mask grayscale `SMask`. Không bỏ alpha.
- RGB/gray JPEG 8 bit: đọc SOF để kiểm tra source components rồi nhúng original bytes bằng DCTDecode.
  Không dựa vào số component của ảnh ImageIO đã chuyển sang RGB. Encoding khác đi qua ImageIO;
  reader không hỗ trợ thì conversion thất bại rõ ràng.
- RGB/alpha được nén theo hàng; không tạo hai mảng raw toàn ảnh rồi copy thêm vào writer.
  Có RenderBudget checkpoint mỗi hàng. Không thêm thư viện image comparison/codec.

## Verification và oracle

Baseline `fixtures/backend-baseline/docx` được lưu trước khi đổi production, có README và SHA-256 manifest.
Test chỉ đọc oracle và kiểm tra checksum; không có cờ tự ghi lại baseline.
Corpus gồm toàn bộ 7 DOCX fixture hiện có (BASE, JUSTIFY, TPL-001..005) và composite fixture cũ
(bảng màu/merge, ảnh scaled, header/footer/page number, overflow và explicit page break).

`DocxBackendParityTest` chuyển mỗi source qua cả hai backend, so riêng từng output với oracle cũ:
page count, MediaBox, text chỉ gộp whitespace (không bỏ dấu/NFC ở bước so), font subset + FontFile2 + ToUnicode,
và bitmap PDFBox oracle 96 DPI. Report CSV có conversion time, output bytes, embedded font bytes và metrics từng trang.

Ngưỡng cố định: different pixels ≤ 0.5%, mean absolute channel difference ≤ 0.25/255,
max 64×64 tile mean difference ≤ 4/255. Đếm mọi pixel RGB khác nhau, không bỏ khác biệt anti-alias.
Tile metric giữ cho chữ lệch cục bộ không bị che bởi lề trắng. Ngưỡng đặt trước lần parity hoàn chỉnh;
không nới để test pass. Kết quả thực tế: cả ba metric bằng **0** cho 34/34 trang ở mỗi backend.

| Nội dung kiểm tra | Kết quả |
|---|---|
| PDFBox adapter vs frozen old renderer | 8/8 tài liệu, 34/34 trang khớp bitmap |
| Fisca vs frozen old renderer | 8/8 tài liệu, 34/34 trang khớp bitmap |
| Page count và dimensions | Khớp cả corpus; gồm tài liệu 13 trang |
| Extracted text | Khớp normalized whitespace; giữ nguyên Unicode/dấu tiếng Việt |
| Embedded fonts Fisca | Type0/CIDFontType2, subset prefix, FontFile2, ToUnicode |
| Bảng và header/footer | Có trong frozen corpus/composite; bitmap khớp |
| PNG alpha/JPEG | Test mới đọc SMask/alpha; so original JPEG bytes; hai bitmap khớp |
| Việt/ASCII/mixed bold-italic/family/size | Test mới chạy qua cả hai backend |
| Supplementary/glyph fallback | Emoji 😀 qua DejaVu fallback, ☐/→ đúng; U+10FFFF báo missing glyph |
| Font cache/document ownership | Cùng bytes dùng cùng handle; khác document khác handle; handle ngoại bị từ chối |
| Concurrent Fisca | Một renderer, 4 workers, 8 lượt: cùng bytes và page count |
| Coordinate/transform/state/curve/color | Pixel assertion cho origin; hai bitmap khớp |
| Architecture guard | Tất cả Docx*.java, orchestration và font/image bridge không import hoặc dùng raw PDFBox/FontBox |

Production DOCX classes còn raw PDFBox/FontBox: **không có**. Legacy PdfFontKit/PdfImages,
XlsxRenderer/PptxRenderer vẫn dùng PDFBox; InstalledFontDiscovery nằm trong adapter module.
Không remove PDFBox dependency toàn project.

## Cách chọn backend và output

Số đo đại diện từ lần `workflow-deps` sau migration (POI 5.4.1 / PDFBox 3.0.7), một lượt warmed.
Font bytes là tổng dung lượng **giải nén** của các FontFile2 duy nhất trên mọi trang, không phải kích thước stream nén.

| Fixture | Trang | PDFBox bytes | Fisca bytes | PDFBox font bytes | Fisca font bytes | PDFBox ms | Fisca ms |
|---|---:|---:|---:|---:|---:|---:|---:|
| DOCX-BASE-001 | 3 | 27660 | 33078 | 35860 | 44008 | 50.290 | 35.694 |
| DOCX-JUSTIFY-001 | 8 | 49969 | 58188 | 7076 | 10288 | 87.937 | 108.105 |
| DOCX-TPL-001 | 1 | 466719 | 484247 | 81468 | 102076 | 94.221 | 114.117 |
| DOCX-TPL-002 | 2 | 90804 | 108520 | 86816 | 107528 | 84.192 | 75.994 |
| DOCX-TPL-003 | 2 | 73824 | 91323 | 83492 | 104172 | 128.043 | 147.360 |
| DOCX-TPL-004 | 1 | 67929 | 81067 | 69240 | 83204 | 57.405 | 51.988 |
| DOCX-TPL-005 | 13 | 213310 | 228687 | 108852 | 126556 | 241.654 | 247.079 |
| composite | 4 | 29197 | 32119 | 24776 | 28840 | 24.144 | 28.968 |

Không suy ra backend nào nhanh hơn từ một sample. Các lần profile khác ghi số đo riêng trong CSV được regenerate;
bảng này giữ snapshot đã đo trên profile workflow đã ghim.

```java
DocumentRenderer renderer = FiscaPdfMaker.builder()
        .backend(PdfBackendType.FISCA) // PDFBOX là mặc định
        .downloadFonts(false)
        .build();
```

Dùng builder/factory đã có, không thêm environment variable hoặc feature flag riêng.
Setting này chỉ chọn backend DOCX. Lỗi Fisca vẫn được trả qua RenderException; không tự chạy PDFBox.

PDF đại diện và CSV được test ghi vào `target/generated-pdf/` ở gốc repo:
`<fixture>-pdfbox.pdf`, `<fixture>-fisca.pdf`, `docx-images-*`, `docx-vietnamese-*`,
`docx-backend-comparison.csv`. Không commit generated outputs.

## Phạm vi chứng minh và bước sau

Chứng minh renderer parity trên corpus đã commit; không chạy lại corpus TestFiles riêng tư hoặc
xuất Office/Gotenberg mới trong task này. Benchmark là một lượt warmed sau một lượt warmup,
không phải microbenchmark hay SLA. Fisca subset thường lớn hơn PDFBox subset vì giữ hinting và metadata
theo allow-list phase 2B; ưu tiên correctness, chưa tối ưu size.

Không mở rộng DOCX layout, shaping, CFF, TTC, forms, signatures, encryption hay PDF reader.
Next phase chỉ đề xuất: **3B XLSX Renderer Migration**, sau đó **3C PPTX Renderer Migration**.
Sau 3C mới đánh giá bỏ PDFBox production runtime. Không thực hiện 3B/3C ở đây.

## Maven results và trạng thái kết thúc

| Giai đoạn | Lệnh tại gốc repo | Tests run | Passed | Skipped | Failure/error |
|---|---|---:|---:|---:|---:|
| Baseline 5c1cee4 | .\mvnw.cmd clean test | 451 | 445 | 6 | 0 |
| Baseline, workflow | .\mvnw.cmd clean test -Pworkflow-deps | 452 | 446 | 6 | 0 |
| Sau migration | .\mvnw.cmd clean test | 457 | 451 | 6 | 0 |
| Sau migration, workflow | .\mvnw.cmd clean test -Pworkflow-deps | 459 | 453 | 6 | 0 |
| Sau migration, next | .\mvnw.cmd clean test -Pworkflow-deps-next | 459 | 453 | 6 | 0 |
| Verification cuối, default deps | .\mvnw.cmd test | 459 | 453 | 6 | 0 |

Baseline workflow có thêm một test harness capture-only trong test sources; production vẫn nguyên 5c1cee4.
Giữa lần clean mặc định và lần verification cuối, bổ sung test advance rounding và concurrent Fisca;
không bỏ hoặc giảm assertion của test cũ. Test bridge cuối có thêm character spacing.
6 skip không đổi từ baseline: CorpusComparisonReportTest, CorpusFontInventoryReportTest,
LargeInputProfileReportTest, LongRunPerformanceReportTest, OfficeReferenceReportTest,
RenderResourceProfileReportTest (các báo cáo opt-in). Toàn bộ test acceptance mới đều chạy.

Phase 3A hoàn thành trong phạm vi standalone TTF và corpus DOCX đã commit; không có blocker trong
acceptance gate này. Các giới hạn TTC/shaping và phạm vi đo đã nêu ở trên vẫn còn nguyên.
Log được lưu dưới target/phase3a-logs (ignored); git diff --check sạch. Commit trực tiếp main, không push.
