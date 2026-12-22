# OKS backend

Spring Boot 4.2 + Java 25, modular monolith (Spring Modulith). Một codebase chạy hai vai trò:

| Vai trò | Profile | Việc |
|---|---|---|
| api | `api` | Phục vụ REST cho storefront và admin |
| worker | `worker` | Chạy job nền: import, xử lý ảnh, đồng bộ search, purge cache |

Ở máy dev, khi không đặt `SPRING_PROFILES_ACTIVE`, ứng dụng chạy profile mặc định `local,api,worker` (cả hai vai trò trong một tiến trình).

Thiết kế chi tiết: [docs/technical-design.md](../../docs/technical-design.md).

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
| Grafana (`grafana/otel-lgtm`) | `3000` |
| OTLP gRPC / HTTP | `4317` / `4318` |

PostgreSQL có hai user, do `infra/postgres/init/01-roles.sql` tạo ở lần khởi động đầu tiên của volume trống:
- `oks_migrator`: sở hữu database và mọi schema; Flyway dùng user này.
- `oks_app`: chỉ có quyền DML; ứng dụng dùng user này.

Sửa script khởi tạo hoặc muốn làm lại database từ đầu: `docker compose down -v` (xóa volume), rồi `docker compose up -d --wait`.

```bash
# Máy có JDK 25: ứng dụng tự khởi động docker compose (profile local, chế độ start-only)
./mvnw spring-boot:run

# Máy chỉ có Docker: container Maven không có lệnh docker, nên bật dịch vụ trước và tắt tính năng tự khởi động
docker compose up -d --wait
$MVN spring-boot:run -Dspring-boot.run.arguments=--spring.docker.compose.enabled=false

# Kiểm tra (cổng 8080, management 8081)
curl localhost:8081/actuator/health
open http://localhost:8080/swagger-ui.html
```

Profile `local` chạy Flyway ở chế độ `migrate`. Các profile khác mặc định `validate`: ứng dụng dừng ngay khi schema cũ hơn code.

Hai profile `api` và `worker` cùng đặt `statement_timeout` (5 giây và 5 phút). Khi chạy chung (`local,api,worker`), profile đứng sau là `worker` thắng, nên timeout là 5 phút.

Không muốn dùng docker compose: chạy `TestOksApplication` (trong `src/test`), ứng dụng tự tạo PostgreSQL và Valkey bằng Testcontainers và chạy profile `api,worker`.

`TestOksApplication` chạy với classpath của test, nên nó cũng đọc `src/test/resources/config/application.yml` và tắt export OpenTelemetry. Muốn xem trace và metric trên Grafana thì bật lại, đồng thời chỉ địa chỉ nhận trace (profile `api,worker` không đặt sẵn):

```text
--management.tracing.export.enabled=true
--management.otlp.metrics.export.enabled=true
--management.opentelemetry.tracing.export.otlp.endpoint=http://localhost:4318/v1/traces
```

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
- `ProblemDetailsTests`, `ProblemResponsesTests`, `MoneyJsonTests` và test trong `vn.oks.shared`: hình dạng response lỗi, JSON của tiền và phân trang, quy tắc của cursor và sort.
- `WebSecurityTests`, `SessionSecurityTests`, `SecurityProfileConfigurationTests`: bốn chain bảo mật, CSRF, session thật trên Valkey, cấu hình cookie và timeout. `SessionSecurityTests` chạy server thật vì MockMvc không phản ánh đúng session filter và cookie.
- `PublicPostPatternsTests`: ứng dụng không khởi động khi module đăng ký pattern `POST` công khai quá rộng hoặc trỏ vào phần riêng tư.
- `ContainerErrorTests`: lỗi không tới được Spring MVC (`sendError`, exception trong filter, firewall, connector của Tomcat), cũng chạy server thật.
- `IdempotencyTests`, `ConcurrentIdempotencyTests`, `RequestFingerprintTests`: chống gửi trùng. Bản đồng thời chạy server thật và dùng `pg_stat_activity` để chứng minh request trùng đang chờ khóa của request đầu.

Test dùng chung một PostgreSQL và một Valkey cho cả JVM (`vn.oks.testsupport.TestContainers`); `TestcontainersConfiguration` đặt mọi property cần thiết nên test không cần biến môi trường.

## Quy ước jOOQ

jOOQ là cách truy cập dữ liệu duy nhất; không dùng JPA hay ORM khác.

**Sinh code.** Plugin `testcontainers-jooq-codegen-maven-plugin` chạy ở pha `generate-sources`:
1. Bật một PostgreSQL 18 tạm bằng Docker.
2. Áp dụng mọi migration trong `src/main/resources/db/migration/` bằng Flyway.
3. Đọc schema `platform` và `identity` rồi sinh code vào `target/generated-sources/jooq`, package `vn.oks.jooq.<schema>` (ví dụ `vn.oks.jooq.platform.Platform`).

Code sinh ra nằm trong `target/` nên **không commit**; mỗi lần build tự sinh lại từ migration. Thêm hoặc sửa bảng thì viết migration, rồi chạy lại `$MVN generate-sources` (IDE cần nạp lại Maven project để thấy lớp mới). Package `vn.oks.jooq` không có `@NullMarked`, nên NullAway và Error Prone bỏ qua code sinh ra.

**Transaction.** `DSLContext` do Spring Boot tạo, dùng chung transaction của Spring (`@Transactional`, `TransactionTemplate`), dialect `POSTGRES`, luôn ghi tên schema (`"platform"."bang"`). Không tự tạo `DSLContext` từ `Connection`.

**Cấu trúc adapter** (mỗi module, xem mục Cấu trúc module):
- Adapter ghi đặt ở `adapter/out/persistence`; truy vấn đọc đặt ở `adapter/out/query`.
- Map record sang domain bằng hàm `toDomain` tĩnh trong adapter. Domain không biết `Record`.
- Không trả `Record` hay lớp sinh ra khỏi adapter; trả đối tượng domain hoặc DTO của read model.

**Khóa lạc quan.** Mỗi aggregate có cột `version`. Ghi bằng một câu lệnh có điều kiện:

```java
int updated = dsl.update(PRODUCTS)
        .set(PRODUCTS.NAME, name)
        .set(PRODUCTS.VERSION, PRODUCTS.VERSION.plus(1))
        .where(PRODUCTS.ID.eq(id).and(PRODUCTS.VERSION.eq(expectedVersion)))
        .execute();
if (updated == 0) {
    throw new DomainException(PlatformErrorCode.PRECONDITION_FAILED, "The product was changed by someone else.");
}
```

**Đọc dữ liệu.**
- Dữ liệu lồng nhau lấy bằng `multiset(...)` trong cùng một truy vấn, không gọi N lần.
- Phân trang bằng keyset: `orderBy(...).seek(...)`, không dùng `offset` cho danh sách lớn.

**Danh sách con.** Aggregate sở hữu danh sách con (biến thể, ảnh…) thì ghi bằng `ChildRowsSynchronizer.sync(dsl, table, parentScope, keyFields, desired)` trong transaction của use case:
- Thêm dòng mới, sửa dòng đổi, xóa dòng không còn trong `desired`.
- Bảng con cần unique constraint đúng trên `keyFields`; `keyFields` nên gồm cột trỏ tới cha.
- `parentScope` bắt buộc (không được rỗng), để không xóa nhầm cả bảng.
- Chỉ ghi các cột **đã được set** trên record (jOOQ gọi là *touched*): dựng record `desired` bằng `record.set(...)`, đừng dùng record vừa đọc từ DB. Cột không set giữ nguyên giá trị đang lưu khi update và lấy giá trị mặc định khi insert, nên cột do DB quản lý (`created_at default now()`…) không bị ghi đè. Set `null` có chủ ý thì vẫn ghi `null`.
- Mọi cột khóa phải được set và khác `null`; hai record cùng khóa trong một lần gọi bị từ chối (`IllegalArgumentException`).
- Dòng không đổi thì không bị ghi lại (`DO UPDATE … WHERE ROW(đang lưu) IS DISTINCT FROM ROW(đề xuất)`): lưu mà không có thay đổi thì không tạo phiên bản dòng mới (không bloat, không đụng index) và không chạy trigger UPDATE. PostgreSQL vẫn khóa dòng khớp đến hết transaction, và trigger BEFORE INSERT vẫn chạy.
- Mọi giá trị đi qua bind variable. Các record có cùng tập cột đã set được gộp thành một câu lệnh prepared chạy dạng batch JDBC (thường chỉ một nhóm); câu xóa liệt kê khóa mong muốn trong một lệnh. Phù hợp với danh sách vài trăm dòng con.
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
- Controller không tự bắt exception để dựng response lỗi. Lỗi không lường trước thành `platform.internal-error` với nội dung chung, chi tiết chỉ ghi vào log. `AccessDeniedException` và `AuthenticationException` được để cho security filter chain trả 401/403.
- Lỗi của Spring MVC không có mã riêng (405, 406, 415, tham số sai kiểu…) giữ nguyên HTTP status và mang mã `platform.malformed-request`. Tham số hoặc header sai kiểu thì `detail` chỉ nêu tên, không lặp lại giá trị client gửi (có thể là token hay dữ liệu cá nhân).
- `ResponseStatusException` với status 4xx: `reason` **được gửi cho client** trong `detail`, nên viết bằng tiếng Anh và không chứa secret hay chi tiết nội bộ. Status 5xx luôn trả nội dung chung.
- Filter và handler bảo mật (chạy ngoài Spring MVC) ghi lỗi bằng `ProblemResponses.write(...)`.
- Lỗi không tới được Spring MVC cũng là problem và `no-store`, không lộ nguyên nhân:
  - Filter gọi `sendError` hoặc ném exception: `ProblemErrorController` (`/error`) chỉ dựa vào status; message của `sendError` không được gửi đi.
  - Security firewall từ chối URL, method, header hoặc tham số đáng ngờ: `400`.
  - Tomcat từ chối ngay ở connector (`%2F`, `%00`, dòng request sai, header quá lớn): `ProblemErrorReportValve` thay trang HTML của Tomcat.
- `ProblemDetailsAdvice` bắt `Exception` và có độ ưu tiên thấp nhất: `@RestControllerAdvice` khác muốn xử lý exception riêng phải khai báo `@Order` cao hơn.
- `detail` và `message` luôn bằng tiếng Anh (`spring.web.locale=en`, bỏ qua `Accept-Language`); frontend dịch theo `code`.

**Phân trang và sắp xếp** (`vn.oks.shared.paging`):
- Trang công khai: `?page=1&size=24` → `PageRequest` (trang từ 1, `size` 1–100) → `Page` (`items`, `page`, `size`, `totalItems`, `totalPages`).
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
- `PUT` và endpoint hành động khai báo tham số `IfMatch ifMatch`. Thiếu header (hoặc `*`) → `428`; giá trị không phải ETag mạnh `"<số>"` (kể cả `W/"3"`) → `412`. Tham số này chỉ đọc header: use case phải so `ifMatch.version()` với version đang lưu (nên đặt ngay trong câu `UPDATE ... WHERE version = ?`) và ném `DomainException(PlatformErrorCode.PRECONDITION_FAILED, ...)` khi lệch.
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
- Gửi lại cùng key, cùng nội dung: nhận lại đúng status, body và `Location` của lần đầu, kèm `Idempotent-Replayed: true`. Các header khác không được lưu.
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
- Key được giữ `oks.platform.idempotency.ttl` (mặc định `24h`, tối thiểu 1 phút); hết hạn thì coi như chưa dùng, kể cả khi dòng chưa được dọn. Dọn bằng `IdempotencyStore.deleteExpired(...)`; job định kỳ chạy trên `worker` sẽ được thêm cùng JobRunr.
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

**Valkey.** `timeout` 2 giây và `connect-timeout` 1 giây, để lỗi Valkey lộ ra nhanh. Readiness gồm `db` và `redis`: khi Valkey ngừng, instance báo chưa sẵn sàng.

## Rate limit

Bucket4j với bucket lưu trên Valkey (key `oks:rl:<nhóm>:<ip|user>`, phần `ip` theo mục **IP khách** bên dưới), cấu hình ở `oks.platform.rate-limit.groups` trong `application.yml`. Request tính vào **nhóm đầu tiên** có pattern `"<METHOD|*> <path>"` khớp (pattern `GET` tính cả `HEAD`), và chỉ nhóm đó.

| Nhóm | Hạn mức | Khóa | Áp cho | Valkey lỗi |
|---|---|---|---|---|
| `login` | 20 / 15 phút | IP | `POST /api/v1/auth/login` | chặn (`503`) |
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
- Test tắt limiter (`oks.platform.rate-limit.enabled=false`); test nào cần thì tự bật.

**IP khách** (`ClientIp`): IPv4 tính nguyên địa chỉ. IPv6 gộp theo mạng /64 (ví dụ `2001:db8:1:2:0:0:0:0/64`), vì một thuê bao thường được cấp cả /64 và đổi địa chỉ tùy ý trong đó. IPv4-mapped (`::ffff:a.b.c.d`) tính như IPv4. `X-Forwarded-For` và `X-Forwarded-Proto` chỉ được tin khi request đến từ proxy khai trong `server.tomcat.remoteip.internal-proxies`. Mặc định của Tomcat gồm loopback và mọi dải mạng private, nên khi deploy phải thu hẹp theo mạng của Nginx và không để cổng 8080 lộ ra ngoài mạng đó.

## Cấu trúc module

| Package | Trách nhiệm |
|---|---|
| `catalog` | Sản phẩm, biến thể, danh mục, thương hiệu, thuộc tính, read model cho storefront |
| `content` | Bài viết, trang tĩnh, banner, nhóm trang chủ |
| `quotation` | Yêu cầu báo giá (RFQ) |
| `search` | `SearchPort`, Meilisearch, fallback PostgreSQL |
| `media` | Upload, presigned URL, biến thể ảnh |
| `identity` | Tài khoản admin, phân quyền, bảo mật web, audit log |
| `notification` | Email, Zalo OA, Telegram |
| `delivery` | Revalidate Next.js, warm-up, purge Cloudflare |
| `migration` | Import Sapo, mapping, redirect |
| `shared` | Kiểu dùng chung (vai trò runtime, lỗi, phân trang, tiền, hợp đồng web), không chứa nghiệp vụ và không phụ thuộc Spring |
| `platform` | Hạ tầng kỹ thuật dùng chung (cấu hình Flyway và jOOQ, helper ghi dữ liệu, lỗi HTTP, bảo mật công khai, chống gửi trùng, quan sát hệ thống), không chứa nghiệp vụ |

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

Biến môi trường dùng ở staging/production:

| Biến | Ý nghĩa |
|---|---|
| `SPRING_PROFILES_ACTIVE` | `prod,api`, `prod,worker` hoặc `prod,migrate` |
| `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` | Kết nối PostgreSQL của `api` và `worker` (user `oks_app`) |
| `DB_MIGRATOR_USERNAME`, `DB_MIGRATOR_PASSWORD` | Chỉ cho vai trò `migrate` (user `oks_migrator`); không đưa cho `api`, `worker` |
| `DB_POOL_SIZE` | Số kết nối tối đa mỗi instance (mặc định 10) |
| `JOBRUNR_WORKER_COUNT` | Chỉ cho `worker`: số job chạy đồng thời (mặc định 5). Mỗi job đang chạy có thể giữ một kết nối, nên để thấp hơn `DB_POOL_SIZE` |
| `VALKEY_URL` | Kết nối Valkey, ví dụ `redis://valkey:6379` (`rediss://` khi dùng TLS) |
| `OTEL_TRACES_URL`, `OTEL_METRICS_URL` | Địa chỉ OTLP HTTP nhận trace và metric; `prod` không có giá trị mặc định |
| `SERVER_PORT`, `MANAGEMENT_PORT` | Mặc định 8080 và 8081 |

Profile `prod` tắt Swagger/OpenAPI và ghi log dạng JSON.

## Image

Image chứa đúng jar đã build và test bên ngoài, không build từ mã nguồn: bước sinh code jOOQ và bước test cần Docker, mà trong `docker build` thì không có Docker. Vì vậy build hai bước, trong `apps/backend`:

```bash
$MVN package -DskipTests        # CI: dùng jar đã qua `verify`
docker build -t oks-backend .
```

Dockerfile chạy được với cả builder thường (`DOCKER_BUILDKIT=0`) và BuildKit. `.dockerignore` chỉ cho `target/backend-*.jar` vào build context.

Nội dung image:
- Base `eclipse-temurin:25-jre`, chạy bằng user `app` (uid 999); file ứng dụng thuộc root, user `app` chỉ đọc.
- Jar tách lớp (`-Djarmode=tools extract --layers`): thư viện, bản snapshot, mã của ứng dụng. **Không** dùng `--launcher`: ứng dụng chạy bằng `java -jar application.jar` với các thư viện là file jar trong `lib/`. AOT cache dùng được cả với launcher, nhưng lợi ít hơn (đo ở vai trò `migrate`: nhanh hơn 22% với launcher, 34% không launcher).
- `JAVA_TOOL_OPTIONS`: heap theo giới hạn RAM của container (`MaxRAMPercentage=75`), dừng ngay khi hết bộ nhớ, và `-XX:AOTCache=/app/app.aot`. **Đặt lại `JAVA_TOOL_OPTIONS` khi chạy sẽ thay cả chuỗi này**: nhớ giữ `-XX:AOTCache=/app/app.aot`, nếu không JVM chạy không có cache mà không báo lỗi.

### AOT cache của JVM

Lúc build image có một lần chạy luyện (training run): ứng dụng khởi động với `-XX:AOTCacheOutput=/app/app.aot -Dspring.context.exit=onRefresh`, Spring dừng ứng dụng ngay khi context tạo xong, và JVM ghi các class đã nạp và liên kết vào `app.aot`. Các lần khởi động sau đọc file đó thay vì làm lại. Cache chỉ đúng với đúng các jar này, ở đúng đường dẫn này, trên đúng JVM này, nên nó được tạo ngay trong stage chạy của Dockerfile.

Lần chạy luyện dùng profile `aot-training` cùng hai vai trò (`api,worker,aot-training`). Trong lúc build không có PostgreSQL, Valkey hay collector, và không có biến môi trường nào, nên profile `aot-training` (`application-aot-training.yml`) tự cấp mọi giá trị ứng dụng cần và không cho bean nào kết nối:
- Flyway tắt; JobRunr dùng storage trong bộ nhớ (storage SQL mở kết nối ngay khi tạo bean), không bật job server và dashboard.
- Spring Session dùng repository `default` (repository `indexed` bật listener container và subscribe vào Valkey khi context khởi động) và `configure-action: none`.
- jOOQ được cho sẵn dialect `postgres` (nếu không Spring Boot mở một kết nối để hỏi database).
- Tracing và OTLP metrics tắt.
- Profile phải **đứng cuối** trong danh sách: profile đứng sau thắng, mà vai trò `worker` bật dashboard và job server.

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
