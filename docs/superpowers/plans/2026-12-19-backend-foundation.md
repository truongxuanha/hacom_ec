# Backend Foundation Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Đưa khung `apps/backend` trên nhánh `feat/backend-skeleton` về đúng thiết kế đã duyệt. Kết quả là nền móng chạy thật với:
- Cấu trúc hexagonal được build kiểm tra.
- jOOQ, schema riêng cho mỗi module, migration chạy bằng hai user DB.
- Lỗi theo RFC 9457, phân trang, `ETag`/`If-Match`.
- Bảo mật, session lưu trên Valkey.
- Idempotency, rate limit, job JobRunr tạo trong cùng transaction, cache hai tầng.
- OpenTelemetry.
- Module identity hoàn chỉnh.
- `@oks/api-client`, image có AOT cache, CI.

**Architecture:** Modular monolith Spring Modulith, một codebase chạy ba vai trò (`api`, `worker`, `migrate`) chọn bằng profile.
- Mỗi module có cấu trúc `domain` / `application` / `adapter` (ports & adapters).
- Đường ghi đi qua domain. Đường đọc dùng jOOQ truy vấn thẳng.
- Hạ tầng kỹ thuật nằm trong module `platform`. Kiểu dữ liệu thuần nằm trong `shared`.

**Tech Stack:** Java 25, Spring Boot 4.2.1 (Framework 7.1.1, Security 7.2.1, Session 4.2.0), Spring Modulith 2.2.0, jOOQ 3.21.10, Flyway 12.11.0, PostgreSQL 18, Valkey 9.2, JobRunr 9.1.1, Bucket4j 8.23.0, Caffeine 3.3.1, OpenTelemetry, springdoc 3.3.0, pnpm + openapi-typescript.

**Spec:** [docs/superpowers/specs/2026-12-19-backend-foundation-design.md](../specs/2026-12-19-backend-foundation-design.md)

## Global Constraints

**Phiên bản** (đã kiểm trên Maven Central, Docker Hub và npm ngày 2026-12-19):

| Thành phần | Phiên bản |
|---|---|
| Spring Boot (parent) | `4.2.1` |
| `spring-modulith-bom` | `2.2.0` |
| springdoc | `3.3.0` |
| `jobrunr-spring-boot-4-starter` | `9.1.1` |
| `spring-modulith-events-jobrunr` | `2.2.0` |
| `com.bucket4j:bucket4j_jdk17-lettuce` | `8.23.0` |
| MapStruct | `1.6.3` |
| `jmolecules-bom` | `2026.0.0` (`jmolecules-ddd`, `jmolecules-hexagonal-architecture` 2.1.0; `jmolecules-archunit` 1.6.0) |
| ArchUnit | `1.5.1` |
| `uuid-creator` | `6.1.1` |
| JSpecify | `1.0.0` |
| Error Prone | `2.54.0` |
| NullAway | `0.14.4` |
| Spotless | `3.12.0` (palantir-java-format `2.103.0`) |
| JaCoCo | `0.8.16` |
| maven-enforcer | `3.7.0` |
| `testcontainers-jooq-codegen-maven-plugin` | `0.0.5` |
| `bcprov-jdk18on` | `1.87` |
| Image | `postgres:18-alpine`, `valkey/valkey:9.2-alpine`, `grafana/otel-lgtm:0.44.0`, `eclipse-temurin:25-jdk` / `25-jre`, `node:26-alpine` |
| npm | `openapi-typescript` 7.13.0, `openapi-fetch` 0.17.0, pnpm 12.30.1, Node 26 |

Các thư viện còn lại lấy phiên bản do BOM của Boot quản lý (jOOQ, Flyway, Lettuce, Caffeine, Testcontainers, Awaitility…).

**Lệnh build:**
- Mọi lệnh Maven chạy trong `apps/backend`.
- `$MVN` là `./mvnw` nếu máy có JDK 25. Nếu không, `$MVN` là `./scripts/mvnw-docker.sh` (tạo ở Task 1).
- Test cần Docker (Testcontainers), và bước sinh code jOOQ cũng cần Docker.

**Code và tài liệu:**
- Comment trong code viết bằng tiếng Anh. Tài liệu và README viết bằng tiếng Việt.
- Jackson 3: package `tools.jackson.*`, mapper là `tools.jackson.databind.json.JsonMapper`. Không dùng `com.fasterxml.jackson.databind`.
- Package mới của Boot 4 (đã kiểm):
  - `org.springframework.boot.flyway.autoconfigure.FlywayMigrationStrategy`
  - `org.springframework.boot.jooq.test.autoconfigure.JooqTest`
  - `org.springframework.boot.sql.init.dependency.DependsOnDatabaseInitializationDetector` (artifact `spring-boot-sql`)
- Cấu hình riêng của hệ thống là `@ConfigurationProperties` dạng record, có `@Validated`, tiền tố `oks.<module>`.
- Mọi `package-info.java` có `@NullMarked` (`org.jspecify.annotations.NullMarked`).

**Vai trò và profile:**
- Vai trò: `api`, `worker`, `migrate`.
- Môi trường: `local`, `prod`.
- Build: `aot-training`.
- Mặc định khi không đặt profile: `local,api,worker`.

**Cổng:** app `8080`, actuator `8081`, dashboard JobRunr `8000` (chỉ `worker`).

**Cổng dev** (chỉ bind `127.0.0.1`):

| Dịch vụ | Cổng |
|---|---|
| PostgreSQL | `5434` |
| Valkey | `6380` |
| Grafana | `3000` |
| OTLP gRPC / HTTP | `4317` / `4318` |

**Biến môi trường:**

| Nhóm | Biến |
|---|---|
| Database | `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` (user `oks_app`); `DB_MIGRATOR_USERNAME`, `DB_MIGRATOR_PASSWORD`; `DB_POOL_SIZE` (mặc định 10); `DB_APP_ROLE` (mặc định `oks_app`) |
| Valkey | `VALKEY_URL` |
| OpenTelemetry | `OTEL_TRACES_URL`, `OTEL_METRICS_URL` |
| JobRunr | `JOBRUNR_DASHBOARD_USERNAME`, `JOBRUNR_DASHBOARD_PASSWORD` |
| Admin đầu tiên | `OKS_BOOTSTRAP_ADMIN_EMAIL`, `OKS_BOOTSTRAP_ADMIN_PASSWORD`, `OKS_BOOTSTRAP_ADMIN_NAME` (mặc định `Administrator`) |

Profile `prod` không có giá trị mặc định cho bất kỳ biến nào ở trên.

**Database:**
- Hai user: `oks_migrator` sở hữu mọi schema; `oks_app` chỉ có DML.
- Schema của nền móng: `platform`, `identity`, `jobrunr`. Bảng lịch sử Flyway nằm ở `platform.flyway_schema_history`.
- Migration đặt ở `src/main/resources/db/migration/<module>/V<yyyy>_<MM>_<dd>_<HHmm>__<module>_<mô_tả>.sql`.
- Placeholder Flyway `${app_role}` dùng cho câu `GRANT`.
- Không có khóa ngoại giữa các schema.

**Lỗi:**
- `code` có dạng `<module>.<tên-kebab>`, ví dụ `platform.validation-failed`.
- `type` là `urn:oks:error:<code>`.
- Content type `application/problem+json`, có `Cache-Control: no-store`.

**ID:** UUIDv7 sinh bằng `UuidCreator.getTimeOrderedEpoch()`, kiểu `uuid` trong PostgreSQL.

**Commit:**
- Conventional commits viết bằng tiếng Anh.
- **Không** thêm dòng `Co-Authored-By` hay bất kỳ dòng ghi nhận Claude nào (quy tắc của chủ dự án).

**Test fixtures:**
- Controller chỉ dùng cho test đặt trong `src/test/java/vn/oks/fixtures/`, có `@Profile("fixtures")` và `@Hidden` (springdoc). Đường dẫn bắt đầu bằng `/api/v1/_fixtures/` hoặc `/api/v1/admin/_fixtures/`.
- Bảng chỉ dùng cho test được tạo trong test bằng `FixtureTables` (Task 3) dưới quyền `oks_migrator`, không đưa vào migration chính.

## Chỗ plan điều chỉnh so với spec (đã kiểm khi viết plan)

1. **IP khách** (spec 7.6): dùng `server.forward-headers-strategy=native` cộng `server.tomcat.remoteip.internal-proxies`, thay cho `framework`. Lý do: `ForwardedHeaderFilter` của `framework` tin mọi `X-Forwarded-For`; `RemoteIpValve` của Tomcat chỉ tin proxy đã khai báo, đúng ý spec là "chỉ tin proxy nội bộ".
2. **Tên property Spring Session trong Boot 4:**
   - `spring.session.data.redis.repository-type=indexed`
   - `spring.session.data.redis.configure-action` (`notify-keyspace-events` khi chạy thật, `none` ở `aot-training`)
3. **Bảng JobRunr do Flyway tạo** (spec 6.1 định để JobRunr tự tạo ở bước `migrate`):
   - JobRunr 9.1.1 có công cụ chính thức `org.jobrunr.storage.sql.common.DatabaseSqlMigrationFileProvider {databaseType} ({tablePrefix})` để sinh script DDL.
   - Commit script đó thành migration Flyway, và mọi vai trò đặt `jobrunr.database.skip-create=true`.
   - Được: chỉ còn một nơi sở hữu DDL; profile `local` chạy được bằng `oks_app`; bước `migrate` chỉ còn Flyway.
   - Khi nâng JobRunr, phải sinh lại script (ghi trong README).
4. **JobRunr chỉ nằm trong `platform`:**
   - `shared` có `BackgroundJob` (marker), `BackgroundJobHandler<T>` và port `BackgroundJobs`.
   - `platform` gói job vào một `JobRequest` chung, rồi điều phối tới handler của module.
   - Lý do: spec yêu cầu `shared` chỉ chứa interface thuần, và tầng application không phụ thuộc framework. Nếu port nhận `JobRequest` của JobRunr thì cả hai đều bị vi phạm.
5. **JobRunr chờ Flyway chạy xong:** đăng ký `DependsOnDatabaseInitializationDetector` cho bean `StorageProvider`. Nếu không, storage provider có thể truy cập DB trước khi schema `jobrunr` tồn tại.
6. **Chain bảo mật của admin đặt trong `identity`** (`adapter/in/web/security`):
   - `platform` giữ chain công khai, chain docs, chain actuator và bộ ghi lỗi chung.
   - Rate limit là filter servlet của `platform`, chạy bên trong security filter chain (order `-99`), nên không phụ thuộc chain nào.
7. **Valkey lỗi khi đăng nhập:** trả `503` với code `identity.login-unavailable`. Spec chỉ ghi "chặn", không ghi mã HTTP.
8. **Bảng `idempotency_keys` có thêm cột `response_location`,** để trả lại đúng header `Location` của response `201`.
9. **Image:** dùng `extract --layers` **không** kèm `--launcher`, vì AOT cache cần classpath là file jar. Task 18 kiểm lại điều này.

## Đính chính sau khi thực hiện (ghi ở Task 20)

Những chỗ dưới đây trong plan (và, nếu nói rõ, trong spec) đã được kiểm lại bằng code thật và **không đúng**. Plan và spec giữ nguyên làm lịch sử; sự thật nằm ở README backend, technical-design và code.

1. **`jmolecules-archunit`** (bảng phiên bản, Task 4): dùng bản `0.34.0` do BOM `2026.0.0` quản lý, không phải `1.6.0` (artifact năm 2022, không tương thích).
2. **Annotation đánh dấu tầng** (spec 5.2, Task 4): `application.command` và `application.query` là `@PrimaryPort`, `application.port.out` là `@SecondaryPort`, `adapter.in.*` là `@PrimaryAdapter`, `adapter.out.*` là `@SecondaryAdapter`; `domain` và `application` gốc **không** đánh dấu. Dòng "`@DomainLayer`, `@Application`" của spec và plan sai: `@Application` làm `ensureHexagonal()` từ chối port trả object domain.
3. **Corepack** (Task 17): image `node:26` không có corepack, nên `corepack enable` không chạy được; cài pnpm bằng `npm install -g pnpm@12.30.1`.
4. **Thứ tự profile của lần chạy luyện AOT** (Task 18): `api,worker,aot-training`, không phải `aot-training,api,worker` (profile đứng sau thắng, mà `worker` bật dashboard và job server).
5. **`--launcher`** (spec 14.2, Task 18): image **không** dùng; lý do và số đo ở README backend, mục Image. Điều chỉnh số 9 ở đầu plan đúng, chữ của spec thì không.

Toàn bộ các quyết định khác trong lúc thực hiện (R1 đến R107 và các quyết định của Task 20) nằm trong mô tả PR.

## Review Focus

1. **Bấm gửi hai lần cùng lúc** với cùng `Idempotency-Key`: chỉ tạo một bản ghi, cả hai nhận cùng response. Test `concurrentDuplicatesCreateOneRecord` ở Task 9.
2. **Email nhập lẫn hoa thường và khoảng trắng** (`"  Admin@OKS.vn "`): cùng một tài khoản khi đăng nhập, khi tạo admin đầu tiên và khi đếm số lần sai. Test `EmailTests.normalizesCaseAndWhitespace` ở Task 14 và `loginNormalizesEmail` ở Task 15.
3. **Valkey ngừng chạy:**
   - Đọc công khai vẫn chạy (rate limit cho qua).
   - Cache vẫn trả dữ liệu.
   - Đăng nhập trả `503`.
   
   Test `failsOpenForPublicReadWhenValkeyDown` và `failsClosedForLoginWhenValkeyDown` ở Task 12, `cacheServesWhenValkeyDown` ở Task 13, `loginReturns503WhenValkeyDown` ở Task 15.
4. **Rolling deploy:**
   - `api` khởi động khi schema cũ hơn code thì dừng ngay. Test `apiRefusesToStartWhenSchemaIsBehind` ở Task 11.
   - Hai instance tạo admin đầu tiên cùng lúc thì chỉ một admin được tạo. Test `concurrentBootstrapCreatesSingleAdmin` ở Task 16.
5. **Giả mạo `X-Forwarded-For`** từ nguồn không tin cậy: rate limit tính theo IP thật. Test `spoofedForwardedForFromUntrustedPeerIsIgnored` ở Task 12.

## File Structure

```text
(repo root)
├── docker-compose.yml                         # postgres + valkey + otel-lgtm (Task 2)
├── infra/postgres/init/01-roles.sql           # oks_migrator, oks_app (Task 2)
├── .editorconfig, .nvmrc                      # Task 1, Task 17
├── package.json, pnpm-workspace.yaml          # Task 17
├── .github/workflows/{backend,api-client}.yml, .github/dependabot.yml   # Task 19
└── apps/
    ├── packages/api-client/                   # @oks/api-client (Task 17)
    └── backend/
        ├── pom.xml, .mvn/jvm.config, scripts/{mvnw-docker.sh,smoke-identity.sh}, Dockerfile, README.md
        └── src/main/java/vn/oks/
            ├── OksApplication.java
            ├── jooq/package-info.java         # OPEN module for generated code (Task 3)
            ├── shared/{runtime,error,paging,money,audit,jobs,web}/
            ├── platform/
            │   ├── persistence/   # FlywayMode, jOOQ config, ChildRowsSynchronizer, FixtureTables (test)
            │   ├── observability/ # TraceIds
            │   ├── web/           # ProblemDetailsAdvice, ProblemResponses, JacksonConfiguration
            │   ├── web/http/      # ETags, IfMatch, CacheControlInterceptor
            │   ├── security/      # public/docs/actuator chains, entry point, access denied handler
            │   ├── idempotency/   # @Idempotent, aspect, store, cleanup job
            │   ├── ratelimit/     # RateLimitFilter, properties, client IP
            │   ├── jobs/          # JobRunr adapter, dispatch, init detector
            │   ├── cache/         # TwoLevelCacheManager, invalidation
            │   └── runtime/       # MigrateRoleRunner
            └── identity/          # hexagonal reference module (Task 14–16)
```

---

### Task 1: Dọn baseline và bật các cổng chất lượng trong build

Bỏ JPA và Event Publication Registry. Thêm Enforcer, Spotless, Error Prone + NullAway, JaCoCo và JSpecify. Tạo script chạy Maven trong container.

**Files:**
- Modify: `apps/backend/pom.xml`, `apps/backend/src/main/resources/application.yml` (bỏ khối `spring.jpa`), mọi `package-info.java` hiện có, `apps/backend/README.md` (mục "Lệnh build").
- Create: `apps/backend/.mvn/jvm.config`, `apps/backend/scripts/mvnw-docker.sh`, `.editorconfig` (ở thư mục gốc repo).
- Delete: `apps/backend/src/main/resources/db/migration/V2__modulith_event_publication.sql`.
- Test: `apps/backend/src/test/java/vn/oks/OksApplicationTests.java`.

**Interfaces:**
- Produces:
  - Lệnh `$MVN verify` chạy đủ các cổng chất lượng.
  - Script `scripts/mvnw-docker.sh <maven args…>`.

- [ ] **Step 1: Sửa test để phản ánh việc đã bỏ Event Publication Registry**

Thay test `flywayCreatesPlatformSchema` bằng:
```java
@Test
void eventPublicationRegistryIsNotInstalled() {
    Integer outbox = jdbc.queryForObject(
            "select count(*) from information_schema.tables where table_name = 'event_publication'", Integer.class);
    assertThat(outbox).isZero();
}
```

- [ ] **Step 2: Chạy test, xác nhận đang fail**

Run: `$MVN -q test -Dtest=OksApplicationTests#eventPublicationRegistryIsNotInstalled`
Expected: FAIL, `expected: 0 but was: 1`.

- [ ] **Step 3: Sửa `pom.xml`**

Bỏ:
- `spring-boot-starter-data-jpa`
- `spring-boot-starter-data-jpa-test`
- `spring-modulith-starter-jdbc`

Xóa `V2__modulith_event_publication.sql` và khối `spring.jpa` trong `application.yml`.

Thêm property phiên bản theo bảng ở Global Constraints. Thêm dependency `org.jspecify:jspecify`.

Thêm plugin:
- **`maven-enforcer-plugin`:** `requireJavaVersion` `[25,26)`, `requireMavenVersion` `[3.9.0,)`.
- **`spotless-maven-plugin`:** `<java><palantirJavaFormat><version>2.103.0</version></palantirJavaFormat><removeUnusedImports/></java>`, goal `check` ở phase `verify`.
- **`jacoco-maven-plugin`:** các goal `prepare-agent`, `report`, `check`. Rule cho `BUNDLE`, `includes` là `vn/oks/*/domain/**` và `vn/oks/*/application/**`, `LINE COVEREDRATIO` tối thiểu `0.80`.
- **`maven-compiler-plugin`:**
  - `annotationProcessorPaths`: `error_prone_core` 2.54.0, `nullaway` 0.14.4, `spring-boot-configuration-processor`.
  - `compilerArgs` dưới đây. Lưu ý `-Xplugin:ErrorProne …` phải là **một** phần tử `<arg>`:

```xml
<arg>-XDcompilePolicy=simple</arg>
<arg>--should-stop=ifError=FLOW</arg>
<arg>-Xplugin:ErrorProne -XepDisableWarningsInGeneratedCode -XepExcludedPaths:.*/target/generated-sources/.* -Xep:NullAway:ERROR -XepOpt:NullAway:OnlyNullMarked=true -XepOpt:NullAway:JSpecifyMode=true</arg>
```

- [ ] **Step 4: Tạo `.mvn/jvm.config`**

File có đúng 10 dòng `--add-exports` / `--add-opens` mà Error Prone yêu cầu cho `jdk.compiler`:
- `--add-exports` các package `api`, `file`, `main`, `model`, `parser`, `processing`, `tree`, `util`.
- `--add-opens` các package `code`, `comp`.

Mỗi dòng dạng `--add-exports jdk.compiler/com.sun.tools.javac.<pkg>=ALL-UNNAMED`.

- [ ] **Step 5: Thêm `@NullMarked` vào mọi `package-info.java`** (`shared`, `catalog`, `content`, `delivery`, `identity`, `media`, `migration`, `notification`, `quotation`, `search`). Tạo thêm `package-info.java` có `@NullMarked` cho `shared.runtime`.

- [ ] **Step 6: Tạo `scripts/mvnw-docker.sh`** (có quyền chạy)

Script chạy `./mvnw "$@"` trong `eclipse-temurin:25-jdk`:
- `--network host`.
- Mount `/var/run/docker.sock`.
- Mount thư mục gốc repo vào `/workspace`, workdir là `/workspace/apps/backend`.
- Mount `${HOME}/.m2` vào `/root/.m2`.
- Đặt `TESTCONTAINERS_HOST_OVERRIDE=localhost`.

Thư mục gốc repo lấy bằng `git rev-parse --show-toplevel`.

- [ ] **Step 7: Tạo `.editorconfig`**

- `root = true`, `charset = utf-8`, `end_of_line = lf`, `insert_final_newline = true`.
- `*.java`: 4 dấu cách.
- `*.{yml,yaml,json,ts,md,xml}`: 2 dấu cách.

- [ ] **Step 8: Format rồi build đầy đủ**

Run: `$MVN -q spotless:apply && $MVN verify`
Expected: `BUILD SUCCESS`, `OksApplicationTests` qua cả 4 test.

- [ ] **Step 9: Xác nhận các cổng chất lượng thật sự chặn build** (thử tạm rồi xóa, không commit)

1. Thêm file `src/main/java/vn/oks/shared/runtime/NullProbe.java` chứa `static int f(@Nullable String s) { return s.length(); }`, rồi chạy `$MVN -q compile`.
   Expected: FAIL, có thông báo `[NullAway] dereferenced expression s is @Nullable`.
2. Xóa file đó. Thêm hai dấu cách thừa vào `Roles.java`, rồi chạy `$MVN -q spotless:check`.
   Expected: FAIL. Hoàn tác thay đổi.

- [ ] **Step 10: Cập nhật README backend**

Mục "Lệnh build" gồm:
- Cài JDK 25 bằng SDKMAN: `sdk install java 25-tem`.
- Biến `$MVN`, script `mvnw-docker.sh`, lệnh `spotless:apply`.

- [ ] **Step 11: Commit**

```bash
git add -A apps/backend .editorconfig
git commit -m "build(backend): drop JPA and event registry, add enforcer, spotless, error prone, nullaway, jacoco"
```

---

### Task 2: Bố trí database: hai user, schema theo module, chế độ Flyway, timeout, compose cho dev

**Files:**
- Create:
  - `infra/postgres/init/01-roles.sql`
  - `apps/backend/src/main/resources/db/migration/platform/V2026_12_19_0900__platform_baseline.sql`
  - `apps/backend/src/main/resources/application-api.yml`
  - `apps/backend/src/main/resources/application-worker.yml`
  - `apps/backend/src/main/java/vn/oks/platform/package-info.java`
  - `apps/backend/src/main/java/vn/oks/platform/persistence/{package-info.java, OksFlywayProperties.java, FlywayModeConfiguration.java}`
  - `apps/backend/src/test/java/vn/oks/testsupport/TestContainers.java`
- Modify: `docker-compose.yml`, `application.yml`, `application-local.yml`, `TestcontainersConfiguration.java`, `TestOksApplication.java`.
- Delete: `db/migration/V1__extensions.sql`.
- Test:
  - `src/test/java/vn/oks/platform/persistence/DatabaseRolesTests.java`
  - `.../StatementTimeoutTests.java`
  - `.../FlywayModeTests.java`
  - `src/test/resources/db/flyway-mode-probe/V9999_01_01_0000__probe.sql` (`create table platform.flyway_mode_probe(id int);`)

**Interfaces:**
- Produces:
  - `record OksFlywayProperties(Mode mode)`, prefix `oks.platform.flyway`, `enum Mode { MIGRATE, VALIDATE }`, mặc định `VALIDATE`.
  - `FlywayModeConfiguration` cung cấp bean `FlywayMigrationStrategy`: `MIGRATE` gọi `flyway.migrate()`; `VALIDATE` gọi `flyway.validate()`.
  - `TestContainers.POSTGRES` (`PostgreSQLContainer`, database `oks`, đã chạy script tạo user) và `TestContainers.VALKEY` (`GenericContainer`, cổng 6379). Cả hai khởi động một lần cho cả JVM.
  - `TestcontainersConfiguration`: bean `DynamicPropertyRegistrar` đặt các property sau:
    - `spring.datasource.url`
    - `spring.datasource.username=oks_app`
    - `spring.datasource.password=oks_app`
    - `spring.flyway.user=oks_migrator`
    - `spring.flyway.password=oks_migrator`
    - `spring.data.redis.url`
    - `oks.platform.flyway.mode=migrate`
    - `management.tracing.export.enabled=false`
    - `management.otlp.metrics.export.enabled=false`
    - `jobrunr.dashboard.username=test`
    - `jobrunr.dashboard.password=test`

    Các property này cho phép test chạy mà không cần biến môi trường bắt buộc.

- [ ] **Step 1: Viết test quyền DB** (`DatabaseRolesTests`, `@SpringBootTest`, `@ActiveProfiles("api")`, `@Import(TestcontainersConfiguration.class)`)

```java
@Test void appRoleCannotCreateTables() {
    assertThatThrownBy(() -> jdbc.execute("create table platform.should_fail(id int)"))
        .hasMessageContaining("permission denied");
}
@Test void appRoleCanWriteTablesCreatedByMigrator() {
    asMigrator("create table platform.privilege_probe(id int primary key)");
    try {
        jdbc.update("insert into platform.privilege_probe values (1)");
        assertThat(jdbc.queryForObject("select count(*) from platform.privilege_probe", Integer.class)).isOne();
    } finally { asMigrator("drop table platform.privilege_probe"); }
}
@Test void foundationSchemasExist() {
    assertThat(jdbc.queryForList("select schema_name from information_schema.schemata", String.class))
        .contains("platform", "identity", "jobrunr");
}
@Test void flywayHistoryLivesInPlatformSchema() {
    assertThat(jdbc.queryForObject("select count(*) from platform.flyway_schema_history", Integer.class)).isPositive();
}
@Test void trigramExtensionInstalled() {
    assertThat(jdbc.queryForObject("select count(*) from pg_extension where extname = 'pg_trgm'", Integer.class)).isOne();
}
```

`asMigrator(String sql)` mở một kết nối JDBC riêng bằng `oks_migrator` tới `TestContainers.POSTGRES.getJdbcUrl()`.

- [ ] **Step 2: Viết `StatementTimeoutTests`**

Hai class lồng nhau, mỗi class có `@ActiveProfiles` riêng:
- `apiRoleUsesFiveSecondTimeout`: với profile `api`, `show statement_timeout` trả `"5s"`.
- `workerRoleUsesFiveMinuteTimeout`: với profile `worker`, trả `"5min"`.

- [ ] **Step 3: Viết `FlywayModeTests`** (không dùng Spring; dùng `Flyway.configure()` trên một database mới `flyway_mode_<uuid>` do superuser của container tạo, owner là `oks_migrator`)

- `migrateModeAppliesPendingMigrations`: chiến lược `MIGRATE` với locations là `classpath:db/migration` cộng `classpath:db/flyway-mode-probe`. Expected: bảng `platform.flyway_mode_probe` tồn tại.
- `validateModeFailsWhenSchemaIsBehind`: chạy migrate chỉ với `classpath:db/migration`, sau đó chạy chiến lược `VALIDATE` với cả hai locations. Expected: `assertThatThrownBy(...).isInstanceOf(FlywayValidateException.class)`.

Mọi cấu hình Flyway trong test đặt `defaultSchema("platform")`, `schemas("platform","identity","jobrunr")`, `placeholders(Map.of("app_role","oks_app"))`.

- [ ] **Step 4: Chạy ba test trên, xác nhận đang fail**

Run: `$MVN -q test -Dtest='DatabaseRolesTests,StatementTimeoutTests,FlywayModeTests'`
Expected: FAIL. Chưa có `TestContainers`, `OksFlywayProperties` và migration mới.

- [ ] **Step 5: Tạo `infra/postgres/init/01-roles.sql`**

```sql
-- Dev/test bootstrap: the migrator owns the database and every schema; the app role only gets DML.
CREATE ROLE oks_migrator LOGIN PASSWORD 'oks_migrator';
CREATE ROLE oks_app LOGIN PASSWORD 'oks_app';
ALTER DATABASE oks OWNER TO oks_migrator;
GRANT CONNECT ON DATABASE oks TO oks_app;
```

- [ ] **Step 6: Tạo migration baseline** `V2026_12_19_0900__platform_baseline.sql`

Migration này chạy dưới quyền `oks_migrator`:
- `CREATE EXTENSION IF NOT EXISTS pg_trgm`.
- Với mỗi schema `platform`, `identity`, `jobrunr`:
  - `GRANT USAGE ON SCHEMA <s> TO ${app_role}`.
  - `ALTER DEFAULT PRIVILEGES IN SCHEMA <s> GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO ${app_role}`.
  - `ALTER DEFAULT PRIVILEGES IN SCHEMA <s> GRANT USAGE, SELECT ON SEQUENCES TO ${app_role}`.
- `GRANT SELECT ON platform.flyway_schema_history TO ${app_role}`.

Xóa `V1__extensions.sql`.

- [ ] **Step 7: Cấu hình Flyway và datasource trong `application.yml`**

```yaml
spring:
  flyway:
    locations: classpath:db/migration
    default-schema: platform
    schemas: platform,identity,jobrunr
    placeholders:
      app_role: ${DB_APP_ROLE:oks_app}
oks:
  platform:
    flyway:
      mode: validate
```

- `application-api.yml`: `spring.datasource.hikari.data-source-properties.options: "-c statement_timeout=5s"`.
- `application-worker.yml`: giá trị tương ứng là `5min`.
- `application-local.yml`:
  - datasource `jdbc:postgresql://localhost:5434/oks`, user `oks_app/oks_app`.
  - `spring.flyway.user/password: oks_migrator`.
  - `oks.platform.flyway.mode: migrate`.
  - `spring.data.redis.url: redis://localhost:6380`.

- [ ] **Step 8: Viết `OksFlywayProperties` và `FlywayModeConfiguration`** (package `vn.oks.platform.persistence`). Tạo `platform/package-info.java` với `@ApplicationModule(displayName = "Platform")`, `@NullMarked`.

- [ ] **Step 9: Viết `TestContainers` và sửa `TestcontainersConfiguration` theo khối Interfaces**

- PostgreSQL: `.withDatabaseName("oks")`, `.withCopyFileToContainer(MountableFile.forHostPath("../../infra/postgres/init/01-roles.sql"), "/docker-entrypoint-initdb.d/01-roles.sql")`.
- Valkey: `new GenericContainer<>("valkey/valkey:9.2-alpine").withExposedPorts(6379)`.
- Hai container khởi động trong khối `static`.
- Bỏ `@ServiceConnection`.

- [ ] **Step 10: Sửa `docker-compose.yml`**

- **postgres:**
  - `POSTGRES_USER=postgres`, `POSTGRES_PASSWORD=postgres`, `POSTGRES_DB=oks`.
  - Mount `./infra/postgres/init:/docker-entrypoint-initdb.d:ro`.
  - Healthcheck `pg_isready -U postgres -d oks`.
- **valkey:** `valkey/valkey:9.2-alpine`, cổng `127.0.0.1:6380:6379`, healthcheck `valkey-cli ping`.
- **otel-lgtm:** `grafana/otel-lgtm:0.44.0`, cổng `127.0.0.1:3000:3000`, `127.0.0.1:4317:4317`, `127.0.0.1:4318:4318`.

- [ ] **Step 10b: Tự bật compose khi dev** (spec 13)

- Thêm dependency `org.springframework.boot:spring-boot-docker-compose`, `<optional>true</optional>`.
- `application-local.yml`:
  - `spring.docker.compose.file: ../../docker-compose.yml`
  - `spring.docker.compose.lifecycle-management: start-only`
- Gắn label `org.springframework.boot.ignore: "true"` cho service `postgres` và `valkey` trong compose. Nếu không, Boot sẽ tự tạo thông tin kết nối từ biến của container (superuser `postgres`) và bỏ qua user `oks_app`.
- Test mặc định đã bỏ qua compose (`spring.docker.compose.skip.in-tests=true`).

- [ ] **Step 11: Chạy test, xác nhận đã qua**

Run: `$MVN -q test -Dtest='DatabaseRolesTests,StatementTimeoutTests,FlywayModeTests,OksApplicationTests'`
Expected: PASS.

- [ ] **Step 12: Kiểm môi trường dev**

> **Cảnh báo:** `docker compose down -v` xóa volume `oks-pg-data` cũ (hiện chỉ có dữ liệu thử).

Run: `docker compose down -v && docker compose up -d --wait && docker compose exec postgres psql -U postgres -d oks -c '\du'`
Expected: thấy role `oks_migrator` và `oks_app`.

Sau đó chạy `$MVN spring-boot:run` (mặc định `local,api,worker`) rồi gọi `curl -s localhost:8081/actuator/health`.
Expected: `{"status":"UP"...}`.

- [ ] **Step 13: Commit**

```bash
git add -A docker-compose.yml infra apps/backend
git commit -m "feat(platform): per-module schemas, migrator/app DB roles, flyway modes, role statement timeouts"
```

---

### Task 3: jOOQ: sinh code, transaction, helper đồng bộ danh sách con, quy ước jOOQ

**Files:**
- Modify: `pom.xml`
  - Thêm `spring-boot-starter-jooq`, `spring-boot-starter-jooq-test` (test), `com.github.f4b6a3:uuid-creator`.
  - Thêm plugin `testcontainers-jooq-codegen-maven-plugin`.
- Create:
  - `src/main/java/vn/oks/jooq/package-info.java`
  - `src/main/java/vn/oks/platform/persistence/{JooqConfiguration.java, ChildRowsSynchronizer.java}`
  - `src/test/java/vn/oks/testsupport/FixtureTables.java`
- Modify: `platform/persistence/package-info.java` (thêm `@NamedInterface("persistence")`), README (mục "Quy ước jOOQ").
- Test:
  - `src/test/java/vn/oks/platform/persistence/JooqTransactionTests.java`
  - `.../ChildRowsSynchronizerTests.java`

**Interfaces:**
- Consumes: migration và user DB từ Task 2.
- Produces:
  - Code sinh ra trong package `vn.oks.jooq.<schema>`, ví dụ `vn.oks.jooq.platform.Platform`, nằm ở `target/generated-sources/jooq`.
  - Bean `DSLContext` dùng chung transaction của Spring, dialect `POSTGRES`.
  - `public final class ChildRowsSynchronizer { public static <R extends Record> void sync(DSLContext dsl, Table<R> table, Condition parentScope, List<? extends Field<?>> keyFields, Collection<? extends R> desired) }`
  - `FixtureTables.execAsMigrator(String sql)` (test).

- [ ] **Step 1: Cấu hình plugin sinh code trong `pom.xml`** (goal `generate`, phase `generate-sources`)

```xml
<configuration>
  <database><type>POSTGRES</type><containerImage>postgres:18-alpine</containerImage></database>
  <flyway>
    <locations>filesystem:src/main/resources/db/migration</locations>
    <defaultSchema>platform</defaultSchema>
    <schemas>platform,identity,jobrunr</schemas>
    <placeholders.app_role>oks_app</placeholders.app_role>
    <!-- The codegen container has no app role; create it so GRANT statements succeed. -->
    <initSql>DO $$ BEGIN CREATE ROLE oks_app; EXCEPTION WHEN duplicate_object THEN NULL; END $$;</initSql>
  </flyway>
  <jooq>
    <generator>
      <database>
        <name>org.jooq.meta.postgres.PostgresDatabase</name>
        <schemata><schema><inputSchema>platform</inputSchema></schema><schema><inputSchema>identity</inputSchema></schema></schemata>
        <excludes>flyway_schema_history</excludes>
      </database>
      <target><packageName>vn.oks.jooq</packageName><directory>target/generated-sources/jooq</directory></target>
    </generator>
  </jooq>
</configuration>
```

Plugin tự thêm thư mục này vào compile source root (đã kiểm: `addCompileSourceRoot`).

- [ ] **Step 2: Tạo `vn/oks/jooq/package-info.java`**

Gồm `@ApplicationModule(displayName = "Generated jOOQ", type = ApplicationModule.Type.OPEN)` và Javadoc: "Generated code; access is restricted per schema by ArchitectureTests."

**Không** đặt `@NullMarked` ở package này: code sinh ra nằm ngoài phạm vi NullAway, nhờ `OnlyNullMarked`.

- [ ] **Step 3: Chạy sinh code**

Run: `$MVN -q generate-sources && ls target/generated-sources/jooq/vn/oks/jooq/platform`
Expected: có `Platform.java`.

- [ ] **Step 4: Viết `JooqTransactionTests`** (`@SpringBootTest`, profile `api`)

```java
@BeforeAll static void table() { FixtureTables.execAsMigrator("create table if not exists platform.tx_probe(id int primary key)"); }
@Test void jooqWritesRollBackWithSpringTransaction() {
    assertThatThrownBy(() -> tx.executeWithoutResult(s -> {
        dsl.insertInto(table(name("platform", "tx_probe"))).set(field("id"), 1).execute();
        throw new IllegalStateException("rollback");
    })).isInstanceOf(IllegalStateException.class);
    assertThat(dsl.fetchCount(table(name("platform", "tx_probe")))).isZero();
}
@Test void jooqWritesCommitWithSpringTransaction() { /* same insert without throwing → count 1, then delete */ }
```

- [ ] **Step 5: Viết `ChildRowsSynchronizerTests`**

Bảng fixture: `platform.sync_probe(parent_id uuid, child_key text, label text, primary key (parent_id, child_key))`. Các test:

| Test | Kỳ vọng |
|---|---|
| `insertsNewChildren` | Danh sách mong muốn có `a`, `b` → bảng có đúng hai dòng |
| `updatesChangedChildren` | Đổi `label` của `a` → dòng `a` mang label mới |
| `deletesChildrenMissingFromDesiredSet` | Bỏ `b` khỏi danh sách → `b` bị xóa |
| `emptyDesiredSetDeletesAllChildrenOfParent` | Danh sách rỗng → parent không còn dòng con nào |
| `leavesOtherParentsUntouched` | Đồng bộ parent `P1` không đổi số dòng của `P2` |

- [ ] **Step 6: Chạy hai test, xác nhận đang fail**

Run: `$MVN -q test -Dtest='JooqTransactionTests,ChildRowsSynchronizerTests'`
Expected: FAIL. Chưa có `FixtureTables` và `ChildRowsSynchronizer`.

- [ ] **Step 7: Viết `JooqConfiguration`**

`DefaultConfigurationCustomizer` đặt `SQLDialect.POSTGRES` và `settings().withRenderSchema(true)`. Transaction dùng `SpringTransactionProvider` mặc định của Boot.

- [ ] **Step 8: Viết `ChildRowsSynchronizer.sync`**

Thuật toán, chạy trong transaction của người gọi:
1. Nếu `desired` rỗng: `delete from table where parentScope`.
2. Nếu không rỗng: `delete from table where parentScope and row(keyFields) not in (<các key của desired>)`.
3. Upsert theo lô:
   - `insertInto(table).set(record)`.
   - `onConflict(keyFields).doUpdate()`.
   - Gán mọi cột không thuộc key bằng `excluded(...)`.
   - Chạy tất cả bằng `dsl.batch(...)`.

Bảng con phải có unique constraint trên `keyFields`. Ghi rõ điều này trong Javadoc.

- [ ] **Step 9: Viết `FixtureTables.execAsMigrator`** (kết nối JDBC riêng bằng `oks_migrator`, giống helper ở Task 2; gom vào đây và sửa `DatabaseRolesTests` để dùng nó).

- [ ] **Step 10: Chạy test, xác nhận đã qua**

Run: `$MVN -q test -Dtest='JooqTransactionTests,ChildRowsSynchronizerTests,DatabaseRolesTests'`
Expected: PASS.

- [ ] **Step 11: Viết mục "Quy ước jOOQ" trong README backend**

Tối thiểu gồm các ý:
- Adapter ghi đặt ở `adapter/out/persistence`; truy vấn đọc ở `adapter/out/query`.
- Map record sang domain bằng hàm `toDomain` tĩnh trong adapter, không để domain biết record.
- Khóa lạc quan: `update ... set version = version + 1 where id = ? and version = ?`. `0` dòng bị ảnh hưởng thì ném `DomainException(PlatformErrorCode.PRECONDITION_FAILED)`.
- Lấy dữ liệu lồng nhau bằng `multiset(...)`; phân trang keyset bằng `seek(...)`.
- Danh sách con dùng `ChildRowsSynchronizer`.
- Cấm:
  - SQL dạng chuỗi khi không cần.
  - Truy cập `vn.oks.jooq.<schema khác>`.
  - Trả `Record` ra khỏi adapter.
- Thêm bảng thì viết migration rồi chạy lại `$MVN generate-sources`.

- [ ] **Step 12: Commit**

```bash
git add -A apps/backend
git commit -m "feat(platform): jOOQ codegen from real PostgreSQL, Spring transactions, child rows synchronizer"
```

---

### Task 4: Test kiến trúc (Modulith, jMolecules, ArchUnit)

**Files:**
- Modify: `pom.xml`
  - Import `org.jmolecules:jmolecules-bom` 2026.0.0.
  - Thêm `jmolecules-ddd` và `jmolecules-hexagonal-architecture` (compile).
  - Thêm `org.jmolecules.integrations:jmolecules-archunit` 1.6.0 và `com.tngtech.archunit:archunit-junit5` 1.5.1 (test).
- Modify: `src/test/java/vn/oks/ModularityTests.java`, README (mục "Cấu trúc module").
- Create:
  - `src/test/java/vn/oks/ArchitectureTests.java`
  - `src/test/java/vn/oks/ArchitectureRules.java`
  - `src/test/java/vn/oks/ArchitectureRulesSelfTests.java`
  - Fixture vi phạm trong `src/test/java/vn/oks/archfixture/` (`demo/domain/BadDomainService.java` import `org.springframework.stereotype.Service`; `demo/application/BadUseCase.java` import `vn.oks.archfixture.demo.adapter.out.persistence.Repo`; `demo/adapter/out/persistence/Repo.java`; `other/adapter/out/persistence/ForeignAccess.java` dùng `vn.oks.jooq.identity.Identity`).

**Interfaces:**
- Produces:
  - `final class ArchitectureRules` với các hằng `ArchRule`: `DOMAIN_IS_FRAMEWORK_FREE`, `APPLICATION_IS_ADAPTER_AND_FRAMEWORK_FREE`, `WEB_ADAPTERS_DO_NOT_USE_OUTBOUND_ADAPTERS`, `GENERATED_JOOQ_ONLY_IN_OWN_MODULE_OUTBOUND_ADAPTERS`, `NO_FIELD_INJECTION`.
  - Hằng `HEXAGONAL = JMoleculesArchitectureRules.ensureHexagonal()` và `DDD = JMoleculesDddRules.all()`.
  - Quy ước annotation ở package-info, mọi module áp dụng từ Task 14:
    - `domain` và `application`: `@org.jmolecules.architecture.hexagonal.Application`.
    - `application.command` và `application.query`: `@PrimaryPort`.
    - `application.port.out`: `@SecondaryPort`.
    - `adapter.in.*`: `@PrimaryAdapter`.
    - `adapter.out.*`: `@SecondaryAdapter`.

- [ ] **Step 1: Viết `ArchitectureRulesSelfTests`** (import các class trong `vn.oks.archfixture..`, kèm `vn.oks.jooq..` để có class sinh ra)

```java
@Test void domainRuleRejectsSpringInDomain() {
    assertThatThrownBy(() -> ArchitectureRules.DOMAIN_IS_FRAMEWORK_FREE.check(fixtures)).isInstanceOf(AssertionError.class);
}
@Test void applicationRuleRejectsAdapterDependency() { /* APPLICATION_IS_ADAPTER_AND_FRAMEWORK_FREE throws */ }
@Test void jooqRuleRejectsForeignSchemaAccess() { /* GENERATED_JOOQ_ONLY_IN_OWN_MODULE_OUTBOUND_ADAPTERS throws, message names ForeignAccess */ }
```

Đường dẫn trong fixture dùng `vn.oks.archfixture.<module>…`. Rule nhận diện module là segment thứ 3 của tên package, nên `archfixture` được tính là một "module" có module con. Rule lấy tên module từ segment ngay trước `.adapter.` / `.domain.` / `.application.`.

- [ ] **Step 2: Viết `ArchitectureTests`**

`@AnalyzeClasses(packages = "vn.oks", importOptions = ImportOption.DoNotIncludeTests.class)`, có một `@ArchTest` cho mỗi hằng của `ArchitectureRules` cộng `HEXAGONAL` và `DDD`. Mọi rule dùng `.allowEmptyShould(true)`, vì hiện chưa có domain.

- [ ] **Step 3: Chạy test, xác nhận đang fail**

Run: `$MVN -q test -Dtest='ArchitectureRulesSelfTests,ArchitectureTests'`
Expected: FAIL. Chưa có `ArchitectureRules`.

- [ ] **Step 4: Viết `ArchitectureRules`**

- **`DOMAIN_IS_FRAMEWORK_FREE`:** class trong `..domain..` không được phụ thuộc `org.springframework..`, `jakarta..`, `org.jooq..`, `tools.jackson..`, `com.fasterxml.jackson..`, `vn.oks.jooq..`.
- **`APPLICATION_IS_ADAPTER_AND_FRAMEWORK_FREE`:** class trong `..application..` không được phụ thuộc `..adapter..`, `org.jooq..`, `vn.oks.jooq..`, `org.springframework.web..`, `jakarta.servlet..`, `org.jobrunr..`.
- **`WEB_ADAPTERS_DO_NOT_USE_OUTBOUND_ADAPTERS`:** `..adapter.in..` không được phụ thuộc `..adapter.out..`.
- **`GENERATED_JOOQ_ONLY_IN_OWN_MODULE_OUTBOUND_ADAPTERS`:** viết `ArchCondition` riêng. Mỗi dependency tới `vn.oks.jooq.<schema>..` phải xuất phát từ:
  - package bắt đầu bằng `vn.oks.<schema>.adapter.out.`, hoặc
  - `vn.oks.platform.` khi `schema == "platform"`.
  
  Trong fixture, `<module>` là segment trước `.adapter.`.
- **`NO_FIELD_INJECTION`:** dùng `GeneralCodingRules.NO_CLASSES_SHOULD_USE_FIELD_INJECTION`.

- [ ] **Step 5: Sửa `ModularityTests`** (giữ nguyên `verify()` và `Documenter`; thêm assert `modules.getModuleByName("platform")` có mặt).

- [ ] **Step 6: Chạy test, xác nhận đã qua**

Run: `$MVN -q test -Dtest='ArchitectureRulesSelfTests,ArchitectureTests,ModularityTests'`
Expected: PASS.

- [ ] **Step 7: Viết mục "Cấu trúc module" trong README** (cây thư mục theo spec 5.2, bảng annotation ở khối Interfaces, các quy tắc ở spec 5.2).

- [ ] **Step 8: Commit**

```bash
git add -A apps/backend
git commit -m "test(arch): enforce hexagonal layering, framework-free domain and per-schema jOOQ access"
```

---

### Task 5: Quan sát hệ thống: OpenTelemetry, log ECS, readiness

**Files:**
- Modify: `pom.xml` (thêm `spring-boot-starter-opentelemetry`; giữ `micrometer-registry-prometheus`), `application.yml`, `application-local.yml`, `application-prod.yml`.
- Create:
  - `src/main/java/vn/oks/platform/observability/{package-info.java, TraceIds.java}`
  - `src/test/java/vn/oks/fixtures/LoggingFixtureController.java`
  - `src/test/resources/application-fixtures.yml`
- Test: `src/test/java/vn/oks/platform/observability/ObservabilityTests.java`.

**Interfaces:**
- Produces:
  - `@Component public class TraceIds { public Optional<String> current(); }`, đọc từ `io.micrometer.tracing.Tracer.currentSpan()`.
  - Fixture `GET /api/v1/_fixtures/log`: ghi log INFO `fixture-log`, trả `204`.

- [ ] **Step 1: Viết `ObservabilityTests`**

Cấu hình: `@SpringBootTest(webEnvironment = RANDOM_PORT)`, profiles `api,fixtures`, `@ExtendWith(OutputCaptureExtension.class)`, property `logging.structured.format.console=ecs`.

```java
@Test void requestLogsCarryTraceId(CapturedOutput out) {
    rest.get().uri("/api/v1/_fixtures/log").retrieve().toBodilessEntity();
    String line = out.getOut().lines().filter(l -> l.contains("fixture-log")).findFirst().orElseThrow();
    assertThat(line).containsPattern("\"trace\\.id\":\"[0-9a-f]{32}\"");
}
@Test void readinessIncludesDatabase() {
    // management port via @LocalManagementPort
    assertThat(managementGet("/actuator/health/readiness")).contains("\"db\"").contains("\"UP\"");
}
@Test void prometheusEndpointIsExposedOnManagementPort() { assertThat(managementGet("/actuator/prometheus")).contains("jvm_memory_used_bytes"); }
```

`application-fixtures.yml`: `management.server.port: 0`.

- [ ] **Step 2: Chạy test, xác nhận đang fail**

Run: `$MVN -q test -Dtest=ObservabilityTests`
Expected: FAIL. Chưa có tracing và fixture.

- [ ] **Step 3: Cấu hình**

`application.yml`:
- `management.tracing.sampling.probability: 0.1`
- `management.endpoint.health.group.readiness.include: readinessState,db`
- `management.endpoint.health.group.liveness.include: livenessState`

`application-local.yml`:
- `OTEL_TRACES_URL` mặc định `http://localhost:4318/v1/traces`.
- `OTEL_METRICS_URL` mặc định `http://localhost:4318/v1/metrics`.
- `sampling.probability: 1.0`.
- Log để dạng text.

`application-prod.yml`:
- Giữ `ecs`.
- `management.opentelemetry.tracing.export.otlp.endpoint: ${OTEL_TRACES_URL}`
- `management.otlp.metrics.export.url: ${OTEL_METRICS_URL}`

Placeholder của OTel không đặt trong `application.yml`, để profile khác `local`/`prod` không đòi biến môi trường.

- [ ] **Step 4: Viết `TraceIds` và `LoggingFixtureController`**

- [ ] **Step 5: Chạy test, xác nhận đã qua**

Run: `$MVN -q test -Dtest=ObservabilityTests`
Expected: PASS.

- [ ] **Step 6: Commit**

```bash
git add -A apps/backend
git commit -m "feat(platform): OpenTelemetry traces and metrics, ECS logs with trace ids, readiness groups"
```

---

### Task 6: Quy ước web: lỗi RFC 9457, phân trang, sắp xếp, tiền

**Files:**
- Create (`shared`, không dùng Spring):
  - `shared/error/{package-info.java, ErrorCode.java, DomainException.java, PlatformErrorCode.java}`
  - `shared/paging/{package-info.java, PageRequest.java, Page.java, CursorRequest.java, CursorPage.java, Cursor.java, SortOrder.java, SortSpec.java}`
  - `shared/money/{package-info.java, Money.java}`
- Create (`platform`):
  - `platform/web/{package-info.java (@NamedInterface("web")), ProblemDetailsAdvice.java, ProblemResponses.java, JacksonConfiguration.java}`
- Create (fixture): `src/test/java/vn/oks/fixtures/ErrorFixtureController.java`.
- Test:
  - `shared/paging/{SortSpecTests, CursorTests, PageRequestTests}.java`
  - `shared/money/MoneyTests.java`
  - `platform/web/{ProblemDetailsTests, MoneyJsonTests}.java`

**Interfaces:**
- Produces:
  - `public interface ErrorCode { String code(); int httpStatus(); String title(); }`
  - `public class DomainException extends RuntimeException { public DomainException(ErrorCode code, String detail); public ErrorCode errorCode(); }`
  - `public enum PlatformErrorCode implements ErrorCode`:

    | Hằng | `code` | HTTP |
    |---|---|---|
    | `VALIDATION_FAILED` | `platform.validation-failed` | 400 |
    | `MALFORMED_REQUEST` | `platform.malformed-request` | 400 |
    | `INVALID_PAGING` | `platform.invalid-paging` | 400 |
    | `INVALID_CURSOR` | `platform.invalid-cursor` | 400 |
    | `INVALID_SORT` | `platform.invalid-sort` | 400 |
    | `UNAUTHENTICATED` | `platform.unauthenticated` | 401 |
    | `FORBIDDEN` | `platform.forbidden` | 403 |
    | `NOT_FOUND` | `platform.not-found` | 404 |
    | `CONFLICT` | `platform.conflict` | 409 |
    | `PRECONDITION_FAILED` | `platform.precondition-failed` | 412 |
    | `IDEMPOTENCY_KEY_REUSED` | `platform.idempotency-key-reused` | 422 |
    | `PRECONDITION_REQUIRED` | `platform.precondition-required` | 428 |
    | `IDEMPOTENCY_KEY_MISSING` | `platform.idempotency-key-missing` | 400 |
    | `RATE_LIMITED` | `platform.rate-limited` | 429 |
    | `INTERNAL_ERROR` | `platform.internal-error` | 500 |
    | `SERVICE_UNAVAILABLE` | `platform.service-unavailable` | 503 |

  - `public record PageRequest(int page, int size)`: kiểm `page >= 1` và `1 <= size <= 100` trong constructor, sai thì ném `DomainException(INVALID_PAGING)`. Có hằng `MAX_SIZE = 100`.
  - `public record Page<T>(List<T> items, int page, int size, long totalItems) { public int totalPages(); }` (làm tròn lên; `0` khi `totalItems == 0`).
  - `public record CursorRequest(@Nullable String cursor, int size)`
  - `public record CursorPage<T>(List<T> items, @Nullable String nextCursor, boolean hasMore)`
  - `public final class Cursor { public static String encode(List<String> values); public static List<String> decode(String cursor); }`: base64url không padding; các giá trị nối bằng ký tự `\u001F`; giải mã lỗi thì ném `INVALID_CURSOR`.
  - `public record SortOrder(String property, Direction direction) { public enum Direction { ASC, DESC } }`
  - `public final class SortSpec { public static List<SortOrder> parse(@Nullable String raw, Set<String> allowed); }`
  - `public record Money(BigDecimal amount, String currency)`: `currency` gồm đúng 3 chữ hoa; `amount` không âm.
  - `@Component public class ProblemResponses { public void write(HttpServletResponse res, ErrorCode code, String detail, @Nullable String instance) throws IOException; }`. Filter và handler bảo mật dùng class này.
  - Thân response lỗi có các trường: `type`, `title`, `status`, `detail`, `instance`, `code`, `traceId` (bỏ qua khi không có), `errors` (chỉ khi lỗi validation; mỗi phần tử gồm `field`, `code`, `message`).

- [ ] **Step 1: Viết unit test cho `shared`**

```java
// SortSpecTests
assertThat(SortSpec.parse("-updatedAt,name", Set.of("updatedAt", "name")))
    .containsExactly(new SortOrder("updatedAt", DESC), new SortOrder("name", ASC));
assertThat(SortSpec.parse(null, Set.of("name"))).isEmpty();
assertThat(SortSpec.parse("  ", Set.of("name"))).isEmpty();
assertThatThrownBy(() -> SortSpec.parse("price", Set.of("name")))
    .isInstanceOf(DomainException.class)
    .extracting(e -> ((DomainException) e).errorCode()).isEqualTo(PlatformErrorCode.INVALID_SORT);
// CursorTests
List<String> v = List.of("2026-12-19T03:28:51Z", "01937f8e-6d2a-7c3b-9a10-2f4e5d6c7b8a");
assertThat(Cursor.decode(Cursor.encode(v))).isEqualTo(v);
assertThatThrownBy(() -> Cursor.decode("%%%")).extracting("errorCode").isEqualTo(PlatformErrorCode.INVALID_CURSOR);
// PageRequestTests: new PageRequest(0, 24) and new PageRequest(1, 101) throw INVALID_PAGING;
// new Page<>(List.of(), 1, 24, 49).totalPages() == 3; totalItems 0 → 0
// MoneyTests: new Money(new BigDecimal("-1"), "VND") throws IllegalArgumentException; new Money(ONE, "vnd") throws
```

- [ ] **Step 2: Viết `ProblemDetailsTests`** (`@SpringBootTest` + `@AutoConfigureMockMvc`, profiles `api,fixtures`)

Fixture endpoint:
- `GET /api/v1/_fixtures/errors/domain`: ném `DomainException(PlatformErrorCode.CONFLICT, "Fixture conflict")`.
- `POST /api/v1/admin/_fixtures/errors/validate`: nhận body `{"name": @NotBlank}`. Dùng đường dẫn admin để test chạy được với cả chain cũ lẫn chain mới (Task 8).
- `GET /api/v1/_fixtures/errors/boom`: ném `IllegalStateException("secret internals")`.

Các test:

```java
@Test void domainExceptionBecomesProblem() {
    mvc.perform(get("/api/v1/_fixtures/errors/domain"))
       .andExpect(status().isConflict())
       .andExpect(content().contentType("application/problem+json"))
       .andExpect(header().string("Cache-Control", "no-store"))
       .andExpect(jsonPath("$.type").value("urn:oks:error:platform.conflict"))
       .andExpect(jsonPath("$.code").value("platform.conflict"))
       .andExpect(jsonPath("$.detail").value("Fixture conflict"))
       .andExpect(jsonPath("$.instance").value("/api/v1/_fixtures/errors/domain"))
       .andExpect(jsonPath("$.traceId").value(matchesPattern("[0-9a-f]{32}")));
}
@Test void validationErrorsListFields()   // 400, code platform.validation-failed, errors[0].field=name, errors[0].code=NotBlank
@Test void malformedJsonIsBadRequest()    // body "{" → 400 platform.malformed-request
@Test void unexpectedErrorsHideInternals() // 500 platform.internal-error, detail "An unexpected error occurred.", body không chứa "secret internals"
@Test void unknownRouteIsProblem404()     // GET /api/v1/_fixtures/nope → 404 platform.not-found
```

Test validation và test JSON sai định dạng gửi kèm `.with(csrf()).with(user("t"))`.

- [ ] **Step 3: Viết `MoneyJsonTests`**

`JsonMapper` của context serialize `new Money(new BigDecimal("1250000"), "VND")` ra `{"amount":"1250000","currency":"VND"}`, và deserialize lại ra object bằng.

- [ ] **Step 4: Chạy test, xác nhận đang fail**

Run: `$MVN -q test -Dtest='SortSpecTests,CursorTests,PageRequestTests,MoneyTests,ProblemDetailsTests,MoneyJsonTests'`
Expected: FAIL.

- [ ] **Step 5: Viết code trong `shared` theo khối Interfaces**

- [ ] **Step 6: Viết code trong `platform/web`**

- **`ProblemDetailsAdvice`** (`@RestControllerAdvice`, kế thừa `ResponseEntityExceptionHandler`):
  - Map `DomainException`, `MethodArgumentNotValidException`, `HttpMessageNotReadableException`, `NoResourceFoundException` và `Exception`.
  - Gắn `traceId` lấy từ `TraceIds`, và `no-store`.
  - Với lỗi 500, ghi log `ERROR` kèm stack trace.
- **`JacksonConfiguration`:** module Jackson 3 có serializer/deserializer cho `Money`; `amount` ghi bằng `toPlainString()`.

- [ ] **Step 7: Chạy test, xác nhận đã qua**

Run: như Step 4.
Expected: PASS.

- [ ] **Step 8: Commit**

```bash
git add -A apps/backend
git commit -m "feat(platform): RFC 9457 problem responses, paging/sort/cursor types, money JSON"
```

---

### Task 7: Cache HTTP và khóa lạc quan qua `ETag`/`If-Match`

**Files:**
- Create:
  - `platform/web/http/{package-info.java (@NamedInterface("web-http")), IfMatch.java, IfMatchArgumentResolver.java, ETags.java, CacheControlInterceptor.java, WebHttpConfiguration.java}`
  - `src/test/java/vn/oks/fixtures/VersionedFixtureController.java`
- Test: `platform/web/http/{IfMatchParsingTests, ConditionalRequestsTests}.java`.

**Interfaces:**
- Produces:
  - `public record IfMatch(long version)`. Resolver cho tham số controller đọc header `If-Match`:
    - Không có header, hoặc giá trị là `*`: ném `PRECONDITION_REQUIRED`.
    - Không khớp mẫu `^"(\d+)"$` (ví dụ ETag yếu `W/"3"`): ném `PRECONDITION_FAILED`.
  - `public final class ETags`:
    - `public static String of(long version)` trả `"\"" + version + "\""`.
    - `public static <T> ResponseEntity<T> versioned(T body, long version)`: `200`, kèm `ETag`.
    - `public static <T> ResponseEntity<T> conditional(WebRequest request, String etag, Supplier<T> body)`: trả `304` khi `request.checkNotModified(etag)`.
  - `CacheControlInterceptor`:
    - `/api/v1/admin/**` và `/api/v1/auth/**`: `no-store`.
    - `GET /api/v1/**` khác: `public, max-age=60`, chỉ khi controller chưa tự đặt `Cache-Control`.
  - Fixture:
    - `GET /api/v1/admin/_fixtures/versioned/{id}`: version hiện tại 3.
    - `PUT /api/v1/admin/_fixtures/versioned/{id}`: nhận `IfMatch`; version khác 3 thì ném `PRECONDITION_FAILED`; khớp thì trả `ETags.versioned(body, 4)`.
    - `GET /api/v1/_fixtures/public-versioned`: `ETags.conditional(req, ETags.of(7), ...)`.

- [ ] **Step 1: Viết `IfMatchParsingTests`** (unit test cho hàm phân tích, tách khỏi resolver)

- `"\"12\""` → 12
- `null` → `PRECONDITION_REQUIRED`
- `"*"` → `PRECONDITION_REQUIRED`
- `"W/\"12\""` → `PRECONDITION_FAILED`
- `"abc"` → `PRECONDITION_FAILED`

- [ ] **Step 2: Viết `ConditionalRequestsTests`** (MockMvc, profiles `api,fixtures`, `@WithMockUser`, `.with(csrf())`)

| Test | Kỳ vọng |
|---|---|
| `getReturnsStrongEtag` | header `ETag` = `"3"` |
| `putWithoutIfMatchReturns428` | 428, code `platform.precondition-required` |
| `putWithStaleIfMatchReturns412` | `If-Match: "2"` → 412 |
| `putWithCurrentIfMatchReturnsNewEtag` | `"3"` → 200, `ETag` `"4"` |
| `weakIfMatchIsRejected` | 412 |
| `adminResponsesAreNoStore` | header `Cache-Control` = `no-store` |
| `publicGetHasEtagAndPublicCacheControl` | `ETag` `"7"`, `Cache-Control` = `public, max-age=60` |
| `publicGetWithMatchingIfNoneMatchReturns304` | 304 |

- [ ] **Step 3: Chạy test, xác nhận đang fail**

Run: `$MVN -q test -Dtest='IfMatchParsingTests,ConditionalRequestsTests'`
Expected: FAIL.

- [ ] **Step 4: Viết code theo khối Interfaces.** `WebHttpConfiguration` đăng ký resolver và interceptor qua `WebMvcConfigurer`.

- [ ] **Step 5: Chạy test, xác nhận đã qua**

Run: như Step 3.
Expected: PASS.

- [ ] **Step 6: Commit**

```bash
git add -A apps/backend
git commit -m "feat(platform): ETag/If-Match optimistic locking and HTTP cache headers"
```

---

### Task 8: Các chain bảo mật, session trên Valkey, CSRF, endpoint công khai do module đăng ký

**Files:**
- Modify: `pom.xml` (thêm `spring-boot-starter-data-redis`, `spring-boot-starter-session-data-redis`), `application.yml`, `application-local.yml`, `application-prod.yml`, `OksApplicationTests` (chỉ giữ test context khởi động được).
- Delete: `identity/SecurityConfiguration.java`.
- Create:
  - `shared/web/{package-info.java, PublicEndpointContributor.java}`
  - `platform/security/{package-info.java, PublicWebSecurityConfiguration.java, ProblemAuthenticationEntryPoint.java, ProblemAccessDeniedHandler.java}`
  - `identity/adapter/in/web/security/{package-info.java, AuthWebSecurityConfiguration.java}`
  - Fixture: `src/test/java/vn/oks/fixtures/{PublicSubmitFixtureController.java, FixturePublicEndpoints.java}`
- Test: `platform/security/WebSecurityTests.java`.

**Interfaces:**
- Produces:
  - `public interface PublicEndpointContributor { List<String> publicPostPatterns(); }` (shared, kiểu thuần). Module nào có `POST` công khai (ví dụ RFQ) thì cung cấp một bean cài đặt interface này.
  - Chain `@Order(1)` trong `AuthWebSecurityConfiguration`:
    - `securityMatcher("/api/v1/auth/**", "/api/v1/admin/**")`, `csrf.spa()`.
    - `permitAll` cho `GET /api/v1/auth/csrf` và `POST /api/v1/auth/login`.
    - Phần còn lại `authenticated()`.
    - Tắt `httpBasic`, `formLogin`, `logout`.
    - Lỗi trả qua `ProblemAuthenticationEntryPoint` (401, `platform.unauthenticated`) và `ProblemAccessDeniedHandler` (403, `platform.forbidden`).
    - Bật `@EnableMethodSecurity`.
  - Chain `@Order(2)`, công khai:
    - `securityMatcher("/api/v1/**")`, session `STATELESS`, tắt CSRF, `requestCache` không lưu.
    - `GET` → `permitAll`; `POST` theo danh sách từ mọi `PublicEndpointContributor` → `permitAll`; còn lại `denyAll`.
  - Chain `@Order(3)`: `EndpointRequest.toAnyEndpoint()` → `permitAll` (cổng nội bộ).
  - Chain `@Order(4)`: `/v3/api-docs/**`, `/swagger-ui/**`, `/swagger-ui.html`, `/error` → `permitAll`; còn lại `denyAll`.
  - Fixture: `POST /api/v1/_fixtures/public-submit` trả 204; `FixturePublicEndpoints` đăng ký `/api/v1/_fixtures/**`.

- [ ] **Step 1: Viết `WebSecurityTests`** (MockMvc, profiles `api,fixtures`)

```java
@Test void unauthenticatedAdminRequestReturns401Problem() {
    mvc.perform(get("/api/v1/admin/_fixtures/versioned/1"))
       .andExpect(status().isUnauthorized())
       .andExpect(content().contentType("application/problem+json"))
       .andExpect(jsonPath("$.code").value("platform.unauthenticated"));
}
@Test @WithMockUser void adminWriteWithoutCsrfIsForbidden()      // PUT .../versioned/1 with If-Match, no csrf → 403 platform.forbidden
@Test void unknownPublicPostIsDenied()                            // POST /api/v1/nothing → 403
@Test void contributedPublicPostIsPermitted()                     // POST /api/v1/_fixtures/public-submit → 204
@Test void publicChainCreatesNoSession()                          // GET /api/v1/_fixtures/public-versioned → request.getSession(false) == null
@Test void apiDocsAreAvailableOutsideProd()                       // GET /v3/api-docs → 200
@Test void indexedSessionRepositoryIsActive()                     // context has FindByIndexNameSessionRepository bean
```

- [ ] **Step 2: Chạy test, xác nhận đang fail**

Run: `$MVN -q test -Dtest=WebSecurityTests`
Expected: FAIL.

- [ ] **Step 3: Cấu hình session và Valkey trong `application.yml`**

```yaml
spring:
  data:
    redis:
      url: ${VALKEY_URL}
  session:
    timeout: ${oks.identity.session.idle-timeout}
    data:
      redis:
        repository-type: indexed
        namespace: oks:session
server:
  servlet:
    session:
      cookie:
        name: OKS_SESSION
        http-only: true
        same-site: lax
oks:
  identity:
    session:
      idle-timeout: 2h
management:
  endpoint:
    health:
      group:
        readiness:
          include: readinessState,db,redis
```

Thêm vào `application-prod.yml`: `server.servlet.session.cookie.secure: true`.

- [ ] **Step 4: Viết các class theo khối Interfaces.** Xóa `identity/SecurityConfiguration.java`.

- [ ] **Step 5: Chạy toàn bộ test**

Run: `$MVN -q test`
Expected: PASS, kể cả `ArchitectureTests`.

Package `identity.adapter.in.web.security` cần `package-info` có `@PrimaryAdapter`.

- [ ] **Step 6: Commit**

```bash
git add -A apps/backend
git commit -m "feat(security): split auth/admin, public, actuator and docs chains with Valkey-backed sessions"
```

---

### Task 9: Chống gửi trùng (idempotency)

**Files:**
- Modify: `pom.xml` (thêm `spring-boot-starter-aspectj`).
- Create:
  - Migration `db/migration/platform/V2026_12_19_0910__platform_idempotency_keys.sql`
  - `platform/idempotency/{package-info.java (@NamedInterface("idempotency")), Idempotent.java, IdempotencyAspect.java, IdempotencyStore.java, IdempotencyProperties.java, StoredResponse.java, RequestFingerprint.java}`
  - Fixture: `src/test/java/vn/oks/fixtures/IdempotentEchoFixtureController.java`
- Test: `platform/idempotency/{RequestFingerprintTests, IdempotencyTests, ConcurrentIdempotencyTests}.java`.

**Interfaces:**
- Consumes: `DomainException`, `PlatformErrorCode` (Task 6); jOOQ code sinh ra cho `platform.idempotency_keys` (Task 3).
- Produces:
  - `@Target(METHOD) @Retention(RUNTIME) public @interface Idempotent {}`. Chỉ dùng trên method controller trả về `ResponseEntity<?>`.
  - Bảng:
    ```sql
    platform.idempotency_keys(
      key uuid, scope text, request_hash text not null,
      response_status int, response_body text, response_location text,
      created_at timestamptz not null, expires_at timestamptz not null,
      primary key (scope, key))
    ```
    cộng index `idx_idempotency_keys_expires_at`.
  - `record IdempotencyProperties(Duration ttl)`, prefix `oks.platform.idempotency`, mặc định `24h`.
  - `record StoredResponse(int status, String body, @Nullable String location)`
  - `class IdempotencyStore`:
    - `Optional<StoredResponse> claimOrReplay(UUID key, String scope, String requestHash, Instant expiresAt)`: trả rỗng nghĩa là vừa giành được key; ném `IDEMPOTENCY_KEY_REUSED` khi hash khác.
    - `void complete(UUID key, String scope, StoredResponse response)`
    - `int deleteExpired(Instant now)`
  - `final class RequestFingerprint { static String sha256Hex(byte[] canonicalJson); }`
  - Scope có dạng `"<METHOD> <best-matching-pattern>|<principal name or client IP>"`.
  - Metric `oks.idempotency.replayed` (counter).
  - Fixture:
    - `POST /api/v1/_fixtures/idempotent-echo`, body `{"name": "..."}`, có `@Idempotent`.
    - Ghi vào `platform.idempotency_probe(id uuid primary key, name text)`, trả `201`, `Location: /api/v1/_fixtures/idempotent-echo/{id}`, body `{"id","name"}`.
    - `name == "fail"` thì ném `DomainException(CONFLICT)`.
    - Có property `fixtures.echo.delay` (mặc định `0ms`) để giữ transaction lâu hơn.

- [ ] **Step 1: Viết `RequestFingerprintTests`**

- Cùng một JSON thì cùng hash.
- Kết quả là 64 ký tự hex.
- JSON khác thì hash khác.

- [ ] **Step 2: Viết `IdempotencyTests`** (MockMvc, profiles `api,fixtures`)

```java
@Test void missingKeyReturns400()          // code platform.idempotency-key-missing
@Test void nonUuidKeyReturns400()          // Idempotency-Key: abc → platform.idempotency-key-missing
@Test void replayReturnsSameResponseWithReplayedHeader() {
    var first = post(key, "{\"name\":\"a\"}");    // 201
    var second = post(key, "{\"name\":\"a\"}");
    assertThat(second.status()).isEqualTo(201);
    assertThat(second.body()).isEqualTo(first.body());
    assertThat(second.header("Location")).isEqualTo(first.header("Location"));
    assertThat(second.header("Idempotent-Replayed")).isEqualTo("true");
    assertThat(probeCount()).isOne();
}
@Test void sameKeyDifferentBodyReturns422()          // platform.idempotency-key-reused
@Test void failedRequestReleasesKey()                 // name "fail" → 409; same key, name "ok" → 201
@Test void keysAreScopedPerCaller()                   // same key from two client IPs (with(remoteAddr)) → two records
@Test void replayCounterIsIncremented()               // meterRegistry.counter("oks.idempotency.replayed").count() == 1 after one replay
```

- [ ] **Step 3: Viết `ConcurrentIdempotencyTests`** (`RANDOM_PORT`, `fixtures.echo.delay=500ms`)

`concurrentDuplicatesCreateOneRecord`: hai luồng gửi đồng thời cùng key, cùng body bằng `RestClient`.
Expected: cả hai nhận `201` với cùng `id`, và `probeCount() == 1`.

- [ ] **Step 4: Chạy test, xác nhận đang fail**

Run: `$MVN -q test -Dtest='RequestFingerprintTests,IdempotencyTests,ConcurrentIdempotencyTests'`
Expected: FAIL.

- [ ] **Step 5: Viết migration, chạy `$MVN -q generate-sources`, rồi viết các class theo khối Interfaces**

Thuật toán của `IdempotencyAspect` (`@Around("@annotation(Idempotent)")`):
1. Đọc và kiểm header `Idempotency-Key` (phải là UUID).
2. Tính `requestHash` bằng SHA-256 của JSON canonical (`JsonMapper`) từ tham số `@RequestBody` (rỗng thì là chuỗi `""`).
3. Mở `TransactionTemplate` (`REQUIRED`).
4. `claimOrReplay`:
   - Trả về response đã lưu: dựng `ResponseEntity` với status, body (`application/json`), `Location` và header `Idempotent-Replayed: true`; tăng counter.
   - Không có: chạy `proceed()`, serialize body bằng `JsonMapper`, gọi `complete(...)`, trả response gốc.
5. Có exception thì transaction rollback, nên key được giải phóng.

`claimOrReplay` dùng `insert ... on conflict do nothing returning key`. Nếu không có dòng nào trả về thì `select` dòng hiện có; câu này chạy sau khi transaction kia đã commit, vì `INSERT … ON CONFLICT` phải chờ transaction đó.

- [ ] **Step 6: Chạy test, xác nhận đã qua**

Run: như Step 4.
Expected: PASS.

- [ ] **Step 7: Commit**

```bash
git add -A apps/backend
git commit -m "feat(platform): idempotency keys stored in the business transaction with replay and reuse detection"
```

---

### Task 10: Việc nền với JobRunr: tạo job trong cùng transaction, chỉ `worker` chạy job

**Files:**
- Modify:
  - `pom.xml` (thêm `org.jobrunr:jobrunr-spring-boot-4-starter` 9.1.1, `org.springframework.modulith:spring-modulith-events-jobrunr`, `org.awaitility:awaitility` (test)).
  - `application.yml`, `application-worker.yml`, `application-local.yml`.
- Create:
  - Migration `db/migration/jobrunr/V2026_12_19_0920__jobrunr_9_1_1_schema.sql` (sinh ở Step 5)
  - `shared/jobs/{package-info.java, BackgroundJob.java, BackgroundJobHandler.java, BackgroundJobs.java}`
  - `platform/jobs/{package-info.java, JobRunrBackgroundJobs.java, DispatchJobRequest.java, DispatchJobRequestHandler.java, StorageProviderDatabaseInitializationDetector.java, RecurringJobsRegistrar.java}`
  - `src/main/resources/META-INF/spring.factories`
  - `platform/idempotency/{IdempotencyCleanupJob.java, IdempotencyCleanupJobHandler.java}`
  - Fixture: `src/test/java/vn/oks/fixtures/{ProbeJob.java, ProbeJobHandler.java, ProbeJobService.java}`
- Test: `platform/jobs/{TransactionalEnqueueTests, ApiRoleDoesNotProcessJobsTests}.java`, `platform/idempotency/IdempotencyCleanupJobHandlerTests.java`.

**Interfaces:**
- Consumes: `IdempotencyStore.deleteExpired` (Task 9).
- Produces:
  - `public interface BackgroundJob {}`: marker; job là record có thể serialize thành JSON.
  - `public interface BackgroundJobHandler<T extends BackgroundJob> { Class<T> jobType(); void handle(T job) throws Exception; }`
  - `public interface BackgroundJobs { void enqueue(BackgroundJob job); void scheduleRecurring(String id, String cron, BackgroundJob job); }`
  - `record DispatchJobRequest(String jobType, String payload) implements JobRequest`; handler class là `DispatchJobRequestHandler`. Handler tìm `BackgroundJobHandler` theo `jobType` (tên đầy đủ của class), deserialize `payload` bằng `JsonMapper`, rồi gọi `handle`.
  - `JobRunrBackgroundJobs` gọi `JobRequestScheduler.create(aJob().withName(<simple name>).withJobRequest(new DispatchJobRequest(...)))` và `scheduleRecurrently(id, cron, request)`.
  - `RecurringJobsRegistrar` (`@WorkerRole`, `ApplicationRunner`) đăng ký `platform.idempotency-cleanup` với cron `0 * * * *` (mỗi giờ) và job `new IdempotencyCleanupJob()`.
  - `StorageProviderDatabaseInitializationDetector implements DependsOnDatabaseInitializationDetector`: trả về tên các bean kiểu `org.jobrunr.storage.StorageProvider`. Đăng ký trong `spring.factories` với key `org.springframework.boot.sql.init.dependency.DependsOnDatabaseInitializationDetector`.
  - Fixture:
    - `record ProbeJob(String marker) implements BackgroundJob`.
    - Handler ghi `marker` vào `platform.job_probe(marker text primary key)` bằng `on conflict do nothing` (idempotent).
    - `ProbeJobService.enqueueAndCommit(marker)` và `enqueueAndRollback(marker)`, cả hai `@Transactional`; bản rollback ném exception sau khi đã enqueue.

- [ ] **Step 1: Viết `TransactionalEnqueueTests`** (profiles `api,worker,fixtures`, `jobrunr.background-job-server.poll-interval-in-seconds=5`)

```java
@Test void committedEnqueueIsProcessedByWorker() {
    service.enqueueAndCommit("commit-1");
    await().atMost(Duration.ofSeconds(30)).until(() -> probeExists("commit-1"));
}
@Test void rolledBackEnqueueLeavesNoJob() {
    assertThatThrownBy(() -> service.enqueueAndRollback("rollback-1")).isInstanceOf(IllegalStateException.class);
    assertThat(jdbc.queryForObject("select count(*) from jobrunr.jobrunr_jobs where jobasjson like '%rollback-1%'", Integer.class)).isZero();
}
@Test void recurringCleanupIsRegistered() {
    assertThat(jdbc.queryForObject("select count(*) from jobrunr.jobrunr_recurring_jobs where id = 'platform.idempotency-cleanup'", Integer.class)).isOne();
}
```

Test thứ hai là bằng chứng chính cho việc `spring-modulith-events-jobrunr` 2.2.0 chạy đúng với JobRunr 9.1.1.

- [ ] **Step 2: Viết `ApiRoleDoesNotProcessJobsTests`** (chỉ profile `api,fixtures`)

`apiOnlyProcessDoesNotRunJobs`: gọi `enqueueAndCommit("api-only")`, chờ 10 giây.
Expected: job vẫn ở trạng thái `ENQUEUED` (`select state from jobrunr.jobrunr_jobs …`), `probeExists` là `false`.

- [ ] **Step 3: Viết `IdempotencyCleanupJobHandlerTests`**

Chèn 2 key: một hết hạn từ hôm qua, một hết hạn ngày mai. Gọi `handler.handle(new IdempotencyCleanupJob())`.
Expected: chỉ còn key ngày mai.

- [ ] **Step 4: Chạy test, xác nhận đang fail**

Run: `$MVN -q test -Dtest='TransactionalEnqueueTests,ApiRoleDoesNotProcessJobsTests,IdempotencyCleanupJobHandlerTests'`
Expected: FAIL.

- [ ] **Step 5: Sinh DDL của JobRunr thành migration Flyway**

Run (trong `apps/backend`; nếu máy không có JDK 25 thì chạy trong container `eclipse-temurin:25-jdk`):
```bash
$MVN -q dependency:build-classpath -Dmdep.outputFile=target/cp.txt
mkdir -p target/jobrunr-ddl && (cd target/jobrunr-ddl && java -cp "$(cat ../cp.txt)" org.jobrunr.storage.sql.common.DatabaseSqlMigrationFileProvider postgres jobrunr.)
ls target/jobrunr-ddl
```

Expected: các file `v000__…sql` đến `v017__…sql` cho PostgreSQL, tên bảng có tiền tố `jobrunr.`.

Ghép các file theo thứ tự tên vào `V2026_12_19_0920__jobrunr_9_1_1_schema.sql`, với dòng đầu là comment ghi rõ lệnh sinh và phiên bản JobRunr.

- [ ] **Step 6: Cấu hình JobRunr**

`application.yml`:
```yaml
jobrunr:
  database:
    skip-create: true
    table-prefix: jobrunr.
  jobs:
    metrics:
      enabled: true
  miscellaneous:
    allow-anonymous-data-usage: false
```

`application-worker.yml`: `jobrunr.background-job-server.enabled: true`, `jobrunr.dashboard.enabled: true`, `username/password: ${JOBRUNR_DASHBOARD_USERNAME}/${JOBRUNR_DASHBOARD_PASSWORD}`.

`application-local.yml`: dashboard `admin/admin`.

Không bật `spring.modulith.events.externalization.mode`.

- [ ] **Step 7: Viết các class theo khối Interfaces.** `platform/jobs` là package nội bộ; module khác chỉ dùng các type trong `shared/jobs`.

- [ ] **Step 8: Chạy test, xác nhận đã qua**

Run: như Step 4.
Expected: PASS.

**Nếu `rolledBackEnqueueLeavesNoJob` fail**, xử lý theo spec mục 9, lần lượt:
1. Ghim `jobrunr.version` về `9.0.4` rồi chạy lại.
2. Nếu vẫn fail: viết `platform/jobs/TransactionAwareJobRunrDataSource` (bọc `TransactionAwareDataSourceProxy`; `commit`/`setAutoCommit` của connection thành no-op khi `TransactionSynchronizationManager.isActualTransactionActive()`), cung cấp `StorageProvider` riêng dùng DataSource đó, bỏ `spring-modulith-events-jobrunr`, rồi chạy lại.

Ghi phương án đã dùng vào commit message.

- [ ] **Step 9: Commit**

```bash
git add -A apps/backend
git commit -m "feat(platform): JobRunr jobs enqueued in the business transaction, processed only by the worker role"
```

---

### Task 11: Vai trò `migrate` và kiểm tra schema khi `api`/`worker` khởi động

**Files:**
- Create:
  - `src/main/resources/application-migrate.yml`
  - `platform/runtime/{package-info.java, MigrateRoleRunner.java}`
- Modify: `application-prod.yml`.
- Test: `platform/runtime/MigrateRoleTests.java`.

**Interfaces:**
- Consumes: `FlywayModeConfiguration` (Task 2).
- Produces:
  - `application-migrate.yml`:
    - `spring.main.web-application-type: none`
    - `oks.platform.flyway.mode: migrate`
    - datasource và Flyway dùng `${DB_MIGRATOR_USERNAME}` / `${DB_MIGRATOR_PASSWORD}`
    - `spring.session.data.redis.configure-action: none`
    - `management.server.port: -1`
  - `MigrateRoleRunner` (`@Profile("migrate")`, `ApplicationRunner`): ghi log "Migrations applied", rồi `System.exit(SpringApplication.exit(context, () -> 0))`. Lời gọi thoát nằm sau một interface `Exiter`, để test thay được.
  - `application-prod.yml`:
    - `oks.platform.flyway.mode: validate`
    - không đặt `spring.flyway.user` (kiểm schema bằng `oks_app`, user này có quyền `SELECT` trên bảng lịch sử Flyway).

- [ ] **Step 1: Viết `MigrateRoleTests`** (chạy `SpringApplication` trong test với DB mới `migrate_<uuid>`, owner là `oks_migrator`, URL lấy từ `TestContainers`)

```java
@Test void migrateRoleAppliesMigrationsAndExitsWithZero() {
    int code = runApp("migrate", migratorCredentials(), exiterCapturing());
    assertThat(code).isZero();
    assertThat(tablesIn(db, "jobrunr")).contains("jobrunr_jobs");
    assertThat(tablesIn(db, "platform")).contains("idempotency_keys");
}
@Test void apiRefusesToStartWhenSchemaIsBehind() {
    migrateWithLocations(db, "classpath:db/migration/platform");   // jobrunr migration missing
    assertThatThrownBy(() -> runApp("prod,api", appCredentials(), noExit()))
        .hasRootCauseInstanceOf(FlywayValidateException.class);
}
@Test void appRoleCannotRunDdlEvenInMigrateDatabase() { /* as oks_app: create table → permission denied */ }
```

Test chạy profile `prod` phải cung cấp đủ biến bắt buộc qua `properties` (Valkey từ `TestContainers`; đặt `management.tracing.export.enabled=false`).

- [ ] **Step 2: Chạy test, xác nhận đang fail**

Run: `$MVN -q test -Dtest=MigrateRoleTests`
Expected: FAIL.

- [ ] **Step 3: Viết `application-migrate.yml`, `MigrateRoleRunner` và phần sửa `application-prod.yml`**

- [ ] **Step 4: Chạy test, xác nhận đã qua**

Run: `$MVN -q test -Dtest=MigrateRoleTests`
Expected: PASS.

- [ ] **Step 5: Kiểm bằng tay trên môi trường dev**

Run:
```bash
$MVN -q package -DskipTests
DB_URL=jdbc:postgresql://localhost:5434/oks DB_MIGRATOR_USERNAME=oks_migrator DB_MIGRATOR_PASSWORD=oks_migrator \
  SPRING_PROFILES_ACTIVE=migrate java -jar target/backend-*.jar; echo "exit=$?"
```
Expected: `exit=0`.

- [ ] **Step 6: Commit**

```bash
git add -A apps/backend
git commit -m "feat(platform): migrate role runs Flyway and exits; api and worker only validate the schema in prod"
```

---

### Task 12: Rate limit

**Files:**
- Modify: `pom.xml` (thêm `com.bucket4j:bucket4j_jdk17-lettuce` 8.23.0), `application.yml`.
- Create:
  - `platform/ratelimit/{package-info.java, RateLimitProperties.java, RateLimitGroup.java, RateLimitFilter.java, RateLimitConfiguration.java, ClientIp.java}`
  - Fixture: thêm `/api/v1/_fixtures/public-submit` vào nhóm `public-submit` trong `application-fixtures.yml`.
- Test: `platform/ratelimit/{RateLimitGroupMatchingTests, RateLimitTests, RateLimitValkeyDownTests, ClientIpTests}.java`.

**Interfaces:**
- Produces:
  - `record RateLimitProperties(List<RateLimitGroup> groups)`, prefix `oks.platform.rate-limit`.
  - `record RateLimitGroup(String name, int capacity, Duration period, Key key, List<String> patterns, boolean failOpen)`, với `enum Key { IP, USER }`. Mỗi pattern có dạng `"<METHOD|*> <ant-path>"`. Nhóm đầu tiên khớp thì được dùng.
  - Danh sách mặc định trong `application.yml`, đúng thứ tự:

    | Nhóm | Hạn mức | Khóa | Pattern | `failOpen` |
    |---|---|---|---|---|
    | `login` | 20 / `15m` | IP | `POST /api/v1/auth/login` | `false` |
    | `search-suggest` | 60 / `1m` | IP | `GET /api/v1/search/suggest` | `true` |
    | `public-submit` | 5 / `10m` | IP | (module thêm vào sau) | `true` |
    | `admin` | 600 / `1m` | USER | `* /api/v1/admin/**` | `true` |
    | `public-read` | 300 / `1m` | IP | `GET /api/v1/**` | `true` |

  - `RateLimitFilter` (`OncePerRequestFilter`, đăng ký qua `FilterRegistrationBean` với order `SecurityProperties.DEFAULT_FILTER_ORDER + 1`, để chạy bên trong security filter chain và thấy được người dùng đã đăng nhập):
    - Khóa bucket: `oks:rl:<group>:<ip|userId>`.
    - Request được cho qua: thêm header `RateLimit-Policy: <capacity>;w=<seconds>` và `RateLimit: limit=<capacity>, remaining=<n>, reset=<seconds>`.
    - Request bị chặn: `429` (`platform.rate-limited`), kèm `Retry-After` (giây, làm tròn lên).
    - Valkey lỗi: nhóm có `failOpen` thì cho qua; nhóm còn lại trả `503` (`platform.service-unavailable`). Cả hai trường hợp đều ghi log WARN và tăng counter `oks.ratelimit.backend-errors`.
    - Counter `oks.ratelimit.rejected` có tag `group`.
  - Bean `LettuceBasedProxyManager<byte[]>` tạo **lười** (`@Lazy`) bằng `Bucket4jLettuce.casBasedBuilder(redisClient)`, với `ExpirationAfterWriteStrategy.basedOnTimeForRefillingBucketUpToMax(Duration.ofMinutes(15))`. `RedisClient` tạo từ `spring.data.redis.url`, không kết nối lúc khởi động.
  - `ClientIp.of(HttpServletRequest)` trả `request.getRemoteAddr()`; IP thật do `RemoteIpValve` xử lý trước.
  - Cấu hình:
    - `server.forward-headers-strategy: native`
    - `server.tomcat.remoteip.internal-proxies` để mặc định của Tomcat (dải mạng private và loopback); task hạ tầng chỉnh theo mạng Docker.

- [ ] **Step 1: Viết `RateLimitGroupMatchingTests`** (unit)

- `POST /api/v1/auth/login` → nhóm `login`.
- `GET /api/v1/admin/x` → `admin`.
- `GET /api/v1/products` → `public-read`.
- `POST /api/v1/unknown` → không nhóm nào.

- [ ] **Step 2: Viết `RateLimitTests`**

Cấu hình: MockMvc, profiles `api,fixtures`, property ghi đè `public-submit` thành capacity 2, period `1m`.

| Test | Kỳ vọng |
|---|---|
| `allowedRequestsCarryRateLimitHeaders` | header `RateLimit` chứa `remaining=1` |
| `exceedingLimitReturns429WithRetryAfter` | request thứ 3 → 429, `platform.rate-limited`, có `Retry-After` |
| `bucketsAreKeyedByClientIp` | `remoteAddr` khác → lại được 201/204 |
| `rejectionsAreCounted` | counter `oks.ratelimit.rejected` có tag `group=public-submit` bằng 1 |

- [ ] **Step 3: Viết `RateLimitValkeyDownTests`** (context riêng, `spring.data.redis.url=redis://localhost:1`)

- `failsOpenForPublicReadWhenValkeyDown`: `GET /api/v1/_fixtures/public-versioned` → 200.
- `failsClosedForLoginWhenValkeyDown`: `POST /api/v1/auth/login` → 503 `platform.service-unavailable`.

- [ ] **Step 4: Viết `ClientIpTests`** (`RANDOM_PORT`, hai class lồng nhau)

- `forwardedForFromTrustedProxyIsUsed` (mặc định; request đi từ 127.0.0.1): gửi `X-Forwarded-For: 203.0.113.7` hai lần với capacity 1 → lần thứ hai 429. Gửi tiếp với `X-Forwarded-For: 203.0.113.8` → 204.
- `spoofedForwardedForFromUntrustedPeerIsIgnored` (`server.tomcat.remoteip.internal-proxies=10\\.255\\.255\\.255`): đổi `X-Forwarded-For` mỗi lần nhưng lần thứ hai vẫn 429, vì khóa là `127.0.0.1`.

- [ ] **Step 5: Chạy test, xác nhận đang fail**

Run: `$MVN -q test -Dtest='RateLimitGroupMatchingTests,RateLimitTests,RateLimitValkeyDownTests,ClientIpTests'`
Expected: FAIL.

- [ ] **Step 6: Viết các class theo khối Interfaces**

- [ ] **Step 7: Chạy test, xác nhận đã qua**

Run: như Step 5.
Expected: PASS.

- [ ] **Step 8: Commit**

```bash
git add -A apps/backend
git commit -m "feat(platform): Valkey-backed rate limiting by route group with trusted-proxy client IPs"
```

---

### Task 13: Cache hai tầng (Caffeine + Valkey) và đồng bộ vô hiệu hóa

**Files:**
- Modify: `pom.xml` (thêm `spring-boot-starter-cache`, `com.github.ben-manes.caffeine:caffeine`).
- Create: `platform/cache/{package-info.java (@NamedInterface("cache")), CacheProperties.java, TwoLevelCache.java, TwoLevelCacheManager.java, CacheInvalidationPublisher.java, CacheInvalidationListener.java, CacheConfiguration.java}`.
- Test: `platform/cache/{TwoLevelCacheTests, CrossProcessInvalidationTests, CacheValkeyDownTests}.java`.

**Interfaces:**
- Produces:
  - `record CacheProperties(Map<String, Spec> caches)`, prefix `oks.platform.cache`, với `record Spec(Duration l1Ttl, long l1MaxSize, Duration l2Ttl)`. Cache chưa khai báo dùng mặc định `l1Ttl=30s`, `l1MaxSize=10000`, `l2Ttl=10m`.
  - `TwoLevelCacheManager implements CacheManager`: mỗi tên cache là một `TwoLevelCache` gồm L1 Caffeine và L2 `RedisCache` (key `oks:cache:<name>::<key>`, giá trị JSON qua `GenericJacksonJsonRedisSerializer`), bọc trong `TransactionAwareCacheDecorator`.
  - Hành vi của `TwoLevelCache`:
    - `get`: L1 → L2 (trúng ở L2 thì nạp lại vào L1) → hàm nạp dữ liệu.
    - `evict` / `clear`: xóa ở L2, xóa ở L1, rồi publish `"<instanceId>|<cache>|<key-or-*>"` lên kênh `oks:cache:invalidate`.
    - Lỗi ở L2 chỉ ghi log và đếm, không bao giờ ném ra ngoài.
  - `CacheInvalidationListener` (`RedisMessageListenerContainer`): bỏ qua tin do chính instance mình gửi; tin khác thì xóa ở L1.
  - Counter `oks.cache.gets` có tag `cache`, `level` (`l1`|`l2`), `result` (`hit`|`miss`).

- [ ] **Step 1: Viết `TwoLevelCacheTests`**

| Test | Kỳ vọng |
|---|---|
| `missLoadsOnceAndPopulatesBothLevels` | Hàm nạp chạy 1 lần; L2 có key |
| `l1HitDoesNotTouchL2` | Counter `l1/hit` tăng |
| `evictRemovesBothLevels` | Sau evict, hàm nạp chạy lại |
| `evictInsideTransactionAppliesAfterCommit` | Trong `TransactionTemplate`: trước khi commit, giá trị vẫn còn; sau commit thì mất |

- [ ] **Step 2: Viết `CrossProcessInvalidationTests`**

Khởi động hai `SpringApplication` (profile `api`, cổng ngẫu nhiên, dùng chung PostgreSQL và Valkey của `TestContainers`).

`evictInOneProcessClearsL1InTheOther`: cả hai đọc key `k`. Context A evict.
Expected: trong vòng 1 giây (`await().atMost(1, SECONDS)`), L1 của context B không còn `k`.

- [ ] **Step 3: Viết `CacheValkeyDownTests`** (`spring.data.redis.url=redis://localhost:1`)

`cacheServesWhenValkeyDown`: `cache.get("k", loader)` trả giá trị của hàm nạp, không ném lỗi; gọi lần hai thì trúng L1.

- [ ] **Step 4: Chạy test, xác nhận đang fail**

Run: `$MVN -q test -Dtest='TwoLevelCacheTests,CrossProcessInvalidationTests,CacheValkeyDownTests'`
Expected: FAIL.

- [ ] **Step 5: Viết các class theo khối Interfaces.** `CacheConfiguration` có `@EnableCaching` và cung cấp `TwoLevelCacheManager` làm `@Primary CacheManager`.

- [ ] **Step 6: Chạy test, xác nhận đã qua**

Run: như Step 4.
Expected: PASS.

- [ ] **Step 7: Commit**

```bash
git add -A apps/backend
git commit -m "feat(platform): two-level Caffeine/Valkey cache with cross-process invalidation"
```

---

### Task 14: Identity: domain, lưu trữ bằng jOOQ, audit log

**Files:**
- Modify: `pom.xml` (thêm `org.mapstruct:mapstruct` 1.6.3, thêm `mapstruct-processor` vào `annotationProcessorPaths`).
- Create:
  - Migration:
    - `db/migration/identity/V2026_12_19_1000__identity_users_roles_permissions.sql`
    - `db/migration/identity/V2026_12_19_1010__identity_seed_roles_permissions.sql`
    - `db/migration/identity/V2026_12_19_1020__identity_audit_log.sql`
  - `shared/audit/{package-info.java, AuditRecorder.java, AuditEntry.java}`
  - `identity/{IdentityApi.java, package-info.java}`, `identity/events/package-info.java`
  - `identity/domain/{package-info.java, UserId.java, Email.java, User.java, RoleCode.java, Permission.java, PasswordPolicy.java, IdentityErrorCode.java}`
  - `identity/application/port/out/{package-info.java, UserRepository.java, UserQueries.java, PasswordHasher.java}`
  - `identity/application/query/{package-info.java, CurrentUserView.java, IdentityApiService.java}`
  - `identity/adapter/out/persistence/{package-info.java, JooqUserRepository.java, JooqUserQueries.java, JooqAuditRecorder.java}`
  - `identity/adapter/out/security/{package-info.java, Argon2PasswordHasher.java}`
- Test:
  - `identity/domain/{EmailTests, PasswordPolicyTests, UserTests}.java`
  - `identity/adapter/out/persistence/{JooqUserRepositoryTests, JooqAuditRecorderTests, SeedDataTests}.java`

**Interfaces:**
- Consumes: `ChildRowsSynchronizer` (Task 3), `DomainException`/`ErrorCode` (Task 6), `TraceIds` (Task 5).
- Produces:
  - **Schema:**
    - `identity.users(id uuid pk, email text not null unique, display_name text not null, password_hash text not null, password_change_required boolean not null, enabled boolean not null default true, last_login_at timestamptz null, version bigint not null, created_at, updated_at timestamptz not null, created_by, updated_by uuid null)`
    - `identity.roles(code text pk, display_name text not null)`
    - `identity.permissions(code text pk, description text not null)`
    - `identity.role_permissions(role_code, permission_code, pk(role_code, permission_code))`
    - `identity.user_roles(user_id uuid, role_code text, pk(user_id, role_code))`
    - Khóa ngoại chỉ trong schema `identity`.
    - `identity.audit_log(id uuid pk, occurred_at timestamptz not null, actor_id uuid null, actor_type text not null check (actor_type in ('USER','SYSTEM')), action text not null, entity_type text not null, entity_id text null, changes jsonb null, ip text null, user_agent text null, trace_id text null)`, index trên `(entity_type, entity_id, occurred_at desc)` và `(actor_id, occurred_at desc)`.
  - **Dữ liệu seed:**
    - Vai trò `ADMINISTRATOR`, `PRODUCT_MANAGER`, `CONTENT_EDITOR`, `CONTENT_APPROVER`, `SALES`.
    - Quyền `identity:manage`, `catalog:read`, `catalog:write`, `content:write`, `content:publish`, `quotation:manage`.
    - `ADMINISTRATOR` có mọi quyền; vai trò khác chưa có quyền nào (spec 8.4).
  - **Domain** (thuần Java, có annotation jMolecules `@AggregateRoot`, `@ValueObject`, `@Identity`):
    - `record UserId(UUID value) { static UserId newId(); }`, dùng UUIDv7.
    - `record Email(String value) { static Email of(String raw); String localPart(); }`:
      - Bỏ khoảng trắng hai đầu, chuyển chữ thường bằng `Locale.ROOT`.
      - Hợp lệ khi có đúng một `@`, hai phần đều không rỗng, phần domain có dấu `.`, tổng độ dài ≤ 254.
      - Sai thì ném `DomainException(IdentityErrorCode.INVALID_EMAIL)`.
    - `enum RoleCode { ADMINISTRATOR, PRODUCT_MANAGER, CONTENT_EDITOR, CONTENT_APPROVER, SALES }`, `record Permission(String code)`.
    - `final class PasswordPolicy { static void check(String password, Email email); }`:
      - Độ dài tính theo code point, từ 12 đến 256.
      - Không được bằng email hoặc phần trước `@` (so không phân biệt hoa thường).
      - Sai thì ném `IdentityErrorCode.WEAK_PASSWORD`.
    - `final class User`:
      - Trạng thái: `id`, `email`, `displayName`, `passwordHash`, `passwordChangeRequired`, `enabled`, `roles: Set<RoleCode>`, `version: long`.
      - `static User createBootstrapAdmin(UserId, Email, String displayName, String passwordHash)`: role `ADMINISTRATOR`, `passwordChangeRequired = true`, `version = 0`.
      - `void changePassword(String newHash)`: đặt `passwordChangeRequired = false`.
      - `void recordLogin(Instant at)`.
      - Có các getter.
  - **`enum IdentityErrorCode implements ErrorCode`:**

    | Hằng | `code` | HTTP |
    |---|---|---|
    | `INVALID_EMAIL` | `identity.invalid-email` | 400 |
    | `WEAK_PASSWORD` | `identity.weak-password` | 400 |
    | `INVALID_CREDENTIALS` | `identity.invalid-credentials` | 401 |
    | `WRONG_CURRENT_PASSWORD` | `identity.wrong-current-password` | 400 |
    | `PASSWORD_CHANGE_REQUIRED` | `identity.password-change-required` | 403 |
    | `TOO_MANY_ATTEMPTS` | `identity.too-many-attempts` | 429 |
    | `LOGIN_UNAVAILABLE` | `identity.login-unavailable` | 503 |

  - **Port:**
    - `interface UserRepository { Optional<User> findById(UserId); Optional<User> findByEmail(Email); boolean anyUserExists(); void lockBootstrap(); void insert(User); void update(User); }`
      - `update` tăng `version` và ném `PRECONDITION_FAILED` khi version lệch.
      - `lockBootstrap` gọi `pg_advisory_xact_lock(7100001)`.
    - `interface UserQueries { Optional<CurrentUserView> currentUser(UserId); }`, với `record CurrentUserView(UUID id, String email, String displayName, List<String> roles, List<String> permissions, boolean passwordChangeRequired)` đặt trong `application/query`.
    - `interface PasswordHasher { String hash(String raw); boolean matches(String raw, String hash); void burnTimeForUnknownUser(String raw); }`
  - **API công khai cho module khác:** `public interface IdentityApi { Optional<UserSummary> findUser(UUID id); record UserSummary(UUID id, String email, String displayName) {} }`. `IdentityApiService` cài đặt interface này bằng `UserQueries` (thêm method `Optional<UserSummary> summary(UserId)`).
  - **Audit:**
    - `public record AuditEntry(String action, String entityType, @Nullable String entityId, @Nullable Map<String, Object> changes)`
    - `public interface AuditRecorder { void record(AuditEntry entry); void recordAs(@Nullable UUID actorId, AuditEntry entry); }`
    - `JooqAuditRecorder` tự lấy người thực hiện từ `SecurityContextHolder` (tên trong `Authentication` là UUID của user; không có thì `SYSTEM`), IP và user agent từ `RequestContextHolder`, trace id từ `TraceIds`. Ghi trong transaction đang chạy.
  - **`Argon2PasswordHasher`:**
    - `DelegatingPasswordEncoder` với id mặc định `argon2`, dùng `Argon2PasswordEncoder.defaultsForSpringSecurity_v5_8()`.
    - Một hash giả tính sẵn khi khởi động, dùng cho `burnTimeForUnknownUser`.
  - **`package-info`:** mỗi tầng gắn annotation jMolecules theo bảng ở Task 4. Package `events` có `@NamedInterface("events")`.

- [ ] **Step 1: Viết unit test domain**

```java
// EmailTests
@Test void normalizesCaseAndWhitespace() { assertThat(Email.of("  Admin@OKS.vn ").value()).isEqualTo("admin@oks.vn"); }
@Test void rejectsMissingAt() { assertThatThrownBy(() -> Email.of("admin.oks.vn")).extracting("errorCode").isEqualTo(IdentityErrorCode.INVALID_EMAIL); }
@Test void rejectsTwoAts()  /* "a@b@oks.vn" */   @Test void rejectsDomainWithoutDot() /* "a@localhost" */
@Test void localPart() { assertThat(Email.of("sales@oks.vn").localPart()).isEqualTo("sales"); }
// PasswordPolicyTests
@Test void rejectsShorterThan12CodePoints()   /* "short-pass1" (11) → WEAK_PASSWORD */
@Test void accepts12CodePoints()               /* "abcdefghijkl" ok */
@Test void countsCodePointsNotChars()          /* 12 emoji (24 chars) ok; 11 emoji rejected */
@Test void rejectsEmailOrLocalPart()           /* "Sales@OKS.vn" and "SALES" with email sales@oks.vn → WEAK_PASSWORD */
@Test void rejectsLongerThan256()
// UserTests
@Test void bootstrapAdminRequiresPasswordChange() /* roles == {ADMINISTRATOR}, passwordChangeRequired, version 0 */
@Test void changePasswordClearsFlag()
```

- [ ] **Step 2: Viết test lưu trữ** (`@JooqTest` + `@Import({TestcontainersConfiguration.class, JooqUserRepository.class, JooqUserQueries.class, JooqAuditRecorder.class, TraceIds.class})`)

| Test | Kỳ vọng |
|---|---|
| `insertThenFindByEmail` | Đọc lại ra user bằng giá trị, có roles |
| `updateIncrementsVersionAndSyncsRoles` | Đổi roles sang `{ADMINISTRATOR, SALES}` → bảng `user_roles` có 2 dòng; `version == 1` |
| `staleUpdateThrowsPreconditionFailed` | Hai bản cùng version, update lần lượt → lần hai ném `PRECONDITION_FAILED` |
| `currentUserListsRolesAndPermissions` | Admin có đủ 6 quyền, sắp theo bảng chữ cái |
| `anyUserExistsReflectsTable` | |
| `summaryReturnsPublicFieldsOnly` | `IdentityApi.findUser` trả `id`, `email`, `displayName`; id không tồn tại thì trả rỗng |
| `recordsSystemActorWithoutAuthentication` (`JooqAuditRecorderTests`) | `actor_type = 'SYSTEM'`, `changes` lưu dạng JSON |
| `recordsUserActorFromSecurityContext` (`JooqAuditRecorderTests`) | Đặt `TestingAuthenticationToken(userId.toString(), …)` → `actor_id` khớp |
| `administratorHasEveryPermission` (`SeedDataTests`) | `select count(*) from identity.permissions p where not exists (select 1 from identity.role_permissions rp where rp.role_code = 'ADMINISTRATOR' and rp.permission_code = p.code)` = 0. Test này giữ đúng quy tắc khi các migration sau thêm quyền mới |

- [ ] **Step 3: Chạy test, xác nhận đang fail**

Run: `$MVN -q test -Dtest='EmailTests,PasswordPolicyTests,UserTests,JooqUserRepositoryTests,JooqAuditRecorderTests,SeedDataTests'`
Expected: FAIL.

- [ ] **Step 4: Viết migration, chạy `$MVN -q generate-sources`, rồi viết code theo khối Interfaces**

`JooqUserRepository.update`:
- Cập nhật `users` với điều kiện `version = ?`.
- `0` dòng bị ảnh hưởng thì ném `PRECONDITION_FAILED`.
- Đồng bộ `user_roles` bằng `ChildRowsSynchronizer.sync(dsl, USER_ROLES, USER_ROLES.USER_ID.eq(id), List.of(USER_ROLES.USER_ID, USER_ROLES.ROLE_CODE), rows)`.

- [ ] **Step 5: Chạy test kèm test kiến trúc**

Run: `$MVN -q test -Dtest='EmailTests,PasswordPolicyTests,UserTests,JooqUserRepositoryTests,JooqAuditRecorderTests,SeedDataTests,ArchitectureTests,ModularityTests'`
Expected: PASS.

- [ ] **Step 6: Commit**

```bash
git add -A apps/backend
git commit -m "feat(identity): user aggregate, roles and permissions, jOOQ persistence with optimistic locking, audit log"
```

---

### Task 15: Identity: CSRF, đăng nhập, đăng xuất, `me`, chống dò mật khẩu

**Files:**
- Create:
  - `identity/application/command/{package-info.java, Login.java, LoginResult.java, Logout.java}`
  - `identity/application/query/GetCurrentUser.java`
  - `identity/application/port/out/LoginAttemptGuard.java`
  - `identity/adapter/out/valkey/{package-info.java, ValkeyLoginAttemptGuard.java}`
  - `identity/adapter/in/web/{package-info.java, AuthController.java, AuthDtos.java, AuthWebMapper.java, OksPrincipal.java, SessionEstablisher.java}`
  - `identity/IdentityProperties.java`
- Modify: `AuthWebSecurityConfiguration` (thêm `SessionAuthenticationStrategy`, `SecurityContextRepository`).
- Test:
  - `identity/application/command/LoginTests.java`
  - `identity/adapter/out/valkey/ValkeyLoginAttemptGuardTests.java`
  - `identity/adapter/in/web/{AuthFlowTests, SessionCookieTests, LoginValkeyDownTests}.java`

**Interfaces:**
- Consumes: `UserRepository`, `UserQueries`, `PasswordHasher`, `AuditRecorder` (Task 14).
- Produces:
  - **`interface LoginAttemptGuard`:**
    - `Optional<Duration> blockedFor(Email email, String ip)`
    - `void recordFailure(Email email, String ip)`
    - `void recordSuccess(Email email, String ip)`
    
    Lỗi kết nối Valkey thì ném `LoginGuardUnavailableException` (định nghĩa trong port).
  - **`ValkeyLoginAttemptGuard`:**
    - Khóa theo cặp: `oks:login:fail:pair:<sha256(email)>:<ip>`, ngưỡng 5.
    - Khóa theo email: `oks:login:fail:email:<sha256(email)>`, ngưỡng 20.
    - Cửa sổ `15m`: gọi `INCR`, và nếu giá trị trả về là 1 thì gọi `EXPIRE 900`.
    - Bị chặn khi một trong hai khóa đã đạt ngưỡng; `blockedFor` trả TTL của khóa đó.
    - `recordSuccess` xóa khóa theo cặp.
    - Ngưỡng lấy từ `IdentityProperties.login` (`pairThreshold=5`, `emailThreshold=20`, `window=15m`).
  - **`sealed interface LoginResult`:** `Success(UserId userId)` | `InvalidCredentials` | `Throttled(Duration retryAfter)`.
  - **`Login.execute(String rawEmail, String password, String ip): LoginResult`** (`@Transactional`):
    1. Nếu email sai định dạng: trả `InvalidCredentials` sau khi gọi `burnTimeForUnknownUser`. Không lộ lỗi định dạng.
    2. Kiểm `blockedFor`. Bị chặn thì trả `Throttled`, không kiểm mật khẩu.
    3. Tìm user theo email. Không có user, hoặc user bị khóa, thì gọi `burnTimeForUnknownUser`.
    4. Sai thì: `recordFailure`; audit `identity.login-failed` (`changes = {"email": <normalized>}`); trả `InvalidCredentials`.
    5. Đúng thì: `recordSuccess`; `user.recordLogin(now)`; `update`; audit `identity.login-succeeded`; trả `Success`.
  - **`Logout.execute(UserId)`:** chỉ ghi audit `identity.logout`.
  - **`GetCurrentUser.execute(UserId): CurrentUserView`:** không tìm thấy thì ném `PlatformErrorCode.UNAUTHENTICATED`.
  - **`OksPrincipal`:** tên của `Authentication` là `userId.toString()`. Authorities gồm các quyền, cộng `PASSWORD_CHANGE_REQUIRED` khi cờ đang bật.
  - **`AuthController`** (`/api/v1/auth`):

    | Endpoint | Hành vi |
    |---|---|
    | `GET /csrf` | 200 `{ "headerName", "token" }`; ép tạo token để cookie `XSRF-TOKEN` được gửi về |
    | `POST /login` | Body `LoginRequest(@NotBlank String email, @NotBlank String password)`. Kết quả `Success`: `SessionEstablisher.establish(...)` (đổi session id, lưu `SecurityContext` vào session, xóa CSRF token), rồi trả 200 `MeResponse`. `InvalidCredentials`: 401 `identity.invalid-credentials`. `Throttled`: 429 `identity.too-many-attempts` kèm `Retry-After`. `LoginGuardUnavailableException`: 503 `identity.login-unavailable` |
    | `POST /logout` | Gọi `Logout`, hủy session, xóa context; trả 204 |
    | `GET /me` | 200 `MeResponse` |

    `MeResponse(UUID id, String email, String displayName, List<String> roles, List<String> permissions, boolean passwordChangeRequired)` nằm trong `AuthDtos`. `AuthWebMapper` (MapStruct, `componentModel = "spring"`) map `CurrentUserView` sang `MeResponse`. Kiểu của tầng application không bao giờ trả thẳng ra HTTP.

  - **`IdentityProperties`**, prefix `oks.identity`: `session.idleTimeout`, `login.pairThreshold`, `login.emailThreshold`, `login.window`, `bootstrap.email`, `bootstrap.password`, `bootstrap.name`. Phần `bootstrap` để Task 16 dùng.

- [ ] **Step 1: Viết `LoginTests`** (unit, các port là fake viết tay)

| Test | Kỳ vọng |
|---|---|
| `successResetsPairCounterAndAudits` | |
| `wrongPasswordRecordsFailureAndAudits` | Audit chứa email đã chuẩn hóa, không chứa mật khẩu |
| `unknownEmailBurnsTimeAndReturnsInvalidCredentials` | `burnTimeForUnknownUser` được gọi |
| `malformedEmailIsInvalidCredentials` | |
| `throttledSkipsPasswordCheck` | `matches` không được gọi |
| `disabledUserIsInvalidCredentials` | |

- [ ] **Step 2: Viết `ValkeyLoginAttemptGuardTests`** (dùng Valkey của `TestContainers`)

| Test | Kỳ vọng |
|---|---|
| `blocksPairAfterFiveFailures` | Sau 5 lần sai, `blockedFor` có giá trị trong khoảng (0s, 900s] |
| `otherIpIsNotBlockedByPairCounter` | |
| `blocksEmailAfterTwentyFailuresAcrossIps` | 20 IP khác nhau, mỗi IP sai 1 lần → bị chặn |
| `successClearsPairCounter` | |
| `keysDoNotContainRawEmail` | Không khóa nào trong Valkey chứa chuỗi `"@"` |

- [ ] **Step 3: Viết `AuthFlowTests`** (MockMvc, profile `api`; có user `admin@oks.vn` / `correct horse battery` tạo qua `UserRepository` trong `@BeforeEach`)

```java
@Test void loginReturnsCurrentUserAndEstablishesSession()   // 200 body.email == "admin@oks.vn", passwordChangeRequired true; then GET /me with same MockHttpSession → 200
@Test void loginNormalizesEmail()                            // "  ADMIN@oks.VN " → 200
@Test void wrongPasswordReturns401()                         // code identity.invalid-credentials
@Test void unknownEmailReturnsSame401()                      // same body shape as wrong password
@Test void sixthAttemptAfterFiveFailuresIsThrottledEvenWithCorrectPassword() // 5×401 then correct password → 429 identity.too-many-attempts + Retry-After
@Test void loginRotatesSessionId()                           // session id before (from GET /csrf) != after login
@Test void loginWithoutCsrfIsForbidden()                     // 403
@Test void meWithoutSessionReturns401()
@Test void logoutInvalidatesSession()                        // POST /logout → 204; GET /me with old session → 401
@Test void loginAndFailureAreAudited()                       // audit_log has identity.login-failed then identity.login-succeeded
```

Mọi request `POST` lấy token từ `GET /csrf` rồi gửi kèm header `X-XSRF-TOKEN` và cookie (không dùng `csrf()` của test), để kiểm đúng luồng của SPA.

- [ ] **Step 4: Viết `SessionCookieTests`** (`RANDOM_PORT`)

`sessionCookieHasHardenedAttributes`: sau khi đăng nhập, `Set-Cookie` chứa `OKS_SESSION=`, `HttpOnly`, `SameSite=Lax`; Valkey có ít nhất một khóa `oks:session:sessions:*`.

- [ ] **Step 5: Viết `LoginValkeyDownTests`** (`spring.data.redis.url=redis://localhost:1`)

`loginReturns503WhenValkeyDown`: vì rate limit nhóm `login` chặn trước, kỳ vọng `503`. Chấp nhận `platform.service-unavailable` (từ filter) hoặc `identity.login-unavailable`.

- [ ] **Step 6: Chạy test, xác nhận đang fail**

Run: `$MVN -q test -Dtest='LoginTests,ValkeyLoginAttemptGuardTests,AuthFlowTests,SessionCookieTests,LoginValkeyDownTests'`
Expected: FAIL.

- [ ] **Step 7: Viết code theo khối Interfaces**

`SessionEstablisher` dùng:
- `CompositeSessionAuthenticationStrategy(List.of(new ChangeSessionIdAuthenticationStrategy(), new CsrfAuthenticationStrategy(csrfTokenRepository)))`
- `HttpSessionSecurityContextRepository`

`csrfTokenRepository` là bean `CookieCsrfTokenRepository.withHttpOnlyFalse()`, dùng chung với chain ở Task 8 qua `csrf.spa()`. Nếu `csrf.spa()` không cho truyền repository từ ngoài vào, dùng cấu hình tương đương: `csrf.csrfTokenRepository(repo).csrfTokenRequestHandler(new SpaCsrfTokenRequestHandler())`.

- [ ] **Step 8: Chạy test kèm test kiến trúc**

Run: `$MVN -q test -Dtest='LoginTests,ValkeyLoginAttemptGuardTests,AuthFlowTests,SessionCookieTests,LoginValkeyDownTests,ArchitectureTests'`
Expected: PASS.

- [ ] **Step 9: Commit**

```bash
git add -A apps/backend
git commit -m "feat(identity): CSRF, login with brute-force throttling, logout and current user endpoints"
```

---

### Task 16: Identity: đổi mật khẩu, tạo admin đầu tiên, chặn khi bắt buộc đổi mật khẩu, hủy session

**Files:**
- Create:
  - `identity/application/command/{ChangePassword.java, BootstrapAdmin.java}`
  - `identity/application/port/out/SessionRevoker.java`
  - `identity/adapter/out/session/{package-info.java, SpringSessionRevoker.java}`
  - `identity/adapter/in/startup/{package-info.java, BootstrapAdminRunner.java}`
- Create (thêm): `shared/web/AccessDeniedCodeResolver.java`, `identity/adapter/in/web/security/PasswordChangeRequiredCodeResolver.java`.
- Modify: `AuthController` (thêm `POST /password`), `AuthWebSecurityConfiguration` (thêm luật cho `PASSWORD_CHANGE_REQUIRED`), `platform/security/ProblemAccessDeniedHandler.java` (dùng `AccessDeniedCodeResolver` nếu có), `application.yml` (map biến bootstrap).
- Test:
  - `identity/application/command/{ChangePasswordTests, BootstrapAdminTests}.java`
  - `identity/adapter/in/web/PasswordFlowTests.java`
  - `identity/adapter/in/startup/BootstrapAdminRunnerTests.java`
  - `identity/IdentityModuleTests.java`

**Interfaces:**
- Consumes: Task 14, Task 15.
- Produces:
  - `interface SessionRevoker { void revokeAllExcept(UserId user, @Nullable String keepSessionId); }`. Cài đặt bằng `FindByIndexNameSessionRepository.findByPrincipalName(userId.toString())`, rồi `deleteById` từng session.
  - `ChangePassword.execute(UserId, String currentPassword, String newPassword, String currentSessionId)` (`@Transactional`):
    1. Kiểm mật khẩu hiện tại; sai thì ném `WRONG_CURRENT_PASSWORD`.
    2. `PasswordPolicy.check`.
    3. `changePassword`, `update`.
    4. `revokeAllExcept(user, currentSessionId)`.
    5. Audit `identity.password-changed`.
  - `BootstrapAdmin.execute(String email, String displayName, String password): boolean` (`@Transactional`):
    1. `lockBootstrap()`.
    2. Nếu `anyUserExists()` thì trả `false`.
    3. `PasswordPolicy.check`; tạo admin; `insert`.
    4. Audit qua `recordAs(null, …)` với action `identity.bootstrap-admin-created`.
    5. Trả `true`.
  - `BootstrapAdminRunner` (`@ApiRole`, `ApplicationRunner`): chỉ chạy khi `oks.identity.bootstrap.email` và `.password` đều không rỗng. Map trong `application.yml`:
    - `oks.identity.bootstrap.email: ${OKS_BOOTSTRAP_ADMIN_EMAIL:}`
    - `oks.identity.bootstrap.password: ${OKS_BOOTSTRAP_ADMIN_PASSWORD:}`
    - `oks.identity.bootstrap.name: ${OKS_BOOTSTRAP_ADMIN_NAME:Administrator}`
  - `POST /api/v1/auth/password`, body `ChangePasswordRequest(@NotBlank currentPassword, @NotBlank newPassword)`:
    - Trả 204.
    - Sau đó lưu lại `SecurityContext` với principal mới (bỏ authority `PASSWORD_CHANGE_REQUIRED`).
  - Luật bảo mật: `/api/v1/admin/**` cần `authenticated` **và** không có authority `PASSWORD_CHANGE_REQUIRED`. Bị từ chối vì authority này thì `ProblemAccessDeniedHandler` trả 403 `identity.password-change-required`:
    - Handler của `platform` nhận một bean tùy chọn `AccessDeniedCodeResolver`, khai báo trong `shared/web` dạng `interface AccessDeniedCodeResolver { Optional<ErrorCode> resolve(Collection<String> authorities); }`.
    - `identity` cài đặt resolver này.
    
    `/api/v1/auth/me`, `/password`, `/logout` không bị chặn.

- [ ] **Step 1: Viết unit test**

| Test | Kỳ vọng |
|---|---|
| `ChangePasswordTests.wrongCurrentPasswordIsRejected` | |
| `ChangePasswordTests.weakNewPasswordIsRejected` | |
| `ChangePasswordTests.successClearsFlagRevokesOtherSessionsAndAudits` | `revokeAllExcept(user, "s-current")` được gọi |
| `BootstrapAdminTests.createsAdminWhenNoUsers` | |
| `BootstrapAdminTests.skipsWhenAUserExists` | trả `false`, không `insert` |
| `BootstrapAdminTests.rejectsWeakPassword` | |

- [ ] **Step 2: Viết `PasswordFlowTests`** (MockMvc, profiles `api,fixtures`)

| Test | Kỳ vọng |
|---|---|
| `adminApiBlockedUntilPasswordChanged` | Đăng nhập bằng admin có cờ → `GET /api/v1/admin/_fixtures/versioned/1` → 403 `identity.password-change-required`; `GET /me` → 200 |
| `changePasswordUnblocksAdminApiInSameSession` | `POST /password` → 204; cùng session gọi `GET /api/v1/admin/_fixtures/versioned/1` → 200; `me.passwordChangeRequired == false` |
| `changePasswordRevokesOtherSessions` | Hai session đăng nhập; đổi mật khẩu ở session A → session B gọi `/me` nhận 401 |
| `wrongCurrentPasswordReturns400` | `identity.wrong-current-password` |
| `passwordChangeIsAudited` | |

- [ ] **Step 3: Viết `BootstrapAdminRunnerTests`** (DB mới cho mỗi test, giống Task 11)

| Test | Kỳ vọng |
|---|---|
| `createsAdminFromEnvironmentOnEmptyDatabase` | Đặt `oks.identity.bootstrap.*` (email `"  Owner@OKS.vn "`) → có user `owner@oks.vn`, `password_change_required = true`, role `ADMINISTRATOR` |
| `doesNothingWhenUsersExist` | |
| `concurrentBootstrapCreatesSingleAdmin` | Hai luồng gọi `BootstrapAdmin.execute` cùng lúc với hai email khác nhau → `count(*) from identity.users` = 1 |

- [ ] **Step 3b: Viết `IdentityModuleTests`** (spec 12.2)

Cấu hình: `@ApplicationModuleTest(mode = BootstrapMode.DIRECT_DEPENDENCIES)`, `@Import(TestcontainersConfiguration.class)`, profile `api`.

`moduleBootstrapsWithDirectDependenciesOnly`: context của `identity` khởi động được chỉ với `shared` và `platform`; bean `IdentityApi` có mặt.

- [ ] **Step 4: Chạy test, xác nhận đang fail**

Run: `$MVN -q test -Dtest='ChangePasswordTests,BootstrapAdminTests,PasswordFlowTests,BootstrapAdminRunnerTests,IdentityModuleTests'`
Expected: FAIL.

- [ ] **Step 5: Viết code theo khối Interfaces**

- [ ] **Step 6: Chạy toàn bộ build**

Run: `$MVN verify`
Expected: `BUILD SUCCESS`; JaCoCo đạt ít nhất 80% cho `domain` và `application`.

- [ ] **Step 7: Commit**

```bash
git add -A apps/backend
git commit -m "feat(identity): password change with session revocation, bootstrap admin, password-change gate"
```

---

### Task 17: Hợp đồng OpenAPI và gói `@oks/api-client`

**Files:**
- Create (thư mục gốc repo):
  - `package.json`: `private: true`, `packageManager: "pnpm@12.30.1"`, `engines.node: ">=26"`.
  - `pnpm-workspace.yaml`: `packages: ["apps/packages/*"]`.
  - `.nvmrc`: `26`.
- Create:
  - `apps/packages/api-client/{package.json, tsconfig.json, openapi.json, src/index.ts, src/schema.d.ts (sinh tự động, có commit)}`
  - `apps/backend/src/test/java/vn/oks/OpenApiContractTest.java`
  - `apps/backend/src/main/java/vn/oks/platform/web/OpenApiConfiguration.java`
- Modify: `.gitignore` ở thư mục gốc (đã có `node_modules/`).

**Interfaces:**
- Produces:
  - `OpenApiContractTest` (`RANDOM_PORT`, profile `api`, **không** bật `fixtures`):
    - Lấy `/v3/api-docs`, chuẩn hóa JSON (sắp xếp khóa, thụt 2 dấu cách), so với `../packages/api-client/openapi.json`.
    - Nếu khác và `-Doks.openapi.update=true`: ghi đè file, test qua.
    - Nếu khác và không có cờ: test fail, kèm thông báo `Run: $MVN test -Dtest=OpenApiContractTest -Doks.openapi.update=true`.
  - `OpenApiConfiguration`:
    - `info.title = "OKS Platform API"`, `info.version = "v1"`.
    - Một `OpenApiCustomizer` thêm response `application/problem+json` (schema `Problem`) cho các mã 400/401/403/404/409/412/422/428/429/500.
  - `@oks/api-client`:
    - `package.json`: `name: "@oks/api-client"`, `type: "module"`.
    - Scripts: `generate` = `openapi-typescript openapi.json -o src/schema.d.ts`; `typecheck` = `tsc --noEmit`; `check` = `pnpm generate && git diff --exit-code src/schema.d.ts && pnpm typecheck`.
    - Dependency `openapi-fetch` 0.17.0; dev dependency `openapi-typescript` 7.13.0 và `typescript`.
  - `src/index.ts`:
    - `export type { paths, components } from "./schema"`
    - `export function createOksClient(baseUrl: string)`: trả client của `openapi-fetch`, với `credentials: "include"` và một middleware. Với request khác `GET`/`HEAD`, middleware đọc cookie `XSRF-TOKEN` và gắn header `X-XSRF-TOKEN`.

- [ ] **Step 1: Viết `OpenApiContractTest`.** Tạo file `openapi.json` rỗng `{}`.

- [ ] **Step 2: Chạy test, xác nhận đang fail**

Run: `$MVN -q test -Dtest=OpenApiContractTest`
Expected: FAIL, thông báo có dòng `Run: …`.

- [ ] **Step 3: Viết `OpenApiConfiguration`, rồi sinh hợp đồng**

Run: `$MVN -q test -Dtest=OpenApiContractTest -Doks.openapi.update=true && $MVN -q test -Dtest=OpenApiContractTest`
Expected: lần chạy thứ hai PASS. `openapi.json` có các path `/api/v1/auth/login`, `/api/v1/auth/me`, `/api/v1/auth/password`, `/api/v1/auth/logout`, `/api/v1/auth/csrf`, và **không** có `_fixtures`.

- [ ] **Step 4: Tạo workspace và package client**

Run (Node 26; nếu máy không có thì chạy trong `node:26-alpine` với repo mount vào `/w`):
```bash
docker run --rm -v "$PWD":/w -w /w node:26-alpine sh -c "corepack enable && pnpm install && pnpm -F @oks/api-client generate && pnpm -F @oks/api-client check"
```
Expected: `check` thoát với mã 0; `src/schema.d.ts` có `"/api/v1/auth/login"`.

- [ ] **Step 5: Commit**

```bash
git add package.json pnpm-workspace.yaml pnpm-lock.yaml .nvmrc apps/packages apps/backend
git commit -m "feat(api-client): OpenAPI contract test and generated TypeScript client"
```

---

### Task 18: Image có AOT cache

**Files:**
- Modify: `apps/backend/Dockerfile`, `apps/backend/.dockerignore` (bỏ dòng `target/`, thêm `target/*` và `!target/backend-*.jar`).
- Create: `src/main/resources/application-aot-training.yml`.
- Test: `src/test/java/vn/oks/AotTrainingProfileTests.java`.

**Interfaces:**
- Produces:
  - `application-aot-training.yml`:
    - `spring.flyway.enabled: false`
    - `jobrunr.database.type: mem`
    - `jobrunr.background-job-server.enabled: false`
    - `jobrunr.dashboard.enabled: false`
    - `spring.session.data.redis.configure-action: none`
    - `management.tracing.export.enabled: false`
    - `management.otlp.metrics.export.enabled: false`
    - Mọi biến bắt buộc có giá trị giả: `DB_URL=jdbc:postgresql://127.0.0.1:1/none`, `VALKEY_URL=redis://127.0.0.1:1`.
    
    Dùng `jobrunr.database.type: mem` vì storage provider SQL mở kết nối để nhận diện DB ngay khi tạo bean. Task này xác nhận điều đó.
  - Dockerfile (builder thường và BuildKit đều chạy được):
    ```text
    FROM eclipse-temurin:25-jre AS extract
    COPY target/backend-*.jar application.jar
    RUN java -Djarmode=tools -jar application.jar extract --layers --destination extracted

    FROM eclipse-temurin:25-jre
    (non-root user app; COPY extracted/{dependencies,spring-boot-loader,snapshot-dependencies,application}/ ./)
    RUN java -XX:AOTCacheOutput=app.aot -Dspring.context.exit=onRefresh \
        -Dspring.profiles.active=aot-training,api,worker -jar application.jar
    ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError -XX:AOTCache=app.aot"
    ENTRYPOINT ["java", "-jar", "application.jar"]
    ```

- [ ] **Step 1: Viết `AotTrainingProfileTests`**

`contextRefreshesWithoutReachingDatabaseOrValkey`: chạy `new SpringApplicationBuilder(OksApplication.class).profiles("aot-training","api","worker")` (cổng `0`), trong khi **không** có container nào chạy (không import `TestcontainersConfiguration`).

Trong test, **không** đặt `spring.context.exit`, vì property đó làm JVM thoát. Chạy `run()` rồi gọi `context.close()` ngay sau đó.

Expected:
- Context refresh xong mà không ném lỗi.
- Bean `DataSource` chưa mở connection nào (`HikariDataSource.getHikariPoolMXBean() == null`).

- [ ] **Step 2: Chạy test, xác nhận đang fail**

Run: `$MVN -q test -Dtest=AotTrainingProfileTests`
Expected: FAIL. Profile chưa có. Nếu sau khi tạo profile test vẫn fail vì một bean kết nối lúc khởi động, sửa cấu hình của bean đó: chuyển sang `@Lazy`, hoặc tắt bằng property trong profile.

Nếu không tắt được, áp dụng phương án dự phòng của spec 14.2: chạy luyện trong CI kèm PostgreSQL và Valkey. Khi đó Task 19 chạy bước luyện trong job, và Dockerfile chép `app.aot` từ đó. Ghi rõ phương án đã dùng vào commit.

- [ ] **Step 3: Tạo `application-aot-training.yml`, sửa Dockerfile và `.dockerignore`**

- [ ] **Step 4: Chạy test, xác nhận đã qua**

Run: `$MVN -q test -Dtest=AotTrainingProfileTests`
Expected: PASS.

- [ ] **Step 5: Build image và đo thời gian khởi động**

Run:
```bash
$MVN -q package -DskipTests && DOCKER_BUILDKIT=0 docker build -t oks-backend:dev .
docker compose -f ../../docker-compose.yml up -d --wait
for cache in on off; do
  opts=$([ $cache = off ] && echo '-e JAVA_TOOL_OPTIONS=-XX:MaxRAMPercentage=75')
  docker run --rm --network host $opts -e SPRING_PROFILES_ACTIVE=prod,api \
    -e DB_URL=jdbc:postgresql://localhost:5434/oks -e DB_USERNAME=oks_app -e DB_PASSWORD=oks_app \
    -e VALKEY_URL=redis://localhost:6380 -e OTEL_TRACES_URL=http://localhost:4318/v1/traces -e OTEL_METRICS_URL=http://localhost:4318/v1/metrics \
    oks-backend:dev 2>&1 | grep -m1 "Started OksApplication" ; done
```
Expected: hai dòng `Started OksApplication in X seconds`, bản có cache nhanh hơn rõ rệt.

Ghi hai số đo vào `apps/backend/README.md` (mục "Image") và vào mô tả PR. Bản `prod` cần schema đã migrate: chạy bước `migrate` ở Task 11 trước.

- [ ] **Step 6: Commit**

```bash
git add -A apps/backend
git commit -m "build(image): layered runtime image with a JVM AOT cache trained without external services"
```

---

### Task 19: CI trên GitHub Actions và Dependabot

**Files:**
- Create: `.github/workflows/backend.yml`, `.github/workflows/api-client.yml`, `.github/dependabot.yml`.

**Interfaces:**
- Produces:
  - **`backend.yml`:**
    - Chạy khi có `pull_request` hoặc `push` lên `main` với `paths: ["apps/backend/**", "infra/**", ".github/workflows/backend.yml"]`.
    - Job `verify` (ubuntu-latest):
      1. `actions/checkout@v7`.
      2. `actions/setup-java@v6` (`distribution: temurin`, `java-version: 25`, `cache: maven`).
      3. `./mvnw -B verify` (working-directory `apps/backend`).
      4. Upload artifact `target/surefire-reports`, `target/site/jacoco` và jar.
    - Job `image` (`needs: verify`):
      1. Tải jar.
      2. `docker/setup-buildx-action@v4`.
      3. `docker/build-push-action@v7` (`context: apps/backend`, `load: true`, `tags: oks-backend:${{ github.sha }}`, `cache-from/to: type=gha`).
      4. `aquasecurity/trivy-action@v0.36.0` (`severity: HIGH,CRITICAL`, `ignore-unfixed: true`, `exit-code: 1`).
      5. Trên `main`: `docker/login-action@v4` vào `ghcr.io`, rồi push `ghcr.io/${{ github.repository }}/backend:${{ github.sha }}`. Workflow cần quyền `packages: write`.
  - **`api-client.yml`:**
    - Chạy khi có thay đổi ở `paths: ["apps/packages/**", "package.json", "pnpm-*.yaml"]`.
    - Bước: `checkout@v7` → `pnpm/action-setup@v6` → `actions/setup-node@v7` (`node-version-file: .nvmrc`, `cache: pnpm`) → `pnpm install --frozen-lockfile` → `pnpm -F @oks/api-client check`.
  - **`dependabot.yml`:** `maven` (`/apps/backend`), `npm` (`/`), `github-actions` (`/`), `docker` (`/apps/backend`), tất cả `interval: weekly`.

- [ ] **Step 1: Viết ba file theo khối Interfaces**

- [ ] **Step 2: Kiểm cú pháp YAML**

Run: `docker run --rm -v "$PWD":/repo rhysd/actionlint:latest -color`
Expected: không có lỗi.

- [ ] **Step 3: Commit**

```bash
git add .github
git commit -m "ci: backend verify/image/trivy and api-client workflows, dependabot"
```

Hai workflow chỉ chạy thật khi được push lên GitHub (Task 20, Step 6).

---

### Task 20: Cập nhật tài liệu, kịch bản smoke cho identity, kiểm tra cuối

**Files:**
- Create: `apps/backend/scripts/smoke-identity.sh`.
- Modify: `docs/technical-design.md`, `Overview.md`, `apps/backend/README.md`, `README.md` (thư mục gốc).

**Interfaces:**
- Produces: `scripts/smoke-identity.sh <base-url> <email> <initial-password> <new-password>`.
  - Dùng `curl` với cookie jar.
  - Các bước: `GET /csrf` → login (kiểm `passwordChangeRequired: true`) → `/me` → đổi mật khẩu → `/me` (kiểm `false`) → logout → `/me` (401).
  - Sau đó: login sai 5 lần, rồi đúng mật khẩu nhưng vẫn nhận 429.
  - Mỗi bước in `OK`/`FAIL`; có bước `FAIL` thì thoát mã 1.

- [ ] **Step 1: Viết `smoke-identity.sh`**

- [ ] **Step 2: Chạy kịch bản smoke trên môi trường dev**

Run:
```bash
docker compose up -d --wait   # repo root
cd apps/backend && OKS_BOOTSTRAP_ADMIN_EMAIL=owner@oks.vn OKS_BOOTSTRAP_ADMIN_PASSWORD='initial-password-123' $MVN spring-boot:run &
./scripts/smoke-identity.sh http://localhost:8080 owner@oks.vn 'initial-password-123' 'changed-password-456'
```
Expected: mọi bước `OK`, thoát mã 0.

Kịch bản đổi mật khẩu của admin, nên muốn chạy lại phải `docker compose down -v`.

- [ ] **Step 3: Kiểm trace trên Grafana dev**

Mở `http://localhost:3000` → Explore → Tempo, tìm `service.name=oks-backend`.
Expected: có trace của `POST /api/v1/auth/login`.

Chạy lại app với `SPRING_PROFILES_ACTIVE=local,api,worker` và `LOGGING_STRUCTURED_FORMAT_CONSOLE=ecs`, rồi xác nhận dòng log của request đó có `trace.id` trùng với trace (spec 15.7).

- [ ] **Step 4: Cập nhật tài liệu**

- **`docs/technical-design.md`** (spec 15.10):
  - Mục 3: phiên bản theo Global Constraints.
  - Mục 6.2, 6.3, 8: tạo job trong cùng transaction; bỏ Event Publication Registry.
  - Mục 9.1: UUIDv7.
  - Mục 12: OTLP, log ECS.
  - Mục 15: CI, image AOT, vai trò `migrate`.
  - Thêm ADR-014 (jOOQ), ADR-015 (UUIDv7), ADR-016 (schema theo module, hai user DB).
  - Thêm dòng phiên bản 0.5.
- **`Overview.md`:** dòng "ORM" đổi thành "jOOQ (sinh code từ schema, SQL tường minh)"; sửa dòng trạng thái ở lộ trình.
- **`apps/backend/README.md`:**
  - Vai trò và profile.
  - Biến môi trường (bảng ở Global Constraints).
  - Cách chạy `migrate`.
  - Quy ước jOOQ (Task 3), cấu trúc module (Task 4).
  - Cách sinh lại DDL khi nâng JobRunr (Task 10, Step 5).
  - Cách cập nhật hợp đồng OpenAPI (Task 17).
  - Số đo AOT (Task 18).

- [ ] **Step 5: Chạy toàn bộ kiểm tra một lần cuối**

Run: `cd apps/backend && $MVN clean verify`
Expected: `BUILD SUCCESS`.

- [ ] **Step 6: Commit, hỏi chủ dự án rồi mới đẩy nhánh** (remote SSH `origin`)

```bash
git add -A
git commit -m "docs: align technical design and overview with the backend foundation; add identity smoke script"
git push origin feat/backend-skeleton
```

Expected: hai workflow ở Task 19 xanh trên PR. Tạo PR theo một trong hai cách:
- Chủ dự án mở link compare.
- Chạy `gh pr create` bằng tài khoản có quyền ghi.

Mô tả PR gồm: link spec và plan, bảng tiêu chí ở spec mục 15 kèm kết quả, số đo AOT, và các điểm điều chỉnh so với spec ở đầu plan này.
