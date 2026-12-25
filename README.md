# OKS Platform

Nền tảng website mới cho OKS Việt Nam, thay thế Sapo: storefront Next.js, admin React, backend Spring Boot, PostgreSQL.

## Tài liệu

- [Overview.md](Overview.md): tổng quan dự án, phạm vi, lộ trình.
- [docs/technical-design.md](docs/technical-design.md): thiết kế kỹ thuật và các quyết định kiến trúc (ADR).
- [docs/runbook.md](docs/runbook.md): vận hành (thứ tự deploy, biến môi trường, Valkey, proxy, làm mới trang, storefront, ảnh, mô hình đe dọa, CI).
- [docs/superpowers/specs](docs/superpowers/specs) và [docs/superpowers/plans](docs/superpowers/plans): spec và plan của từng phần đã làm.
- [docs/baseline](docs/baseline/README.md): kiểm kê URL và SEO của site Sapo hiện tại.

## Cấu trúc

| Thư mục | Nội dung |
|---|---|
| `apps/backend` | Spring Boot 4 + Java 25, modular monolith (vai trò `api` / `worker` / `migrate`); đã có đăng nhập admin, sản phẩm, danh mục, slug, nhập từ file, kho ảnh và làm mới trang ([README](apps/backend/README.md)) |
| `apps/storefront` | Website công khai, Next.js 16 ([README](apps/storefront/README.md)); đã có trang sản phẩm, trang danh mục và giỏ báo giá trên trình duyệt |
| `apps/admin` | React SPA quản trị (chưa khởi tạo) |
| `apps/packages` | Package dùng chung: `api-client` (`@oks/api-client`, client TypeScript sinh từ OpenAPI) |
| `docker-compose.yml` | Dịch vụ cho môi trường dev, chỉ bind `127.0.0.1` (PostgreSQL 18 cổng 5434, Valkey 9.2 cổng 6380, kho ảnh cổng 8333, imgproxy cổng 8082, Grafana cổng 3000, OTLP 4317/4318) |
| `scripts` | Chạy pnpm (Node 26) và Playwright trong container, cho máy có Node khác |
| `tools` | `sapo`: mọi script đọc site Sapo, xóa được khi bỏ Sapo ([README](tools/sapo/README.md)); `seed`: dữ liệu mẫu cho dev và test |
| `OKS_NextJS_Components` | Prototype giao diện, bản gốc để so sánh. Không nằm trong Git, không sửa |
| `infra/postgres/init` | Script tạo user `oks_migrator` và `oks_app` cho database dev và test |
| `infra/object-storage` | Khóa và quyền của kho ảnh dev và test |
| `.github` | Workflow CI (`backend`, `api-client`, `storefront`) và Dependabot |
| `docs` | Thiết kế, runbook, spec và plan |

## Bắt đầu

Backend: xem [apps/backend/README.md](apps/backend/README.md) (cài JDK 25 hoặc dùng `scripts/mvnw-docker.sh`, `docker compose up -d --wait postgres valkey object-storage imgproxy`, chạy ứng dụng, kịch bản smoke cho identity).

Storefront: xem [apps/storefront/README.md](apps/storefront/README.md). `docker compose up` không nêu tên dịch vụ sẽ mở cả Grafana ở cổng 3000, trùng cổng của storefront. Muốn chạy cả hệ thống với dữ liệu dev: [mục Chạy với backend thật](apps/storefront/README.md#chạy-với-backend-thật).

Client TypeScript (cần Node 26, xem `.nvmrc`, và pnpm 12.30.1; image `node:26` không có corepack nên cài bằng `npm install -g pnpm@12.30.1`). Máy có Node khác thì thay `pnpm` bằng `./scripts/pnpm-docker.sh`; image đó không có git nên bước so sánh trong `check` phải chạy riêng (`generate`, rồi `git diff` ở ngoài):

```bash
pnpm install
pnpm -F @oks/api-client check   # sinh lại kiểu từ openapi.json, so với bản đã commit, rồi typecheck
pnpm -F @oks/api-client test
```

Đổi API thì cập nhật hợp đồng OpenAPI theo [mục Hợp đồng OpenAPI và api-client](apps/backend/README.md#hợp-đồng-openapi-và-api-client).
