# OKS VIỆT NAM — TỔNG QUAN DỰ ÁN WEBSITE

**Ngày cập nhật:** 24/12/2026  
**Website hiện tại:** https://www.oks.com.vn/  
**Bản thiết kế thử nghiệm:** https://oks-vietnam-next.th-nh-b-i-th-8627.chatgpt.site  
**Trạng thái:** đang làm giai đoạn 1; nền móng backend và lát cắt trang sản phẩm đã xong ở máy dev, chưa triển khai (mục 10).  
**Thiết kế kỹ thuật chi tiết:** [docs/technical-design.md](docs/technical-design.md)

## 1. Bối cảnh và mục tiêu

OKS Việt Nam cung cấp thiết bị, linh kiện, phụ tùng và giải pháp kỹ thuật cho khách hàng doanh nghiệp, nhà máy. Website hiện sử dụng nền tảng Sapo. Mục tiêu là xây dựng một hệ thống độc lập, chủ động quản trị dữ liệu, giảm phụ thuộc nhà cung cấp và dễ dàng mở rộng nghiệp vụ trong tương lai.

### Mục tiêu chính

- Thiết kế website hiện đại, trực quan, thuận tiện cho kỹ sư và bộ phận mua hàng.
- Tăng khả năng tìm thấy đúng sản phẩm theo tên, mã linh kiện, thương hiệu và danh mục.
- Tối ưu SEO, tốc độ tải trang và hành trình chuyển đổi thành yêu cầu báo giá.
- Chủ động quản trị sản phẩm, bài viết, danh mục, trang chủ và khách hàng.
- Chuyển dữ liệu hiện có từ Sapo, hạn chế ảnh hưởng thứ hạng tìm kiếm.
- Tích hợp AI hỗ trợ soạn bài, tối ưu SEO, duyệt bài và đăng bài theo lịch.
- Hiệu năng cao và mở rộng ngang được khi tải tăng mà không phải viết lại; dễ triển khai, giám sát, sao lưu và bảo trì; chi phí hạ tầng tăng theo từng mức tải thực tế.

OKS định hướng **B2B / yêu cầu báo giá (RFQ)**. Giai đoạn 1: giỏ yêu cầu báo giá và gửi thông tin liên hệ là chức năng trọng tâm. **Giỏ hàng và đặt hàng (không thanh toán online) được giữ trong định hướng nhưng làm sau**; thiết kế giai đoạn 1 đã chừa sẵn để thêm vào không phải làm lại. Thanh toán trực tuyến, tồn kho thời gian thực và ERP có thể xem xét sau nếu có yêu cầu.

## 2. Trạng thái thiết kế hiện tại

Bản prototype (`OKS_NextJS_Components`) sử dụng HTML/CSS/JavaScript, dữ liệu mẫu và trạng thái lưu trong trình duyệt. Đây **chưa phải hệ thống production**, chưa có cơ sở dữ liệu backend, kết nối Sapo hoặc quy trình AI chạy nền thực sự. Không sử dụng dữ liệu cá nhân thật trên bản demo.

### UI/UX đã thống nhất

- Giữ header, sidebar danh mục, banner công nghiệp và tông xanh – trắng hiện tại.
- Header có logo, thanh tìm kiếm, sản phẩm đã lưu, yêu cầu báo giá và điều hướng.
- Trang chủ chia nhóm sản phẩm theo danh mục, lấy cảm hứng từ cách tổ chức danh sách của các website bán lẻ lớn nhưng giữ nhận diện OKS riêng.
- Mỗi nhóm tối đa **15 sản phẩm**; desktop hiển thị 5 card/lượt, tablet 3, mobile 2.
- Card đồng nhất kích thước, ảnh và tiêu đề có vùng hiển thị cố định; giảm nhẹ chiều cao và cỡ chữ.
- Hover chỉ phóng nhẹ ảnh và highlight viền, không scale toàn bộ card.
- Ẩn thanh scroll ngang; hỗ trợ nút Trước/Sau, kéo bằng chuột trái trên PC, trackpad và vuốt trên mobile. Kéo mouse không kích hoạt mở sản phẩm; click bình thường vẫn mở chi tiết.
- Danh mục sản phẩm có bộ lọc, tìm kiếm, sắp xếp và phân trang.
- Duy trì trang chi tiết sản phẩm, thương hiệu, dịch vụ, catalogue, tin tức kỹ thuật, liên hệ và yêu cầu báo giá.
- Quản trị có thể bật/tắt nhóm trang chủ, thay đổi thứ tự và chọn tối đa 15 sản phẩm nổi bật.

**Lưu ý:** Prototype có khoảng 18 sản phẩm mẫu; một số danh mục chưa đủ 15 sản phẩm. Số lượng sản phẩm thật sẽ được xác định khi kiểm kê Sapo.

## 3. Kiến trúc công nghệ đề xuất

### Stack chính: Java Spring Boot + Next.js + PostgreSQL

Hệ thống được thiết kế để **tối ưu hiệu năng và mở rộng ngang được ngay từ đầu**, không dừng ở mức "chạy được". Những gì khó sửa về sau (service stateless, ranh giới module, event lưu bền, đo đạc) làm ngay từ đầu. Những gì dễ thêm về sau (read replica, tách máy, orchestrator) được chừa sẵn chỗ và chỉ bật khi số liệu đo được vượt ngưỡng. Chi tiết xem [Technical Design](docs/technical-design.md).

| Thành phần | Công nghệ / phương án |
|---|---|
| Website khách hàng | Next.js App Router, TypeScript |
| UI | Tailwind CSS 4, token và component lấy theo prototype |
| Admin CMS | React SPA (Vite + TypeScript + Refine + Ant Design), **đã chốt**; Nginx phục vụ file tĩnh |
| Backend nghiệp vụ | Java 25 LTS (virtual threads), Spring Boot 4.x, Spring Modulith; một codebase chạy ba vai trò `api`, `worker` và `migrate` (chạy Flyway rồi thoát) |
| ORM / truy cập dữ liệu | jOOQ (sinh code từ schema, SQL tường minh); không dùng JPA/Hibernate |
| Database | PostgreSQL 18, Flyway migration; mỗi module một schema, hai user DB (`oks_migrator` chạy DDL, `oks_app` chỉ có DML) |
| Bảo mật | Spring Security, phân quyền theo vai trò |
| API | REST API, OpenAPI |
| Cache | Cloudflare (gói Free) cache HTML, purge theo URL và theo tag cho thay đổi lan rộng; Next.js ISR, cache trong bộ nhớ từng instance; Caffeine (L1) + Redis (L2) phía Java |
| Redis | Session admin, rate limit, cache L2; sau này cả cache chung của các instance Next.js. Dự án dùng Valkey 9.2 (tương thích Redis, license BSD) |
| Tìm kiếm | Meilisearch cho storefront (tìm tức thì, chịu sai chính tả, facet); PostgreSQL pg_trgm làm fallback và cho admin |
| AI (giai đoạn 2) | Spring AI hoặc OpenAI Java SDK |
| Tác vụ nền | JobRunr trên PostgreSQL; job được tạo trong cùng transaction với dữ liệu nghiệp vụ và chạy ở vai trò `worker` (không dùng Event Publication Registry) |
| Media | Cloudflare R2 hoặc S3 tương thích, CDN |
| Web server | Nginx reverse proxy |
| Deployment | Docker Compose trên VPS |
| CDN/DNS | Cloudflare |
| CI/CD | GitHub Actions hoặc tương đương; Lighthouse CI và kiểm tra kích thước bundle chặn PR vượt ngân sách hiệu năng; k6 kiểm thử tải |
| Theo dõi | Micrometer → Prometheus → Grafana, OpenTelemetry trace, log JSON (Loki), Sentry/GlitchTip, giám sát uptime |

Chọn phiên bản Java, Spring Boot, Next.js và Node.js tương thích còn được hỗ trợ bảo mật tại thời điểm khởi tạo dự án. Không dùng Kafka, Kubernetes, Elasticsearch hoặc microservices ở giai đoạn đầu: chúng không làm hệ thống nhanh hơn mà thêm độ trễ mạng và việc vận hành. Thời điểm cần đến chúng được nêu ở lộ trình scale (Technical Design mục 13).

### 3.1. Sơ đồ kiến trúc

```mermaid
flowchart TD
    U[Khách truy cập / Googlebot] --> CF[Cloudflare<br/>CDN + WAF + cache HTML]
    CF --> NG[Nginx<br/>reverse proxy + load balancer]
    NG -->|/*| WEB[Next.js Storefront × N]
    NG -->|/admin/*| ADM[Admin SPA tĩnh]
    NG -->|/api/*| API[Spring Boot - api × N]
    WEB -->|mạng nội bộ| API
    API --> DB[(PostgreSQL)]
    API --> RD[(Redis)]
    API --> MS[(Meilisearch)]
    API --> MEDIA[(Object Storage: R2 / S3)]
    WK[Spring Boot - worker × M] --> DB
    WK --> MS
    WK --> MEDIA
    WK -->|revalidate + warm-up| WEB
    WK -->|purge URL / tag| CF
    WK --> AI[AI API - giai đoạn 2]
```

- Public storefront và admin có thể deploy độc lập, cùng sử dụng một backend.
- Java là nguồn dữ liệu và nghiệp vụ chính; Next.js tập trung render UI, điều hướng và gọi API.
- Chạy nền cho AI, import/export dữ liệu, xử lý ảnh và gửi thông báo; không kéo dài request của người dùng.
- Thiết kế **Modular Monolith**: một backend, chia module theo nghiệp vụ. Spring Modulith kiểm tra ranh giới module tự động; module giao tiếp qua API công khai của module hoặc event đồng bộ trong cùng transaction, việc nền được tạo thành job trong cùng transaction, nên có thể tách một module thành service sau này mà không viết lại.
- Mọi service **stateless** (session, rate limit ở Redis; file ở object storage). Muốn tăng tải chỉ cần thêm instance.
- HTML công khai giống nhau với mọi khách (giỏ RFQ, sau này là giỏ hàng, và sản phẩm đã lưu nằm phía client), nên phần lớn request được phục vụ thẳng từ cache Cloudflare.
- Go-live trên một VPS; tách DB, thêm instance, read replica, tách Redis/Meilisearch theo ngưỡng đo được (mức 0–3 trong Technical Design), không phải sửa code nghiệp vụ.

### 3.2. Cấu trúc repository đề xuất

```text
hacom_ec/
├── apps/
│   ├── storefront/           # Next.js website khách hàng
│   ├── admin/                # Vite + React SPA quản trị
│   ├── backend/              # Java Spring Boot (vai trò api / worker / migrate)
│   │   └── src/main/java/vn/oks/
│   │       ├── catalog/      # sản phẩm, danh mục, thương hiệu, thuộc tính
│   │       ├── content/      # bài viết, trang tĩnh, banner, trang chủ
│   │       ├── quotation/    # RFQ, công ty, liên hệ
│   │       ├── ordering/     # giỏ hàng, đơn hàng (giai đoạn sau)
│   │       ├── routing/      # slug duy nhất toàn site, slug cũ chuyển hướng
│   │       ├── search/       # Meilisearch + fallback PostgreSQL
│   │       ├── media/
│   │       ├── identity/     # tài khoản admin, phân quyền, audit
│   │       ├── notification/
│   │       ├── delivery/     # revalidate Next.js, purge Cloudflare
│   │       ├── migration/    # nhập danh mục và sản phẩm từ file
│   │       ├── platform/     # hạ tầng kỹ thuật dùng chung
│   │       └── shared/
│   └── packages/
│       └── api-client/       # TypeScript client sinh từ OpenAPI
├── infrastructure/
│   ├── nginx/
│   ├── docker/
│   ├── monitoring/
│   └── backup/
├── tests/                    # k6 (tải); Playwright nằm trong apps/storefront/e2e
├── docs/
│   ├── technical-design.md
│   └── adr/
├── docker-compose.yml
└── README.md
```

Module `ai` thêm vào ở giai đoạn 2. Không tạo `packages/ui` vì storefront (Tailwind) và admin (Ant Design) gần như không có component dùng chung.

## 4. Phạm vi chức năng MVP

| Module | Chức năng chính |
|---|---|
| Storefront | Trang chủ, danh mục, chi tiết, phân trang, bộ lọc, lưu sản phẩm, báo giá |
| Catalog/PIM | CRUD sản phẩm, SKU, thương hiệu, danh mục, thuộc tính, thông số, ảnh, tài liệu kỹ thuật |
| CMS | Bài viết, chuyên mục, trang tĩnh, banner, danh sách sản phẩm trên trang chủ |
| Báo giá | RFQ nhiều sản phẩm, số lượng, thông tin liên hệ, ghi chú, trạng thái xử lý, thông báo nhân viên |
| Giỏ hàng / đặt hàng (giai đoạn sau) | Giỏ hàng, đặt hàng không thanh toán online, trạng thái đơn, chuyển báo giá thành đơn; giai đoạn 1 chừa sẵn mô hình dữ liệu và giỏ phía client |
| Khách hàng | Quản lý doanh nghiệp và liên hệ phát sinh từ yêu cầu báo giá |
| Admin | Tìm kiếm, lọc, phân trang, nhập/xuất dữ liệu, quản lý tài khoản và phân quyền |
| AI (giai đoạn 2) | Gợi ý chủ đề, tạo bản nháp, kiểm tra chất lượng, duyệt, lên lịch, ghi nhận kết quả |
| Migration | Import có kiểm tra, báo cáo lỗi, đối soát và cập nhật lặp không nhân bản |
| SEO | URL thân thiện, metadata, canonical, sitemap, robots.txt, redirect 301, structured data hợp lệ |

### Vai trò quản trị dự kiến

- **Administrator:** cấu hình, tài khoản, phân quyền, quản trị toàn hệ thống.
- **Product Manager:** danh mục, thương hiệu, sản phẩm, thông số, media.
- **Content Editor:** bài viết, SEO, soạn bản nháp AI.
- **Content Approver:** xét duyệt và xuất bản.
- **Sales:** tiếp nhận và cập nhật tiến độ báo giá.

Cần xác nhận số vai trò và quyền thao tác theo quy trình thực tế của OKS.

## 5. Mô hình dữ liệu sơ bộ

Các nhóm bảng chính:

| Nhóm | Bảng dự kiến |
|---|---|
| Danh mục | categories, brands |
| Sản phẩm | products, product_categories, product_variants, product_attributes, product_media |
| Báo giá | quote_requests, quote_items, quote_status_history |
| Đơn hàng (giai đoạn sau) | orders, order_items, order_status_history (cùng cấu trúc dòng hàng với quote_items) |
| Khách hàng | companies, contacts |
| Bài viết | articles, article_categories, article_revisions |
| Trang chủ | home_sections, home_section_items, banners |
| AI | ai_jobs, content_sources, content_reviews, publication_schedules |
| Hệ thống | users, roles, permissions, audit_log, idempotency_keys, bảng của JobRunr (mỗi module một schema PostgreSQL) |
| Định tuyến/SEO | slugs (slug duy nhất toàn site → loại trang + id; slug cũ ở cùng bảng và chuyển hướng tới slug hiện tại) |
| Read model | Bảng denormalize cho từng trang storefront (ví dụ product_page_view) |
| Migration | import_batches, import_errors, source_id_mappings |

Các thực thể dùng khóa nội bộ ổn định; lưu source ID từ Sapo để đối soát. SKU có thể trùng giữa thương hiệu hoặc bản biến thể nên cần kiểm tra quy tắc duy nhất trước khi tạo constraint. Dùng JSONB khi phù hợp cho dữ liệu thông số không đồng nhất, kết hợp cột/index cho các thuộc tính cần lọc phổ biến.

### API mẫu (chưa phải đặc tả OpenAPI chính thức)

- `GET /api/v1/products`: bộ lọc, tìm kiếm, sắp xếp, phân trang.
- `GET /api/v1/products/{slug}`: chi tiết sản phẩm.
- `GET /api/v1/categories`, `GET /api/v1/brands`, `GET /api/v1/home`.
- `POST /api/v1/quote-requests`: gửi danh sách yêu cầu báo giá đã được validate.
- `GET /api/v1/articles`, `GET /api/v1/articles/{slug}`.
- `/api/v1/admin/*`: tác vụ quản trị theo quyền được cấp.
- Endpoint nội bộ nhận thông báo làm mới cache, xác thực bằng secret riêng.

## 6. Tối ưu hiệu năng và SEO

### 6.1. Chiến lược render Next.js

| Loại trang | Chiến lược |
|---|---|
| Home, danh mục, sản phẩm, bài viết công khai | ISR theo tag: dựng ở lượt xem đầu, giữ tối đa 1 giờ; cache thêm ở Cloudflare |
| Trang giới thiệu, chính sách | SSG |
| Kết quả tìm kiếm và filter tùy query | SSR hoặc client gọi API từ trang đã render; giới hạn cache theo query |
| Yêu cầu báo giá, tài khoản, admin | Dynamic/CSR; dữ liệu riêng tư không được CDN cache |

Khi quản trị cập nhật sản phẩm hoặc xuất bản bài viết:

1. Spring Boot lưu dữ liệu, cập nhật read model và tạo job nền (JobRunr) trong **cùng một transaction**: commit thì có job, rollback thì không.
2. Worker lấy job đó và cập nhật index Meilisearch.
3. Worker gọi Next.js làm hết hạn cache theo tag **ngay lập tức**, rồi gọi thẳng origin để render lại (warm-up) các URL bị ảnh hưởng.
4. Sau đó worker mới purge Cloudflare: theo URL, hoặc theo tag với thay đổi lan rộng như menu. Nếu purge trước, edge sẽ lấy lại bản cũ từ Next.js.
5. Mọi bước idempotent, có retry; khách nhận nội dung mới trong vài giây mà không cần build lại website.

Chi tiết luồng và quy ước tag: Technical Design mục 8.

Không render động toàn bộ website ở mọi request. Không lưu dữ liệu khách hàng hoặc API có xác thực vào cache công khai. Kiểm tra cache key, response headers và xử lý dữ liệu khi admin thay đổi nội dung.

### 6.2. Các tối ưu cụ thể

- Ảnh: tạo sẵn các cỡ AVIF và một bản JPEG, phục vụ từ R2 qua CDN (không tối ưu ảnh tại chỗ trên VPS); khai báo kích thước cố định để giảm layout shift.
- Ưu tiên tải banner chính; lazy-load ảnh ở dưới màn hình.
- Dùng Server Components cho nội dung tĩnh; Client Components chỉ ở phần cần tương tác như kéo carousel, bộ lọc, quote list.
- Giữ JavaScript phía khách nhẹ; không tải bundle admin vào storefront.
- Backend: virtual threads, cache L1 (Caffeine) + L2 (Redis), storefront chỉ đọc read model đã denormalize.
- PostgreSQL index theo dữ liệu truy vấn; tránh N+1; chỉ lấy trường cần thiết; admin phân trang kiểu keyset; theo dõi truy vấn chậm bằng `pg_stat_statements`.
- Tìm kiếm qua Meilisearch: chuẩn hóa có dấu/không dấu, SKU chính xác, mã linh kiện có/không dấu gạch; tự chuyển sang PostgreSQL khi Meilisearch lỗi.
- Giới hạn và debounce gợi ý tìm kiếm; chống scan dữ liệu vô hạn.
- Theo dõi Core Web Vitals, thời gian đáp ứng API, lỗi server và tỷ lệ cache hit.
- SEO: giữ slug cũ hoặc lập redirect 301; canonical và sitemap sạch; schema Product/Breadcrumb/Article phù hợp dữ liệu thật, không tự tạo giá, đánh giá hoặc tồn kho.

**Ngân sách hiệu năng** (chi tiết ở Technical Design mục 11):

| Chỉ số | Mục tiêu |
|---|---|
| LCP / INP / CLS (p75, mobile) | ≤ 2,0 s / ≤ 150 ms / ≤ 0,05 |
| TTFB HTML có cache ở edge (p75) | ≤ 100 ms |
| API đọc công khai (p95, server) | ≤ 100 ms |
| Gợi ý tìm kiếm (p95, server) | ≤ 50 ms |
| JS storefront mỗi trang | ≤ 165 KB gzip (chủ dự án chốt 24/12/2026) |
| Tỷ lệ cache hit HTML ở edge | ≥ 90% |
| Kiểm thử tải | Chịu gấp 10 lần lưu lượng đỉnh dự kiến, không lỗi, p95 trong ngân sách |

Đây là mục tiêu, chưa phải kết quả đo. CI báo lỗi khi JavaScript hoặc Lighthouse vượt ngân sách; đo thật trên mobile, mạng thực tế và kiểm thử tải với dữ liệu import thực.

### 6.3. Tối ưu chuyển đổi và giảm bỏ trang

- Thanh tìm kiếm nổi bật, trả kết quả theo mã linh kiện và thương hiệu.
- Hiển thị sản phẩm cùng loại, phụ kiện và sản phẩm liên quan khi có dữ liệu.
- CTA báo giá rõ ràng; khách có thể gom nhiều mã vào một yêu cầu.
- Quy trình báo giá ít bước, giữ lại thông tin đã nhập khi có lỗi.
- Theo dõi sự kiện tìm kiếm không có kết quả, click sản phẩm, thêm RFQ, gửi RFQ và lỗi form.
- Dùng GA4/Search Console nếu được cấp quyền; đối chiếu tỷ lệ chuyển đổi, organic traffic, engagement và điểm rời trang theo từng nhóm trang.
- Không cam kết tăng traffic hoặc giảm bounce rate khi chưa có baseline và dữ liệu sau triển khai.

## 7. Migration dữ liệu Sapo

**Trạng thái:** chưa xác nhận quyền API/export, khối lượng dữ liệu và các trường Sapo thực sự có thể lấy. Không coi dữ liệu prototype là bản sao Sapo.

### Phương án

1. **Kiểm kê:** số sản phẩm, biến thể, SKU, danh mục, thương hiệu, bài viết, media, URL, metadata, đơn hàng/khách hàng nếu thuộc phạm vi và được phép.
2. **Xuất dữ liệu:** ưu tiên chức năng export và API chính thức được cấp quyền. Với dữ liệu công khai thiếu trong export, chỉ thu thập từ website OKS khi được phép, có kiểm soát.
3. **Mapping:** chuẩn hóa kiểu dữ liệu, unicode, slug, giá, thông số, quan hệ danh mục, ảnh và trạng thái sản phẩm.
4. **Import thử vào staging:** lưu mã nguồn Sapo, validate, xử lý trùng, log lỗi, tạo báo cáo; import lặp không tạo bản ghi trùng (idempotent).
5. **Đối soát:** kiểm tra số lượng, mẫu SKU, ảnh, mô tả, chuyên mục và liên kết; sửa ngoại lệ trước go-live.
6. **SEO:** lập bảng URL cũ → URL mới; test redirect 301, giữ liên kết nội bộ, canonical và sitemap.
7. **Cutover:** sao lưu, đồng bộ phần chênh lệch cuối, kiểm thử staging, chuyển DNS sau nghiệm thu và có kế hoạch rollback.

Không hủy dịch vụ Sapo trước khi dữ liệu, DNS, trang chuyển hướng, báo giá và hệ thống mới đã được nghiệm thu.

## 8. AI Content Studio (giai đoạn 2)

Làm sau go-live. Bắt đầu bằng nút "AI gợi ý nháp" ngay trong trình soạn bài, luôn có người duyệt. Pipeline lập lịch tự động chỉ bật khi có số liệu hiệu quả, để tránh rủi ro với chính sách chống nội dung sinh hàng loạt của Google.

### Quy trình xuất bản

```mermaid
flowchart TD
    P[Lập lịch chủ đề và từ khóa] --> S[Chọn nguồn dữ liệu xác thực]
    S --> D[AI tạo nháp và metadata SEO]
    D --> V[Kiểm tra lỗi, trùng lặp và dữ liệu kỹ thuật]
    V --> R{Đạt kiểm tra và được duyệt?}
    R -- Không --> E[Chỉnh sửa hoặc yêu cầu kiểm tra]
    E --> V
    R -- Có --> Q[Lên lịch xuất bản]
    Q --> PUB[Đăng bài và cập nhật cache/sitemap]
    PUB --> M[Theo dõi hiệu quả và log]
```

- AI hỗ trợ lập dàn ý, viết nháp, meta title, meta description, FAQ và gợi ý liên kết nội bộ.
- Dùng catalogue nhà sản xuất, tài liệu kỹ thuật đã xác minh và dữ liệu sản phẩm OKS làm nguồn.
- Không tự suy đoán mã linh kiện, giá, thông số, khả năng tương thích hoặc cam kết an toàn.
- Mặc định duyệt thủ công trước khi đăng; chỉ bật auto-publish cho nhóm nội dung đã thống nhất quy tắc và có kiểm tra.
- Job chạy nền có trạng thái, retry, idempotency, giới hạn đồng thời, ngân sách token và nhật ký.
- API key lưu server-side; không đưa vào mã frontend, Git hay dữ liệu import.
- Tách chi phí AI theo số bài, token và model; ghi lại chi phí/usage từng job để kiểm soát ngân sách.

## 9. Vận hành, chi phí và bảo mật

### Cấu hình khởi điểm đề xuất

| Hạng mục | Dev/Staging nhỏ | Production ban đầu |
|---|---|---|
| CPU | 2 vCPU | 4 vCPU (mức scale 0) |
| RAM | 4 GB | 8 GB |
| Thành phần | Như production, mỗi service 1 instance | Nginx, Next.js ×2, api ×1, worker ×1, PostgreSQL, Redis, Meilisearch, monitoring |
| Storage | theo bộ dữ liệu thử | SSD/NVMe đủ DB, log, cache; media lưu object storage |
| Hạ tầng | Docker Compose | Docker Compose, Nginx, Cloudflare |
| Database | PostgreSQL | PostgreSQL, backup định kỳ |

Cấu hình là giả định, không phải cam kết công suất. Đo CPU, RAM, DB connections, I/O và cache hit trước khi tăng tài nguyên; lộ trình và ngưỡng chuyển mức scale ở Technical Design mục 13. JVM heap và bộ nhớ Node được giới hạn theo container, tính cả overhead runtime và PostgreSQL. Có thể build image trong CI để tránh tải build nặng trên VPS production.

Chi phí hàng tháng = VPS + object storage/CDN + backup + API AI + email (nếu dùng) + domain. Chưa chốt nhà cung cấp, lưu lượng, dung lượng ảnh hay tần suất bài viết nên chưa đưa con số cố định. Áp dụng budget alert và giới hạn tác vụ AI.

### Bảo mật và độ tin cậy

- HTTPS; PostgreSQL, Redis và Meilisearch chỉ nghe trong mạng nội bộ; Nginx chỉ nhận traffic từ dải IP của Cloudflare.
- Form RFQ: Cloudflare Turnstile, honeypot, rate limit; checkbox đồng ý xử lý dữ liệu cá nhân theo quy định Việt Nam.
- Admin xác thực an toàn, RBAC, bảo vệ CSRF theo kiểu session, rate limiting, validate đầu vào, ghi audit log.
- Dữ liệu khách hàng tối thiểu theo mục đích nghiệp vụ; giới hạn quyền đọc/xuất; cơ chế lưu giữ/xóa được thống nhất.
- Secret management, rotate key, cập nhật bản vá và quét dependency.
- Backup DB hằng ngày kèm WAL archiving (khôi phục về một thời điểm), lưu ngoài VPS; thử restore hằng tháng.
- Deploy không gián đoạn: mỗi service chạy 2 instance và thay lần lượt; migration theo mô hình expand → migrate → contract.
- Health checks, giám sát uptime, logs, cảnh báo lỗi/đầy disk, giám sát job và AI.
- Staging tách production, kiểm thử trước triển khai, version image và có phương án rollback schema phù hợp.

## 10. Lộ trình thực hiện

Giả định một lập trình viên full-time quen Java/Next.js, UI/UX prototype làm cơ sở, có dữ liệu Sapo và quyền truy cập cần thiết.

### Giai đoạn 1: thay thế Sapo và go-live

Thứ tự: **dữ liệu và backend trước, storefront trước admin**. Storefront chạy được trên dữ liệu thật import từ Sapo nên không phải chờ admin; rủi ro lớn nhất (SEO, hiệu năng, cache nhiều tầng) nằm ở storefront nên cần kiểm chứng sớm.

| Bước | Thời lượng dự kiến (ngày làm việc) | Kết quả |
|---|---:|---|
| 0. Baseline | 2–3 | Export GA/Search Console, crawl toàn bộ URL Sapo, export và kiểm kê dữ liệu |
| 1. Nền tảng + khung xương xuyên suốt | 8–11 | Repository, Compose, CI, monitoring. Một lát cắt "trang chi tiết sản phẩm" đi qua mọi tầng: schema → import Sapo → API đọc → trang Next.js → sửa qua API → revalidate → purge Cloudflare |
| 2. Backend đọc + import đầy đủ | 7–11 | Danh mục, thương hiệu, bài viết, trang chủ, Meilisearch; toàn bộ dữ liệu Sapo trong hệ thống mới, có báo cáo đối soát |
| 3. Storefront đầy đủ | 6–8 | Trang chủ, danh mục + bộ lọc, tìm kiếm, bài viết, giỏ RFQ + email báo sales, redirect 301, sitemap; chạy trên staging (noindex), đo Lighthouse và k6 |
| 4. Admin | 7–10 | Theo thứ tự: đăng nhập/phân quyền + hộp thư RFQ (bắt buộc trước go-live) → sản phẩm, danh mục, ảnh → bài viết, trang tĩnh, banner, trang chủ → import/export, audit log |
| 5. QA, kiểm thử tải và go-live | 4–8 | Import phần chênh lệch cuối, đối soát, UAT, backup/restore, rollback, chuyển DNS |

**Trạng thái (25/12/2026):**

- **Bước 0:** đã kiểm kê URL công khai của site Sapo ([docs/baseline](docs/baseline/README.md)). Còn thiếu export dữ liệu Sapo và export GA/Search Console.
- **Bước 1, đã xong ở máy dev:** nền móng backend, và lát cắt trang sản phẩm đi qua mọi tầng: schema → nhập từ file → API → trang Next.js → sửa qua API admin → trang tự đổi. Đo 10 lần sửa: trung vị 2,96 giây, chậm nhất 4,96 giây.
- **Bước 1, còn lại:**
  - Đọc file export của Sapo. Hiện nhập từ một file JSON trung gian, dữ liệu dev lấy từ 63 trang công khai.
  - Purge Cloudflare mới thử với server giả.
  - Chưa có Compose production, Nginx và monitoring.
- **Ảnh ở kho riêng, đã xong ở máy dev:** ảnh sản phẩm được chép về, tạo các cỡ và dùng trên trang. LCP của bốn trang đã đo giảm từ 1,97–3,53 s xuống 1,50–1,73 s (mục tiêu 2,0 s). Chưa chạy với R2 thật.
- **Trang danh mục (bước 2 và 3), đã xong ở máy dev:** mọi danh mục và trang tất cả sản phẩm, có phân trang, sắp xếp và title, description lấy từ Sapo. Sửa sản phẩm thì các trang này tự đổi. Tiêu chí 4 chưa đạt trọn: 39 trên 40 lần trong 5 giây, trung vị 2,61 giây, chậm nhất 5,04 giây. LCP 0,91–1,43 s. Bộ lọc thương hiệu chưa làm, vì gần như sản phẩm nào cũng chưa có thương hiệu.
- **Chưa có:** gửi yêu cầu báo giá (giỏ chỉ lưu trên trình duyệt), bộ lọc, tìm kiếm, bài viết, trang chủ, giao diện admin.
- **Trước khi hủy Sapo:** phần chuyển ảnh sang kho của mình đã có, còn phải bật R2 và chạy nó với dữ liệu thật ([runbook, mục 13](docs/runbook.md#13-ảnh-sản-phẩm)).

**Tổng giai đoạn 1: khoảng 7–11 tuần** cho một lập trình viên. So với ước lượng trước, phần hiệu năng/scale (Meilisearch, cache ở edge, monitoring, kiểm thử tải) thêm khoảng 1–2 tuần, còn AI Content Studio chuyển sang giai đoạn 2. Một số việc có thể song song nếu có thêm nhân sự.

### Giai đoạn 2: sau go-live

- AI Content Studio: nút gợi ý nháp trong trình soạn bài (khoảng 3–5 ngày), pipeline lập lịch ước lượng sau khi có số liệu.
- Giỏ hàng và đặt hàng (không thanh toán online), dựa trên phần đã chừa sẵn ở giai đoạn 1. Ước lượng thời gian khi chốt yêu cầu chi tiết.
- Tìm kiếm nâng cao (dán danh sách mã, upload Excel/BOM), báo cáo chuyển đổi, các mức scale tiếp theo khi đạt ngưỡng.

### Tiêu chí nghiệm thu MVP

- [ ] UI/UX giữ nhận diện đã chốt và các thao tác carousel/hover/pagination hoạt động trên PC, mobile.
- [ ] Admin tạo, chỉnh sửa, bật/tắt sản phẩm và danh mục; storefront cập nhật chính xác theo quy tắc cache.
- [ ] Tìm kiếm mã linh kiện và bộ lọc, phân trang hoạt động với dữ liệu thực.
- [ ] Khách có thể gửi báo giá nhiều sản phẩm, nhân viên quản lý trạng thái.
- [ ] Import Sapo đã đối soát số lượng và mẫu dữ liệu; không nhân bản khi chạy lại.
- [ ] 100% URL trong sitemap cũ trả 200 hoặc 301 đúng đích; không phát sinh lỗi 404 mới trong Search Console sau 14 ngày.
- [ ] Đạt ngân sách hiệu năng (mục 6.2) trên staging với dữ liệu thật; kiểm thử tải k6 đạt mục tiêu.
- [ ] Sửa sản phẩm trên admin hiển thị đúng ở storefront, kể cả qua cache Cloudflare, trong vòng 1 phút.
- [ ] (Giai đoạn 2) AI tạo nháp, duyệt và đăng đúng lịch; có log, kiểm soát chi phí và cơ chế retry.
- [ ] Kiểm thử chức năng, bảo mật, tải trang, backup/restore, giám sát và rollback.
- [ ] Tài liệu vận hành, source code và thông tin quản trị được bàn giao về OKS.

## 11. Quyết định cần chốt trước khi viết code production

- [ ] Xác nhận stack Java + Next.js + PostgreSQL + Redis + Meilisearch và nhân sự bảo trì.
- [x] Giữ giỏ hàng và đặt hàng nhưng làm sau giai đoạn 1; giai đoạn 1 chỉ có RFQ và đã chừa sẵn thiết kế.
- [ ] Có tài khoản khách hàng không? Nếu có, làm cùng đợt với giỏ hàng hay riêng?
- [ ] Lưu lượng hiện tại và lưu lượng đỉnh kỳ vọng trong 2–3 năm, làm mục tiêu kiểm thử tải.
- [x] Cloudflare Free đủ cho giai đoạn 1: purge theo URL 800 URL/giây, theo tag 5 request/phút. Lên Pro khi bị giới hạn purge, cần WAF đầy đủ hoặc TTFB từ Việt Nam vượt ngân sách.
- [x] Admin dùng React SPA (Vite + Refine + Ant Design).
- [ ] Kiểm kê SKU, biến thể, bài viết, ảnh, URL và lưu lượng hiện tại từ Sapo/Analytics.
- [ ] Xác nhận quyền API/export và phạm vi dữ liệu khách hàng, đơn hàng, báo giá cần migration.
- [ ] Chốt quy trình báo giá, phân quyền admin và trường thông số sản phẩm bắt buộc.
- [ ] Chọn nhà cung cấp VPS/object storage, ngân sách, backup và tên miền staging.
- [ ] (Giai đoạn 2) Chốt số lượng bài AI/tháng, nguồn dữ liệu, quy trình duyệt và quyền auto-publish.
- [ ] Xác định baseline hiệu năng và KPI chuyển đổi để so sánh sau khi go-live.

## 12. Tài liệu kỹ thuật tham khảo

- Next.js ISR: https://nextjs.org/docs/app/guides/incremental-static-regeneration
- Next.js self-hosting: https://nextjs.org/docs/app/guides/self-hosting
- Spring Modulith: https://docs.spring.io/spring-modulith/reference/index.html
- PostgreSQL pg_trgm: https://www.postgresql.org/docs/current/pgtrgm.html
- Meilisearch: https://www.meilisearch.com/docs
- Cloudflare purge cache by tag: https://developers.cloudflare.com/cache/how-to/purge-cache/purge-by-tags/
- JobRunr: https://www.jobrunr.io/en/documentation/

---

**Kết luận:** sử dụng Java Spring Boot + Next.js + PostgreSQL theo hướng modular monolith, thiết kế cho hiệu năng cao và mở rộng ngang: cache nhiều tầng (Cloudflare, Next.js, Redis), service stateless, tách `api`/`worker`, tìm kiếm Meilisearch và ngân sách hiệu năng được kiểm tra tự động; tự host và scale theo ngưỡng đo được. Bản thiết kế hiện tại là nền tảng để chuyển sang source production; chưa coi prototype là sản phẩm vận hành. Giai đoạn 1 tập trung catalog, RFQ, CMS, tìm kiếm và migration để thay thế Sapo; AI có kiểm soát và các mức scale tiếp theo triển khai ở giai đoạn 2 theo số liệu thực tế.
