# Baseline SEO của site Sapo (oks.com.vn)

Ảnh chụp toàn bộ URL công khai của site hiện tại, crawl lúc 17:19–17:33 UTC ngày 23/12/2026 (rạng sáng 24/12 giờ Việt Nam). Dùng để giữ nguyên URL, lập redirect 301 và so sánh trước/sau khi chuyển site.

Đây là những gì **khách và Google nhìn thấy**. Nó không thay cho export dữ liệu Sapo (giá, tồn kho, thông số, sản phẩm ẩn không có ở đây) và không có số liệu truy cập (cần Google Analytics và Search Console).

| File | Nội dung |
|---|---|
| [report.md](report.md) | Số liệu đầy đủ kèm ví dụ, do script sinh, không sửa tay |
| [url-inventory.csv](url-inventory.csv) | Mỗi dòng một URL trong sitemap (1.188) |
| [outside-sitemap.csv](outside-sitemap.csv) | Link nội bộ không có trong sitemap (75) |

## Kết quả chính

- 1.188 URL: 637 sản phẩm, 507 URL blog (bài viết và trang danh sách), 34 danh mục, 9 trang tĩnh và trang chủ (Sapo xếp trang chủ trong sitemap sản phẩm). Tất cả trả 200, không có redirect.
- Mọi URL đều là một cấp `/{slug}` và không slug nào dùng cho hai trang. Điều này trả lời câu hỏi số 6 trong `docs/technical-design.md`.
- Mọi trang có canonical đúng và có title. 175 trang thiếu description, trong đó 139 là sản phẩm.
- 34 trang danh mục, 30 trang danh sách blog và trang `/lien-he` không có thẻ `h1`; 16 trang có nhiều hơn một.
- 637 trang sản phẩm có microdata `Product`. Không trang nào có JSON-LD.
- 3 link nội bộ đang hỏng (404), gồm 2 file tài liệu dưới `/sites/13624/upload/documents/`.

## Ảnh hưởng tới site mới

1. **Giữ nguyên slug khi import.** Không sinh lại slug từ tên. 24 slug blog dài hơn 100 ký tự, dài nhất 150, và một slug kết thúc bằng dấu `-`. Cột slug và luật kiểm tra phải chấp nhận các giá trị này.
2. **Một bảng `slugs` chung là khả thi**, vì dữ liệu hiện tại không có xung đột giữa sản phẩm, danh mục, blog và trang tĩnh.
3. **Phải xử lý `/collections/all`.** URL này không có trong sitemap nhưng được link từ cả 1.188 trang. Cần giữ hoặc chuyển 301 sang trang tất cả sản phẩm.
4. **Phân trang dùng `?page=N`** (69 URL tìm thấy). Site mới nên giữ dạng này.
5. **Trang sản phẩm mới phải có dữ liệu có cấu trúc `Product`**, nếu không sẽ kém site cũ.
6. **Nên sửa khi chuyển:** thêm `h1` cho danh mục và danh sách blog, bổ sung description còn thiếu, tách 10 nhóm title trùng.

## Chạy lại

Nên chạy lại ngay trước go-live để bắt các URL mới. Script chỉ dùng thư viện chuẩn của Python 3, tuân theo `robots.txt` và cách nhau ít nhất 0,5 giây mỗi request; lần này mất khoảng 14 phút.

Script bỏ qua các URL đã có trong file CSV, nên muốn crawl mới từ đầu thì ghi ra file khác:

```bash
python3 -I tools/baseline/crawl.py --base https://www.oks.com.vn \
  --out docs/baseline/url-inventory-new.csv \
  --outside docs/baseline/outside-sitemap-new.csv

python3 -I tools/baseline/report.py --base https://www.oks.com.vn \
  --inventory docs/baseline/url-inventory-new.csv \
  --outside docs/baseline/outside-sitemap-new.csv \
  --expected <số "entries" mà crawl.py in ra> \
  --out docs/baseline/report-new.md
```

Chạy test: `python3 -I -m unittest discover -s tools/baseline -p 'test_*.py'`
