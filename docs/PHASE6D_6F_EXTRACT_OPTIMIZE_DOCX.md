# Phase 6D–6F — Trích nội dung, nén PDF, PDF → Word

Ngày: 13/12/2026. Làm trên nhánh `cong-cu-pdf-nang-cao` (theo yêu cầu của chủ repo cho dự án ky-so-online), chưa gộp vào `main`.

## 6D — `fisca-pdf-extract`

- Reader: bộ lọc LZW, ASCIIHex, ASCII85, RunLength, TIFF predictor 2; `PdfContentParser` (lenient, ảnh inline); `decodePartially`.
- `PdfContentExtractor`: trạng thái đồ hoạ, toán tử văn bản, màu, Form XObject (độ sâu 16, chống vòng), ảnh; giới hạn 2 triệu glyph, 100 nghìn ảnh mỗi trang.
- `TextLayout` / `PdfTextExtractor`: dòng, khoảng trắng, cột (XY-cut), bảng, bỏ chữ in chồng, ghép dấu tổ hợp, NFC.
- `PdfImageDecoder`: ảnh về `BufferedImage` cùng alpha; JPEG giữ nguyên byte khi có thể.
- Kiểm tra: PDFBox làm oracle (vị trí glyph, chữ, điểm ảnh), corpus DOCX/XLSX/PPTX, tiếng Việt, trang xoay, PDF hỏng.

## 6E — `fisca-pdf-optimize`

- `PdfCompressedFileWriter` (writer): object stream 100 đối tượng/stream, xref stream PNG Up.
- `PdfOptimizer` + `OptimizeOptions` (LOW 300 dpi, MEDIUM 150 dpi q0,75, HIGH 96 dpi q0,55) + `OptimizeResult`.
- Kiểm tra: kích thước giảm theo preset, chữ PDFBox trích giống hệt, ảnh render khác < 4/255 trung bình, ảnh nét giữ lossless, gộp trùng, cờ chữ ký, PDF tham chiếu của corpus.

## 6F — `fisca-pdf-docx`

Xem phần 6F bên dưới (bổ sung khi xong).
