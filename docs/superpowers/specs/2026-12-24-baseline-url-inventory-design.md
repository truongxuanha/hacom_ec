# Kiểm kê URL và baseline SEO của oks.com.vn (bước 0): thiết kế

| Mục | Nội dung |
|---|---|
| Ngày | 24/12/2026 |
| Trạng thái | Chốt, bắt đầu làm |
| Thuộc | [Overview.md](../../../Overview.md) mục 10, giai đoạn 1, bước 0 (Baseline) |
| Liên quan | [technical-design.md](../../technical-design.md) (URL một cấp `/{slug}`, redirect 301, sitemap) |
| Kế hoạch | [2026-12-24-baseline-url-inventory.md](../plans/2026-12-24-baseline-url-inventory.md) |

## 1. Mục tiêu

Biết chính xác site Sapo hiện tại đang có những URL công khai nào và mỗi URL trả về gì, trước khi thiết kế schema catalog/content và import dữ liệu. Kết quả dùng cho ba việc:

1. **Giữ nguyên URL.** Mọi URL công khai dạng `/{slug}` phải còn sống sau khi chuyển site, hoặc có redirect 301 đúng. Cần danh sách đầy đủ để đối chiếu sau import.
2. **Kiểm tra slug khi import.** Tìm slug trùng giữa các loại (sản phẩm, danh mục, trang, bài viết) vì URL chung một không gian tên.
3. **Đầu vào thiết kế schema.** Biết trang nào có trường nào (title, mô tả, h1, canonical, ảnh) và chất lượng của chúng, để schema và quy tắc sinh `<head>` không mất thông tin SEO đang có.

## 2. Phạm vi

**Trong phạm vi:** các URL liệt kê trong `sitemap.xml` của site công khai, cộng với việc ghi nhận (không đi sâu) các URL nội bộ khác xuất hiện trong link.

**Ngoài phạm vi (làm riêng):**

- Export dữ liệu từ Sapo admin (sản phẩm, biến thể, danh mục, bài viết): cần quyền truy cập của chủ dự án.
- Export Google Analytics và Search Console: chủ dự án tự lấy trên Google.
- Tải ảnh về (thuộc bước import media).
- Đo hiệu năng (Lighthouse, k6): thuộc bước 3 và 5.

## 3. Nguồn đã quan sát (24/12/2026)

- `robots.txt` chuẩn của Sapo: chặn `/admin`, `/cart`, `/search`, `/checkout`, `/account`, `/collections/*sortBy*`, các URL có dấu `+`. Không có `Crawl-delay` cho mọi bot.
- `sitemap.xml` là sitemap index gồm 4 file con: `sitemap_products_1.xml` (638 URL, gồm cả trang chủ `/`, 637 ảnh), `sitemap_pages_1.xml` (9), `sitemap_collections_1.xml` (34), `sitemap_blogs_1.xml` (507). Tổng 1.188 URL.
- Mọi URL đều một cấp `/{slug}`. Ảnh sản phẩm nằm trên CDN của Sapo (`bizweb.dktcdn.net`).

## 4. Cách thu thập

- Đọc sitemap, lấy URL, `lastmod` và số ảnh trong sitemap. Nhớ file sitemap nguồn của từng URL.
- Mỗi URL một request `GET`. Không tự theo redirect: ghi trạng thái đầu tiên, rồi theo tối đa 5 bước nhảy để ghi `final_url`.
- Từ HTML trích: `canonical`, `title`, `meta description`, số và nội dung `h1`, các thẻ `og:*` quan trọng, loại JSON-LD, số link nội bộ, danh sách link nội bộ ngoài sitemap.
- Không lưu HTML thô vào Git. Chỉ lưu các trường đã trích.
- URL nội bộ ngoài sitemap: liệt kê, kiểm tra trạng thái mỗi URL một request, tối đa 300 URL.

**Lịch sự với site (site thật đang chạy):**

- Một luồng, cách nhau ít nhất 0,5 giây giữa hai request (tối đa khoảng 2 request/giây).
- Timeout 20 giây. Gặp `429` hoặc `5xx`: chờ tăng dần, thử tối đa 3 lần rồi ghi lỗi và đi tiếp.
- Tôn trọng `robots.txt`: URL bị `Disallow` không bị request, ghi `blocked-by-robots`.
- `User-Agent` chung (`Mozilla/5.0 (compatible; site-inventory/1.0)`), không kèm tên dự án hay thông tin cá nhân.
- Chạy lại và tiếp tục được: ghi từng dòng kết quả ngay, bỏ qua URL đã có khi chạy lại.

## 5. Đầu ra

- `tools/baseline/crawl.py` và test của nó (`tools/baseline/test_crawl.py`), chỉ dùng thư viện chuẩn của Python.
- `docs/baseline/url-inventory.csv`: một dòng mỗi URL. Cột: `url`, `slug`, `sitemap`, `lastmod`, `sitemap_images`, `status` (trả lời đầu tiên), `final_url`, `hops`, `final_status` (sau khi theo redirect), `canonical`, `title`, `description`, `h1_count`, `h1`, `og_title`, `og_image`, `og_type`, `jsonld_types`, `microdata_types` (Sapo dùng microdata `itemtype`), `internal_links` (số link nội bộ), `fetched_at`, `note`.
- `docs/baseline/outside-sitemap.csv`: URL nội bộ ngoài sitemap và trạng thái của chúng.
- `docs/baseline/README.md`: báo cáo số liệu và danh sách vấn đề (mục 6), cách chạy lại.

## 6. Báo cáo chất lượng

Báo cáo nêu số liệu thật, không suy đoán:

- Số URL theo từng sitemap và tổng; khớp với sitemap hay không.
- Phân bố `status` và URL không trả `200`.
- Slug trùng giữa các loại; slug có ký tự lạ (hoa, dấu, `_`, độ dài).
- `canonical` khác URL; thiếu `canonical`.
- Thiếu hoặc trùng `title`, `description`; `h1` thiếu hoặc nhiều hơn một.
- Sản phẩm không có ảnh trong sitemap.
- URL nội bộ ngoài sitemap và trạng thái của chúng (cần redirect hay bỏ).

## 7. Tiêu chí hoàn thành

1. Số dòng của `url-inventory.csv` bằng tổng số URL các sitemap tại thời điểm chạy; mỗi dòng có `status` hoặc `note` giải thích vì sao không có.
2. Test của bộ trích dữ liệu và bộ đọc sitemap qua; script chạy lại được mà không request trùng.
3. Báo cáo đủ các mục ở phần 6, mọi con số đối chiếu được với CSV.
4. Không có HTML thô, không có thông tin cá nhân hay secret trong Git.

## 8. Rủi ro

| Rủi ro | Xử lý |
|---|---|
| Site giới hạn tốc độ hoặc chặn | Giữ nhịp chậm, ghi lại và dừng nếu `429` kéo dài; không vòng qua cơ chế chặn |
| Dữ liệu đổi trong lúc crawl | Ghi `fetched_at`; báo cáo ghi thời điểm bắt đầu và kết thúc |
| Crawl chỉ thấy phần được hiển thị ra HTML | Đây là baseline SEO, không thay export từ Sapo; ghi rõ trong báo cáo |
