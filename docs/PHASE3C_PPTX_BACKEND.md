# Phase 3C — PPTX renderer backend migration

Ngày đo: 06/10/2026. Baseline production: `3748844` (phase 3B), working tree sạch lúc bắt đầu.
Không đổi dependency version, thuật toán bố cục slide, parser (Apache POI) hay workflow-module. PDFBox vẫn là mặc định;
lỗi backend trả `RenderException`, không có fallback sang PDFBox. Sau phase này **không renderer DOCX/XLSX/PPTX nào**
(và không class nào trong `fisca-pdf-maker-core` main) import PDFBox/FontBox.

## Dependency audit

`PptxRenderer` (một file) là nơi duy nhất của đường PPTX gọi PDFBox/FontBox, cộng hai helper `PdfFontKit` (font) và
`PdfImages` (ảnh) mà chỉ còn PPTX dùng.

| Kiểu PDFBox/FontBox trước migration | Nhóm | Mục đích | Thay bằng | Thiếu trước phase |
|---|---|---|---|---|
| PDDocument | document | tạo, đếm trang, `save` | `PdfBackend.createDocument()` → `PdfDocumentHandle.write`; số trang đếm trong renderer | không |
| PDPage, PDRectangle | page | trang đúng khổ slide (`sldSz`) | `PdfDocumentHandle.addPage(w,h)` | không |
| PDPageContentStream | canvas | mọi toán tử vẽ | `PdfCanvas` | **`fillEvenOdd`, `setLineCap`, `setLineJoin`, alpha** |
| Matrix | transform | lật trục y trang, xoay/lật quanh tâm, nhóm | `TransformMatrix` (`multiply`) | không |
| PDExtendedGraphicsState | opacity | `/ca` của fill, `/CA` của stroke | `PdfCanvas.setFillAlpha/setStrokeAlpha` | **mới** |
| PDType0Font | font | chiều rộng, ascent/descent, vẽ chữ | `RenderFontResource` (`width`, `vertical`, `pdfFont`) | không |
| PDFontDescriptor | font | ascent/descent hhea | `RenderFontResource.vertical()` | không |
| PDImageXObject | image | ảnh slide, ảnh OLE, ảnh fallback | `RenderImages` + `PdfImage` | `drawImage(PdfImage, TransformMatrix)` (default method) |
| TrueTypeCollection (FontBox) | font | thành viên TTC của font hệ thống | không hỗ trợ: xem "TTC" | — |
| PdfFontKit / PdfImages | helper | resolve/embed font, decode ảnh | `RenderFontKit` / `RenderImages` (đã có từ 3A) | đã xoá |

Không có API kiểu `drawSlideShape`; backend chỉ biết primitive PDF. Mọi quy đổi EMU → point → toạ độ slide → toạ độ
PDF vẫn nằm trong `PptxRenderer`/POI; backend chỉ nhận ma trận và toạ độ cuối.

## Pipeline

Trước: `XMLSlideShow` (POI) → duyệt slide/shape theo thứ tự cũ → `SlidePainter` → `PDPageContentStream`.

Sau: giống hệt, chỉ khác đầu ra: `SlidePainter` → `PdfCanvas` của `PdfDocumentHandle` do `PdfBackend` tạo.
`DefaultDocumentRenderer` truyền cùng `PdfBackend` cho DOCX, XLSX, PPTX. Thứ tự vẽ (nền, master, layout, shape tree),
z-order, group, bullet, bố cục chữ không đổi. Float của renderer cũ được giữ; float → double là phép nới rộng chính xác
và adapter PDFBox ép lại về float.

## Primitive backend mới (generic, cả hai backend)

| API | Toán tử PDF | Ghi chú |
|---|---|---|
| `fillEvenOdd()` | `f*` | preset geometry có đường even-odd |
| `setLineCap(int)`, `setLineJoin(int)` | `J`, `j` | 0..2, ngoài khoảng → `IllegalArgumentException` |
| `setFillAlpha(double)`, `setStrokeAlpha(double)` | `gs` với ExtGState `/ca` hoặc `/CA` | [0,1], ngoài khoảng/NaN → `IllegalArgumentException`, **không clamp** |
| `drawImage(PdfImage, TransformMatrix)` | `q cm Do Q` | default method; `d < 0` vẽ ảnh thẳng trong không gian y-xuống |

## Opacity / ExtGState

- Hành vi cũ giữ nguyên về ngữ nghĩa: alpha của `Color` (từ `a:alpha`) < 255 → fill đặt `/ca`, stroke đặt `/CA`, mỗi cái là một
  ExtGState riêng chỉ chứa đúng một khoá; alpha là state đồ hoạ nên kết thúc ở `Q` bao quanh. Renderer đã bọc mỗi fill/stroke
  trong `q … Q`; test "đục – trong suốt – đục" (`transparencyDoesNotLeakIntoTheNextShape`) kiểm bằng bitmap trên cả hai backend.
- Cache: renderer cũ tạo một `PDExtendedGraphicsState` mới cho từng shape (oracle có ExtGState trùng). Giờ cache theo document,
  khoá = loại (fill/stroke) + giá trị. PDFBox adapter giữ `PDExtendedGraphicsState` theo `float`; Fisca writer giữ một object
  `<< /Type /ExtGState /ca 0.50196 >>` theo (loại, giá trị làm tròn 5 chữ số như `PdfNumber`).
- Tên resource `/GS1`, `/GS2`… theo thứ tự dùng đầu tiên **trên từng trang** (`LinkedHashMap`), object đánh số theo thứ tự tạo:
  không dùng hashCode/identity, hai lần render byte-giống nhau.
- Fixture stress: 100 shape cùng alpha 0.5 → 1 ExtGState (cả hai backend, test đếm object trong file Fisca).
- Ảnh PNG có alpha vẫn là `SMask` (như 3A/3B). Renderer không áp opacity shape lên ảnh (không đọc `a:alphaModFix`), nên không có alpha ảnh × alpha shape; giữ nguyên, không thêm.

## Ma trận / transform

Renderer cũ dùng `Matrix.getTranslateInstance(...).rotate(...).scale(...).translate(...)`: mỗi thao tác **tiền nhân**, nên
phép cuối cùng gọi được áp **đầu tiên** lên điểm. `TransformMatrix.multiply` có cùng nghĩa ("applies other first") khi viết
ngược thứ tự gọi:

| Việc | PDFBox cũ | Mới |
|---|---|---|
| xoay/lật quanh tâm | `T(c).rotate.scale.translate(-c)` | `T(c)·R·S·T(-c)` |
| nhóm | `T(anchor).scale.translate(-interior)` | `T(anchor)·S·T(-interior)` |
| lật trục y trang | `Matrix(1,0,0,-1,0,h)` | `TransformMatrix(1,0,0,-1,0,h)` |
| chuỗi slide → nhóm A → nhóm B → shape | cm lồng nhau trong `q`/`Q` | cm lồng nhau, không gộp |

`PptxBackendBridgeTest.transformCompositionMatchesPdfboxMatrixOrder` so từng thành phần với `Matrix` thật của PDFBox cho
28 tổ hợp (7 góc: 0, 15, 45, 90, 180, 270, 333 × flipH × flipV), ma trận nhóm, và chuỗi 4 cấp; cùng test khẳng định `A·B ≠ B·A`
nên đảo thứ tự sẽ đỏ. Fixture `pptx-transform` và `pptx-groups` (nhóm lồng, xoay + lật nhóm) khớp oracle theo bitmap.

Tuy nhiên `Matrix` cũ cộng dồn bằng float còn `TransformMatrix` bằng double: shape xoay lệch cùng một vài pixel viền
antialias (xem số đo). Đây là khác biệt dưới 0,0012% pixel nên giữ double (chính xác hơn), không bắt chước float.

## Fill / stroke / path / clip / ảnh

- Fill: solid, none, modifier DARKEN/LIGHTEN của preset, even-odd vs non-zero — không thêm gradient/texture (vẫn cảnh báo
  `PPTX_GRADIENT_FILL_SIMPLIFIED`, `PPTX_PICTURE_FILL_NOT_RENDERED`).
- Stroke: màu, độ rộng (tối thiểu 0,25), dash (`setLineDash`, mẫu × độ rộng), cap/join theo `BasicStroke` của POI (hằng số
  AWT trùng giá trị PDF), decoration đầu/đuôi đường.
- Path: `PathIterator` của AWT → `moveTo/lineTo/curveTo/closePath`; `SEG_QUADTO` nâng bậc lên bậc ba như cũ. Không có chuỗi toán tử PDF dựng tay.
- Clip: ảnh có `srcRect` dùng `q · re · W n · drawImage · Q` như cũ.
- Ảnh: `RenderImages.create` (JPEG giữ nguyên DCT, ảnh khác giải mã → Flate RGB + SMask), cache theo tên part trong document;
  cùng ảnh trên nhiều shape/slide là một XObject (test `pictureIsEmbeddedOncePerDocument`: 2 XObject cho PNG + JPEG).

## Font và đo chữ

- `PdfFontKit` → `RenderFontKit`: cùng thứ tự family/substitute (FontLibrary), cùng `sanitize` NFC, cùng `printable` thay `?`
  kèm cảnh báo `PPTX_MISSING_GLYPHS_REPLACED`. Subset + FontBBox kiểu Word do `embedDocumentFont` như DOCX/XLSX.
- Chiều rộng = `RenderFontResource.width` (cộng `TextMeasurer.pdfAdvance`, đã được 3B chứng minh bằng nhau tuyệt đối với
  `getStringWidth` của PDFBox); ascent/descent = `vertical()` (hhea × 1000/upem). Không còn FontDescriptor/FontBox.
  `ascentShare` được cache theo font trong `SlidePainter`.
- Font thay thế/glyph fallback: không đổi thứ tự (`FontLibrary`). Cảnh báo giữ nguyên mã (`PPTX_FONT_SUBSTITUTED`,
  `PPTX_METRIC_COMPATIBLE_FONT_SUBSTITUTED`, `PPTX_MISSING_GLYPHS_REPLACED`).
- Font mặc định được nhúng ngay khi `RenderFontKit.load` dù slide không dùng tới (hành vi từ 3A; PDFBox cũ cũng vậy): file
  Fisca có thể chứa 1 font mặc định + font thật dùng. Mỗi font chỉ nhúng một lần mỗi document (test `fontIsEmbeddedOncePerDocument`:
  40 hộp chữ cùng font → 1 chương trình font dùng + font mặc định).
- **TTC**: font từ TrueType Collection (font hệ thống như `.ttc`) không hỗ trợ trong font engine. PPTX giờ giống DOCX/XLSX: dùng
  font mặc định tương thích + cảnh báo `PPTX_FONT_SUBSTITUTED` (`yêu cầu -> Noto Sans`). Trước đây đường PDFBox cũ nhúng được thành
  viên TTC. Test `collectionFontIsSubstitutedWithWarningOnBothBackends` dựng một TTC một font và kiểm cảnh báo + chữ vẫn ra.

## Cảnh báo và tính năng không hỗ trợ (không đổi)

Chart (`PPTX_CHART_NOT_RENDERED`, chỉ ảnh fallback), SmartArt (vẽ từ drawing đã lưu / `PPTX_SMARTART_NOT_RENDERED`), OLE (ảnh preview),
media, animation (`PPTX_ANIMATION_IGNORED`), shadow/glow/3-D (`PPTX_EFFECT_IGNORED`), gradient, texture, chữ dọc, shape lạ:
cùng mã cảnh báo, cùng điều kiện; mã nằm trong `PptxRenderer`, không phụ thuộc backend. Không thêm shape/chart/SmartArt/animation/
transition. Master/layout: giữ hành vi cũ (vẽ shape không phải placeholder của master và layout sau nền). Bảng: giữ đường cũ
(fill ô, chữ, viền từng cạnh, ô gộp bị bỏ qua).

## Frozen oracle

`fixtures/backend-baseline/pptx/` — sinh từ production `3748844` (renderer vẽ thẳng PDFBox), bundled fonts, không font hệ thống/tải,
backend PDFBOX mặc định. Gồm README, `sha256.txt`, `capture-3748844.log`, 16 `pptx-*.pptx` (từ `PptxBackendFixtures`, file đã commit mới
là input của oracle) và 17 PDF (16 + `PPTX-BASE-001.pdf` cho input corpus). Fixture phủ: chữ thường/căn lề, tiếng Việt (NFC/NFD/trộn),
nhiều font (kể cả font không có), 12 preset + freeform có đường cong, đường nét đứt/mũi tên/chỉ viền/chỉ nền/siêu mảnh, **opacity** (fill,
stroke, PNG trong suốt, đục–trong–đục), **transform** (7 góc, flipH/V, chữ xoay), **nhóm lồng + nhóm xoay/lật**, ảnh (PNG alpha, JPEG, crop,
xoay, lật, viền, lặp), nền slide, nhiều slide có slide ẩn, bảng có ô gộp, bullet/đánh số, z-order chồng nhau, stress cache (100 shape cùng alpha, 40 hộp chữ), khổ 4:3.
Test không bao giờ ghi lại oracle; `PptxBackendParityTest` kiểm SHA-256 trước khi so.

## Verification

`PptxBackendParityTest.corpusParity` (17 deck, 24 trang × 2 backend = 48 lượt, 96 DPI): khớp số trang, khổ trang, text (không bỏ dấu),
mã cảnh báo; Fisca: font `Type0`, `CIDFontType2`, tiền tố subset `ABCDEF+`, `ToUnicode`, `FontFile2` (mọi font nhúng đều có `FontFile2`).
Ngưỡng cố định không đổi: pixel khác ≤ 0,5%, MAE kênh ≤ 0,25/255, tile 64×64 max ≤ 4/255.

| Chỉ số (max trên 48 lượt trang) | Đo được | Ngưỡng |
|---|---:|---:|
| pixel khác (%) | 0,001157 | 0,5 |
| MAE kênh | 0,000005 | 0,25 |
| tile 64×64 max | 0,000407 | 4 |

Ba lượt lệch: `pptx-transform` (PDFBox 8 px, Fisca 8 px) và `pptx-groups` (Fisca 5 px) — viền antialias của shape xoay do cộng dồn ma trận
float → double; 45/48 lượt khớp **0 pixel**. `pptx-opacity` khớp 0 pixel trên cả hai backend.

## Hiệu năng (một warmup + một lượt đo; không kết luận backend nhanh hơn)

| Fixture | Trang | PDFBox byte | Fisca byte | Font byte PDFBox | Font byte Fisca | ms PDFBox | ms Fisca |
|---|---:|---:|---:|---:|---:|---:|---:|
| pptx-simple | 1 | 8443 | 13498 | 8964 | 10560 | 26,3 | 24,5 |
| pptx-vietnamese | 1 | 17085 | 23195 | 22524 | 25872 | 35,5 | 27,3 |
| pptx-shapes | 1 | 7707 | 12846 | 6144 | 7692 | 43,0 | 37,1 |
| pptx-opacity | 1 | 6887 | 12650 | 5936 | 7500 | 34,4 | 27,7 |
| pptx-transform | 1 | 8030 | 13103 | 8108 | 9728 | 30,5 | 28,5 |
| pptx-images | 1 | 3504 | 7817 | 0 | 0 | 42,5 | 33,0 |
| pptx-groups | 1 | 5509 | 10580 | 5328 | 6884 | 36,0 | 36,2 |
| pptx-stress | 2 | 10930 | 16159 | 8600 | 10212 | 95,8 | 74,6 |

Fisca lớn hơn do giữ hinting/metadata theo allow-list của phase 2B và nhúng font mặc định kể cả khi không dùng. Số liệu theo
JVM nóng, một mẫu: chỉ để phát hiện hồi quy lớn. PDFBox mới nhỏ hơn oracle một chút ở `pptx-opacity` (6887 so với 6919 byte) vì cache ExtGState.

## Determinism và đồng thời

- `fiscaOutputIsByteIdenticalAcrossRuns`: mọi fixture, hai lần render Fisca giống từng byte.
- `concurrentConversionsGiveTheSameOutputAsSequentialOnes`: 8 chuyển đổi trên 4 luồng cho cùng byte với lượt tuần tự (mỗi chuyển đổi tạo document/font kit/cache riêng).
- PDFBox ghi `/ID` ngẫu nhiên nên không áp byte-identical cho PDFBox.

## Architecture guard

`XlsxBackendBridgeTest.coreMainSourceNeverImportsPdfboxOrFontbox` (thay cho test "chỉ PPTX legacy") duyệt **toàn bộ** `fisca-pdf-maker-core/src/main/java`:
không file nào được chứa `org.apache.pdfbox`, `org.apache.fontbox`, `PdfFontKit`, `PdfImages`, `PDType0Font`, `PDPageContentStream`, `PDDocument`.
`PptxBackendBridgeTest.pptxRendererHasNoPdfboxImports` khoá riêng `PptxRenderer`.

Production import PDFBox/FontBox còn lại (ripgrep `org\.apache\.(pdfbox|fontbox)`):

| Module | File |
|---|---|
| `fisca-pdf-backend-pdfbox` | `PdfBoxBackend`, `InstalledFontDiscovery` |
| `fisca-pdf-maker-core`, `fisca-font-engine`, `fisca-pdf-core`, `fisca-pdf-writer`, `fisca-pdf-backend-api`, `fisca-pdf-maker-api` | **không có** |

## Dependency tree (audit, không gỡ gì)

- `fisca-pdf-backend-pdfbox`: `pdfbox`, `pdfbox-io`, `fontbox` — compile.
- `fisca-pdf-maker-core`: `pdfbox`, `fontbox` khai báo **trực tiếp** compile trong `pom.xml` (nay không còn import trong main; tests còn dùng) và qua
  `fisca-pdf-backend-pdfbox`. Core còn gọi `PdfBoxBackend` (`PdfBackendFactory`) và `InstalledFontDiscovery` (`FontCatalog`, `FontLibrary`) của module adapter.
- `fisca-font-engine`, `fisca-pdf-writer`: PDFBox/FontBox chỉ ở **test** scope (oracle so sánh).
- `fisca-pdf-core`, `fisca-pdf-backend-api`, `fisca-pdf-maker-api`: không có.
- `fisca-pdf-maker-consumer-test`: kéo `pdfbox`/`fontbox` qua `fisca-pdf-maker-core`.

## Giới hạn

- **TTC**: như trên; không thêm TTC vào font engine.
- Warning không có fixture riêng trong oracle mới (gradient, effect, animation, chart…): vẫn được `PptxFeatureE2eTest`/`PptxBaselineE2eTest` kiểm trên backend mặc định; mã phát ra từ `PptxRenderer`, độc lập backend.
- Mọi định dạng ảnh ngoài JPEG giờ đi qua `ImageIO` (`RenderImages`) như DOCX/XLSX, không còn nhánh riêng của `PDImageXObject.createFromByteArray`; ảnh không giải mã được vẫn cảnh báo `PPTX_IMAGE_NOT_RENDERED`.
- Không có opacity cho ảnh/shape qua `alphaModFix`, không gradient, không chart — như trước phase.
- Parity chỉ đo trên corpus đã commit (PPTX-BASE-001 + 16 fixture), không chạy deck riêng tư.

## Maven

| Giai đoạn | Lệnh tại gốc repo | Tests run | Passed | Skipped | Failure/error |
|---|---|---:|---:|---:|---:|
| Baseline `3748844` | `.\mvnw.cmd clean test` | 472 | 466 | 6 | 0 |
| Baseline, workflow | `.\mvnw.cmd clean test -Pworkflow-deps` | 472 | 466 | 6 | 0 |
| Baseline, next | `.\mvnw.cmd clean test -Pworkflow-deps-next` | 472 | 466 | 6 | 0 (*) |
| Sau migration | `.\mvnw.cmd clean test` | 492 | 486 | 6 | 0 |
| Sau migration, workflow | `.\mvnw.cmd clean test -Pworkflow-deps` | 492 | 486 | 6 | 0 |
| Sau migration, next | `.\mvnw.cmd clean test -Pworkflow-deps-next` | 492 | 486 | 6 | 0 |

(*) `LargeHostileInputE2eTest.imageHeavyDocumentsAreBoundedByTheProductionInputLimit` (DOCX, tiến trình con `-Xmx512m`, `photos-below-15mb.docx`) là **flaky theo bộ nhớ,
không liên quan PPTX**: baseline `workflow-deps-next` lần đầu và sau migration `workflow-deps` hai lần đầu bị `OutOfMemoryError`, chạy lại pass. Để chắc nó không do migration,
test chạy riêng 3 lần trên cây mới (3/3 pass) và 3 lần trên bản sao sạch `3748844` (2 pass, 1 OOM). Mọi dòng ở bảng là lượt BUILD SUCCESS sau khi chạy lại.
+20 test so với baseline: 4 `PdfBoxBackendTest`, 4 `FiscaPdfBackendTest`, 1 `PptxBackendParityTest`, 11 `PptxBackendBridgeTest`, 2 `RenderImagesTest`, trừ 2 `PdfImagesTest` đã xoá
(và `onlyPptxLegacyCodeStillImportsPdfboxOrFontbox` đổi thành `coreMainSourceNeverImportsPdfboxOrFontbox`). 6 skip không đổi (báo cáo opt-in). `git diff --check` sạch. Commit trực tiếp `main`, không push.
