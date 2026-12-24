# Kế hoạch: lát cắt trang chi tiết sản phẩm

**Spec:** [2026-12-24-product-detail-slice-design.md](../specs/2026-12-24-product-detail-slice-design.md). Spec là nguồn quyết định, kế hoạch này là cách thực hiện.

**Cách làm:** 12 task, làm lần lượt, mỗi task một commit. Trong mỗi task viết test trước, chạy thấy fail đúng lý do, rồi mới viết code.

**Ràng buộc chung**

- Comment trong code bằng tiếng Anh, tài liệu bằng tiếng Việt. Commit không có dòng ghi nhận Claude.
- Nhánh `feat/product-detail-slice`. Không push hay mở PR khi chưa được đồng ý. Không sửa hay commit `OKS_NextJS_Components/`.
- Backend theo quy ước ở `apps/backend/README.md`; module mẫu là `identity`. Mỗi package mới có `package-info.java` với `@NullMarked` và annotation jMolecules đúng tầng.
- Lệnh backend chạy trong `apps/backend`: `MVN=./scripts/mvnw-docker.sh`. Cuối mỗi task backend chạy `$MVN verify`. Expected: `BUILD SUCCESS`.
- Lệnh pnpm chạy bằng Node 26 (`.nvmrc`). Máy có Node khác thì dùng `scripts/pnpm-docker.sh` (tạo ở Task 8).
- Đổi endpoint thì cập nhật `openapi.json` và `schema.d.ts` trong cùng commit (README backend, mục Hợp đồng OpenAPI).

**Thứ tự phụ thuộc:** 1 → 2 → 3 → 4, 5, 6 → 7. Task 8 cần 4. Task 9 → 10 → 11 → 12.

---

## Task 1: Module `routing`

**File**
- Tạo: `db/migration/routing/V2026_12_24_1000__routing_slugs_redirects.sql`
- Tạo: `vn/oks/routing/{package-info,SlugRegistry,RouteLookup,EntityRef,EntityType}.java`, `domain/{Slug,ReservedSlugs,RoutingErrorCode}.java`, `application/...`, `adapter/out/persistence/JooqSlugStore.java`
- Sửa: thêm `routing,catalog` vào `spring.flyway.schemas` (`application.yml`) và `<schemas>`, thêm hai `<schema>` cho jOOQ (`pom.xml`). Mọi nơi khác liệt kê schema: tìm bằng `grep -rn "platform,identity,jobrunr"`.

**Giao diện cho module khác**

```java
public interface SlugRegistry {
    /** Gives the entity this slug, in the caller's transaction. The slug it had becomes a redirect. */
    SlugChange assign(EntityRef entity, String slug, boolean visible);

    /** @param previous the slug the entity had, or null when it is new or unchanged */
    record SlugChange(String current, @Nullable String previous, boolean visibilityChanged) {}
}

public interface RouteLookup {
    /** Empty for an unknown slug and for an entity that is not visible. */
    Optional<Route> find(String slug);

    record Route(EntityRef entity, String slug, boolean moved) {}
}
```

**SQL**

```sql
CREATE TABLE routing.slugs (
    slug        text    NOT NULL,
    entity_type text    NOT NULL,
    entity_id   uuid    NOT NULL,
    -- Set by the module that owns the entity: false for a draft
    visible     boolean NOT NULL,
    PRIMARY KEY (slug),
    CONSTRAINT uq_slugs_entity UNIQUE (entity_type, entity_id),
    CONSTRAINT ck_slugs_format CHECK (slug ~ '^[a-z0-9][a-z0-9-]{0,199}$')
);
CREATE TABLE routing.redirects (
    from_slug      text        NOT NULL,
    -- The entity, not its slug: renaming twice makes no chain
    to_entity_type text        NOT NULL,
    to_entity_id   uuid        NOT NULL,
    created_at     timestamptz NOT NULL,
    PRIMARY KEY (from_slug)
);
CREATE INDEX idx_redirects_target ON routing.redirects (to_entity_type, to_entity_id);
```

Quyền và `CREATE SCHEMA` làm giống migration đầu tiên của `platform` và `identity`.

- [ ] **Bước 1: Test domain.** `Slug`: nhận `a`, `passbox`, slug 150 ký tự, slug kết thúc bằng `-`; từ chối rỗng, chữ hoa, `_`, bắt đầu bằng `-`, 201 ký tự, tên dành riêng (spec 5.2).
- [ ] **Bước 2: Test tích hợp `SlugRegistryTests`:**
  - Đổi `a` → `b` → `c`: tra `a` và `b` đều ra `c` với `moved = true`.
  - Đổi `a` → `b` → `a`: tra `a` ra `moved = false`, không còn dòng redirect cho `a`.
  - Slug đang thuộc thực thể khác, hoặc là redirect của thực thể khác: `routing.slug-taken` (409), không đổi dữ liệu.
  - `visible = false`: tra slug hiện tại và slug cũ đều rỗng.
  - Hai transaction cùng xin một slug: đúng một bên thành công, bên kia nhận `routing.slug-taken`, không phải 500.
- [ ] **Bước 3: Đối chiếu dữ liệu thật.** Test đọc `docs/baseline/url-inventory.csv` và kiểm mọi slug khác rỗng đều được `Slug` chấp nhận. Expected: 1.187 slug qua. Thêm `docs/baseline/url-inventory.csv` vào `paths` của `backend.yml`.
- [ ] **Bước 4: Viết code, chạy `$MVN verify`, commit** `feat(routing): site-wide slugs with permanent redirects`.

## Task 2: Schema và domain `catalog`

**File**
- Tạo: `db/migration/catalog/V2026_12_24_1100__catalog_products.sql`
- Tạo: `vn/oks/catalog/domain/{Product,ProductId,Brand,BrandId,Category,CategoryId,Variant,MediaItem,Document,Specification,ProductStatus,HttpsUrl,CatalogErrorCode}.java`

- [ ] **Bước 1: Migration** đúng spec 5.1 và 5.3. Khóa ngoại chỉ trong schema `catalog`. Bảng con dùng khóa chính `(product_id, position)` để hợp với `ChildRowsSynchronizer`. Thêm:

```sql
CREATE INDEX idx_page_view_related
    ON catalog.product_page_view (primary_category_id, brand_id, product_id);
CREATE INDEX idx_variants_sku ON catalog.product_variants (sku) WHERE sku IS NOT NULL;
ALTER TABLE catalog.product_variants
    ADD CONSTRAINT ck_variants_price CHECK (price IS NULL OR price > 0);
```

- [ ] **Bước 2: Test domain.** Tên rỗng bị từ chối; phải có ít nhất một biến thể; giá 0 hoặc âm bị từ chối; URL ảnh `http`, `javascript:` bị từ chối; thông số thiếu nhãn hoặc giá trị bị từ chối; thông số giữ đúng thứ tự.
- [ ] **Bước 3: Test `Product.edit(...)`** trả `true` khi có thay đổi và `false` khi nội dung giống hệt. Task 6 dựa vào điều này.
- [ ] **Bước 4: Viết code, `verify`, commit** `feat(catalog): product schema and domain`.

## Task 3: Lưu trữ và read model

**File**
- Tạo: `catalog/application/port/out/{ProductRepository,TaxonomyRepository,ProductPages}.java`
- Tạo: `catalog/application/{ProductPageView,ProductCardView}.java`
- Tạo: `catalog/adapter/out/persistence/{JooqProductRepository,JooqTaxonomyRepository,JooqProductPageProjector}.java`, `adapter/out/query/JooqProductPages.java`
- Tạo: `catalog/events/ProductsChanged.java`

```java
/** Published in the transaction of the change; one event for a whole import batch. */
public record ProductsChanged(List<Change> changes) {
    /**
     * @param slugs the current slug and, after a rename, the former one
     * @param categoryIds primary categories before and after
     */
    public record Change(UUID productId, Set<String> slugs, Set<UUID> categoryIds) {}
}
```

- [ ] **Bước 1: Test repository.** Ghi rồi đọc ra đúng object; bảng con thêm, sửa, xóa đúng; version sai ném `PRECONDITION_FAILED`.
- [ ] **Bước 2: Test projector:**
  - `PUBLISHED` có dòng; về `DRAFT` thì dòng biến mất.
  - Dựng lại với nội dung giống hệt thì `revision` không tăng.
  - Đổi tên thương hiệu làm mọi sản phẩm của nó tăng `revision`; sản phẩm khác không đổi.
  - `price_visible = false` thì `page` không chứa giá ở bất kỳ trường nào.
- [ ] **Bước 3: Test truy vấn liên quan:** tối đa 5, không gồm chính nó, cùng thương hiệu đứng trước, thứ tự ổn định giữa các lần gọi, không có danh mục thì rỗng.
- [ ] **Bước 4: Chạy `EXPLAIN (ANALYZE)`** cho hai truy vấn đọc trên 5.000 sản phẩm giả. Expected: cả hai dùng index. Ghi kết quả vào thông điệp commit.
- [ ] **Bước 5: `verify`, commit** `feat(catalog): persistence and product page read model`.

## Task 4: API công khai và key nội bộ

**File**
- Tạo: `routing/adapter/in/web/RouteController.java`, `catalog/adapter/in/web/{ProductController,ProductDtos}.java`, `catalog/application/query/{GetProductPage,ListRelatedProducts}.java`
- Tạo: `platform/ratelimit/TrustedCaller.java`; sửa `RateLimitFilter`, `RateLimitProperties`, `OpenApiConfiguration`

- [ ] **Bước 1: Test API** theo bảng spec mục 6: 200, 404 cho slug lạ và bản nháp, `moved = true` cho slug cũ, `If-None-Match` trả 304, DTO có đủ `requiredMode`. `Money.amount` phải là `string` trong `openapi.json` (README backend đã báo trước việc này).
- [ ] **Bước 2: Test rate limit:**
  - Key đúng: 301 request `GET` đều qua.
  - Key sai, key rỗng, hoặc server chưa cấu hình key: request thứ 301 nhận 429.
  - Key đúng gọi `POST /api/v1/auth/login`: vẫn bị giới hạn như thường.
- [ ] **Bước 3: Viết code.** `TrustedCaller` so khớp bằng `MessageDigest.isEqual`. Cấu hình `oks.platform.rate-limit.internal-key: ${OKS_INTERNAL_KEY:}`; giá trị khác rỗng phải dài ít nhất 32 ký tự, ngắn hơn thì ứng dụng không khởi động. Key không được ghi ra log.
- [ ] **Bước 4: Cập nhật hợp đồng OpenAPI, runbook** (biến mới; Nginx phải xóa header `X-OKS-Internal-Key` từ bên ngoài), `verify`, commit `feat(catalog): public product and route endpoints`.

## Task 5: API admin và làm sạch HTML

**File**
- Tạo: `catalog/application/port/out/HtmlSanitizer.java`, `catalog/adapter/out/html/JsoupHtmlSanitizer.java`
- Tạo: `catalog/application/command/UpdateProduct.java`, `application/query/GetProductForEdit.java`, `adapter/in/web/{AdminProductController,AdminProductDtos}.java`
- Sửa: `pom.xml` thêm `org.jsoup:jsoup:1.24.1`

- [ ] **Bước 1: Test sanitizer** trên HTML thật lấy từ mẫu (bảng, `<o:p>`, `style` nội tuyến) và các ca độc:
  - `<script>`, `onerror=`, `<iframe>`, `<svg onload>`, `javascript:` (cả dạng mã hóa entity), `data:` trong `src`: đều biến mất.
  - Bảng, `colspan`, `rowspan`, danh sách, link `tel:` còn nguyên. `h1` thành `h2`.
  - Link ra ngoài có `rel="noopener nofollow"`.
  - Làm sạch hai lần cho kết quả giống một lần.
  - HTML chỉ có thẻ rỗng và khoảng trắng trả về null.
- [ ] **Bước 2: Test `PUT`:** 200 kèm `ETag` mới; thiếu `If-Match` 428; version cũ 412; không đăng nhập 401; thiếu quyền 403; slug trùng 409 và không ghi gì; danh mục hoặc thương hiệu không tồn tại 422; body quá lớn bị từ chối.
- [ ] **Bước 3: Test giao dịch:** listener ném lỗi thì sản phẩm, slug, read model và audit đều không đổi. Lưu nội dung giống hệt thì không phát event.
- [ ] **Bước 4: Giới hạn đầu vào ở DTO:** tên 300 ký tự, `description_html` 200.000 ký tự, tối đa 100 thông số, 50 ảnh, 20 tài liệu, 100 biến thể.
- [ ] **Bước 5: `verify`, cập nhật OpenAPI, commit** `feat(catalog): edit a product through the admin API`.

## Task 6: Nhập từ file và dữ liệu dev

**File**
- Tạo: `catalog/CatalogImport.java` (API module), `catalog/application/command/ImportCatalog.java`
- Tạo: `migration/adapter/in/startup/CatalogFileRunner.java`, `migration/MigrationProperties.java`
- Tạo: `tools/seed/make_seed.py`, `tools/seed/test_make_seed.py`, `tools/seed/catalog-dev.json`

```java
public interface CatalogImport {
    /** Creates or updates by source id, in one transaction. A record that cannot be taken is reported, not thrown. */
    ImportResult apply(CatalogBatch batch);

    record ImportResult(int created, int updated, int unchanged, List<Rejected> rejected) {}

    record Rejected(String sourceId, String code, String detail) {}
}
```

- [ ] **Bước 1: Test import:** tạo mới; chạy lại cùng file thì tất cả là `unchanged`, `revision` không đổi, không có job mới; một bản ghi hỏng không chặn bản khác; giá 0 thành null; danh mục cha đứng sau con trong file vẫn nhập được.
- [ ] **Bước 2: Viết runner** `@WorkerRole`, chỉ chạy khi có `oks.migration.catalog-file`. Mỗi lô 50 sản phẩm một transaction. In tổng kết; có bản ghi bị từ chối thì ghi `WARN` từng dòng.
- [ ] **Bước 3: Dữ liệu dev.** `make_seed.py` (stdlib, chạy `python3 -I`) đọc các trang HTML đã lưu ở một thư mục, xuất JSON đúng định dạng nhập. Tải lại 63 trang mẫu bằng `Fetcher` của `tools/baseline/crawl.py` để giữ nhịp lịch sự. Sản phẩm gắn danh mục theo breadcrumb; cây danh mục theo spec 8.6.
  - Bổ sung bằng tay 3 sản phẩm **ghi rõ là dữ liệu mẫu**: đủ mọi trường kể cả giá và tài liệu, thiếu mọi trường tùy chọn, và mô tả rất dài có bảng rộng.
- [ ] **Bước 4: Chạy thật** với `docker compose` dev. Database `oks-dev` là của chủ dự án: chỉ thêm dữ liệu, không xóa volume. Expected: 66 sản phẩm, 0 bị từ chối; chạy lần hai báo 66 `unchanged`.
- [ ] **Bước 5: `verify`, commit** `feat(migration): import a catalogue file and a development data set`.

## Task 7: Module `delivery`

**File**
- Tạo: `delivery/DeliveryProperties.java`, `delivery/application/RefreshPagesJob.java`, `application/command/{EnqueueRefresh,RefreshPages}.java`, `application/port/out/{Storefronts,EdgeCache}.java`
- Tạo: `delivery/adapter/in/event/ProductsChangedListener.java`, `adapter/in/job/RefreshPagesJobHandler.java`, `adapter/out/http/{HttpStorefronts,CloudflareEdgeCache,NoEdgeCache}.java`

```yaml
oks:
  delivery:
    storefront-origins: ${OKS_STOREFRONT_ORIGINS:}      # one address per instance, comma separated
    revalidate-key: ${OKS_REVALIDATE_KEY:}
    public-base-url: ${OKS_PUBLIC_BASE_URL:}
    cloudflare:
      zone-id: ${CLOUDFLARE_ZONE_ID:}
      api-token: ${CLOUDFLARE_API_TOKEN:}
```

- [ ] **Bước 1: Test listener:** tag và đường dẫn đúng bảng spec mục 7; đổi slug có cả slug cũ và mới; đổi danh mục có cả hai danh mục; 250 thay đổi được chia thành các job không quá 100 tag; rollback thì không có job.
- [ ] **Bước 2: Test handler** với hai HTTP server giả làm storefront và một làm Cloudflare:
  - Thứ tự ghi nhận được là làm mới mọi instance → warm-up → purge.
  - Một instance trả 500 hoặc không trả lời: job lỗi, **không** purge.
  - Warm-up trả 404 hoặc timeout: job vẫn thành công.
  - Purge chia tối đa 100 URL mỗi request; 429 từ Cloudflare làm job thử lại.
  - Chưa cấu hình Cloudflare: bỏ qua bước 3. Chưa cấu hình storefront ở `local`: bỏ qua cả job kèm một dòng log. Ở `prod` thiếu storefront hoặc key: `worker` không khởi động.
- [ ] **Bước 3: Viết code** bằng `RestClient`, timeout kết nối 2 giây, đọc 10 giây, không tự theo redirect. Key và token không xuất hiện trong log hay thông báo lỗi.
- [ ] **Bước 4: Đối chiếu API purge** với tài liệu Cloudflare hiện hành trước khi viết `CloudflareEdgeCache`. Adapter này chưa được thử với Cloudflare thật trong lát cắt này: ghi rõ ở runbook.
- [ ] **Bước 5: `verify`, commit** `feat(delivery): refresh cached pages after a product change`.

## Task 8: Khung `apps/storefront`

**File**
- Tạo: `apps/storefront/{package.json,next.config.ts,tsconfig.json,vitest.config.ts,eslint.config.mjs,.env.example}`, `app/{layout,not-found,error}.tsx`, `app/globals.css`, `postcss.config.mjs`, `app/internal/revalidate/route.ts`, `lib/{api,basket,saved,env}.ts`, `public/assets/` (logo, font)
- Tạo: `scripts/pnpm-docker.sh`
- Sửa: `pnpm-workspace.yaml` thêm `apps/storefront`; `.gitignore` thêm `.next/`

Phiên bản ghim chính xác: `next` 16.5.3, `react` và `react-dom` 19.3.1, `vitest` 5.1.2, `@playwright/test` 1.66.1, `typescript` 5.9.3, `tailwindcss` và `@tailwindcss/postcss` 4.3.5.

- [ ] **Bước 1: `next.config.ts`:** `transpilePackages: ["@oks/api-client"]`, không bật `cacheComponents`, không ghi ISR ra đĩa, giới hạn bộ nhớ cache, tắt `x-powered-by`, `X-Robots-Tag: noindex` khi `SITE_ENV` khác `production`. Tra tên tùy chọn trong `node_modules/next/dist/docs` của đúng bản đã cài, không dựa vào trí nhớ.
- [ ] **Bước 2: Token Tailwind.** `globals.css` chỉ có `@import "tailwindcss"`, `@font-face`, `@theme` và style nền. Lấy giá trị token từ `:root` và các giá trị lặp lại trong CSS của prototype. Preflight của Tailwind khác style nền của prototype: đối chiếu cỡ chữ, `line-height`, viền và `button`.
- [ ] **Bước 3: `lib/api.ts`** là nơi duy nhất gọi backend. Dùng thẳng `fetch` với kiểu lấy từ `@oks/api-client`, vì cần truyền `next: { tags, revalidate }`:

```ts
import "server-only";

const HOUR = 3600;

async function read<T>(path: string, tags: string[]): Promise<T | null> {
  const response = await fetch(`${env.apiBaseUrl}${path}`, {
    headers: { "X-OKS-Internal-Key": env.internalKey },
    next: { tags, revalidate: HOUR },
    signal: AbortSignal.timeout(5000),
  });
  if (response.status === 404) return null;
  // Thrown, not returned: Next.js keeps an expired page rather than caching a failure.
  if (!response.ok) throw new Error(`The API answered ${response.status} for ${path}`);
  return (await response.json()) as T;
}
```

  Test: tag đúng cho từng hàm, slug sai định dạng không gọi backend, 404 thành `null`, 500 ném lỗi.
- [ ] **Bước 4: `lib/basket.ts`.** Test: cộng dồn chặn ở 9.999; JSON hỏng, sai phiên bản, dòng thiếu trường bị bỏ mà không ném lỗi; sự kiện `storage` cập nhật tab khác; `localStorage` bị chặn thì vẫn dùng được trong phiên; ảnh chụp phía server luôn rỗng để không lệch hydration.
- [ ] **Bước 5: `/internal/revalidate`.** Test: thiếu hoặc sai key 401; tag lạ hoặc quá 100 tag 400; đúng thì gọi `revalidateTag(tag, { expire: 0 })` cho từng tag. So key theo thời gian cố định.
- [ ] **Bước 6: Chạy** `pnpm -F @oks/storefront typecheck`, `lint`, `test`, `build`. Expected: đều qua, và build **không cần** backend đang chạy.
- [ ] **Bước 7: Commit** `feat(storefront): Next.js skeleton, API access and browser stores`.

## Task 9: Trang sản phẩm, phần server

**File**
- Tạo: `app/[slug]/page.tsx`, `components/layout/{Header,Footer}.tsx`, `components/product/{ProductView,Specifications,ProductCard}.tsx`, `components/Icon.tsx`, `lib/{navigation,icons}.ts`
- Tạo: `e2e/{product.spec.ts,stub-api.ts}`, `playwright.config.ts`

```tsx
export const revalidate = 3600;
export const dynamicParams = true;

/** Nothing is rendered at build time: the build needs no backend, and each page is kept after its first visit. */
export function generateStaticParams() {
  return [];
}

export default async function SlugPage({ params }: Props) {
  const { slug } = await params;
  const route = await findRoute(slug);
  if (!route) notFound();
  if (route.moved) permanentRedirect(`/${route.slug}`);
  // ... product page
}
```

- [ ] **Bước 1: Test Playwright** với API giả, trên bản build production:
  - Tắt JavaScript: có `h1`, mô tả, thông số, breadcrumb, link sản phẩm liên quan.
  - Slug lạ 404; slug cũ 308 đúng một bước. Backend lỗi khi chưa có cache trả 500 và không cache.
  - Lượt hai có `x-nextjs-cache: HIT`, API giả không nhận thêm request.
  - Sau khi gọi `/internal/revalidate`, request kế tiếp có nội dung mới. Sản phẩm vừa tạo với slug từng 404 hiện ngay.
  - Mọi biến thể thiếu dữ liệu ở spec 8.3.
- [ ] **Bước 2: Chuyển component** từ prototype, giữ cấu trúc thẻ, thay class bằng utility Tailwind, đổi `<button>` điều hướng thành link. Mỗi component xong thì so ảnh với prototype ở 390, 768 và 1440 px, kể cả trạng thái hover và focus, rồi mới sang component kế tiếp. Prototype có nhiều lớp CSS ghi đè nhau: lấy giá trị từ computed style của trình duyệt, không đọc từ file CSS.
- [ ] **Bước 3: `lib/navigation.ts`** đúng cây danh mục Sapo ở spec 8.6. Test kiểm mọi link trong menu có trong `docs/baseline/url-inventory.csv`.
- [ ] **Bước 4: Mô tả HTML** đặt trong một lớp riêng viết tay ở `globals.css`, vì HTML này không gắn utility được. Bổ sung CSS cho bảng (bọc cuộn ngang trên mobile), ảnh và `h4`, vì prototype chưa có.
- [ ] **Bước 5: Chạy test, commit** `feat(storefront): server-rendered product page`.

## Task 10: Phần tương tác

**File**
- Tạo: `components/layout/{CategoryMenu,SearchBox,BasketButton}.tsx`, `components/product/{PurchasePanel,CopySku,ImageZoom,SaveButton}.tsx`, `components/overlay/{Dialog,BasketDialog,ContactDialog,Toast}.tsx`

- [ ] **Bước 1: Test Playwright:**
  - Thêm 3 sản phẩm, tải lại trang, số lượng trên header còn đúng. Tab thứ hai cập nhật theo.
  - Xóa trống ô số lượng rồi gõ `25` ra 25; rời ô khi trống thì về 1; nhập 99999 thì về 9.999.
  - Hộp thoại: focus không ra ngoài, Esc đóng, focus về nút đã mở.
  - Menu, tìm kiếm và hộp thoại dùng được chỉ bằng bàn phím.
  - Không có lỗi hydration hay lỗi console trên mọi trang test.
- [ ] **Bước 2: Viết component.** Component client chỉ nhận đúng các trường cần, không nhận cả object sản phẩm, để HTML không chứa dữ liệu hai lần.
- [ ] **Bước 3: `SearchBox`** là form `GET /search?q=`. Chưa có gợi ý, vì API tìm kiếm chưa có.
- [ ] **Bước 4: Chạy test, commit** `feat(storefront): basket, quantity, zoom and dialogs`.

## Task 11: SEO, ngân sách và CI

**File**
- Tạo: `lib/seo.ts`, `scripts/check-bundle.mjs`, `lighthouserc.json`, `.github/workflows/storefront.yml`

- [ ] **Bước 1: Test `lib/seo.ts`** theo spec 8.4: thứ tự lấy title và description; không có giá thì không có `offers`; không thương hiệu thì không có `brand`; `</script>` trong tên sản phẩm được mã hóa trong JSON-LD.
- [ ] **Bước 2: `check-bundle.mjs`** mở trang sản phẩm của bản build, cộng dung lượng gzip của mọi script được tải (bỏ `nomodule`), lỗi khi vượt ngân sách. Chứng minh script biết báo lỗi: chạy một lần với ngân sách 100 KB. Expected: fail, có liệt kê từng file.
- [ ] **Bước 3: CI** theo mẫu `api-client.yml`: typecheck, lint, Vitest, build, Playwright, ngân sách, Lighthouse mobile (LCP ≤ 2,0 s, CLS ≤ 0,05). Action ghim theo SHA. Dependabot đã theo workspace nên không cần thêm mục; chặn bản major của `next`.
- [ ] **Bước 4: Commit** `ci(storefront): tests, bundle budget and Lighthouse`.

## Task 12: Nghiệm thu và tài liệu

- [ ] **Bước 1: Chạy cả hệ thống ở máy dev:** compose, backend (`local,api,worker`), storefront bản production, dữ liệu của Task 6.
- [ ] **Bước 2: Kiểm 10 tiêu chí** ở spec mục 11, ghi số đo thật cho từng mục. Tiêu chí 3: đăng nhập, `PUT`, rồi đo thời gian tới khi trang đổi, lặp 10 lần, ghi trung vị và lần chậm nhất.
- [ ] **Bước 3: So giao diện.** Chụp prototype và bản mới ở 390, 768 và 1440 px với cùng một sản phẩm. Liệt kê mọi khác biệt; khác biệt ngoài spec thì sửa.
- [ ] **Bước 4: Đo tải nhẹ** 60 giây, 50 kết nối, trộn trang đã cache và chưa cache. Expected: không có 5xx hay 429. Chỉ chạy ở máy dev.
- [ ] **Bước 5: Tài liệu.** `technical-design.md`: mục 3 và 7.1 (ISR), 5 (module `routing`), 6.4, 11 (ngân sách), 9.2, thêm ADR-017 (`routing`) và ADR-018 (ISR), trả lời câu hỏi số 6 ở mục 18. README của backend và storefront, runbook (biến mới, header Nginx phải xóa, `/internal` không mở ra ngoài), trạng thái ở Overview mục 10.
- [ ] **Bước 6: Tự rà toàn bộ diff**, chạy lại `$MVN verify` và mọi kiểm tra của storefront, commit `docs: product detail slice`. Báo kết quả và hỏi trước khi push.

---

## Điểm cần chú ý khi review

- Transaction: slug, read model, audit và job phải cùng commit hoặc cùng hủy.
- Hai request đồng thời đổi slug hoặc sửa cùng sản phẩm.
- HTML mô tả là đường XSS chính, vì storefront chèn thẳng vào trang.
- Key nội bộ và key làm mới không được lọt vào bundle trình duyệt, log hay thông báo lỗi.
- Giá đang ẩn không được lộ qua API, JSON-LD hay dữ liệu gửi cho client component.
- Dữ liệu thiếu (thương hiệu, SKU, mô tả, ảnh, danh mục) là trường hợp phổ biến, không phải ngoại lệ.
