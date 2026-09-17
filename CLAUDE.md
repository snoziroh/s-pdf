# Fisca PDF Maker — hướng dẫn phát triển hiện tại

Đọc `docs/DEVELOPMENT_PLAN.md` trước khi sửa code.

## Mục tiêu

Đưa DOCX, XLSX và PPTX qua public Java API hiện có và trả về PDF hợp lệ nhanh nhất có thể. Thứ tự bắt buộc: **DOCX → XLSX → PPTX**.

## Ưu tiên

- Chỉ làm các bước CODE-01 đến CODE-05 trong development plan.
- Mỗi task phải có code production và test; không tạo task thuần tài liệu.
- Làm vertical slice E2E trước, chỉ tổng quát hóa sau khi có ít nhất hai format thực sự cần chung code.
- Tập trung implementation trong `fisca-pdf-maker-core` để giảm số module/contract phải dựng trước MVP.
- Feature chưa hỗ trợ phải tạo warning; không được bỏ nội dung im lặng.

## Ràng buộc

- Java 21, Maven, chạy hoàn toàn trong JVM.
- Apache POI đọc OOXML; Apache PDFBox ghi PDF.
- Không Office/LibreOffice/Chromium/process ngoài/dịch vụ mạng/JNI.
- API/model không lộ kiểu POI hoặc PDFBox.
- Dùng fixture thật trong `fixtures/corpus/` và font trong `fixtures/corpus/fonts/`.
- DOCX/XLSX/PPTX phải đi qua cùng `DocumentRenderer`.

## Cách làm việc

Agent được sửa code trong workspace và chạy test. Trước khi kết thúc một task code:

```powershell
Set-Location 'D:\Workplace\pdf-maker'
mvn.cmd test
```

Không chờ reference PDF hoặc visual diff để phát triển. Nghiệm thu MVP bằng E2E assertions: PDF mở được, số trang đúng, text searchable đúng (bao gồm tiếng Việt), không mất section/sheet/slide và unsupported feature có warning.

## Không làm trước CODE-05

Tài liệu/ADR/board, compatibility matrix, corpus reference, image diff, CI, release, license/SBOM, benchmark, HTML, XLS, CSV, Spring auto-configuration và abstraction mở rộng.
