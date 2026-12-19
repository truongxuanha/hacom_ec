# OKS backend

Spring Boot 4.2 + Java 25, modular monolith (Spring Modulith). Một codebase chạy hai vai trò:

| Vai trò | Profile | Việc |
|---|---|---|
| api | `api` | Phục vụ REST cho storefront và admin |
| worker | `worker` | Chạy job nền: import, xử lý ảnh, đồng bộ search, purge cache |

Ở máy dev, khi không đặt `SPRING_PROFILES_ACTIVE`, ứng dụng chạy profile mặc định `local,api,worker` (cả hai vai trò trong một tiến trình).

Thiết kế chi tiết: [docs/technical-design.md](../../docs/technical-design.md).

## Yêu cầu

- JDK 25 và Docker (Testcontainers dùng Docker để tạo PostgreSQL cho test).
- Không cần cài Maven: dùng `./mvnw`.

Nếu máy chưa có JDK 25, chạy mọi lệnh Maven trong container:

```bash
docker run --rm --network host \
  --user $(id -u):$(id -g) --group-add $(stat -c %g /var/run/docker.sock) \
  -e HOME=/tmp -e MAVEN_USER_HOME=/tmp/.m2 \
  -v /var/run/docker.sock:/var/run/docker.sock \
  -v "$PWD":/work -w /work \
  eclipse-temurin:25-jdk ./mvnw -B verify
```

## Chạy ở máy dev

```bash
# 1. Khởi động PostgreSQL 18 (cổng 5434) từ thư mục gốc repo
docker compose up -d postgres

# 2. Chạy backend (cổng 8080, management 8081)
./mvnw spring-boot:run

# Kiểm tra
curl localhost:8081/actuator/health
open http://localhost:8080/swagger-ui.html
```

Không muốn dùng docker compose: chạy `TestOksApplication` (trong `src/test`), ứng dụng tự tạo PostgreSQL bằng Testcontainers.

## Test

```bash
./mvnw verify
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
