# Lát cắt trang danh mục Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Mọi URL danh mục và `/collections/all` mở ra trang thật, có phân trang, sắp xếp, được cache và tự làm mới.

**Architecture:** `catalog` dựng sẵn bảng `category_products` cùng transaction với `product_page_view`, API đọc theo index. Next.js chuyển `?page=` và `?sort=` thành đường dẫn nội bộ để mỗi tổ hợp là một trang ISR. `delivery` làm mới bằng tag `category:{id}`, `products`, `categories`.

**Tech Stack:** Java 25, Spring Boot 4.2, jOOQ, Flyway, PostgreSQL 18, Next.js 16.5.3, Tailwind 4, Vitest, Playwright.

**Spec:** [2026-12-25-category-page-slice-design.md](../specs/2026-12-25-category-page-slice-design.md)

## Global Constraints

- Comment trong code bằng tiếng Anh, tài liệu bằng tiếng Việt. Commit **không** có dòng ghi nhận Claude (`Co-Authored-By`, `Generated with`).
- Nhánh `feat/category-page-slice`, tạo từ `feat/media-slice`. Không push, không mở PR. Không sửa hay commit `OKS_NextJS_Components/`.
- Backend theo `apps/backend/README.md`; cuối task chạy `./scripts/mvnw-docker.sh verify` trong `apps/backend`, Expected `BUILD SUCCESS`. Storefront chạy qua `scripts/pnpm-docker.sh` và `scripts/playwright-docker.sh`. Xem hai bảng component và phần dùng chung trước khi viết mới.
- Không đụng container `oks-preview-*`, `oks-dev-*`, `hacom_crm_db`, volume `oks-pg-data`. Không dùng cổng 3000, 8080, 8081, 8000, 5433, 5434, 6380.
- 24 sản phẩm mỗi trang, cố định. `sort`: `newest` (mặc định), `name-asc`, `name-desc`. Số trang tối đa 4 chữ số.
- Mọi thứ chỉ đúng với Sapo nằm trong `tools/sapo/`.
- Không bịa dữ liệu: danh mục không có title hay description SEO thì để trống.
- JavaScript mỗi trang ≤ 165 KB gzip.

## Review Focus

1. Sản phẩm gắn cả danh mục cha lẫn con chỉ hiện một lần ở trang cha (Task 1).
2. Danh mục đổi cha: sản phẩm chỉ gắn **phụ** vào danh mục đó cũng phải rời nhánh cũ (Task 1).
3. Sản phẩm trùng tên, hoặc tên chỉ khác dấu hay hoa thường: phân trang theo tên không lặp, không sót (Task 3).
4. Sản phẩm bị ẩn làm trang cuối biến mất: `?page=n` cuối trả 404 sau khi làm mới (Task 4).
5. `?page=2` trên slug sản phẩm và trên slug cũ của danh mục (Task 4).

---

### Task 1: Read model danh sách

**Files:** migration `V2026_12_25_0900__catalog_category_products.sql`; `JooqProductPageProjector`, `ProductPageProjector`, `CategoryTree`, `ProductsChanged` (Javadoc); `EnqueueRefresh`. Test: `JooqProductPageProjectorTests`, `ConcurrentPageRebuildTests`, test của `EnqueueRefresh`, test migration.

**Interfaces — Produces:** bảng `catalog.category_products(category_id, product_id, name)`; cột `product_page_view.name`; `Change.categoryIds` = mọi danh mục có danh sách đổi, gồm cấp cha.

- [x] **Step 1: Migration.** `name text COLLATE "vi-x-icu" GENERATED ALWAYS AS (card ->> 'name') STORED` trên `product_page_view`, index `(name, product_id)`. `category_products`: khóa chính `(category_id, product_id)`, index `(category_id, name, product_id)`, index `(product_id)`, `name` cùng collation, khóa ngoại tới `product_page_view` `ON DELETE CASCADE` và tới `categories`. Điền dữ liệu có sẵn bằng truy vấn đệ quy dùng `UNION`.
- [x] **Step 2: Test đỏ cho projector:** sản phẩm gắn con có dòng ở con, cha, ông; gắn cả cha và con chỉ một dòng mỗi danh mục; bản nháp không có dòng; đổi tên thì `name` đổi; bỏ gắn thì mất dòng ở cả nhánh; dựng lại không đổi gì thì không ghi, không tăng `revision`; migration điền đúng như projector.
- [x] **Step 3: Test đỏ cho đổi cây:** đổi cha của danh mục, sản phẩm chỉ gắn phụ vào nó rời nhánh cũ và vào nhánh mới; `rebuildOfCategories` tìm sản phẩm qua `product_categories`, không chỉ danh mục chính.
- [x] **Step 4: Test đỏ cho `Change`:** đổi thẻ hoặc thương hiệu → mọi danh mục trước và sau; chỉ đổi mô tả → rỗng; thêm một danh mục phụ → danh mục đó và cấp cha của nó, dù trang sản phẩm không đổi thì `revision` giữ nguyên.
- [x] **Step 5: Cài đặt** tới khi xanh. So sánh tập danh mục cũ và mới trong `sameContent`/`sameInLists`; giữ nguyên thứ tự khóa của `TaxonomyRepository`.
- [x] **Step 6: `EnqueueRefresh`:** một `Change` có 250 danh mục và 3 slug thành nhiều job, mỗi job ≤ 100 tag, mọi tag đều có mặt, job nào có slug thì có `product:`. Bỏ `Assert` hiện tại.
- [x] **Step 7:** `verify`, commit `feat(catalog): lists of products by category`.

### Task 2: Danh mục: SEO, event, tag

**Files:** migration `V2026_12_25_0910__catalog_category_seo.sql`; `Category.Content`, `CatalogBatch.CategoryRecord`, `CatalogFile`, `ImportTaxonomy`, `ImportCatalog`; mới `catalog/events/CategoriesChanged.java`; `delivery` listener và `EnqueueRefresh`; `tools/sapo/make_seed.py` và test; `tools/seed/catalog-dev.json`; README backend.

**Interfaces — Produces:** `Category.Content(name, slug, parentId, position, seoTitle, seoDescription)`; `record CategoriesChanged(Set<String> slugs)`; tag `products` đi kèm mọi `Change` có `categoryIds` khác rỗng hoặc có sản phẩm vào hay ra; tag `categories` cho mọi `CategoriesChanged`.

- [x] **Step 1: Thêm `boolean listed` vào `ProductsChanged.Change`:** true khi sản phẩm vào, ra hoặc đổi thẻ, kể cả sản phẩm không có danh mục. `EnqueueRefresh` thêm tag `products` khi true. Test đỏ trước.
- [x] **Step 2: SEO:** `seo_title` tối đa 300, `seo_description` tối đa 1.000 ký tự, chuỗi trống thành null, theo `Texts`. File nhập cũ không có hai trường vẫn đọc được, `formatVersion` giữ 1. Test nhập, nhập lại không đổi gì.
- [x] **Step 3: Event:** thêm hoặc sửa danh mục phát đúng một `CategoriesChanged` mỗi lô, `slugs` gồm mọi slug cũ và mới của các danh mục đó; lô không đổi danh mục thì không phát; rollback thì không có job. Listener tạo job với tag `categories` và `slug:{slug}`, warm-up các slug đó.
- [x] **Step 4: `make_seed.py`** thêm tham số `--inventory docs/baseline/url-inventory.csv`, lấy `title` và `description` theo slug. Cập nhật `catalog-dev.json` chỉ ở hai trường mới của `categories`; phần còn lại không đổi (kiểm bằng `git diff --stat` và so JSON).
- [x] **Step 5:** `verify`, `python3 -I -m unittest discover -s tools/sapo -p 'test_*.py'`, commit `feat(catalog): categories with SEO texts, and pages that follow them`.

### Task 3: API

**Files:** mới `CategoryController`, `ProductListController`, DTO, mapper trong `catalog/adapter/in/web`; query `GetCategory`, `ListTopCategories`, `ListProducts`; port `ProductLists` và `JooqProductLists`; `apps/packages/api-client`. Test: API, query, hợp đồng OpenAPI.

**Interfaces — Produces** (tên trong OpenAPI): `CategoryResponse{id,name,slug,seoTitle,seoDescription,breadcrumb[{name,slug}],children[CategoryLinkResponse]}`, `CategoryLinkResponse{id,name,slug,productCount}`, `ProductListResponse{items: ProductCardResponse[],page,pageSize,totalItems,totalPages}`.

- [x] **Step 1: Test đỏ** cho bốn endpoint ở spec mục 5: `page=0`, `page=abc`, `sort=price` → 400; trang vượt quá → 404; danh mục trống trang 1 → 200, `totalPages` = 0; slug lạ và slug sản phẩm → 404.
- [x] **Step 2: Test đỏ cho thứ tự:** 60 sản phẩm, trong đó 30 trùng tên và vài tên chỉ khác dấu hay hoa thường: ghép mọi trang lại, mỗi sản phẩm đúng một lần, ở cả ba thứ tự. `newest` theo `product_id` giảm dần; theo tên thì `product_id` phá thế bằng nhau, và `name-desc` là đảo ngược của `name-asc`.
- [x] **Step 3: Cài đặt.** Lấy 24 khóa từ index trước, rồi mới nối `product_page_view` để đọc `card`. Đếm và đọc trang trong cùng một snapshot. Rate limit và key nội bộ như các API công khai hiện có.
- [x] **Step 4: Đo** trên database Testcontainers với 100.000 sản phẩm giả, danh mục lớn nhất chứa tất cả: trang đầu và trang cuối, 200 lượt mỗi loại, ghi p95 vào báo cáo; `EXPLAIN` không có `Seq Scan` trên `product_page_view`. Mục tiêu ≤ 50 ms. Kịch bản đo không vào bộ test thường.
- [x] **Step 5:** sinh lại api-client, `verify`, `check` của api-client, commit `feat(catalog): categories and lists of products in the API`.

### Task 4: Storefront: URL, cache, SEO

**Files:** `next.config.ts`; `app/[slug]/page.tsx`; mới `app/[slug]/view/[sort]/[page]/page.tsx`, `app/collections/all/page.tsx` và bản `view`; `lib/api.ts`, `lib/tags.ts`, `lib/seo.ts`; mới `lib/listing.ts`; `app/internal/revalidate`. Test: Vitest, `tests/production`, `e2e/stub-api.ts`, `e2e/category.spec.ts`.

**Interfaces — Produces:** `lib/listing.ts`: `type Sort`, `listingHref(path, {sort, page}): string` (bỏ tham số mặc định, `sort` trước `page`); `getCategory(route)`, `getCategoryProducts(route, {sort, page})`, `getProducts({sort, page})`, `getTopCategories()`; `Route.type` gồm `CATEGORY`; `CategoryView({category, siblings, list, sort})`.

- [x] **Step 1: Test đỏ cho `rewrites`** trên bản build production: mọi dòng của bảng spec mục 7.1, kể cả `?page=02`, `?page=10000`, `?sort=evil&page=2`, và lượt thứ hai trả `HIT` mà API giả không nhận request nào.
- [x] **Step 2: Tag:** `category:{id}` và `categories` cho trang danh mục; `products` và `categories` cho `/collections/all`. `/internal/revalidate` nhận đúng hai tag mới. Test: ẩn sản phẩm làm trang cuối biến mất thì sau làm mới `?page=n` trả 404.
- [x] **Step 3: SEO** theo spec mục 7.3, gồm " - Trang n", canonical từng trang, canonical bỏ `sort`, `BreadcrumbList`. Test đơn vị và một test trên HTML thật.
- [x] **Step 4: Trang tối thiểu đúng ngữ nghĩa:** `h1`, breadcrumb, danh sách `ProductCard`, phân trang bằng link. Đọc và đi hết các trang được khi tắt JavaScript. Trang sản phẩm không đổi (các test cũ vẫn xanh).
- [x] **Step 5:** typecheck, lint, unit, production, e2e, commit `feat(storefront): addresses of categories, kept like any other page`.

### Task 5: Giao diện trang danh mục

**Files:** `components/category/` (`CategoryView`, `CategorySidebar`, `SortSelect`, `Pagination`), `components/layout/Breadcrumb` dùng chung với trang sản phẩm nếu tách được mà không đổi giao diện; `components/ui` khi cần. Test: `e2e/category.spec.ts`, ảnh chụp.

- [x] **Step 1:** Dựng theo `OKS_NextJS_Components/components/CatalogPage.tsx` và `globals.css` của nó, với các khác biệt ở spec mục 7.2. Chỉ `SortSelect` là client component mới.
- [x] **Step 2: Cột bên:** danh mục con kèm số; không có con thì các danh mục cùng cấp, không kèm số, đánh dấu danh mục đang xem; `/collections/all` hiện cấp một kèm số. Trên điện thoại nằm trong `<details>`.
- [x] **Step 3: Phân trang** theo cách rút gọn "…" của prototype; test đơn vị cho 1, 2, 7, 8, 27 trang ở đầu, giữa, cuối.
- [x] **Step 4: Trạng thái trống,** ảnh hàng đầu `loading="eager"`, còn lại lazy; `sizes` của thẻ đúng với lưới mới.
- [x] **Step 5: Bàn phím và trình đọc màn hình:** `nav` có tên, `aria-current="page"`, ô sắp xếp có nhãn; đổi thứ tự thì về trang 1.
- [x] **Step 6:** So ảnh chụp với prototype ở 390, 768, 1440 px. Toàn bộ kiểm tra storefront và `check:bundle`, commit `feat(storefront): the look of the category pages`.

### Task 6: Nghiệm thu và tài liệu

- [x] **Step 1:** Chạy cả hệ thống ở database và cổng riêng, nhập `catalog-dev.json`, kiểm đủ 9 tiêu chí ở spec mục 9, ghi số đo thật. Lighthouse 5 lượt mỗi trang, trung vị, chạy khi máy rảnh.
- [x] **Step 2: Tài liệu:** technical-design mục 7.1, 7.2, 8 (tag, warm-up trang đầu); README hai phía; runbook (nâng PostgreSQL đổi phiên bản ICU thì `REINDEX` hai index theo tên); Overview mục 10.
- [x] **Step 3:** Chạy lại toàn bộ kiểm tra hai phía, commit `docs: category page slice`.
