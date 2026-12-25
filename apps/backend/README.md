# OKS backend

Spring Boot 4.2 + Java 25, modular monolith (Spring Modulith). Một codebase, một image, chạy ba vai trò chọn bằng profile:

| Vai trò | Profile | Việc |
|---|---|---|
| api | `api` | Phục vụ REST cho storefront và admin; tạo job nhưng không chạy job |
| worker | `worker` | Chạy job nền: import, xử lý ảnh, đồng bộ search, purge cache; mở dashboard JobRunr (cổng 8000) |
| migrate | `migrate` | Chạy Flyway bằng user `oks_migrator` rồi thoát (không mở cổng). Chạy xong mới deploy `api` và `worker` |

Profile còn lại: môi trường `local` (máy dev) và `prod`; `aot-training` chỉ dùng lúc build image. Ở máy dev, khi không đặt `SPRING_PROFILES_ACTIVE`, ứng dụng chạy profile mặc định `local,api,worker` (cả hai vai trò trong một tiến trình).

Tài liệu liên quan:
- Thiết kế và các quyết định kiến trúc (ADR): [docs/technical-design.md](../../docs/technical-design.md).
- Vận hành (thứ tự deploy, biến môi trường theo vai trò, Valkey, proxy, mô hình đe dọa, CI, các quyết định của chủ dự án): [docs/runbook.md](../../docs/runbook.md).
- Spec: [nền móng backend](../../docs/superpowers/specs/2026-12-19-backend-foundation-design.md), [lát cắt trang sản phẩm](../../docs/superpowers/specs/2026-12-24-product-detail-slice-design.md), [lát cắt ảnh](../../docs/superpowers/specs/2026-12-24-media-slice-design.md), [lát cắt trang danh mục](../../docs/superpowers/specs/2026-12-25-category-page-slice-design.md).

## Lệnh build

Yêu cầu: JDK 25 và Docker (Testcontainers tạo PostgreSQL cho test, và bước sinh code jOOQ cũng cần Docker ở mọi lần build). Không cần cài Maven: dùng `./mvnw`.

Cài JDK 25 bằng SDKMAN:

```bash
sdk install java 25-tem
```

Mọi lệnh Maven chạy trong `apps/backend`. Tài liệu này viết `$MVN` cho lệnh Maven:

| Máy có | Đặt `$MVN` |
|---|---|
| JDK 25 | `export MVN=./mvnw` |
| Chỉ có Docker | `export MVN=./scripts/mvnw-docker.sh` |

`scripts/mvnw-docker.sh <đối số Maven…>` chạy `./mvnw` trong container `eclipse-temurin:25-jdk`:
- Chạy bằng user của máy host, nên file trong `target/` và `~/.m2` không thuộc root.
- Dùng chung `~/.m2` và Docker socket của máy, để Testcontainers tạo được container.
- Chỉ chạy trên Linux (script dùng `stat -c` của GNU để lấy nhóm của Docker socket).
- Container dùng mạng của máy host (`--network host`) nhưng **không nhận biến môi trường của shell**: biến đặt trước lệnh (`FOO=bar $MVN ...`) không tới được ứng dụng. Truyền giá trị bằng đối số Spring, ví dụ `-Dspring-boot.run.arguments="--spring.docker.compose.enabled=false --OKS_BOOTSTRAP_ADMIN_EMAIL=..."` (đối số `--TÊN=giá-trị` được dùng thay cho biến môi trường cùng tên trong `${TÊN}` của file cấu hình).

Các lệnh thường dùng:

```bash
$MVN verify           # biên dịch, test và chạy mọi cổng chất lượng
$MVN spotless:apply   # tự sửa định dạng code (palantir-java-format)
```

`verify` dừng khi vi phạm một trong các cổng sau:

| Cổng | Dừng khi |
|---|---|
| maven-enforcer | Không phải JDK 25, hoặc Maven thấp hơn 3.9.0 |
| Error Prone + NullAway | Có lỗi Error Prone, hoặc dùng giá trị `@Nullable` không kiểm tra trong package `@NullMarked` |
| Spotless | Code chưa đúng định dạng (chạy `spotless:apply` để sửa) |
| JaCoCo | Độ phủ dòng của các package `domain` và `application` dưới 80% |

Quy ước:
- Mọi `package-info.java` có `@NullMarked`. Package mới cần file `package-info.java` riêng, vì `@NullMarked` không áp dụng cho package con. `ArchitectureTests` (rule `PACKAGES_ARE_NULL_MARKED`) báo lỗi package có class mà thiếu `@NullMarked`, vì NullAway chạy chế độ `OnlyNullMarked` và sẽ bỏ qua package đó mà không báo gì. Chỉ `vn.oks.jooq` (code sinh ra) được miễn.
- `.mvn/jvm.config` chứa các cờ `--add-exports`/`--add-opens` của `jdk.compiler` mà Error Prone và Spotless cần trên JDK 25. Không xóa file này.

## Chạy ở máy dev

`docker-compose.yml` ở thư mục gốc repo chạy các dịch vụ dev, chỉ bind `127.0.0.1`:

| Dịch vụ | Cổng |
|---|---|
| PostgreSQL 18 | `5434` |
| Valkey 9.2 | `6380` |
| Kho ảnh (SeaweedFS, giao thức S3) | `8333` |
| `imgproxy` | `8082` |
| Grafana (`grafana/otel-lgtm`) | `3000` |
| OTLP gRPC / HTTP | `4317` / `4318` |

PostgreSQL có hai user, do `infra/postgres/init/01-roles.sql` tạo ở lần khởi động đầu tiên của volume trống:
- `oks_migrator`: sở hữu database và mọi schema; Flyway dùng user này.
- `oks_app`: chỉ có quyền DML; ứng dụng dùng user này.

Script đó chỉ dành cho máy dev và test. Ở production, người vận hành PostgreSQL tự tạo hai role và database (database phải do `oks_migrator` làm chủ, và mọi migration phải chạy bằng role đó): xem [runbook, Tạo role và database ở production](../../docs/runbook.md#tạo-role-và-database-ở-production).

Sửa script khởi tạo hoặc muốn làm lại database từ đầu: `docker compose down -v` (xóa volume), rồi `docker compose up -d --wait postgres valkey`.

```bash
# Máy có JDK 25: ứng dụng tự khởi động docker compose (profile local, chế độ start-only)
./mvnw spring-boot:run

# Máy chỉ có Docker: container Maven không có lệnh docker, nên bật dịch vụ trước và tắt tính năng tự khởi động
docker compose up -d --wait postgres valkey object-storage imgproxy
$MVN spring-boot:run -Dspring-boot.run.arguments=--spring.docker.compose.enabled=false

# Kiểm tra (cổng 8080, management 8081)
curl localhost:8081/actuator/health
open http://localhost:8080/swagger-ui.html
```

**Cổng 3000:** Grafana (`otel-lgtm`) và storefront dùng chung cổng này. Cách thứ nhất ở trên bật mọi dịch vụ, kể cả Grafana. Cần chạy storefront ở cổng 3000 thì dùng cách thứ hai (có JDK 25 cũng dùng được, với `$MVN` là `./mvnw`). Cần cả trace thì `docker compose up -d --wait` và [cho storefront cổng khác](../storefront/README.md#chạy).

**Ảnh sản phẩm** cần `object-storage` và `imgproxy`; không bật thì ứng dụng vẫn chạy và trang dùng địa chỉ nguồn. Bật hai dịch vụ này là `worker` tải ảnh thật từ Sapo, tối đa 2 ảnh cùng lúc. Container kho ảnh tự tạo hai bucket `oks-originals` (riêng tư) và `oks-pictures` (công khai, `http://localhost:8333/oks-pictures`); dữ liệu nằm ở volume `oks-object-data`.

Profile `local` chạy Flyway ở chế độ `migrate`. Các profile khác mặc định `validate`: ứng dụng dừng ngay khi schema cũ hơn code.

Hai profile `api` và `worker` cùng đặt `statement_timeout` (5 giây và 5 phút). Khi chạy chung (`local,api,worker`), profile đứng sau là `worker` thắng, nên timeout là 5 phút.

Không muốn dùng docker compose: chạy `TestOksApplication` (trong `src/test`), ứng dụng tự tạo PostgreSQL và Valkey bằng Testcontainers và chạy profile `api,worker`.

`TestOksApplication` chạy với classpath của test, nên nó cũng đọc `src/test/resources/config/application.yml` và tắt export OpenTelemetry. Muốn xem trace và metric trên Grafana thì bật lại, đồng thời chỉ địa chỉ nhận trace (profile `api,worker` không đặt sẵn):

```text
--management.tracing.export.enabled=true
--management.otlp.metrics.export.enabled=true
--management.opentelemetry.tracing.export.otlp.endpoint=http://localhost:4318/v1/traces
```

### Admin đầu tiên và kịch bản smoke

Chưa có user nào thì cần tạo admin đầu tiên từ biến môi trường (chỉ đọc khi database chưa có user; chi tiết ở [runbook](../../docs/runbook.md#3-admin-đầu-tiên)):

```bash
# Máy có JDK 25: đặt biến môi trường như thường
OKS_BOOTSTRAP_ADMIN_EMAIL=admin@example.com OKS_BOOTSTRAP_ADMIN_PASSWORD='initial-password-123' ./mvnw spring-boot:run

# Máy chỉ có Docker: biến không vào được container, truyền bằng đối số
$MVN spring-boot:run '-Dspring-boot.run.arguments=--spring.docker.compose.enabled=false --OKS_BOOTSTRAP_ADMIN_EMAIL=admin@example.com --OKS_BOOTSTRAP_ADMIN_PASSWORD=initial-password-123'
```

`scripts/smoke-identity.sh <base-url> <email> <mật-khẩu-đầu> <mật-khẩu-mới>` kiểm luồng identity bằng `curl` (tiêu chí hoàn thành số 2 của spec). Nó chỉ cần `bash` và `curl`, in `OK`/`FAIL` cho từng bước và dừng ở bước `FAIL` đầu tiên với mã thoát `1`:

```bash
./scripts/smoke-identity.sh http://localhost:8080 admin@example.com 'initial-password-123' 'changed-password-456'
```

Các bước: lấy CSRF → đăng nhập (`passwordChangeRequired` là `true`) → `me` → đổi mật khẩu → `me` (`false`) → đăng xuất → `me` (`401`) → đăng nhập sai 5 lần (`401` mỗi lần) → đăng nhập đúng mật khẩu nhưng vẫn nhận `429` kèm `Retry-After`.

Kịch bản **đổi mật khẩu của admin và khóa tài khoản đó 30 phút**, nên mỗi lần chạy cần database mới (`docker compose down -v`, rồi `docker compose up -d --wait postgres valkey`) và Valkey không còn bộ đếm của lần trước. Muốn mở khóa sớm: [runbook, mục 4](../../docs/runbook.md#4-đăng-nhập-chính-sách-khóa-tài-khoản-mở-khóa). Chạy lại trên database đã dùng thì bước đăng nhập đầu tiên `FAIL` và script gợi ý tạo lại database.

### Xem trace và log

Container `grafana/otel-lgtm` nhận OTLP ở cổng `4317`/`4318`; bật bằng `docker compose up -d --wait otel-lgtm`; mở Grafana ở `http://localhost:3000` → Explore → nguồn Tempo, tìm `service.name = oks-backend` (ví dụ span `http post /api/v1/auth/login`). Ở `local` mọi request đều được lấy mẫu (`probability: 1.0`); ở `prod` là 10%.

Log ở `local` là chữ thường dễ đọc. Để xem log JSON chuẩn ECS như ở `prod`, thêm `--logging.structured.format.console=ecs` (hoặc biến `LOGGING_STRUCTURED_FORMAT_CONSOLE=ecs`): mỗi dòng log trong một request có `trace.id` và `span.id`, và `trace.id` đó chính là mã trace trên Grafana. Đã kiểm: một dòng log của `POST /api/v1/auth/login` có `trace.id` trùng với trace của span đó trong Tempo.

Cổng 3000 của máy host có thể đã bị chương trình khác dùng; khi đó `docker compose up` báo lỗi cho `otel-lgtm`. Chạy riêng `postgres` và `valkey` (`docker compose up -d --wait postgres valkey`) thì ứng dụng vẫn chạy, chỉ không có nơi nhận trace (nó thử gửi và bỏ qua lỗi).

## Test

```bash
$MVN verify
```

- `ModularityTests`: build lỗi khi module phụ thuộc vào phần nội bộ của module khác hoặc có vòng phụ thuộc. Sơ đồ module được ghi ra `target/spring-modulith-docs`. Test cũng kiểm tra Modulith không coi class trong `src/test` là module.
- `ArchitectureTests`: build lỗi khi code vi phạm quy tắc kiến trúc (xem mục [Cấu trúc module](#cấu-trúc-module)).
- `ArchitectureRulesSelfTests`: chứng minh từng quy tắc thật sự **fail** khi gặp code vi phạm (fixture trong `src/test/java/vn/oks/archfixture/`), vì quy tắc không bao giờ fail thì vô dụng.
- `OksApplicationTests`: khởi động toàn bộ ứng dụng với PostgreSQL thật, kiểm tra Flyway và cấu hình bảo mật nền.
- `DatabaseRolesTests`, `StatementTimeoutTests`, `FlywayModeTests`: kiểm tra phân quyền hai user DB, timeout theo vai trò và hai chế độ Flyway.
- `JooqTransactionTests`, `JooqConfigurationTests`, `ChildRowsSynchronizerTests`: jOOQ dùng chung transaction của Spring, dialect PostgreSQL, và helper đồng bộ danh sách con.
- `OptimisticLockTests`, `AuditColumnsTests`, `UtcTests`, `AdvisoryLockTests`, `SavepointTests`, `SecretsTests`, `Sha256Tests`, `OutgoingHttpTests`, `TextsTests`: các [phần dùng chung](#phần-dùng-chung). `AdvisoryLockTests` viết thẳng số khóa bằng SQL, vì bản cũ và bản mới của ứng dụng phải chờ nhau trong lúc deploy.
- `ProblemDetailsTests`, `ProblemResponsesTests`, `MoneyJsonTests` và test trong `vn.oks.shared`: hình dạng response lỗi, JSON của tiền và phân trang, quy tắc của cursor và sort.
- `WebSecurityTests`, `SessionSecurityTests`, `SecurityProfileConfigurationTests`: bốn chain bảo mật, CSRF, session thật trên Valkey, cấu hình cookie và timeout. `SessionSecurityTests` chạy server thật vì MockMvc không phản ánh đúng session filter và cookie.
- `PublicPostPatternsTests`: ứng dụng không khởi động khi module đăng ký pattern `POST` công khai quá rộng hoặc trỏ vào phần riêng tư.
- `ContainerErrorTests`: lỗi không tới được Spring MVC (`sendError`, exception trong filter, firewall, connector của Tomcat), cũng chạy server thật.
- `IdempotencyTests`, `ConcurrentIdempotencyTests`: chống gửi trùng. Bản đồng thời chạy server thật và dùng `pg_stat_activity` để chứng minh request trùng đang chờ khóa của request đầu.
- `RateLimitTests`, `RateLimitValkeyDownTests`, `RateLimitValkeyOutageTests`, `ClientIpTests`, `RateLimitSwitchTests`, `TrustedCallerTests`: hạn mức theo nhóm, fail-open/fail-closed khi Valkey ngừng, địa chỉ khách (kể cả `X-Forwarded-For` giả từ nguồn không tin cậy), công tắc khẩn, key nội bộ của storefront.
- `TransactionalEnqueueTests`, `ApiRoleDoesNotProcessJobsTests`, `JobRunrProfileConfigurationTests`, `DashboardCredentialsCheckTests`, `IdempotencyCleanupJobHandlerTests`: job tạo trong cùng transaction (commit thì có job, rollback thì không), vai trò `api` không chạy job, job dọn khóa idempotency.
- `TwoLevelCacheTests`, `CrossProcessInvalidationTests`, `CacheOutageTests`, `CacheValkeyDownTests`: cache hai tầng, hủy L1 ở tiến trình khác trong vòng 1 giây, cache vẫn phục vụ khi Valkey ngừng.
- `MigrateRoleTests`, `FlywayModeTests`, `DatabaseRolesTests`: vai trò `migrate` thoát mã `0`, `api` ở `prod` dừng khi schema cũ hơn code, `oks_app` chạy DDL bị từ chối.
- `ObservabilityTests`, `OtelProfileConfigurationTests`, `TraceIdsTests`: `trace.id` trong log JSON, readiness và liveness, endpoint Prometheus ở cổng quản trị, cấu hình OTLP theo profile.
- Package `vn.oks.identity`: test của domain, use case (không cần Spring), adapter jOOQ với PostgreSQL thật, và luồng web (`AuthFlowTests`, `PasswordFlowTests`, `SessionCookieTests` chạy server thật). `ValkeyLoginAttemptGuardTests` chứng minh bộ đếm đăng nhập sai không bị vượt khi nhiều request đến cùng lúc; `BootstrapAdminRunnerTests` chứng minh hai instance khởi động cùng lúc chỉ tạo một admin.
- Package `vn.oks.catalog`: domain, repository và read model `product_page_view` trên PostgreSQL thật, API công khai (`ProductApiTests`, `CategoryApiTests`, `ProductListApiTests`), thứ tự và phân trang của danh sách (`JooqProductListsTests`), API admin (`AdminProductApiTests`), ghi cùng nhau hoặc không ghi gì và hai người sửa cùng lúc (`AdminProductTransactionTests`), làm sạch HTML (`JsoupHtmlSanitizerTests`). `ConcurrentPageRebuildTests` chứng minh sửa sản phẩm và đổi tên thương hiệu, hoặc chuyển danh mục, cùng lúc thì trang và danh sách vẫn có cả hai thay đổi. `CategoryProductsMigrationTests`: migration điền `category_products` đúng như projector. `JsoupDescriptionPicturesTests`, `PagePicturesTests`, `RebuildAllPagesTests`, `PictureProblemApiTests`: ảnh của kho riêng trên trang, dựng lại trang khi ảnh xong hoặc theo lệnh, báo cáo ảnh lỗi. `CatalogImportTests`: nhập lại không đổi gì, bản ghi hỏng không chặn bản khác, hai lần nhập cùng lúc.
- Package `vn.oks.media`: đọc kích thước từ đầu file, tải an toàn với server giả (`HttpPictureSourceTests`: host lạ, chuyển hướng, quá 20 MB, quá giờ), hàng đợi trên PostgreSQL thật (`JooqPictureQueueTests`), một lượt xử lý và việc báo ảnh xong (`ProcessPicturesTests`). `S3PictureStoreTests`, `ImgproxyRendererTests` và `MediaPipelineTests` chạy với SeaweedFS và `imgproxy` thật (`vn.oks.testsupport.MediaContainers`, chỉ khởi động khi có test cần).
- Package `vn.oks.migration`: đọc file nhập (`CatalogFileTests`), và chạy runner với cả file dữ liệu dev `tools/seed/catalog-dev.json` (`CatalogFileRunnerTests`).
- Package `vn.oks.delivery`: chia tag thành job và trang nào được gọi lại (`EnqueueRefreshTests`), đọc được job do bản trước lưu (`RefreshPagesJobTests`), job tạo trong transaction của thay đổi (`CatalogEventsTests`), và cả job chạy với hai storefront giả và một Cloudflare giả (`RefreshPagesJobHandlerTests`): thứ tự, lỗi từng bước, key và token không lọt vào lỗi hay log.
- `OpenApiContractTest`: tài liệu OpenAPI sinh ra khớp file đã commit (mục [Hợp đồng OpenAPI và api-client](#hợp-đồng-openapi-và-api-client)).
- `AotTrainingProfileTests`: lần chạy luyện AOT của image không cần database hay Valkey (mục [Image](#image)).
- `ValkeyDownAtStartupTests`, `SessionExpiryListenerStarterTests`: `api` và `worker` ở profile `prod` khởi động được khi địa chỉ Valkey không ai nghe (liveness `UP`, đọc công khai `200`, đăng nhập `503`), tự đăng ký nghe việc hết hạn session khi Valkey lên, và kiểm tra `notify-keyspace-events`.

Test dùng chung một PostgreSQL và một Valkey cho cả JVM (`vn.oks.testsupport.TestContainers`); `TestcontainersConfiguration` đặt mọi property cần thiết nên test không cần biến môi trường và không dùng dịch vụ của `docker compose`. `RateLimitSwitchTests` từng lỗi khi Valkey của `docker compose` (cổng `6380`) đang chạy, vì `application-local.yml` thay địa chỉ Valkey mà test đặt; test nay tự đặt `spring.data.redis.url` nên không còn phụ thuộc. Các test khác chưa được kiểm khi compose đang chạy: thấy test lỗi khó hiểu thì tắt Valkey của compose rồi chạy lại.

**Controller chỉ dùng cho test** (`src/test/java/vn/oks/fixtures/`, `@Profile("fixtures")`, `@Hidden` trong springdoc) có đường dẫn bắt đầu bằng `/api/v1/_fixtures/`, `/api/v1/admin/_fixtures/` hoặc `/api/v1/auth/_fixtures/`. Chúng không có trong tài liệu OpenAPI (`OpenApiContractTest` chạy không có profile `fixtures`).

## Phần dùng chung

Xem bảng này trước khi viết helper mới trong một module. Phần dùng chung là hàm và object nhỏ, không có `BaseRepository` hay `BaseService`. `domain` chỉ được dùng `shared`.

| Cần | Có sẵn | Dùng khi nào |
|---|---|---|
| Báo lỗi nghiệp vụ | `shared.error`: `DomainException`, `RetryableDomainException`, `ErrorCode` | Từ chối một yêu cầu; mỗi module có enum mã lỗi riêng |
| Chữ người dùng nhập | `shared.text.Texts`: `required`, `line`, `text`, `isStorable` | Constructor của object domain: bỏ khoảng trắng hai đầu, kiểm độ dài và ký tự cấm |
| Tiền | `shared.money.Money` | Mọi số tiền, trong domain và trong JSON |
| Phân trang, sắp xếp | `shared.paging` | Mọi danh sách; `Page` cho trang công khai, `CursorPage` cho admin |
| Việc nền | `shared.jobs`: `BackgroundJobs`, `BackgroundJobHandler` | Việc nặng, việc gọi ra ngoài, việc phải làm sau khi commit |
| Nhật ký thao tác | `shared.audit.AuditRecorder` | Mọi thao tác ghi của admin |
| Chỉ chạy ở một vai trò | `shared.runtime`: `@ApiRole`, `@WorkerRole` | Bean chỉ dành cho `api` hoặc `worker` |
| Mở `POST` công khai | `shared.web.PublicEndpointContributor` | Biểu mẫu công khai |
| `version`, `created_*`, `updated_*` | `platform.persistence.AuditColumns`: `ofInsert`, `ofUpdate` | Mọi `INSERT`, `UPDATE` vào bảng aggregate |
| Khóa lạc quan | `platform.persistence.OptimisticLock`: `requireUpdated`, `requireSameVersion` | Sau `UPDATE ... WHERE version = ?`; khi so version client gửi với version vừa đọc |
| Giờ cho cột `timestamptz` | `platform.persistence.Utc`: `now(clock)`, `at(instant)` | Ghi hoặc so sánh cột thời gian ngoài các cột của `AuditColumns` |
| Khóa theo việc, không theo dòng | `platform.persistence.AdvisoryLock` | Khóa dòng không đủ (dòng chưa tồn tại, nhiều bảng). Khóa mới thêm vào enum; mỗi thực thể một khóa thì `acquireFor(dsl, "<schema>.<bảng>:" + id)`. Không đổi số hay chuỗi đã dùng. Phải gọi trong transaction, nếu không thì `IllegalStateException` |
| Phần việc được phép hỏng | `platform.persistence.Savepoint` | Nhập theo lô: bản ghi hỏng không kéo theo cả transaction. Phải gọi trong transaction, nếu không thì `IllegalStateException` |
| Dấu vân tay của dữ liệu | `platform.security.Sha256`: `hex` | So sánh nội dung hoặc làm khóa mà không lưu dữ liệu gốc. Không dùng cho mật khẩu |
| Danh sách con của aggregate | `platform.persistence.ChildRowsSynchronizer` | Biến thể, ảnh, vai trò… (mục [Quy ước jOOQ](#quy-ước-jooq)) |
| Người đang thao tác | `platform.persistence.CurrentActor` | Cột hoặc bản ghi cần biết ai làm, ngoài `AuditColumns` |
| Key, token trong cấu hình | `platform.security.Secrets`: `isUsableKey`, `isUsableToken`, `matches`, `masked` | Kiểm khi khởi động, so với giá trị client gửi, và viết `toString` của lớp cấu hình |
| Gọi hệ thống khác qua HTTP | `platform.http.OutgoingHttp`: `client`, `status`, `reason` | Mọi request đi ra: có timeout, không theo redirect, lỗi không lộ dữ liệu |
| `ETag`, `If-Match` | `platform.web.http`: `ETags`, `IfMatch` | `GET` có version; `PUT` và endpoint hành động |
| Chống gửi trùng | `platform.idempotency.Idempotent` | `POST` tạo bản ghi |
| Rate limit, IP khách | `platform.ratelimit`: nhóm trong `application.yml`, `ClientIp` | Endpoint công khai mới; bộ đếm riêng theo địa chỉ |
| Cache | `platform.cache` qua `@Cacheable(sync = true)` | Dữ liệu công khai đọc nhiều (mục [Cache](#cache)) |

## Quy ước jOOQ

jOOQ là cách truy cập dữ liệu duy nhất; không dùng JPA hay ORM khác.

**Sinh code.** Plugin `testcontainers-jooq-codegen-maven-plugin` chạy ở pha `generate-sources`:
1. Bật một PostgreSQL 18 tạm bằng Docker.
2. Áp dụng mọi migration trong `src/main/resources/db/migration/` bằng Flyway.
3. Đọc schema `platform`, `identity`, `routing` và `catalog` rồi sinh code vào `target/generated-sources/jooq`, package `vn.oks.jooq.<schema>` (ví dụ `vn.oks.jooq.platform.Platform`).

Code sinh ra nằm trong `target/` nên **không commit**; mỗi lần build tự sinh lại từ migration. Thêm hoặc sửa bảng thì viết migration, rồi chạy lại `$MVN generate-sources` (IDE cần nạp lại Maven project để thấy lớp mới). Package `vn.oks.jooq` không có `@NullMarked`, nên NullAway và Error Prone bỏ qua code sinh ra.

**Transaction.** `DSLContext` do Spring Boot tạo, dùng chung transaction của Spring (`@Transactional`, `TransactionTemplate`), dialect `POSTGRES`, luôn ghi tên schema (`"platform"."bang"`). Không tự tạo `DSLContext` từ `Connection`.

**Cấu trúc adapter** (mỗi module, xem mục Cấu trúc module):
- Adapter ghi đặt ở `adapter/out/persistence`; truy vấn đọc đặt ở `adapter/out/query`.
- Map record sang domain bằng hàm `toDomain` tĩnh trong adapter. Domain không biết `Record`.
- `version`, `created_*`, `updated_*` điền bằng `AuditColumns` (`platform.persistence`), người thao tác lấy từ `CurrentActor`.
- Không trả `Record` hay lớp sinh ra khỏi adapter; trả đối tượng domain hoặc DTO của read model.

**Khóa lạc quan.** Mỗi aggregate có cột `version`. Ghi bằng một câu lệnh có điều kiện:

```java
int updated = dsl.update(PRODUCTS)
        .set(PRODUCTS.NAME, product.content().name())
        .set(AuditColumns.ofUpdate(PRODUCTS, product.version(), clock)) // version + 1, updated_at, updated_by
        .where(PRODUCTS.ID.eq(product.id().value()).and(PRODUCTS.VERSION.eq(product.version())))
        .execute();
OptimisticLock.requireUpdated(updated, "product"); // 412 platform.precondition-failed
```

Use case nhận version từ client (`If-Match`) còn phải gọi `OptimisticLock.requireSameVersion(...)` ngay sau khi đọc, vì câu `UPDATE` ở trên chỉ so với version vừa đọc trong transaction.

**Đọc dữ liệu.**
- Dữ liệu lồng nhau lấy bằng `multiset(...)` trong cùng một truy vấn, không gọi N lần.
- Phân trang bằng keyset: `orderBy(...).seek(...)`, không dùng `offset` cho danh sách lớn. Ngoại lệ là danh sách sản phẩm công khai (`JooqProductLists`), vì URL có số trang: `offset` chỉ đi qua khóa trong một index, rồi mới đọc thẻ của 24 sản phẩm. Thứ tự luôn kết thúc bằng `product_id`, nếu không thì sản phẩm trùng tên có thể lặp hoặc sót giữa hai trang. Sửa truy vấn này thì đo lại bằng `ProductListsMeasurement` (100.000 sản phẩm, mục tiêu p95 ≤ 50 ms, đo ngày 25/12/2026 chậm nhất 17,4 ms; không nằm trong `verify`): `$MVN test -Dtest=ProductListsMeasurement`.

**Read model của trang sản phẩm.** `catalog.product_page_view` do `ProductPageProjector` dựng, trong cùng transaction với thao tác ghi. Repository không tự gọi nó: use case ghi xong thì gọi `rebuild…`, rồi phát `ProductsChanged` với danh sách nhận về. `Change.categories` (id và slug hiện tại) chỉ có danh mục khi trang của danh mục hoặc khối sản phẩm liên quan phải đổi: sản phẩm xuất hiện, biến mất, đổi thẻ (`ProductCardView`), thương hiệu hoặc danh mục chính thì gồm mọi danh mục chứa nó trước và sau khi sửa, kể cả các cấp cha; chỉ thêm hoặc bớt danh mục phụ thì gồm danh mục đó và các cấp cha, còn `Change.slugs` rỗng vì trang sản phẩm không đổi. `Change.listed` nói về danh sách mọi sản phẩm (`/collections/all`, tag `products`): đúng khi sản phẩm xuất hiện, biến mất, đổi thẻ, hoặc nằm trong tập danh mục khác, vì trang đó còn hiện số sản phẩm của các danh mục cấp một. Sản phẩm không có danh mục cũng ở trên trang đó. Sửa mô tả thì chỉ trang đó được làm mới, vì tag `category:` làm mới mọi trang của danh mục. Thêm một thứ vào thẻ hoặc vào điều kiện, thứ tự của `findRelated` thì sửa cả `sameInLists` trong `JooqProductPageProjector`.

**Read model của danh sách theo danh mục.** `catalog.category_products` có một dòng cho mỗi cặp (danh mục, sản phẩm đang bán), với danh mục là nơi sản phẩm được gắn hoặc mọi cấp cha của nó. Cùng projector dựng nó trong cùng lần với trang, và chỉ ghi dòng khác đi; danh sách đổi mà trang không đổi thì `revision` giữ nguyên. Không ghi bảng này ở chỗ khác. Đổi cha của danh mục thì gọi `rebuildOfCategories` sau khi đã lưu cây mới: nó dựng lại mọi sản phẩm trong nhánh, kể cả sản phẩm chỉ gắn phụ. Instance bản cũ không biết bảng này, nên sau lần deploy đầu tiên có nó phải chạy `OKS_REBUILD_PAGES` ([runbook](../../docs/runbook.md#lần-deploy-đầu-tiên-có-trang-danh-mục)). Cả nhánh được dựng trong một transaction giữ khóa danh mục, nên thao tác ghi khác phải chờ: 2,2 giây với 640 sản phẩm, 8,4 giây với 10.000.

Khi dựng, projector khóa mọi sản phẩm của lần dựng theo thứ tự id, rồi mới hỏi `PictureLibrary` (module `media`) một lần cho ảnh của tất cả. Đổi thứ tự này hoặc hỏi theo từng nhóm 100 là có thể deadlock với lần dựng khác và với lần báo ảnh xong (`ConcurrentPageRebuildTests`). Bảng `catalog.product_pictures` giữ địa chỉ nguồn của mọi ảnh của mọi sản phẩm, kể cả bản nháp (không có trang, nhưng ảnh vẫn được tải về trước khi hủy Sapo): `PicturesReady` và báo cáo ảnh lỗi tìm sản phẩm qua bảng này. Projector ghi bảng, và chỉ ghi phần khác. Mọi hàm của projector lấy khóa danh mục và thương hiệu **trước khi đọc bảng nào**, nếu không sẽ deadlock với một migration đang giữ khóa đó. HTML mô tả trong `products` không đổi; `<picture>` chỉ có trong trang, và không được đưa lại qua `HtmlSanitizer`.

Đổi `ProductPageView` hoặc `ProductCardView` là đổi định dạng JSON đang lưu, nên phải dựng lại mọi trang: chạy một `worker` với `OKS_REBUILD_PAGES=true`. `worker` tạo một `RebuildPagesJob`, job đi qua mọi sản phẩm, kể cả bản nháp, mỗi 100 sản phẩm một transaction. Nhóm nào lỗi thì thử lại từng sản phẩm; sản phẩm vẫn lỗi được ghi id ở mức ERROR, các sản phẩm khác vẫn được dựng, và cuối cùng job báo lỗi. Trang không đổi thì giữ `revision` và không được làm mới, nên chạy lại là vô hại. Trong lúc chờ, bản mới vẫn phải đọc được JSON cũ.

**Ghi sản phẩm.** `UpdateProduct` là mẫu cho thứ tự trong một transaction: `TaxonomyRepository.lockAgainstChanges` trước mọi câu đọc (transaction đã đọc một bảng rồi mới chờ khóa này sẽ deadlock với migration đang giữ khóa và sửa bảng đó), kiểm dữ liệu, kiểm tham chiếu, `SlugRegistry.assign`, repository cùng dòng audit (`ProductStorage.store`), `rebuild`, phát event. Mọi use case của `catalog` khóa theo cùng một thứ tự để không deadlock: khóa phân loại (chung khi ghi sản phẩm, độc quyền khi ghi thương hiệu hoặc danh mục), rồi slug, rồi dòng sản phẩm theo thứ tự id. Trong một lần `assign`, slug cũ và slug mới được khóa theo thứ tự chữ cái, nên hai sản phẩm muốn đổi slug cho nhau đều nhận `routing.slug-taken`. Một lô nhập gán nhiều slug trong một transaction nên vẫn có thể deadlock với một lần sửa; khi đó bên thua thử lại (mục [Quy ước web](#quy-ước-web) và [Quy tắc nhập](#quy-tắc-nhập)). Tham chiếu kiểm sau khóa phân loại, nên thương hiệu hoặc danh mục vừa bị xóa cho 422 thay vì lỗi khóa ngoại. Slug đi trước sản phẩm để người đến sau nhận `routing.slug-taken` thay vì lỗi trùng khóa. Slug hoặc trạng thái hiển thị đổi thì `Change.slugs` phải có mọi slug của sản phẩm (`SlugRegistry.slugsOf`), vì slug cũ cũng đang được cache. Mô tả HTML luôn đi qua `HtmlSanitizer` trước khi lưu, vì storefront chèn thẳng vào trang. Nhập từ file (`ImportCatalog`) theo cùng thứ tự đó và dùng chung `ProductStorage` với `UpdateProduct`; lô có thương hiệu hoặc danh mục thì lấy khóa độc quyền (`lockForChanges`) ngay từ đầu.

**Danh sách con.** Aggregate sở hữu danh sách con (biến thể, ảnh…) thì ghi bằng `ChildRowsSynchronizer.sync(dsl, table, parentScope, keyFields, desired)` trong transaction của use case:
- Thêm dòng mới, sửa dòng đổi, xóa dòng không còn trong `desired`.
- Bảng con cần unique constraint đúng trên `keyFields`; `keyFields` nên gồm cột trỏ tới cha.
- `parentScope` bắt buộc (không được rỗng), để không xóa nhầm cả bảng.
- Chỉ ghi các cột **đã được set** trên record (jOOQ gọi là *touched*): dựng record `desired` bằng `record.set(...)`, đừng dùng record vừa đọc từ DB. Cột không set giữ nguyên giá trị đang lưu khi update và lấy giá trị mặc định khi insert, nên cột do DB quản lý (`created_at default now()`…) không bị ghi đè. Set `null` có chủ ý thì vẫn ghi `null`.
- Mọi cột khóa phải được set và khác `null`; hai record cùng khóa trong một lần gọi bị từ chối (`IllegalArgumentException`).
- Dòng không đổi thì không bị ghi lại (`DO UPDATE … WHERE ROW(đang lưu) IS DISTINCT FROM ROW(đề xuất)`): lưu mà không có thay đổi thì không tạo phiên bản dòng mới (không bloat, không đụng index) và không chạy trigger UPDATE. PostgreSQL vẫn khóa dòng khớp đến hết transaction, và trigger BEFORE INSERT vẫn chạy.
- Phép so sánh `IS DISTINCT FROM` cần toán tử `=` của kiểu cột: cột kiểu `json`, `xml` hoặc `point` làm câu lệnh báo lỗi. Dùng `jsonb` thay cho `json`.
- Muốn ghi cả cột chưa được set (ví dụ đặt về `null`), đánh dấu cột đó: `record.touched(field, true)` (hoặc `record.touched(true)` cho mọi cột của record, khi chắc chắn cả hàng là giá trị muốn lưu).
- Mọi giá trị đi qua bind variable. Các record có cùng tập cột đã set được gộp thành một câu lệnh prepared chạy dạng batch JDBC (thường chỉ một nhóm); câu xóa liệt kê khóa mong muốn trong một lệnh. Phù hợp với danh sách vài trăm dòng con (câu xóa có một tham số cho mỗi khóa, nên danh sách hàng chục nghìn dòng cần chia nhỏ).
- Khóa nên gồm cả cột cha. Nếu khóa chỉ là id riêng của dòng con và record mang id của dòng thuộc cha khác, dòng đó bị ghi đè; dùng id duy nhất toàn bảng (UUIDv7) để tránh.

**Cấm.**
- SQL dạng chuỗi (`DSL.sql`, `DSL.field("...")`) khi DSL của jOOQ làm được.
- Truy cập `vn.oks.jooq.<schema khác>`: mỗi module chỉ dùng code sinh ra của schema mình, và chỉ từ `adapter/out` (`ArchitectureTests` kiểm tra).
- Trả `Record` ra khỏi adapter.
- Khóa ngoại giữa các schema; module khác tham chiếu nhau bằng id, không bằng ràng buộc DB.

**Bảng chỉ dùng cho test** không đưa vào migration chính: tạo bằng `FixtureTables.execAsMigrator("create table ...")` (quyền `oks_migrator`; user `oks_app` tự có DML nhờ default privileges). Gọi trong `@BeforeEach`, không phải `@BeforeAll`: schema do Flyway tạo khi context Spring khởi động, nên `@BeforeAll` có thể chạy trước schema. Bảng này không nằm trong code sinh ra; viết một lớp `TableImpl` nhỏ trong test, như `ChildRowsSynchronizerTests`.

## Quy ước web

**Lỗi (RFC 9457).** Mọi lỗi từ controller và từ Spring MVC trả về `application/problem+json`, có `Cache-Control: no-store`, gồm `type` (`urn:oks:error:<code>`), `title`, `status`, `detail`, `instance`, `code`, `traceId` (bỏ qua khi không có) và `errors` (chỉ khi lỗi kiểm tra dữ liệu, mỗi phần tử gồm `field`, `code`, `message`).
- Code nghiệp vụ ném `DomainException(ErrorCode, detail)`. Mỗi module có enum riêng cài đặt `ErrorCode`, mã dạng `<module>.<tên-kebab>`. `detail` được gửi cho client, nên không chứa secret hay chi tiết nội bộ.
- Lỗi tự hết sau một lúc thì ném `RetryableDomainException(code, detail, retryAfter)`: response có thêm header `Retry-After`.
- Database dừng câu lệnh vì chờ transaction khác quá `statement_timeout`, hoặc vì deadlock (`PessimisticLockingFailureException`, `QueryTimeoutException`): `503 platform.service-unavailable` kèm `Retry-After: 1`. Không có gì được ghi, client gửi lại đúng request đó. Vẫn có một dòng `ERROR` trong log, vì câu lệnh lúc nào cũng quá chậm cũng rơi vào đây.
- Controller không tự bắt exception để dựng response lỗi. Lỗi không lường trước thành `platform.internal-error` với nội dung chung, chi tiết chỉ ghi vào log. `AccessDeniedException` và `AuthenticationException` được để cho security filter chain trả 401/403.
- Lỗi của Spring MVC không có mã riêng (405, 406, 415, tham số sai kiểu…) giữ nguyên HTTP status và mang mã `platform.malformed-request`. Tham số hoặc header sai kiểu thì `detail` chỉ nêu tên, không lặp lại giá trị client gửi (có thể là token hay dữ liệu cá nhân).
- `ResponseStatusException` với status 4xx: `reason` **được gửi cho client** trong `detail`, nên viết bằng tiếng Anh và không chứa secret hay chi tiết nội bộ. Status 5xx luôn trả nội dung chung.
- Filter và handler bảo mật (chạy ngoài Spring MVC) ghi lỗi bằng `ProblemResponses.write(...)`.
- Lỗi không tới được Spring MVC cũng là problem và `no-store`, không lộ nguyên nhân:
  - Filter gọi `sendError` hoặc ném exception: `ProblemErrorController` (`/error`) chỉ dựa vào status; message của `sendError` không được gửi đi.
  - Security firewall từ chối URL, method, header hoặc tham số đáng ngờ: `400`.
  - Tomcat từ chối ngay ở connector (`%2F`, `%00`, dòng request sai, header quá lớn): `ProblemErrorReportValve` thay trang HTML của Tomcat.
- Body lớn hơn 2 MB: `413 platform.content-too-large` (`RequestBodyLimitFilter`), trước khi body được đọc hết, kể cả khi client không báo trước kích thước. Giới hạn từng trường vẫn đặt ở DTO.
- `ProblemDetailsAdvice` bắt `Exception` và có độ ưu tiên thấp nhất: `@RestControllerAdvice` khác muốn xử lý exception riêng phải khai báo `@Order` cao hơn.
- `detail` và `message` luôn bằng tiếng Anh (`spring.web.locale=en`, bỏ qua `Accept-Language`); frontend dịch theo `code`.

**Phân trang và sắp xếp** (`vn.oks.shared.paging`):
- Danh sách sản phẩm công khai (`ProductListController`) chỉ nhận `?page=` (1–9999) và `?sort=newest|name-asc|name-desc`; cỡ trang cố định 24. Hai tham số đọc dạng chuỗi để `?page=`, `?page=01` là `400`: mỗi trang chỉ có một địa chỉ, vì mỗi địa chỉ là một bản cache. Trang vượt quá trang cuối là `404`.
- Trang công khai khác: `?page=1&size=24` → `PageRequest` (trang từ 1, `size` 1–100) → `Page` (`items`, `page`, `size`, `totalItems`, `totalPages`).
- Admin: `?cursor=…&size=50` → `CursorRequest` (`size` 1–100) → `CursorPage` (`items`, `nextCursor`, `hasMore`). `Cursor.encode/decode` gói giá trị sắp xếp và `id`. Cursor do client gửi lên, nên sau khi giải mã vẫn phải kiểm số phần tử và định dạng, sai thì ném `INVALID_CURSOR`. `?cursor=` rỗng cũng là cursor không hợp lệ (`400`): lấy trang đầu thì bỏ hẳn tham số.
- `?sort=-updatedAt,name` → `SortSpec.parse(raw, các trường được phép)`.

Controller nên nhận từng `@RequestParam` kèm giá trị mặc định rồi tự dựng record:

```java
@GetMapping
Page<ProductSummary> list(
        @RequestParam(defaultValue = "1") int page,
        @RequestParam(defaultValue = "24") int size) {
    return listProducts.execute(new PageRequest(page, size));
}
```

Với cursor: `@RequestParam(required = false) @Nullable String cursor` và `@RequestParam(defaultValue = "50") int size`. Không nên khai báo thẳng `PageRequest`/`CursorRequest` làm tham số: cách đó không có giá trị mặc định, thiếu `page` hoặc `size` sẽ trả `platform.validation-failed` (`typeMismatch`). Nếu vẫn bind thẳng thì giá trị ngoài khoảng vẫn trả `400 platform.invalid-paging`.

**Tiền** (`vn.oks.shared.money.Money`): JSON là `{"amount":"1250000","currency":"VND"}`; `amount` là chuỗi số thập phân (không dấu, không số mũ), client gửi dạng số sẽ bị từ chối.

**Khóa lạc quan và cache HTTP** (`vn.oks.platform.web.http`):
- `GET` một tài nguyên admin: `return ETags.versioned(body, version);` → `200` kèm `ETag: "<version>"`.
- `PUT` và endpoint hành động khai báo tham số `IfMatch ifMatch`. Thiếu header (hoặc `*`) → `428`; giá trị không phải ETag mạnh `"<số>"` (kể cả `W/"3"`) → `412`. Tham số này chỉ đọc header: use case phải so `ifMatch.version()` với version đang lưu (đặt ngay trong câu `UPDATE ... WHERE version = ?`, hoặc gọi `OptimisticLock.requireSameVersion(...)`), lệch thì trả `412`.
- `GET` công khai: lấy version trước, rồi `return ETags.conditional(request, ETags.of(version), () -> load());` (`request` là tham số kiểu `WebRequest`). `If-None-Match` khớp thì trả `304` và không chạy `load()`.
- `/api/v1/admin/**` và `/api/v1/auth/**` luôn là `Cache-Control: no-store`, không endpoint nào đổi được: `PrivateNoStoreFilter` đặt header trước khi request được xử lý và bỏ qua mọi giá trị đặt sau đó (kể cả `ResponseEntity...cacheControl(...)`, `StreamingResponseBody`, hay ghi thẳng `HttpServletResponse`).
- `GET`/`HEAD` công khai thành công (2xx, 304) mặc định là `public, max-age=60`. Response lỗi của đường dẫn công khai là `no-store`, kể cả lỗi trả về dạng giá trị (`ResponseEntity.status(404)`). Endpoint công khai muốn khác thì tự đặt, ví dụ `ResponseEntity.ok().cacheControl(...)`.
- Proxy nén response (Nginx `gzip`, Cloudflare) đổi ETag mạnh thành `W/"…"`, khiến `If-Match` bị từ chối. Không bật nén cho `/api/v1/admin/**`.

**Chống gửi trùng (idempotency)** (`vn.oks.platform.idempotency`). Endpoint `POST` mà gửi hai lần thì tạo hai bản ghi (RFQ, đơn hàng…) phải gắn `@Idempotent`:

```java
@Idempotent
@PostMapping("/api/v1/quote-requests")
ResponseEntity<QuoteRequestResponse> submit(@Valid @RequestBody SubmitQuoteRequest request) {
    UUID id = submitQuoteRequest.execute(request.toCommand());
    return ResponseEntity.created(URI.create("/api/v1/quote-requests/" + id)).body(new QuoteRequestResponse(id));
}
```

Phía client:
- Mỗi **ý định gửi** sinh một UUID mới, đặt trong header `Idempotency-Key`; gửi lại (bấm hai lần, mất mạng, timeout) thì dùng lại đúng UUID đó. Thiếu header hoặc không phải UUID dạng 36 ký tự: `400 platform.idempotency-key-missing`.
- Gửi lại cùng key, cùng nội dung: nhận lại đúng status, body, `Location`, `ETag` và `Content-Type` của lần đầu (chỉ những header có trong response lần đầu), kèm `Idempotent-Replayed: true`. Các header khác (cookie, header riêng của endpoint) không được lưu, nên không được phát lại. Header được lưu ở cột `platform.idempotency_keys.response_headers` (jsonb); dòng lưu trước khi có cột này không có header, và vẫn phát lại status, body, `Location` như trước.
- Cùng key mà nội dung khác (body, path variable hoặc tham số): `422 platform.idempotency-key-reused`.
- `409 platform.idempotency-request-in-progress` kèm `Retry-After`: request đầu **vẫn đang chạy**, không phải đã lỗi. Đợi rồi gửi lại **cùng key**. Sinh key mới ở đây có thể tạo bản ghi thứ hai.
- Body được so sánh sau khi đã đọc vào object, viết lại thành JSON với các khóa đã sắp xếp: khác khoảng trắng hay thứ tự khóa vẫn là cùng một request.

Phía server:
- Method phải là method của controller, không `private`/`final`, trả `ResponseEntity` có body JSON hoặc không có body. Nội dung nhận qua `@RequestBody` hoặc tham số; file upload không nằm trong phần so sánh.
- Key và việc nghiệp vụ nằm chung **một transaction**. Request trùng đến khi request đầu chưa xong thì chờ ở unique index rồi nhận response đã lưu.
- **Chỉ exception mới rollback và giải phóng key.** `ResponseEntity` controller trả về, kể cả 4xx, đều được lưu và phát lại. Muốn từ chối mà vẫn cho gửi lại thì ném `DomainException`.
- Controller không bắt exception của use case `@Transactional` rồi tự trả response: transaction đã bị đánh dấu rollback, kết quả là `500` và key được giải phóng.
- Việc nằm ngoài transaction (email, gọi dịch vụ ngoài, `REQUIRES_NEW`, luồng khác) không được rollback và sẽ chạy lại ở lần gửi sau. Đưa việc đó vào job tạo trong cùng transaction.
- Thời gian chờ của request trùng bị giới hạn bởi `statement_timeout` (role `api`: 5 giây): request đầu chạy lâu hơn thì request trùng nhận `409` ở trên, không chạy và không tạo bản ghi thứ hai.
- `scope` gồm method, mẫu đường dẫn và user (chưa đăng nhập thì IP). Khách đổi mạng giữa hai lần gửi được tính là người gửi khác.
- Key được giữ `oks.platform.idempotency.ttl` (mặc định `24h`, tối thiểu 1 phút); hết hạn thì coi như chưa dùng, kể cả khi dòng chưa được dọn. Dọn bằng `IdempotencyStore.deleteExpired(...)`, do job định kỳ `platform.idempotency-cleanup` trên `worker` gọi mỗi giờ.
- Metric `oks.idempotency.replayed` đếm số lần trả lại response cũ.

## Bảo mật

Mọi request đi qua đúng một trong bốn security filter chain, xét theo thứ tự. Không được liệt kê là bị từ chối.

| Chain | Đường dẫn | Quy tắc |
|---|---|---|
| 1 (module `identity`) | `/api/v1/auth/**`, `/api/v1/admin/**` | Session và CSRF. Chỉ `GET /api/v1/auth/csrf` và `POST /api/v1/auth/login` mở; còn lại phải đăng nhập. Chưa đăng nhập: `401 platform.unauthenticated`. Thiếu quyền hoặc sai CSRF: `403 platform.forbidden` |
| 2 | `/api/v1/**` còn lại | Công khai: không session, không CSRF. `GET`/`HEAD` mở; `POST` chỉ khi module đăng ký; còn lại `403` |
| 3 | Actuator (cổng management 8081) | Mở. Cổng này không bao giờ đi qua Nginx |
| 4 | Mọi đường dẫn khác | Mở `/v3/api-docs/**`, `/swagger-ui/**`, `/swagger-ui.html` (tắt ở `prod`) và `/error`; còn lại `403` |

**Mở `POST` công khai.** Module có biểu mẫu công khai cung cấp một bean `PublicEndpointContributor` (`vn.oks.shared.web`):

```java
@Component
class QuotationPublicEndpoints implements PublicEndpointContributor {
    @Override
    public List<String> publicPostPatterns() {
        return List.of("/api/v1/quote-requests");
    }
}
```

Segment ngay sau `/api/v1/` là tài nguyên của module và phải viết rõ: ứng dụng **không khởi động** nếu pattern nằm ngoài `/api/v1/`, quá rộng (`/api/v1/**`, `/api/v1/*/submit`, `/api/v1/{x}`) hoặc trỏ vào `/api/v1/admin`, `/api/v1/auth` (`PublicPostPatterns`).

Endpoint đó không có session và không có CSRF: không được hành động thay người đang đăng nhập, và phải tự chống lạm dụng (kiểm dữ liệu, rate limit, idempotency).

**Session admin** (Spring Session trên Valkey):
- Cookie `OKS_SESSION`: `HttpOnly`, `SameSite=Lax`, thêm `Secure` ở `prod`. Hết hạn sau `oks.identity.session.idle-timeout` (mặc định 2 giờ, tối thiểu 1 phút) không hoạt động.
- Repository dạng indexed (key `oks:session:*`), nên tìm được mọi session của một người dùng để hủy (`FindByIndexNameSessionRepository`).
- Chỉ đường dẫn admin và auth đọc session (`PrivatePathSessions`). Trình duyệt của admin gửi cookie cả tới đường dẫn công khai; những request đó không chạm Valkey và không gia hạn session.
- CSRF dùng `csrf.spa()`: cookie `XSRF-TOKEN` (JavaScript đọc được), client gửi lại trong header `X-XSRF-TOKEN` ở mọi request ghi, kể cả đăng nhập.
- Quyền kiểm bằng `@PreAuthorize` ở use case (method security đã bật).

**Valkey.** `timeout` 2 giây và `connect-timeout` 1 giây, để lỗi Valkey lộ ra nhanh. Readiness gồm `db` và `redis` (spec mục 11): khi Valkey ngừng, **mọi** instance báo chưa sẵn sàng cùng lúc, nên đừng dùng readiness để load balancer ngừng chuyển traffic (một sự cố chỉ làm hỏng đăng nhập sẽ thành mất cả trang công khai). **`api` và `worker` khởi động được khi Valkey ngừng** (xem `SessionExpiryListenerStarter`: listener hết hạn session đăng ký từ một thread riêng, thử lại mỗi 5 giây cho tới khi Valkey trả lời); ứng dụng **không** tự `CONFIG SET`, nên **server Valkey phải được đặt `notify-keyspace-events Egx`** (`docker-compose.yml` đã đặt; container Valkey dev tạo trước thay đổi này cần `docker compose up -d valkey` để tạo lại; container của test cũng được đặt như vậy). Thiếu thì session vẫn chạy đúng, chỉ chỉ mục session theo người dùng không được dọn, và có log `WARN` sau khi nối được Valkey. Hành vi khi Valkey ngừng, cấu hình Valkey và rủi ro của session dạng JDK serialization: [runbook, mục 5 và 7](../../docs/runbook.md#5-valkey).

**Cookie và proxy.** Cookie `OKS_SESSION` luôn `Secure` ở `prod`. Cookie `XSRF-TOKEN` chỉ có `Secure` khi request được coi là HTTPS, tức proxy phải gửi `X-Forwarded-Proto: https` **và** nằm trong `server.tomcat.remoteip.internal-proxies` (`server.forward-headers-strategy=native`, xem mục IP khách).

## Rate limit

Bucket4j với bucket lưu trên Valkey (key `oks:rl:<nhóm>:<ip|user>`, phần `ip` theo mục **IP khách** bên dưới), cấu hình ở `oks.platform.rate-limit.groups` trong `application.yml`. Request tính vào **nhóm đầu tiên** có pattern `"<METHOD|*> <path>"` khớp (pattern `GET` tính cả `HEAD`), và chỉ nhóm đó. Thứ tự nhóm trong file là thứ tự xét, và `RateLimitGroupMatchingTests` khóa danh sách nhóm đang có.

Đây là lớp thô, tính từng request. Đếm **lần đăng nhập sai** (5 lần theo cặp email + IP, 10 lần theo email, trong 30 phút) là cơ chế riêng của `identity`, xem mục Identity.

| Nhóm | Hạn mức | Khóa | Áp cho | Valkey lỗi |
|---|---|---|---|---|
| `login` | 20 / 15 phút | IP | `POST /api/v1/auth/login` | chặn (`503`) |
| `password-change` | 5 / 15 phút | user | `POST /api/v1/auth/password` | chặn (`503`) |
| `search-suggest` | 60 / phút | IP | `GET /api/v1/search/suggest` | cho qua |
| `public-submit` | 5 / 10 phút | IP | biểu mẫu công khai (module tự thêm) | cho qua |
| `admin` | 600 / phút | user | `/api/v1/admin/**` | cho qua |
| `public-read` | 300 / phút | IP | `GET /api/v1/**` còn lại | cho qua |

- Response được đếm có header `RateLimit-Policy` và `RateLimit`; hết hạn mức thì `429` (`platform.rate-limited`) kèm `Retry-After`.
- Bucket nạp lại đều trong chu kỳ: sau khi dùng hết 20 lượt của `login`, mỗi 45 giây có thêm 1 lượt.
- Đổi hạn mức: bucket đang có trên Valkey giữ hạn mức cũ cho tới khi hết hạn. Cần áp ngay thì xóa các key `oks:rl:<nhóm>:*`.
- Module thêm biểu mẫu công khai: ghi pattern vào giá trị mặc định của `patterns` ở nhóm `public-submit`, ví dụ `${oks.platform.rate-limit.public-submit.patterns:POST /api/v1/quote-requests}` (nhiều pattern cách nhau bằng dấu phẩy).
- Theo dõi: counter `oks.ratelimit.rejected` và `oks.ratelimit.backend-errors` (tag `group`).
- Công tắc khẩn `oks.platform.rate-limit.enabled` (mặc định `true`): chỉ `false` mới tắt limiter, kể cả giới hạn đăng nhập, và lúc khởi động có log `WARN`. Giá trị khác `true`/`false` (rỗng, `yes`, `off`, `0`, gõ sai) làm ứng dụng không khởi động được. Riêng trong file YAML, `off`/`no`/`on`/`yes` không đặt trong nháy được YAML đọc thành `false`/`true` trước khi tới ứng dụng.
- **Key nội bộ của storefront** (`oks.platform.rate-limit.internal-key`, biến `OKS_INTERNAL_KEY`): server Next.js gọi API thay cho mọi khách từ một địa chỉ, nên gửi key này trong header `X-OKS-Internal-Key` để không bị tính vào `public-read`. Chỉ nhóm này được miễn; key không mở thêm quyền nào. Key sai, rỗng hoặc server chưa cấu hình thì request vẫn được phục vụ và bị tính như thường. Key phải có ít nhất 32 ký tự ASCII nhìn thấy được, không có dấu cách; sai thì ứng dụng không khởi động (thông báo lỗi không in key). `api` ở `prod` mà thiếu key thì vẫn khởi động, với một dòng `WARN` nêu tên biến. Phần cần làm ở Nginx: [runbook, mục 6](../../docs/runbook.md#6-proxy-và-mạng).
- Test tắt limiter (`oks.platform.rate-limit.enabled=false`); test nào cần thì tự bật.

**IP khách** (`ClientIp`): IPv4 tính nguyên địa chỉ. IPv6 gộp theo mạng /64 (ví dụ `2001:db8:1:2:0:0:0:0/64`), vì một thuê bao thường được cấp cả /64 và đổi địa chỉ tùy ý trong đó. IPv4-mapped (`::ffff:a.b.c.d`) tính như IPv4. `X-Forwarded-For` và `X-Forwarded-Proto` chỉ được tin khi request đến từ proxy khai trong `server.tomcat.remoteip.internal-proxies`. Mặc định của Tomcat gồm loopback và mọi dải mạng private, nên khi deploy phải thu hẹp theo mạng của Nginx và không để cổng 8080 lộ ra ngoài mạng đó.

Cấu hình dùng `server.forward-headers-strategy=native` (`RemoteIpValve` của Tomcat), **không** phải `framework` như spec 7.6 ghi: `ForwardedHeaderFilter` của `framework` tin mọi `X-Forwarded-For`, còn valve chỉ tin proxy đã khai báo, đúng ý "chỉ tin proxy nội bộ" của spec. Đừng đổi lại theo chữ của spec (đây là điều chỉnh số 1 ở đầu plan; `spoofedForwardedForFromUntrustedPeerIsIgnored` giữ hành vi này).

## Identity

Module `identity` là module mẫu (hexagonal) và cũng là nơi có đăng nhập thật. Các endpoint (đều nằm trong chain bảo mật số 1, cần CSRF cho mọi request ghi):

| Endpoint | Kết quả |
|---|---|
| `GET /api/v1/auth/csrf` | `200 {headerName, token}` và đặt cookie `XSRF-TOKEN`. SPA gọi khi mở app, và trước request ghi đầu tiên của người chưa đăng nhập |
| `POST /api/v1/auth/login` `{email, password}` | `200` thông tin người dùng (`id`, `email`, `displayName`, `roles`, `permissions`, `passwordChangeRequired`). Sai email hay sai mật khẩu đều là `401 identity.invalid-credentials` với cùng thông báo; email không tồn tại vẫn tốn một lần băm. Quá 5 lần sai: `429 identity.too-many-attempts` kèm `Retry-After`. Valkey ngừng: `503` với **một trong hai mã**, frontend phải ánh xạ cả hai: `platform.service-unavailable` khi nhóm rate limit `login` (bật ở production, fail-closed) không hỏi được Valkey, hoặc khi đã qua mật khẩu mà không lưu được session; `identity.login-unavailable` khi rate limit tắt hoặc đã qua rate limit mà bộ đếm đăng nhập sai không hỏi được Valkey. Chi tiết và test dẫn chứng: [runbook, mục 5](../../docs/runbook.md#5-valkey) |
| `POST /api/v1/auth/logout` | `204`, hủy session |
| `GET /api/v1/auth/me` | `200` như đăng nhập; chưa đăng nhập `401`; tài khoản đã bị khóa `401` |
| `POST /api/v1/auth/password` `{currentPassword, newPassword}` | `204`. Sai mật khẩu hiện tại: `400 identity.wrong-current-password`; mật khẩu mới không đạt: `400 identity.weak-password`. Hủy mọi session khác của người dùng |

- **Đăng nhập** đổi id session và token CSRF (chống session fixation); câu trả lời đã mang cookie `XSRF-TOKEN` mới. **Đổi mật khẩu** cũng cấp id session và token CSRF mới cho session hiện tại, nên bản sao cookie ở nơi khác hết hiệu lực.
- **Cờ `passwordChangeRequired`:** admin tạo từ biến môi trường phải đổi mật khẩu ở lần đăng nhập đầu. Cho tới lúc đổi, mọi API admin trả `403 identity.password-change-required`, trừ `me`, `password` và `logout`.
- **Mật khẩu:** Argon2id (tham số tối thiểu của OWASP: 19 MiB, 2 vòng, 1 luồng; tham số nằm trong từng hash nên đổi được về sau), chuẩn hóa NFC. Mới: 8 đến 256 ký tự (quyết định của chủ dự án 22/12/2026), không trùng email hay phần trước `@`, khác mật khẩu hiện tại. Chi tiết: [runbook, mục 4](../../docs/runbook.md#4-đăng-nhập-chính-sách-khóa-tài-khoản-mở-khóa).
- **Email** lưu dạng chữ thường, đã bỏ khoảng trắng hai đầu; `"  Admin@Example.com "` và `admin@example.com` là một tài khoản ở đăng nhập, ở tạo admin đầu tiên và ở bộ đếm lần sai.
- **Khóa đăng nhập sai:** 5 lần cho cùng một email từ cùng một IP, hoặc 10 lần cho cùng một email từ mọi nơi (quyết định của chủ dự án 22/12/2026; hai IP, mỗi nơi sai 5 lần, là đủ để khóa), trong 30 phút kể từ lần sai đầu (`oks.identity.login.*`); quá hạn mức thì cả lần nhập đúng mật khẩu cũng nhận `429`. Bộ đếm nằm trên Valkey (`oks:login:fail:*`), đếm nguyên tử bằng một script Lua, nên các request đến cùng lúc không vượt được hạn mức.
- **Phân quyền:** vai trò tạo sẵn bằng migration (`ADMINISTRATOR`, `PRODUCT_MANAGER`, `CONTENT_EDITOR`, `CONTENT_APPROVER`, `SALES`; tên là `RoleCode`), quyền dạng `<module>:<hành-động>` (`identity:manage`, `catalog:read`, `catalog:write`, `content:write`, `content:publish`, `quotation:manage`). `ADMINISTRATOR` có mọi quyền; quyền của các vai trò còn lại được chốt cùng module sở hữu quyền. Quyền được nạp vào session **lúc đăng nhập**: đổi vai trò của ai thì phải hủy session của người đó (`SessionRevoker.revokeAllExcept(user, null)`); việc này thuộc task quản lý người dùng. Thêm vai trò mới: deploy code biết vai trò đó trước khi gán cho ai.
- **Kiểm quyền** bằng `@PreAuthorize("hasAuthority('identity:manage')")` ở use case. Authentication của session là `OksPrincipal`, chỉ giữ UUID của người dùng.
- **Audit log** (`identity.audit_log`): đăng nhập thành công và thất bại (kèm lý do, không bao giờ ghi mật khẩu; thất bại gồm cả lần bị chặn vì thử quá nhiều, `reason: throttled`, và lần có địa chỉ không phải email, `reason: malformed-email`, giá trị này bị cắt còn 64 ký tự và bỏ ký tự điều khiển), đăng xuất, đổi mật khẩu, tạo admin đầu tiên, và mọi thao tác ghi của admin về sau, qua `AuditRecorder` (`vn.oks.shared.audit`), **trong cùng transaction** với thao tác. `oks_app` chỉ thêm được dòng, không sửa hay xóa. Số dòng của đăng nhập thất bại bị chặn bởi rate limit `login` (xem runbook, mục 7, R10).
- **Quên mật khẩu, quản lý tài khoản:** chưa có, thuộc task admin.

## Việc nền (JobRunr)

Việc nặng không chạy trong request. Use case tạo job **trong cùng transaction** với dữ liệu nghiệp vụ: commit thì có job, rollback thì không có. Không dùng Event Publication Registry (ADR-007 trong technical-design). Chỉ `worker` chạy job; một tiến trình chỉ có `api` thì job nằm chờ.

```java
// shared: port BackgroundJobs; job là record mà JSON đọc ngược được
public record ReindexProductJob(UUID productId) implements BackgroundJob {}

// application/command: gọi trong transaction của use case
backgroundJobs.enqueue(new ReindexProductJob(product.id()));

// adapter/in/job của module sở hữu job: một bean cho mỗi loại job
@Component
class ReindexProductJobHandler implements BackgroundJobHandler<ReindexProductJob> {
    @Override public Class<ReindexProductJob> jobType() { return ReindexProductJob.class; }
    @Override public void handle(ReindexProductJob job) { /* idempotent */ }
}
```

- `shared` chỉ có `BackgroundJob` (marker), `BackgroundJobHandler<T>` và port `BackgroundJobs`; JobRunr nằm trong `platform` (`DispatchJobRequest` gói job rồi điều phối tới handler của module). Nhờ vậy tầng application và domain không phụ thuộc framework.
- **Handler phải idempotent.** JobRunr chạy lại sau lỗi (tối đa 10 lần, backoff tăng dần) và có thể chạy lại khi worker dừng giữa chừng.
- **Job đã lưu nhớ tên đầy đủ của class.** Đổi tên, đổi package hoặc đổi thành phần của record sẽ làm các job đang chờ không đọc được: giữ chúng đọc được, hoặc chờ hàng đợi rỗng trước khi đổi.
- **Job định kỳ:** `BackgroundJobs.scheduleRecurring(id, cron, job)`, id dạng `<module>.<tên-kebab>`, cron 5 trường đọc theo giờ `Asia/Ho_Chi_Minh` (kể cả khi container chạy UTC). Đăng ký ở một `ApplicationRunner` gắn `@WorkerRole` (mẫu: `RecurringJobsRegistrar`, đang đăng ký `platform.idempotency-cleanup` mỗi giờ; `MediaStartup` đăng ký `media.process-pictures` mỗi 5 phút và tạo thêm một job ngay lúc khởi động). Đăng ký lại cùng id thì thay lịch. **Xóa hoặc đổi tên một job định kỳ trong code không xóa lịch cũ**: xóa nó ở dashboard hoặc bằng `BackgroundJob.deleteRecurringJob(id)`.
- **Dashboard** ở cổng `8000` của `worker`, có basic auth lấy từ `JOBRUNR_DASHBOARD_USERNAME` và `JOBRUNR_DASHBOARD_PASSWORD`. Thiếu hai biến này thì `worker` không khởi động. Ở `local` hai biến là `admin`/`admin` (`application-local.yml`). Cổng nghe trên mọi địa chỉ: không publish ra ngoài (runbook, mục 6).
- `JOBRUNR_WORKER_COUNT` (mặc định 5) là số job chạy đồng thời; mỗi job có thể giữ một kết nối, nên giữ thấp hơn `DB_POOL_SIZE`. Metric của JobRunr được bật (`jobrunr.jobs.metrics.enabled=true`); tên metric trên Prometheus chưa được kiểm.

**Bảng JobRunr do Flyway tạo**, không phải JobRunr (spec 6.1 định để JobRunr tự tạo; đây là điều chỉnh số 3 ở đầu plan): `db/migration/jobrunr/V2026_12_19_0920__jobrunr_9_1_1_schema.sql`. Mọi vai trò đặt `jobrunr.database.skip-create=true` và `table-prefix: jobrunr.`, nên `oks_app` không cần quyền tạo bảng và chỉ còn một nơi sở hữu DDL. `StorageProviderDatabaseInitializationDetector` làm JobRunr chờ Flyway xong.

**Nâng JobRunr:** không sửa, không sinh lại file migration đã có (Flyway giữ checksum của nó). Sinh script bằng công cụ chính thức của JobRunr, rồi chỉ lấy các file `vNNN` mới (những số lớn hơn `v017`) đặt vào một migration **mới**, với dòng đầu ghi lệnh sinh và phiên bản JobRunr:

```bash
# Trong apps/backend. Máy có JDK 25:
$MVN -q dependency:build-classpath -Dmdep.outputFile=target/cp.txt
mkdir -p target/jobrunr-ddl && (cd target/jobrunr-ddl && java -cp "$(cat ../cp.txt)" org.jobrunr.storage.sql.common.DatabaseSqlMigrationFileProvider postgres jobrunr.)

# Máy chỉ có Docker: đường dẫn trong cp.txt là đường dẫn của container Maven, nên chạy java cũng trong container đó
mkdir -p target/jobrunr-ddl && docker run --rm --user "$(id -u):$(id -g)" -v "$HOME/.m2:/home/mvn/.m2" -v "$PWD:/workspace/apps/backend" \
  -w /workspace/apps/backend/target/jobrunr-ddl eclipse-temurin:25-jdk \
  sh -c 'java -cp "$(cat ../cp.txt)" org.jobrunr.storage.sql.common.DatabaseSqlMigrationFileProvider postgres jobrunr.'
ls target/jobrunr-ddl     # v000__…sql đến v017__…sql với JobRunr 9.1.1
```

## Cache

Hai tầng, đặt trong `platform.cache`: Caffeine trong từng tiến trình (L1) phía trước Valkey (L2, dùng chung). Module dùng annotation cache của Spring; `CacheManager` bên dưới là `TwoLevelCacheManager`.

```java
@Cacheable(cacheNames = "category-tree", sync = true)   // sync = true là bắt buộc (kiến trúc test kiểm)
public CategoryTree categoryTree() { /* đọc database */ }

@CacheEvict(cacheNames = "category-tree", allEntries = true)
public void renameCategory(...) { /* ghi */ }
```

Hạn dùng chỉnh riêng cho từng cache: `oks.platform.cache.<tên>.l1-ttl` (mặc định 30 giây), `l1-max-size` (10000 mục) và `l2-ttl` (10 phút).

- **Đọc:** L1, rồi L2, rồi mới gọi hàm nạp; nhiều request cùng key chờ một lần nạp. **Hủy:** xóa ở L2 rồi phát tin trên kênh Valkey `oks:cache:invalidate`; mọi tiến trình nhận tin và xóa L1 (đo trong test: dưới 1 giây).
- **Valkey ngừng:** L1 vẫn phục vụ đến hết TTL, request không lỗi; việc hủy mà Valkey chưa nhận được thì được nhớ và gửi lại, và L2 không được tin cho các key đó trong lúc chờ.
- **Key trong Valkey:** `oks:cache:<tên>::<key>` cho giá trị, `oks:cache-gen:<tên>::<key>` và `oks:cache-epoch:<tên>` là token chống ghi đè bằng dữ liệu cũ (một lần nạp bị một lần ghi vượt mặt thì không được lưu).
- **Quy tắc cho người viết cache** (đầy đủ ở Javadoc `platform/cache/package-info.java`, một số quy tắc do test kiến trúc kiểm): chỉ dữ liệu công khai; hàm nạp đọc database chứ không đọc cache khác; ghi nào cũng hủy những gì nó đổi; giá trị là record có `equals` (một giá trị không đọc lại bằng chính nó thì chỉ ở L1 và tăng `oks.cache.errors`), chỉ các kiểu trong danh sách cho phép (`vn.oks`, `java.time`, `java.math`, chuỗi, kiểu bọc, collection của `java.util`); đổi hình dạng không tương thích của kiểu được cache thì **đổi tên cache** (rolling deploy có hai phiên bản cùng đọc).
- Nạp trong transaction ghi thì trả về nhưng không lưu (nếu lưu sẽ lộ dữ liệu chưa commit).
- **Không dùng với Valkey Cluster** (lệnh nhiều key bị `CROSSSLOT`). `maxmemory` và chính sách evict: runbook, mục 5.
- Metric: `oks.cache.gets` (tag `cache`, `level`, `result`), `oks.cache.errors`.

## Nhập danh mục và sản phẩm từ file

Worker nhập một file JSON khi khởi động nếu có `oks.migration.catalog-file` (biến `OKS_CATALOG_FILE`); không có thì không làm gì. File xuất từ Sapo sau này được chuyển sang đúng định dạng này. Dữ liệu dev có sẵn ở `tools/seed/catalog-dev.json`:

```bash
# Trong apps/backend, sau khi bật postgres và valkey của docker compose
$MVN spring-boot:run '-Dspring-boot.run.arguments=--spring.docker.compose.enabled=false --oks.migration.catalog-file=../../tools/seed/catalog-dev.json'
```

Log in hai dòng tổng kết (`brands and categories: …` và `products: …`: số tạo mới, cập nhật, không đổi, bị từ chối), thêm một dòng `WARN` cho mỗi bản ghi bị từ chối và mỗi cảnh báo.

### Định dạng file

```json
{
  "formatVersion": 1,
  "brands": [{ "sourceId": "Threebond", "name": "Threebond" }],
  "categories": [{ "sourceId": "keo", "name": "Keo", "slug": "keo", "parentSourceId": null, "position": 0, "seoTitle": null, "seoDescription": null }],
  "products": [
    {
      "sourceId": "123",
      "name": "Keo A",
      "slug": "keo-a",
      "status": "PUBLISHED",
      "brandSourceId": "Threebond",
      "primaryCategorySourceId": "keo",
      "categorySourceIds": ["keo"],
      "summary": null,
      "descriptionHtml": "<p>…</p>",
      "specifications": [{ "label": "Dung tích", "value": "50 ml" }],
      "variants": [{ "sourceId": "456", "name": "Mặc định", "sku": null, "price": { "amount": "125000", "currency": "VND" }, "priceVisible": true }],
      "media": [{ "url": "https://…/a.jpg", "alt": null, "width": null, "height": null }],
      "documents": [{ "name": "TDS", "url": "https://…/tds.pdf" }],
      "seoTitle": null,
      "seoDescription": null
    }
  ]
}
```

- **Phải có đủ mọi trường**, kể cả khi trống: `null` cho giá trị, `[]` cho danh sách. Thiếu trường, thừa trường hay sai kiểu thì cả file bị từ chối, vì một tên trường viết sai sẽ âm thầm xóa trắng trường đó ở mọi sản phẩm. Ngoại lệ duy nhất: `seoTitle` và `seoDescription` của danh mục được phép thiếu, vì file cũ chưa có; thiếu nghĩa là `null`, nên nhập file cũ sẽ **xóa** hai trường này của các danh mục trong file.
- `sourceId` là mã ở hệ thống cũ và là khóa để nhận ra bản ghi khi nhập lại; tối đa 200 ký tự. Sản phẩm có hai biến thể trở lên thì mỗi biến thể phải có `sourceId`.
- `status` là `DRAFT` hoặc `PUBLISHED`. `price` là `null` hoặc có số tiền bằng 0 thì là "liên hệ". Danh mục cha đứng trước hay sau con đều được.
- Mô tả đi qua cùng `HtmlSanitizer` như API admin. Ảnh `http://` trên CDN của Sapo (`bizweb.dktcdn.net`) được đổi sang `https://`; ảnh `http://` ở nơi khác, và ảnh nằm trong phần tử bị bỏ (như `noscript`, `object`), không được giữ và có cảnh báo nêu tên sản phẩm.

### Quy tắc nhập

- **File thắng.** Bản ghi có trong file thì ghi đè nội dung hiện có, kể cả phần admin đã sửa. Sản phẩm không có trong file thì để nguyên, không xóa.
- Nhập lại file cũ không ghi gì: mọi bản ghi là `unchanged`, `revision` không đổi, không phát event. Sản phẩm và biến thể giữ nguyên id.
- Nhiều bản ghi cùng loại có cùng `sourceId`: bản ghi đứng đầu được dùng, các bản ghi sau bị từ chối. Runner giữ chúng trong cùng một lô, nên lô có thể dài hơn 50 một chút.
- Thương hiệu và danh mục nằm trong một transaction riêng, chạy trước. Sản phẩm chia lô 50, mỗi lô một transaction và tối đa một `ProductsChanged`.
- Danh mục được thêm hoặc sửa thì lô phát thêm đúng một `CategoriesChanged`, gồm các địa chỉ trả lời khác đi (slug của danh mục mới; mọi slug cũ và mới của danh mục đổi slug) và slug hiện tại của **mọi** danh mục, vì trang của danh mục khác cũng có thể hiện tên danh mục vừa đổi. Chỉ đổi tên, slug hoặc cha của danh mục mới dựng lại trang sản phẩm; đổi SEO hay thứ tự thì không.
- Bản ghi hỏng (slug đã có chủ, tham chiếu không tồn tại, dữ liệu sai) bị từ chối; các bản ghi khác của lô vẫn được lưu, và worker chạy tiếp.
- Lô bị database dừng vì deadlock hoặc chờ quá lâu thì được chạy lại một lần trong transaction mới, với một dòng `WARN`. Lần hai vẫn lỗi thì coi như cả lô lỗi.
- File không đọc được, sai định dạng, hoặc cả lô lỗi (ví dụ mất kết nối database) thì **worker dừng khởi động** kèm lý do. Các lô trước đó đã được lưu; khởi động lại với cùng file để làm tiếp.
- Cả file nằm trong bộ nhớ suốt lúc nhập, không đọc theo dòng: file lớn thì phải xem lại heap của `worker`.
- Hai worker nhập cùng một file mới cùng lúc: người đến sau có thể thấy bản ghi bị từ chối (`routing.slug-taken` hoặc `platform.conflict`), không có dữ liệu ghi dở. Chỉ đặt biến cho một instance, và gỡ ra khi nhập xong, vì mỗi lần khởi động đều nhập lại và ghi đè.

### Tạo lại dữ liệu dev

`tools/sapo/make_seed.py` (chỉ dùng thư viện chuẩn, không tải gì) đọc các trang sản phẩm đã lưu và trang `/collections/all`, rồi thêm 3 sản phẩm có tên ghi rõ "Dữ liệu mẫu". Tiêu đề và mô tả SEO của danh mục lấy nguyên văn từ `docs/baseline/url-inventory.csv` theo slug. Trang không có giá, SKU hay thông số thì để trống. Địa chỉ email ngoài `oks.com.vn` được thay bằng `email@example.com`, để địa chỉ riêng của ai đó không nằm trong repo. Các trang này không cho biết mã danh mục và thương hiệu của Sapo, nên `sourceId` của danh mục là slug, của thương hiệu là tên. File xuất thật từ Sapo có mã khác sẽ **trùng slug với dữ liệu dev**: nhập nó vào một database mới.

```bash
# Ở thư mục gốc repo
python3 -I tools/sapo/make_seed.py --pages <thư-mục-*.html> --collections <collections-all.html> --inventory docs/baseline/url-inventory.csv --out tools/seed/catalog-dev.json
python3 -I -m unittest discover -s tools/sapo -p 'test_*.py'
```

## Ảnh

Module `media` giữ hàng đợi ảnh và kho ảnh. Module khác chỉ dùng hai thứ:

- **`PictureLibrary.pictures(địa chỉ nguồn)`**, gọi trong transaction dựng trang: ghi nhận địa chỉ mới, tạo job, và trả về các ảnh đã xong. Địa chỉ không có trong câu trả lời thì hiện nguyên như cũ. Địa chỉ quá 2.000 byte không được ghi nhận (`PictureLibrary.canRecord`). Gọi **một lần cho mỗi transaction**, sau khi khóa các dòng của mình, để không deadlock.
- **Event `PicturesReady`**: các ảnh vừa xong, tối đa 500 địa chỉ mỗi event. Listener chạy trong transaction của việc báo, nên listener lỗi thì ảnh được báo lại ở lượt sau. `media` không phụ thuộc `catalog`.

| Class | Việc |
|---|---|
| `ProcessPictures` | Một lượt: nhận ảnh cho tới khi hết việc, quá 30 giây hoặc một dịch vụ ngừng; rồi báo ảnh xong |
| `ProcessPicture` | Một ảnh: tải, kiểm, lưu gốc, tạo các cỡ. Chạy lại vô hại vì tên file lấy từ nội dung |
| `AnnouncePictures` | Báo theo lô 500; lô lỗi thì báo từng ảnh, để một sản phẩm hỏng không cản các sản phẩm khác |
| `JooqPictureQueue` | Trạng thái `PENDING`, `READY`, `REJECTED`. Tối đa 2 ảnh được giữ chỗ cùng lúc cho mọi `worker`, mỗi chỗ 5 phút |
| `SapoPictures` | Mọi điều chỉ đúng với Sapo (đổi sang `https`, bỏ `/thumb/<cỡ>/` để lấy ảnh gốc). Xóa cùng Sapo |

- **Lỗi của một ảnh** có ba loại: `RejectedPicture` (không bao giờ được, dừng), `IOException` (lần này hỏng, thử lại sau 1, 2, 4… phút, tối đa 6 giờ), `UnavailableService` (dịch vụ ngừng, dừng cả lượt).
- **Giới hạn thời gian đi cùng nhau:** tổng trong trường hợp xấu nhất là 280 giây, phải dưới 5 phút giữ chỗ. Đổi một giới hạn hay thêm một cỡ ảnh thì tính lại theo Javadoc của `MediaProperties`.
- `media.assets.width` và `height` là của bản AVIF rộng nhất, không phải ảnh gốc.
- Vận hành, danh sách ảnh lỗi (`GET /api/v1/admin/picture-problems`), thử lại: [runbook, mục 13](../../docs/runbook.md#13-ảnh-sản-phẩm).

## Quan sát hệ thống

| Gì | Cách |
|---|---|
| Trace | OpenTelemetry qua OTLP, tới `management.opentelemetry.tracing.export.otlp.endpoint` (`OTEL_TRACES_URL`; ở `local` là `localhost:4318`). Lan truyền theo W3C `traceparent`. Lấy mẫu: 100% ở `local`, 10% mặc định (`management.tracing.sampling.probability`). Spring Modulith tạo thêm span theo module (ví dụ `Identity > ...AuthController.login`) |
| Metric | Micrometer xuất qua OTLP (`OTEL_METRICS_URL`), và `/actuator/prometheus` ở cổng 8081. Metric riêng: `oks.ratelimit.rejected`, `oks.ratelimit.backend-errors`, `oks.idempotency.replayed`, `oks.cache.gets`, `oks.cache.errors`, và metric của JobRunr |
| Log | JSON chuẩn ECS ra stdout ở `prod` (`logging.structured.format.console: ecs`); ở `local` là chữ thường. Mỗi dòng log trong một request có `trace.id` và `span.id`. Lỗi `500` ghi một dòng `ERROR` kèm stack trace; stack trace chỉ nằm trong log, không bao giờ trong response |
| Lỗi | Body của response lỗi có `traceId` (khi request có trace), để người dùng báo lại và tìm ra log lẫn trace |
| Health | Cổng 8081: `/actuator/health/liveness` (chỉ trạng thái ứng dụng) và `/actuator/health/readiness` (`readinessState`, `db`, `redis`). `/actuator/health` chỉ liệt kê nhóm, không lộ chi tiết |

Việc thu log và nơi lưu trace/metric ở production thuộc task triển khai. Ở máy dev: mục [Xem trace và log](#xem-trace-và-log).

## Hợp đồng OpenAPI và api-client

`apps/packages/api-client` (`@oks/api-client`) là client TypeScript sinh từ `openapi.json`. Có hai bước kiểm tra, ở hai phía:
- **Backend:** `OpenApiContractTest` (chạy trong `verify`) sinh tài liệu OpenAPI từ code và so với `apps/packages/api-client/openapi.json` đã commit, sau khi chuẩn hóa cả hai (khóa sắp xếp, thụt lề 2 dấu cách), nên khác khoảng trắng hay dấu xuống dòng không phải thay đổi hợp đồng.
- **Client:** `pnpm -F @oks/api-client check` sinh lại `src/schema.d.ts`, báo lỗi nếu nó lệch bản đã commit, rồi typecheck.

**Đổi một endpoint (hoặc DTO) thì cập nhật hợp đồng:**

```bash
# trong apps/backend: ghi lại openapi.json
$MVN test -Dtest=OpenApiContractTest -Doks.openapi.update=true
# ở thư mục gốc repo: sinh lại kiểu TypeScript, đưa cả hai file vào index, rồi kiểm
pnpm -F @oks/api-client generate
git add apps/packages/api-client/openapi.json apps/packages/api-client/src/schema.d.ts
pnpm -F @oks/api-client check
```

- **pnpm trên Node 26:** image `node:26` không có corepack (Node đã bỏ). Cài pnpm đúng phiên bản của `packageManager` trong `package.json` gốc: `npm install -g pnpm@12.30.1` (hoặc dùng bản standalone). `check` cần `git` (không có sẵn trong image alpine). CI dùng `pnpm/action-setup`, không bị ảnh hưởng.
- **DTO response mới** phải đánh dấu mọi thành phần `@Schema(requiredMode = REQUIRED)` (xem `AuthDtos.MeResponse`): springdoc không suy ra `required` từ `@NullMarked`, và thiếu thì client TypeScript có mọi trường là tùy chọn. `OpenApiContractTest` báo lỗi và nói phải thêm gì khi một schema `*Response` thiếu.
- Mọi operation liệt kê đủ 11 mã lỗi (`400, 401, 403, 404, 409, 412, 422, 428, 429, 500, 503`) với schema `Problem`: đồng nhất, không theo từng endpoint. Có endpoint đưa ra 412 hay 428 mà thực tế không bao giờ gặp (ví dụ đăng nhập); khi một module cần thu hẹp thì làm trong `OpenApiConfiguration`.
- Gói export thẳng mã nguồn TypeScript (`"exports": "./src/index.ts"`, không có bước build): nơi dùng (storefront, admin) tự biên dịch. Client gửi `credentials: "include"` và tự gắn header `X-XSRF-TOKEN` từ cookie `XSRF-TOKEN` vào mọi request không phải `GET`/`HEAD`. **Người chưa đăng nhập phải gọi `GET /api/v1/auth/csrf` một lần** trước request ghi đầu tiên, vì cookie chỉ được tạo khi có người hỏi.
- Thành phần có thể là `null` thì đánh dấu `@Nullable` trên DTO: schema ghi thêm kiểu `null` (`java-nullable-property-customizer` trong `application.yml`) và client TypeScript buộc nơi dùng phải xử lý. `REQUIRED` vẫn cần, vì trường luôn có mặt trong JSON.
- `Money.amount` là `string` trong hợp đồng (`OpenApiConfiguration` thay schema mà springdoc suy ra), để client TypeScript không nhận số thực và mất độ chính xác.
- Chưa có: `securitySchemes` (cookie session, `X-XSRF-TOKEN`) trong tài liệu, và thẻ (`tag`) đặt tên cho từng nhóm endpoint (đang là `auth-controller`).

## Cấu trúc module

Đã có code: `catalog`, `media`, `routing`, `identity`, `delivery`, `migration`, `shared`, `platform`. Các module còn lại mới có `package-info.java`.

| Package | Trách nhiệm |
|---|---|
| `catalog` | Sản phẩm, biến thể, danh mục, thương hiệu, làm sạch HTML mô tả, read model `product_page_view` và `category_products` cho storefront |
| `content` | Bài viết, trang tĩnh, banner, nhóm trang chủ |
| `quotation` | Yêu cầu báo giá (RFQ) |
| `search` | `SearchPort`, Meilisearch, fallback PostgreSQL |
| `routing` | Slug một cấp dùng chung toàn site, slug cũ chuyển hướng về slug hiện tại |
| `media` | Tải ảnh về kho riêng, tạo các cỡ (mục [Ảnh](#ảnh)); sau này: upload, presigned URL |
| `identity` | Tài khoản admin, phân quyền, bảo mật web, audit log |
| `notification` | Email, Zalo OA, Telegram |
| `delivery` | Revalidate Next.js, warm-up, purge Cloudflare |
| `migration` | Nhập danh mục và sản phẩm từ file JSON; sau này đọc export của Sapo và redirect cũ |
| `shared` | Kiểu dùng chung (vai trò runtime, lỗi, phân trang, tiền, quy tắc chữ nhập vào, hợp đồng web), không chứa nghiệp vụ và không phụ thuộc Spring |
| `platform` | Hạ tầng kỹ thuật dùng chung (cấu hình Flyway và jOOQ, helper ghi dữ liệu, gọi HTTP ra ngoài, khóa bí mật, lỗi HTTP, bảo mật công khai, chống gửi trùng, quan sát hệ thống), không chứa nghiệp vụ |

Quy ước: class ở package gốc của module là API công khai của module; phần cài đặt đặt trong package con (ví dụ `internal`). Bean chỉ chạy ở một vai trò thì gắn `@ApiRole` hoặc `@WorkerRole`.

### Cấu trúc bên trong một module

Module nghiệp vụ theo kiến trúc hexagonal (ports & adapters). `identity` là module mẫu:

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

Đường ghi đi qua domain: controller → `application/command` → domain → port `out` (repository). Đường đọc không qua domain: controller → `application/query` → port `out` (truy vấn jOOQ trả record) → DTO.

### Đánh dấu kiến trúc bằng jMolecules

Mỗi tầng có `package-info.java` mang annotation `org.jmolecules.architecture.hexagonal.*`. `ArchitectureTests` đọc các annotation này để kiểm tra hướng phụ thuộc (rule `HEXAGONAL`):

| Package | Annotation |
|---|---|
| `domain` | không đánh dấu |
| `application` (package gốc) | không đánh dấu |
| `application.command`, `application.query` | `@PrimaryPort` |
| `application.port.out` | `@SecondaryPort` |
| `adapter.in.*` | `@PrimaryAdapter` |
| `adapter.out.*` | `@SecondaryAdapter` |

```java
/** Use case ghi của module identity. */
@NullMarked
@PrimaryPort
package vn.oks.identity.application.command;

import org.jmolecules.architecture.hexagonal.PrimaryPort;
import org.jspecify.annotations.NullMarked;
```

Hướng phụ thuộc được phép: `adapter.in` → `command`/`query` → `port.out` ← `adapter.out`; mọi tầng dùng được `domain`.

Không đánh dấu `domain` và `application` gốc bằng `@Application`: ở mức kiểm tra mặc định (STRICT), jMolecules coi `@Application` là phần cài đặt nằm sau các port, nên port và adapter không được dùng class đó (port không trả được object domain). Đã thử cả ba mức: LENIENT chấp nhận cách đánh dấu này nhưng cũng cho phép adapter `in` dùng thẳng port `out`; SEMI_STRICT vẫn từ chối như STRICT. Hệ quả cho cách đặt type:
- Type mà port và adapter cùng dùng (object domain, record kết quả đọc) đặt ở `domain` hoặc `application` gốc.
- Không đặt chúng trong `application.command` hay `application.query`: `port.out` và `adapter.out` không được phụ thuộc vào hai package này, `ArchitectureTests` sẽ báo lỗi.
- `domain` không được đánh dấu nên jMolecules không kiểm tra nó; rule `DOMAIN_DOES_NOT_DEPEND_ON_OUTER_LAYERS` giữ cho `domain` không phụ thuộc `application` hay `adapter`.
- Package thiếu annotation sẽ bị jMolecules coi là "chưa đánh dấu" và không bị ràng buộc gì. Rule `HEXAGONAL_LAYER_PACKAGES_ARE_ANNOTATED` biến việc thiếu annotation thành lỗi build: mọi package dưới `adapter.in`, `adapter.out`, `application.command`, `application.query`, `application.port.out` phải có `package-info.java` mang đúng annotation ở bảng trên (mỗi package con cần file riêng).
- Aggregate chỉ tham chiếu aggregate khác bằng ID (rule `DDD`). Có thể dùng thêm annotation DDD của jMolecules (`@AggregateRoot`, `@ValueObject`, `@Identity`…) trên class.

### Quy tắc kiến trúc

Build kiểm tra các quy tắc dưới đây; vi phạm thì `verify` dừng. Định nghĩa nằm ở `src/test/java/vn/oks/ArchitectureRules.java`.

| Rule | Nội dung |
|---|---|
| `DOMAIN_IS_FRAMEWORK_FREE` | `domain` không dùng Spring, Jakarta, jOOQ, Jackson, hay code jOOQ sinh ra |
| `DOMAIN_DOES_NOT_DEPEND_ON_OUTER_LAYERS` | `domain` không dùng `application` hay `adapter` |
| `APPLICATION_IS_ADAPTER_AND_FRAMEWORK_FREE` | `application` không dùng `adapter`, jOOQ, kiểu web (`org.springframework.web`, `jakarta.servlet`), JobRunr |
| `WEB_ADAPTERS_DO_NOT_USE_OUTBOUND_ADAPTERS` | `adapter.in` không gọi `adapter.out`: controller chỉ gọi `application` |
| `GENERATED_JOOQ_ONLY_IN_OWN_MODULE_OUTBOUND_ADAPTERS` | `vn.oks.jooq.<schema>` chỉ được dùng từ `vn.oks.<schema>.adapter.out.*` (riêng schema `platform`: từ `vn.oks.platform.*`) |
| `NO_FIELD_INJECTION` | Inject qua constructor, không dùng `@Autowired` trên field |
| `PACKAGES_ARE_NULL_MARKED` | Package có class phải có `package-info.java` với `@NullMarked` |
| `HEXAGONAL_LAYER_PACKAGES_ARE_ANNOTATED` | Package của từng tầng hexagonal phải có đúng annotation jMolecules ở `package-info.java` |
| `HEXAGONAL` | Hướng phụ thuộc giữa port, adapter và application theo annotation jMolecules (`ensureHexagonal()`) |
| `DDD` | Rule DDD của jMolecules (`JMoleculesDddRules.all()`): aggregate tham chiếu aggregate khác bằng ID hoặc `Association`, entity chỉ dùng trong aggregate của nó, value object không giữ entity hay aggregate |

Spring Modulith (`ModularityTests`) kiểm tra thêm: module khác chỉ được dùng type ở package gốc của module (API công khai) và package `events`.

Mọi rule cho phép "không có gì để kiểm" (module chưa có tầng đó thì rule chưa có tác dụng). Vì vậy `ArchitectureRulesSelfTests` chạy từng rule trên code vi phạm có chủ ý trong `src/test/java/vn/oks/archfixture/`, và kiểm tra thông báo lỗi nêu đúng class vi phạm. Fixture không bị `ArchitectureTests` và Modulith quét (cả hai bỏ qua `src/test`), và không được gắn stereotype Spring (`@Service`, `@Component`…): `@SpringBootApplication` quét `vn.oks` nên class test sẽ thành bean trong mọi `@SpringBootTest`. Fixture vi phạm rule `domain` chỉ gọi một tiện ích Spring (ví dụ `Assert`); một self-test kiểm tra không fixture nào là component. Sửa hoặc thêm rule: thêm fixture vi phạm và fixture đúng, rồi viết self-test tương ứng.

## Cấu hình

Biến môi trường dùng ở staging/production. Bảng theo từng vai trò, kèm mặc định, nằm ở [runbook, mục 2](../../docs/runbook.md#2-biến-môi-trường-theo-vai-trò).

| Biến | Ý nghĩa |
|---|---|
| `SPRING_PROFILES_ACTIVE` | `prod,api`, `prod,worker` hoặc `prod,migrate` |
| `DB_URL` | JDBC URL của PostgreSQL; cần cho cả ba vai trò |
| `DB_USERNAME`, `DB_PASSWORD` | Kết nối của `api` và `worker` (user `oks_app`) |
| `DB_MIGRATOR_USERNAME`, `DB_MIGRATOR_PASSWORD` | Chỉ cho vai trò `migrate` (user `oks_migrator`); không đưa cho `api`, `worker` |
| `DB_POOL_SIZE` | Số kết nối tối đa mỗi instance (mặc định 10) |
| `DB_APP_ROLE` | User nhận quyền DML trong migration (placeholder Flyway `${app_role}`; mặc định `oks_app`) |
| `VALKEY_URL` | Kết nối Valkey của `api` và `worker`, ví dụ `redis://valkey:6379` (`rediss://` khi dùng TLS, `redis://:<mật-khẩu>@valkey:6379` khi có mật khẩu) |
| `OTEL_TRACES_URL`, `OTEL_METRICS_URL` | Địa chỉ OTLP HTTP nhận trace và metric; `prod` không có giá trị mặc định |
| `JOBRUNR_DASHBOARD_USERNAME`, `JOBRUNR_DASHBOARD_PASSWORD` | Đăng nhập dashboard JobRunr; bắt buộc cho `worker`, không có mặc định ở `prod` |
| `JOBRUNR_WORKER_COUNT` | Chỉ cho `worker`: số job chạy đồng thời (mặc định 5). Mỗi job đang chạy có thể giữ một kết nối, nên để thấp hơn `DB_POOL_SIZE` |
| `OKS_BOOTSTRAP_ADMIN_EMAIL`, `OKS_BOOTSTRAP_ADMIN_PASSWORD`, `OKS_BOOTSTRAP_ADMIN_NAME` | Admin đầu tiên, chỉ đọc khi chưa có user nào (tên mặc định `Administrator`). **Gỡ mật khẩu khỏi cấu hình sau lần khởi động đầu** |
| `OKS_INTERNAL_KEY` | Key storefront gửi để không bị tính vào rate limit `public-read` (mục [Rate limit](#rate-limit)); rỗng là không có |
| `OKS_CATALOG_FILE` | Chỉ cho `worker`: file nhập khi khởi động (mục [Nhập danh mục và sản phẩm từ file](#nhập-danh-mục-và-sản-phẩm-từ-file)); rỗng là không nhập. **Gỡ sau khi nhập xong** |
| `OKS_STOREFRONT_ORIGINS`, `OKS_REVALIDATE_KEY` | Chỉ cho `worker`: địa chỉ từng instance storefront và key để làm mới cache của chúng. Bắt buộc ở `prod`; để trống ở máy dev thì `worker` bỏ qua việc làm mới. Giới hạn thời gian warm-up cho mỗi instance là `oks.delivery.warm-up-limit`, mặc định `30s` ([runbook, mục 8](../../docs/runbook.md#làm-mới-trang-sau-khi-sửa-sản-phẩm)) |
| `OKS_REBUILD_PAGES` | Chỉ cho `worker`: `true` thì dựng lại mọi trang sản phẩm một lần mỗi khi khởi động (mục [Quy ước jOOQ](#quy-ước-jooq)). **Gỡ sau khi dựng xong** |
| `OKS_MEDIA_PUBLIC_BASE_URL` | Địa chỉ công khai của kho ảnh, cho cả `api` và `worker`. Bắt buộc ở `prod`; để trống ở nơi khác thì trang dùng địa chỉ nguồn |
| `OKS_MEDIA_STORAGE_*`, `OKS_MEDIA_IMGPROXY_*`, `OKS_MEDIA_ALLOWED_HOSTS` | Chỉ cho `worker`: kho ảnh, `imgproxy`, host được phép tải ảnh ([từng biến](../../docs/runbook.md#2-biến-môi-trường-theo-vai-trò)). Bắt buộc ở `prod`, trừ `OKS_MEDIA_STORAGE_REGION` và `OKS_MEDIA_ALLOWED_HOSTS` có mặc định |
| `OKS_RETRY_PICTURES` | Chỉ cho `worker`: `true` thì đưa ảnh bị từ chối vào hàng đợi lại, một lần mỗi khi khởi động. **Gỡ sau khi xong** |
| `CLOUDFLARE_ZONE_ID`, `CLOUDFLARE_API_TOKEN`, `OKS_PUBLIC_BASE_URL` | Chỉ cho `worker`: purge Cloudflare. Đặt cả ba hoặc không đặt |
| `SERVER_PORT`, `MANAGEMENT_PORT` | Mặc định 8080 và 8081 |

Profile `prod` tắt Swagger/OpenAPI, đặt cookie session `Secure` và ghi log dạng JSON. Mỗi module có `@ConfigurationProperties` dạng record với tiền tố `oks.<module>`, có kiểm tra giá trị khi khởi động; giá trị sai thì ứng dụng không khởi động. `spring.autoconfigure.exclude` đã có trong `application.yml` (tắt `UserDetailsServiceAutoConfiguration` và `EventPublicationAutoConfiguration`): đặt cùng khóa ở nơi khác sẽ **thay** cả danh sách, không nối thêm.

## Migration và vai trò `migrate`

- File migration: `src/main/resources/db/migration/<module>/V<yyyy>_<MM>_<dd>_<HHmm>__<module>_<mô_tả>.sql`. Version theo thời gian để nhiều module thêm migration song song không đụng số. Mỗi module một schema (`platform`, `identity`, `routing`, `catalog`, `media`, `jobrunr`), và migration đầu tiên của schema mới phải tự `CREATE SCHEMA IF NOT EXISTS` (mẫu: `routing`), vì Flyway chỉ tạo schema khai trong `spring.flyway.schemas` ở database chưa migrate lần nào; bảng lịch sử Flyway ở `platform.flyway_schema_history`. Không có khóa ngoại giữa các schema. Câu `GRANT` dùng placeholder `${app_role}`.
- Đã chạy ở môi trường thật thì **không sửa**; thay đổi phá tương thích làm theo expand → migrate → contract (technical-design mục 9.5).
- Cột chung của bảng aggregate: `id uuid` (UUIDv7 do domain sinh bằng `UuidCreator.getTimeOrderedEpoch()`), `version bigint`, `created_at`/`updated_at timestamptz`, `created_by`/`updated_by uuid null`. Mọi cột thời gian là `timestamptz`; code lấy giờ từ bean `Clock`.
- **Chạy `migrate`:** cùng image, `SPRING_PROFILES_ACTIVE=prod,migrate`, ba biến `DB_URL`, `DB_MIGRATOR_USERNAME`, `DB_MIGRATOR_PASSWORD` (ví dụ ở mục Image). Tiến trình chạy Flyway rồi thoát: mã `0` là thành công, khác `0` thì dừng deploy. Nó không mở cổng và không cần Valkey hay OpenTelemetry. `MigrateRoleTests` kiểm: mã thoát `0`, `api` và `worker` ở `prod` dừng khi schema cũ hơn code, `oks_app` chạy DDL bị từ chối.
- Ở máy dev: profile `local` tự migrate khi khởi động (`oks.platform.flyway.mode: migrate`); các profile khác `validate`. Muốn chạy đúng vai trò `migrate` bằng tay (PostgreSQL của `docker compose` đang chạy; kết thúc bằng `BUILD SUCCESS` là mã thoát `0`):

```bash
$MVN spring-boot:run '-Dspring-boot.run.arguments=--spring.profiles.active=prod,migrate --DB_URL=jdbc:postgresql://localhost:5434/oks --DB_MIGRATOR_USERNAME=oks_migrator --DB_MIGRATOR_PASSWORD=oks_migrator'
```

- Bảng chỉ dùng cho test thì không đưa vào migration (mục Quy ước jOOQ).

## Image

Image chứa đúng jar đã build và test bên ngoài, không build từ mã nguồn: bước sinh code jOOQ và bước test cần Docker, mà trong `docker build` thì không có Docker. Vì vậy build hai bước, trong `apps/backend`:

```bash
$MVN package -DskipTests        # CI: dùng jar đã qua `verify`
docker build -t oks-backend .
```

Dockerfile chạy được với cả builder thường (`DOCKER_BUILDKIT=0`) và BuildKit. `.dockerignore` chỉ cho `target/backend-*.jar` vào build context.

Nội dung image:
- Base `eclipse-temurin:25-jre`, ghim bằng digest của index đa kiến trúc (`@sha256:...` ở cả hai `FROM`: build lại cùng commit cho cùng base). Dependabot (docker) đổi tag và digest cùng lúc; làm tay thì `docker pull eclipse-temurin:25-jre` rồi lấy dòng `Digest:`. Chạy bằng user `app` (uid 999); file ứng dụng thuộc root, user `app` chỉ đọc.
- Stage chạy nâng cấp gói hệ điều hành (`apt-get upgrade`, không cài gói mới, xóa danh sách apt sau đó): digest chỉ ghim bản base, còn bản vá của Ubuntu (glibc, shadow...) ra giữa hai lần publisher build lại base. **Build phụ thuộc ngày build**: cùng một commit, build ở hai ngày khác nhau có thể có gói khác phiên bản (base vẫn là digest đã ghim). Lúc đo (22/12/2026) lệnh này nâng cấp 29 gói và thêm một layer khoảng 100 MB; nó xóa 6 lỗ hổng HIGH của gói hệ điều hành mà Trivy báo trên base ghim. Stage `extract` không nâng cấp gì (chỉ chạy công cụ của JDK, không đi vào image).
- `ARG PACKAGE_UPGRADE_STAMP` đứng ngay trước lệnh `RUN` đó và là một phần của khóa cache, vì layer đã cache sẽ giữ gói của ngày nó được dựng. CI truyền ngày UTC (`--build-arg PACKAGE_UPGRADE_STAMP=$(date -u +%F)`) nên layer được dựng lại ở lần build đầu tiên mỗi ngày và dùng lại trong ngày. Build tay không truyền thì giá trị rỗng: `docker build -t oks-backend .` chạy bình thường, và layer lấy từ cache của máy cho tới khi base đổi; muốn gói mới nhất thì truyền ngày như CI hoặc dùng `--no-cache`.
- Jar tách lớp (`-Djarmode=tools extract --layers`): thư viện, bản snapshot, mã của ứng dụng. **Không** dùng `--launcher`: ứng dụng chạy bằng `java -jar application.jar` với các thư viện là file jar trong `lib/`. AOT cache dùng được cả với launcher, nhưng lợi ít hơn (đo ở vai trò `migrate`: nhanh hơn 22% với launcher, 34% không launcher). Spec 14.2 ghi `--launcher`; mục đích của nó là khởi động nhanh, nên lựa chọn đã đo thắng. Đừng đổi lại theo chữ của spec.
- `JAVA_TOOL_OPTIONS`: heap theo giới hạn RAM của container (`MaxRAMPercentage=75`), dừng ngay khi hết bộ nhớ, và `-XX:AOTCache=/app/app.aot`. **Đặt lại `JAVA_TOOL_OPTIONS` khi chạy sẽ thay cả chuỗi này**: nhớ giữ `-XX:AOTCache=/app/app.aot`, nếu không JVM chạy không có cache mà không báo lỗi.

### AOT cache của JVM

Lúc build image có một lần chạy luyện (training run): ứng dụng khởi động với `-XX:AOTCacheOutput=/app/app.aot -Dspring.context.exit=onRefresh`, Spring dừng ứng dụng ngay khi context tạo xong, và JVM ghi các class đã nạp và liên kết vào `app.aot`. Các lần khởi động sau đọc file đó thay vì làm lại. Cache chỉ đúng với đúng các jar này, ở đúng đường dẫn này, trên đúng JVM này, nên nó được tạo ngay trong stage chạy của Dockerfile.

Lần chạy luyện dùng profile `aot-training` cùng hai vai trò (`api,worker,aot-training`). Trong lúc build không có PostgreSQL, Valkey hay collector, và không có biến môi trường nào, nên profile `aot-training` (`application-aot-training.yml`) tự cấp mọi giá trị ứng dụng cần và không cho bean nào kết nối:
- Flyway tắt; JobRunr dùng storage trong bộ nhớ (storage SQL mở kết nối ngay khi tạo bean), không bật job server và dashboard.
- Spring Session dùng repository `default` (repository `indexed` có listener container mà `SessionExpiryListenerStarter` luôn thử nối vào Valkey từ một thread riêng: lần chạy luyện không được kết nối) và `configure-action: none` (cũng là giá trị của `application.yml`).
- jOOQ được cho sẵn dialect `postgres` (nếu không Spring Boot mở một kết nối để hỏi database).
- Tracing và OTLP metrics tắt.
- Profile phải **đứng cuối** trong danh sách: profile đứng sau thắng, mà vai trò `worker` bật dashboard và job server.
- Biến `OTEL_*` do builder thêm: BuildKit trên runner GitHub đặt `OTEL_TRACES_EXPORTER=otlp`, `OTEL_EXPORTER_OTLP_TRACES_PROTOCOL=grpc` và `OTEL_EXPORTER_OTLP_TRACES_ENDPOINT=unix:///dev/otel-grpc.sock` vào môi trường của mọi bước `RUN` (build trên máy dev không có). Spring Boot ánh xạ biến `OTEL_*` thành property với độ ưu tiên cao hơn mọi file cấu hình, nên chúng bật lại việc xuất trace mà profile đã tắt, exporter OTLP gRPC từ chối endpoint `unix:` và context không tạo được (job `image` của PR đỏ vì đúng lý do này). Vì vậy lệnh `RUN` của lần chạy luyện gỡ mọi biến `OTEL_*` khỏi shell của nó trước khi chạy `java`; `ENV` của image không đổi, container chạy từ image vẫn đọc các biến `OTEL_*` do người vận hành đặt.

Thành phần duy nhất còn thử kết nối là `CacheInvalidationListener`: nó subscribe từ một thread riêng, và lặng lẽ bỏ cuộc khi Valkey không trả lời (cổng 1 bị từ chối ngay), nên không làm chậm hay làm hỏng lần chạy luyện. `AotTrainingProfileTests` giữ các điều trên: context refresh không cần database hay Valkey, và không có kết nối nào tới database.

Phần của lần khởi động thật chưa có trong cache: mọi thứ chỉ chạy khi có kết nối thật (driver PostgreSQL, Flyway validate, Lettuce subscribe thành công).

### Số đo thời gian khởi động

Vai trò `api` profile `prod`, container Docker `--network host` trên máy dev, PostgreSQL và Valkey của `docker-compose.yml`, JDK `25.0.5`. Mỗi cặp chạy xen kẽ, cùng image; chỉ khác có hay không `-XX:AOTCache=/app/app.aot`. Con số là dòng `Started OksApplication in X seconds` của Spring (tính từ lúc JVM đã chạy, không gồm thời gian tạo container). Năm lần mỗi bên:

| | Các lần đo (giây) | Trung vị |
|---|---|---|
| Có AOT cache | 3.906, 3.906, 3.951, 4.327, 4.795 | **3.951** |
| Không có cache | 5.952, 5.978, 6.450, 6.700, 6.791 | **6.450** |

Khởi động nhanh hơn khoảng 39% (trung vị). Cái giá: file `app.aot` nặng 127 MB (một lớp riêng của image; Docker báo cả image 220 MB), và mỗi lần build image phải chạy thêm lần luyện. Đo lại khi nâng Java, Spring Boot hoặc thêm thư viện lớn.

Chạy `api` (vai trò `worker` tương tự, thêm `JOBRUNR_DASHBOARD_USERNAME` và `JOBRUNR_DASHBOARD_PASSWORD`):

```bash
docker run -e SPRING_PROFILES_ACTIVE=prod,api \
  -e DB_URL=... -e DB_USERNAME=... -e DB_PASSWORD=... \
  -e VALKEY_URL=redis://valkey:6379 \
  -e OTEL_TRACES_URL=http://collector:4318/v1/traces \
  -e OTEL_METRICS_URL=http://collector:4318/v1/metrics \
  oks-backend
```

Schema phải được migrate trước: `api` và `worker` chỉ `validate`, và dừng ngay khi schema cũ hơn code. Mỗi lần deploy, chạy vai trò `migrate` cho xong rồi mới khởi động `api` và `worker`:

```bash
docker run --rm -e SPRING_PROFILES_ACTIVE=prod,migrate \
  -e DB_URL=... -e DB_MIGRATOR_USERNAME=oks_migrator -e DB_MIGRATOR_PASSWORD=... \
  oks-backend
```

`migrate` không mở cổng nào và không cần Valkey hay OpenTelemetry: nó chạy Flyway rồi thoát. Mã thoát `0` là thành công, khác `0` thì dừng deploy.

## CI

Hai workflow GitHub Actions của backend và client ở `.github/workflows/` (chi tiết, tên check và cài đặt repo: [runbook, mục 10](../../docs/runbook.md#10-ci-và-cài-đặt-github)):

| Workflow | Làm gì |
|---|---|
| `backend.yml` | Job `verify`: test của `tools/sapo` (nếu còn), rồi `./mvnw -B verify` (format, NullAway, mọi test, kiến trúc, độ phủ, hợp đồng OpenAPI). Job `image`: build image từ **đúng jar vừa qua `verify`**, quét Trivy (fail khi có lỗ hổng HIGH/CRITICAL đã có bản vá, trừ 5 lỗ hổng của `/usr/bin/pebble` trong `apps/backend/.trivyignore.yaml`, hết hạn 05/01/2027); trên `main` mới đẩy image lên GHCR, tag theo commit SHA |
| `api-client.yml` | Job `check`: `pnpm install --frozen-lockfile`, sinh client, kiểm file sinh ra không lệch bản đã commit, typecheck, chạy test của client |

- Cả hai có bộ lọc `paths:`: PR không đụng tới đường dẫn nào thì workflow không chạy.
- CI chạy `./mvnw -B verify` một fork, không `-DforkCount` (spec 14.1): bộ test lúc đó (859 test) chạy hết khoảng 2 phút ở máy dev, và một fork cho kết quả ổn định. Ở máy dev có thể thêm `-DforkCount=3` cho nhanh. Job `verify` không bật dịch vụ nào, vì test tự dựng PostgreSQL, Valkey, kho ảnh và `imgproxy`; **đừng thêm Valkey ở cổng 6380** vào job này.
- Mọi action ghim bằng mã commit đầy đủ (ghi phiên bản trong comment); Dependabot cập nhật hằng tuần.
- **Cổng Trivy** giữ nguyên (HIGH và CRITICAL, chỉ lỗ hổng đã có bản vá, mã thoát 1). Hai thứ làm nó xanh: `apt-get upgrade` ở stage chạy (mục Image) xóa 6 lỗ hổng gói hệ điều hành; và `apps/backend/.trivyignore.yaml` (đầu vào `trivyignores` của action) bỏ qua đúng 5 lỗ hổng HIGH của thư viện Go trong `/usr/bin/pebble` (Go 1.27.3, sửa ở 1.27.5; không phải gói dpkg nên `apt` không sửa được; không có gì trong image khởi động nó), mỗi mục giới hạn ở file đó. **Ngoại lệ hết hạn 05/01/2027**: sau ngày đó cổng đỏ trở lại, đúng như thiết kế. Việc phải làm khi đó: [runbook, mục 10](../../docs/runbook.md#cổng-trivy-và-ngoại-lệ-pebble).
- Job `image` truyền `PACKAGE_UPGRADE_STAMP` (ngày UTC) cho `docker build`, nên một lần chạy lại sau nửa đêm UTC có thể có gói mới hơn lần chạy trước của cùng commit.
- Chạy lại ở máy mình đúng như CI: `$MVN -B verify` rồi `docker build -t oks-backend .` (mục Image); `pnpm -F @oks/api-client check` và `pnpm -F @oks/api-client test` cho client.
- Chưa kiểm được ở máy dev (chỉ chạy được trên GitHub): bộ lọc `paths:`, cache `gha`, upload/download artifact, đăng nhập và đẩy lên `ghcr.io`, Dependabot.

## Quyết định của chủ dự án

Hiện không còn câu hỏi nào mở. Các quyết định đã chốt, giá trị hiện tại và cách đổi: [runbook, mục 11](../../docs/runbook.md#11-quyết-định-của-chủ-dự-án).

Chủ dự án đã quyết ngày 22/12/2026: mật khẩu tối thiểu 8 ký tự; khóa đăng nhập sau 10 lần sai trong 30 phút (5 lần theo cặp email + IP); ghi audit cả lần đăng nhập bị chặn và lần có địa chỉ sai định dạng. Cùng ngày, chủ dự án chọn cách xử lý lỗ hổng của base image: `apt-get upgrade` ở stage chạy của image và ngoại lệ có hạn (đến 05/01/2027) cho `/usr/bin/pebble` ở cổng Trivy (mục CI).

Rate limit cho lời gọi render phía server của Next.js đã chốt ngày 24/12/2026: key nội bộ (mục [Rate limit](#rate-limit)).
