# Quy trình làm việc

Áp dụng cho lộ trình trong [`DEVELOPMENT_PLAN.md`](DEVELOPMENT_PLAN.md).

## Vòng lặp

1. Chọn mục chưa xong đầu tiên của bước đang làm trong development plan (hoặc mục người dùng chỉ định).
2. Có fixture tái hiện chưa? Nếu chưa: tạo fixture tối thiểu, hoặc ẩn danh file thật theo [`FIDELITY_MEASUREMENT.md`](FIDELITY_MEASUREMENT.md).
3. Viết test đỏ (content/page/geometry), sửa code production trong cùng lượt.
4. Chạy full reactor, và profile tương thích workflow nếu đụng dependency hoặc API POI/PDFBox:

```powershell
.\mvnw.cmd test
.\mvnw.cmd test -Pworkflow-deps
.\mvnw.cmd test -Pworkflow-deps-next   # nếu đụng dependency: cây Spring Boot 4 chưa commit của workflow
```

5. Lệch fidelity đã sửa → xoá khỏi `KNOWN_OFFSETS` trong `PlaceholderGeometryE2eTest`.
6. Cập nhật trạng thái trong `DEVELOPMENT_PLAN.md`; phát hiện kỹ thuật mới (quy tắc Office đo được, bẫy thư viện) ghi vào `ENGINEERING_NOTES.md`.
7. Commit thẳng lên `main` — repo chỉ dùng một nhánh, không tạo nhánh feature. Không push, không sửa workflow-module khi người dùng chưa đồng ý.

## Quy tắc scope

- Mỗi thay đổi làm pipeline OOXML → PDF chính xác hơn, an toàn hơn, hoặc đo được tốt hơn.
- Không tắt test hay giảm assertion để qua bước.
- Unsupported feature phải sinh `RenderWarning`; không bỏ nội dung im lặng.
- File thật của người dùng không vào git; chỉ bản ẩn danh.
- Không Office/LibreOffice/process ngoài trong code sản phẩm; Office chỉ dùng để xuất PDF tham chiếu khi phát triển.

## Báo cáo khi hoàn thành

- mục đã làm (mã trong development plan) và hành vi thay đổi;
- file chính đã sửa;
- lệnh test đã chạy và kết quả (số test);
- số đo fidelity nếu thay đổi layout;
- giới hạn còn lại ảnh hưởng tới mục kế tiếp.
