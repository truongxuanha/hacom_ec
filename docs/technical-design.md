# OKS PLATFORM — THIẾT KẾ KỸ THUẬT (TECHNICAL DESIGN)

| Mục | Nội dung |
|---|---|
| Phiên bản | 0.8 (bản nháp) |
| Thay đổi 0.8 | Khớp với [lát cắt trang danh mục](superpowers/specs/2026-12-25-category-page-slice-design.md): phân trang và sắp xếp được cache như trang riêng (mục 7.1); client component của trang danh sách (mục 7.2, 7.3); tag `products` và `categories`, warm-up và purge trang đầu của danh mục (mục 8); số đo mới (mục 8, 11) |
| Thay đổi 0.7 | Khớp với [lát cắt ảnh](superpowers/specs/2026-12-24-media-slice-design.md): chỉ AVIF và một bản JPEG, bỏ WebP; `imgproxy` nội bộ; hai bucket (mục 3, 4, 6.2, 6.3, 7.5, 9.3, 15, ADR-011); số đo LCP mới (mục 11) |
| Thay đổi 0.6 | Khớp với [lát cắt trang sản phẩm](superpowers/specs/2026-12-24-product-detail-slice-design.md): storefront dùng ISR, cache trong bộ nhớ từng instance (mục 3, 7.1, 7.4, ADR-018); module `routing`, slug cũ và mới chung một bảng (mục 5, 9.2, ADR-017); trang sản phẩm không cache ở Valkey (mục 6.4); tag và cách làm mới (mục 8); ngân sách JavaScript 165 KB (mục 11); trả lời câu hỏi số 6 |
| Thay đổi 0.5 | Khớp với nền móng backend đã dựng (spec `docs/superpowers/specs/2026-12-19-backend-foundation-design.md`): phiên bản cụ thể (mục 3); job tạo trong cùng transaction, bỏ Event Publication Registry (mục 6.2, 6.3, 8); UUIDv7 thay `bigint` (mục 9.1); trace/metric qua OTLP, log ECS (mục 12); CI, image có AOT cache, vai trò `migrate` (mục 6.1, 15); thêm ADR-014, 015, 016 |
| Thay đổi 0.4 | Sửa cách chuyển việc từ event sang worker (mục 6.2, 6.3, 8); khung backend đã dựng tại `apps/backend` |
| Thay đổi 0.3 | Giữ giỏ hàng và đặt hàng nhưng làm sau giai đoạn 1; chừa sẵn thiết kế (mục 9.7, ADR-013) |
| Thay đổi 0.2 | Chốt admin dùng React SPA (mục 7.6, ADR-008); cập nhật giới hạn purge của Cloudflare Free đã kiểm tra (mục 8) |
| Ngày | 25/12/2026 (bản 0.8; bản đầu 19/12/2026) |
| Trạng thái | Đề xuất, chờ duyệt |
| Tài liệu liên quan | [Overview.md](../Overview.md) (tổng quan nghiệp vụ, phạm vi, lộ trình); [runbook.md](runbook.md) (vận hành backend); [README backend](../apps/backend/README.md) và [README storefront](../apps/storefront/README.md) (quy ước code) |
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
4. **Module giao tiếp qua API công khai của module hoặc qua event đồng bộ trong cùng transaction:** ranh giới module được kiểm tra tự động. Việc cần chạy nền thì tạo job trong cùng transaction với dữ liệu (mục 6.2, 6.3). Một module có thể tách thành service mà không viết lại.
5. **Request của khách không chờ việc nặng:** import, xử lý ảnh, đồng bộ search, purge cache và AI đều chạy ở worker.
6. **Đo trước khi tối ưu, ngân sách được kiểm tra tự động:** vượt ngân sách hiệu năng thì CI chặn merge.
7. **Có đường lui khi lỗi:** search engine lỗi thì chuyển sang tìm bằng PostgreSQL. Redis lỗi thì cache L1 vẫn phục vụ. Revalidate lỗi thì retry.

---

## 3. Phiên bản công nghệ

Phiên bản của backend được kiểm ngày 19/12/2026, của storefront ngày 24/12/2026. Nguồn sự thật là `apps/backend/pom.xml`, các file `package.json` và `docker-compose.yml`; công cụ kiểm tra build (Error Prone, NullAway, Spotless, JaCoCo, ArchUnit, jMolecules...) cũng ghim ở `pom.xml`. Trong tài liệu này, "Redis" ở các mục khác nghĩa là Redis hoặc Valkey; dự án dùng Valkey.

| Thành phần | Phiên bản | Ghi chú |
|---|---|---|
| Java | 25 LTS | Virtual threads, JEP 491 bỏ hiện tượng pinning khi dùng `synchronized` |
| Spring Boot | 4.2.1 (Framework 7.1.1, Security 7.2.1, Session 4.2.0) | |
| Spring Modulith | 2.2.0 | Kiểm tra ranh giới module; chỉ dùng `spring-modulith-events-jobrunr` để có storage provider tham gia transaction |
| jOOQ | 3.21.10 | Truy cập dữ liệu (ADR-014). Bản mã nguồn mở chỉ hỗ trợ PostgreSQL mới nhất: 3.21 cần PostgreSQL 18 |
| Flyway | 12.11.0 | Do Boot 4.2.1 quản lý; chỉ kiểm thử tới PostgreSQL 18 |
| JobRunr | 9.1.1 | `jobrunr-spring-boot-4-starter` |
| jsoup | 1.24.1 | Làm sạch HTML của mô tả sản phẩm |
| AWS SDK cho Java (S3) | 2.46.7 | Chỉ dùng lệnh ghi file của giao thức S3, nên đổi kho ảnh không phải sửa code |
| imgproxy | 4.0.28 | `darthsim/imgproxy`; tạo các cỡ ảnh, chỉ `worker` gọi (mục 7.5) |
| SeaweedFS cho dev và test | 4.59 | `chrislusf/seaweedfs`; thay R2. Không dùng MinIO vì bản cộng đồng đã ngừng phát hành image |
| Bucket4j, Caffeine | 8.23.0 (Lettuce), 3.3.1 | Rate limit; cache L1 |
| PostgreSQL | 18 | `postgres:18-alpine`. Có sẵn `uuidv7()`, nhưng ID do domain sinh (ADR-015) |
| Valkey | 9.2 | `valkey/valkey:9.2-alpine`, license BSD; thay Redis (Redis 8 dùng license AGPL/kép). Client Lettuce chạy được với cả hai |
| Node.js, pnpm | 26 (`.nvmrc`), 12.30.1 | Storefront, admin build, tooling. Image `node:26` không có corepack: cài pnpm bằng `npm install -g pnpm@12.30.1` |
| `openapi-typescript`, `openapi-fetch` | 7.13.0, 0.17.0 | `apps/packages/api-client` |
| Image runtime | `eclipse-temurin:25-jre` | Có AOT cache của JVM (mục 15) |
| Grafana cho dev | `grafana/otel-lgtm:0.44.0` | Collector, Prometheus, Tempo, Loki, Grafana trong một container |
| Next.js, React | 16.5.3, 19.3.1 | App Router với ISR, không bật `cacheComponents` (ADR-018). Ghim major 16: bản major kế tiếp dự kiến bật Cache Components mặc định |
| Tailwind CSS | 4.3.5 | Token lấy từ prototype, khai trong `app/globals.css` |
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

    API --> DB[(PostgreSQL)]
    API --> R[(Redis<br/>session, rate limit, cache L2)]
    API --> MS[(Meilisearch)]
    S3[(R2 / S3<br/>ảnh gốc, ảnh công khai)]

    WK[Spring Boot - vai trò worker × M] --> DB
    WK --> MS
    WK --> S3
    WK -->|tạo các cỡ ảnh| IMG[imgproxy<br/>nội bộ]
    IMG -->|đọc ảnh gốc| S3
    WK -->|revalidate + warm-up| WEB
    WK -->|purge theo URL / tag| CF
    WK --> MAIL[Email / Zalo OA]

    S3 --> CF
```

### Luồng một request công khai

| Trường hợp | Đường đi | Thời gian kỳ vọng |
|---|---|---|
| Có sẵn ở edge | Cloudflare trả ngay | Thấp nhất, không chạm VPS |
| Không có ở edge, có ISR | Cloudflare → Nginx → Next.js trả HTML đã render sẵn, từ bộ nhớ của instance đó | Thấp |
| Chưa từng render | Next.js gọi API qua mạng nội bộ, render, lưu cache | Chỉ lần đầu |
| Request động (tìm kiếm, gửi RFQ) | Trình duyệt → Cloudflare → Nginx → `/api/*` | Theo ngân sách API |

---

## 5. Cấu trúc repository

```text
hacom_ec/
├── apps/
│   ├── storefront/              # Next.js; test Playwright ở e2e/, component dùng chung ở components/ui/
│   ├── admin/                   # Vite + React SPA
│   ├── backend/                 # Spring Boot (một codebase, ba vai trò api/worker/migrate)
│   │   └── src/main/java/vn/oks/
│   │       ├── catalog/         # sản phẩm, danh mục, thương hiệu, thuộc tính, read model
│   │       ├── content/         # bài viết, trang tĩnh, banner, nhóm trang chủ
│   │       ├── quotation/       # RFQ, công ty, liên hệ, trạng thái
│   │       ├── ordering/        # giỏ hàng, đơn hàng (giai đoạn sau, chưa tạo code)
│   │       ├── routing/         # slug duy nhất toàn site, slug cũ chuyển hướng
│   │       ├── search/          # SearchPort, đồng bộ index, fallback PostgreSQL
│   │       ├── media/           # upload, tạo biến thể ảnh, object storage
│   │       ├── identity/        # người dùng admin, vai trò, quyền, audit log
│   │       ├── notification/    # email, Zalo OA / Telegram
│   │       ├── delivery/        # revalidate Next.js, purge Cloudflare, warm-up
│   │       ├── migration/       # nhập danh mục và sản phẩm từ file JSON; sau này: export của Sapo
│   │       ├── platform/        # hạ tầng kỹ thuật dùng chung: ghi dữ liệu, HTTP ra ngoài, khóa bí mật, cache, rate limit
│   │       └── shared/          # kiểu dùng chung, lỗi, quy tắc chữ nhập vào
│   └── packages/
│       └── api-client/          # TypeScript client sinh từ OpenAPI
├── .github/                     # workflow CI (backend, api-client, storefront) và dependabot.yml
├── infra/
│   └── postgres/init/           # tạo user oks_migrator, oks_app cho DB dev và test
├── infrastructure/
│   ├── nginx/
│   ├── docker/
│   ├── monitoring/              # Prometheus, Grafana, Loki/OTel collector
│   └── backup/
├── scripts/                     # chạy pnpm và Playwright bằng Docker
├── tools/                       # kiểm kê site Sapo (baseline), tạo dữ liệu dev (seed)
├── tests/
│   └── load/                    # kịch bản k6 (chưa có)
├── docs/
│   ├── technical-design.md
│   ├── runbook.md               # vận hành backend
│   └── adr/
└── docker-compose.yml
```

Không tạo `packages/ui`: storefront dùng Tailwind, admin dùng Ant Design, gần như không có component dùng chung giữa hai bên. Trong từng bên thì có: [`components/ui`](../apps/storefront/README.md#component-dùng-chung) của storefront và [phần dùng chung](../apps/backend/README.md#phần-dùng-chung) của backend, xem hai bảng này trước khi viết mới. Module `ai` sẽ thêm vào ở giai đoạn 2.

---

## 6. Backend

### 6.1. Ba vai trò từ một codebase

| Vai trò | Spring profile | Làm gì | Scale |
|---|---|---|---|
| `api` | `api` | Phục vụ REST cho storefront và admin; tạo job nhưng không chạy job | Theo số request |
| `worker` | `worker` | Chạy job nền (JobRunr), lịch chạy định kỳ; mở dashboard JobRunr ở cổng nội bộ 8000 | Theo độ dài hàng đợi |
| `migrate` | `migrate` | Chạy Flyway bằng user `oks_migrator` rồi thoát; không mở cổng | Chạy một lần mỗi lần deploy, trước `api` và `worker` |

Cùng một file jar và một image Docker. Vai trò `api` không chạy job nền, vai trò `worker` không mở cổng public. Môi trường chọn bằng profile `local` hoặc `prod`; `aot-training` chỉ dùng lúc build image (mục 15). Xem ADR-016 và [runbook](runbook.md).

### 6.2. Ranh giới module và event

- Dùng **Spring Modulith**. Test kiến trúc chặn module gọi trực tiếp vào phần nội bộ (internal) của module khác; trong module, cấu trúc hexagonal (domain / application / adapter) cũng được build kiểm tra.
- Module chỉ gọi nhau qua API công khai của module hoặc qua **domain event**.
- Event nghiệp vụ dùng `ApplicationEventPublisher`, và listener chạy **đồng bộ, trong cùng transaction** với thao tác. Việc của listener là cập nhật dữ liệu liên quan (ví dụ read model), hoặc **tạo job** nếu việc cần chạy nền.
- **Không dùng Event Publication Registry** (bảng `event_publication`, listener bất đồng bộ sau commit, staleness monitor). Registry chỉ gửi event cho listener có mặt trong tiến trình phát event, nên worker không đọc được; cách đó cần thêm một bước (listener tạo job sau commit). Tạo job trong cùng transaction bỏ được cả bước đó (ADR-007).
- Event đã có: `ProductsChanged` (một event cho mỗi lần sửa hoặc mỗi lô nhập, module `delivery` nghe để tạo job làm mới trang); `CategoriesChanged` (danh mục được thêm hoặc sửa, tối đa một event cho mỗi lô nhập, module `delivery` nghe để làm mới trang của chúng và mọi trang có danh mục); `PicturesReady` (ảnh đã ở kho riêng, module `catalog` nghe để dựng lại các trang dùng ảnh đó). Ví dụ sẽ thêm: `ArticlePublished`, `QuoteRequestSubmitted`.

### 6.3. Job nền

- Dùng **JobRunr** (lưu trên PostgreSQL, có dashboard; có starter cho Spring Boot 4). Phương án thay thế: db-scheduler.
- **Job được tạo trong cùng transaction với dữ liệu nghiệp vụ:** commit thì có job, rollback thì không có job. Thư viện `spring-modulith-events-jobrunr` bọc `DataSource` của JobRunr để lệnh tạo job tham gia transaction đang chạy của Spring (trong JobRunr bản thường, tính năng này chỉ có ở bản Pro). Test chứng minh nó chạy đúng với JobRunr 9.1.1, vốn mới hơn bản thư viện được biên dịch cùng.
- Code ở tầng application gọi port `BackgroundJobs` (trong `shared`; cài đặt bằng JobRunr nằm trong `platform`), nên domain và application không phụ thuộc framework.
- Vai trò `api` chỉ **tạo job**; chỉ vai trò `worker` bật background job server để **chạy job**. Scale worker bằng cách thêm instance.
- Bảng JobRunr nằm ở schema `jobrunr`, do migration Flyway tạo (script sinh bằng công cụ chính thức của JobRunr), không do JobRunr tự tạo: nhờ vậy `oks_app` không cần quyền DDL (ADR-016).
- Chuỗi đảm bảo không mất việc: dữ liệu và job commit cùng nhau → job nằm trong DB → worker lấy job, retry nếu lỗi.
- Mọi job phải **idempotent**: chạy lại không tạo dữ liệu trùng. Retry mặc định 10 lần với backoff tăng dần, quá số lần thì chuyển vào trạng thái lỗi để xử lý thủ công.
- Giới hạn số job chạy đồng thời (`JOBRUNR_WORKER_COUNT`, thấp hơn pool DB). Giới hạn riêng theo loại job làm khi có job loại đó: ảnh đã có, tối đa 2 ảnh cùng lúc cho mọi `worker` cộng lại, giữ bằng chỗ có thời hạn trong database.
- Job định kỳ dùng recurring job của JobRunr, không dùng `@Scheduled`, vì chỉ JobRunr bảo đảm job chạy đúng một nơi khi có nhiều worker. Job định kỳ đầu tiên dọn khóa idempotency hết hạn.

### 6.4. Cache trong backend

| Tầng | Công nghệ | Dùng cho | Vô hiệu hóa |
|---|---|---|---|
| L1 | Caffeine, trong từng tiến trình | Cây danh mục, menu, cấu hình, thương hiệu | TTL ngắn (mặc định 30 giây) và nhận tin hủy qua Valkey pub/sub (kênh `oks:cache:invalidate`) |
| L2 | Valkey | Kết quả truy vấn tốn kém | Theo key khi ghi: xóa ở L2 rồi phát tin hủy L1 |

**Trang sản phẩm không dùng cache này.** Next.js đã giữ cả trang, còn backend chỉ đọc một dòng `product_page_view` theo khóa; thêm một tầng là thêm một chỗ phải làm mới.

Không cache dữ liệu riêng tư hoặc dữ liệu admin ở tầng dùng chung. Valkey ngừng thì L1 vẫn phục vụ đến hết TTL, request không lỗi. Quy tắc cho người viết cache: [README backend](../apps/backend/README.md#cache).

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

- Admin đăng nhập bằng session cookie `OKS_SESSION` lưu ở Valkey (Spring Session Data Redis, repository dạng indexed để hủy được mọi session của một người dùng), cờ `HttpOnly`, `Secure` (ở `prod`), `SameSite=Lax`; bảo vệ CSRF bằng cookie `XSRF-TOKEN` và header `X-XSRF-TOKEN`. Mật khẩu băm bằng Argon2id.
- Admin, API và storefront chạy cùng domain qua Nginx nên không cần CORS.
- RBAC: vai trò → quyền → kiểm tra quyền ở tầng service (`@PreAuthorize`). Mọi thao tác ghi đều có audit log.
- Rate limit ba lớp: Cloudflare WAF, Nginx `limit_req`, Bucket4j dùng Redis theo endpoint. Endpoint gửi RFQ và đăng nhập có giới hạn chặt hơn; riêng đăng nhập còn đếm số lần sai theo email và IP và khóa 30 phút khi vượt ngưỡng (10 lần sai theo email; xem [runbook](runbook.md)). Next.js đọc cho mọi khách từ một địa chỉ, nên gửi key nội bộ trong `X-OKS-Internal-Key` để không bị tính vào nhóm `public-read`; key không mở thêm quyền nào.

---

## 7. Frontend: storefront (Next.js) và admin (React SPA)

### 7.1. Chiến lược render

| Trang | Render | Cache Next.js | Cache Cloudflare |
|---|---|---|---|
| Trang chủ, danh mục, sản phẩm, thương hiệu, bài viết | ISR theo tag: dựng ở lượt xem đầu, không dựng lúc build | Có, hạn dự phòng 1 giờ | Có, purge theo URL |
| Trang tĩnh, chính sách | Tĩnh | Có | Có |
| Danh mục, tất cả sản phẩm có `?page=` hoặc `?sort=` | ISR như trên, mỗi tổ hợp hợp lệ là một trang | Có, hạn dự phòng 1 giờ | Có, không purge: cũ tối đa 1 giờ |
| Danh mục có bộ lọc (chưa làm) | Tổ hợp phổ biến cache, còn lại render động | Giới hạn theo query | Chỉ cache tổ hợp lọc được cho phép (whitelist) |
| Tìm kiếm | Khung trang tĩnh, kết quả gọi API từ client | Không | Không |
| Giỏ RFQ, gửi RFQ | Client component | Không | Bypass |

Đã có trang sản phẩm, trang danh mục và `/collections/all`; các trang khác chưa làm.

**Phân trang và sắp xếp:** trang đọc `searchParams` thì Next.js render động và không cache. Vì vậy `rewrites` trong `next.config.ts` đổi `?page=` và `?sort=` hợp lệ thành đường dẫn nội bộ `/{slug}/view/{sort}/{page}`, mỗi tổ hợp là một trang ISR. Địa chỉ khách thấy không đổi, và gọi thẳng đường dẫn nội bộ nhận `404`. Tham số lạ hoặc sai bị bỏ qua, nên không tạo thêm bản cache. Sản phẩm có `?page=` hay `?sort=` vẫn hiện bình thường nhưng không được giữ lại. Chi tiết: [README storefront](../apps/storefront/README.md#địa-chỉ-của-danh-sách).

Không dùng `"use cache"`: đã thử, slug lạ và slug đã đổi trả `200` thay vì `404` và `308`, và HTML có `no-store` nên Cloudflare không giữ được (ADR-018).

### 7.2. Trạng thái phía client

- Giỏ (giai đoạn 1 là giỏ RFQ, sau này dùng chung cho giỏ hàng, xem mục 9.7) và sản phẩm đã lưu nằm ở `localStorage`. Số lượng trên header được render ở client, nên HTML vẫn giống nhau với mọi khách.
- Số trang và thứ tự của danh sách nằm trong URL, không trong state phía client. Vì vậy Back, Forward, gửi link và tắt JavaScript đều cho đúng trang.
- Khi gửi RFQ, client gửi danh sách lên `POST /api/v1/quote-requests`. Server kiểm tra lại mọi mã sản phẩm và số lượng.
- Storefront công khai không đặt cookie session. Request có cookie session admin thì bypass cache edge.

### 7.3. Chỉ dùng client component ở chỗ cần tương tác

- Server Component cho nội dung. Client Component chỉ cho carousel kéo, bộ lọc, giỏ RFQ, ô tìm kiếm. Trang danh sách có thêm hai cái nhỏ: ô sắp xếp, và phần đọc số trang, thứ tự cho trình đọc màn hình.
- Không tải thư viện UI nặng vào storefront. Theo dõi kích thước bundle trong CI (mục 11).

### 7.4. Chạy nhiều instance

- **Mỗi instance có cache riêng trong bộ nhớ** (`lib/page-cache.ts`, tối đa 256 MB, không ghi ra đĩa). Worker làm mới từng instance theo địa chỉ khai trong `OKS_STOREFRONT_ORIGINS`, nên nhiều instance vẫn đúng mà chưa cần cache chung.
- Cache chung trên Valkey là việc của lát cắt triển khai, khi số instance làm việc dựng lại trang trở nên tốn kém. Khi đó phải giữ quy tắc của `page-cache.ts`: trang dựng từ dữ liệu đọc trước khi tag hết hạn thì không được dùng.
- Next.js gọi backend qua mạng nội bộ Docker (`http://api:8080`), không đi vòng qua Internet.

### 7.5. Ảnh

**Đã có cho sản phẩm** ([spec](superpowers/specs/2026-12-24-media-slice-design.md), [vận hành](runbook.md#13-ảnh-sản-phẩm)). Upload từ admin, ảnh bài viết và trang chủ đi cùng các lát cắt đó, dùng lại phần xử lý này.

- **Các cỡ:** AVIF rộng 160, 320, 480, 640, 960, 1280 px, không phóng to ảnh gốc; và một JPEG rộng tối đa 1200 px cho ảnh chia sẻ link và trình duyệt không đọc được AVIF. Không có WebP: mọi trình duyệt website hỗ trợ đều đọc được AVIF, nên bỏ nó giảm gần nửa số file.
- **Hai bucket:** ảnh gốc ở bucket riêng tư, để tạo lại khi đổi cỡ hay định dạng; các cỡ ở bucket công khai qua CDN. Ảnh công khai không còn thông tin ẩn như vị trí chụp.
- **Địa chỉ** là `<địa chỉ kho ảnh>/i/<SHA-256 của ảnh gốc>/<rộng>.avif`. Nội dung đổi thì địa chỉ đổi, nên CDN và trình duyệt giữ một năm và không bao giờ phải purge ảnh.
- **Luồng:** lưu sản phẩm → `media` ghi địa chỉ nguồn và tạo job trong cùng transaction → `worker` tải, kiểm, lưu gốc, nhờ `imgproxy` tạo các cỡ → event `PicturesReady` → `catalog` dựng lại các trang dùng ảnh → làm mới website (mục 8). Chưa xong hoặc bị từ chối thì trang dùng địa chỉ nguồn. Ảnh của bản nháp cũng được tải, để không mất khi hủy Sapo và có sẵn lúc đăng.
- **`imgproxy`** chạy trong mạng nội bộ, chỉ `worker` gọi, chỉ đọc bucket ảnh gốc. Thư viện giải mã ảnh nằm ngoài tiến trình Java, nên ảnh hỏng không làm sập `worker`.
- **An toàn:** chỉ tải qua `https` từ danh sách host cho phép, kể cả khi bị chuyển hướng; tối đa 20 MB và 50 triệu điểm ảnh; nhận JPEG, PNG, WebP, GIF theo nội dung file, không nhận SVG.
- **Website** dùng `<picture>` với `srcset` và `sizes`, trình duyệt tự chọn cỡ. Không dùng tính năng tối ưu ảnh của Next.js, để không tốn CPU của VPS. Ảnh có `width` và `height` thật; ảnh dưới màn hình tải lazy.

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
    API->>DB: Ghi dữ liệu + cập nhật read model + tạo job JobRunr (một transaction)
    API-->>Admin: 200 OK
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
| `slug:{slug}` | Kết quả tra slug, kể cả 404 và chuyển hướng | Slug được thêm, đổi, ẩn hoặc hiện |
| `product:{id}` | Trang sản phẩm | Sửa sản phẩm |
| `category:{id}` | Trang danh mục, ở mọi số trang và thứ tự; khối sản phẩm liên quan | Sản phẩm vào, ra, đổi thẻ hay thương hiệu, với mọi danh mục chứa nó trước và sau khi sửa, kể cả cấp cha. Sửa phần khác, như mô tả, thì không |
| `products` | `/collections/all`, ở mọi số trang và thứ tự | Sản phẩm được đăng, ẩn, đổi thẻ hoặc đổi danh mục (trang này hiện số sản phẩm của danh mục cấp một) |
| `categories` | Mọi trang danh mục và `/collections/all` | Một danh mục được thêm hoặc sửa |
| `brand:{id}` | Trang thương hiệu | Sửa thương hiệu |
| `article:{id}` | Trang bài viết | Sửa bài viết |
| `home` | Trang chủ | Sửa nhóm trang chủ, banner |
| `nav` | Header, menu, footer (mọi trang) | Sửa cây danh mục, menu |

Đã có năm tag đầu; `/internal/revalidate` từ chối cả request nếu có tag khác. Vì vậy storefront biết tag mới phải chạy trước `worker` gửi tag đó ([runbook, mục 1](runbook.md#1-thứ-tự-deploy)). Các tag còn lại thêm cùng trang của chúng.

### Các điểm bắt buộc

- **Thứ tự:** revalidate Next.js, rồi warm-up, rồi mới purge Cloudflare. Nếu purge Cloudflare trước, edge sẽ lấy lại bản cũ từ Next.js và cache tiếp. Warm-up có giới hạn thời gian cho mỗi instance (mặc định 30 giây), để purge không phải chờ lâu.
- **Tag phải hết hạn ngay.** `/internal/revalidate` dùng `expireTags` của `lib/page-cache.ts`, không dùng `revalidateTag` của Next.js: hàm đó không chờ trang đang được làm mới dở, và bản cũ có thể được lưu lại thêm 1 giờ. Trả `204` là xong; `503` là còn trang cũ, worker gửi lại.
- **Thời gian:** worker hỏi hàng đợi 5 giây một lần, nên trang đổi sau 0 đến 5 giây cộng thời gian chạy. Đo ở máy dev: trang sản phẩm, 10 lần sửa (24/12/2026), trung vị 2,96 giây, chậm nhất 4,96 giây; trang danh mục, 40 lần (25/12/2026). Tiêu chí 4 của lát cắt trang danh mục chưa đạt trọn: 39 trên 40 lần trong 5 giây, trung vị 2,61 giây, chậm nhất 5,04 giây. 5 giây là mức hỏi thấp nhất JobRunr cho phép, nên không bảo đảm được mọi lần đều dưới 5 giây.
- **Trang danh sách:** warm-up và purge chỉ gồm trang đầu của các danh mục bị ảnh hưởng, và `/collections/all`. Danh mục đổi thì gồm trang đầu của mọi danh mục, vì tên và số lượng hiện ở nhiều trang; chỉ có vài chục trang và việc này hiếm. Trang 2 trở đi và các thứ tự khác mới ngay ở Next.js, còn ở Cloudflare cũ tối đa 1 giờ. Purge hết thì mỗi lần sửa tốn hàng chục URL.
- **Giới hạn purge của Cloudflare Free** (đã kiểm tra tài liệu Cloudflare, 19/12/2026): mọi gói đều có purge theo URL, tag, hostname, prefix. Gói Free giới hạn purge theo tag/hostname/prefix ở **5 request/phút** (bucket 25), purge theo URL **800 URL/giây**, tối đa 100 mục mỗi request. Giới hạn dùng chung cho mọi zone cùng gói trong một tài khoản.
- Vì vậy trên gói Free: **purge theo URL là cách chính**. Worker dùng luôn danh sách URL đã tính ở bước warm-up. Purge theo tag chỉ dùng cho thay đổi lan rộng (ví dụ `nav`), gom tối đa 100 tag mỗi request.
- Import hàng loạt: không tạo job cho từng sản phẩm. Gom tối đa 100 tag mỗi job, purge theo URL.
- Phần purge Cloudflare đã viết (theo URL) nhưng **mới thử với server giả**. Trang sản phẩm khác đang hiện thẻ của sản phẩm vừa sửa (khối liên quan) sẽ mới ngay ở Next.js, còn ở Cloudflare thì cũ tới khi hết hạn.
- Gói Free không tùy chỉnh được cache key theo query string (tính năng Enterprise). URL có `utm_*`/`fbclid` sẽ không trúng cache edge nhưng vẫn trúng cache ISR của Next.js. Cân nhắc Transform Rules để bỏ các tham số này (cần kiểm tra giới hạn của gói).
- Lên gói Pro khi: purge bị chặn thường xuyên, cần WAF managed rules đầy đủ, hoặc đo thấy TTFB từ Việt Nam vượt ngân sách.
- Tag `nav` ảnh hưởng mọi trang. Gộp nhiều thay đổi menu trong vài giây thành một lần purge (debounce).
- Mọi bước đều idempotent và có retry. Dashboard JobRunr hiển thị job lỗi và job tồn đọng.

---

## 9. Dữ liệu (PostgreSQL)

### 9.1. Khóa và định danh

- Khóa của mọi aggregate: **UUIDv7 do domain sinh** (`UuidCreator.getTimeOrderedEpoch()`, thư viện `uuid-creator`), lưu bằng kiểu `uuid` của PostgreSQL. Aggregate có định danh ngay khi được tạo, không chờ DB sinh; UUIDv7 tăng dần theo thời gian nên index B-tree vẫn chèn tuần tự; không đoán được nên đưa thẳng ra URL công khai cũng an toàn (ADR-015). Không dùng `bigint` identity.
- Mã RFQ dễ đọc cho nhân viên: `RFQ-2026-000123`, sinh từ sequence riêng.
- Lưu ID nguồn Sapo trong `source_id_mappings` để đối soát và import lặp không tạo trùng.
- Cột chung của bảng aggregate: `id uuid`, `version bigint` (khóa lạc quan, tự viết trong adapter), `created_at`/`updated_at timestamptz`, `created_by`/`updated_by uuid null`. Mọi cột thời gian là `timestamptz`.

### 9.2. Slug một cấp

- URL công khai giữ dạng một cấp `/{slug}` như Sapo. Module `routing` giữ mọi slug của site trong một bảng `routing.slugs(slug PK, entity_type, entity_id, is_current, visible)`. Next.js gọi `GET /api/v1/routes/{slug}` (có cache) để biết slug là loại trang nào.
- Đổi slug thì slug cũ ở lại bảng này và chuyển hướng **308** thẳng tới slug hiện tại, dù đã đổi bao nhiêu lần. Không có bảng redirect riêng: khóa chính tự ngăn một slug vừa là trang này vừa là redirect của trang khác.
- Slug đang dùng, hoặc là slug cũ của thực thể khác, thì bị từ chối (`409 routing.slug-taken`).

### 9.3. Read model cho storefront

- Bảng denormalize theo từng trang. Đã có `catalog.product_page_view`: một dòng JSON cho mỗi sản phẩm đang hiện, gồm breadcrumb, thương hiệu, ảnh và các cỡ của nó, thông số. Bản nháp không có dòng nào. Bảng `catalog.product_pictures` giữ địa chỉ nguồn của mọi ảnh của mọi sản phẩm, kể cả bản nháp, để tìm ra trang phải dựng lại khi ảnh xong và sản phẩm nào dùng một ảnh lỗi.
- `catalog.category_products`: một dòng cho mỗi cặp (danh mục, sản phẩm đang hiện), tính cả các cấp cha, để trang danh mục đọc danh sách từ một index. Projector của `product_page_view` cũng dựng bảng này.
- Read model được dựng lại trong cùng transaction với dữ liệu gốc. `revision` chỉ tăng khi nội dung thật sự đổi, và là `ETag` của API công khai. Giá đang ẩn không được ghi vào đây.

### 9.4. Thông số kỹ thuật

- Thông số không đồng nhất lưu ở `JSONB`, có index GIN.
- Thuộc tính dùng để lọc phổ biến (thương hiệu, điện áp, kích thước…) tách thành cột hoặc bảng `product_attribute_values` có index, đồng thời đưa vào Meilisearch làm facet.

### 9.5. Migration schema

- Flyway, mỗi module một schema, file ở `db/migration/<module>/`, chạy bằng vai trò `migrate` trước khi deploy (ADR-016). Thay đổi phá vỡ tương thích theo mô hình **expand → migrate → contract** để deploy không gián đoạn khi chạy 2 phiên bản song song.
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

- Cập nhật index qua job JobRunr tạo trong cùng transaction với thay đổi dữ liệu (mục 8).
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
| JS storefront mỗi trang | ≤ 165 KB gzip | `check:bundle` mở trang sản phẩm và trang danh mục bằng Chromium | CI báo lỗi khi vượt |
| Tỷ lệ cache hit ở edge cho HTML | ≥ 90% | Cloudflare Analytics | Theo dõi |
| Kiểm thử tải | Chịu gấp 10 lần lưu lượng đỉnh dự kiến, không lỗi, p95 trong ngân sách | k6 | Chạy trước mỗi release lớn |

**JavaScript:** trang Next.js gần như trống đã tải 140 KB, nên mục tiêu 120 KB trước đây không đạt được với App Router. Chủ dự án chốt 165 KB ngày 24/12/2026. Trang sản phẩm và trang danh mục hiện là 153,8 KB.

**LCP đạt ở máy dev, chưa đo ở production.** Đo ngày 25/12/2026, Lighthouse giả lập điện thoại: LCP trung vị 5 lượt của bốn trang thật là 1,50, 1,58, 1,73 và 1,73 s, CLS không quá 0,004. Đo cùng cách và cùng ngày: trang danh mục (126 sản phẩm) 0,91 s, trang 2 của nó 0,91 s, `/collections/all` 1,43 s, CLS 0,002. Đo lại ba trang sản phẩm khi đã có trang danh mục: 1,52, 1,81 và 1,81 s, CLS không quá 0,004. Trước khi có kho ảnh riêng, bốn trang sản phẩm đó là 1,97 đến 3,53 s. Trong lần đo này kho ảnh nằm cùng máy, nên phải đo lại khi ảnh đi qua CDN thật. `storefront-lighthouse` chưa phải check bắt buộc cho tới khi biết độ dao động trên GitHub (runbook, mục 10).

Các con số trong bảng là **mục tiêu**, chưa phải kết quả đo. Lưu lượng đỉnh dự kiến cần lấy từ GA hoặc Search Console hiện tại (mục 18).

---

## 12. Quan sát hệ thống (observability)

| Loại | Công cụ | Nội dung chính |
|---|---|---|
| Trace | OpenTelemetry qua OTLP (`spring-boot-starter-opentelemetry`), lan truyền W3C `traceparent`; Next.js nối vào sau | Trace từ Next.js qua API tới DB. Lấy mẫu 100% ở dev, 10% ở `prod`. Spring Modulith tạo span theo module |
| Metrics | Micrometer qua OTLP, đồng thời `/actuator/prometheus` ở cổng nội bộ 8081 → Grafana | Latency/throughput theo endpoint, pool DB, JVM, job JobRunr theo trạng thái, số request bị rate limit, số response idempotency được phát lại, cache hit/miss theo tầng |
| Log | JSON chuẩn ECS ra stdout ở `prod`, mỗi dòng có `trace.id` và `span.id` → Loki | Tìm theo request. Việc thu log (Loki) thuộc task hạ tầng; đẩy log qua OTLP chưa dùng vì bộ chuyển log còn alpha |
| Lỗi | Sentry hoặc GlitchTip tự host | Lỗi frontend và backend. Response lỗi của API có `traceId` |
| Uptime | Uptime Kuma hoặc dịch vụ ngoài | Trang chủ, API health, admin |
| RUM | Thư viện `web-vitals` gửi về endpoint riêng hoặc GA4 | LCP/INP/CLS thật của khách |

Health check ở cổng 8081: liveness chỉ phụ thuộc trạng thái ứng dụng; readiness gồm PostgreSQL và Valkey. Readiness không nên dùng để load balancer ngừng chuyển traffic (xem [runbook](runbook.md)). Ở máy dev, container `grafana/otel-lgtm` nhận OTLP ở cổng 4317/4318 và mở Grafana ở cổng 3000.

Cảnh báo tối thiểu: p95 vượt ngân sách 10 phút, tỷ lệ lỗi 5xx > 1%, job JobRunr lỗi hoặc tồn đọng > 5 phút, bộ nhớ Valkey > 80%, disk > 80%, backup thất bại.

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
- Mô hình đe dọa của backend (session lưu dạng JDK serialization trên Valkey, proxy tin cậy, cổng quản trị, khóa đăng nhập) và các việc hạ tầng phải làm: [runbook](runbook.md).

---

## 15. Triển khai và môi trường

| Môi trường | Mục đích | Ghi chú |
|---|---|---|
| Local | Phát triển | Docker Compose (`docker-compose.yml` ở thư mục gốc) cho PostgreSQL 18, Valkey 9.2, kho ảnh SeaweedFS, imgproxy và Grafana LGTM, chỉ bind `127.0.0.1`; Meilisearch thêm khi module search có |
| Staging | Nghiệm thu, kiểm thử tải | Dữ liệu import thật đã ẩn thông tin cá nhân. Header `X-Robots-Tag: noindex`, có basic auth. Storefront cần **bản build riêng** cho staging và production, vì header này được ghi lúc build |
| Production | Chạy thật | Image đã build và quét ở CI, gắn tag theo commit |

- **CI (GitHub Actions):**
  - `backend.yml`: `./mvnw -B verify` (format, NullAway, mọi tầng test, test kiến trúc Modulith, độ phủ, hợp đồng OpenAPI); rồi build image từ **đúng jar vừa qua `verify`**, quét Trivy (fail khi có lỗ hổng HIGH/CRITICAL đã có bản vá; ngoại lệ duy nhất là 5 lỗ hổng của `/usr/bin/pebble` trong base image, có hạn đến 05/01/2027, runbook mục 10); trên `main` đẩy image lên GHCR, tag theo commit SHA.
  - `api-client.yml`: sinh client, kiểm file sinh ra không lệch bản đã commit, typecheck, chạy test.
  - `storefront.yml`: typecheck, lint, Vitest, build, test trên bản production, Playwright, ngân sách JavaScript; Lighthouse ở job riêng.
  - Kiểm thử tải thuộc task go-live. Đo nhẹ ở máy dev: runbook mục 12.
  - Mọi action ghim theo mã commit; Dependabot cập nhật Maven, npm, GitHub Actions và Docker hằng tuần.
- **Image:** `eclipse-temurin:25-jre`, chạy bằng user không phải root, jar tách lớp. Bước sinh code jOOQ và bước test cần Docker mà Dockerfile không có, nên image **chép jar đã build và test bên ngoài**, không build từ mã nguồn. Stage chạy nâng cấp gói hệ điều hành lúc build (`apt-get upgrade`), nên build phụ thuộc ngày build. Có **AOT cache của JVM** tạo bằng một lần chạy luyện lúc build (profile `aot-training`, không cần database hay Valkey): khởi động `api` nhanh hơn khoảng 39% (trung vị 3,95 giây so với 6,45 giây, số đo ở README backend). Image **không** dùng `--launcher` (spec ghi có): với launcher, lợi ích của AOT cache nhỏ hơn (vai trò `migrate`: 22% so với 34%). Đặt lại `JAVA_TOOL_OPTIONS` lúc chạy sẽ thay cả chuỗi của image, nên phải giữ `-XX:AOTCache=/app/app.aot`.
- **Deploy không gián đoạn:** chạy 2 instance mỗi service, thay lần lượt từng instance sau Nginx (rolling), hoặc blue-green bằng cách chuyển upstream Nginx. **Vai trò `migrate` chạy trước và phải xong (mã thoát 0)** rồi mới đổi `api` và `worker`; migration phải tương thích ngược (mục 9.5). `api` và `worker` ở `prod` chỉ kiểm tra schema, và dừng ngay khi nó cũ hơn code.
- **Graceful shutdown:** Spring và Next.js xử lý xong request đang chạy trước khi tắt. Có health check readiness/liveness (mục 12).
- **Backup:** `pg_dump` hằng ngày cộng WAL archiving (cho phép khôi phục về một thời điểm) lên R2 khác vùng. Thử restore định kỳ hằng tháng và ghi kết quả.

---

## 16. Bản ghi quyết định kiến trúc (ADR)

Mỗi ADR sẽ tách thành file riêng trong `docs/adr/` khi được duyệt.

| ADR | Quyết định | Lý do | Hệ quả / đánh đổi | Trạng thái |
|---|---|---|---|---|
| 001 | Modular monolith với Spring Modulith | Một dev vận hành được, vẫn tách được service về sau | Cần kỷ luật ranh giới module; test kiến trúc bắt buộc | Đề xuất |
| 002 | PostgreSQL là nguồn dữ liệu chính | JSONB, pg_trgm, độ tin cậy, hệ sinh thái | — | Đề xuất |
| 003 | Meilisearch cho tìm kiếm storefront, PostgreSQL làm fallback | Tìm tức thì, chịu sai chính tả, facet | Thêm một thành phần phải đồng bộ và giám sát | Đề xuất |
| 004 | Redis cho session, rate limit, cache L2; cache chung của Next.js để sau (mục 7.4) | Bắt buộc để chạy nhiều instance stateless | Thêm một thành phần; cần có phương án khi Redis lỗi | Đề xuất |
| 005 | Cache HTML ở Cloudflare, purge theo URL là chính (mục 8) | TTFB thấp, giảm tải VPS | Luồng invalidation phức tạp hơn (mục 8) | Đề xuất |
| 006 | Tách vai trò `api` / `worker`, cộng vai trò `migrate` chạy một lần mỗi lần deploy | Việc nặng không ảnh hưởng request của khách, scale riêng; migration không tranh nhau giữa các instance và không bị timeout của `api` cắt | Hai loại container cần giám sát, thêm một bước deploy | Đề xuất (bổ sung `migrate` ở 0.5) |
| 007 | Job bằng JobRunr, **tạo trong cùng transaction** với dữ liệu nghiệp vụ; không dùng Event Publication Registry (đã bỏ ở 0.5, trước đó là outbox) | Không tự viết hàng đợi, có retry và dashboard; dữ liệu và job commit hoặc rollback cùng nhau, bỏ được bước listener sau commit và bảng `event_publication` | Phụ thuộc `spring-modulith-events-jobrunr` (tính năng giao dịch của nó); job nằm cùng DB với dữ liệu nghiệp vụ | Đề xuất (sửa ở 0.5) |
| 008 | Admin là React SPA (Vite + Refine + Ant Design) | Cùng hệ sinh thái React/TypeScript với storefront; Refine sinh sẵn khung CRUD; admin không cần SSR/SEO | Không dùng chung code render với storefront | **Đã chốt** (19/12/2026) |
| 009 | Giỏ RFQ và sản phẩm đã lưu ở phía client | HTML giống nhau cho mọi khách nên cache được ở edge | Giỏ không đồng bộ giữa các thiết bị nếu chưa đăng nhập | Đề xuất |
| 010 | Java 25 + virtual threads | Throughput I/O cao, code đồng bộ dễ đọc | Phải giới hạn pool DB đúng cách | Đề xuất |
| 011 | `worker` tạo sẵn các cỡ ảnh bằng container `imgproxy` nội bộ, lưu vào R2 và phục vụ qua CDN. Chỉ AVIF và một bản JPEG, không có WebP. Hai bucket: ảnh gốc riêng tư, ảnh công khai | Khách chỉ tải file tĩnh. Thư viện giải mã ảnh nằm ngoài tiến trình Java. Dev, test và production dùng cùng một công cụ; code chỉ dùng API S3 nên đổi kho không phải sửa. Đã loại: `libvips` trong image backend (lỗi của nó làm sập JVM), Cloudflare đổi cỡ lúc khách tải (phụ thuộc gói, không chạy ở máy dev) | Thêm một container, job xử lý ảnh và hàng đợi riêng. Chưa có việc dọn ảnh không còn dùng | **Đã duyệt** theo spec lát cắt ảnh (24/12/2026) |
| 012 | OpenAPI sinh từ code, client TypeScript sinh tự động | Không lệch kiểu giữa frontend và backend | CI phải kiểm tra client luôn mới | Đề xuất |
| 013 | Giỏ hàng và đặt hàng làm sau giai đoạn 1; giai đoạn 1 chừa sẵn (giá cho phép null, dòng hàng dùng chung, giỏ phía client, idempotency key) | Go-live sớm hơn mà không phải sửa schema khi thêm giỏ hàng | Có vài trường chưa dùng ngay ở giai đoạn 1 | **Đã chốt** (19/12/2026) |
| 014 | jOOQ cho toàn bộ truy cập dữ liệu (đọc và ghi), bỏ JPA/Hibernate. Code sinh từ schema thật lúc `generate-sources` (Testcontainers + Flyway) | Hệ thống đọc nhiều, nhiều truy vấn phức tạp (bộ lọc, JSONB, keyset, `MULTISET`); SQL kiểm lúc biên dịch; với hexagonal, domain đã tách khỏi model lưu trữ nên ưu điểm chính của Hibernate (tự theo dõi thay đổi, cascade) gần như không còn giá trị | Build cần Docker để sinh code (test vốn đã cần Docker); phải viết SQL, khóa lạc quan (cột `version`) và đồng bộ danh sách con (`ChildRowsSynchronizer`, thay cho cascade) bằng tay. Bản mã nguồn mở chỉ hỗ trợ PostgreSQL mới nhất: nâng jOOQ phải kiểm lại yêu cầu tối thiểu (3.21 cần PostgreSQL 18) | **Đã chốt** (19/12/2026) |
| 015 | UUIDv7 do domain sinh (`uuid-creator`), kiểu `uuid`, thay `bigint` identity | Aggregate có ID ngay khi tạo; index B-tree chèn tuần tự vì UUIDv7 tăng theo thời gian; import lặp và tách service không lo trùng khóa; không đoán được nên dùng thẳng trong URL công khai | 16 byte thay vì 8 (không đáng kể ở quy mô này). Mã dễ đọc cho nhân viên (`RFQ-2026-000123`) vẫn sinh từ sequence riêng | Theo spec nền móng (đã duyệt 19/12/2026) |
| 016 | Mỗi module một schema PostgreSQL (`platform`, `identity`, `jobrunr`, ...), không có khóa ngoại giữa các schema; hai user DB: `oks_migrator` sở hữu schema và chạy DDL (chỉ vai trò `migrate`), `oks_app` chỉ có DML (`api`, `worker`); migration là một bước riêng trước deploy | Ranh giới module còn ở cả dữ liệu, không chỉ ở code; lỗi SQL injection hay lỗi logic không xóa hay sửa được cấu trúc bảng; migration chậm không bị timeout 5 giây của `api` cắt, và lỗi migration chặn deploy trước khi đụng tới instance đang chạy | Hai bộ thông tin đăng nhập DB; quyền trên bảng mới phải cấp bằng `ALTER DEFAULT PRIVILEGES`; bảng JobRunr phải do Flyway tạo (JobRunr chạy với `skip-create`) | Theo spec nền móng (đã duyệt 19/12/2026) |
| 017 | Module `routing` riêng giữ mọi slug của site, cả slug hiện tại lẫn slug cũ, trong một bảng | Sản phẩm, danh mục và bài viết thuộc các module khác nhau nhưng dùng chung một không gian URL. Khóa chính bảo đảm không trùng, kể cả khi hai transaction chạy song song. Đặt trong `catalog` thì `content` phải phụ thuộc `catalog`; đặt trong `platform` thì `platform` chứa nghiệp vụ | Trang chưa có cache cần hai lần gọi backend (tra slug, rồi lấy nội dung). Mọi module ghi slug phải giữ thứ tự khóa: phân loại, rồi slug, rồi dòng dữ liệu | Theo spec lát cắt trang sản phẩm (24/12/2026) |
| 018 | Storefront dùng ISR với tag trên `fetch`, không dùng Cache Components (`"use cache"`). Cache nằm trong bộ nhớ từng instance, qua `cacheHandler` tự viết | Đã thử cả hai trên Next.js 16.5.3: ISR trả đúng `404`, `308` và `s-maxage`; Cache Components với tham số đọc trong `<Suspense>` trả `200` và `no-store`, làm hỏng SEO và cache ở Cloudflare. Cache mặc định của Next.js có thể giữ lại bản cũ khi tag hết hạn đúng lúc trang đang dựng | Bản major kế tiếp của Next.js dự kiến bật Cache Components mặc định: ghim 16, và mọi lần đọc backend nằm ở `lib/api.ts` để đổi về sau ít việc. `lib/page-cache.ts` dùng interface nội bộ của Next.js, nên phải chạy lại `test:production` khi nâng bản | Theo spec lát cắt trang sản phẩm (24/12/2026) |

---

## 17. Rủi ro

| Rủi ro | Khả năng | Tác động | Giảm thiểu |
|---|---|---|---|
| Hệ thống nhiều thành phần so với một dev | Trung bình | Cao | Dùng thư viện có sẵn (Modulith, JobRunr), Compose dùng chung cho mọi môi trường, runbook vận hành |
| Cache nhiều tầng hiển thị dữ liệu cũ | Trung bình | Cao | Luồng mục 8, TTL dự phòng, dashboard job tồn đọng, nút "làm mới trang" trong admin |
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
| 6 | ~~URL Sapo hiện tại có đúng toàn bộ là một cấp `/{slug}` không?~~ **Đã trả lời:** có. Cả 1.188 URL trong sitemap đều một cấp và không trùng slug. Riêng `/collections/all` không có trong sitemap nhưng được mọi trang link tới, nên phải giữ hoặc chuyển hướng ([baseline](baseline/README.md)) | Mục 9.2, redirect | Dev | Xong 24/12/2026 |
| 7 | Số lượng thật: sản phẩm, biến thể, danh mục, bài viết, ảnh | Migration, ước lượng | Dev (kiểm kê Sapo) | — |
| 8 | Kênh thông báo RFQ cho sales: email, Zalo OA hay Telegram? | Module `notification` | OKS | — |
