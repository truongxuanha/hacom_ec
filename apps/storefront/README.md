# Storefront

Website công khai của OKS: Next.js 16 (App Router, ISR), React 19, Tailwind 4. Thiết kế: [spec lát cắt trang sản phẩm](../../docs/superpowers/specs/2026-12-24-product-detail-slice-design.md), [spec lát cắt ảnh](../../docs/superpowers/specs/2026-12-24-media-slice-design.md), [spec lát cắt trang danh mục](../../docs/superpowers/specs/2026-12-25-category-page-slice-design.md).

## Chạy

Cần Node 26 và pnpm (xem `.nvmrc`, `package.json` ở gốc repo). Máy có Node khác thì thay `pnpm` bằng `../../scripts/pnpm-docker.sh`. Chọn một cách và dùng cho mọi lệnh: container dùng Alpine (musl) nên `node_modules` cài ở đó không chạy được ngoài container.

```bash
pnpm install
cp .env.example .env.local   # rồi điền hai key
pnpm dev                     # http://127.0.0.1:3000
pnpm typecheck && pnpm lint && pnpm test && pnpm build
pnpm test:production         # build, chạy bản production với API giả (khoảng 70 giây)
```

- **Phải có backend đang chạy:** không có thì mọi địa chỉ sản phẩm trả `500`. Cách chạy ở [mục dưới](#chạy-với-backend-thật). `typecheck`, `lint`, `test`, `build` và `test:production` không cần backend.
- **Cổng 3000 trùng với Grafana** của `docker-compose.yml`. `docker compose up` không nêu tên dịch vụ, hay `./mvnw spring-boot:run` (tự bật compose), đều mở Grafana ở đó. Chỉ bật các dịch vụ nêu tên ở mục dưới, hoặc cho storefront cổng khác: `pnpm dev -p 3100` (`pnpm start -p 3100`), rồi sửa cổng trong `SITE_URL` của `.env.local` và trong `OKS_STOREFRONT_ORIGINS` của backend.

`next dev` có thể mất giới hạn 5 giây của request tới backend sau khi nạp lại code (hot reload). Khởi động lại `pnpm dev` là có lại; bản production không bị.

### Chạy với backend thật

Backend và storefront phải có cùng hai key, và backend phải biết địa chỉ storefront. Thiếu địa chỉ thì sửa sản phẩm xong, trang vẫn cũ tới 1 giờ.

```bash
# Ở gốc repo. Nêu tên dịch vụ, để không bật Grafana (cổng 3000).
# Không có object-storage và imgproxy thì trang dùng ảnh ở địa chỉ nguồn.
# Grafana đang chạy từ trước thì tắt: docker compose stop otel-lgtm
docker compose up -d --wait postgres valkey object-storage imgproxy

# Trong apps/backend; hai key giống trong .env.local của storefront. $MVN: xem README backend
$MVN spring-boot:run '-Dspring-boot.run.arguments=--spring.docker.compose.enabled=false --oks.migration.catalog-file=../../tools/seed/catalog-dev.json --OKS_STOREFRONT_ORIGINS=http://127.0.0.1:3000 --OKS_INTERNAL_KEY=<key-1> --OKS_REVALIDATE_KEY=<key-2>'

# Trong apps/storefront, ở cửa sổ khác. Muốn thử cache và làm mới trang thì chạy bản production
pnpm build && pnpm start
```

Dùng cổng khác 3000 thì `OKS_STOREFRONT_ORIGINS` phải có đúng cổng đó.

Mở `http://127.0.0.1:3000/du-lieu-mau-day-du`. Chưa có trang chủ, nên `/` trả 404. Từ lần chạy backend thứ hai, bỏ `--oks.migration.catalog-file`: nhập lại sẽ ghi đè phần đã sửa.

### Test trên trình duyệt

Playwright mở bản production với API giả trong `e2e/stub-api.ts`; không cần backend hay mạng. Chromium của Playwright cần glibc nên không chạy được trong container Alpine.

```bash
# Máy dùng scripts/pnpm-docker.sh: trình duyệt chạy trong image chính thức của Playwright
../../scripts/playwright-docker.sh
../../scripts/playwright-docker.sh --grep "menu"

# Máy có Node 26 và glibc
pnpm exec playwright install chromium   # một lần
pnpm test:e2e
```

Test hỏng để lại trace trong `.playwright/`.

`e2e/pages/` chứa trang chỉ có trong bản build của test trình duyệt: `e2e/build.ts` chép nó vào `app/` của bản sao. `/ui-page` ở đó dùng thử các component chung. Bản build thật không có trang này.

Trình duyệt chưa có Popover API (Chrome dưới 114, Firefox dưới 125, Safari dưới 17) mở và đóng menu danh mục bằng hai link và `:target`. Test giả lập các trình duyệt này bằng cách xóa phần chúng không hiểu khỏi trang.

`build` không cần backend hay key. `test:production`, `test:e2e`, `check:bundle` và `check:lighthouse` build một bản sao trong `.production-test/`, nên không đụng tới `.next`; đừng chạy hai lệnh trong số này cùng lúc.

### Dung lượng JavaScript và Lighthouse

Hai lệnh dưới build bản production, mở trang sản phẩm bằng Chromium và báo lỗi khi vượt giới hạn. `check:bundle` đo thêm một trang danh mục. CI (`.github/workflows/storefront.yml`) chạy đúng hai lệnh này.

```bash
# Máy dùng scripts/pnpm-docker.sh
../../scripts/playwright-docker.sh check:bundle
../../scripts/playwright-docker.sh check:lighthouse

# Máy có Node 26 và glibc, đã cài Chromium của Playwright
pnpm check:bundle
pnpm check:lighthouse
```

| Lệnh | Đo gì | Giới hạn |
|---|---|---|
| `check:bundle` | Với mỗi trang: mọi file JavaScript trình duyệt tải khi mở trang và cuộn tới cuối, dung lượng sau gzip (1 KB = 1000 byte). Có liệt kê từng file. Script không tải được thì báo lỗi | 165 KB |
| `check:lighthouse` | Lighthouse giả lập điện thoại, 5 lượt, lấy trung vị. Báo cáo từng lượt ở `.lighthouse/` | LCP 2,0 s, CLS 0,05 |

- Thử với giới hạn khác: `check:bundle 100`, `check:lighthouse --lcp 1.5 --cls 0.01`.
- Trang đo có đủ mọi phần, đã nằm trong cache, dùng API giả. Ảnh là file AVIF thật trong `scripts/pictures/`, có các cỡ như ảnh đã xử lý. Điện thoại lấy bản 20 KB cho ảnh chính, nặng hơn ảnh chính của mọi sản phẩm trong dữ liệu mẫu (trung vị 6 KB, nặng nhất 19 KB). Ảnh nào không tải được thì lệnh báo lỗi, vì số đo khi đó không đúng. Dung lượng ảnh quyết định phần lớn LCP.
- **Check nên bắt buộc trên GitHub:** `storefront-check` và `storefront-browser` (có `check:bundle`). Workflow chỉ chạy khi PR sửa các đường dẫn khai trong file đó; PR khác sẽ chờ mãi một check bắt buộc không chạy, nên phải xử lý bộ lọc `paths` trước khi bật.
- **Chưa đặt `storefront-lighthouse` làm check bắt buộc** cho tới khi có 10 đến 20 lượt chạy trên GitHub để biết số dao động bao nhiêu. Job này vẫn báo đỏ khi vượt giới hạn. Số đo trong CI không phải số của mọi trang. Ở máy dev 12 nhân ngày 25/12/2026, LCP trung vị 5 lượt của bốn trang thật là 1,50, 1,58, 1,73 và 1,73 s (ảnh từ kho riêng, cùng máy); trung vị của trang trong CI là 1,58 s. Trang danh mục và trang 2 của nó là 0,91 s, `/collections/all` 1,43 s; CI chưa đo các trang này. Cùng ngày, khi đã có trang danh mục, ba trang sản phẩm là 1,52, 1,81 và 1,81 s.
- Không chấm điểm SEO của Lighthouse, vì bản build này có `noindex`.

## Biến môi trường

Server kiểm các biến khi khởi động; thiếu hoặc sai thì dừng ngay và nêu tên biến, không in giá trị.

| Biến | Quy tắc |
|---|---|
| `OKS_API_BASE_URL` | Địa chỉ backend nhìn từ server này: `http(s)://host[:port]`, không có `/` ở cuối |
| `OKS_INTERNAL_KEY` | Giống `OKS_INTERNAL_KEY` của `api`. Từ 32 ký tự ASCII nhìn thấy được |
| `OKS_REVALIDATE_KEY` | Giống `OKS_REVALIDATE_KEY` của `worker`. Cùng quy tắc, nhưng là giá trị khác |
| `SITE_URL` | Địa chỉ khách nhìn thấy, không có `/` ở cuối; `https` ở production |
| `SITE_ENV` | `development`, `staging` hoặc `production` |

**`SITE_ENV` phải có cả lúc `next build`.** Next.js ghi header `X-Robots-Tag: noindex` vào bản build. Build không có `SITE_ENV=production` thì có `noindex`, và server từ chối chạy bản đó ở production (cũng như ngược lại). Vì vậy staging và production cần hai bản build.

## Cấu trúc

| File | Việc |
|---|---|
| `app/[slug]/slug-page.tsx` | Trang của một slug: sản phẩm hoặc danh mục. Slug cũ thì chuyển hướng 308, slug không có thì 404 |
| `app/[slug]/page.tsx`, `app/[slug]/view/` | Hai route dùng file trên: không có tham số, và có `?sort=`, `?page=`. Xem [Địa chỉ của danh sách](#địa-chỉ-của-danh-sách) |
| `app/collections/all/view/` | Trang tất cả sản phẩm |
| `components/category/` | Các phần của trang danh sách, ghép trong `CategoryView.tsx`. Ở trình duyệt chỉ có `SortSelect` và `ListStatus` (đọc số trang và thứ tự mới cho trình đọc màn hình; nằm trong `layout.tsx` của mỗi danh sách, vì Next.js thường không đọc gì khi chỉ đổi trang hoặc thứ tự) |
| `components/ui/` | Component dùng chung, xem bên dưới |
| `components/product/` | Các phần của trang sản phẩm, ghép trong `ProductView.tsx` |
| `components/layout/` | Đầu trang, menu danh mục, chân trang: nằm trong layout nên có ở mọi trang. `Breadcrumb` và `ContactBanner` (khung liên hệ cuối trang) thì trang nào cần tự đặt |
| `components/overlay/` | Hộp danh sách báo giá và hộp liên hệ, nằm trong layout. Mở từ bất cứ đâu bằng `openOverlay` của `lib/overlay.ts`; sang trang khác thì tự đóng |
| `components/layout/HistoryGuard.tsx` | Tải lại trang khi khách bấm Back về một link `#...` mà Next.js bỏ qua, để nội dung khớp với địa chỉ |
| `components/Icon.tsx`, `lib/icons.ts` | Icon SVG của prototype |
| `lib/navigation.ts` | Cây danh mục và các link cố định. Đổi tên hay thứ tự danh mục thì sửa ở đây |
| `lib/listing.ts` | Thứ tự và số trang của danh sách: `listingHref` viết địa chỉ, `shownPages` chọn số trang hiện ra, `listingRewrites` cho `next.config.ts` |
| `lib/contact.ts` | Điện thoại, email, tên công ty |
| `lib/picture.ts` | `sizes` của từng chỗ có ảnh, và ảnh rút gọn cho `localStorage`. Đổi khung ảnh chính, thẻ, lưới của danh sách hay hộp ảnh lớn thì sửa số ở đây |
| `lib/description.ts`, `lib/price.ts` | Ảnh trong mô tả tải khi cần, đúng cỡ, mỗi bảng nằm trong khung cuộn riêng; cách viết giá |
| `lib/api.ts` | Nơi duy nhất gọi backend. Mỗi câu trả lời được giữ tối đa 1 giờ, gắn tag. Trong một lượt xem, request đã lỗi thì không gọi lại |
| `lib/backend-fetch.ts` | Giới hạn 5 giây cho mỗi request tới backend, kể cả phần thân. `instrumentation.ts` đặt nó bên dưới `fetch` của Next.js |
| `lib/page-cache.ts` | Nơi Next.js giữ trang và câu trả lời của backend (`cacheHandler`) |
| `lib/seo.ts` | Thẻ trong `<head>` và JSON-LD của trang sản phẩm và danh sách, xem mục SEO |
| `scripts/` | Đo dung lượng JavaScript và chạy Lighthouse, xem phần Chạy |
| `lib/tags.ts`, `lib/slug.ts` | Dạng của tag và slug, giống luật ở backend |
| `lib/env.ts` | Biến môi trường, chỉ dùng ở server |
| `app/internal/revalidate` | Backend gọi sau khi dữ liệu đổi, để bỏ cache theo tag |
| `lib/basket.ts`, `lib/saved.ts` | Danh sách báo giá và sản phẩm đã lưu, giữ trong `localStorage`, đồng bộ giữa các tab |
| `lib/toast.ts` | `notify("…")` hiện một thông báo ngắn cho khách |
| `lib/shared-value.ts` | Giá trị dùng chung giữa các component, mất khi tải lại trang. `toast` và `overlay` dùng nó |

Đổi trường của một dòng trong `localStorage` thì tăng `version` trong file tương ứng và viết `upgrade` để đọc dữ liệu cũ; không có `upgrade` thì dữ liệu cũ của khách bị bỏ. Phiên bản 1 giữ ảnh là một địa chỉ, phiên bản 2 giữ các cỡ tới 320 px.

Tab còn mở với code cũ thấy phiên bản mới là danh sách trống, và ghi đè khi khách thêm sản phẩm ở đó. Tab có code mới đang mở thì gộp hai danh sách rồi lưu lại: cắt ở 200 sản phẩm, và sản phẩm có ở cả hai thì giữ số lượng của tab có code mới. Không có tab nào như vậy thì phần bị ghi đè mất.

Mỗi danh sách giữ tối đa 200 sản phẩm (`MAX_ITEMS`), mỗi sản phẩm tối đa 9.999 (`MAX_QUANTITY`). `addToBasket` và `toggleSaved` trả về kết quả, và nơi gọi phải báo cho khách:

- `stored`: đã lưu.
- `temporary`: trình duyệt không cho lưu, danh sách mất khi tải lại trang.
- `full`: đã đủ 200 sản phẩm, không có gì thay đổi.

Danh sách chưa lưu được mà bị tab khác ghi đè thì khách cũng được báo.

`describeOutcome` trong `lib/list-texts.ts` viết sẵn câu báo. Số trên đầu trang là tổng số lượng, không phải số dòng; quá 999 thì hiện `999+`.

## Địa chỉ của danh sách

Trang đọc `searchParams` thì Next.js không cache. Vì vậy `rewrites` trong `next.config.ts` đổi `?sort=` và `?page=` thành đường dẫn nội bộ, và mỗi tổ hợp là một trang được cache:

| Khách thấy | Route nội bộ |
|---|---|
| `/{slug}` | `/{slug}` |
| `/{slug}?page=2` | `/{slug}/view/newest/2` |
| `/{slug}?sort=name-asc&page=2` | `/{slug}/view/name-asc/2` |
| `/collections/all` | `/collections/all/view/newest/1` |

- Luôn viết link bằng `listingHref` của `lib/listing.ts`: bỏ giá trị mặc định, `sort` trước `page`.
- Link phân trang có thêm `#danh-sach` để khách tới đầu danh sách, có hay không có JavaScript. Phần này không tới server, nên cache và canonical không đổi.
- Đổi thứ tự thì về trang 1 và giữ nguyên chỗ đang xem. Không có JavaScript thì ô sắp xếp là form có nút bấm.
- Số trang từ 1 đến 9999, không có số 0 ở đầu. Giá trị khác, `sort` lạ và tham số lạ bị bỏ qua: khách nhận đúng trang đã cache của địa chỉ không có chúng.
- Gọi thẳng đường dẫn nội bộ thì nhận 404, để mỗi trang chỉ có một địa chỉ.
- `/collections/all` không có `page.tsx` riêng: route không tham số được render lúc build, khi chưa có backend.
- Sản phẩm có `?page=` hay `?sort=` hiện như bình thường. `lib/page-cache.ts` không giữ các bản này, nên mỗi lượt xem render lại (không gọi backend); nếu giữ thì ai cũng có thể làm đầy cache bằng hàng nghìn bản giống nhau.
- Những thứ khác được giữ một bản cho mỗi số trang và thứ tự có người gọi: trang danh sách, chuyển hướng của slug cũ, 404 của slug lạ và của số trang vượt quá. Không giữ thì mỗi lượt gọi lại tới backend. Cache đầy thì trang lâu không dùng bị bỏ trước.
- Component cần biết địa chỉ đang xem ở server thì nhận qua props: ở đó `usePathname` có thể là đường dẫn nội bộ.

## Cache

Cache nằm trong bộ nhớ (tối đa 256 MB mỗi instance, khoảng 660 trang sản phẩm hoặc 340 trang danh sách: không đủ cho cả website), không ghi ra đĩa. Khởi động lại là cache trống. Cả tiến trình dùng nhiều hơn số đó: lên tới 1,1 GB khi đo tải, xem [runbook, mục 12](../../docs/runbook.md#12-storefront).

- **Quá 1 giờ:** khách nhận trang cũ ngay, Next.js làm mới ở phía sau. Backend lỗi hoặc treo quá 5 giây thì giữ trang cũ.
- **Không lấy được sản phẩm liên quan:** trang vẫn hiện, thiếu khối đó, và chỉ được giữ 1 phút thay vì 1 giờ.
- **Không lấy được các link danh mục** (cùng cấp, hay cấp một ở `/collections/all`): cũng như vậy, trang hiện thiếu các link đó và chỉ được giữ 1 phút. Lỗi được ghi vào log.
- **Không lấy được danh sách sản phẩm:** cả trang danh mục lỗi 500 và không được giữ.
- **API trả 404 cho thứ phải có** (danh mục mà route đã nêu, trang đầu của một danh sách): cũng là lỗi 500, không phải "không tìm thấy", vì `404` sẽ được giữ 1 giờ. Trang cũ còn trong cache thì vẫn được dùng. Số trang vượt quá vẫn là `404`.
- **Tag của danh sách:** trang danh mục có `category:{id}` và `categories`; `/collections/all` có `products` và `categories`. Số sản phẩm chỉ hiện ở nơi tag của trang giữ cho nó đúng: danh mục con, và danh mục cấp một ở `/collections/all`.
- **Khi tag hết hạn** (`POST /internal/revalidate`): trang và câu trả lời có tag đó bị bỏ, kể cả khi chúng được đọc trước thay đổi mà lưu sau. Request đang chờ backend có tag đó được gửi lại, vẫn trong 5 giây ban đầu. Nếu trang liên quan đang được làm mới, câu trả lời `204` chờ việc đó xong, tối đa 8 giây; quá thì trả `503` để worker gửi lại.
- Dùng `expireTags` của `lib/page-cache.ts`, không dùng `revalidateTag` của Next.js: hàm đó không chờ như trên.
- Next.js tự nạp `lib/page-cache.ts`, không qua bản build. File này phải có mặt khi chạy `next start`, và chỉ được import kiểu.

## SEO

`lib/seo.ts` viết `<head>` và JSON-LD từ chính câu trả lời của backend mà trang dùng, không gọi thêm request.

- **Title:** `seoTitle`, không có thì tên sản phẩm. Không thêm hậu tố.
- **Description:** `seoDescription`, rồi `summary`, rồi 160 ký tự đầu của mô tả, cắt ở ranh giới từ. Không có gì thì bỏ thẻ.
- **Ảnh:** `og:image` và JSON-LD dùng bản JPEG (`fallbackUrl`), chưa có thì địa chỉ gốc.
- **Canonical và `og:url`:** `SITE_URL` cộng slug hiện tại, bỏ query. `SITE_URL` đọc lúc server chạy, không nằm trong bản build.
- **`og:type`** là `website`: Next.js không nhận `product`. Sản phẩm không có ảnh thì không có `og:image`.
- **JSON-LD:** `Product` và `BreadcrumbList`. Chỉ có `offers` khi trang hiện giá; `sku`, `brand`, `image`, `description` khi có dữ liệu. Giá và mã lấy từ biến thể đầu tiên, giống trang.
- **Danh sách:** title là `seoTitle`, không có thì tên danh mục; từ trang 2 thêm " - Trang n" và bỏ description. Canonical là địa chỉ của chính trang đó, không kèm `sort`. JSON-LD chỉ có `BreadcrumbList`.
- Đường dẫn trên trang và trong JSON-LD cùng lấy từ `breadcrumbOf` của `lib/navigation.ts`.
- Trang 404 có `noindex` và không có canonical.

## Component dùng chung

Có sẵn gì trong `components/ui/`, dùng khi nào:

| Component | Dùng khi | Chọn |
|---|---|---|
| `Button` | Mọi nút có chữ | `variant`: `primary`, `outline`, `brand` (ô tìm kiếm), `card` (thẻ sản phẩm), `dark` (trên nền tối). `size`: `medium` (mặc định), `heading` (cạnh tiêu đề), `banner` (khung liên hệ), `column` (cột hẹp, chữ được xuống dòng), `card`, `search` |
| `Button variant="bare"` | Bấm được nhưng không có dáng nút: mục menu, khung ảnh, chữ ở chân trang | `className` là toàn bộ giao diện |
| `ButtonLink` | Link có dáng nút. Đường dẫn trong site hoặc `tel:`, `mailto:` | Như `Button` |
| `IconButton` | Nút chỉ có icon. Bắt buộc có `label` cho trình đọc màn hình | `variant`: `outline`, `floating` (nổi trên ảnh), `soft` (nút đóng) |
| `Field` | Nhãn, gợi ý, báo lỗi, dấu bắt buộc quanh một ô nhập | `{(control) => <Input {...control} name="email" />}` |
| `Input`, `Textarea`, `Select` | Ô nhập, trong hoặc ngoài `Field` | `Input variant="bare"` khi khung bên ngoài đã hiện viền và focus; `Select variant="compact"` trên thanh công cụ |
| `QuantityInput` | Số lượng từ 1 đến `MAX_QUANTITY` | `size`: `page` (trang sản phẩm), `row` (dòng trong giỏ) |
| `Dialog` | Hộp thoại. Nội dung vẫn được render khi hộp đóng, để giữ chữ đã gõ; thứ nặng như ảnh lớn thì chỉ render khi mở: `{open && <img … />}` | `size`: `form`, `picture` |
| `Toast` | Đã có sẵn trong layout và trong mỗi `Dialog` đang mở; chỉ cần gọi `notify` | |
| `Picture` | Mọi ảnh lấy từ API. Trình duyệt chọn cỡ AVIF theo `sizes`; ảnh chưa xử lý thì dùng địa chỉ gốc | `sizes`: bề rộng ảnh được vẽ, lấy từ `lib/picture.ts` |
| `Panel` | Khung trắng có viền | `as`, `radius` |
| `Badge` | Nhãn nhỏ | `variant`: `brand`, `count`, `picture` |

- `className` truyền vào chỉ để đặt vị trí (cột, lề, `absolute`), trừ `variant="bare"`. Cần dáng khác thì thêm `variant` hoặc `size` trong component, không ghi đè bằng `!`.
- ESLint báo lỗi khi dùng thẳng `<button>`, `<input>`, `<select>`, `<textarea>`, `<dialog>` ngoài `components/ui/`.
- `IconButton` có `aria-pressed` thì hiện dáng "đang bật" (tim đã lưu), ở `outline` và `floating`.
- Khách gõ quá `MAX_QUANTITY` thì `QuantityInput` tự báo và gửi ngay 9.999 cho `onChange`. Ô bị gỡ khi đang gõ dở (đóng hộp thoại, sang trang) được chốt như khi rời ô. `onChange` phải đổi `value` ngay; đổi trễ (`startTransition`, chờ server) thì mất chữ đang gõ.
- Không đặt `transform` lên `Dialog`, kể cả trong animation: thông báo bên trong sẽ lệch chỗ.
- `QuantityInput`, `Dialog` và `Toast` là client component. Các component còn lại dùng được ở cả server và client.

## Token Tailwind

Khai trong `@theme` của `app/globals.css`, giá trị lấy từ computed style của prototype. Thang màu, cỡ chữ, bo góc, bóng và điểm gãy mặc định của Tailwind đã tắt: `text-sm`, `rounded-md` hay `text-blue-600` gần giống nhưng không đúng thiết kế, nay không có tác dụng. Khoảng cách, độ đậm và `leading-*` vẫn là của Tailwind.

| Nhóm | Token | Dùng cho |
|---|---|---|
| Nền | `page`, `white`, `soft` | Nền trang; khung nội dung; ô nền nhạt như cột nhãn của bảng thông số |
| Chữ | `ink`, `heading`, `muted` | Chữ thường; tiêu đề ở trang sản phẩm; chữ phụ (prototype dùng cho mọi `<p>`) |
| Viền | `line`, `line-strong` | Viền mặc định của `border`; viền nút phụ |
| Thương hiệu | `brand`, `brand-dark`, `accent` | Menu, link, trạng thái đang chọn; khi rê chuột; số đếm màu cam |
| Nút chính | `action`, `action-dark` | Nền; khi rê chuột. Khác `brand` một chút, đúng như prototype |
| Nút phụ | `outline`, `outline-soft`, `outline-line` | Chữ; nền và viền khi rê chuột |
| Thanh trên, chân trang | `topbar`, `topbar-ink`, `footer`, `footer-ink`, `footer-*` | Nền và chữ; tiêu đề, chữ phụ, đường kẻ ở chân trang |
| Đầu trang | `company`, `slogan`, `search-*`, `menu-*` | Tên cạnh logo; ô tìm kiếm; menu danh mục |
| Form, hộp thoại | `field-line`, `placeholder`, `hint`, `danger`, `control-hover`, `quantity*`, `backdrop`, `close*`, `notice*`, `toast`, `saved*` | Ô nhập và chữ quanh nó; ô số lượng; nền mờ và nút đóng; khung liên hệ; thông báo; nút lưu đang bật |
| Thẻ sản phẩm | `card-*`, `floating-*` | Từng phần của thẻ; nút lưu nổi trên ảnh |
| Trang danh sách | `compact*`, `range*`, `filter-count`, `page-link*`, `page-gap`, `page-note`, `banner*` | Ô chọn gọn; dòng "Hiển thị"; số ở cột danh mục; phân trang; khung liên hệ |
| Trang sản phẩm | `meta*`, `badge*`, `sku*`, `summary`, `price*`, `picture*`, `help*`, `jump-link`, `document*`, `table-*` | Tên theo phần của trang. `table-*` dùng cho cả bảng thông số và bảng trong mô tả |
| Focus | `focus` | Viền focus, đã đặt sẵn cho link, nút và ô nhập |
| Cỡ chữ | `text-11` … `text-25` | Tên là số px ở cỡ chữ gốc 16px. Không kèm `line-height`: mặc định kế thừa 1.6 |
| Khoảng chữ | `tracking-control` | Chữ trong nút |
| Bo góc | `rounded-chip` 5, `-control` 7, `-field` 9, `-panel` 11, `-card` 12 px | Nhãn nhỏ; nút; ô tìm kiếm; khung nội dung; thẻ sản phẩm |
| Bóng | `shadow-button`, `-button-hover`, `-card`, `-menu`, `-dialog`, `-toast` | Nút chính; thẻ sản phẩm; menu xổ xuống; hộp thoại; thông báo |
| | `shadow-top-edge`, `-header`, `-search-focus`, `-support`, `-support-hover`, `-floating`, `-picture-badge` | Một nơi mỗi token, theo tên |
| Điểm gãy | `sm` 641, `md` 901, `lg` 1001, `xl` 1151, `2xl` 1251 px | `max-sm:` đúng bằng `max-width: 640px` của prototype, tương tự với các mốc khác |
| Bề rộng | `w-page` | Khung nội dung 1360 px, lề tự đổi theo màn hình. Đi cùng `mx-auto` |

**Thêm token:** màu luôn là token, kể cả khi chỉ dùng một nơi; không viết mã hex trong component. Khai trong `@theme` theo nhóm ở trên, đặt tên theo việc nó làm (`price-note`), không theo sắc màu (`gray-3`). `--color-price-note` cho ra `text-price-note`, `bg-price-note`, `border-price-note`; `--shadow-dialog` cho ra `shadow-dialog`. Màu gần giống một token có sẵn vẫn là token riêng, vì giá trị theo prototype.

Kích thước chỉ xuất hiện một lần thì viết thẳng, ví dụ `text-[34px]`. Dùng lại từ ba nơi thì thêm token.

Font Inter theo giấy phép OFL (`public/assets/inter-OFL.txt`). File `woff2` được nén từ bản `woff` của prototype bằng `woff2_compress` của Google, giữ đủ ký tự. Đừng nén bằng fontTools: bản đó làm WebKit mất chữ `ģ`.
