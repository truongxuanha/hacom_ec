# Thiết kế nền tảng backend (Backend Foundation)

| Mục | Nội dung |
|---|---|
| Ngày | 2026-12-19 |
| Trạng thái | Đã duyệt (chủ dự án, 2026-12-19) |
| Nguồn | [Overview.md](../../../Overview.md), [docs/technical-design.md](../../technical-design.md) bản 0.4, các quyết định đã chốt trong buổi trao đổi ngày 2026-12-19 |
| Thay thế | Khung `apps/backend` trên nhánh `feat/backend-skeleton` (commit `633afbe`), vốn được viết trước khi có spec. Sau khi tài liệu này và plan được duyệt, code trên nhánh sẽ được sửa cho khớp |

## 1. Mục đích và lý do

OKS Platform là nền tảng dùng lâu dài, ưu tiên **hiệu năng, khả năng mở rộng ngang và dễ bảo trì** ngay từ đầu, không dừng ở mức "chạy được" (định hướng của chủ dự án).

Tài liệu này mô tả **nền móng của backend** mà mọi module nghiệp vụ (catalog, quotation, content…) sẽ dựa lên. Sau khi nền móng xong, mỗi tính năng chỉ phải viết logic nghiệp vụ. Mọi vấn đề dùng chung đều được giải quyết một lần, theo một cách thống nhất:

- Cấu trúc module.
- Quy ước API.
- Mô hình lỗi.
- Bảo mật.
- Chống gửi trùng.
- Việc nền giữa `api` và `worker`.
- Cache.
- Quan sát hệ thống.
- Kiểm thử, CI.
- Sinh client TypeScript.

Nền móng làm kỹ ngay từ đầu vì sửa nó về sau rất đắt. Mỗi module sẽ sao chép cách làm của nền móng, nên chỗ yếu ở nền sẽ bị nhân lên theo số module.

## 2. Mục tiêu, ngoài phạm vi, điều cấm

### Mục tiêu

1. Cấu trúc bên trong module theo **Ports & Adapters (hexagonal)**, tách đường ghi và đường đọc. Cấu trúc được **kiểm tra tự động** trong build.
2. **Quy ước API** đầy đủ, áp dụng thống nhất cho mọi endpoint (mục 7).
3. **Identity** chạy thật: đăng nhập, đăng xuất, thông tin người dùng hiện tại, đổi mật khẩu, phân quyền theo vai trò, nhật ký thao tác (audit log). Đây cũng là module mẫu, thể hiện mọi quy ước của nền móng.
4. **Việc nền:** job được tạo **trong cùng transaction** với dữ liệu nghiệp vụ, và chỉ vai trò `worker` chạy job.
5. **Hạ tầng dùng chung:** chống gửi trùng (idempotency), giới hạn tần suất (rate limit), khóa lạc quan (optimistic locking) qua `ETag`/`If-Match`, cache hai tầng.
6. **Quan sát hệ thống:** trace và metrics qua OpenTelemetry, log JSON có `traceId`, health check readiness/liveness. Ở máy dev có sẵn Grafana để xem.
7. **Chất lượng code chặn ngay trong build:** format, kiểm tra null lúc biên dịch, test kiến trúc, độ phủ test, và đối chiếu OpenAPI với bản đã commit.
8. **CI trên GitHub Actions:** build, test, build image, quét lỗ hổng, sinh và kiểm tra `api-client`. Dependabot cập nhật dependency.
9. **Môi trường dev chạy bằng một lệnh:** PostgreSQL, Valkey, Grafana LGTM.
10. **Image production:** chạy bằng user không phải root, có AOT cache của JVM để khởi động nhanh (scale ra nhanh hơn).

### Ngoài phạm vi (thuộc các task sau)

- Schema và API nghiệp vụ: catalog, content, quotation, media, search, migration. Lát cắt trang sản phẩm là task kế tiếp.
- Quản lý tài khoản admin (CRUD người dùng, gán vai trò qua API). Việc này làm cùng admin ở bước 4 của lộ trình. Nền móng chỉ có tài khoản admin đầu tiên, tạo từ biến môi trường.
- Hạ tầng production: Nginx, Compose production, nơi lưu trữ log/metrics/trace ở production, backup. Thuộc task triển khai.
- Meilisearch, R2, Cloudflare, email: thêm vào cùng module dùng chúng.
- Storefront, admin SPA. Riêng gói `api-client` thì nằm trong phạm vi, vì nó là đầu ra của API.

### Điều cấm (làm thì coi như thất bại, dù vẫn chạy được)

- Logic nghiệp vụ nằm trong controller, trong adapter lưu trữ, hoặc dùng annotation của framework trong domain.
- Module đọc hoặc ghi thẳng bảng của module khác, hoặc có khóa ngoại sang schema của module khác.
- Việc nặng chạy trong request của khách hoặc trên tiến trình `api`.
- Lộ stack trace, câu SQL hay thông tin nội bộ trong response lỗi.
- Có secret trong Git, hoặc có giá trị mặc định cho secret ở profile `prod`.
- Có dòng code mà build không kiểm tra được: chưa format, hoặc không qua được kiểm tra kiến trúc.

## 3. Ràng buộc

- **Phiên bản:** Java 25, Spring Boot 4.2.1, Spring Framework 7.1.1, Spring Security 7.2.1, Spring Modulith 2.2.0. Đây là các bản mới nhất trên Maven Central ngày 2026-12-19.
- **Một codebase, hai vai trò** `api` và `worker`, chọn bằng profile (ADR-006).
- **PostgreSQL là nguồn dữ liệu duy nhất.** Valkey dùng cho session, rate limit và cache, mất dữ liệu trong đó không làm hỏng nghiệp vụ.
- **Máy dev:** hiện chỉ có JDK 17 và Node 22, không có Docker buildx. Plan phải có bước cài JDK 25 và Node 26 (bản LTS hiện tại), hoặc có cách chạy qua container.
- **Nhân lực:** một dev bảo trì. Mọi lựa chọn phải có tài liệu chính thức và cộng đồng đủ lớn.

## 4. Các phương án đã cân nhắc

### 4.1. Cấu trúc bên trong module (chủ dự án đã chọn B)

| | A. Phân tầng truyền thống | **B. Ports & Adapters + tách đọc/ghi** | C. Vertical slice |
|---|---|---|---|
| Cách làm | `controller → service → repository`, entity dùng xuyên suốt | `domain` thuần Java · `application` (use case, port) · `adapter/in` · `adapter/out`. Đường ghi đi qua domain, đường đọc truy vấn thẳng read model | Mỗi use case một thư mục, từ HTTP tới SQL |
| Được | Ít file | Domain test không cần DB. Đổi hạ tầng chỉ thay adapter. Đường đọc tối ưu riêng. Tách module thành service mà không viết lại | Thêm tính năng nhanh |
| Mất | Nghiệp vụ dính vào hạ tầng, khó tách về sau | Nhiều file và nhiều bước mapping hơn | Logic dễ trùng lặp, ranh giới domain mờ |

**Chọn B.** Thiết kế đã có sẵn những thứ B làm tốt: cổng tìm kiếm thay được (`SearchPort`), read model riêng cho storefront, nhiều dịch vụ ngoài (Cloudflare, R2, email), và yêu cầu tách được module thành service.

### 4.2. Công nghệ truy cập dữ liệu (chủ dự án đã chốt jOOQ ngày 2026-12-19)

| | JPA/Hibernate cho cả đọc và ghi | JPA ghi, `JdbcClient` đọc | **jOOQ cho cả đọc và ghi** |
|---|---|---|---|
| Kiểm tra SQL | Lúc chạy | Đọc: chỉ phát hiện lỗi khi chạy test tích hợp | **Lúc biên dịch**, sinh code từ schema thật |
| Hiệu năng | Dễ dính N+1, lazy loading, câu SQL bị ẩn | Đọc tốt, ghi vẫn mang rủi ro của Hibernate | SQL tường minh. `MULTISET` lấy dữ liệu lồng nhau trong một câu. Phân trang keyset có sẵn (`seek`) |
| Hợp với hexagonal | Entity JPA và domain dễ bị gộp làm một | Hai cách truy cập dữ liệu song song | Domain thuần, adapter map rõ ràng |
| Cái giá | — | Hai công nghệ | Build cần Docker để sinh code (test vốn đã cần Docker). Phải viết SQL |

**Chọn jOOQ cho toàn bộ truy cập dữ liệu, bỏ JPA.** Lý do:
- Hệ thống đọc nhiều và có nhiều truy vấn phức tạp: bộ lọc, JSONB, keyset, read model.
- Với hexagonal, domain đã tách khỏi model lưu trữ, nên ưu điểm chính của Hibernate (tự theo dõi thay đổi, cascade) gần như không còn giá trị.
- jOOQ bắt lỗi lệch schema ngay lúc biên dịch.
- Khóa lạc quan dùng cột `version`, tự viết trong adapter.

**Các phương án đã cân nhắc rồi bỏ:**

- **JPA để ghi, jOOQ để đọc.** Lợi: có cascade khi ghi aggregate nhiều tầng. Hại:
  - Phải duy trì hai công nghệ.
  - Phải thêm quy tắc: flush trước khi chạy jOOQ, và jOOQ không được sửa bảng do JPA quản lý.
  - Phải ánh xạ schema hai lần.
- **JPA cho toàn bộ.** Đường đọc và bộ lọc là chỗ quyết định hiệu năng và SEO, mà ở đó phần lớn sẽ là SQL native viết dạng chuỗi, không được kiểm.

**Bù cho những điểm yếu của jOOQ, làm ngay trong nền móng:**

- **Helper dùng chung trong `platform`:** đồng bộ danh sách con của một aggregate (thêm, sửa, xóa theo khóa). Helper này thay cho cascade và `orphanRemoval` của JPA, có test riêng.
- **Module `identity` làm mẫu đầy đủ:** repository ghi, truy vấn đọc, khóa lạc quan, mapping, test persistence.
- **README backend có mục "Quy ước jOOQ":**
  - Đặt adapter ở đâu.
  - Cách map record với domain.
  - Cách viết keyset và `MULTISET`.
  - Cách tăng `version`.
  - Những điều cấm.

**Ràng buộc license** (đã kiểm trên bảng hỗ trợ chính thức của jOOQ ngày 2026-12-19): bản mã nguồn mở (Apache 2.0) chỉ hỗ trợ **phiên bản PostgreSQL mới nhất**. Với jOOQ 3.21 và 3.22 thì yêu cầu tối thiểu là PostgreSQL 18, khớp với lựa chọn PG 18 ở mục 4.5. Hệ quả:

- Mỗi lần nâng jOOQ lên bản lớn hơn, phải kiểm lại yêu cầu tối thiểu này.
- Khi jOOQ chuyển sang yêu cầu PostgreSQL 19, có ba cách:
  - Nâng PostgreSQL. Đây là cách nên chọn, vì đúng với nguyên tắc dùng bản mới.
  - Giữ jOOQ ở bản cũ.
  - Mua bản thương mại.

**Lưu ý:** quyết định này **thay** dòng "ORM: Spring Data JPA / Hibernate" trong Overview.md.

### 4.3. Định danh (quyết định của mình, chủ dự án xem lại)

**Chọn UUIDv7 do domain tự sinh** (thư viện `uuid-creator` 6.1.1), lưu bằng kiểu `uuid` của PostgreSQL. Lựa chọn này **thay** mục 9.1 của technical-design, vốn dùng khóa nội bộ `bigint`.

Lý do:
- Trong hexagonal, aggregate phải có định danh ngay khi được tạo, không phải chờ DB sinh.
- UUIDv7 tăng dần theo thời gian nên index B-tree vẫn chèn tuần tự.
- Import lặp lại và tách service về sau không lo trùng khóa.
- Không đoán được, nên đưa thẳng ra URL công khai cũng an toàn.

Cái giá là 16 byte thay vì 8, không đáng kể ở quy mô này. Mã dễ đọc cho nhân viên (`RFQ-2026-000123`) vẫn sinh từ sequence riêng.

### 4.4. Chuyển việc từ `api` sang `worker` (đã kiểm chứng bằng mã nguồn thư viện)

Mình đã đọc mã nguồn `spring-modulith-events-jobrunr` 2.2.0, cụ thể class `ModulithJobRunrSqlStorageProviderAutoConfiguration`. Thư viện này bọc `DataSource` của JobRunr để **lệnh tạo job tham gia vào transaction đang chạy của Spring**. Trong JobRunr bản thường, tính năng này vốn chỉ có ở bản Pro.

| | Event Publication Registry, listener sau commit mới tạo job (thiết kế cũ, mục 6.2 bản 0.4) | **Tạo job trong cùng transaction** |
|---|---|---|
| Tính nguyên tử | Hai bước: event được lưu cùng transaction, listener tạo job sau commit, registry gửi lại nếu lỗi | Một bước: dữ liệu và job commit hoặc rollback cùng nhau |
| Thành phần | Bảng `event_publication`, listener bất đồng bộ chạy trên `api`, staleness monitor | Chỉ JobRunr |
| Theo dõi | Hai nơi | Một dashboard |

**Chọn tạo job trong cùng transaction.** Bỏ Event Publication Registry: bỏ `spring-modulith-starter-jdbc` và migration `event_publication`.

Event nghiệp vụ vẫn dùng `ApplicationEventPublisher`, nhưng listener chạy **đồng bộ, trong cùng transaction**. Việc của listener là cập nhật dữ liệu liên quan, hoặc tạo job nếu việc cần chạy nền.

### 4.5. Các lựa chọn khác (quyết định của mình)

| Chủ đề | Chọn | Không chọn, vì |
|---|---|---|
| PostgreSQL | **18** (`postgres:18-alpine`, đang là 18.7) | 19.0 mới phát hành. Flyway 12.11 trong Boot 4.2.1 chỉ kiểm thử tới 18 (đọc trong `PostgreSQLDatabase.ensureSupported`). Nâng lên 19 khi Boot hỗ trợ chính thức |
| Redis | **Valkey 9.2** (`valkey/valkey:9.2-alpine`), license BSD | Redis 8 dùng license AGPL/kép. Client Lettuce chạy được với cả hai |
| Schema DB | **Mỗi module một schema PostgreSQL** (`identity`, `platform`, `catalog`…), JobRunr ở schema `jobrunr` | Dùng chung `public` thì ranh giới module chỉ còn ở code |
| Job | JobRunr 9.1.1 (`jobrunr-spring-boot-4-starter`) | db-scheduler: không có dashboard, không có retry kèm backoff sẵn |
| Mapping | MapStruct 1.6.3 | Viết tay: nhiều code lặp |
| Mật khẩu | Argon2id (`Argon2PasswordEncoder` của Spring Security cộng BouncyCastle `bcprov-jdk18on` 1.87), bọc trong `DelegatingPasswordEncoder` | bcrypt: OWASP hiện xếp Argon2id ưu tiên hơn |
| Rate limit | Bucket4j 8.23.0, lưu trên Valkey (Lettuce) | Chỉ giới hạn ở Nginx: không biết user và username đang đăng nhập |
| Retry, giới hạn đồng thời | Có sẵn trong Spring Framework 7 (`@Retryable`, `@ConcurrencyLimit`). Circuit breaker dùng Resilience4j 2.4.0 (`resilience4j-spring-boot4`), thêm khi có dịch vụ ngoài đầu tiên | Resilience4j cho mọi thứ: thừa |
| Kiểm tra kiến trúc | Spring Modulith `verify()` cộng jMolecules (DDD + hexagonal) cộng ArchUnit 1.5.1 | Chỉ dùng Modulith: không kiểm được tầng bên trong module |
| Null safety | JSpecify 1.0 (`@NullMarked`) cộng NullAway 0.14.4 trên Error Prone 2.54.0 | Không kiểm: lỗi NPE chỉ lộ ra khi chạy |
| Format | Spotless 3.12.0 với palantir-java-format 2.103.0 | Không ép format: diff review bị nhiễu |
| Metrics, trace | OpenTelemetry (`spring-boot-starter-opentelemetry`): trace qua OTLP, metrics qua OTLP. `/actuator/prometheus` vẫn mở ở cổng nội bộ | Zipkin: không gom được cả trace và metrics |
| Log | JSON (ECS) ra stdout, có `trace.id` | Đẩy log qua OTLP: bộ chuyển log còn alpha (`opentelemetry-logback-appender-1.0` 2.34.0-alpha). Việc thu log thuộc task hạ tầng |
| Grafana cho dev | `grafana/otel-lgtm:0.44.0` (một container gồm collector, Prometheus, Tempo, Loki, Grafana) | Dựng từng thành phần riêng: thừa cho máy dev |

## 5. Cấu trúc module

### 5.1. Danh sách module

| Module | Vai trò trong nền móng |
|---|---|
| `shared` | Shared kernel (module mở): kiểu dữ liệu và interface thuần, **không chứa bean Spring**. Gồm `ErrorCode`, `DomainException`, `Page`/`CursorPage`, `Sort`, `Money`, `AuditRecorder` (port), `Clock`, vai trò runtime |
| `platform` | Hạ tầng kỹ thuật: xử lý lỗi web, idempotency, rate limit, `ETag`/`If-Match`, cấu hình jOOQ và helper đồng bộ danh sách con, JobRunr, cache, OpenTelemetry, cấu hình bảo mật nền. Không có nghiệp vụ |
| `identity` | Tài khoản admin, vai trò, quyền, đăng nhập, session, audit log. Là **module mẫu** cho cấu trúc hexagonal |
| `catalog`, `content`, `quotation`, `search`, `media`, `notification`, `delivery`, `migration` | Chỉ có `package-info.java` (tên và trách nhiệm). Code làm ở các task sau |

`ordering` (giỏ hàng) và `ai` chưa tạo.

### 5.2. Cấu trúc bên trong một module (lấy `identity` làm mẫu)

```text
vn.oks.identity
├── IdentityApi.java                 # API công khai của module cho module khác (interface + record)
├── package-info.java                # @ApplicationModule, @NullMarked
├── events/                          # Event công khai (@NamedInterface("events"))
├── domain/                          # Thuần Java: aggregate, value object, event, quy tắc nghiệp vụ
├── application/
│   ├── command/                     # Use case ghi: @Transactional, @PreAuthorize, audit, phát event
│   ├── query/                       # Use case đọc: transaction chỉ đọc, trả record
│   └── port/out/                    # Interface: repository, truy vấn đọc, dịch vụ ngoài
└── adapter/
    ├── in/web/                      # Controller, DTO request/response, mapper MapStruct
    ├── in/job/                      # Bộ xử lý job JobRunr (JobRequestHandler)
    ├── out/persistence/             # jOOQ: cài đặt repository, map record ↔ domain
    └── out/query/                   # jOOQ: truy vấn đọc trả thẳng record
```

**Quy tắc** (đều được build kiểm tra, mục 12.2):
- `domain` không import Spring, Jakarta, jOOQ hay Jackson.
- `application` không import `adapter`, và không dùng jOOQ hay kiểu dữ liệu web.
- Controller chỉ gọi `application`, không gọi thẳng adapter `out`.
- Module khác chỉ được dùng các type ở package gốc của module (API công khai) và package `events`.
- Aggregate tham chiếu aggregate khác **bằng ID**, không giữ object (rule DDD của jMolecules).
- Inject qua constructor. Không dùng field injection.
- Đánh dấu kiến trúc bằng annotation của jMolecules ở `package-info.java` của từng tầng: `@DomainLayer`, `@Application`, `@PrimaryAdapter`, `@SecondaryAdapter`, `@SecondaryPort`. Tên annotation chính xác sẽ kiểm lại khi viết plan.

### 5.3. Một request ghi đi qua các tầng

```text
HTTP POST /api/v1/admin/...
 → Filter: traceId, rate limit, session, CSRF, kiểm đăng nhập
 → adapter/in/web: kiểm DTO (Bean Validation), map sang command
 → application/command: @Transactional, @PreAuthorize("hasAuthority('identity:manage')")
     → domain: kiểm quy tắc, đổi trạng thái, ghi nhận event
     → port/out repository (jOOQ): ghi, tăng version (khóa lạc quan)
     → AuditRecorder: ghi audit log trong cùng transaction
     → phát event → listener đồng bộ: cập nhật read model / tạo job JobRunr (cùng transaction)
 → commit (dữ liệu, audit, job cùng thành công hoặc cùng hủy)
 → adapter/in/web: map ra DTO response, gắn ETag
```

Đường đọc: controller → `application/query` (transaction chỉ đọc) → `port/out` query (jOOQ trả record) → DTO. Đường đọc không đi qua domain.

## 6. Dữ liệu

- **Mỗi module một schema.** Flyway quản lý tất cả (`spring.flyway.schemas`). Không có khóa ngoại giữa các schema.
- **Migration** đặt ở `db/migration/<module>/`. Version theo thời gian, ví dụ `V2026_12_19_1030__identity_create_users.sql`, để nhiều module thêm migration song song không đụng số version. Đã chạy ở môi trường thật thì không sửa. Thay đổi phá tương thích làm theo expand → migrate → contract (technical-design mục 9.5).
- **jOOQ sinh code** từ schema thật: lúc `generate-sources`, `testcontainers-jooq-codegen-maven-plugin` 0.0.5 dựng PostgreSQL 18, chạy Flyway rồi sinh code. Code sinh ra nằm trong `target/`, không commit.
- **Cột chung** cho bảng của aggregate: `id uuid`, `version bigint` (khóa lạc quan), `created_at`/`updated_at timestamptz`, `created_by`/`updated_by uuid null`.
- **Thời gian:** mọi cột thời gian là `timestamptz`. Code dùng `Instant` lấy từ bean `Clock`, để test điều khiển được thời gian.
- **Timeout câu lệnh theo vai trò:** `api` 5 giây, `worker` 5 phút. Đặt bằng tham số `options` trên kết nối PostgreSQL. Nhờ đó một câu chậm không giữ kết nối của request.
- **Pool kết nối:** HikariCP mặc định 10 mỗi instance, cấu hình qua `DB_POOL_SIZE`.
- **Bảng của nền móng:**
  - `identity`: `users`, `roles`, `permissions`, `role_permissions`, `user_roles`, `audit_log`.
  - `platform`: `idempotency_keys`.
  - `jobrunr`: các bảng do JobRunr tự quản lý. Flyway chỉ tạo schema. Kiểm lại cách đặt `jobrunr.database.table-prefix` khi viết plan.

### 6.1. Chạy migration và quyền trên DB (mình chốt sau vòng rà soát)

- **Migration là một bước riêng, chạy trước khi deploy.** Dùng cùng image, profile `migrate`: tiến trình chạy Flyway, tạo bảng JobRunr rồi thoát. Không bật web server, không chạy job.
  - Lý do: khi rolling deploy, nhiều instance `api`/`worker` khởi động cùng lúc mà không instance nào phải tranh nhau migrate.
  - Migration chậm không bị timeout 5 giây của `api` cắt ngang.
  - Lỗi migration chặn deploy trước khi đụng tới instance đang chạy.
- **`api` và `worker` ở `prod` chỉ kiểm tra schema,** không migrate: Flyway `validate` qua một bean `FlywayMigrationStrategy`. Nếu schema cũ hơn code, ứng dụng dừng ngay khi khởi động.
- **Profile `local` và test** tự migrate khi khởi động, cho tiện.
- **Hai user DB:**
  - `oks_migrator`: sở hữu mọi schema, chạy được DDL. Chỉ profile `migrate` dùng (datasource chính và Flyway đều trỏ tới user này), không đặt statement timeout.
  - `oks_app`: chỉ có quyền đọc/ghi dữ liệu (DML) trên các schema. `api` và `worker` dùng user này. Quyền trên bảng tạo về sau cấp bằng `ALTER DEFAULT PRIVILEGES` trong migration đầu tiên của mỗi schema.
  - Vì `oks_app` không tạo được bảng, `api` và `worker` đặt `jobrunr.database.skip-create=true`. Bảng JobRunr do bước `migrate` tạo, bằng cách khởi tạo storage provider của JobRunr với `skip-create=false`. Plan phải kiểm cách này bằng mã nguồn JobRunr 9.1.1.
  - Lý do: nếu có lỗi SQL injection hoặc lỗi logic, tài khoản của ứng dụng không xóa hay sửa được cấu trúc bảng.
- **Máy dev và test** tạo cả hai user bằng script khởi tạo của container PostgreSQL, để lỗi thiếu quyền lộ ra ngay từ lúc dev chứ không phải lúc go-live.

## 7. Quy ước API

### 7.1. Đường dẫn và định dạng

| Nhóm | Prefix | Xác thực |
|---|---|---|
| Công khai | `/api/v1/...` | Không; không tạo session |
| Đăng nhập | `/api/v1/auth/...` | Session (một số endpoint mở) |
| Admin | `/api/v1/admin/...` | Session + CSRF + quyền |
| Quản trị hệ thống | Cổng 8081, `/actuator/...` | Chỉ mạng nội bộ |

- **Tên tài nguyên:** danh từ số nhiều, kebab-case (`/quote-requests`).
- **Trường JSON:** camelCase. Thời gian theo ISO-8601 có múi giờ (`2026-12-19T03:28:51Z`). Tiền là `{ "amount": "1250000", "currency": "VND" }`, `amount` là chuỗi số thập phân để không mất chính xác; có thể `null`.
- **Không bọc response.** Trả thẳng tài nguyên. Chỉ danh sách mới có khung phân trang.
- **Phương thức:**
  - `GET` để đọc.
  - `POST` để tạo, trả `201` kèm `Location`.
  - `PUT` để sửa toàn bộ, dùng cho form admin.
  - Chuyển trạng thái đi qua endpoint hành động `POST /{id}/<hành-động>`, ví dụ `/quote-requests/{id}/mark-quoted`.
  - Không dùng `PATCH`, vì cách hiểu `null` của nó dễ gây nhầm.
- **Phiên bản:** ghi trong URL (`/api/v1`). Trong v1 chỉ thêm, không phá. Thay đổi phá tương thích thì mở `/api/v2` song song, bản cũ trả header `Deprecation` và `Sunset`.

### 7.2. Phân trang, sắp xếp, lọc

- **Trang công khai** (cần URL ổn định cho SEO): `?page=1&size=24`, trang đánh số từ 1, `size` tối đa 100. Response:
  ```json
  { "items": [], "page": 1, "size": 24, "totalItems": 0, "totalPages": 0 }
  ```
- **Admin và nội bộ** dùng keyset: `?cursor=<chuỗi mờ>&size=50`. Response:
  ```json
  { "items": [], "nextCursor": "…", "hasMore": true }
  ```
  `cursor` là base64url của giá trị sắp xếp cộng `id`. Cursor sai định dạng trả `400`.
- **Sắp xếp:** `?sort=-updatedAt,name`. Mỗi endpoint có danh sách trường được phép; trường lạ trả `400`.
- **Lọc:** tham số tường minh theo từng endpoint; mảng thì lặp tham số (`?brand=a&brand=b`). Không có ngôn ngữ truy vấn tổng quát.

### 7.3. Lỗi (RFC 9457)

Mọi lỗi trả về `application/problem+json`, theo cấu trúc:

```json
{
  "type": "urn:oks:error:identity.invalid-credentials",
  "title": "Invalid credentials",
  "status": 401,
  "detail": "Username or password is incorrect.",
  "instance": "/api/v1/auth/login",
  "code": "identity.invalid-credentials",
  "traceId": "4bf92f3577b34da6a3ce929d0e0e4736",
  "errors": [ { "field": "username", "code": "NotBlank", "message": "must not be blank" } ]
}
```

- **Mã lỗi** `code` ổn định, dạng `<module>.<tên>`. Mỗi module có một enum cài đặt `ErrorCode` (gồm mã, HTTP status, title). Frontend dịch sang tiếng Việt theo `code`; `title` và `detail` viết bằng tiếng Anh cho dev đọc.
- **Domain** ném `DomainException(ErrorCode, chi tiết)`. Một `@RestControllerAdvice` trong `platform` map mọi exception sang response lỗi.
- **Lỗi không lường trước** trả `500` với nội dung chung chung kèm `traceId`. Chi tiết chỉ ghi vào log.
- **Mã HTTP dùng:**
  - `400`: sai định dạng hoặc không qua kiểm tra dữ liệu.
  - `401`, `403`, `404`.
  - `409`: vi phạm quy tắc nghiệp vụ hoặc sai trạng thái.
  - `412` / `428`: lỗi về `If-Match`.
  - `422`: idempotency key bị dùng lại cho nội dung khác.
  - `429`: vượt rate limit, kèm `Retry-After`.
  - `500`, `503`.

### 7.4. Khóa lạc quan và cache HTTP

- **Admin:**
  - `GET` một tài nguyên trả `ETag: "<version>"`.
  - `PUT` và các endpoint hành động **bắt buộc** gửi `If-Match`. Thiếu thì trả `428`; version lệch thì trả `412`.
  - Mọi response admin có `Cache-Control: no-store`.
- **Công khai:**
  - `GET` trả `ETag` mạnh, tính từ version hoặc `updated_at` của read model, **không băm nội dung response**.
  - Hỗ trợ `If-None-Match`, trả `304` nếu không đổi.
  - Mặc định `Cache-Control: public, max-age=60`; từng endpoint chỉnh được.
- **Response lỗi:** `no-store`.

### 7.5. Chống gửi trùng (idempotency)

- Endpoint gắn `@Idempotent` **bắt buộc** có header `Idempotency-Key` dạng UUID, theo bản nháp IETF "The Idempotency-Key HTTP Header Field". Thiếu header thì trả `400`.
- **Bảng** `platform.idempotency_keys` gồm: `key`, `scope` (endpoint cộng user hoặc IP), `request_hash` (SHA-256 của body), `response_status`, `response_body`, `created_at`, `expires_at`.
- **Lưu key trong cùng transaction với việc nghiệp vụ.** Khi hai request trùng đến cùng lúc, request sau bị chặn ở unique index cho tới khi request trước commit, rồi nhận lại response đã lưu. Nếu xử lý lỗi, transaction rollback và key được giải phóng.
- **Gửi lại** cùng key, cùng nội dung: trả lại đúng response cũ, kèm header `Idempotent-Replayed: true`. Cùng key mà nội dung khác: trả `422`.
- **Hết hạn** sau 24 giờ. Một job định kỳ chạy trên `worker` dọn các key hết hạn.

### 7.6. Rate limit

- Bucket4j với dữ liệu đếm lưu trên Valkey, áp dụng bằng filter theo nhóm route. Hạn mức cấu hình qua `oks.platform.rate-limit.*`; số mặc định dưới đây sẽ được tinh chỉnh khi có số liệu thật.

| Nhóm | Khóa | Mặc định |
|---|---|---|
| Đọc công khai | IP | 300 / phút |
| Gợi ý tìm kiếm | IP | 60 / phút |
| Gửi biểu mẫu công khai (RFQ…) | IP | 5 / 10 phút |
| Gửi request đăng nhập | IP | 20 / 15 phút (đếm mọi lần gửi, chặn trước khi kiểm mật khẩu) |
| Admin | user | 600 / phút |

- Response có header `RateLimit-Policy` và `RateLimit` theo bản nháp IETF. Khi bị chặn thì trả `429` kèm `Retry-After`.
- **IP khách:** chỉ tin `X-Forwarded-For` khi request đến từ proxy nội bộ đã khai báo (`server.forward-headers-strategy=framework` và danh sách proxy tin cậy). Nginx lấy IP thật từ `CF-Connecting-IP`; phần này thuộc task hạ tầng.
- **Khi Valkey lỗi:** nhóm đăng nhập **chặn hết** (an toàn trước). Các nhóm khác **cho qua** (giữ trang chạy), đồng thời ghi log và tăng metric.

**Chống dò mật khẩu (mình chốt sau vòng rà soát).** Ngoài giới hạn số lần gửi theo IP ở bảng trên, hệ thống đếm thêm **số lần đăng nhập sai**. Bộ đếm này nằm trong use case đăng nhập, không nằm trong filter:

- **Theo cặp (email, IP):** 5 lần sai / 30 phút (cửa sổ 30 phút theo quyết định của chủ dự án 22/12/2026; bản đầu là 15 phút).
- **Theo email, mọi IP cộng lại:** 10 lần sai / 30 phút (quyết định của chủ dự án 22/12/2026; bản đầu là 20 lần / 15 phút). Mức này cao hơn mức theo cặp, nên một IP không khóa được tài khoản; nhưng hai IP, mỗi nơi sai 5 lần, là đủ để khóa, và rủi ro đó được chấp nhận. Mức này vẫn chặn được việc dò mật khẩu từ nhiều IP.
- **Đăng nhập đúng** thì xóa bộ đếm của cặp (email, IP) đó.
- **Đã vượt ngưỡng:** mọi lần thử trả `429`, **kể cả mật khẩu đúng**, và hệ thống không kiểm mật khẩu nữa. Nếu mật khẩu đúng vẫn được đi qua, kẻ tấn công vẫn dò được bằng cách xem lần nào trả `200`.
- **Lưu trữ:** bộ đếm nằm trên Valkey. Valkey lỗi thì chặn đăng nhập.

### 7.7. OpenAPI và client

- springdoc 3.3.0 sinh spec. Test `OpenApiContractTest` khởi động ứng dụng, lấy `/v3/api-docs` rồi so với file `apps/packages/api-client/openapi.json` đã commit:
  - **Lệch** thì test fail, kèm lệnh cập nhật.
  - Chạy với `-Doks.openapi.update=true` thì test ghi đè file.
- Package `@oks/api-client`:
  - `openapi-typescript` 7.13.0 sinh kiểu dữ liệu.
  - `openapi-fetch` 0.17.0 làm client.
  - Có middleware tự gắn `X-XSRF-TOKEN` và `credentials: 'include'` cho request admin.
- Repo gốc dùng **pnpm workspace** (pnpm 12.30.1) và Node 26 LTS (ghi trong `.nvmrc`).

## 8. Bảo mật và identity

### 8.1. Các filter chain

1. **`/api/v1/auth/**` và `/api/v1/admin/**`:** dùng session lưu trên Valkey (Spring Session Data Redis), bảo vệ CSRF bằng `csrf.spa()` (cookie `XSRF-TOKEN`, header `X-XSRF-TOKEN`; Spring Security 7.2.1 có sẵn). Admin bắt buộc đã đăng nhập; quyền kiểm ở tầng application bằng `@PreAuthorize`.
2. **`/api/v1/**` còn lại:** không tạo và không dùng session. Vì không xác thực bằng cookie nên không cần CSRF. Chặn mọi đường dẫn không khai báo.
3. **Cổng quản trị 8081:** mở actuator. Cổng này không bao giờ đi qua Nginx.

- Không bật CORS: mọi thứ chạy cùng domain.
- Header bảo mật để mặc định của Spring Security. HSTS đặt ở Nginx.

### 8.2. Session admin

- Cookie `OKS_SESSION`, cờ `HttpOnly`, `Secure` (ở `prod`), `SameSite=Lax`.
- Đổi session id khi đăng nhập, để chống session fixation.
- Hết hạn khi không hoạt động: mặc định 2 giờ, chỉnh qua `oks.identity.session.idle-timeout`.
- Khi đổi vai trò hoặc khóa tài khoản: **hủy mọi session** của người dùng đó. Việc này cần repository session dạng có index (`RedisIndexedSessionRepository`, Boot property `spring.session.redis.repository-type=indexed`; tên property kiểm lại trong Boot 4) để tìm session theo id người dùng.

### 8.3. Endpoint của identity

| Endpoint | Mô tả |
|---|---|
| `GET /api/v1/auth/csrf` | Trả CSRF token. SPA gọi khi mở app và sau khi đăng nhập hoặc đăng xuất (token mặc định được hoãn tạo) |
| `POST /api/v1/auth/login` | Body `{ email, password }`. Thành công trả `200` kèm thông tin người dùng; sai trả `401` (`identity.invalid-credentials`), thông báo giống nhau dù sai email hay mật khẩu. Email không tồn tại vẫn băm một mật khẩu giả, để thời gian phản hồi không để lộ email nào có tài khoản |
| `POST /api/v1/auth/logout` | Hủy session, trả `204` |
| `GET /api/v1/auth/me` | Người dùng hiện tại: id, tên, email, vai trò, danh sách quyền, cờ `passwordChangeRequired` |
| `POST /api/v1/auth/password` | Đổi mật khẩu: kiểm mật khẩu cũ, kiểm chính sách, hủy các session khác |

### 8.4. Phân quyền

- **Định danh đăng nhập là email** (mình chốt sau vòng rà soát). Nhân viên đã quen dùng email, và không phải quản lý thêm một username nữa.
  - Email lưu dạng chữ thường, sau khi bỏ khoảng trắng hai đầu. Có unique index trên cột đã chuẩn hóa.
  - Bảng `users` có thêm `display_name`.
- **Quyền** là hằng số dạng `<module>:<hành-động>`, ví dụ `identity:manage`, `catalog:read`, `catalog:write`, `content:write`, `content:publish`, `quotation:manage`.
- **Vai trò** tạo sẵn bằng migration, theo Overview mục 4:
  - Administrator: mọi quyền.
  - Product Manager.
  - Content Editor.
  - Content Approver.
  - Sales.
  
  Danh sách quyền cụ thể của từng vai trò sẽ chốt khi mỗi module có quyền thật. Nền móng chỉ tạo `identity:manage` và các quyền khung.
- **Lúc đăng nhập,** quyền được nạp vào session.
- **Mật khẩu:**
  - Băm bằng Argon2id.
  - Tối thiểu 8 ký tự (quyết định của chủ dự án 22/12/2026; bản đầu là 12; NIST SP 800-63B-4 yêu cầu 15 khi mật khẩu là yếu tố duy nhất), không giới hạn loại ký tự (theo NIST SP 800-63B).
  - Không được trùng email, hoặc phần trước `@` của email.

### 8.5. Tài khoản admin đầu tiên

- Khi vai trò `api` khởi động, nếu **chưa có user nào** và có đủ hai biến `OKS_BOOTSTRAP_ADMIN_EMAIL`, `OKS_BOOTSTRAP_ADMIN_PASSWORD`: tạo một Administrator với `passwordChangeRequired = true`. Tên hiển thị lấy từ biến `OKS_BOOTSTRAP_ADMIN_NAME`, mặc định "Administrator".
- Nếu nhiều instance `api` cùng khởi động, chỉ một instance được tạo: dùng advisory lock của PostgreSQL trong transaction tạo user.
- Nếu đã có user thì bỏ qua và không ghi đè.
- Khi `passwordChangeRequired = true`, mọi API admin trả `403` (`identity.password-change-required`), trừ `me`, `password` và `logout`.

### 8.6. Audit log

- **Interface** `AuditRecorder` nằm ở `shared`; `identity` cài đặt. Bản ghi được ghi **trong cùng transaction** với thao tác.
- **Bảng** `identity.audit_log` gồm: `id`, `occurred_at`, `actor_id`, `actor_type` (`USER`/`SYSTEM`), `action`, `entity_type`, `entity_id`, `changes jsonb` (trước và sau), `ip`, `user_agent`, `trace_id`.
- **Ghi lại:** đăng nhập thành công, đăng nhập thất bại (chỉ ghi email đã nhập, **không** ghi mật khẩu; gồm cả lần bị chặn vì thử quá nhiều, `reason: throttled`, và lần có địa chỉ không phải email, `reason: malformed-email`, giá trị này cắt còn 64 ký tự và bỏ ký tự điều khiển; quyết định của chủ dự án 22/12/2026), đăng xuất, đổi mật khẩu, tạo admin đầu tiên, và mọi thao tác ghi của admin về sau.

## 9. Việc nền (`api` → `worker`)

- **Cài đặt:**
  - JobRunr 9.1.1 qua `jobrunr-spring-boot-4-starter`.
  - Thêm `spring-modulith-events-jobrunr` 2.2.0 **chỉ để có storage provider tham gia transaction**. Không bật `spring.modulith.events.externalization.mode=outbox`.
  - `spring-modulith-events-jobrunr` được biên dịch với JobRunr 9.0.4. Plan phải có test chứng minh nó chạy đúng với 9.1.1.
  - **Nếu test đó fail** (mình chốt sau vòng rà soát), xử lý lần lượt:
    1. Dùng bản JobRunr mà Modulith 2.2.0 đã kiểm thử (9.0.x).
    2. Nếu vẫn không ổn: tự viết lớp bọc `DataSource` trong `platform`. Lớp này có cùng cách làm với `CommitSuppressingDataSourceProxy`: bỏ qua `commit`/`setAutoCommit` khi đang có transaction Spring. Kèm đúng bộ test commit/rollback ở trên.
    
    **Không** quay về Event Publication Registry.
- **Cách tạo job:** code ở tầng application gọi port `BackgroundJobs` (đặt trong `shared`, cài đặt trong `platform` bằng `JobScheduler.enqueue(JobRequest)`). Có thể gọi trực tiếp trong use case, hoặc từ listener đồng bộ của event. Cả hai đều nằm trong transaction đang chạy.
- **Chỉ `worker` chạy job:** profile `worker` bật `jobrunr.background-job-server.enabled=true` và dashboard JobRunr ở cổng 8000 (basic auth lấy từ biến môi trường, chỉ mở trong mạng nội bộ). Profile `api` để cả hai tắt (mặc định của JobRunr).
- **Job:**
  - Mỗi job là một record `JobRequest` cộng một bean `JobRequestHandler`, đặt ở `adapter/in/job` của module sở hữu.
  - Mọi handler phải **idempotent**: job có thể chạy lại.
  - Retry mặc định 10 lần với backoff tăng dần (mặc định của JobRunr). Job nào cần khác thì chỉnh riêng.
- **Job định kỳ** dùng recurring job của JobRunr, không dùng `@Scheduled`, vì chỉ JobRunr bảo đảm job chạy đúng một nơi khi có nhiều worker. Job định kỳ đầu tiên là dọn `idempotency_keys` hết hạn.
- **Metrics** của JobRunr được bật (`jobrunr.jobs.metrics.enabled=true`).
- **Bằng chứng cần có:**
  - Commit thì job được chạy trên `worker`.
  - Rollback thì không có job nào.
  - Tiến trình chỉ có `api` thì không chạy job.

## 10. Cache

- **L1:** Caffeine (3.3.1) trong từng tiến trình.
- **L2:** Valkey (`RedisCacheManager`), giá trị lưu dạng JSON, key có tiền tố `oks:cache:<tên-cache>:`.
- **Cách đọc:** `TwoLevelCacheManager` (đặt trong `platform`) đọc L1, rồi L2, rồi mới gọi hàm nạp dữ liệu. TTL cấu hình riêng cho từng cache qua `oks.platform.cache.<tên>.*`.
- **Vô hiệu hóa:**
  - Sau khi commit, xóa ở L2 rồi phát tin trên kênh Valkey `oks:cache:invalidate`.
  - Mọi tiến trình nhận tin và xóa ở L1.
  - Nếu Valkey lỗi: L1 vẫn phục vụ đến khi hết TTL (ngắn), không lỗi request.
- **Không cache** dữ liệu riêng tư hoặc dữ liệu admin ở tầng dùng chung.
- Nền móng chỉ cung cấp hạ tầng cache cùng test hai tiến trình. Cache nghiệp vụ cụ thể làm cùng từng module.

## 11. Quan sát hệ thống

- **Trace:** `spring-boot-starter-opentelemetry` (Micrometer Tracing nối với OpenTelemetry), xuất qua OTLP tới `management.opentelemetry.tracing.export.otlp.endpoint`.
  - Lan truyền trace theo chuẩn W3C (`traceparent`).
  - Tỷ lệ lấy mẫu: 100% ở `local`; 10% ở `prod`, chỉnh qua `management.tracing.sampling.probability`.
- **Metrics:** Micrometer xuất qua OTLP (`management.otlp.metrics.export.url`), đồng thời vẫn mở `/actuator/prometheus` ở cổng 8081.
  - Metrics riêng của hệ thống: số request bị rate limit chặn, số lần trả lại response idempotency, số cache hit/miss theo tầng, số job theo trạng thái (từ JobRunr).
- **Log:** JSON chuẩn ECS ra stdout ở mọi profile trừ `local`. Mỗi dòng log có `trace.id` và `span.id`. Lỗi `500` được ghi một dòng `ERROR` kèm stack trace; stack trace chỉ nằm trong log.
- **Health check:**
  - Liveness: chỉ trạng thái của ứng dụng.
  - Readiness: PostgreSQL và Valkey.
  - Cả hai nằm ở cổng 8081.
- **Spring Modulith Insight:** tạo span theo module, để thấy được request đi qua module nào.
- **Máy dev:** container `grafana/otel-lgtm` nhận OTLP ở cổng 4317/4318, Grafana mở ở cổng 3000.

## 12. Chất lượng code và kiểm thử

### 12.1. Trong build (`./mvnw verify`)

| Kiểm tra | Công cụ | Fail khi |
|---|---|---|
| Format | Spotless + palantir-java-format | Có file chưa format |
| Null safety | Error Prone + NullAway, mọi package khai báo `@NullMarked` (JSpecify) | Có khả năng null không được xử lý |
| Môi trường build | maven-enforcer-plugin 3.7.0 | Java khác 25, hoặc Maven quá cũ |
| Kiến trúc | Modulith `verify()`, rule jMolecules (DDD, hexagonal), rule ArchUnit riêng (mục 5.2) | Vi phạm ranh giới module hoặc ranh giới tầng |
| Test | JUnit 5, AssertJ, Testcontainers (PostgreSQL 18, Valkey 9.2) | Có test fail |
| Độ phủ | JaCoCo 0.8.16 | Độ phủ dòng của `domain` và `application` dưới 80% |
| Hợp đồng API | `OpenApiContractTest` | Spec lệch so với file đã commit |

### 12.2. Các tầng test

| Tầng | Phạm vi | Công cụ |
|---|---|---|
| Unit | `domain`, `application` (mock port) | Không dùng Spring |
| Web slice | Controller, kiểm dữ liệu, map lỗi, bảo mật | `@WebMvcTest` |
| Persistence | Adapter jOOQ, migration | `@JooqTest` + PostgreSQL thật |
| Module | Một module cùng các event của nó | `@ApplicationModuleTest` + `Scenario` của Modulith |
| Tích hợp | Toàn ứng dụng, có PostgreSQL và Valkey | `@SpringBootTest`. Container dùng chung cho cả bộ test để chạy nhanh |
| Kiến trúc, hợp đồng API | Như bảng 12.1 | |

## 13. Môi trường dev

- **`docker-compose.yml` ở thư mục gốc:**
  - `postgres:18-alpine`, cổng `127.0.0.1:5434`.
  - `valkey/valkey:9.2-alpine`, cổng `127.0.0.1:6380`.
  - `grafana/otel-lgtm:0.44.0`: Grafana ở `127.0.0.1:3000`, OTLP ở `4317`/`4318`.
  
  Mọi cổng chỉ mở trên localhost và có health check.
- **Tự bật compose:** dùng tính năng Docker Compose của Spring Boot (`spring-boot-docker-compose`, chỉ dùng khi dev, trỏ tới compose ở thư mục gốc), để `./mvnw spring-boot:run` tự bật các dịch vụ.
- **Cấu hình:**
  - Profile `local` mặc định chạy cả `api` và `worker`, và tự migrate khi khởi động.
  - Danh sách profile:
    - Vai trò: `api`, `worker`, `migrate`.
    - Môi trường: `local`, `prod`.
    - Build: `aot-training`, chỉ dùng lúc build image.
  - Mỗi module có cấu hình `@ConfigurationProperties` dạng record, có kiểm tra dữ liệu, tiền tố `oks.<module>`. Dùng Spring Configuration Processor để IDE gợi ý.
  - Profile `prod` không có giá trị mặc định cho secret; thiếu biến bắt buộc thì ứng dụng dừng ngay khi khởi động.
- **Cài đặt máy:** `.editorconfig`, `.nvmrc` (26), và README hướng dẫn cài JDK 25 (SDKMAN) và Node 26. Nếu chưa cài, dùng lệnh chạy qua container.

## 14. CI và image

### 14.1. GitHub Actions

Phiên bản action đã kiểm tra ngày 2026-12-19:

| Action | Phiên bản |
|---|---|
| `actions/checkout` | v7 |
| `actions/setup-java` | v6 |
| `actions/setup-node` | v7 |
| `pnpm/action-setup` | v6 |
| `docker/setup-buildx-action` | v4 |
| `docker/build-push-action` | v7 |
| `docker/login-action` | v4 |
| `aquasecurity/trivy-action` | v0.36.0 |

- **`backend.yml`:** chạy khi có PR hoặc push lên `main` đụng tới `apps/backend/**`.
  1. Chạy `./mvnw -B verify` (gồm mọi kiểm tra ở 12.1) và upload báo cáo test, độ phủ.
  2. Build image bằng buildx, có cache, từ jar vừa qua `verify`.
  3. Trivy quét image: fail nếu có lỗ hổng HIGH/CRITICAL đã có bản vá.
  4. Trên `main`: đẩy image lên GHCR, gắn tag theo commit SHA.
- **`api-client.yml`:**
  1. `pnpm install`.
  2. Sinh client.
  3. Typecheck.
  4. Kiểm tra code sinh ra không lệch so với bản đã commit.
- **Dependabot:** quét Maven, npm, GitHub Actions và Docker mỗi tuần.

### 14.2. Image

- **Build jar một lần, image dùng lại đúng jar đó** (mình chốt sau vòng rà soát). Bước sinh code jOOQ và bước test đều cần Docker, mà trong Dockerfile thì không có Docker. Vì vậy:
  - CI chạy `./mvnw verify`, rồi Dockerfile chép jar đã qua test vào image. Ở máy dev cũng làm hai bước: `./mvnw package`, rồi `docker build`.
  - Được thêm: image chứa đúng jar đã chạy test, và không phải build hai lần.
  - Cái giá: Dockerfile không tự build từ mã nguồn được nữa.
  - Không chọn commit code jOOQ sinh ra: diff bị nhiễu, và dễ lệch với schema.
  - Không chọn sinh từ file DDL không qua PostgreSQL thật: jOOQ chỉ giả lập được một phần cú pháp PostgreSQL.
- Build nhiều tầng, jar tách lớp (`-Djarmode=tools extract --layers --launcher`).
- Chạy trên `eclipse-temurin:25-jre` bằng user không phải root.
- **AOT cache của JVM** (Java 25): image có một lần chạy luyện (training run) lúc build để tạo cache, giúp khởi động nhanh hơn khi cần scale ra.
  - Lần chạy này dừng ngay sau khi Spring khởi tạo xong context (`spring.context.exit=onRefresh`).
  - Nó dùng profile `aot-training`, profile này không mở kết nối nào ra ngoài lúc khởi động:
    - Tắt Flyway.
    - JobRunr `skip-create`.
    - Spring Session `configure-action=none`.
    - Pool kết nối chỉ mở khi có request đầu tiên.
  - Plan phải:
    - Kiểm lại cờ JVM và cách Boot 4 hỗ trợ.
    - Xác nhận không bean nào kết nối DB hay Valkey trong lúc khởi động.
    - **Đo thời gian khởi động trước và sau**.
  - Nếu có thành phần buộc phải kết nối lúc khởi động mà không tắt được, lần chạy luyện chuyển sang CI, chạy kèm PostgreSQL và Valkey.
- `JAVA_TOOL_OPTIONS`: heap tính theo giới hạn RAM của container, dừng ngay khi hết bộ nhớ.
- Dockerfile chạy được với cả builder thường và BuildKit.

## 15. Tiêu chí hoàn thành

1. `./mvnw verify` qua, cả ở máy dev lẫn trên CI: format, NullAway, mọi tầng test, test kiến trúc, độ phủ, hợp đồng OpenAPI.
2. Với `docker compose up` và ứng dụng đang chạy, kịch bản bằng `curl` sau chạy đúng:
   - Lấy CSRF → đăng nhập bằng admin đầu tiên → `me` báo `passwordChangeRequired` → đổi mật khẩu → `me` → đăng xuất.
   - Đăng nhập sai 5 lần với cùng email từ cùng IP thì lần thứ 6 trả `429`, kể cả khi mật khẩu đúng.
   - Bước `migrate` chạy xong thì thoát với mã 0. Nếu schema cũ hơn code, `api` chạy profile `prod` dừng ngay khi khởi động. Dùng user `oks_app` mà chạy DDL thì bị từ chối.
3. **Idempotency:** gửi trùng cùng key thì nhận lại response cũ; khác nội dung thì `422`; hai request đồng thời chỉ tạo một bản ghi. Kiểm bằng endpoint dùng riêng cho test.
4. **Job:** commit thì job chạy trên `worker`; rollback thì không có job; tiến trình chỉ có `api` thì không chạy job. Job dọn idempotency key được đăng ký và chạy.
5. **Khóa lạc quan:** thiếu `If-Match` thì `428`; version lệch thì `412`.
6. **Cache:** xóa cache ở một tiến trình thì tiến trình kia mất bản L1 trong vòng 1 giây.
7. **Quan sát:** một request đăng nhập hiện thành trace trên Grafana dev; log JSON (profile `prod`) có `trace.id` trùng với trace đó.
8. **CI:** cả hai workflow xanh trên PR; image qua Trivy; đã đo thời gian khởi động có AOT cache và ghi số đo vào PR.
9. **API client:** `@oks/api-client` sinh và typecheck được, có kiểu dữ liệu cho các endpoint identity.
10. **Cập nhật tài liệu:**
    - `technical-design.md`: mục 3 (phiên bản), 6.2, 6.3, 8 (việc nền), 9.1 (định danh), 12 (quan sát), 15 (CI), thêm ADR cho jOOQ, UUIDv7, schema theo module.
    - `Overview.md`: dòng ORM.

## 16. Để người làm quyết định

- Tên class, tên method, cách chia file trong từng package.
- Số cụ thể của hạn mức rate limit và TTL cache (mặc định ở trên là điểm khởi đầu).
- Nội dung dashboard Grafana cho dev.
- Cách viết kịch bản `curl` cho tiêu chí 2 (script trong `apps/backend/scripts/` hoặc test e2e).
- Tên annotation jMolecules và cách đặt `table-prefix` của JobRunr chính xác, sau khi kiểm bằng tài liệu hoặc mã nguồn.
