# Kế hoạch: kiểm kê URL và baseline SEO của oks.com.vn (bước 0)

**Spec:** [2026-12-24-baseline-url-inventory-design.md](../specs/2026-12-24-baseline-url-inventory-design.md) (spec là nguồn quyết định, kế hoạch này là cách thực hiện).

**Cách làm:** Python 3.12 chỉ dùng thư viện chuẩn, chạy bằng `python3 -I` (script đọc dữ liệu tải từ ngoài). Mỗi bước viết test trước, chạy thấy fail, rồi mới viết code. Test chạy trên fixture cục bộ, không gọi site thật. Chỉ lần chạy ở Task 3 mới request site thật.

**Ràng buộc chung:**

- Comment trong code bằng tiếng Anh; tài liệu bằng tiếng Việt.
- `User-Agent` chung, không có tên dự án hay email. Nhịp tối đa khoảng 2 request/giây, một luồng.
- Không lưu HTML thô vào Git. Không commit file nằm ngoài `tools/baseline/` và `docs/baseline/` (trừ cập nhật trạng thái trong `Overview.md`).
- Không push. Không thêm dòng ghi nhận Claude vào commit.
- Nhánh: `feat/baseline-url-inventory` (tách từ `feat/backend-skeleton`, không đưa vào PR #1).

**Cấu trúc file:**

```text
tools/baseline/
├── crawl.py          # parsing + fetch engine + CLI (một file, chỉ stdlib)
├── report.py         # sinh báo cáo từ CSV
├── test_crawl.py     # test parsing và fetch engine (fixture cục bộ)
└── test_report.py    # test báo cáo
docs/baseline/
├── README.md         # báo cáo + cách chạy lại (Task 4)
├── url-inventory.csv
└── outside-sitemap.csv
```

Chạy test: `python3 -I -m unittest discover -s tools/baseline -p 'test_*.py'`. Với `-I` thư mục script không nằm trong `sys.path`, nên test nạp module bằng `importlib` theo đường dẫn.

---

## Task 1: Đọc sitemap và trích dữ liệu trang (hàm thuần)

**File:** `tools/baseline/crawl.py`, `tools/baseline/test_crawl.py`

- [ ] **Bước 1: Viết test trước.** Test cho các hàm sau, dùng chuỗi XML/HTML cố định trong test:
  - `parse_sitemap_index(xml) -> list[str]`: trả các `<loc>` của sitemap con, theo thứ tự.
  - `parse_urlset(xml, source) -> list[Entry]`: mỗi `Entry` có `url`, `slug` (đường dẫn bỏ `/` đầu, rỗng cho trang chủ), `sitemap` (tên nguồn), `lastmod` (rỗng nếu thiếu), `images` (số `<image:image>`). Sitemap rỗng trả danh sách rỗng; XML hỏng ném `ValueError`.
  - `extract_page(html, base_url) -> PageInfo`: `canonical`, `title`, `description`, `h1` (danh sách, đã gọn khoảng trắng), `og_title`, `og_image`, `jsonld_types` (tập loại từ mọi khối `application/ld+json`, bỏ qua khối JSON hỏng, hỗ trợ `@graph` và danh sách), `internal_links` (tập đường dẫn tuyệt đối cùng host, bỏ `#fragment`, bỏ `mailto:`/`tel:`/`javascript:`, bỏ URL có `?` chỉ khi là tham số theo dõi `utm_*`).
  - `robots_allows(robots_txt, path, agent) -> bool`: hiểu `User-agent: *`, `Disallow`, ký tự `*` trong mẫu (ví dụ `/collections/*sortBy*`), nhóm agent riêng không áp dụng cho agent của mình.
- [ ] **Bước 2: Chạy test, thấy fail.** Lệnh: `python3 -I -m unittest discover -s tools/baseline -p 'test_*.py'`. Expected: lỗi vì `crawl.py` chưa có hàm (không phải lỗi cú pháp trong test).
- [ ] **Bước 3: Viết code tối thiểu** để qua test. Dùng `xml.etree.ElementTree` (với `defusedxml` không có sẵn: sitemap đến từ site của chính chủ dự án, nhưng vẫn từ chối DOCTYPE/entity bằng cách kiểm chuỗi `<!DOCTYPE`/`<!ENTITY` trước khi parse) và `html.parser.HTMLParser`.
- [ ] **Bước 4: Chạy test.** Expected: toàn bộ qua.

## Task 2: Bộ thu thập lịch sự (fetch engine) và CLI

**File:** `tools/baseline/crawl.py`, `tools/baseline/test_crawl.py`

- [ ] **Bước 1: Viết test trước,** dùng `http.server` chạy trên `127.0.0.1` cổng ngẫu nhiên trong test, phục vụ: trang 200, trang 301 → 200, chuỗi 301 dài hơn 5 bước, 404, 429 hai lần rồi 200, trang chậm quá timeout, `robots.txt` chặn một đường dẫn. Kiểm:
  - Ghi đúng `status` đầu tiên, `final_url`, `hops`; chuỗi quá 5 bước ghi `note=too-many-redirects`.
  - `429`/`5xx` được thử lại tối đa 3 lần với thời gian chờ tăng dần (test truyền hàm `sleep` giả để không chờ thật).
  - URL bị robots chặn không bị request (server đếm số request) và ghi `note=blocked-by-robots`.
  - Giữ nhịp: hàm `sleep` giả nhận khoảng cách tối thiểu 0,5 giây giữa hai request.
  - Chạy lại với file CSV đã có sẵn một số dòng: chỉ request các URL còn thiếu (đếm request phía server).
  - Mọi request mang `User-Agent` đúng chuỗi chung và không có thông tin khác.
- [ ] **Bước 2: Chạy test, thấy fail.** Expected: fail vì chưa có engine.
- [ ] **Bước 3: Viết code.** `crawl(entries, out_csv, *, fetch, sleep, now)` với `fetch` tiêm được; CLI: `python3 -I tools/baseline/crawl.py --base https://www.oks.com.vn --out docs/baseline/url-inventory.csv --outside docs/baseline/outside-sitemap.csv`. Mỗi dòng ghi và `flush` ngay. Ghi cột theo spec mục 5. Sau khi xong URL trong sitemap, gom link nội bộ ngoài sitemap (tối đa 300), request mỗi URL một lần (không theo link tiếp), ghi `outside-sitemap.csv` (`url`, `status`, `final_url`, `found_on_count`).
- [ ] **Bước 4: Chạy test.** Expected: toàn bộ qua, không có request nào ra ngoài `127.0.0.1` (test chặn `socket.getaddrinfo` ra host khác).
- [ ] **Bước 5: Commit** `feat(baseline): sitemap reader, page extractor and polite crawler` (không có dòng ghi nhận Claude).

## Task 3: Chạy crawl thật

- [ ] **Bước 1: Thử nhỏ.** Chạy với `--limit 10` ra file tạm trong thư mục scratchpad; đọc kết quả, kiểm cột có dữ liệu hợp lý, nhịp đúng (ghi thời gian chạy). Expected: 10 dòng, `status` 200 cho URL sống, thời gian ≥ 5 giây.
- [ ] **Bước 2: Chạy đủ** ở nền, ghi log vào scratchpad, theo dõi bằng cách đọc tiến độ (số dòng CSV), không poll ngắn. Expected: số dòng bằng số URL trong sitemap tại thời điểm chạy (1.188 nếu không đổi).
- [ ] **Bước 3: Nếu bị `429` kéo dài,** dừng, ghi lại, hạ nhịp và báo chủ dự án; không vòng qua cơ chế chặn.
- [ ] **Bước 4: Chạy bước URL ngoài sitemap** (đã nằm trong cùng lệnh). Expected: `outside-sitemap.csv` tồn tại, tối đa 300 dòng.

## Task 4: Báo cáo, tài liệu, commit

**File:** `tools/baseline/report.py`, `tools/baseline/test_report.py`, `docs/baseline/README.md`, `Overview.md` (trạng thái)

- [ ] **Bước 1: Viết test trước** cho `report.py` trên CSV mẫu nhỏ: đếm theo sitemap, phân bố status, slug trùng giữa loại, slug lạ (hoa, `_`, dài hơn 100), `canonical` khác URL hoặc thiếu, `title`/`description` thiếu hoặc trùng, `h1` thiếu hoặc nhiều hơn một, sản phẩm không có ảnh, URL ngoài sitemap theo trạng thái. Mỗi mục ra số và (tối đa 20) ví dụ.
- [ ] **Bước 2: Chạy test, thấy fail; viết code; chạy test, thấy qua.**
- [ ] **Bước 3: Sinh `docs/baseline/README.md`** từ CSV thật: thời điểm bắt đầu/kết thúc crawl, số liệu theo spec mục 6, cách chạy lại, ghi chú rằng đây là baseline SEO chứ không thay export Sapo. Mọi con số phải đối chiếu được với CSV (kiểm bằng lệnh đếm độc lập trên CSV trước khi ghi).
- [ ] **Bước 4: Cập nhật `Overview.md`** mục 10, dòng "Trạng thái": bước 0 đã xong phần kiểm kê URL (kèm ngày), còn thiếu export GA/Search Console và export dữ liệu Sapo. Chỉ sửa đúng dòng đó.
- [ ] **Bước 5: Chạy toàn bộ test** (`python3 -I -m unittest discover -s tools/baseline -p 'test_*.py'`). Expected: qua. Kiểm `git status`: chỉ có file trong `tools/baseline/`, `docs/baseline/`, `Overview.md`, spec/plan.
- [ ] **Bước 6: Commit** `docs(baseline): URL inventory and SEO baseline of the Sapo site` (và commit riêng cho spec/plan nếu chưa commit).
