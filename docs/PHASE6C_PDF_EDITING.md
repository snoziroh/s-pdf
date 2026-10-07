# Phase 6C — PDF overlay, watermark, page numbers, stamp, Info metadata (07/10/2026)

Baseline `5ff28ec` (Phase 6B), cây sạch. Mở rộng module `fisca-pdf-manipulation`, không module mới, không PDFBox ở runtime.
Phạm vi: thêm content stream **trước/sau** nội dung gốc của trang đã import; không đổi, không decode, không parse content stream gốc.
Chưa làm: AcroForm/annotation editing, mã hoá, chữ ký, incremental save, XMP, redaction, thay chữ trong content stream.

## Kiến trúc

```
PdfReadDocument ─► PdfManipulation.edit(source) ─► PdfOutputDocument ─► page(i): PdfPageEditor ─► canvas/overlay
                                                       │                        └─ PdfWatermarks / PdfPageNumbers / PdfHeadersFooters / PdfStamps
                                                       └─ metadata(): PdfMetadataEditor ──► write ──► PdfFileWriter
```

| Lớp mới | Việc |
|---|---|
| `PdfPageEditor` (`output.page(i)`) | `underlay`, `overlay`, `add(layer, space, drawing)`; ghép `/Contents`, copy-on-write resources, đặt tên resource |
| `PdfOverlayCanvas` | canvas kiểm tra được trên `ContentStreamBuilder` của writer (cùng toán tử với `FiscaPdfBackend`, không hệ đồ hoạ thứ hai): màu, path, Bézier, clip, transform, alpha, text, ảnh |
| `PdfOverlayFont` | `standard(HELVETICA/TIMES_ROMAN/COURIER)` (WinAnsi, có bảng độ rộng AFM ASCII) hoặc `trueType(bytes)` → `TrueTypePdfFont` của writer (subset Type0/CIDFontType2/ToUnicode/FontFile2) |
| `PdfOverlayImage` | PNG (JDK ImageIO → Flate RGB + SMask; alpha đặc 100% bỏ SMask) hoặc JPEG 1/3 thành phần **pass-through** (DCTDecode) |
| `PdfPageGeometry` | MediaBox, CropBox (cắt theo MediaBox), Rotate, UserUnit, `visibleWidth/Height`, `visualToRaw()` |
| `PdfCoordinateSpace` | `RAW` (user space gốc của trang) / `VISUAL` (trang như người xem thấy) |
| `PdfWatermarks`, `PdfPageNumbers`, `PdfHeadersFooters`, `PdfStamps` | tiện ích cấp cao, toạ độ VISUAL |
| `PdfPageSelector`, `PdfPageNumberFormat`, `PdfPlacement`, `PdfColor`, `PdfTextStyle`, `PdfLayer` | mô hình dùng chung |
| `PdfMetadataEditor` | sửa `/Info` |

Thay đổi chỗ khác: `PdfOutputDocument` (registry font/ảnh/gstate, `requireVersion`, `metadata()`, `page()`, tuỳ chọn limit, compactor tách lớp), `PdfManipulationLimits` (+5 giới hạn, constructor 4 tham số cũ giữ nguyên), `TrueTypePdfFont` (`build` và `textWidth` public), `PdfImageXObjects` (writer: dictionary ảnh dùng chung), `PdfManipulation.edit`.

## Ghép content stream

`/Contents` = `[underlay…, q, stream gốc…, Q, overlay…]`. Stream gốc được **tham chiếu nguyên** (cùng object, byte không đổi — test so SHA-256 từng stream; không decode/nối/ghi lại), mảng gốc `[A B C]` giữ nguyên thứ tự. `q`/`Q` là hai stream dùng chung toàn document. Mỗi stream thêm vào tự bọc `q … Q`, canvas từ chối `restoreState` thừa / thiếu nên không rò state sang nội dung gốc hay overlay khác. Thứ tự: mọi underlay (theo thứ tự thêm) → gốc → mọi overlay (theo thứ tự thêm, cái sau nằm trên). Trang không có `/Contents` chỉ có các stream thêm vào, không tham chiếu giả. Text extraction theo thứ tự stream: chữ underlay được trích **trước** chữ gốc.

## Resources

- **Copy-on-write**: lần đầu cần resource mới, `/Resources` của trang thành dict trực tiếp riêng; chỉ category đổi (`/Font`, `/XObject`, `/ExtGState`) được nhân bản, các entry vẫn trỏ object dùng chung. Trang khác dùng chung `/Resources 20 0 R` không nhận resource mới (có test). Hỗ trợ `/Resources` gián tiếp, trực tiếp hoặc không có; overlay chỉ vector không tạo `/Resources`.
- **Tên**: `FiscaF1…`, `FiscaIm1…`, `FiscaGS1…`, bỏ qua tên đã có (fixture có sẵn `F1 F2 FiscaF1 Im1 FiscaIm1 GS1`), không đổi tên cũ, tất định theo thứ tự dùng.
- **Cache theo document**: cùng font (cùng tên chuẩn / cùng SHA-256 byte TTF) → một font object; cùng ảnh (SHA-256) → một XObject (+1 SMask); cùng alpha → một ExtGState. 100 trang watermark + số trang: 1 `FontDescriptor`, 2 object ảnh (ảnh + mask), 1 ExtGState.

## Hình học

`RAW`: toạ độ gốc của trang. `VISUAL`: gốc ở góc dưới-trái của vùng nhìn thấy (CropBox ∩ MediaBox) sau `/Rotate`, đơn vị user-space; `visualToRaw()` cho 0/90/180/270. Mọi tiện ích cấp cao dùng VISUAL. `UserUnit` chỉ đổi kích thước vật lý nên toạ độ vẫn theo đơn vị user-space (hiển thị đúng ở mọi giá trị). Test bitmap PDFBox trên 8 kiểu trang (Rotate 0/90/180/270, CropBox lệch, MediaBox gốc `[100 200 700 1000]` và `[-50 -50 450 350]`, UserUnit 2, kết hợp): ba ô vuông ở góc trên-phải, dưới-trái, giữa có tâm trong ±2 px.

## Văn bản, ảnh, độ mờ

- Unicode: TTF → Type0 Identity-H + ToUnicode; PDFBox trích đúng `TÀI LIỆU MẬT`, `ĐÃ KÝ ĐIỆN TỬ`, `Trang 1 / 4`, `Tiêu đề`. Font chuẩn chỉ Latin-1 (ký tự khác → `IllegalArgumentException` yêu cầu TTF).
- Watermark văn bản: mặc định giữa trang, 45°, độ mờ cấu hình, vị trí/lớp/chọn trang tuỳ chọn. Ảnh: kích thước hoặc scale, xoay, độ mờ, lớp, chọn trang. Độ mờ qua `ExtGState /ca` (`/CA` cho nét); alpha PNG giữ qua SMask và **nhân** với alpha của graphics state (PNG alpha 0.5 × opacity 0.5 → 0.25 hiển thị đúng).
- Tem (`PdfStamps`): nền, viền, ảnh, nhiều dòng chữ canh giữa, xoay, độ mờ; không có ngữ nghĩa nghiệp vụ.
- Số trang: `(pageIndex, pageCount) -> String`; `PdfPageNumberFormat.pattern("Trang {page} / {total}", firstNumber)`. Là chữ vẽ trên trang, **không** viết `/PageLabels`.
- Header/footer: trái/giữa/phải, trên/dưới "như hiển thị" kể cả trang xoay.
- Chọn trang: `PdfPageSelector` (`all, first, last, odd, even, indexes, range`, `and`, `negate`, lambda).

## Metadata

`edit()` giữ **nguyên** `/Info` nguồn (khoá tuỳ ý như `/Company`, `/DocumentId`, Producer, ModDate); chỉ đổi khi gọi setter/`remove`/`clear`. Không bao giờ gán ModDate = bây giờ; Producer cũ được giữ (khác chính sách merge của 6B, giữ nguyên). Chuỗi non-ASCII → UTF-16BE có BOM. Không đụng XMP (6B không import XMP, không đồng bộ).

## PDF version

`requireVersion`; alpha (`/ca`, `/CA`) và SMask → tối thiểu 1.4; nguồn 1.3 + chữ đục giữ 1.3; PNG đục hoàn toàn không dùng SMask nên giữ 1.3; nguồn 1.7 không bao giờ bị hạ.

## Chính sách giữ từ 6B

Annotation: không đụng (đếm, subtype, rect, URI bằng nhau trước/sau); widget/AcroForm và optional content vẫn `UnsupportedPdfFeatureException` mặc định, `edit()` dùng cùng `PdfImportPolicy`.

## Giới hạn

`maxOverlayStreamsPerPage` (10 000), `maxEmbeddedFontBytes` (64 MiB), `maxEmbeddedImageBytes` (512 MiB), `maxAddedContentBytes` (512 MiB), thêm `maxImportedObjects` đã có. Văn bản quá dài, quá nhiều overlay, font/ảnh quá lớn → `PdfImportLimitExceededException`; ảnh > 64 triệu pixel bị từ chối trước khi giải mã; NaN/vô cùng/opacity ngoài 0..1/cỡ chữ ≤ 0/trang sai chỉ số → `IllegalArgumentException`. Lỗi trong callback hoàn tác trang (`/Contents`, `/Resources`, bộ đếm tên) về trước lời gọi.

## Kết quả đo

Maven (07/10/2026) sau thay đổi: `clean test`, `-Pworkflow-deps`, `-Pworkflow-deps-next` đều BUILD SUCCESS. Baseline `5ff28ec` (ba profile) cũng xanh trước khi sửa; `LargeHostileInputE2eTest` không OOM lần nào trong các lần chạy này.

Module có 187 test (+82 so với 6B): `PdfEditingStructureTest` 20, `PdfEditingVisualTest` 13, `PdfEditingIntegrationTest` 44, `PdfMetadataEditingTest` 5 (+ 105 của 6B).

- **Cô lập state** (bitmap): nội dung gốc để lại CTM co 0.1, clip 1×1, tô đỏ, alpha 0.1 không ảnh hưởng overlay (hộp xanh đặc đúng 10..59 × 240..289); underlay đổi CTM/màu/alpha không ảnh hưởng nội dung gốc, ngoài vùng underlay **0 pixel khác** bản gốc.
- **Thứ tự**: 2 underlay (cái sau trên), gốc trên mọi underlay, 2 overlay (cái sau trên), trắng đặc che chữ gốc, đỏ mờ composite lên trắng.
- **Hình học**: 8 kiểu trang × 3 vị trí (xem trên). **Unicode**: trích đúng bằng PDFBox. **PNG alpha / JPEG pass-through / opacity**: kiểm bằng bitmap và byte.
- **Corpus** (19 đầu vào: Fisca docx/xlsx/pptx, backend PDFBox, baseline đóng băng, PDFBox object/xref stream, hybrid, incremental): watermark chéo + số trang + header/footer + tem trên mọi trang → MediaBox/CropBox/Rotate/annotation bằng nhau, text gốc còn nguyên theo thứ tự stream, `revisionCount == 1`; chỉ thêm số trang → **mọi pixel ngoài ô số trang bằng đúng bản gốc** trên toàn corpus.
- **Tích hợp**: merge → watermark → số trang (đúng 1 font thêm cho mọi trang); split → tem khác nhau từng phần; trang sinh (`appendPage`) + trang import cùng sửa được; nguồn đóng trước khi ghi.
- **Tất định**: cùng thao tác + font + ảnh + metadata → byte y hệt (so byte).
- **1000 trang**: 50×20 trang + số trang + watermark → 1 FontDescriptor, 1 ExtGState; child JVM `-Xmx256m` (4 KiB nội dung/trang, TTF Noto): `pages=1000 bytes=4909259 editMs≈900 peakHeapMB=152` (tổng đỉnh các pool, cận trên). Bộ nhớ 6B (`[memory]`, 64 MiB nội dung) không đổi: `peakHeapMB=284` trên heap 256 MB.
- **Hiệu năng thô** (100 trang rất nhỏ, TTF 580 KB, ms tốt nhất của 3 lần): chỉ import 2 ms / 20 605 B; + số trang 5 ms / 49 798 B; + watermark 5–8 ms / 64 593 B. Phần lớn kích thước thêm là font subset nén; không tối ưu.
- **Hostile**: 100 000 overlay → bị chặn ở giới hạn mặc định trong vài giây; 101 stream với giới hạn 100; văn bản 5 000 ký tự khi giới hạn 10 000 B; font > giới hạn; ảnh > giới hạn; NaN/∞ ở toạ độ/transform; cỡ chữ âm; canvas dùng sau callback; callback sửa lại chính trang đang vẽ.
- **Artifact** (không commit) trong `fisca-pdf-manipulation/target/generated-pdf-manipulation/`: `overlay-text`, `underlay-text`, `watermark-vietnamese`, `watermark-image`, `watermark-rotated-pages`, `page-numbers`, `header-footer`, `stamp`, `metadata-edited`, `merge-watermarked` (.pdf) — mỗi file được đọc lại bằng reader Fisca và render bằng PDFBox trong test.
- **Phụ thuộc**: main chỉ import `java.*`/`javax.*` (ImageIO) và `vn.fisca.pdf.{core,reader,writer,manipulation}`; PDFBox chỉ ở test; enforcer `no-pdfbox-at-runtime` áp dụng; không thêm thư viện PDF nào.

## Giới hạn đã biết

- Canvas chưa có `setLineDash/setLineCap/Join`, `fillEvenOdd`, pattern/shading mới (có thể thêm nhờ `ContentStreamBuilder` đã hỗ trợ).
- Font chuẩn: chỉ Helvetica/Times-Roman/Courier thường (không đậm/nghiêng); độ rộng chính xác với ASCII, xấp xỉ với Latin-1 khác. Canh chữ xoay 45° dùng chiều cao hộp = cỡ chữ (căn giữa xấp xỉ theo thân chữ, không theo bbox glyph).
- Stream overlay không nén (nhỏ); font subset và ảnh được nén Flate. JPEG CMYK/4 thành phần bị từ chối.
- Số trang/watermark thấy tổng số trang tại lúc gọi: thêm trang trước, đánh số sau. `PdfPageEditor` giữ nguyên `/Contents` đã import tại lúc tạo editor; không hỗ trợ sửa `/Contents` bằng tay giữa chừng.
- `/UserUnit` không đổi toạ độ (đơn vị user-space); PDFBox không áp UserUnit khi render nên test xác nhận vị trí theo trang hiển thị.
- Link nội bộ/forms/OCG/tagging/outlines: chính sách 6B không đổi.

## Verdict

**SUCCESS** — Fisca hỗ trợ native overlay/underlay, watermark (chữ Unicode, ảnh PNG alpha/JPEG), đánh số trang, header/footer, tem đồ hoạ và sửa metadata `/Info`, trên cả PDF do Fisca sinh lẫn PDF ngoài hiện đại (object stream, xref stream, hybrid, incremental, DCT, alpha, annotation).
