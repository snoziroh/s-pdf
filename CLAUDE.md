# Fisca PDF Maker — hướng dẫn phát triển hiện tại

`docs/DEVELOPMENT_PLAN.md` mô tả MVP CODE-01..05 (đã xong); mục "Hiện trạng code" trong đó đã lỗi thời.

## Mục tiêu

Hoàn thiện thư viện để **thay hoàn toàn Gotenberg (LibreOffice)** trong `D:\Workplace\workflow-module` cho DOCX và XLSX, rồi mới tích hợp `FiscaPdfConverter` vào workflow. Workflow dùng `PdfPreviewAnalyzer` đọc toạ độ placeholder `{{code}}` trên PDF để đặt chữ ký, nên tiêu chí chính là **placeholder cùng trang và cùng vị trí với bản Word**. PPTX giữ nguyên mức MVP.

## Lộ trình

1. Gỡ chặn tích hợp: commit, publish GitLab Package Registry, tương thích phiên bản workflow (`-Pworkflow-deps`), font đóng gói, builder cấu hình.
2. Thước đo: so toạ độ placeholder với PDF tham chiếu của Word/Excel; mở rộng bộ file thật.
3. Sửa những gì làm lệch/mất placeholder: ngắt dòng tài liệu dài, text box, `fitToPage` XLSX, tính lại công thức, chuẩn hoá NFC.
4. Tích hợp workflow có cờ chọn converter + fallback Gotenberg; giới hạn đồng thời, metrics; chạy shadow.
5. Các tính năng còn lại theo tần suất trong bộ file thật.

Không đụng workflow-module trước bước 4 nếu người dùng chưa đồng ý.

## Ràng buộc sản phẩm

- Java 21, Maven, chạy hoàn toàn trong JVM.
- Apache POI đọc OOXML; Apache PDFBox ghi PDF.
- Không Office/LibreOffice/Chromium/process ngoài/JNI trong code sản phẩm. Ngoại lệ có chủ đích: tải Google Fonts (tắt được bằng `downloadFonts(false)`).
- API/model không lộ kiểu POI hoặc PDFBox.
- DOCX/XLSX/PPTX phải đi qua cùng `DocumentRenderer`.
- Feature chưa hỗ trợ phải tạo warning; không được bỏ nội dung im lặng.
- Phải chạy được với POI 5.4.1 / PDFBox 3.0.7 (bản workflow ghim).

## Đo độ giống bản gốc

- PDF tham chiếu được xuất bằng Word/Excel qua COM (`tools/export-office-reference.ps1`) **chỉ để so sánh khi phát triển**, không bao giờ trong sản phẩm.
- File thật của người dùng (vd `D:\Workplace\TestFiles`) là dữ liệu riêng: không commit. Muốn đưa vào repo thì chạy `OoxmlAnonymizer` (xáo chữ/số, giữ placeholder, thay ảnh; `mvn.cmd test-compile` rồi `java -cp fisca-pdf-maker-core/target/test-classes vn.fisca.pdfmaker.core.tools.OoxmlAnonymizer in out`) rồi xuất lại reference từ bản đã ẩn danh. Cách làm và nguồn gốc fixture: `fixtures/corpus/docx/TEMPLATES.md`.
- Fixture có placeholder nằm ở `fixtures/corpus/{docx,xlsx}/*-TPL-*/{input,reference.pdf}`; `PlaceholderGeometryE2eTest` khóa sai số 2pt (lề trái + baseline); lệch đã biết nằm trong `KNOWN_OFFSETS` — sửa xong phải xoá khỏi danh sách. Test render bằng font đóng gói (Liberation/Carlito), không font máy, không mạng.
- Báo cáo trên thư mục file thật: `mvn.cmd test -pl fisca-pdf-maker-core -am -Dtest=OfficeReferenceReportTest -Dsurefire.failIfNoSpecifiedTests=false -Dfisca.pdfmaker.referenceDir=<thư mục>`.

## Cách làm việc

Mỗi task phải có code production hoặc công cụ đo kèm test. Trước khi kết thúc một task code:

```powershell
Set-Location 'D:\Workplace\pdf-maker'
mvn.cmd test
```

Commit trên nhánh feature, không push nếu người dùng chưa yêu cầu.

## Chưa làm

HTML, XLS, CSV, Spring auto-configuration, CI/release pipeline, abstraction mở rộng không phục vụ trực tiếp việc thay Gotenberg.
