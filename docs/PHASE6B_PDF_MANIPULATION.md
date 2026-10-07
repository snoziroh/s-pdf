# Phase 6B — PDF page manipulation (07/10/2026)

Baseline `aecdccb`, cây sạch. Module mới `fisca-pdf-manipulation` (production chỉ phụ thuộc `fisca-pdf-core`, `-reader`, `-writer`; không PDFBox/FontBox).
Phạm vi: thao tác **cấp trang** bằng cách **sao chép đồ thị đối tượng**. Không parse content stream, không render lại, không giải mã/mã hoá lại font/ảnh.
Chưa làm: overlay/watermark/sửa metadata (6C), forms/security/chữ ký (7).

## Kiến trúc

```
fisca-pdf-reader ─► fisca-pdf-manipulation ─► fisca-pdf-writer
   (nguồn bất biến)     (importer + đích)        (PdfFileWriter)
```

| Lớp (`vn.fisca.pdf.manipulation`) | Việc |
|---|---|
| `PdfManipulation` | API tĩnh: `extract`, `delete`, `reorder`, `duplicate`, `merge`, `split`, `splitEvery` (+ overload `PdfManipulationOptions`). Trả `PdfManipulationReport` (số trang, version, warnings) |
| `PdfOutputDocument` | tài liệu **đích** đang dựng: `importPage`, `appendPage` (trang tự dựng), `addObject`, `write`. Trộn trang import và trang sinh tuỳ ý |
| `PdfObjectImporter` | lõi: `importPage`, `importObject`; remap tham chiếu, BFS, chia sẻ, cách ly page tree |
| `PdfImportPolicy` | MỘT chỗ ghi chính sách annotation/link/outline/tagging/forms/OCG/metadata |
| `PdfManipulationLimits` | `maxImportedObjects`, `maxImportedStreamBytes`, `maxOutputPages`, `maxImportDepth` (tách khỏi `PdfReadLimits`) |
| `PdfPageRange`, `PdfSplitTarget` | khoảng trang **0-based, đóng hai đầu**; đích split mở/ghi/đóng từng phần |
| `PdfManipulationException`, `PdfImportLimitExceededException` | lỗi yêu cầu/giới hạn; lỗi nguồn giữ nguyên `PdfReadException`, `UnsupportedPdfFeatureException` tái dùng |

Thay đổi ngoài module: `PdfStream.withDictionary` (core: cùng byte đã lưu, từ điển khác, không copy payload); `PdfFileWriter.write(..., String version, ...)` (writer: header version tuỳ chọn, mặc định vẫn 1.7). Writer sinh PDF hiện có không đổi.

## Importer

- **Khoá ánh xạ** = (định danh tài liệu nguồn, số object, generation) → số object đích. Định danh nguồn là identity của `PdfReadDocument` (giữ yếu `WeakHashMap`), nên `12 0 R` của A và B không đụng nhau; cùng một `PdfReadDocument` merge hai lần dùng chung ánh xạ.
- **Chu trình**: dành số đích và ghi ánh xạ **trước** khi sao chép nội dung. Duyệt **BFS bằng hàng đợi**, không đệ quy qua tham chiếu gián tiếp → chuỗi độc hại tốn một bộ đếm, không tốn stack. Đệ quy chỉ trên giá trị trực tiếp (đã bị reader giới hạn lồng nhau 100).
- **Độ sâu**: khoảng cách (số object gián tiếp liên tiếp) từ trang tới object; `> maxImportDepth` → `PdfImportLimitExceededException`. Test: chuỗi dài đúng limit+1 vẫn qua, limit+2 bị từ chối; chuỗi 20 000 không StackOverflow.
- **Chia sẻ**: một object nguồn → một object đích cho cả importer (font/ảnh/ExtGState/resource dict dùng chung nhiều trang chỉ được chép một lần). 100 trang cùng font+ảnh+gstate → đúng 1 font, 1 ảnh, 1 gstate.
- **Stream thô**: sao chép byte đã lưu + từ điển (Filter/DecodeParms giữ nguyên, kể cả DCT/JPX/LZW/ASCII85/filter lạ); bỏ `/Length` (gián tiếp hay cũ) để writer ghi lại đúng. Không decode → ảnh JPEG byte-y-hệt.
- **Sở hữu**: byte stream được đưa vào đích ngay khi `importPage` trả về → **đóng nguồn trước `write()` vẫn đúng** (có test). Đổi lại, đích giữ toàn bộ byte đã import trong RAM tới `write()`.
- **Cách ly page tree**: từ điển trang mới (`/Type /Page`, `/Parent` = page tree đích) với mọi khoá của trang trừ `Parent, Annots, StructParents, B`; **kế thừa được vật chất hoá** (`Resources`, `MediaBox`, `CropBox`, `Rotate` lấy giá trị thô của tổ tiên gần nhất nên resource dict dùng chung vẫn dùng chung; thiếu MediaBox hoàn toàn thì dùng giá trị mặc định reader). Mọi tham chiếu chung tới `/Page`/`/Pages` của nguồn (annotation `/P`, Dest) không bao giờ bị chép: trỏ tới trang đích nếu trang đó được import, ngược lại thành null.
- Mỗi lần import một trang là một từ điển trang riêng (duplicate hợp lệ), nội dung/resources dùng chung.
- **Ghi**: chỉ object **đạt tới được** từ catalog/info, đánh số lại theo thứ tự khám phá (xác định) → không có object mồ côi, không giữ lịch sử revision, không xref stream (classic xref như mọi PDF Fisca). Version header = max(header, `/Version` catalog) của mọi nguồn, không hạ.

## Chính sách (ghi ở `PdfImportPolicy`)

| Tính năng | Hành vi |
|---|---|
| Annotation | import toàn đồ thị (appearance, action); `/P` remap; URI giữ nguyên |
| Link nội bộ | `/Dest`, GoTo `/D` dạng mảng: remap tới **bản đầu tiên** của trang đích nếu trang đó có trong output, ngược lại bị xoá (null). Dest theo **tên**: xoá + cảnh báo (name tree không import) |
| Outlines, Names/Dests, XMP, PageLabels, ViewerPreferences | không import (catalog đích chỉ có `/Type`, `/Pages`); không còn tham chiếu treo |
| Tagging | không import `/StructTreeRoot`; xoá `/StructParents`, `/StructParent` → output không tagged |
| Forms | trang có widget annotation: mặc định `UnsupportedPdfFeatureException`; `DROP_WIDGETS` bỏ widget + cảnh báo. Áp dụng cả merge |
| Optional content | trang dùng `/OCG`, `/OCMD`, `/OC`: mặc định `UnsupportedPdfFeatureException`; `KEEP_VISIBLE` giữ object, không `/OCProperties`, hiện hết + cảnh báo |
| Metadata | `/Info` của nguồn **đầu tiên** (Title, Author, Subject, Keywords, Creator, CreationDate), Producer = "Fisca PDF Manipulation", không ModDate; `/ID` nguồn không chép (writer Fisca không ghi `/ID`) |
| Mã hoá | reader từ chối khi mở → `EncryptedPdfNotSupportedException`, không đổi |
| Output rỗng | từ chối: `extract` rỗng, `delete` hết trang, `merge([])` → `IllegalArgumentException` |
| Nguồn đã đóng | `IllegalStateException` (không bị đổi thành lỗi PDF hỏng) |

Chỉ số trang **0-based** ở mọi API; danh sách của người gọi không bao giờ bị khử trùng.

## Kết quả đo

Maven (07/10/2026), `clean test` đủ ba profile: mặc định, `-Pworkflow-deps`, `-Pworkflow-deps-next` đều BUILD SUCCESS.
Baseline trước khi sửa (HEAD `aecdccb`): mặc định và `workflow-deps` thành công; `workflow-deps-next` lỗi OOM ngắt quãng ở `LargeHostileInputE2eTest` (child JVM 512 MB; tái hiện 2/2 lần ở baseline, qua ở lần chạy sau Phase 6B) — không liên quan thay đổi này.

Module có 105 test (`NoPdfboxInManipulationTest` 3, `PdfManipulationTest` 19, `PdfObjectImporterTest` 19, `PdfManipulationCorpusTest` 61, `PdfManipulationScaleTest` 2, `PdfManipulationArtifactsTest` 1):

- **Corpus** (19 đầu vào × extract-toàn-bộ / reorder-đảo / duplicate / subset / delete / split-từng-trang→merge): Fisca docx/xlsx/pptx, backend PDFBox docx/xlsx/pptx, baseline đóng băng (composite, xlsx multipage/images, pptx multislide/images), PDFBox có object stream + xref stream và bản classic (ảnh DCT, alpha + `/Group`, link URI + GoTo, ảnh inline, Rotate 90/270, CropBox, UserUnit), tự dựng classic / xref-stream+ObjStm / hybrid / incremental `/Prev`. Mỗi trang output so với đúng trang nguồn bằng PDFBox: **0 pixel khác ở 96 DPI**, text, MediaBox/CropBox/Rotate/UserUnit, danh sách annotation (subtype, rect, URI) bằng nhau; PDFBox nạp được mọi output; Fisca đọc lại một revision, `/Parent` đúng.
- **Merge hỗn hợp**: docx→xlsx→pptx (Fisca và backend PDFBox) và 8 nguồn khác thời/khác writer vào một file, đúng thứ tự, parity từng trang.
- **Incremental**: output chỉ có revision mới nhất (nội dung cũ không còn trong file), `revisionCount == 1`.
- **Dedupe**: 100 trang cùng font+ảnh+ExtGState → 1/1/1 đối tượng; tổng 206 object.
- **Scale**: 50×20 = 1000 trang merge đúng thứ tự. Child JVM `-Xmx256m` merge 50 file × 20 trang (≈64 MiB nội dung, output 65.7 MB) thành công; tổng đỉnh các pool heap báo 284 MB (số cộng các đỉnh không đồng thời nên là cận trên).
- **Hostile**: tự tham chiếu, chu trình resource/annotation/Popup, mảng 5 000 tham chiếu giống nhau, chuỗi 20 000 object (limit nâng), chuỗi đúng limit vs limit+1, giới hạn object/trang/byte stream.
- **Phụ thuộc**: main chỉ import `java.*` và `vn.fisca.pdf.{core,reader,writer,manipulation}`; enforcer `no-pdfbox-at-runtime` áp dụng; pom có PDFBox đúng một lần, phạm vi test.

Artifact (không commit): `fisca-pdf-manipulation/target/generated-pdf-manipulation/{extract,reordered,duplicated,merged,merge-modern,merge-incremental}.pdf`, `split/part-001.pdf…`.

## Giới hạn đã biết

- Đích giữ byte stream đã import trong RAM tới `write()` (đổi lấy việc nguồn đóng được sớm); output được ghi streaming nhưng tập object phải nằm trong bộ nhớ.
- Chưa import: outlines, name tree/dests, PageLabels, XMP, StructTree (output không tagged), AcroForm (mặc định từ chối), OCProperties (mặc định từ chối). Link theo tên bị xoá.
- Link nội bộ trỏ vào bản đầu tiên của trang bị nhân đôi; trang không có trong output → link mất đích (không treo).
- Resource giống hệt nhau từ các nguồn khác nhau không được hợp nhất.
- Không có API đường dẫn tiện lợi (`PdfFiles.merge(Path…)`), không có `PdfManipulation` cho trang sinh trực tiếp bằng writer cũ (chỉ `PdfOutputDocument.appendPage`).
- Output luôn dùng classic xref; header version = cao nhất của nguồn.

## Verdict

**SUCCESS** — Fisca hỗ trợ native thao tác trang, merge và split trên PDF hiện hữu, kể cả PDF ngoài hiện đại (object stream / xref stream / hybrid / incremental, DCT, alpha, annotation), không PDFBox ở runtime.
