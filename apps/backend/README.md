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
- Mọi `package-info.java` có `@NullMarked`. Package mới cần file `package-info.java` riêng, vì `@NullMarked` không áp dụng cho package con.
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

## Test

```bash
$MVN verify
```

- `ModularityTests`: build lỗi khi module phụ thuộc vào phần nội bộ của module khác hoặc có vòng phụ thuộc. Sơ đồ module được ghi ra `target/spring-modulith-docs`.
- `OksApplicationTests`: khởi động toàn bộ ứng dụng với PostgreSQL thật, kiểm tra Flyway và cấu hình bảo mật nền.
- `DatabaseRolesTests`, `StatementTimeoutTests`, `FlywayModeTests`: kiểm tra phân quyền hai user DB, timeout theo vai trò và hai chế độ Flyway.
- `JooqTransactionTests`, `JooqConfigurationTests`, `ChildRowsSynchronizerTests`: jOOQ dùng chung transaction của Spring, dialect PostgreSQL, và helper đồng bộ danh sách con.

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
    throw new DomainException(PlatformErrorCode.PRECONDITION_FAILED);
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
- Truy cập `vn.oks.jooq.<schema khác>`: mỗi module chỉ dùng code sinh ra của schema mình (`ArchitectureTests` kiểm tra khi có).
- Trả `Record` ra khỏi adapter.
- Khóa ngoại giữa các schema; module khác tham chiếu nhau bằng id, không bằng ràng buộc DB.

**Bảng chỉ dùng cho test** không đưa vào migration chính: tạo bằng `FixtureTables.execAsMigrator("create table ...")` (quyền `oks_migrator`; user `oks_app` tự có DML nhờ default privileges). Gọi trong `@BeforeEach`, không phải `@BeforeAll`: schema do Flyway tạo khi context Spring khởi động, nên `@BeforeAll` có thể chạy trước schema. Bảng này không nằm trong code sinh ra; viết một lớp `TableImpl` nhỏ trong test, như `ChildRowsSynchronizerTests`.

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
| `shared` | Kiểu dùng chung (vai trò runtime…), không chứa nghiệp vụ |

Quy ước: class ở package gốc của module là API công khai của module; phần cài đặt đặt trong package con (ví dụ `internal`). Bean chỉ chạy ở một vai trò thì gắn `@ApiRole` hoặc `@WorkerRole`.

## Cấu hình

Biến môi trường dùng ở staging/production:

| Biến | Ý nghĩa |
|---|---|
| `SPRING_PROFILES_ACTIVE` | `prod,api` hoặc `prod,worker` |
| `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` | Kết nối PostgreSQL |
| `DB_POOL_SIZE` | Số kết nối tối đa mỗi instance (mặc định 10) |
| `SERVER_PORT`, `MANAGEMENT_PORT` | Mặc định 8080 và 8081 |

Profile `prod` tắt Swagger/OpenAPI và ghi log dạng JSON.

## Build image

```bash
docker build -t oks-backend .
docker run -e SPRING_PROFILES_ACTIVE=prod,api -e DB_URL=... -e DB_USERNAME=... -e DB_PASSWORD=... oks-backend
```
