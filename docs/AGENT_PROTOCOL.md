# Quy trình triển khai code

Áp dụng cho CODE-01 đến CODE-06 trong [`DEVELOPMENT_PLAN.md`](DEVELOPMENT_PLAN.md).

## Vòng lặp bắt buộc

1. Chọn bước code chưa Done có số nhỏ nhất.
2. Chọn lát cắt nhỏ nhất làm fixture của bước đó đi qua public API.
3. Viết production code và automated test trong cùng lượt.
4. Chạy test module liên quan, sau đó chạy full reactor:

```powershell
Set-Location 'D:\Workplace\pdf-maker'
mvn.cmd test
```

5. Nếu lỗi, sửa trong cùng bước; không chuyển bước bằng cách tắt test hoặc giảm assertion.
6. Chỉ ghi Done khi E2E test của bước chứng minh output PDF hợp lệ và nội dung bắt buộc không bị mất.

## Quy tắc scope

- Agent được trực tiếp sửa source và chạy Maven trong workspace.
- Mỗi thay đổi phải làm pipeline OOXML → PDF chạy được hoặc chính xác hơn.
- Không tạo tài liệu, ADR, board, kế hoạch con hoặc handoff packet thay cho code.
- Không hoàn thiện abstraction/module chưa cần cho fixture hiện tại.
- Unsupported feature phải sinh `RenderWarning`; strict mode có thể fail rõ ràng.
- Regression của format đã Done phải tiếp tục xanh khi thêm format mới.

## Báo cáo khi hoàn thành task

Chỉ cần nêu:

- bước CODE-xx và hành vi đã thêm;
- file chính đã sửa;
- lệnh test đã chạy và kết quả;
- giới hạn còn lại có ảnh hưởng trực tiếp tới bước kế tiếp.
