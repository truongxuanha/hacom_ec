# Công cụ lấy dữ liệu từ Sapo

Mọi script đọc site Sapo hiện tại nằm ở đây và chỉ ở đây. Khi không cần Sapo nữa thì xóa cả thư mục.

| Script | Việc |
|---|---|
| `crawl.py` | Đọc sitemap và các trang của site, ghi `docs/baseline/*.csv` |
| `report.py` | Sinh `docs/baseline/report.md` từ các file CSV đó |
| `make_seed.py` | Tạo `tools/seed/catalog-dev.json` từ các trang sản phẩm đã lưu |

Cách chạy: [docs/baseline/README.md](../../docs/baseline/README.md) và [README của backend](../../apps/backend/README.md), mục "Tạo lại dữ liệu dev".

Chạy test (chỉ cần Python 3): `python3 -I -m unittest discover -s tools/sapo -p 'test_*.py'`

## Khi bỏ Sapo

Chỉ xóa sau khi website mới đã chạy thật, đã crawl lại lần cuối trước go-live, và ảnh đã về kho riêng.

1. Xóa `tools/sapo/`. CI tự bỏ qua bước test của thư mục này; không code nào của backend hay website gọi tới nó.
2. Dọn phần còn nhắc tới nó: bước "Test the Sapo scripts" và các dòng `tools/sapo/**` trong `.github/workflows/backend.yml`, cùng các đoạn hướng dẫn chạy trong README.

**Giữ lại**, vì test đang dùng và vẫn có ích khi không còn Sapo:

- `docs/baseline/`: danh sách URL cũ, để kiểm tra không link nào trên Google bị hỏng.
- `tools/seed/catalog-dev.json`: dữ liệu mẫu cho máy dev và test.
