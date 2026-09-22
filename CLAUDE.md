# Fisca PDF Maker — hướng dẫn phát triển hiện tại

Đọc trước khi làm: [`docs/DEVELOPMENT_PLAN.md`](docs/DEVELOPMENT_PLAN.md) (trạng thái, việc tiếp theo), [`docs/ENGINEERING_NOTES.md`](docs/ENGINEERING_NOTES.md) (quy tắc Office đã đo, bẫy thư viện), [`docs/AGENT_PROTOCOL.md`](docs/AGENT_PROTOCOL.md). Máy mới: [`docs/SETUP.md`](docs/SETUP.md).

## Mục tiêu

Hoàn thiện thư viện để **thay hoàn toàn Gotenberg (LibreOffice)** trong workflow-module (repo cạnh repo này, `../workflow-module`) cho DOCX và XLSX, rồi mới tích hợp `FiscaPdfConverter`. Workflow dùng `PdfPreviewAnalyzer` đọc toạ độ placeholder `{{code}}` trên PDF để đặt chữ ký, nên tiêu chí chính là **placeholder cùng trang và cùng vị trí với bản Office**. PPTX giữ mức MVP.

## Lộ trình

1. Gỡ chặn tích hợp (commit, publish, tương thích phiên bản workflow, font đóng gói, builder) — xong trừ publish.
2. Thước đo placeholder so với PDF Word/Excel; mở rộng bộ file thật — xong (bộ nghiệm thu: 32 file trong `D:\Workplace\TestFiles`).
3. Sửa những gì làm lệch/mất placeholder — xong.
4. Chứng minh trên bộ template thật: so sánh hàng loạt với Office và Gotenberg, sửa theo tần suất đến ngưỡng nghiệm thu — xong (22/09/2026; `BACK THẬT…xlsx` 39/41 trang là lệch môi trường tham chiếu, xem DEVELOPMENT_PLAN).
5. Chạy bền trong JVM: font tất định, giới hạn tài nguyên, file độc, tải đa luồng — **đang tới**.
6. Phát hành thư viện (publish, tương thích dependency của workflow).
7. Tích hợp workflow một lần: `FiscaPdfConverter`, lỗi/HTTP, warning, chuyển đổi template cũ, gỡ Gotenberg.
8. Staging rồi production; gỡ container Gotenberg.

Gotenberg bị loại bỏ hoàn toàn sau tích hợp: không cờ chọn converter, không fallback, không shadow. Không đụng workflow-module trước bước 7 nếu người dùng chưa đồng ý.

## Ràng buộc sản phẩm

- Java 21, Maven, chạy hoàn toàn trong JVM.
- Apache POI đọc OOXML; Apache PDFBox ghi PDF.
- Không Office/LibreOffice/Chromium/process ngoài/JNI trong code sản phẩm. Ngoại lệ có chủ đích: tải Google Fonts (tắt được bằng `downloadFonts(false)`).
- API/model không lộ kiểu POI hoặc PDFBox.
- DOCX/XLSX/PPTX phải đi qua cùng `DocumentRenderer`.
- Feature chưa hỗ trợ phải tạo warning; không được bỏ nội dung im lặng.
- Phải chạy được với POI 5.4.1 / PDFBox 3.0.7 (bản workflow ghim): `mvnw test -Pworkflow-deps`.

## Đo độ giống bản gốc

Chi tiết: [`docs/FIDELITY_MEASUREMENT.md`](docs/FIDELITY_MEASUREMENT.md).

- PDF tham chiếu xuất bằng Word/Excel qua COM (`tools/export-office-reference.ps1`) **chỉ để so sánh khi phát triển**.
- File thật của người dùng (máy gốc: `D:\Workplace\TestFiles`) là dữ liệu riêng: không commit; muốn đưa vào repo thì ẩn danh bằng `OoxmlAnonymizer` rồi xuất lại reference từ bản ẩn danh.
- `PlaceholderGeometryE2eTest` khóa sai số 2pt (lề trái + baseline) trên `fixtures/corpus/{docx,xlsx}/*-TPL-*`; lệch đã biết nằm trong `KNOWN_OFFSETS` — sửa xong phải xoá khỏi danh sách.

## Cách làm việc

Mỗi task phải có code production hoặc công cụ đo kèm test. Trước khi kết thúc một task code, tại gốc repo:

```powershell
.\mvnw.cmd test
```

Cập nhật trạng thái trong `docs/DEVELOPMENT_PLAN.md` và phát hiện kỹ thuật mới trong `docs/ENGINEERING_NOTES.md` cùng commit. Repo chỉ dùng một nhánh `main`: commit thẳng lên `main`, không tạo nhánh feature. Không push nếu người dùng chưa yêu cầu.

## Chưa làm

HTML, XLS, CSV, Spring auto-configuration, CI/release pipeline, abstraction mở rộng không phục vụ trực tiếp việc thay Gotenberg.
