# OKS Platform

Nền tảng website mới cho OKS Việt Nam, thay thế Sapo: storefront Next.js, admin React, backend Spring Boot, PostgreSQL.

## Tài liệu

- [Overview.md](Overview.md): tổng quan dự án, phạm vi, lộ trình.
- [docs/technical-design.md](docs/technical-design.md): thiết kế kỹ thuật và các quyết định kiến trúc (ADR).
- [docs/runbook.md](docs/runbook.md): vận hành backend (thứ tự deploy, biến môi trường, Valkey, proxy, mô hình đe dọa, CI, các câu hỏi còn mở).
- [docs/superpowers/specs](docs/superpowers/specs) và [docs/superpowers/plans](docs/superpowers/plans): spec và plan của nền móng backend.

## Cấu trúc

| Thư mục | Nội dung |
|---|---|
| `apps/backend` | Spring Boot 4 + Java 25, modular monolith (vai trò `api` / `worker` / `migrate`); nền móng đã dựng, module `identity` chạy thật |
| `apps/storefront` | Website công khai, Next.js 16 ([README](apps/storefront/README.md)); đã có khung, chưa có trang sản phẩm |
| `apps/admin` | React SPA quản trị (chưa khởi tạo) |
| `apps/packages` | Package dùng chung: `api-client` (`@oks/api-client`, client TypeScript sinh từ OpenAPI) |
| `docker-compose.yml` | Dịch vụ cho môi trường dev, chỉ bind `127.0.0.1` (PostgreSQL 18 cổng 5434, Valkey 9.2 cổng 6380, Grafana cổng 3000, OTLP 4317/4318) |
| `scripts/pnpm-docker.sh` | Chạy pnpm bằng Node 26 trong container, cho máy có Node khác |
| `infra/postgres/init` | Script tạo user `oks_migrator` và `oks_app` cho database dev và test |
| `.github` | Workflow CI (`backend`, `api-client`) và Dependabot |
| `docs` | Thiết kế, runbook, spec và plan |

## Bắt đầu

Backend: xem [apps/backend/README.md](apps/backend/README.md) (cài JDK 25 hoặc dùng `scripts/mvnw-docker.sh`, `docker compose up -d --wait`, chạy ứng dụng, kịch bản smoke cho identity).

Client TypeScript (cần Node 26, xem `.nvmrc`, và pnpm 12.30.1; image `node:26` không có corepack nên cài bằng `npm install -g pnpm@12.30.1`). Máy có Node khác thì thay `pnpm` bằng `./scripts/pnpm-docker.sh`; image đó không có git nên bước so sánh trong `check` phải chạy riêng (`generate`, rồi `git diff` ở ngoài):

```bash
pnpm install
pnpm -F @oks/api-client check   # sinh lại kiểu từ openapi.json, so với bản đã commit, rồi typecheck
pnpm -F @oks/api-client test
```

Đổi API thì cập nhật hợp đồng OpenAPI theo [mục Hợp đồng OpenAPI và api-client](apps/backend/README.md#hợp-đồng-openapi-và-api-client).
