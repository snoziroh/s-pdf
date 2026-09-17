# Tài liệu phát triển Fisca PDF Maker

Thư viện Java chuyển DOCX/XLSX/PPTX sang PDF trong JVM (Apache POI + PDFBox), đang được hoàn thiện để thay Gotenberg trong workflow-module.

| Tài liệu | Nội dung |
|---|---|
| [`SETUP.md`](SETUP.md) | cài đặt máy mới, build/test, publish, cấu hình font |
| [`DEVELOPMENT_PLAN.md`](DEVELOPMENT_PLAN.md) | mục tiêu, lộ trình 5 bước, trạng thái từng mục, số đo hiện tại, việc tiếp theo |
| [`AGENT_PROTOCOL.md`](AGENT_PROTOCOL.md) | vòng lặp làm việc và quy tắc scope |
| [`FIDELITY_MEASUREMENT.md`](FIDELITY_MEASUREMENT.md) | đo placeholder so với PDF Word/Excel, ẩn danh file thật, xuất reference |
| [`ENGINEERING_NOTES.md`](ENGINEERING_NOTES.md) | quy tắc bố cục Office đã đo, cách tra font, bẫy POI/PDFBox/Office |
| [`../fixtures/corpus/docx/TEMPLATES.md`](../fixtures/corpus/docx/TEMPLATES.md) | nguồn gốc các fixture template ẩn danh |
| [`../CLAUDE.md`](../CLAUDE.md) | tóm tắt ràng buộc cho agent |

Module: `fisca-pdf-maker-api` (hợp đồng public), `fisca-pdf-maker-core` (engine), `fisca-pdf-maker-consumer-test` (dùng thư viện như ứng dụng bên ngoài).
