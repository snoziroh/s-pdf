# Tài liệu phát triển Fisca PDF Maker

Tài liệu điều khiển development hiện tại chỉ gồm:

1. [`DEVELOPMENT_PLAN.md`](DEVELOPMENT_PLAN.md): mục tiêu, CODE-01 đến CODE-06 và Definition of Done.
2. [`AGENT_PROTOCOL.md`](AGENT_PROTOCOL.md): vòng lặp triển khai code ngắn gọn.

Mục tiêu hiện tại là DOCX → XLSX → PPTX qua public Java API và trả về PDF. Mọi task thuần tài liệu đã bị loại khỏi development plan.

Dự án chỉ còn engine: `fisca-pdf-maker-api` (hợp đồng public), `fisca-pdf-maker-core` (engine OOXML → PDF) và `fisca-pdf-maker-consumer-test` (test dùng thư viện như ứng dụng bên ngoài).
