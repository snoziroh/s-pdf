# Phase 4 — PDFBox runtime removal readiness audit (06/10/2026)

Câu hỏi: có thể chạy production không cần PDFBox/FontBox trên runtime classpath chưa? Baseline `1d669ec`, cây sạch.
Phase này **không** đổi layout/render, font engine, backend mặc định (vẫn `PDFBOX`), không xoá `PdfBoxBackend`, không đụng workflow-module.

## Verdict

**READY WITH BLOCKERS** — các blocker ở mục 25; không blocker nào là kỹ thuật "kiến trúc cần PDFBox". Bằng chứng: module
`fisca-pdf-maker-fisca-only-test` chạy DOCX/XLSX/PPTX → PDF qua `FISCA` trên classpath **không có** `pdfbox`, `pdfbox-io`, `fontbox`, `fisca-pdf-backend-pdfbox`.

## 1–2. Baseline

`HEAD = 1d669ec`, working tree sạch. `mvnw clean test` trên 3 profile:

| Profile | PDFBox | Tests (core) | Kết quả |
|---|---|---|---|
| default | 3.0.8 | 309 chạy, 6 skipped | 1 lỗi `LargeHostileInputE2eTest.imageHeavyDocumentsAreBoundedByTheProductionInputLimit` (OOM `-Xmx512m`, flaky đã biết) → BUILD FAILURE |
| `workflow-deps` | 3.0.7 | 309, 6 skipped | BUILD SUCCESS |
| `workflow-deps-next` | 3.0.8 | 309, 6 skipped | BUILD SUCCESS |

Các module khác: font-engine 70, pdf-core 8, backend-api 0, writer 75, backend-pdfbox 9, api 13, consumer 8 (consumer chỉ chạy khi core xanh).

## 3. Ma trận dependency (cây Maven hiệu lực, trước thay đổi)

| Module | PDFBox? | Scope | Vì sao | Chỉ test? | Có thể optional? |
|---|---|---|---|---|---|
| fisca-font-engine | fontbox | **test** | `FontBoxOracleTest` | có | đã |
| fisca-pdf-core | không | — | — | — | — |
| fisca-pdf-backend-api | không | — | — | — | — |
| fisca-pdf-writer | pdfbox | **test** | oracle đọc PDF | có | đã |
| fisca-pdf-backend-pdfbox | pdfbox → pdfbox-io, fontbox | **compile** | adapter | không | **chính nó là phần optional** |
| fisca-pdf-maker-api | không | — | — | — | — |
| fisca-pdf-maker-core | pdfbox, fontbox **khai báo trực tiếp** + adapter | compile | di sản: main không import | tests dùng làm oracle | có (đã xoá khai báo trực tiếp, xem 6) |
| fisca-pdf-maker-consumer-test | qua core | compile (transitive) | mặc định PDFBOX | test oracle riêng | theo core |

## 4. Đường kéo PDFBox vào runtime

Duy nhất: `core → fisca-pdf-backend-pdfbox → pdfbox → {pdfbox-io, fontbox}` (và khai báo trực tiếp `core → pdfbox`, `core → fontbox` — thừa).
`poi-ooxml`/`poi-ooxml-full` **không** kéo PDFBox. Consumer nhận PDFBox transitively chỉ qua adapter.

## 5. PDFBox chỉ ở test

font-engine (2 file test), pdf-writer (4), backend-pdfbox (1), consumer-test (1), core (67 file test). Dùng làm oracle (mở PDF, trích text, render bitmap, so metric): hợp lệ, giữ.

## 6. Core POM

Trước: `pdfbox`, `fontbox` khai báo trực tiếp compile; main code **không import** (đã kiểm `git grep`). Phân loại: *legacy*; đã **xoá** (không chuyển sang `test`: scope `test` ở khai báo trực tiếp
thắng scope compile transitive và sẽ ẩn PDFBox khỏi consumer, làm hỏng backend mặc định). Tests vẫn thấy PDFBox qua adapter. Adapter vẫn là dependency compile của core **chỉ vì** `PDFBOX` còn là mặc định.
Cây consumer sau thay đổi: cùng artifact, cùng scope compile (đã kiểm).

## 7–8. `PdfBackendFactory` và SPI

Trước: `switch` gọi `new PdfBoxBackend()` → core phụ thuộc compile vào adapter (blocker lớn nhất). Sau (đã làm, nhỏ):

- `fisca-pdf-backend-api`: `PdfBackendProvider{type(), create()}`, `PdfBackends.create(type)` (ServiceLoader), `PdfBackendUnavailableException`.
- Mỗi module tự đăng ký: `FiscaPdfBackendProvider` (fisca-pdf-writer), `PdfBoxBackendProvider` (adapter), qua `META-INF/services`.
- Tra theo **type tường minh**, không phụ thuộc thứ tự; 2 provider cùng type → `IllegalStateException` nêu tên cả hai; provider không load được bị bỏ qua; `LinkageError` khi tạo backend → `PdfBackendUnavailableException`.
- Thông báo: `PDFBox backend is not available on the runtime classpath; add fisca-pdf-backend-pdfbox and Apache PDFBox, or select FISCA`. Không lộ `NoClassDefFoundError`/`ServiceConfigurationError`.
- `PdfBackendType.PDFBOX/FISCA` giữ nguyên (enum luôn tồn tại). `PdfBackendFactory` ở core chỉ còn uỷ quyền, không import adapter.

## 9. Adapter optional — khả thi

Có: bỏ adapter khỏi classpath thì `FISCA` chạy đủ, `PDFBOX` báo unavailable rõ (test trong fisca-only). Chưa làm trong Phase 4: gỡ adapter khỏi POM core (vì mặc định còn là PDFBOX → consumer mặc định sẽ gãy).

## 10–11. `InstalledFontDiscovery` và đồ thị font

Nó dùng FontBox để: (a) đọc 'name' (ID 1, 2, 16; Windows en-US rồi Mac Roman), (b) OS/2 (weight, width, fsSelection, fsType), (c) head.macStyle, (d) kiểm `glyf`, (e) **mở `.ttc`** (`TrueTypeCollection`) và (f) `collectionSupports`: cmap của thành viên TTC phủ tiếng Việt.
Không đọc license text, không xử lý cmap cho TTF thường.

```
FiscaPdfMaker.Builder → FontLibrary → FontCatalog.addFile ──► InstalledFontScanners (font-engine, SPI)
                                  └─ coversVietnamese ──────►   ├─ TrueTypeInstalledFontScanner  (built-in, TTF, không PDFBox)
                                                                └─ PdfBoxCollectionFontScanner   (adapter, chỉ .ttc, tuỳ chọn)
```

Trước: `FontCatalog`/`FontLibrary` gọi thẳng `vn.fisca.pdf.backend.pdfbox.InstalledFontDiscovery` (adapter). Quét chỉ chạy khi `systemFonts(true)`/`fontDirectories` — không chạy lúc khởi tạo `FiscaPdfMaker` nên không có classload PDFBox ở startup khi tắt font hệ thống.

## 12. Discovery TTF không PDFBox — đã làm

`vn.fisca.font.discovery.TrueTypeInstalledFontScanner` (font-engine, chỉ JDK): đọc bảng directory + `name`/`OS/2`/`head` bằng `FileChannel`, **không đọc cả file, không parse outline**. Cùng quy tắc embed (fsType, CFF bỏ qua).
Test parity (`FontDiscoveryParityTest`): kết quả **bằng đúng** `InstalledFontDiscovery` trên font repo và toàn bộ `C:\Windows\Fonts\*.ttf|otf` của máy này. Ghi chú: Windows là bằng chứng, không phải đặc tả.

## 13–14. TTC — phân tích và phân loại

1. Font hệ thống Windows nằm trong TTC (máy này): `cambria.ttc` (Regular + Math), `msyh*.ttc` (Microsoft YaHei), `YuGoth*.ttc`, `msgothic.ttc`, `msjh*.ttc`, `simsun.ttc`, `mingliub.ttc`, `Nirmala.ttc`. Arial/Calibri/Times/Segoe UI là TTF. Linux/macOS: nhiều font CJK/Apple cũng là TTC.
2. Hiện nay: adapter index TTC (name + cmap qua FontBox), nhưng **render không hỗ trợ** → `embedCollectionMember` ném → thay bằng Noto Sans + warning `*_FONT_SUBSTITUTED`.
3. Bỏ adapter ⇒ TTC không còn được index (đã mô phỏng: `PdfBoxCollectionFontScanner` là scanner tuỳ chọn; vắng thì `.ttc` bị bỏ).
4. **Khác biệt hành vi đo được** (`FiscaOnlyRuntimeTest`):
   - Họ **chỉ có** trong TTC (Microsoft YaHei): vẫn render, warning thay thế vẫn có (đích thay thế có thể khác: theo gợi ý serif/mono thay vì thẳng Noto Sans). **Giữ được contract.**
   - Họ **chia đôi** TTC + TTF (Cambria: Regular trong `cambria.ttc`, Bold/Italic là TTF): khi không index TTC, mặt Regular rơi **im lặng** về Italic (`FontFamilyFaces.face`), **không warning**. Trước đây có warning + Noto Sans. Đây là regression im lặng.
5. Phân biệt: *TTC rendering* (không cần, giữ giới hạn) vs *TTC discovery awareness* (cần để họ chia đôi không rơi im lặng). Awareness không cần parser TTC đầy đủ: chỉ cần đọc header `ttcf` + name/OS-2 của từng thành viên bằng cùng logic scanner (ước lượng ~100 dòng, **không làm ở Phase 4** theo ràng buộc).
6. Chỉ "phát hiện `.ttc` rồi đánh dấu unsupported" **không đủ**: không biết họ nào bị che nên không dựng được warning.

**Kết luận: TTC rendering = non-blocker. TTC discovery awareness = soft blocker** cho việc xoá adapter / đổi mặc định (xem 25, 35).

## 15–16. API công khai

`fisca-pdf-maker-api`: không kiểu PDFBox/FontBox, không dependency. `fisca-pdf-maker-core` public: `FiscaPdfMaker.Builder.backend(PdfBackendType)` lộ `vn.fisca.pdf.backend.PdfBackendType` (enum của backend-api, không phải PDFBox) — chấp nhận được; `PdfBackendFactory` public nay không import adapter. **Zero kiểu PDFBox/FontBox công khai.** `PdfBoxBackend`/`InstalledFontDiscovery` là public class trong adapter (bản thân module optional).

## 17. workflow-module

Khai báo **trực tiếp** `org.apache.pdfbox:pdfbox` (`pom.xml:125`, `pdfbox.version`) và dùng PDFBox trong main: `PdfPreviewAnalyzer`, `DocumentUploadGuard`, `TemplateRuntimePreviewService`, `IncrementalPdfSignatureVerifier`, `SignedDocumentGuard`. Nó **không** dựa vào PDFBox transitive của Fisca. Phụ thuộc `fisca-pdf-maker-core:0.2.1` (khai báo sau pdfbox/poi). Còn bản vendor `vendor/pdf-maker`. Gỡ PDFBox khỏi Fisca không ảnh hưởng nó; nó tự giữ PDFBox cho việc đọc PDF. Không sửa gì.

## 18. Consumer transitive

Trước: consumer nhận `pdfbox`, `pdfbox-io`, `fontbox` (compile) qua core. Sau Phase 4: **y hệt** (adapter còn compile). Sau Phase 5 (xoá adapter khỏi core): consumer mặc định `FISCA` không nhận; consumer nào vô tình dùng PDFBox transitive sẽ hỏng compile → *breaking dependency-graph change*, cần ghi release notes (workflow-module không bị vì khai báo riêng).

## 19–21. Thử nghiệm Fisca-only

`fisca-pdf-maker-fisca-only-test` (module mới, `install/deploy` skip): phụ thuộc core với `exclusions` adapter/pdfbox/pdfbox-io/fontbox. Cây dependency: chỉ POI + commons + nội bộ Fisca.
`FiscaOnlyRuntimeTest` (12 test, đều xanh):
- `Class.forName` 5 lớp (PDDocument, RandomAccessReadBuffer, TTFParser, `PdfBoxBackend`, `InstalledFontDiscovery`) đều `ClassNotFoundException`;
- DOCX/XLSX/PPTX → PDF qua `FISCA`, đúng số trang 3/3/3, PDF hợp lệ (`%PDF-`, `%%EOF`, số `/Type /Page`); không dùng PDFBox để kiểm;
- `systemFonts(true)` (quét font hệ thống, gồm cả TTC của máy) chạy được không PDFBox;
- `PDFBOX` → `PdfBackendUnavailableException` với thông báo rõ; `createRenderer()` mặc định cũng ném (vì mặc định còn PDFBOX) — ghi lại để Phase 5 lật.

## 22–24. Oracle, profile, kích thước

- PDFBox/FontBox **giữ test scope** làm oracle; không là blocker "zero PDFBox runtime".
- Profile: `workflow-deps` (3.0.7) và `-next` (3.0.8) chỉ còn quan trọng cho adapter optional; đường Fisca-only không dính. Đã chạy cả ba.
- Kích thước JAR: `pdfbox` 2,07 MB + `fontbox` 1,65 MB + `pdfbox-io` 0,05 MB = **≈ 3,77 MB** + adapter 24 KB. Tiết kiệm khi optional ≈ 3,8 MB/consumer. POI vẫn là third-party runtime lớn nhất (không bàn ở đây).
- License: runtime third-party hiện tại POI + PDFBox + FontBox (+ commons, log4j-api, xmlbeans...); sau Phase 5: POI và các lib của nó; PDFBox/FontBox optional/test. **Không** nói "zero third-party runtime".

## 25. Danh sách blocker còn lại

`InstalledFontDiscovery` **không** còn là blocker kỹ thuật (đã tách). Blocker còn lại:

1. **TTC discovery awareness** (soft): họ chia đôi TTC/TTF rơi im lặng (Cambria). Cần scanner TTC nhẹ (không render) hoặc warning.
2. Core POM vẫn kéo adapter vì mặc định là `PDFBOX` → muốn gỡ phải đổi mặc định cùng lúc.
3. **Danh sách mặc định cần sửa khi đổi `PDFBOX → FISCA`**: `PdfBackendFactory.DEFAULT_TYPE`; `FiscaPdfMaker.Builder.backendType` (dùng hằng số); `DefaultDocumentRenderer(FontLibrary, Limits)` (gọi `createDefault()`); `PdfBackendFactoryTest.defaultsToPdfbox`; `FiscaOnlyRuntimeTest.theCurrentDefaultBackendIsUnavailableHere`; tests dựa mặc định trong core (`DocxBackendBridgeTest`, `XlsxBackendBridgeTest`, `PptxBackendBridgeTest`, `RenderImagesTest`, `DocxBackendParityTest`) và consumer-test (dùng `createRenderer()`).
4. Chưa có bằng chứng sản xuất lâu dài cho Fisca (ổn định tải đa luồng/OOM đã đo ở PDFBox; chưa lặp lại riêng cho Fisca path).
5. Nội dung không hỗ trợ hiện ở cả hai backend: TTC, CFF, shaping (không phải blocker so với PDFBox).

## 26. Định nghĩa "PDFBox removed" / "optional backend"

- **Removed**: đường production Fisca compile/package/chạy không cần artifact PDFBox/FontBox; consumer chọn `FISCA` không nhận pdfbox/fontbox transitively. Không đòi `rg PDFBox == 0` (test và adapter còn).
- **Optional**: thêm `fisca-pdf-backend-pdfbox` bật `PdfBackendType.PDFBOX`; bỏ đi thì `FISCA` vẫn đủ; core không compile-depend adapter.

## 27. Kế hoạch Phase 5

1. Quét TTC awareness: thêm đọc `ttcf` (tên + OS/2 thành viên) vào `TrueTypeInstalledFontScanner`-họ hàng, index và thay bằng warning như trước (không render).
2. Đổi `DEFAULT_TYPE` sang `FISCA` (danh sách ở mục 25.3), khi điều kiện mục 34 đạt.
3. Gỡ `fisca-pdf-backend-pdfbox` khỏi dependency compile của core; chuyển sang `test` scope cho test cần so sánh; declare tường minh `pdfbox`/`fontbox` test scope trong core.
4. Giữ `fisca-pdf-backend-pdfbox` là artifact riêng (hoặc `fisca-pdf-maker-pdfbox` bundle tương thích) — mô hình khuyến nghị: **core + Fisca only**, adapter tuỳ chọn (ít bề mặt hơn "bundle starter").
5. `consumer-test` mặc định thành Fisca-only; thêm consumer-test thứ hai có adapter.
6. Kiểm cây dependency, release notes (breaking dependency-graph change).

## 28–30. Kết quả Maven, flaky, khuyến nghị

Sau thay đổi (`clean test`, mỗi profile): font-engine 75, pdf-core 8, backend-api 5, writer 75, backend-pdfbox 13, api 13, core 309 (6 skipped), consumer 8, fisca-only 12.

| Profile | Kết quả |
|---|---|
| default | BUILD SUCCESS |
| `workflow-deps` | BUILD SUCCESS |
| `workflow-deps-next` | lần 1 và 2: OOM flaky; lần 3 và 4: BUILD SUCCESS |

Flaky `LargeHostileInputE2eTest.imageHeavyDocumentsAreBoundedByTheProductionInputLimit`: baseline 1/3 lần chạy đầy đủ lỗi, sau thay đổi 2/5; chạy riêng lớp 3/3 xanh. Mẫu quá nhỏ để kết luận tăng; core main không đổi hành vi
(chỉ ServiceLoader + scanner font, không chạy trong test vì `fonts.system=false`). Không tăng heap, không mở investigation mới. Cần theo dõi nếu tỷ lệ tiếp tục cao.

Khuyến nghị cuối: **READY WITH BLOCKERS → Phase 5** theo mục 27.

## 34–36. Quyết định

- **Đổi mặc định sang FISCA: YES WITH CONDITIONS.** Parity DOCX/XLSX/PPTX đã đo ở 3A–3C (số trang, text, warning khớp; ≤ 0,5% pixel); điều kiện: (1) TTC awareness (mục 25.1), (2) chạy tải/độc đa luồng riêng cho Fisca, (3) release notes.
- **TTC bắt buộc trước khi FISCA thành mặc định? Awareness: soft blocker; rendering: non-blocker.**
- **`InstalledFontDiscovery` là blocker kỹ thuật duy nhất? Không** — nó đã hết; còn mặc định + TTC awareness (mục 25).
