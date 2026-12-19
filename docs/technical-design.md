# OKS PLATFORM — THIẾT KẾ KỸ THUẬT (TECHNICAL DESIGN)

| Mục | Nội dung |
|---|---|
| Phiên bản | 0.4 (bản nháp) |
| Thay đổi 0.4 | Sửa cách chuyển việc từ event sang worker (mục 6.2, 6.3, 8); khung backend đã dựng tại `apps/backend` |
| Thay đổi 0.3 | Giữ giỏ hàng và đặt hàng nhưng làm sau giai đoạn 1; chừa sẵn thiết kế (mục 9.7, ADR-013) |
| Thay đổi 0.2 | Chốt admin dùng React SPA (mục 7.6, ADR-008); cập nhật giới hạn purge của Cloudflare Free đã kiểm tra (mục 8) |
| Ngày | 19/12/2026 |
| Trạng thái | Đề xuất, chờ duyệt |
| Tài liệu liên quan | [Overview.md](../Overview.md) (tổng quan nghiệp vụ, phạm vi, lộ trình) |
| Người đọc | Đội phát triển, người duyệt kỹ thuật |

Tài liệu này mô tả **cách xây dựng** hệ thống. Phạm vi nghiệp vụ, lý do dự án và lộ trình xem ở Overview.md.

**Định hướng chính:** hệ thống được thiết kế để **tối ưu hiệu năng và mở rộng ngang được** ngay từ đầu, không dừng ở mức "chạy được". Những gì khó sửa về sau (stateless, ranh giới module, event, đo đạc) làm ngay. Những gì dễ thêm về sau (read replica, tách máy, orchestrator) có sẵn chỗ và chỉ bật khi số liệu đo được vượt ngưỡng ở mục 13.

---

## 1. Mục tiêu và ngoài phạm vi

### Mục tiêu kỹ thuật

- Trang công khai nhanh trên mobile và đạt ngân sách hiệu năng ở mục 11.
- Phần lớn request công khai được phục vụ từ cache ở edge, không đi tới VPS.
- Mọi thành phần ứng dụng đều stateless. Muốn scale chỉ cần thêm instance, không phải sửa code.
- Dữ liệu admin thay đổi thì storefront và edge cập nhật trong vài giây, không cần build lại site.
- Có metrics, trace và log ngay từ ngày đầu để quyết định scale dựa trên số liệu.

### Ngoài phạm vi giai đoạn 1

- Thanh toán trực tuyến, tồn kho thời gian thực, tích hợp ERP.
- Kafka, Kubernetes, microservices: chỉ xem xét ở mức scale 3 (mục 13).
- AI Content Studio: làm ở giai đoạn 2 (xem Overview).
- Giỏ hàng và đặt hàng (không thanh toán online): giữ trong định hướng, làm sau giai đoạn 1. Thiết kế chừa sẵn ở mục 9.7.
- Tài khoản khách hàng tự đăng ký: chờ xác nhận (mục 18).

---

## 2. Nguyên tắc thiết kế

1. **Stateless:** session, rate limit, lock phân tán nằm ở Redis. File nằm ở object storage. Container có thể bị xóa và tạo lại bất cứ lúc nào.
2. **HTML công khai giống nhau với mọi khách:** phần riêng của từng người (giỏ RFQ, sản phẩm đã lưu) nằm ở phía client. Nhờ đó HTML được cache ở edge.
3. **Đọc và ghi tách đường:** storefront đọc read model đã denormalize, admin ghi vào bảng chuẩn hóa.
4. **Module giao tiếp qua event:** ranh giới module được kiểm tra tự động, event được lưu bền (outbox). Một module có thể tách thành service mà không viết lại.
5. **Request của khách không chờ việc nặng:** import, xử lý ảnh, đồng bộ search, purge cache và AI đều chạy ở worker.
6. **Đo trước khi tối ưu, ngân sách được kiểm tra tự động:** vượt ngân sách hiệu năng thì CI chặn merge.
7. **Có đường lui khi lỗi:** search engine lỗi thì chuyển sang tìm bằng PostgreSQL. Redis lỗi thì cache L1 vẫn phục vụ. Revalidate lỗi thì retry.

---

## 3. Phiên bản công nghệ

Chốt phiên bản cụ thể khi khởi tạo repository. Chọn bản stable mới nhất còn được hỗ trợ bảo mật.

| Thành phần | Phiên bản đề xuất | Ghi chú |
|---|---|---|
| Java | 25 LTS | Virtual threads, JEP 491 bỏ hiện tượng pinning khi dùng `synchronized` |
| Spring Boot | 4.x | Spring Modulith bản tương thích Boot 4 |
| Node.js | Active LTS tại thời điểm khởi tạo | Dùng cho storefront, admin build và tooling |
| Next.js | ≥ 16 | Mô hình cache mới (`"use cache"`, `revalidateTag` có profile). Chốt bản trước khi viết code cache |
| PostgreSQL | 18 | Có sẵn `uuidv7()` |
| Redis | 7.x hoặc Valkey 8.x | Chọn theo license và nguồn image |
| Meilisearch | Bản stable mới nhất | Ghim version trong Compose |
| Admin | Vite + React + TypeScript + Refine + Ant Design | **Đã chốt** (ADR-008), xem mục 7.6 |

---

## 4. Kiến trúc tổng thể

```mermaid
flowchart TD
    U[Khách / Googlebot] --> CF[Cloudflare<br/>CDN + WAF + cache HTML]
    A[Nhân viên admin] --> CF
    CF --> NG[Nginx<br/>reverse proxy + load balancer]

    NG -->|/*| WEB[Next.js storefront × N]
    NG -->|/admin/*| ADM[Admin SPA tĩnh]
    NG -->|/api/*| API[Spring Boot - vai trò api × N]

    WEB -->|mạng nội bộ| API
    WEB --> RC[(Redis<br/>Next.js cache handler)]

    API --> DB[(PostgreSQL)]
    API --> R[(Redis<br/>session, rate limit, cache L2)]
    API --> MS[(Meilisearch)]
    API --> S3[(R2 / S3<br/>ảnh, tài liệu)]

    WK[Spring Boot - vai trò worker × M] --> DB
    WK --> MS
    WK --> S3
    WK -->|revalidate + warm-up| WEB
    WK -->|purge theo URL / tag| CF
    WK --> MAIL[Email / Zalo OA]

    S3 --> CF
```

### Luồng một request công khai

| Trường hợp | Đường đi | Thời gian kỳ vọng |
|---|---|---|
| Có sẵn ở edge | Cloudflare trả ngay | Thấp nhất, không chạm VPS |
| Không có ở edge, có ISR | Cloudflare → Nginx → Next.js trả HTML đã render sẵn | Thấp |
| Chưa từng render | Next.js gọi API qua mạng nội bộ, render, lưu cache | Chỉ lần đầu |
| Request động (tìm kiếm, gửi RFQ) | Trình duyệt → Cloudflare → Nginx → `/api/*` | Theo ngân sách API |

---

## 5. Cấu trúc repository

```text
hacom_ec/
├── apps/
│   ├── storefront/              # Next.js
│   ├── admin/                   # Vite + React SPA
│   ├── backend/                 # Spring Boot (một codebase, hai vai trò api/worker)
│   │   └── src/main/java/vn/oks/
│   │       ├── catalog/         # sản phẩm, danh mục, thương hiệu, thuộc tính, read model
│   │       ├── content/         # bài viết, trang tĩnh, banner, nhóm trang chủ
│   │       ├── quotation/       # RFQ, công ty, liên hệ, trạng thái
│   │       ├── ordering/        # giỏ hàng, đơn hàng (giai đoạn sau, chưa tạo code)
│   │       ├── search/          # SearchPort, đồng bộ index, fallback PostgreSQL
│   │       ├── media/           # upload, tạo biến thể ảnh, object storage
│   │       ├── identity/        # người dùng admin, vai trò, quyền, audit log
│   │       ├── notification/    # email, Zalo OA / Telegram
│   │       ├── delivery/        # revalidate Next.js, purge Cloudflare, warm-up
│   │       ├── migration/       # import Sapo, mapping, redirect
│   │       └── shared/          # kiểu dùng chung, lỗi, cấu hình
│   └── packages/
│       └── api-client/          # TypeScript client sinh từ OpenAPI
├── infrastructure/
│   ├── nginx/
│   ├── docker/
│   ├── monitoring/              # Prometheus, Grafana, Loki/OTel collector
│   └── backup/
├── tests/
│   ├── load/                    # kịch bản k6
│   └── e2e/                     # Playwright
├── docs/
│   ├── technical-design.md
│   └── adr/
└── docker-compose.yml
```

Không tạo `packages/ui`: storefront dùng Tailwind, admin dùng Ant Design, gần như không có component dùng chung. Module `ai` sẽ thêm vào ở giai đoạn 2.

---

## 6. Backend

### 6.1. Hai vai trò từ một codebase

| Vai trò | Spring profile | Làm gì | Scale |
|---|---|---|---|
| `api` | `api` | Phục vụ REST cho storefront và admin | Theo số request |
| `worker` | `worker` | Xử lý event outbox, job nền, lịch chạy định kỳ | Theo độ dài hàng đợi |

Cùng một file jar và một image Docker. Vai trò `api` không chạy job nền, vai trò `worker` không mở cổng public.

### 6.2. Ranh giới module và event

- Dùng **Spring Modulith**. Test kiến trúc chặn module gọi trực tiếp vào phần nội bộ (internal) của module khác.
- Module chỉ gọi nhau qua API công khai của module hoặc qua **domain event**.
- Event được lưu bằng **Event Publication Registry** trong cùng transaction với dữ liệu nghiệp vụ (outbox). Event chưa xử lý xong được gửi lại, nên không mất event khi tiến trình chết giữa chừng. Bảng `event_publication` do Flyway tạo (schema v2 của Modulith).
- **Lưu ý quan trọng:** registry chỉ ghi lại event cho những listener **có mặt trong tiến trình phát event**, và listener chạy ngay trong tiến trình đó (sau commit). Vì vậy worker **không** đọc event trực tiếp. Listener nằm ở vai trò `api` và chỉ làm một việc nhẹ: tạo job JobRunr. Việc nặng chạy ở worker (mục 6.3).
- Ví dụ event: `ProductPublished`, `ProductUpdated`, `CategoryChanged`, `ArticlePublished`, `QuoteRequestSubmitted`.

### 6.3. Job nền

- Dùng **JobRunr** (lưu trên PostgreSQL, có dashboard; có starter cho Spring Boot 4). Phương án thay thế: db-scheduler.
- Vai trò `api` chỉ **tạo job**; chỉ vai trò `worker` bật background job server để **chạy job**. Scale worker bằng cách thêm instance.
- Chuỗi đảm bảo không mất việc: event lưu cùng transaction → listener tạo job (registry gửi lại nếu bước này lỗi) → job lưu trong DB, worker retry nếu lỗi.
- Mọi job phải **idempotent**: chạy lại không tạo dữ liệu trùng. Có khóa idempotency theo nghiệp vụ.
- Giới hạn số job chạy đồng thời theo loại (import, ảnh, AI). Retry có backoff, quá số lần thì chuyển vào hàng lỗi để xử lý thủ công.

### 6.4. Cache trong backend

| Tầng | Công nghệ | Dùng cho | Vô hiệu hóa |
|---|---|---|---|
| L1 | Caffeine, trong từng tiến trình | Cây danh mục, menu, cấu hình, thương hiệu | TTL ngắn và nhận event qua Redis pub/sub |
| L2 | Redis | Read model trang chi tiết, kết quả truy vấn tốn kém | Theo key khi có event |

Không cache dữ liệu riêng tư hoặc dữ liệu admin ở tầng dùng chung.

### 6.5. Throughput

- Bật virtual threads (`spring.threads.virtual.enabled=true`).
- Pool kết nối DB (HikariCP) giữ nhỏ, khoảng 10–20 kết nối mỗi instance. Virtual threads không làm tăng số kết nối DB được phép, pool vẫn là giới hạn thật.
- Gọi dịch vụ ngoài (email, Cloudflare, AI) luôn có timeout, retry và circuit breaker (Resilience4j).

### 6.6. Quy ước API

- Prefix `/api/v1`. API công khai và API admin tách thành `/api/v1/...` và `/api/v1/admin/...`.
- Lỗi trả theo **RFC 9457 Problem Details** (`ProblemDetail` của Spring).
- Storefront phân trang bằng số trang vì cần URL ổn định cho SEO. Admin và API nội bộ phân trang kiểu keyset (cursor).
- Response công khai có `ETag` và `Cache-Control` phù hợp. Response admin luôn `no-store`.
- OpenAPI sinh bằng springdoc, sau đó `openapi-typescript` sinh `apps/packages/api-client`. CI kiểm tra client không lệch so với spec.

### 6.7. Xác thực và phân quyền

- Admin đăng nhập bằng session cookie lưu ở Redis (Spring Session Data Redis), cờ `HttpOnly`, `Secure`, `SameSite=Lax`, có bảo vệ CSRF.
- Admin, API và storefront chạy cùng domain qua Nginx nên không cần CORS.
- RBAC: vai trò → quyền → kiểm tra quyền ở tầng service (`@PreAuthorize`). Mọi thao tác ghi đều có audit log.
- Rate limit ba lớp: Cloudflare WAF, Nginx `limit_req`, Bucket4j dùng Redis theo endpoint. Endpoint gửi RFQ và đăng nhập có giới hạn chặt hơn.

---

## 7. Frontend: storefront (Next.js) và admin (React SPA)

### 7.1. Chiến lược render

| Trang | Render | Cache Next.js | Cache Cloudflare |
|---|---|---|---|
| Trang chủ, danh mục, sản phẩm, thương hiệu, bài viết | ISR / `"use cache"` theo tag | Có, kèm TTL dự phòng (ví dụ 1 giờ) | Có, gắn `Cache-Tag` |
| Trang tĩnh, chính sách | Tĩnh | Có | Có |
| Danh mục có query lọc/sắp xếp | Trang gốc cache. Tổ hợp lọc phổ biến cache, còn lại render động | Giới hạn theo query | Chỉ cache tổ hợp lọc được cho phép (whitelist) |
| Tìm kiếm | Khung trang tĩnh, kết quả gọi API từ client | Không | Không |
| Giỏ RFQ, gửi RFQ | Client component | Không | Bypass |

### 7.2. Trạng thái phía client

- Giỏ (giai đoạn 1 là giỏ RFQ, sau này dùng chung cho giỏ hàng, xem mục 9.7) và sản phẩm đã lưu nằm ở `localStorage`. Số lượng trên header được render ở client, nên HTML vẫn giống nhau với mọi khách.
- Khi gửi RFQ, client gửi danh sách lên `POST /api/v1/quote-requests`. Server kiểm tra lại mọi mã sản phẩm và số lượng.
- Storefront công khai không đặt cookie session. Request có cookie session admin thì bypass cache edge.

### 7.3. Chỉ dùng client component ở chỗ cần tương tác

- Server Component cho nội dung. Client Component chỉ cho carousel kéo, bộ lọc, giỏ RFQ, ô tìm kiếm.
- Không tải thư viện UI nặng vào storefront. Theo dõi kích thước bundle trong CI (mục 11).

### 7.4. Chạy nhiều instance

- Dùng **cache handler Redis** cho Next.js (cấu hình `cacheHandler` / `cacheHandlers`), để mọi instance thấy cùng một cache và cùng nhận revalidate.
- Next.js gọi backend qua mạng nội bộ Docker (`http://api:8080`), không đi vòng qua Internet.

### 7.5. Ảnh

- Ảnh gốc upload lên R2. Worker tạo sẵn biến thể WebP và AVIF theo bộ kích thước cố định (ví dụ 160, 320, 640, 960, 1280 px).
- Next.js dùng custom image loader trỏ thẳng tới các biến thể trên CDN. Không dùng tính năng tối ưu ảnh tại chỗ của Next.js, để tránh tốn CPU của VPS.
- Mọi ảnh có `width` và `height` cố định để tránh layout shift. Ảnh banner đầu trang được ưu tiên tải (`priority`), các ảnh dưới màn hình tải lazy.

### 7.6. Admin (React SPA) — đã chốt

| Phần | Lựa chọn | Ghi chú |
|---|---|---|
| Build | Vite + React + TypeScript | `base: '/admin/'`, tách bundle theo route |
| Khung CRUD | Refine | Data provider gọi REST qua `apps/packages/api-client`; sinh sẵn danh sách, lọc, phân trang, form |
| UI | Ant Design | Bảng, form, bộ lọc, layout quản trị |
| Dữ liệu phía client | TanStack Query (Refine dùng sẵn) | Cache, refetch, optimistic update |
| Trình soạn bài | TipTap hoặc Lexical | Xuất HTML đã làm sạch; server sanitize lại trước khi lưu |
| Kéo thả | dnd-kit | Sắp xếp nhóm trang chủ, ảnh sản phẩm |
| Kiểm thử | Vitest (logic), Playwright (luồng chính) | |

**Xác thực và phân quyền**
- Đăng nhập bằng session cookie cùng domain (mục 6.7). `authProvider` của Refine gọi `/api/v1/admin/auth/me`. Mọi request ghi gửi kèm CSRF token trong header.
- `accessControlProvider` lấy danh sách quyền từ backend để ẩn/hiện menu và nút. Đây chỉ là trải nghiệm: backend vẫn kiểm tra quyền ở mọi API.

**Upload ảnh và tài liệu**
- Backend cấp presigned URL, trình duyệt upload thẳng lên R2. File lớn không đi qua VPS.
- Upload xong, admin báo backend. Worker tạo biến thể ảnh (mục 7.5).

**Xem trước nội dung**
- Nút "Xem trước" mở storefront ở chế độ draft mode của Next.js bằng token ngắn hạn do backend cấp. Bản nháp không bao giờ đi vào cache công khai.

**Phục vụ và deploy**
- Nginx phục vụ file tĩnh tại `/admin/`, có SPA fallback (`try_files ... /admin/index.html`).
- File JS/CSS có hash trong tên: cache lâu dài (`immutable`). `index.html`: `no-cache`.
- Cloudflare bypass cache cho `/admin/*` và `/api/*`.
- Admin build và deploy độc lập với storefront và backend. Không cần Node chạy ở production.

---

## 8. Luồng cập nhật nội dung (cache invalidation)

Đây là luồng quan trọng nhất về độ đúng dữ liệu khi có cache nhiều tầng.

```mermaid
sequenceDiagram
    participant Admin
    participant API as Backend (api)
    participant DB as PostgreSQL
    participant WK as Backend (worker)
    participant MS as Meilisearch
    participant WEB as Next.js
    participant CF as Cloudflare

    Admin->>API: Lưu sản phẩm
    API->>DB: Ghi dữ liệu + cập nhật read model + lưu event (một transaction)
    API-->>Admin: 200 OK
    API->>DB: Listener sau commit: tạo job JobRunr, đánh dấu event đã xử lý
    WK->>DB: JobRunr lấy job
    WK->>MS: Cập nhật document tìm kiếm
    WK->>WEB: POST /internal/revalidate (tags, secret)
    WEB-->>WK: Đã hết hạn cache theo tag
    WK->>WEB: Warm-up: GET các URL bị ảnh hưởng (gọi thẳng origin)
    WK->>CF: Purge theo URL (theo tag nếu thay đổi lan rộng)
    WK->>DB: Job hoàn tất (lỗi thì retry có backoff)
```

### Quy ước tag

| Tag | Gắn vào | Bị vô hiệu khi |
|---|---|---|
| `product:{id}` | Trang sản phẩm, card sản phẩm trên trang danh mục/trang chủ | Sửa sản phẩm |
| `category:{id}` | Trang danh mục | Sửa danh mục, thêm/bớt sản phẩm trong danh mục |
| `brand:{id}` | Trang thương hiệu | Sửa thương hiệu |
| `article:{id}` | Trang bài viết | Sửa bài viết |
| `home` | Trang chủ | Sửa nhóm trang chủ, banner |
| `nav` | Header, menu, footer (mọi trang) | Sửa cây danh mục, menu |

### Các điểm bắt buộc

- **Thứ tự:** revalidate Next.js, rồi warm-up, rồi mới purge Cloudflare. Nếu purge Cloudflare trước, edge sẽ lấy lại bản cũ từ Next.js và cache tiếp.
- Từ Next.js 16, `revalidateTag` có cơ chế stale-while-revalidate tùy profile. Webhook phải dùng cách hết hạn **ngay lập tức** (ví dụ `revalidateTag(tag, { expire: 0 })`). Kiểm tra lại API theo đúng bản Next.js đã chốt.
- **Giới hạn purge của Cloudflare Free** (đã kiểm tra tài liệu Cloudflare, 19/12/2026): mọi gói đều có purge theo URL, tag, hostname, prefix. Gói Free giới hạn purge theo tag/hostname/prefix ở **5 request/phút** (bucket 25), purge theo URL **800 URL/giây**, tối đa 100 mục mỗi request. Giới hạn dùng chung cho mọi zone cùng gói trong một tài khoản.
- Vì vậy trên gói Free: **purge theo URL là cách chính**. Worker dùng luôn danh sách URL đã tính ở bước warm-up. Purge theo tag chỉ dùng cho thay đổi lan rộng (ví dụ `nav`), gom tối đa 100 tag mỗi request.
- Import hàng loạt: không purge từng sản phẩm. Gom theo lô, purge theo URL, cuối lô purge tag `nav`/`home` một lần.
- Gói Free không tùy chỉnh được cache key theo query string (tính năng Enterprise). URL có `utm_*`/`fbclid` sẽ không trúng cache edge nhưng vẫn trúng cache ISR của Next.js. Cân nhắc Transform Rules để bỏ các tham số này (cần kiểm tra giới hạn của gói).
- Lên gói Pro khi: purge bị chặn thường xuyên, cần WAF managed rules đầy đủ, hoặc đo thấy TTFB từ Việt Nam vượt ngân sách.
- Tag `nav` ảnh hưởng mọi trang. Gộp nhiều thay đổi menu trong vài giây thành một lần purge (debounce).
- Mọi bước đều idempotent và có retry. Có dashboard hiển thị event bị kẹt.

---

## 9. Dữ liệu (PostgreSQL)

### 9.1. Khóa và định danh

- Khóa nội bộ: `bigint` identity. Nhỏ, nhanh, index gọn.
- Định danh công khai không đoán được (ví dụ mã RFQ để khách tra cứu): `uuidv7()`.
- Mã RFQ dễ đọc cho nhân viên: `RFQ-2026-000123`, sinh từ sequence riêng.
- Lưu ID nguồn Sapo trong `source_id_mappings` để đối soát và import lặp không tạo trùng.

### 9.2. Slug một cấp

- Nếu URL công khai giữ dạng một cấp `/{slug}` như Sapo, dùng bảng `slugs(slug UNIQUE, entity_type, entity_id)` làm bộ định tuyến chung. Next.js tra bảng này (có cache) để biết slug là sản phẩm, danh mục hay bài viết.
- Đổi slug thì tự động thêm vào `url_redirects` (301).

### 9.3. Read model cho storefront

- Bảng hoặc materialized view denormalize theo từng trang, ví dụ `product_page_view` chứa sẵn breadcrumb, thương hiệu, ảnh, thông số đã format.
- Read model được cập nhật trong cùng transaction với dữ liệu gốc (hoặc qua event nếu tốn kém). Storefront chỉ đọc read model, không join nhiều bảng.

### 9.4. Thông số kỹ thuật

- Thông số không đồng nhất lưu ở `JSONB`, có index GIN.
- Thuộc tính dùng để lọc phổ biến (thương hiệu, điện áp, kích thước…) tách thành cột hoặc bảng `product_attribute_values` có index, đồng thời đưa vào Meilisearch làm facet.

### 9.5. Migration schema

- Flyway. Thay đổi phá vỡ tương thích theo mô hình **expand → migrate → contract** để deploy không gián đoạn khi chạy 2 phiên bản song song.
- Không sửa migration đã chạy ở production.

### 9.6. Vận hành DB

- Bật `pg_stat_statements`, log truy vấn chậm hơn ngưỡng (ví dụ 200 ms).
- Mỗi PR thêm truy vấn mới phải kèm `EXPLAIN (ANALYZE)` trên dữ liệu thử.
- `max_connections` tính theo tổng pool của mọi instance. Có PgBouncer khi có từ 3 instance api trở lên.

### 9.7. Chừa sẵn cho giỏ hàng và đặt hàng (giai đoạn sau)

Giỏ hàng và đặt hàng (không thanh toán online) vẫn nằm trong định hướng nhưng làm sau giai đoạn 1. Những việc sau làm ngay ở giai đoạn 1 để khi thêm giỏ hàng không phải sửa schema hay luồng:

- **Giá:** `price` cho phép null, đặt ở cấp biến thể (null → hiển thị "Liên hệ"), kèm `currency` và `price_visible`. HTML công khai chỉ chứa giá chung. Nếu sau này có giá riêng theo khách (B2B), giá đó lấy bằng API phía client, không đưa vào HTML được cache.
- **Dòng hàng dùng chung:** `quote_items` bây giờ và `order_items` sau này cùng cấu trúc: `product_id`, `variant_id`, ảnh chụp (snapshot) SKU/tên/đơn vị, `quantity`, `unit_price` (snapshot, cho phép null). Snapshot giữ lịch sử đúng khi sản phẩm bị sửa về sau.
- **Một giỏ phía client:** `localStorage` lưu một danh sách dòng hàng duy nhất (`basket`) có số version của schema để nâng cấp về sau. Giai đoạn 1 chỉ có nút "Gửi yêu cầu báo giá". Giai đoạn sau thêm "Đặt hàng" cho các dòng có giá; dòng không có giá vẫn đi đường báo giá.
- **Server không tin dữ liệu client:** khi gửi, server tra lại sản phẩm, trạng thái bán và giá hiện tại; trả về các dòng đã thay đổi để client cập nhật giỏ.
- **Idempotency key cho mọi endpoint gửi** (RFQ bây giờ, đơn hàng sau này): client sinh key, bấm gửi lại hoặc mạng chập chờn không tạo bản ghi trùng.
- **Báo giá → đơn hàng:** luồng trạng thái RFQ có bước "đã báo giá" và "khách chấp nhận", để sau này sales chuyển báo giá thành đơn hàng.
- **Module:** đặt chỗ module `ordering`, tách khỏi `quotation`, giao tiếp qua event (ví dụ `QuoteAccepted` → tạo đơn).
- **Cache edge không bị ảnh hưởng:** giỏ hàng vẫn ở phía client nên HTML vẫn dùng chung. Nếu có tài khoản khách, dữ liệu cá nhân lấy qua `/api/v1/me/*` với `Cache-Control: no-store`.

---

## 10. Tìm kiếm

### 10.1. Thành phần

- **Interface `SearchPort`** trong module `search`, có 2 cài đặt:
  - `MeilisearchAdapter`: mặc định cho storefront.
  - `PostgresSearchAdapter`: dùng `pg_trgm` trên cột `search_key`, làm fallback và dùng cho admin.
- Nếu Meilisearch lỗi hoặc timeout (ví dụ > 300 ms), circuit breaker chuyển sang fallback PostgreSQL. Kết quả có thể kém hơn nhưng không lỗi trang.

### 10.2. Chuẩn hóa

- `search_key` được tạo trong Java: bỏ dấu tiếng Việt (gồm đ → d), chuyển chữ hoa, bỏ `-`, `/`, `.`, khoảng trắng trong mã linh kiện.
- Index cả mã gốc lẫn mã đã chuẩn hóa. Ví dụ `6205-2RS`, `6205 2RS` và `62052RS` đều phải tìm ra cùng một sản phẩm.

### 10.3. Thứ tự xếp hạng

1. Khớp chính xác SKU / mã linh kiện.
2. Khớp tiền tố mã.
3. Khớp tên, thương hiệu, danh mục (cho phép sai chính tả).
4. Ưu tiên phụ: sản phẩm còn bán, có ảnh, có giá.

### 10.4. Đồng bộ

- Cập nhật index qua event outbox (mục 8).
- Job đối soát mỗi đêm so sánh số lượng và checksum giữa PostgreSQL và Meilisearch, lệch thì đánh index lại phần lệch.
- Có job reindex toàn bộ, chạy được mà không gián đoạn: đánh index mới rồi đổi alias/index swap.

---

## 11. Ngân sách hiệu năng

| Chỉ số | Mục tiêu | Đo ở đâu | Kiểm tra |
|---|---|---|---|
| LCP | ≤ 2,0 s (p75, mobile) | RUM + Lighthouse | Lighthouse CI trên PR |
| INP | ≤ 150 ms (p75) | RUM | Theo dõi hằng tuần |
| CLS | ≤ 0,05 (p75) | RUM + Lighthouse | Lighthouse CI trên PR |
| TTFB HTML có cache ở edge | ≤ 100 ms (p75) | RUM | Theo dõi |
| API đọc công khai | ≤ 100 ms (p95, server) | Prometheus | Cảnh báo |
| Gợi ý tìm kiếm | ≤ 50 ms (p95, server) | Prometheus | Cảnh báo |
| JS storefront mỗi trang | ≤ 120 KB gzip | Báo cáo build | CI chặn khi vượt |
| Tỷ lệ cache hit ở edge cho HTML | ≥ 90% | Cloudflare Analytics | Theo dõi |
| Kiểm thử tải | Chịu gấp 10 lần lưu lượng đỉnh dự kiến, không lỗi, p95 trong ngân sách | k6 | Chạy trước mỗi release lớn |

Các con số là **mục tiêu**, chưa phải kết quả đo. Lưu lượng đỉnh dự kiến cần lấy từ GA hoặc Search Console hiện tại (mục 18).

---

## 12. Quan sát hệ thống (observability)

| Loại | Công cụ | Nội dung chính |
|---|---|---|
| Metrics | Micrometer → Prometheus → Grafana | Latency/throughput theo endpoint, pool DB, JVM, độ dài hàng đợi job, event outbox tồn đọng, cache hit L1/L2 |
| Trace | OpenTelemetry (Spring Boot + Next.js) | Trace từ Next.js qua API tới DB |
| Log | Log JSON có `traceId` → Loki | Tìm theo request |
| Lỗi | Sentry hoặc GlitchTip tự host | Lỗi frontend và backend |
| Uptime | Uptime Kuma hoặc dịch vụ ngoài | Trang chủ, API health, admin |
| RUM | Thư viện `web-vitals` gửi về endpoint riêng hoặc GA4 | LCP/INP/CLS thật của khách |

Cảnh báo tối thiểu: p95 vượt ngân sách 10 phút, tỷ lệ lỗi 5xx > 1%, event outbox tồn đọng > 5 phút, disk > 80%, backup thất bại.

---

## 13. Lộ trình scale theo ngưỡng

| Mức | Hạ tầng | Ngưỡng để lên mức tiếp |
|---|---|---|
| **0 — Go-live** | 1 VPS (4 vCPU / 8 GB): Nginx, Next.js ×2, api ×1, worker ×1, PostgreSQL, Redis, Meilisearch, monitoring. Cloudflare phía trước | CPU > 70% kéo dài 15 phút, hoặc p95 vượt ngân sách dù đã tối ưu truy vấn |
| **1** | Tách PostgreSQL sang máy riêng hoặc dịch vụ managed. Thêm instance api và Next.js | Kết nối DB gần bão hòa, hoặc tải đọc chiếm phần lớn thời gian DB |
| **2** | PgBouncer, read replica cho đường đọc, tách Redis và Meilisearch ra máy riêng, nhiều máy app sau load balancer | Cần tự động phục hồi khi một máy chết, hoặc đội deploy nhiều lần mỗi ngày |
| **3** | Orchestrator (Docker Swarm hoặc Kubernetes). Tách module có tải riêng thành service | Đội nhiều nhóm, cần deploy độc lập từng phần |

Thiết kế ở các mục 2, 6 và 9 đảm bảo đi lên từng mức **không phải sửa code nghiệp vụ**, chỉ thay cấu hình và hạ tầng.

---

## 14. Bảo mật

Bổ sung cho mục 9 của Overview:

- Database, Redis và Meilisearch chỉ nghe trong mạng nội bộ Docker. Chỉ Nginx mở cổng 80/443, và chỉ nhận traffic từ dải IP của Cloudflare.
- Endpoint nội bộ (`/internal/revalidate`) không đi qua Nginx public. Xác thực bằng secret và giới hạn theo mạng nội bộ.
- Form RFQ: Cloudflare Turnstile, honeypot, rate limit, kiểm tra đầu vào ở server. Có checkbox đồng ý xử lý dữ liệu cá nhân theo quy định Việt Nam.
- Secret nằm trong biến môi trường hoặc trình quản lý secret, không nằm trong Git. Quét dependency và image trong CI.

---

## 15. Triển khai và môi trường

| Môi trường | Mục đích | Ghi chú |
|---|---|---|
| Local | Phát triển | Docker Compose cho PostgreSQL, Redis, Meilisearch |
| Staging | Nghiệm thu, kiểm thử tải | Dữ liệu import thật đã ẩn thông tin cá nhân. Header `X-Robots-Tag: noindex`, có basic auth |
| Production | Chạy thật | Image đã build và quét ở CI, gắn tag theo commit |

- **CI:** lint, test, test kiến trúc Modulith, kiểm tra OpenAPI client, build image, Lighthouse CI, kiểm tra kích thước bundle.
- **Deploy không gián đoạn:** chạy 2 instance mỗi service, thay lần lượt từng instance sau Nginx (rolling), hoặc blue-green bằng cách chuyển upstream Nginx. Flyway migration chạy trước và phải tương thích ngược (mục 9.5).
- **Graceful shutdown:** Spring và Next.js xử lý xong request đang chạy trước khi tắt. Có health check readiness/liveness.
- **Backup:** `pg_dump` hằng ngày cộng WAL archiving (cho phép khôi phục về một thời điểm) lên R2 khác vùng. Thử restore định kỳ hằng tháng và ghi kết quả.

---

## 16. Bản ghi quyết định kiến trúc (ADR)

Mỗi ADR sẽ tách thành file riêng trong `docs/adr/` khi được duyệt.

| ADR | Quyết định | Lý do | Hệ quả / đánh đổi | Trạng thái |
|---|---|---|---|---|
| 001 | Modular monolith với Spring Modulith | Một dev vận hành được, vẫn tách được service về sau | Cần kỷ luật ranh giới module; test kiến trúc bắt buộc | Đề xuất |
| 002 | PostgreSQL là nguồn dữ liệu chính | JSONB, pg_trgm, độ tin cậy, hệ sinh thái | — | Đề xuất |
| 003 | Meilisearch cho tìm kiếm storefront, PostgreSQL làm fallback | Tìm tức thì, chịu sai chính tả, facet | Thêm một thành phần phải đồng bộ và giám sát | Đề xuất |
| 004 | Redis cho session, rate limit, cache L2, cache handler Next.js | Bắt buộc để chạy nhiều instance stateless | Thêm một thành phần; cần có phương án khi Redis lỗi | Đề xuất |
| 005 | Cache HTML ở Cloudflare và purge theo tag | TTFB thấp, giảm tải VPS | Luồng invalidation phức tạp hơn (mục 8) | Đề xuất |
| 006 | Tách vai trò `api` / `worker` | Việc nặng không ảnh hưởng request của khách, scale riêng | Hai loại container cần giám sát | Đề xuất |
| 007 | Outbox bằng Event Publication Registry, job bằng JobRunr | Không tự viết hàng đợi, có retry và dashboard | Phụ thuộc thư viện; kiểm tra license tính năng | Đề xuất |
| 008 | Admin là React SPA (Vite + Refine + Ant Design) | Cùng hệ sinh thái React/TypeScript với storefront; Refine sinh sẵn khung CRUD; admin không cần SSR/SEO | Không dùng chung code render với storefront | **Đã chốt** (19/12/2026) |
| 009 | Giỏ RFQ và sản phẩm đã lưu ở phía client | HTML giống nhau cho mọi khách nên cache được ở edge | Giỏ không đồng bộ giữa các thiết bị nếu chưa đăng nhập | Đề xuất |
| 010 | Java 25 + virtual threads | Throughput I/O cao, code đồng bộ dễ đọc | Phải giới hạn pool DB đúng cách | Đề xuất |
| 011 | Tạo sẵn biến thể ảnh, phục vụ từ R2 qua CDN | Không tốn CPU VPS cho tối ưu ảnh | Cần job xử lý ảnh và quản lý dung lượng | Đề xuất |
| 012 | OpenAPI sinh từ code, client TypeScript sinh tự động | Không lệch kiểu giữa frontend và backend | CI phải kiểm tra client luôn mới | Đề xuất |
| 013 | Giỏ hàng và đặt hàng làm sau giai đoạn 1; giai đoạn 1 chừa sẵn (giá cho phép null, dòng hàng dùng chung, giỏ phía client, idempotency key) | Go-live sớm hơn mà không phải sửa schema khi thêm giỏ hàng | Có vài trường chưa dùng ngay ở giai đoạn 1 | **Đã chốt** (19/12/2026) |

---

## 17. Rủi ro

| Rủi ro | Khả năng | Tác động | Giảm thiểu |
|---|---|---|---|
| Hệ thống nhiều thành phần so với một dev | Trung bình | Cao | Dùng thư viện có sẵn (Modulith, JobRunr), Compose dùng chung cho mọi môi trường, runbook vận hành |
| Cache nhiều tầng hiển thị dữ liệu cũ | Trung bình | Cao | Luồng mục 8, TTL dự phòng, dashboard event tồn đọng, nút "làm mới trang" trong admin |
| Index tìm kiếm lệch với DB | Trung bình | Trung bình | Job đối soát mỗi đêm, reindex không gián đoạn |
| Mất thứ hạng SEO khi chuyển nền tảng | Trung bình | Cao | Kiểm kê URL, 301 đầy đủ, theo dõi Search Console 4 tuần sau go-live |
| Dữ liệu Sapo thiếu hoặc bẩn | Cao | Trung bình | Import thử nhiều lần, báo cáo lỗi, đối soát trước go-live |
| Ước lượng thời gian thiếu do thêm phần hiệu năng/scale | Trung bình | Trung bình | Tách giai đoạn 1 và 2; phần scale ở mức 1–3 chỉ làm khi đạt ngưỡng |

---

## 18. Câu hỏi cần chốt

| # | Câu hỏi | Ảnh hưởng | Người chốt | Hạn |
|---|---|---|---|---|
| 1 | ~~Chỉ RFQ hay giữ cả giỏ hàng và đặt hàng?~~ **Đã trả lời:** giữ giỏ hàng, làm sau giai đoạn 1 (mục 9.7) | Module `quotation`, `ordering` | OKS | Xong 19/12/2026 |
| 2 | Có tài khoản khách hàng không? Nếu có, ở giai đoạn nào? | Auth phía storefront, cache edge | OKS | — |
| 3 | Lưu lượng hiện tại và lưu lượng đỉnh kỳ vọng trong 2–3 năm? | Mục tiêu kiểm thử tải, cỡ VPS | OKS + dev | — |
| 4 | ~~Gói Cloudflare có hỗ trợ purge theo Cache-Tag không?~~ **Đã trả lời:** Free có đủ, purge theo URL làm cách chính (mục 8) | Luồng mục 8 | Dev | Xong 19/12/2026 |
| 5 | Nhà cung cấp VPS, vùng đặt máy, ngân sách tháng? | Mục 13, 15 | OKS | — |
| 6 | URL Sapo hiện tại có đúng toàn bộ là một cấp `/{slug}` không? | Mục 9.2, redirect | Dev (crawl sitemap) | — |
| 7 | Số lượng thật: sản phẩm, biến thể, danh mục, bài viết, ảnh | Migration, ước lượng | Dev (kiểm kê Sapo) | — |
| 8 | Kênh thông báo RFQ cho sales: email, Zalo OA hay Telegram? | Module `notification` | OKS | — |
