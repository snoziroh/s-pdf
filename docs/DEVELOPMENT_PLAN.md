# Kế hoạch phát triển tối thiểu — OOXML sang PDF

Cập nhật: 16/09/2026.

## 1. Mục tiêu duy nhất

Hoàn thành sớm nhất một thư viện Java có thể:

```java
RenderResult result = renderer.render(
    RenderRequest.builder(InputDocument.of(bytes, fileName)).build()
);
byte[] pdf = result.output();
```

Ba đầu vào bắt buộc, theo thứ tự triển khai: **DOCX → XLSX → PPTX**. Đầu ra luôn là PDF.

MVP được coi là chạy được khi cả ba định dạng đi qua cùng public API, trả về PDF hợp lệ, giữ đúng nội dung nhìn thấy và không âm thầm bỏ qua phần chưa hỗ trợ.

## 2. Phạm vi kỹ thuật cố định

- Java 21, Maven multi-module, chạy trong JVM.
- Apache POI đọc DOCX/XLSX/PPTX; Apache PDFBox ghi PDF.
- Dùng font Noto Sans đã có trong `fixtures/corpus/fonts/` để bảo đảm tiếng Việt.
- Giữ public contract hiện có trong `fisca-pdf-maker-api`.
- Tập trung implementation trong `fisca-pdf-maker-core` cho tới khi ba định dạng chạy được. Chưa tách thêm module nếu việc tách không trực tiếp làm một fixture OOXML xuất được PDF.
- Tận dụng `model`, `font`, `text` và `layout-flow` hiện có khi chúng giúp rút ngắn đường chạy. Không hoàn thiện abstraction chỉ để dự phòng.
- Không gọi Microsoft Office, LibreOffice, Chromium, process ngoài, dịch vụ mạng, JNI hoặc sidecar.

“Chính xác” trong MVP có nghĩa là:

- PDF mở lại được bằng PDFBox, có ít nhất một trang và text có thể tìm kiếm/copy.
- Text, dấu tiếng Việt, thứ tự section/sheet/slide và các khối nội dung chính không bị mất.
- Kích thước trang, lề, hướng giấy hoặc kích thước slide được lấy từ file nguồn khi có.
- Bảng, ảnh, merge, shape và page/slide break thuộc baseline fixture được render.
- Công thức XLSX dùng cached value; thiếu cache phải báo warning.
- Tính năng chưa hỗ trợ phải tạo `RenderWarning` có mã và vị trí nguồn; strict mode có thể từ chối. Không được bỏ nội dung im lặng.

Pixel-perfect với mọi file Office không phải điều kiện để có MVP chạy được. So sánh reference PDF, image diff và mở rộng fidelity chỉ thực hiện sau khi ba vertical slice đã hoàn tất.

## 3. Hiện trạng code

- API, model, font/text và flow layout đã có nền tảng cùng unit test.
- `fisca-pdf-maker-core` chưa có implementation production.
- Root POM chưa pin Apache POI/PDFBox.
- Chưa có code đọc OOXML và chưa có PDF backend.
- `SheetDocument` và `CanvasDocument` chưa đủ dữ liệu cho XLSX/PPTX.
- Các fixture baseline thật đã có tại `fixtures/corpus/docx`, `xlsx` và `pptx`.

Khoảng trống ngắn nhất cần lấp là: **public API → chọn format → POI đọc file → tạo drawing commands → PDFBox ghi bytes**.

## 4. Thứ tự phát triển code

Chỉ các bước dưới đây thuộc plan hiện tại. Mỗi bước phải gồm implementation và automated test; không có bước tài liệu độc lập.

### CODE-01 — Đường chạy đầu tiên: DOCX text → PDF

Mục tiêu: tạo PDF đầu tiên từ `DOCX-BASE-001` qua `DocumentRenderer`.

- Pin POI/PDFBox trong root POM và thêm dependency cần thiết vào `fisca-pdf-maker-core`.
- Tạo implementation public của `DocumentRenderer` trong `core`.
- Detect DOCX từ nội dung package, không chỉ từ extension.
- Đọc paragraph/run, explicit line break và page break bằng XWPF.
- Tạo trang A4 hoặc page properties của DOCX, wrap text cơ bản và ghi PDF bằng PDFBox.
- Nhúng Noto Sans; tiếng Việt phải trích xuất lại đúng bằng `PDFTextStripper`.
- Trả `RenderResult` cùng metadata/warnings; đóng mọi stream/document.

**Done:** test gọi public API với `DOCX-BASE-001`, PDFBox mở lại được, số trang > 0 và chứa đầy đủ các chuỗi baseline.

### CODE-02 — DOCX usable

Mục tiêu: DOCX thông dụng giữ được nội dung và bố cục chính.

- Style inheritance tối thiểu: font, size, bold, italic, color, alignment, spacing.
- Page size/orientation/margins, section và page break.
- Table: grid, width, border, padding, merge và cell content.
- Inline image với kích thước/aspect ratio; header/footer và page number cơ bản.
- Numbering/list và hyperlink text.
- Feature chưa hỗ trợ (ví dụ floating wrap phức tạp, equation, tracked changes) sinh warning thay vì biến mất.

**Done:** baseline và ít nhất một DOCX tổng hợp có paragraph, bảng, ảnh, header/footer và nhiều trang đều qua E2E test.

### CODE-03 — XLSX → PDF

Mục tiêu: mọi sheet được chọn xuất qua cùng `DocumentRenderer`.

- Detect XLSX và đọc workbook bằng XSSF.
- Mở rộng model vừa đủ cho sparse cell, row/column size, merge, style, sheet order và print settings.
- Render string, number, boolean, date và cached formula value theo display format.
- Render font, fill, border, alignment, wrap, row/column hidden và merged cell.
- Áp dụng print area, page size/orientation/margins, manual break, repeat titles và fit-to-page ở mức baseline cần.
- Không duyệt/in hàng triệu ô trống; thiếu cached formula value sinh warning.

**Done:** `XLSX-BASE-001` qua public API; PDF chứa đúng sheet/order/value, merge không lặp text và mọi trang mở lại được.

### CODE-04 — PPTX → PDF

Mục tiêu: mỗi slide được render thành đúng một trang PDF.

- Detect PPTX và đọc presentation bằng XSLF.
- Mở rộng canvas model vừa đủ cho slide, textbox, shape, image, group, transform và z-order.
- Giữ slide size/aspect ratio; resolve theme/master/layout cho thuộc tính baseline cần.
- Render text runs, bullets, alignment, line/fill, image crop/rotation và group transform.
- Animation, video, SmartArt/chart/effect chưa hỗ trợ sinh warning rõ ràng.

**Done:** `PPTX-BASE-001` qua public API; số trang bằng số slide được chọn, text searchable đúng thứ tự và các shape/image baseline hiện diện.

### CODE-05 — Hợp nhất, lỗi và API dùng thực tế

Mục tiêu: một dependency có thể chuyển cả ba định dạng ổn định.

- AUTO detection phân biệt DOCX/XLSX/PPTX bằng content types/relationships.
- Chuẩn hóa strict/lenient, feature warning, giới hạn ZIP/XML tối thiểu và lỗi input hỏng.
- Không trả PDF dở dang khi render thất bại.
- Thêm facade/factory đơn giản để caller không tự lắp dependency graph.
- Thêm E2E regression chạy cả ba fixture trong cùng test suite.
- Thêm một consumer test ngoài module implementation hoặc integration-test module để chứng minh cách dùng dependency.

**Done:** `mvn.cmd test` xanh trên full reactor; consumer chỉ dùng public API và chuyển thành công DOCX, XLSX, PPTX thành PDF.

### CODE-06 — Sửa fidelity theo file thật

Chỉ bắt đầu sau CODE-05. Lặp theo lỗi quan sát được trên file thật của người dùng:

1. Thêm fixture tái hiện tối thiểu.
2. Viết test đỏ về content/page/geometry liên quan.
3. Sửa importer/layout/renderer.
4. Chạy regression cả ba định dạng.

Không tạo roadmap tài liệu hoặc abstraction mới cho lỗi chưa có fixture.

## 5. Luật chọn việc

1. Luôn chọn item nhỏ nhất làm fixture kế tiếp đi qua public API và ra PDF đúng hơn.
2. Ưu tiên vertical slice E2E hơn hoàn thiện riêng một tầng kiến trúc.
3. Code production và test nằm trong cùng thay đổi.
4. Chỉ refactor/tách module khi code đang chạy chứng minh nhu cầu.
5. Không thêm format HTML, XLS, CSV hoặc tính năng phát hành trước khi CODE-05 Done.
6. Không cập nhật compatibility matrix, corpus manifest hoặc tài liệu kiến trúc trong một task riêng. Chỉ sửa tài liệu nếu contract public thật sự thay đổi.

## 6. Kiểm tra bắt buộc cho mỗi bước

Lệnh chuẩn:

```powershell
Set-Location 'D:\Workplace\pdf-maker'
mvn.cmd test
```

Test E2E của mỗi format phải kiểm tra tối thiểu:

- output bắt đầu bằng PDF hợp lệ và PDFBox load được;
- số trang mong đợi;
- text nguồn quan trọng trích xuất lại đúng, gồm tiếng Việt;
- số section/sheet/slide không bị mất mà không có warning;
- output không rỗng và tài nguyên được đóng;
- cùng input/config cho kết quả cấu trúc ổn định.

## 7. Ngoài plan cho tới khi CODE-05 hoàn tất

- Viết thêm tài liệu, ADR, board, handoff template, migration guide hoặc examples.
- License, SBOM, changelog, release/publish, CI matrix, benchmark và optimization.
- Reference PDF, screenshot, image diff, SSIM, holdout corpus và tuyên bố tương thích pixel-perfect.
- HTML/CSS, XLS, CSV, Spring Boot auto-configuration, chart/SmartArt/media nâng cao.
- Thiết kế plugin/provider/capability API tổng quát chưa được ba vertical slice yêu cầu.

Các tài liệu cũ trong `docs/contracts/` và `docs/corpus/` chỉ là tài liệu tham khảo cho giai đoạn sau; chúng không tạo task và không chặn CODE-01 đến CODE-05.
