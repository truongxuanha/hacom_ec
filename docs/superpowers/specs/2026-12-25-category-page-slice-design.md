# Lát cắt trang danh mục: thiết kế

| Mục | Nội dung |
|---|---|
| Ngày | 25/12/2026 |
| Trạng thái | Đã làm và nghiệm thu ở máy dev ngày 25/12/2026, theo mặc định ở mục 10; chờ chủ dự án xem lại. Tiêu chí 4 chưa đạt trọn: 39 trên 40 lần trong 5 giây, trung vị 2,61 giây, chậm nhất 5,04 giây |
| Thuộc | [Overview.md](../../../Overview.md) mục 10, giai đoạn 1, bước 2 và 3 |
| Liên quan | [technical-design.md](../../technical-design.md) mục 6–8, 11; [lát cắt trang sản phẩm](2026-12-24-product-detail-slice-design.md); [baseline](../../baseline/README.md) |
| Kế hoạch | [2026-12-25-category-page-slice.md](../plans/2026-12-25-category-page-slice.md) |

## 1. Mục tiêu

Mọi link danh mục trong menu, breadcrumb và trên Google mở ra trang thật, có đủ sản phẩm, phân trang và sắp xếp. Xong nghĩa là:

1. `/{slug}` của danh mục và `/collections/all` hiện danh sách sản phẩm nằm sẵn trong HTML.
2. URL cũ dạng `?page=2` giữ nguyên và được cache như trang đầu.
3. Sửa, thêm, ẩn sản phẩm thì các trang danh mục chứa nó đổi trong vòng 5 giây.

## 2. Phạm vi

**Trong phạm vi:** read model danh sách; API danh mục và danh sách sản phẩm; trang danh mục, trang tất cả sản phẩm; sắp xếp theo tên; cột danh mục con; title và description SEO của danh mục; làm mới cache.

**Ngoài phạm vi**

| Việc | Lý do, làm ở đâu |
|---|---|
| Lọc theo thương hiệu | 62/63 trang khảo sát không có thương hiệu, nên bộ lọc sẽ trống. Làm cùng facet của Meilisearch, khi có dữ liệu |
| Tìm kiếm | Lát cắt `search` |
| Menu đọc từ API | Chưa có chỗ sửa danh mục, nên menu động chưa đem lại gì mà mọi trang phải phụ thuộc thêm một tag. Làm cùng admin danh mục |
| Admin danh mục | Bước 4 |
| Ba danh mục trống trên Sapo (`frontpage`, `san-pham-khuyen-mai`, `san-pham-noi-bat`) | Lát cắt import, khi có file export |

Không bịa dữ liệu, không sửa `OKS_NextJS_Components`, như các lát cắt trước.

## 3. Site hiện tại

Đọc 10 trang ngày 25/12/2026, cùng baseline:

| Quan sát | Hệ quả |
|---|---|
| 24 sản phẩm mỗi trang, phân trang bằng `?page=n`; `/collections/all` có 27 trang | Giữ 24 và giữ dạng URL |
| Danh mục cha hiện nhiều sản phẩm hơn từng danh mục con | Danh mục cha gồm sản phẩm của chính nó và mọi cấp con |
| Trang vượt quá số trang vẫn trả 200, danh sách trống | Bản mới trả 404 |
| Canonical của mọi trang phân trang trỏ về trang 1 | Bản mới: mỗi trang có canonical của chính nó, để Google thấy sản phẩm ở trang sau |
| Không trang danh mục nào có `h1`; đa số có title và description riêng | Thêm `h1`; giữ nguyên title và description |

## 4. Dữ liệu

- `catalog.categories` thêm `seo_title`, `seo_description` (null được). File nhập thêm hai trường tương ứng, không bắt buộc, nên `formatVersion` giữ nguyên. `tools/sapo/make_seed.py` lấy chúng từ `docs/baseline/url-inventory.csv`.
- `catalog.product_page_view` thêm `name`: cột sinh tự động từ `card`, collation `vi-x-icu`, có index `(name, product_id)`. Đã thử trên `postgres:18-alpine` đang dùng: có collation này, xếp đúng "Ampe, Áo, Ắc quy, Dao, Đèn, Ong, Ổ cắm".
- Bảng mới `catalog.category_products(category_id, product_id, name)`: một dòng cho mỗi cặp (danh mục, sản phẩm đang đăng) với danh mục là nơi sản phẩm được gắn **hoặc mọi cấp cha** của nó. Khóa chính `(category_id, product_id)`, index `(category_id, name, product_id)`; xóa theo `product_page_view`.

Bảng này được dựng lại cùng transaction với `product_page_view`. Migration tự điền dữ liệu cho sản phẩm đã có, nên trang có danh sách ngay. Instance bản cũ còn chạy trong lúc deploy không ghi bảng này, nên sau khi chúng dừng vẫn chạy `OKS_REBUILD_PAGES` như lát cắt ảnh. Đổi cha của một danh mục thì dựng lại mọi sản phẩm nằm trong nhánh đó, kể cả sản phẩm chỉ gắn phụ.

Phương án bỏ: gom cây danh mục lúc đọc. Ít bảng hơn, nhưng phải gộp trùng và sắp xếp cả nhánh ở mỗi lần đọc, nên chậm dần theo số sản phẩm.

**Thứ tự mặc định: mới nhất trước.** `product_id` là UUIDv7 nên tăng theo thời gian tạo, khóa chính đã đủ. Sapo dùng thứ tự riêng không đọc được từ trang công khai.

## 5. API

| Endpoint | Trả về |
|---|---|
| `GET /api/v1/categories` | Danh mục cấp một theo `position`: `id`, `name`, `slug`, `productCount` |
| `GET /api/v1/categories/{slug}` | `id`, `name`, `slug`, `seoTitle`, `seoDescription`, `breadcrumb` (các cấp cha), `children` (như dòng trên). Slug lạ: 404 |
| `GET /api/v1/categories/{slug}/products?page=&sort=` | `items` (thẻ sản phẩm), `page`, `pageSize`, `totalItems`, `totalPages` |
| `GET /api/v1/products?page=&sort=` | Cùng dạng, cho mọi sản phẩm đang đăng |

- `page` từ 1, mặc định 1. `sort` là `newest` (mặc định), `name-asc`, `name-desc`. Giá trị khác: 400.
- `page` lớn hơn `totalPages` trả 404. Riêng trang 1 của danh mục trống trả 200 với danh sách rỗng.
- Kích thước trang cố định 24, client không chọn được: mỗi kích thước là thêm một bộ trang phải cache.

## 6. Làm mới

| Tag | Gắn vào | Làm mới khi |
|---|---|---|
| `category:{id}` (đã có) | Trang danh mục, mọi trang phân trang và thứ tự; khối sản phẩm liên quan | Sản phẩm vào, ra, đổi thẻ hay thương hiệu, với **mọi** danh mục chứa nó, trước và sau khi sửa |
| `products` (mới) | `/collections/all` | Sản phẩm vào, ra, đổi thẻ, hoặc đổi danh mục: trang này hiện số sản phẩm của các danh mục cấp một |
| `categories` (mới) | Mọi trang danh mục và `/collections/all` | Một danh mục được thêm hoặc sửa |

- `category:` của cấp cha cũng làm mới khối liên quan của sản phẩm có danh mục chính là cấp cha đó. Thừa nhưng đúng.
- Số lượng chỉ hiện cho danh mục con trực tiếp. Sản phẩm của con cũng thuộc cha, nên tag của trang đang xem đã phủ các con số này.
- Danh mục được thêm hoặc sửa thì phát event `CategoriesChanged` trong cùng transaction, gồm `slugs` (slug hiện tại và slug cũ của danh mục mới hoặc đổi slug) và `allCategories` (slug hiện tại của mọi danh mục).
- Một job vẫn tối đa 100 tag. Sản phẩm nằm trong quá nhiều danh mục thì chia thành nhiều job, không báo lỗi.
- Sản phẩm đổi thì warm-up và purge Cloudflare gọi trang đầu của các danh mục bị ảnh hưởng, và `/collections/all` nếu có tag `products`. Danh mục đổi thì gọi trang đầu của **mọi** danh mục và `/collections/all`: tên, danh mục con và danh mục cùng cấp hiện ở nhiều trang, chỉ có vài chục trang như vậy, và việc này hiếm. Trang 2 trở đi mới ngay ở Next.js, nhưng ở Cloudflare có thể cũ tối đa 1 giờ. Purge mọi trang và mọi thứ tự sẽ tốn hàng chục URL cho mỗi lần sửa.

## 7. Storefront

### 7.1. URL và cache

Đọc `searchParams` làm Next.js render động, mất cache. Vì vậy `rewrites` trong `next.config.ts` chuyển `?page=` và `?sort=` hợp lệ thành tham số đường dẫn nội bộ, mỗi tổ hợp là một trang ISR riêng. URL khách thấy không đổi.

Đã thử ngày 25/12/2026 bằng một ứng dụng nhỏ, Next.js 16.5.3, bản production: lượt thứ hai của `?page=2` và `?sort=name-asc&page=2` trả `HIT`, kể cả khi kèm `utm_source`; trang vượt quá trả 404, slug cũ trả 308; bấm link, Back và Forward trong trình duyệt luôn hiện đúng trang.

| URL | Kết quả |
|---|---|
| `/{slug}` | Trang 1 |
| `/{slug}?page=2` | Trang 2 |
| `/{slug}?sort=name-asc&page=2` | Trang 2, theo tên |
| `?page=1`, `?page=abc`, tham số lạ như `utm_source` | Như khi không có tham số đó; canonical về URL sạch |
| `?page=` vượt số trang | 404 |
| `/{slug-sản-phẩm}?page=2` | Trang sản phẩm như thường |
| Slug danh mục cũ | 308 tới slug mới |

Số trang nhận tối đa 4 chữ số. Cache trong bộ nhớ đã có giới hạn, nên gọi bừa số trang không làm đầy máy.

### 7.2. Trang

Theo `CatalogPage` của prototype, khác ở các điểm sau:

| Prototype | Bản mới |
|---|---|
| Cả trang là client component | Server Component; chỉ ô sắp xếp, nút thêm, nút lưu và `ListStatus` (báo số trang và thứ tự mới cho trình đọc màn hình) chạy ở trình duyệt |
| Phân trang bằng nút | Link thật, có `aria-current` |
| Bộ lọc danh mục dạng radio | Link tới danh mục con, kèm số sản phẩm; danh mục không có con thì hiện các danh mục cùng cấp, không kèm số |
| Bộ lọc thương hiệu, nút "Xóa bộ lọc" | Bỏ (mục 2) |
| Chọn 9, 18, 36 sản phẩm mỗi trang | Bỏ, cố định 24 |
| "Liên quan nhất" | "Mới nhất" |
| Mở bộ lọc trên điện thoại bằng JavaScript | `<details>` |

Danh mục trống hiện câu báo chưa có sản phẩm, nút liên hệ và các danh mục khác. Ảnh của hàng thẻ đầu tải ngay, phần còn lại tải lazy.

### 7.3. SEO

- `title`: `seo_title`, không có thì tên danh mục. Từ trang 2 thêm " - Trang n".
- `description`: `seo_description`; không có thì bỏ thẻ. Từ trang 2 bỏ thẻ, để không trùng.
- `canonical`: URL của chính trang đó, không kèm `sort`.
- `h1` là tên danh mục. JSON-LD `BreadcrumbList`.
- `/collections/all` dùng title và `h1` "Tất cả sản phẩm".

## 8. Lỗi

Như lát cắt trang sản phẩm, mục 9. Danh sách sản phẩm lỗi thì cả trang lỗi: trang danh mục không có danh sách là vô dụng, và không được cache.

Slug là danh mục mà API trả 404 cho danh mục đó, hoặc trả 404 cho trang đầu của một danh sách, thì cũng là lỗi: `500`, không được giữ, và trang cũ còn trong cache thì vẫn được dùng. Một `404` sai sẽ nằm lại 1 giờ sau khi nguyên nhân đã hết. Trang vượt quá trang cuối vẫn là `404`.

## 9. Tiêu chí hoàn thành

| # | Tiêu chí |
|---|---|
| 1 | Mọi danh mục trong dữ liệu dev trả 200; tắt JavaScript vẫn đọc được danh sách và đi hết các trang |
| 2 | Đủ các dòng ở bảng mục 7.1 với bản build production |
| 3 | Lượt xem thứ hai của `?page=2` và của trang có `sort` trả `x-nextjs-cache: HIT`, không gọi backend |
| 4 | Sửa tên, ẩn, chuyển danh mục một sản phẩm: trang của danh mục cũ, mới, mọi cấp cha và `/collections/all`, kể cả số sản phẩm cạnh các danh mục, đúng trong 5 giây |
| 5 | Đi hết các trang gặp mỗi sản phẩm đúng một lần, ở cả ba thứ tự; tên có dấu xếp đúng tiếng Việt |
| 6 | 100.000 sản phẩm giả: danh sách ở trang đầu và trang cuối trả lời ≤ 50 ms (p95) |
| 7 | Giao diện khớp prototype ở 390, 768, 1440 px, trừ các khác biệt ở mục 7.2 |
| 8 | JS mỗi trang ≤ 165 KB gzip; Lighthouse mobile LCP ≤ 2,0 s, CLS ≤ 0,05 |
| 9 | Nhập lại cùng một file không tạo `revision`, event hay job thừa |

## 10. Cần chủ dự án

Đã làm theo mặc định, đổi được sau:

1. **Bỏ lọc thương hiệu** ở lát cắt này, vì gần như chưa có dữ liệu.
2. **Thứ tự mặc định là mới nhất trước.** Nếu muốn đúng thứ tự trên Sapo thì cần file export có thứ tự đó.
3. **24 sản phẩm mỗi trang**, không cho khách chọn.
4. **Trang vượt quá số trang trả 404**, thay cho trang trống trả 200 của Sapo.
5. **Ba màu chữ xám giữ như prototype**, dù độ tương phản trên nền trắng dưới mức 4,5:1 của WCAG AA: số cạnh danh mục 3,0; dòng "Trang n / m" 3,65; dòng "Hiển thị" 4,36. Muốn đạt thì chỉ đổi ba giá trị màu.
6. **Sản phẩm có `?page=` hay `?sort=` được render mỗi lượt và không giữ lại**, để không ai làm đầy cache bằng các bản giống nhau. Các lượt này không gọi backend.
7. **Sửa sản phẩm có thể lâu hơn 5 giây một chút mới hiện ra.** Tiêu chí 4 chưa đạt trọn: 39 trên 40 lần trong 5 giây, trung vị 2,61 giây, chậm nhất 5,04 giây. `worker` hỏi hàng đợi 5 giây một lần, là mức thấp nhất JobRunr cho phép. Muốn chắc chắn dưới 5 giây thì phải thêm cách báo cho `worker` ngay khi có job.
