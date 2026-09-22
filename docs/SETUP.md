# Cài đặt trên máy mới

## Bắt buộc

| Công cụ | Phiên bản | Ghi chú |
|---|---|---|
| JDK | 21 | `java -version` phải là 21+ |
| Git | bất kỳ | |
| Maven | 3.9+ hoặc dùng wrapper `mvnw` / `mvnw.cmd` có sẵn (tự tải Maven 3.9.16) | |

Không cần Office, LibreOffice, Python hay font cài thêm để build và chạy test: font Noto Sans, Liberation và Carlito nằm trong repo, test core tắt font máy và mạng.

```powershell
git clone https://gitlab.com/snoziroh/pdf-maker.git
Set-Location pdf-maker
.\mvnw.cmd test          # Windows
```

```bash
./mvnw test              # Linux/macOS
```

Kết quả mong đợi (17/09/2026): 186 test, 0 lỗi, 1 skipped (`OfficeReferenceReportTest` chỉ chạy khi có `-Dfisca.pdfmaker.referenceDir`).

Kiểm tra tương thích với cây dependency runtime của workflow-module (POI, PDFBox và các thư viện commons chúng kéo theo, đúng phiên bản workflow resolve):

```powershell
.\mvnw.cmd test -Pworkflow-deps        # workflow đã commit (Spring Boot 3.5.16, POI 5.4.1, PDFBox 3.0.7)
.\mvnw.cmd test -Pworkflow-deps-next   # nâng cấp Spring Boot 4.1.1 chưa commit của workflow (POI 5.5.1, PDFBox 3.0.8)
```

`WorkflowDependencyVersionsTest` fail nếu classpath không đúng phiên bản profile ghim. Khi workflow đổi dependency, lấy lại danh sách bằng `mvnw dependency:list -DincludeScope=runtime` trên pom của workflow (chạy trên bản sao pom, không sửa workflow) và cập nhật các thuộc tính `workflow.*.version` trong `pom.xml`.

## Bố cục thư mục làm việc

Các tài liệu và lệnh giả định các repo nằm cạnh nhau (trên máy gốc là `D:\Workplace`):

```
<workspace>/
  pdf-maker/          repo này
  workflow-module/    ứng dụng dùng Gotenberg, đích tích hợp (repo riêng)
  pdf-maker-demo/     app Spring Boot thử thư viện qua REST (chưa là git repo trên máy gốc)
  TestFiles/          file thật của người dùng — KHÔNG nằm trong git, tự chép sang máy mới nếu cần đo
```

## Chỉ cần khi đo fidelity với Office

- Windows + Microsoft Word/Excel (Microsoft 365) để chạy `tools/export-office-reference.ps1` qua COM.
- PowerShell 5.1+.

Máy không có Office vẫn chạy được `PlaceholderGeometryE2eTest` vì `reference.pdf` của fixture đã commit.

## <a id="publish"></a>Publish lên GitLab Package Registry

1. Project ID của `snoziroh/pdf-maker` là `86560954`, đã ghi sẵn trong `pom.xml` (`gitlab.project.id`).
2. Thêm token vào `~/.m2/settings.xml` (mỗi máy tự làm, không commit):

```xml
<settings>
  <servers>
    <server>
      <id>gitlab-maven</id>
      <configuration>
        <httpHeaders>
          <property>
            <name>Deploy-Token</name>   <!-- hoặc Private-Token nếu dùng personal access token scope api -->
            <value>TOKEN_CỦA_BẠN</value>
          </property>
        </httpHeaders>
      </configuration>
    </server>
  </servers>
</settings>
```

3. Deploy (consumer-test tự bỏ qua deploy):

```powershell
.\mvnw.cmd deploy
```

Phiên bản đã publish: `0.1.0` (21/09/2026), `0.2.1` (22/09/2026; `0.2.0` chỉ cài local, không publish). Header trong `settings.xml` phải đúng tên `Deploy-Token` (hoặc `Private-Token`), không phải tên token đặt trên GitLab như `Deploy-Token-2` — sai tên thì upload trả 401. Không publish lại một phiên bản đã có (workflow phải ghim được bản bất biến): mỗi lần publish nâng `<version>` ở cả 4 `pom.xml` (parent + 3 module).

Bên dùng thư viện (workflow-module) khai báo repository cùng URL `https://gitlab.com/api/v4/projects/86560954/packages/maven` (id `gitlab-maven`, cần token có `read_package_registry`) và dependency `vn.fisca:fisca-pdf-maker-core`.

Khi chưa publish, cài vào Maven local:

```powershell
.\mvnw.cmd install -pl fisca-pdf-maker-core -am -DskipTests
```

## Cấu hình font khi chạy

| System property | Builder | Mặc định | Ý nghĩa |
|---|---|---|---|
| `fisca.pdfmaker.fonts.bundled` | `bundledFonts` | `true` | dùng Liberation/Carlito đóng gói |
| `fisca.pdfmaker.fonts.system` | `systemFonts` | `true` | dùng font cài trên máy |
| `fisca.pdfmaker.fonts.download` | `downloadFonts` | `true` | tải Google Fonts khi thiếu |
| `fisca.pdfmaker.fonts.cacheDir` | `fontCacheDirectory` | `~/.fisca-pdf-maker/fonts` | cache font tải về |
| `fisca.pdfmaker.fonts.dirs` | `fontDirectories` | trống | thư mục font thêm, tìm trước font máy |

Server production dùng `FiscaPdfMaker.builder().systemFonts(false).downloadFonts(false).bundledFonts(true).build()`: kết quả chỉ phụ thuộc font trong jar, không phụ thuộc máy hay mạng, và không cần cài font nào (kiểm kê D25, xem ENGINEERING_NOTES mục Font). Chỉ thêm `fontDirectories` cho font template cần mà không có bản cùng số đo, và giữ nguyên các file đó giữa các lần deploy.

## Giới hạn tài nguyên khi chạy (D21)

Số đo và lý do: ENGINEERING_NOTES mục "Tài nguyên render". Cấu hình workflow dùng:

| Giới hạn | Giá trị | Ở đâu |
|---|---|---|
| Render song song mỗi node | 4 | semaphore trong `FiscaPdfConverter` (workflow) |
| Heap dành cho render | 512 MB | `-Xmx` = nền ứng dụng + 512 MB |
| `RenderOptions.timeout` | 60 s | như `read-timeout` của Gotenberg |
| `RenderOptions.maxInputBytes` | 15 MB | giữ 4 DOCX nhiều ảnh trong heap render 512 MB (DECISION-014) |
| `RenderOptions.maxXmlBytes` | 2 MB | tổng XML giải nén; ~2× template thật lớn nhất (1,0 MB), kiểm trước khi parse (DECISION-013) |
| `RenderOptions.maxPages` | 300 | ~7× corpus (tối đa 41 trang); chặn sheet có ô lạc rất xa (DECISION-010, DECISION-013) |
| `RenderOptions.maxOutputBytes` | 100 MB | như `max-output-size` của Gotenberg |

`OutOfMemoryError` không bị thư viện bắt (chỉ bắt `RuntimeException`), nên không được nuốt nó ở workflow.

Khi tích hợp ở A5, hạ giới hạn upload template của workflow xuống cùng **15 MB**; nếu workflow nhận file lớn hơn rồi mới gọi renderer thì API upload và hợp đồng render sẽ không nhất quán.

## Tiếp tục làm với Claude Code trên máy mới

- `CLAUDE.md` ở gốc repo được đọc tự động; nó trỏ tới các tài liệu trong `docs/`.
- Memory cá nhân của Claude (`~/.claude/projects/...`) không đi theo repo. Mọi kiến thức cần thiết đã được chép vào `docs/ENGINEERING_NOTES.md`, `docs/DEVELOPMENT_PLAN.md` và `docs/FIDELITY_MEASUREMENT.md`.
