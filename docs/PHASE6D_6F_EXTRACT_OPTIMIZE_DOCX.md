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

- `PdfToDocx.convert(bytes)` → `DocxConversion(docx, pages, paragraphs, tables, images, scannedPages)`; OOXML viết tay (không POI ở production), zip tất định.
- Đoạn văn: nối dòng khi dòng trước đã bị ngắt (từ đầu dòng sau không vừa chỗ trống), bỏ gạch nối cuối dòng, nhận căn trái/giữa/phải/đều, thụt lề trái và dòng đầu, khoảng cách trước đoạn, giãn dòng, Heading 1/2 theo cỡ chữ, gạch đầu dòng không bị nối.
- Run giữ font (tên họ đã chuẩn hoá), cỡ, đậm, nghiêng, màu.
- Bảng: ≥ 2 hàng nhiều mảnh chữ thẳng cột → `w:tbl`, ô xuống dòng được gộp, ô số căn phải; một hàng lẻ → đoạn có tab stop.
- Ảnh: inline theo thứ tự đọc, JPEG giữ nguyên byte, ảnh khác PNG (ảnh chụp → JPEG), tối đa 220 dpi theo kích thước đặt.
- Mỗi trang PDF bắt đầu trang Word mới (`pageBreakBefore`); khổ giấy theo trang đầu, lề theo vùng chữ.
- Trang scan không lớp chữ: giữ ảnh, đếm `scannedPages` (cần OCR); trang scan có lớp chữ OCR ẩn: dùng chữ, bỏ ảnh nền.
- Chưa làm: hình vẽ vector (đường kẻ, biểu đồ dạng path), form field, chú thích, danh sách đánh số tự động, header/footer riêng, nhiều cột kiểu Word, căn đều cho đoạn 2 dòng.
- Kiểm tra: PDF dựng bằng PDFBox (tiêu đề, đoạn căn đều, thụt dòng đầu, bảng, ảnh, tiếng Việt Type0 có màu), gạch nối + ngắt trang, trang scan, lớp OCR, PDF tham chiếu của corpus DOCX/XLSX/PPTX (> 97% từ giữ lại theo PDFBox), DOCX đầu ra render lại được bằng Fisca.
