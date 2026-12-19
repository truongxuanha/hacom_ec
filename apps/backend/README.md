# OKS backend

Spring Boot 4.2 + Java 25, modular monolith (Spring Modulith). Một codebase chạy hai vai trò:

| Vai trò | Profile | Việc |
|---|---|---|
| api | `api` | Phục vụ REST cho storefront và admin |
| worker | `worker` | Chạy job nền: import, xử lý ảnh, đồng bộ search, purge cache |

Ở máy dev, khi không đặt `SPRING_PROFILES_ACTIVE`, ứng dụng chạy profile mặc định `local,api,worker` (cả hai vai trò trong một tiến trình).

Thiết kế chi tiết: [docs/technical-design.md](../../docs/technical-design.md).

## Lệnh build

Yêu cầu: JDK 25 và Docker (Testcontainers dùng Docker để tạo PostgreSQL cho test). Không cần cài Maven: dùng `./mvnw`.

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

```bash
# 1. Khởi động PostgreSQL 18 (cổng 5434) từ thư mục gốc repo
docker compose up -d postgres

# 2. Chạy backend (cổng 8080, management 8081)
$MVN spring-boot:run

# Kiểm tra
curl localhost:8081/actuator/health
open http://localhost:8080/swagger-ui.html
```

Không muốn dùng docker compose: chạy `TestOksApplication` (trong `src/test`), ứng dụng tự tạo PostgreSQL bằng Testcontainers.

## Test

```bash
$MVN verify
```

- `ModularityTests`: build lỗi khi module phụ thuộc vào phần nội bộ của module khác hoặc có vòng phụ thuộc. Sơ đồ module được ghi ra `target/spring-modulith-docs`.
- `OksApplicationTests`: khởi động toàn bộ ứng dụng với PostgreSQL thật, kiểm tra Flyway và cấu hình bảo mật nền.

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
