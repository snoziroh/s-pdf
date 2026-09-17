# Tài liệu phát triển Fisca PDF Maker

Tài liệu điều khiển development hiện tại chỉ gồm:

1. [`DEVELOPMENT_PLAN.md`](DEVELOPMENT_PLAN.md): mục tiêu, CODE-01 đến CODE-06 và Definition of Done.
2. [`AGENT_PROTOCOL.md`](AGENT_PROTOCOL.md): vòng lặp triển khai code ngắn gọn.

Mục tiêu hiện tại là DOCX → XLSX → PPTX qua public Java API và trả về PDF. Mọi task thuần tài liệu đã bị loại khỏi development plan.

Các file trong `contracts/`, `corpus/`, `compatibility-matrix.csv` và `STEP_TEMPLATE.md` chỉ để tham khảo hoặc dùng sau MVP; chúng không tạo dependency và không chặn các bước code.
