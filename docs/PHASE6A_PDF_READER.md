# Phase 6A — PDF Reader foundation (07/10/2026)

Baseline `4afbeda`, cây sạch. Module mới `fisca-pdf-reader` (phụ thuộc production duy nhất: `fisca-pdf-core`).
Phạm vi: **chỉ đọc**. Không merge/split/copy/watermark/extract/encryption/forms/repair.
Verdict: xem cuối file.

## Kiến trúc

```
fisca-pdf-core  ──►  fisca-pdf-reader (main: chỉ core)
                      test: writer, maker-core, backend-pdfbox, pdfbox (oracle)
```

`PdfReader.open(Path | byte[] | InputStream | PdfSource [, PdfReadLimits])` → `PdfReadDocument` (AutoCloseable):
`version()`, `catalog()`, `trailer()`, `pageCount()`, `page(i)`/`pages()` (`PdfPageView`), `info()`, `documentId()`,
`resolve(obj)`, `decode(stream)`, `xref()`, `revisionCount()`.

Thay đổi ở `fisca-pdf-core` (tối thiểu, writer không đổi hành vi): `PdfStream.ofStored` (stream đúng như trong file, giữ `/Length`),
`PdfDictionary.Builder.remove`, `PdfRectangle`. Model đối tượng được dùng chung reader/writer, không nhân đôi.

## Các lớp (package `vn.fisca.pdf.reader`)

| Lớp | Việc |
|---|---|
| `PdfSource`, `ByteArrayPdfSource`, `PathPdfSource`, `OffsetPdfSource` | truy cập ngẫu nhiên chỉ-đọc; Path dùng `FileChannel` đọc theo vị trí, `bytesRead()` để test tính lười |
| `PdfCursor` | cửa sổ đệm 8 KiB trên source (không nạp cả file) |
| `PdfTokenizer`, `PdfToken` | pull tokenizer: NUMBER, NAME, STRING, HEX_STRING, ARRAY/DICT start/end, TRUE, FALSE, NULL, OBJ, ENDOBJ, STREAM, ENDSTREAM, R, KEYWORD, EOF |
| `PdfObjectParser` | đối tượng trực tiếp + tham chiếu `n g R` (lookahead có lùi) |
| `PdfObjectReader` | `n g obj … endobj`, stream theo `/Length` (trực tiếp hoặc gián tiếp) |
| `PdfXrefLoader` | `startxref`, bảng classic, xref stream, hybrid `/XRefStm`, chuỗi `/Prev`, gộp (bản mới thắng) |
| `PdfObjectResolver` | tra xref → parse → cache; ObjStm (LRU 16); bảo vệ vòng khi nạp |
| `PdfStreamDecoder` | `/Filter` + `/DecodeParms`: FlateDecode + predictor PNG 10–15 |
| `PdfPageTree` | duyệt `/Pages` bằng stack tường minh, kế thừa MediaBox/CropBox/Rotate/Resources |
| `PdfDocumentInfo`, `PdfTextStrings`, `PdfDocumentId` | `/Info`, PDFDocEncoding/UTF-16/UTF-8 BOM, `/ID` |

## Quyết định

- **Header**: `%PDF-` được tìm trong `maxHeaderSearch` (mặc định 1024) byte đầu; byte rác trước đó bị bỏ qua và mọi offset tính từ header (`OffsetPdfSource`). Chấp nhận 1.0–1.9 và 2.0; khác → `UnsupportedPdfFeatureException`.
- **startxref**: tìm lần xuất hiện cuối trong 2048 byte cuối (không đòi `%%EOF` là byte cuối, chấp nhận whitespace thừa).
- **Số**: `PdfNumber` (BigDecimal). Chấp nhận `123 -123 +4 12.34 -.5 5.`; từ chối `NaN/Infinity/1e5/--5/1.2.3`. `5.0` đọc ra là số nguyên (`isInteger`) vì model chuẩn hoá. Chỉ số không dấu mới là phần của tham chiếu.
- **Dictionary**: khoá phải là name; khoá trùng → **giá trị cuối thắng**; giá trị `null` ≡ vắng mặt nên bị bỏ. `0 g R` → null.
- **Name** `#xx` giải mã (UTF-8 nếu hợp lệ, không thì Latin-1); `#00`/escape hỏng → lỗi.
- **Object header** phải khớp xref (số + generation), nếu không → `MalformedPdfException`. Tham chiếu có generation cũ → null (đúng spec).
- **Stream**: `stream` phải theo sau bởi CRLF/LF/CR; `/Length` hợp lệ là bắt buộc và sau dữ liệu phải là `endstream` — **không quét mù `endstream`**, không repair.
- **Entry in-use offset 0** coi là free. Offset ≥ độ dài file → lỗi ngay lúc đọc xref.
- **Hybrid**: trong một revision, entry classic in-use thắng, rồi entry của `/XRefStm`, rồi entry classic free (đối tượng nén được đánh dấu free trong bảng classic).
- **Trailer gộp**: bản mới nhất; `/Root /Info /ID /Encrypt /Size` thiếu thì lấy từ bản cũ hơn. `/Encrypt` ở bất kỳ trailer nào → `EncryptedPdfNotSupportedException` trước khi đọc đối tượng.
- **Page tree**: không tin `/Count`; mỗi node chỉ được thăm một lần (loại cả vòng lẫn node dùng chung); giới hạn độ sâu/số trang. Thiếu `/MediaBox` → US Letter (như trình xem phổ biến). `/CropBox` mặc định = MediaBox, không cắt (oracle test tự cắt khi so với PDFBox). `/Rotate` phải là bội của 90, chuẩn hoá về 0/90/180/270.
- **Đối tượng trả ra là bất biến** (`PdfDictionary`, `PdfArray` immutable; `PdfStream.data()` trả bản sao). Tham chiếu bên trong không tự giải (lazy), nên đồ thị có vòng (Page→Parent) không tốn gì.
- **Thread-safety**: `PdfReadDocument` **không** thread-safe (cache không đồng bộ). Các document khác nhau độc lập hoàn toàn (test 16 luồng).
- **Đóng**: sau `close()` mọi thao tác cần source ném `IllegalStateException("…closed")` (lỗi lập trình, không phải lỗi dữ liệu). `open` thất bại thì source/temp file được dọn.
- **InputStream**: spool vào bộ nhớ tới 8 MiB, quá thì sang temp file `fisca-pdf-*.tmp` xoá khi close; luôn chặn bởi `maxFileBytes`.

## Giới hạn (`PdfReadLimits`)

`maxFileBytes 512MiB`, `maxHeaderSearch 1024`, `maxObjects 5M`, `maxXrefSections 1000`, `maxObjectStreamObjects 200k`,
`maxNestingDepth 100` (mảng/dictionary/ngoặc trong string), `maxArrayEntries 1M`, `maxDictionaryEntries 1M`, `maxStringBytes 16MiB`,
`maxStreamBytes 512MiB`, `maxDecodedStreamBytes 512MiB`, `maxDecompressionRatio 1100` (chỉ xét khi đầu ra > 16 MiB),
`maxPageTreeDepth 100`, `maxPages 1M`. Số học offset/kích thước dùng `Math.*Exact` (`PdfSources`), mọi `long→int` đi qua `toInt`.

Lỗi do dữ liệu luôn là `PdfReadException` (`MalformedPdfException`, `UnsupportedPdfFeatureException` ⊃ `UnsupportedPdfFilterException`,
`EncryptedPdfNotSupportedException`, `PdfReadLimitExceededException`, `PdfSourceException`).

## Hỗ trợ / không hỗ trợ

Có: classic xref (nhiều subsection, có khoảng trống), **xref stream**, **object stream**, **hybrid**, chuỗi `/Prev` (incremental),
linearized (đọc qua xref cuối), Flate + predictor PNG 10–15, catalog, page tree, trang kế thừa, content stream/resources (chưa diễn giải),
metadata, `/ID`.

Chưa: mọi filter khác Flate (nhận diện tên để báo lỗi rõ: ASCIIHex, ASCII85, LZW, DCT, JPX, CCITT, RunLength, Crypt, JBIG2),
predictor TIFF 2, mã hoá/mật khẩu, sửa file hỏng (không rebuild xref), `/Extends` của ObjStm, tham chiếu gián tiếp trong dictionary của chính xref stream,
`/Count` làm chỉ dẫn, nội dung stream nội tuyến.

## Kiểm thử (`fisca-pdf-reader/src/test`)

- `PdfObjectParserTest`: mọi loại object, escape, giới hạn. `PdfStreamTest`: Flate, predictor 5 loại hàng, bomb/ratio, filter lạ.
- `PdfReaderStructureTest`: fixture dựng tay (`TestPdf`) cho classic, nhiều subsection, xref stream (±predictor), ObjStm, hybrid, incremental 2–3 revision, xoá bằng free entry, linearized, header rác, I/O (Path lười, InputStream spool).
- `PdfReaderMalformedTest`: ~60 file hỏng + giới hạn → luôn `PdfReadException`.
- `PdfReaderFuzzTest`: 5×1000 đột biến cố định seed + cắt cụt từng byte; chỉ chấp nhận parse được hoặc `PdfReadException`.
- `PdfReaderCorpusTest`: PDF do Fisca (6 fixture DOCX/XLSX/PPTX), do backend PDFBox, PDFBox native (classic + xref/object stream + incremental), toàn bộ PDF đóng băng trong `fixtures/` (`backend-baseline`, `corpus/**/reference.pdf`) — mỗi file so với PDFBox: version, số trang, MediaBox, CropBox, Rotate, số content stream, Info.
- `PdfReaderConcurrencyTest`, `NoPdfboxInReaderTest` (không `org.apache.pdfbox/fontbox` trong `src/main`, PDFBox chỉ `scope=test`; enforcer `no-pdfbox-at-runtime` áp dụng cho module).

## Next (chỉ đề xuất)

6B: import/copy object, extract/reorder/delete page, merge, split, save. 6C: watermark/overlay/sửa metadata. Sau đó forms, mã hoá, chữ ký, annotation, render.
