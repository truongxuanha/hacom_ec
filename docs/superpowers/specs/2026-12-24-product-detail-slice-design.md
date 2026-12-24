# Lát cắt trang chi tiết sản phẩm: thiết kế

| Mục | Nội dung |
|---|---|
| Ngày | 24/12/2026 |
| Trạng thái | Chốt, bắt đầu làm (quyết định ở mục 12) |
| Thuộc | [Overview.md](../../../Overview.md) mục 10, giai đoạn 1, bước 1 |
| Liên quan | [technical-design.md](../../technical-design.md) mục 6–9, 11; [baseline](../../baseline/README.md) |
| Kế hoạch | [2026-12-24-product-detail-slice.md](../plans/2026-12-24-product-detail-slice.md) |

## 1. Mục tiêu

Một trang sản phẩm chạy thật qua mọi tầng: PostgreSQL → API → Next.js → sửa sản phẩm → trang tự cập nhật. Phần rủi ro nhất của hệ thống là SEO và cache nhiều tầng, nên cần kiểm chứng trước khi làm các trang còn lại.

Xong nghĩa là:

1. Mở `/{slug}` thấy trang có giao diện như prototype `OKS_NextJS_Components`, nội dung nằm sẵn trong HTML.
2. Sửa sản phẩm qua API admin thì trang đổi trong vòng 5 giây, không build lại.
3. Slug không tồn tại trả 404 thật. Slug cũ chuyển hướng vĩnh viễn sang slug mới.
4. Các trang sau (danh mục, bài viết) dùng lại được khung: định tuyến slug, cache, giỏ báo giá, layout.

## 2. Phạm vi

**Trong phạm vi**

- Schema `catalog` (thương hiệu, danh mục, sản phẩm, biến thể, ảnh, tài liệu) và read model của trang sản phẩm.
- Module `routing`: slug duy nhất toàn site và redirect.
- API công khai: tra slug, chi tiết sản phẩm, sản phẩm liên quan. API admin: xem và sửa một sản phẩm.
- Nhập hàng loạt từ một file JSON trung gian. File export của Sapo sau này được chuyển sang đúng định dạng này.
- Module `delivery`: làm mới Next.js, gọi trước trang (warm-up), purge Cloudflare.
- `apps/storefront`: layout, trang sản phẩm, giỏ báo giá phía trình duyệt, CI.

**Ngoài phạm vi**

| Việc | Làm ở đâu |
|---|---|
| Đọc file export của Sapo | Lát cắt import, khi có file |
| Gửi yêu cầu báo giá lên server | Lát cắt `quotation`. Ở lát cắt này giỏ chỉ lưu trên trình duyệt |
| Trang danh mục, tìm kiếm, bài viết, trang chủ, sitemap | Bước 2–3 |
| Giao diện admin | Bước 4 |
| Chuyển ảnh sang R2, tạo WebP/AVIF | Lát cắt `media` |
| Nginx, Cloudflare thật, cache Redis dùng chung cho nhiều instance Next.js | Lát cắt triển khai |

**Không được làm**

- Bịa dữ liệu: không tự tạo giá, tồn kho, thương hiệu hay đánh giá khi nguồn không có.
- Đổi giao diện prototype, trừ các trường hợp ẩn phần không có dữ liệu ở mục 8.
- Sửa thư mục `OKS_NextJS_Components`. Nó là bản gốc để so sánh.

## 3. Dữ liệu thật khác prototype thế nào

Khảo sát 63 trong 637 trang sản phẩm của site hiện tại (60 trang ngẫu nhiên, 3 trang chọn tay), ngày 24/12/2026:

| Prototype giả định | Thực tế trên site | Hệ quả |
|---|---|---|
| Sản phẩm nào cũng có thương hiệu | 62/63 để trống | Thương hiệu không bắt buộc |
| Sản phẩm nào cũng có mã (SKU) | Trang công khai không hiện SKU. Export có thể có | SKU không bắt buộc, không ép duy nhất |
| Mô tả luôn có, dạng văn bản đơn giản | 20/63 để trống. Còn lại là HTML, 9 trang có bảng, có thẻ rác từ Word (`<o:p>`) | Lưu HTML đã làm sạch, phải có CSS cho bảng |
| Có thông số dạng nhãn/giá trị | Không có trường riêng, chỉ nằm trong phần mô tả | Thông số rỗng là bình thường |
| "Liên hệ báo giá" | 63/63 có giá 0 | Giá 0 của Sapo nhập thành "không có giá" |
| Một biến thể | 63/63 không có lựa chọn biến thể | Giữ bảng biến thể, UI chưa cần chọn |

Mẫu này chỉ đọc phần công khai. Khi có file export phải kiểm lại, nhất là SKU, thương hiệu và biến thể.

## 4. Các phương án đã cân nhắc

### 4.1. Cách cache của Next.js

Đã thử cả hai bằng một ứng dụng nhỏ, Next.js 16.5.3, chạy bản production:

| | ISR (`revalidate` + tag trên `fetch`) | `cacheComponents` + `"use cache"`, tham số đọc trong `<Suspense>` |
|---|---|---|
| Slug không tồn tại | 404 | **200** |
| Slug đã đổi | 308 kèm `Location` | **200** |
| `Cache-Control` | `s-maxage=3600` | `private, no-store` |
| `revalidateTag(tag, { expire: 0 })` | Request kế tiếp thấy bản mới | Request kế tiếp thấy bản mới |

**Chọn ISR.** Mã trạng thái sai làm Google giữ URL chết, và `no-store` làm Cloudflare không cache được HTML. Điều này thay cho gợi ý `"use cache"` ở technical-design mục 3 và 7.1.

Đánh đổi: Next.js báo bản major kế tiếp sẽ bật Cache Components mặc định. Vì vậy ghim Next.js 16 và để toàn bộ phần đọc dữ liệu ở một file (`lib/api.ts`) để đổi về sau ít việc. Chưa thử các cách viết khác của Cache Components.

### 4.2. Tra slug

- **Hai lần gọi (chọn):** `GET /routes/{slug}` cho biết loại trang, rồi gọi API của loại đó. Mỗi loại trang giữ API riêng và module `routing` không phải biết nội dung.
- Một lần gọi trả cả nội dung: nhanh hơn khi cache trống nhưng buộc một module gom dữ liệu của mọi module khác.

Chỉ lần render đầu tiên trả giá cho lần gọi thứ hai.

### 4.3. Nơi đặt slug và redirect

- **Module `routing` riêng (chọn), ADR-017.** Sản phẩm, danh mục, bài viết và trang tĩnh thuộc hai module khác nhau nhưng dùng chung một không gian slug.
- Đặt trong `catalog`: `content` phải phụ thuộc `catalog` chỉ để giữ slug.
- Đặt trong `platform`: `platform` không chứa nghiệp vụ.

`migration` vẫn là nơi nhập redirect cũ, nhưng ghi qua API của `routing`.

### 4.4. CSS

- **Tailwind 4 (chủ dự án chọn),** đúng với technical-design mục 5. Màu, bo góc, bóng, cỡ chữ và điểm gãy màn hình của prototype thành token trong `@theme`; component dùng utility.
- Dùng nguyên `globals.css` của prototype: ít việc hơn, nhưng mọi trang sau tiếp tục phụ thuộc một file CSS chung 93 KB.

Rủi ro của Tailwind là lệch giao diện khi chuyển. Vì vậy mỗi component được so ảnh chụp với prototype (mục 11). CSS viết tay chỉ còn cho phần không gắn class được: HTML mô tả sản phẩm.

## 5. Dữ liệu

### 5.1. Schema `catalog`

Cột chung của aggregate (`id`, `version`, `created_*`, `updated_*`) theo quy ước nền móng.

| Bảng | Cột chính |
|---|---|
| `brands` | `name`, `source_id` null, duy nhất |
| `categories` | `name`, `slug`, `parent_id` null, `position`, `source_id` null, duy nhất |
| `products` | `name`, `slug`, `status` (`DRAFT`/`PUBLISHED`), `brand_id` null, `primary_category_id` null, `summary` null, `description_html` null (đã làm sạch), `specs jsonb` (mảng `{label, value}`, giữ thứ tự), `seo_title` null, `seo_description` null, `source_id` null, duy nhất |
| `product_categories` | `product_id`, `category_id` |
| `product_variants` | `product_id`, `id`, `position`, `name` null, `sku` null, `price numeric` null, `currency` null, `price_visible`, `source_id` null. Mỗi sản phẩm có ít nhất một dòng |
| `product_media` | `product_id`, `position`, `url`, `alt` null, `width` null, `height` null |
| `product_documents` | `product_id`, `position`, `name`, `url` |
| `product_page_view` | Read model, mục 5.3 |

Quy tắc:

- Biến thể có `id` riêng, không định danh bằng vị trí: giỏ và dòng báo giá lưu `variantId`, nên đổi thứ tự biến thể không được làm chúng trỏ sang biến thể khác.
- `currency` có khi và chỉ khi có `price`.
- `sku` có index nhưng không duy nhất: Overview mục 5 yêu cầu kiểm dữ liệu thật trước khi đặt ràng buộc.
- `price` null hoặc `price_visible = false` thì API công khai không trả giá. Giá phải lớn hơn 0; giá 0 lúc nhập được đổi thành null.
- URL ảnh và tài liệu phải là `https`.
- `source_id` là id của Sapo, dùng để nhập lại không tạo bản trùng.

### 5.2. Schema `routing`

- Một bảng `slugs(slug PK, entity_type, entity_id, is_current, visible, assigned_at)` cho cả slug hiện tại và slug cũ. Mỗi thực thể có đúng một dòng `is_current`; các dòng còn lại là redirect tới dòng đó, nên đổi slug nhiều lần không tạo chuỗi redirect.
- Dùng một bảng để khóa chính tự ngăn một slug vừa là trang của thực thể này vừa là redirect của thực thể khác, kể cả khi hai transaction chạy song song.
- Module sở hữu thực thể đặt `visible`, để `routing` không phải biết trạng thái sản phẩm.

Quy tắc:

- Đổi slug thì slug cũ tự thành redirect. Thực thể được nhận lại slug cũ của chính mình.
- Slug đang dùng, hoặc đang là redirect của thực thể khác, thì từ chối: `409 routing.slug-taken`.
- Slug có 1–200 ký tự gồm `a-z`, `0-9` và `-`, bắt đầu bằng chữ hoặc số. Được phép kết thúc bằng `-` vì dữ liệu hiện tại có một slug như vậy.
- Từ chối tên dành riêng: `admin`, `api`, `internal`, `collections`, `blogs`, `cart`, `account`, `search`, `products`, `saved`, `news`, `services`, `catalogue`, `about`, `supplier`. Đã đối chiếu: không slug nào trong 1.188 URL trùng danh sách này.
- Chỉ sản phẩm `PUBLISHED` được tra ra. Bản nháp vẫn giữ slug nhưng API công khai trả 404.

### 5.3. Read model `product_page_view`

- Cột: `product_id` PK, `slug`, `primary_category_id`, `brand_id`, `card jsonb` (dữ liệu của thẻ sản phẩm), `page jsonb` (toàn bộ trang), `revision bigint`, `updated_at`.
- Chỉ có dòng khi sản phẩm `PUBLISHED`. Dựng lại trong cùng transaction với thao tác ghi, và tăng `revision` mỗi lần nội dung đổi.
- Đổi tên thương hiệu hoặc danh mục thì dựng lại mọi sản phẩm liên quan.
- Không thêm cache Valkey ở backend cho trang này. Next.js đã cache, và đọc một dòng theo khóa chính đủ nhanh. Thêm một tầng nữa chỉ thêm một chỗ phải làm mới. Điều này khác technical-design mục 6.4.

## 6. API

| Endpoint | Trả về |
|---|---|
| `GET /api/v1/routes/{slug}` | `{type: "PRODUCT", id, slug, moved}`. `moved = true` khi slug gửi lên là slug cũ; `slug` luôn là slug hiện tại. Không có: 404 |
| `GET /api/v1/products/{slug}` | Trang sản phẩm từ `page`, `ETag` theo `revision` |
| `GET /api/v1/products/{slug}/related` | Tối đa 5 thẻ sản phẩm cùng danh mục chính, cùng thương hiệu xếp trước. Không có danh mục: danh sách rỗng |
| `GET /api/v1/admin/products/{id}` | Dữ liệu đầy đủ để sửa, `ETag` theo `version`. Quyền `catalog:read` |
| `PUT /api/v1/admin/products/{id}` | Ghi đè toàn bộ sản phẩm, bắt buộc `If-Match`. Quyền `catalog:write` |

Lần `PUT` thành công ghi audit log, cập nhật slug, read model và tạo job làm mới, tất cả trong một transaction.

**Mô tả HTML** được làm sạch ở server mỗi lần ghi, bằng jsoup với danh sách thẻ được phép: đoạn văn, tiêu đề `h2`–`h4`, danh sách, bảng, `strong`, `em`, `sub`, `sup`, `br`, link `http(s)`/`mailto`/`tel`, ảnh `https`. Bỏ mọi `style`, `class`, script, iframe và thẻ của Word. `h1` trong mô tả đổi thành `h2`, để mỗi trang chỉ có một `h1`.

**Rate limit cho storefront.** Mọi request từ Next.js đến từ một IP, nên nhóm `public-read` (300 request/phút) sẽ chặn chính website khi có nhiều trang chưa cache. Trước đây mình đề xuất Next.js chuyển tiếp IP của khách. Cách đó không dùng được với ISR, vì trang dựng một lần cho mọi khách nên không gắn với IP nào. Thay vào đó:

- Next.js gửi header `X-OKS-Internal-Key`. Backend so khớp theo thời gian cố định, đúng thì bỏ qua nhóm `public-read` (chỉ nhóm này).
- Key sai hoặc chưa cấu hình thì request vẫn bị tính như thường. Key không mở thêm quyền nào.
- Trình duyệt không bao giờ nhận key. Nginx phải xóa header này khỏi request bên ngoài (ghi vào runbook).

## 7. Cập nhật nội dung

```text
PUT sản phẩm (một transaction)
  → products + slugs + product_page_view + audit
  → event ProductChanged → delivery tạo job RefreshPagesJob
Worker chạy job, đúng thứ tự
  1. POST /internal/revalidate tới từng instance storefront
  2. GET lại các trang bị ảnh hưởng (warm-up)
  3. Purge Cloudflare theo URL (chỉ khi đã cấu hình)
```

| Tag | Gắn vào | Làm mới khi |
|---|---|---|
| `slug:{slug}` | Kết quả tra slug, kể cả 404 | Slug được thêm, đổi, ẩn hoặc hiện |
| `product:{id}` | Trang sản phẩm, gồm cả danh sách liên quan trên trang đó | Sửa sản phẩm |
| `category:{id}` | Danh sách sản phẩm liên quan trên mọi trang của danh mục | Sản phẩm vào hoặc ra khỏi danh mục (đăng, ẩn, chuyển danh mục chính: cả danh mục cũ và mới), đổi thẻ hoặc thương hiệu |

- Sửa phần không có trên thẻ (mô tả, thông số, tài liệu, SEO) chỉ làm mới trang của chính sản phẩm. Nếu lần sửa nào cũng gửi tag `category:`, cả danh mục phải dựng lại. Đổi tên danh mục hay thương hiệu, và nhập từ file, theo cùng quy tắc.
- Đường dẫn cần gọi lại gồm slug hiện tại và slug cũ nếu có đổi.
- Job chạy lại an toàn. Một instance storefront lỗi thì cả job thử lại. Địa chỉ từng instance khai trong cấu hình, nên nhiều instance vẫn đúng khi chưa có cache dùng chung.
- Lỗi ở warm-up không làm hỏng job, chỉ ghi log: trang vẫn tự dựng ở lượt xem đầu. Warm-up có giới hạn 30 giây cho mỗi instance, và dừng sớm sau ba lần liên tiếp không trả lời hoặc trả `5xx`, vì purge Cloudflare chờ nó.
- Nhập hàng loạt gom tối đa 100 tag mỗi job, không tạo một job cho mỗi sản phẩm.
- Cache của Next.js nằm trong bộ nhớ, có giới hạn dung lượng, không ghi ra đĩa. Nếu không, người gọi hàng loạt slug bừa sẽ làm đầy đĩa bằng các trang 404.
- Mọi trang có hạn dự phòng 1 giờ, kể cả 404. Trang sản phẩm khác đang hiện thẻ của sản phẩm vừa sửa sẽ mới ngay ở Next.js, nhưng ở Cloudflare có thể cũ tới 1 giờ.

`/internal/revalidate` yêu cầu header `X-OKS-Revalidate-Key`, tối đa 100 tag, mỗi tag đúng một trong ba dạng trên. Nginx không mở đường dẫn này ra ngoài.

## 8. Storefront

### 8.1. Cấu trúc

```text
apps/storefront/
├── app/
│   ├── layout.tsx, globals.css, not-found.tsx
│   ├── [slug]/page.tsx              # tra slug → trang sản phẩm / redirect / 404
│   └── internal/revalidate/route.ts
├── components/
│   ├── layout/    Header, Footer (server) + CategoryMenu, SearchBox, BasketButton (client)
│   ├── product/   ProductView, Specifications, ProductCard (server)
│   │              + PurchasePanel, AddButton, CopySku, Gallery, ImageZoom, SaveButton (client)
│   ├── overlay/   BasketDialog, ContactDialog (client)
│   └── ui/        component dùng chung: Button, Dialog, QuantityInput, Toast…
└── lib/           api.ts, basket.ts, saved.ts, seo.ts, navigation.ts
```

### 8.2. Sửa gì so với prototype

| Prototype | Bản mới |
|---|---|
| Cả trang là client component, kèm dữ liệu 18 sản phẩm | Nội dung là Server Component, chỉ các phần tương tác ở mục 8.1 chạy ở trình duyệt |
| Điều hướng bằng `<button onClick={router.push}>` | Thẻ link thật, giữ nguyên kiểu dáng |
| URL `/products/{id}` | `/{slug}` |
| Một store chung, đổi gì cũng render lại tất cả | `basket` và `saved` là hai store nhỏ, đọc bằng `useSyncExternalStore` |
| Giỏ lưu `{id: số lượng}`, cần toàn bộ danh sách sản phẩm để hiển thị | Mỗi dòng lưu `productId, variantId, slug, name, sku, image, quantity`, có số phiên bản |
| Tin dữ liệu trong `localStorage` | Kiểm tra khi đọc, hỏng thì bỏ dòng hỏng. Đồng bộ giữa các tab |
| Cộng dồn vượt 9.999, ô số lượng nhảy về 1 khi đang gõ | Chặn ở 9.999, chỉ chuẩn hóa khi rời ô |
| Hộp thoại không giữ focus | Dùng `<dialog>` của trình duyệt |
| Chỉ có một ảnh | Sản phẩm có từ 2 ảnh thì có dải ảnh nhỏ dưới ảnh chính (chủ dự án duyệt 24/12/2026). Chọn ảnh nào thì ảnh chính và ảnh lớn theo ảnh đó; hộp ảnh lớn có nút ảnh trước, ảnh sau. Ảnh đầu tiên nằm trong HTML và được tải ưu tiên, ảnh nhỏ tải khi cần |
| Không báo khi danh sách không lưu được hoặc số lượng bị chặn | Báo khi đã đủ 200 sản phẩm, khi số lượng chạm 9.999 và khi trình duyệt không cho lưu |
| Link "Quản trị" công khai ở đầu và cuối trang | Bỏ |

### 8.3. Khi thiếu dữ liệu

- Không có thương hiệu: ẩn tên thương hiệu và dòng "Thương hiệu" trong thông số.
- Không có SKU: ẩn dòng "Mã sản phẩm" và nút sao chép.
- Không có danh mục: breadcrumb còn "Trang chủ / Sản phẩm / tên".
- Không có mô tả hoặc thông số: hiện câu thông báo có sẵn của prototype.
- Không có ảnh: hiện khung trống cùng kích thước với logo OKS.
- Chỉ có một ảnh: không có dải ảnh nhỏ. Ảnh không có chữ thay thế: dùng tên sản phẩm.
- Không có JavaScript: hiện ảnh đầu tiên.

### 8.4. SEO

- `title`: `seo_title`, không có thì dùng tên sản phẩm. Không tự thêm hậu tố, để title đang có trên Google giữ nguyên.
- `description`: `seo_description`, rồi `summary`, rồi 160 ký tự đầu của mô tả. Không có gì thì bỏ thẻ.
- `canonical` tuyệt đối theo `SITE_URL`, cùng Open Graph.
- JSON-LD `Product` và `BreadcrumbList`. Chỉ có `offers` khi có giá thật, `brand` và `sku` khi có dữ liệu. Hệ quả: sản phẩm không có giá sẽ không đủ điều kiện hiện kết quả sản phẩm nâng cao của Google.
- Môi trường khác production gửi `X-Robots-Tag: noindex`.

### 8.5. Phần tạm trong lát cắt này

- Hộp thoại báo giá cho xem và sửa danh sách, kèm số điện thoại và email. Form gửi chưa có, vì chưa có nơi nhận. Hộp thoại tư vấn cũng vậy: chỉ có số điện thoại, email và mã sản phẩm đang xem. Site chưa ra ngoài trước khi có lát cắt `quotation`.
- Menu lấy từ `lib/navigation.ts` (mục 8.6) cho tới khi có API danh mục. Link tới trang chưa làm sẽ ra 404 ở máy dev cho tới khi có trang đó.
- Ảnh dùng thẳng URL nguồn (CDN của Sapo). **Phải chuyển ảnh sang R2 trước khi hủy Sapo**, nếu không ảnh mất. Việc này thuộc lát cắt `media`.

### 8.6. Menu danh mục

Lấy đúng cây danh mục, tên và thứ tự ở trang `/collections/all` của site hiện tại (đọc ngày 24/12/2026). Prototype chỉ có một cấp, nên giữ kiểu dáng menu của prototype và thêm danh sách con khi mở một nhóm.

| Nhóm | Danh mục con |
|---|---|
| Thiết bị Điện & Tự động hóa (`thiet-bi-dien-tu-dong-hoa`) | `thiet-bi-bao-ve-dong-cat-mccb-contactor-meter`, `bo-nguon-va-phu-kien-cap-dau-noi-phu-kien-lap-dat`, `dieu-khien-tu-dong-hoa-plc-bien-tan-cam-bien-timer`, `chieu-sang-va-den-bao-den-chi-thi-den-uv-den-exit` |
| Phụ tùng & Vật tư Cơ khí (`phu-tung-vat-tu-co-khi`) | `phu-tung-du-phong-thay-the-vong-bi-dai-xich-bang-tai`, `vat-tu-tieu-hao-dau-mo-boi-tron-keo-silicon-son`, `thiet-bi-nganh-nuoc-bom-van-ong-phu-kien-lap-dat`, `thiet-bi-nganh-khi-nen-hoi-van-xy-lanh-dau-noi-loc`, `thiet-bi-thuy-luc-xy-lanh-ong-tuy-o-roang-phot` |
| Dụng cụ Cơ & Điện (Tools) (`dung-cu-co-dien-tools`) | `dung-cu-co-khi-cam-tay`, `dung-cu-dung-dien`, `dung-khi-nen-thuy-luc`, `dung-cu-do-co-dien`, `dung-cu-thiet-bi-han`, `tieu-hao-mai-mon`, `hop-bo-thung-dung-cu` |
| Phòng sạch - Cleanroom (`phong-sach-cleanroom`) | `thiet-ke-thi-cong-phong-sach-panel-hvac-san-epoxy`, `trang-thiet-bi-phong-sach-quan-ao-mu-giay-dung-cu-inox` |
| Dịch vụ kỹ thuật Cơ Điện (`dich-vu-ky-thuat-co-dien`) | `gia-cong-che-tao-do-ga-thiet-bi-dung-cu-phu-tro-san-xuat`, `thiet-ke-gia-cong-chi-tiet-nhua-cao-su-cong-nghiep`, `thiet-ke-gia-cong-che-tao-khuon-mau-chi-tiet-kim-loai`, `thi-cong-bao-tri-he-thong-co-dien-m-e` |

7 danh mục còn lại (sản phẩm mới, nổi bật, khuyến mãi, các nhóm "top 10") không nằm trong menu này của Sapo nhưng vẫn giữ URL.

Thanh điều hướng ngang giữ các mục của prototype, link trỏ tới URL thật đang có: `/gioi-thieu`, `/dich-vu-ky-thuat-co-dien`, `/doi-tac-nha-cung-cap-cua-oks`, `/thong-so-ky-thuat-catalogue-tu-nha-san-xuat`.

## 9. Lỗi

| Tình huống | Hành vi |
|---|---|
| Slug sai định dạng | 404, không gọi backend |
| Backend trả 404 | 404, cache tối đa 1 giờ hoặc tới khi tag `slug:` được làm mới |
| Backend lỗi hoặc quá 5 giây, trang có cache đã quá hạn 1 giờ | Vẫn phục vụ bản cũ |
| Backend lỗi ngay sau khi trang bị làm mới theo tag | Bản cũ đã bị bỏ nên trả 500, không cache. Warm-up chạy ngay sau làm mới nên khoảng này rất ngắn |
| Backend lỗi, trang chưa có cache | 500 với trang lỗi có số điện thoại, không cache |
| Sản phẩm liên quan lỗi | Bỏ khối này, trang vẫn hiện |
| Hai người cùng sửa | Người sau nhận 412 |
| Slug đã có người dùng | 409, không ghi gì |

## 10. Ngân sách JavaScript

Đo ngày 24/12/2026: trang Next.js 16.5.3 gần như trống (một tiêu đề và một link) đã tải **140 KB** gzip. Ngân sách 120 KB trong technical-design mục 11 vì vậy không đạt được với Next.js App Router.

Đề xuất: tổng tối đa **165 KB** gzip mỗi trang, tức khoảng 25 KB cho code của OKS. CI chặn khi vượt. LCP và INP giữ nguyên mục tiêu, vì đó mới là thứ khách cảm nhận.

## 11. Kiểm thử và tiêu chí hoàn thành

- **Backend:** theo khung sẵn có (unit cho domain, Testcontainers cho jOOQ, API, kiến trúc, hợp đồng OpenAPI). `delivery` test với HTTP server giả.
- **Storefront:** Vitest cho `lib/`, Playwright cho bản build production. Trong CI dùng API giả; khi nghiệm thu chạy với backend và worker thật.
- **Giao diện:** chụp prototype và bản mới cùng một sản phẩm ở 390, 768 và 1440 px. Khác biệt phải nằm trong danh sách mục 8.2, 8.3 và 8.5.

| # | Tiêu chí |
|---|---|
| 1 | Tắt JavaScript vẫn đọc được tên, mô tả, thông số, breadcrumb và link liên quan |
| 2 | Slug lạ trả 404; slug cũ trả 308 tới slug mới, đúng một bước |
| 3 | `PUT` xong, trang mới xuất hiện trong 5 giây (chạy qua worker thật) |
| 4 | Lượt xem thứ hai trả `x-nextjs-cache: HIT` và không gọi backend |
| 5 | Tắt backend, trang đã cache vẫn mở được |
| 6 | Hơn 300 request/phút từ storefront không bị 429; từ IP thường vẫn bị |
| 7 | HTML độc trong mô tả không chạy được trên trang |
| 8 | Nhập cùng một file hai lần không tạo bản ghi, `revision` hay job thừa |
| 9 | JS mỗi trang không quá 165 KB gzip |
| 10 | Lighthouse mobile: LCP ≤ 2,0 s, CLS ≤ 0,05 |

## 12. Quyết định của chủ dự án (24/12/2026)

1. **Ngân sách JS 165 KB** thay cho 120 KB (mục 10).
2. **Dùng Tailwind** cho storefront (mục 4.4). Giao diện vẫn phải giống prototype.
3. **Tên công ty ở chân trang:** "Công ty TNHH Phụ Tùng Công Nghiệp OKS Việt Nam".
4. **Menu danh mục giống Sapo** (mục 8.6).

Mình tự quyết, bạn xem lại nếu thấy không ổn: ISR thay `"use cache"` (4.1), module `routing` (4.3), key nội bộ cho rate limit (6), không cache read model ở Valkey (5.3), bỏ link "Quản trị" (8.2).
