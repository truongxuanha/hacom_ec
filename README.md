# OKS Platform

Nền tảng website mới cho OKS Việt Nam, thay thế Sapo: storefront Next.js, admin React, backend Spring Boot, PostgreSQL.

## Tài liệu

- [Overview.md](Overview.md): tổng quan dự án, phạm vi, lộ trình.
- [docs/technical-design.md](docs/technical-design.md): thiết kế kỹ thuật và các quyết định kiến trúc (ADR).

## Cấu trúc

| Thư mục | Nội dung |
|---|---|
| `apps/backend` | Spring Boot 4 + Java 25, modular monolith (vai trò `api` / `worker`) |
| `apps/storefront` | Next.js storefront (chưa khởi tạo) |
| `apps/admin` | React SPA quản trị (chưa khởi tạo) |
| `apps/packages` | Package dùng chung, ví dụ `api-client` sinh từ OpenAPI (chưa khởi tạo) |
| `docker-compose.yml` | Dịch vụ cho môi trường dev (PostgreSQL 18 cổng 5434, Valkey cổng 6380, Grafana/OTLP) |

## Bắt đầu

Xem [apps/backend/README.md](apps/backend/README.md).
