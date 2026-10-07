# Phase 5 — PDFBox thành tuỳ chọn ở production (07/10/2026)

Baseline `2a6c76b`, cây sạch. Verdict: **SUCCESS — PDFBox is now optional at production runtime.**
(Không nói "PDFBox removed khỏi repo": adapter tuỳ chọn và oracle test vẫn dùng PDFBox.)

## Baseline
`mvnw clean test` (default): font-engine 75, pdf-core 8, backend-api 5, writer 75, backend-pdfbox 13, api 13, core 309 (6 skipped), consumer 8, fisca-only 12 — BUILD SUCCESS.
Hai profile workflow chỉ chạy sau thay đổi (không có baseline riêng trên `2a6c76b`; Phase 4 đã ghi chúng xanh).

## TTC discovery awareness
- `vn.fisca.font.TrueTypeCollection` (header `ttcf` v1.0/2.0, không FontBox): kiểm tra tag, version, `numFonts` 1..256 (không cấp phát theo số đếm không tin cậy; đọc prefix ≤ 1036 byte), offset trong file/không nằm trong header/không trùng; lỗi → `FontFormatException`.
- Member đi qua cùng `SfntFont` parser (`parseAt(data, base)`); `TrueTypeCollectionScanner` dùng lại `TrueTypeInstalledFontScanner.identify` (name/OS-2/head, không đọc glyph, không đọc cả file). Member hỏng/CFF bị bỏ qua, member khác vẫn được index.
- Cover tiếng Việt: `TrueTypeCollection.supportsText` qua cmap hiện có.
- Mô hình: `InstalledFontFace.renderable()` (TTF = true, member TTC = false: discoverable, unsupported); core: `FontProgram.renderable()`.
- Họ chọn mặt: mặt renderable thắng mặt TTC cho cùng slot; `FontLibrary.usable` đòi mặt Regular phải renderable → họ có Regular trong TTC (Cambria) bị thay **cả họ** bằng font mặc định + `*_FONT_SUBSTITUTED`, không còn rơi im lặng sang Italic. Họ chỉ có trong TTC → thay + warning. Bold/Italic trong TTC với Regular TTF → `embed` fallback + warning (đường cũ).
- `PdfBoxCollectionFontScanner` và service của nó đã xoá; `InstalledFontDiscovery` chuyển sang test của adapter làm oracle. Parity với FontBox trên mọi `.ttc` trong `C:\Windows\Fonts` (`FontDiscoveryParityTest`) + TTC tổng hợp (`TrueTypeCollectionTest`). Test độc: bad magic, cụt, `numFonts` lớn, offset ngoài file/tràn/trong header/trùng, member hỏng.

## Mặc định và đồ thị dependency
- `PdfBackendFactory.DEFAULT_TYPE = FISCA`; `FiscaPdfMaker.builder().build()`/`createRenderer()` dùng FISCA. `backend(PdfBackendType.PDFBOX)` vẫn chạy khi có adapter; thiếu adapter → `PdfBackendUnavailableException` (không `NoClassDefFoundError`).
- Core: adapter, `pdfbox`, `fontbox` chuyển sang `scope=test`. Cây production của core, `consumer-test`, `fisca-only-test` **không** có `fisca-pdf-backend-pdfbox`, `pdfbox`, `pdfbox-io`, `fontbox` (`mvnw -pl <m> -am dependency:tree`). `fisca-only-test` không còn exclusion. Module mới `fisca-pdf-maker-pdfbox-consumer-test` (core + adapter) có đủ chúng.
- Guard: `maven-enforcer-plugin` `no-pdfbox-at-runtime` (cấm pdfbox/adapter ở compile/runtime) trong core, writer, consumer-test, fisca-only-test; guard import nguồn mở rộng sang `fisca-pdf-maker-api`.
- ServiceLoader: Fisca-only → `[FISCA]`; có adapter → `{FISCA, PDFBOX}`, không trùng.
- Child JVM `-verbose:class` (có adapter trên classpath, backend mặc định): không nạp `org.apache.pdfbox`, `org.apache.fontbox`, `PdfBoxBackend` (chỉ `PdfBoxBackendProvider`, nhẹ).
- `consumer-test` bỏ PDFBox: kiểm cấu trúc PDF (số trang, `/ToUnicode`, tên font).

## Test tải (fisca-only-test, mặc định smoke; soak: `-Dfisca.load.iterations=N`)
- 20 vòng × 5 file (DOCX/XLSX/PPTX) tuần tự: số trang, warning và output (bỏ `/ID`) trùng tham chiếu.
- 8 luồng, 160 job trộn định dạng trên một renderer: giống tham chiếu.
- Child JVM `-Xmx192m`, 100 vòng × 5 file: không OOM; heap sống sau GC cuối < đầu + 48 MB.
- Hiệu năng (40 chuyển đổi/backend, cùng máy): PDFBOX 3178 ms / 574 554 B; FISCA 1995 ms / 616 373 B (+7% kích thước). Chỉ để bắt hồi quy thảm hoạ.

## Kết quả Maven (sau thay đổi)
Default, `workflow-deps` (POI 5.4.1/PDFBox 3.0.7), `workflow-deps-next`: cả ba BUILD SUCCESS; core 315 test (6 skipped), font-engine 89, fisca-only 19, pdfbox-consumer 6. `LargeHostileInputE2eTest` 7/7 xanh cả ba lần (không OOM). Parity DOCX/XLSX/PPTX đóng băng giữ ngưỡng, oracle không đổi.

## Ảnh hưởng tương thích (release note)
Trước: core kéo `pdfbox`/`fontbox` transitively. Sau: không. Muốn `PDFBOX`: thêm tường minh `vn.fisca:fisca-pdf-backend-pdfbox`. Code consumer từng dùng `org.apache.pdfbox.*` nhờ transitive phải tự khai báo PDFBox (workflow-module đã khai báo `pdfbox` riêng; không sửa). Mặc định đổi từ PDFBOX sang FISCA: byte PDF thay đổi (nhúng font CID/subset của Fisca), bố cục không đổi.
Lưu ý: `~/.m2` còn bản `0.2.1` cũ; chưa `install`.

## Còn lại
Render TTC/CFF chưa hỗ trợ (substitution + warning); publish chưa làm.
