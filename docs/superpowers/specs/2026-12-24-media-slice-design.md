# Lát cắt ảnh (`media`): thiết kế

Ngày 24/12/2026. Trạng thái: **đã duyệt 24/12/2026**, gồm cả việc không chép 14 ảnh của công ty khác. Dựa trên [technical-design](../../technical-design.md) mục 7.5 và ADR-011, và [lát cắt trang sản phẩm](2026-12-24-product-detail-slice-design.md).

## 1. Vì sao làm bây giờ

- Tiêu chí duy nhất chưa đạt của trang sản phẩm: LCP 1,97 đến 3,53 giây trên trang thật, mục tiêu 2,0 giây. Nguyên nhân là ảnh nặng.
- Ảnh đang lấy thẳng từ CDN của Sapo. Hủy Sapo là mất ảnh.
- Trang danh mục, trang chủ và bài viết đều cần ảnh thu nhỏ. Làm trước thì các trang đó dùng luôn.

### Số đo trên 14 ảnh chính lấy ngẫu nhiên từ dữ liệu mẫu

| | Kết quả |
|---|---|
| Ảnh site đang dùng (`/thumb/grande/`) so với ảnh gốc ở Sapo | 13/14 ảnh nặng hơn gốc, khoảng gấp đôi. Ảnh còn lại bị thu nhỏ nhưng vẫn 198 KB |
| Đổi ảnh gốc sang AVIF, cùng kích thước | nhẹ hơn gốc 35–60% ở ảnh nhỏ |
| Ảnh nặng nhất (gốc 1152×1536, 658 KB) | AVIF rộng 640: 35 KB; rộng 320: 15 KB |
| Kích thước ảnh gốc | **13/14 ảnh chỉ rộng 200–320 px** |

Dòng cuối là giới hạn của dữ liệu, không phải của code: khung ảnh chính trên máy tính rộng khoảng 520 px, nên ảnh 300 px sẽ hơi mờ dù xử lý thế nào. Muốn nét hơn phải có ảnh chụp mới.

## 2. Phạm vi

**Làm:** kho ảnh riêng; tải ảnh từ Sapo về; tạo nhiều cỡ; trang sản phẩm, thẻ, giỏ và ảnh trong mô tả dùng ảnh mới; ảnh khi chia sẻ link.

**Không làm trong lát cắt này:** upload từ admin (lát cắt admin, dùng lại phần xử lý ở đây), ảnh của bài viết và trang chủ (đi cùng các lát cắt đó), PDF và tài liệu, dọn ảnh không còn dùng.

## 3. Các cách đã cân nhắc

| Cách | Được | Mất |
|---|---|---|
| **A. Worker tạo sẵn các cỡ bằng một container `imgproxy` nội bộ, lưu vào R2 (chọn)** | Khách chỉ tải file tĩnh từ CDN. Thư viện giải mã ảnh nằm ngoài tiến trình Java, ảnh hỏng không làm sập worker. Máy dev, test và production chạy cùng một công cụ | Thêm một container, chỉ worker gọi tới |
| B. Cài `libvips` vào image backend và gọi trực tiếp | Không thêm container | Thư viện native vào cả `api`; lỗi của nó có thể làm sập JVM; máy dev phải cài thêm |
| C. Cloudflare đổi cỡ ảnh lúc khách tải | Ít code nhất | Phụ thuộc gói và hạn mức của Cloudflare, không chạy được ở máy dev, đổi nhà cung cấp là làm lại |

Kho ảnh: **Cloudflare R2**, đúng ADR-011. Theo trang giá, mỗi tháng miễn phí 10 GB và không tính tiền băng thông tải ra. Code chỉ dùng API S3 nên đổi sang kho khác không phải sửa.

Ở máy dev và test dùng một container S3. Không dùng MinIO vì bản cộng đồng đã ngừng phát hành image. Đề xuất SeaweedFS; bước đầu của plan kiểm nó với đúng các lệnh mình cần, không đạt thì thay.

## 4. Luồng xử lý

```
nhập catalogue ──> catalog lưu sản phẩm với địa chỉ nguồn
                     └─ cùng transaction: media ghi nhận địa chỉ + tạo job
worker: tải ảnh gốc ─> kiểm tra ─> lưu gốc ─> tạo các cỡ ─> đánh dấu xong
                     └─ event ─> catalog dựng lại các trang dùng ảnh đó ─> làm mới website (đã có)
```

- **Chưa xử lý xong thì trang vẫn dùng địa chỉ nguồn.** Không có lúc nào trang mất ảnh.
- Nhiều ảnh xong gần nhau thì gộp, để một sản phẩm 5 ảnh không bị dựng lại 5 lần.
- Job chạy lại bao nhiêu lần cũng cho cùng kết quả: tên file lấy từ nội dung ảnh, ghi đè là vô hại.
- Lỗi tạm thời (mạng, 5xx) thì thử lại. Lỗi vĩnh viễn (404, không phải ảnh) thì ghi lý do và dừng; trang giữ địa chỉ nguồn. Có báo cáo danh sách ảnh lỗi.

### Tải từ Sapo

Phần chỉ đúng với Sapo (host cho phép, cách bỏ `/thumb/<cỡ>/`) nằm gọn trong một chỗ và cấu hình, tách khỏi phần tải và xử lý ảnh chung, để gỡ được khi bỏ Sapo. Script chạy tay, nếu có, nằm trong `tools/sapo/`.

- Bỏ phần `/thumb/<cỡ>/` để lấy ảnh gốc; ảnh gốc không có thì dùng địa chỉ ban đầu.
- Tối đa 2 lượt tải cùng lúc.

### An toàn

- Chỉ tải từ danh sách host cho phép (ban đầu là `bizweb.dktcdn.net`), chỉ `https`, chuyển hướng ra ngoài danh sách thì dừng. Tránh việc ai đó nhập một địa chỉ để bắt server gọi vào mạng nội bộ.
- Giới hạn 20 MB và 50 triệu điểm ảnh. Loại file nhận theo nội dung: JPEG, PNG, WebP, GIF (lấy khung đầu). Không nhận SVG.
- Bỏ thông tin ẩn trong ảnh (vị trí chụp, máy chụp), xoay ảnh đúng chiều trước khi bỏ.
- `imgproxy` không mở ra ngoài, chỉ đọc được kho ảnh. Khóa của R2 chỉ có ở `worker`.

## 5. Các cỡ ảnh

| Loại | Chi tiết |
|---|---|
| AVIF | rộng 160, 320, 480, 640, 960, 1280 px. Không phóng to: ảnh gốc 300 px thì có 160 và 300 |
| JPEG | một bản, rộng tối đa 1200 px: cho mạng xã hội khi chia sẻ link và trình duyệt không đọc được AVIF |
| Gốc | giữ nguyên trong kho, không công khai; dùng để tạo lại khi đổi cỡ hay định dạng |

Khác với technical-design (WebP và AVIF): mọi trình duyệt website hỗ trợ đều đọc được AVIF, nên bỏ bộ WebP để giảm gần nửa số file.

Địa chỉ: `https://<tên miền ảnh>/i/<mã băm nội dung>/<rộng>.avif`. Nội dung đổi thì địa chỉ đổi, nên CDN và trình duyệt giữ một năm, không bao giờ phải purge ảnh.

## 6. Dữ liệu và module

- **`media`**, schema riêng: `asset` (mã băm, kích thước, các cỡ đã có) và `source` (địa chỉ nguồn, trạng thái, số lần thử, lý do lỗi, trỏ tới `asset`). Hai địa chỉ cùng nội dung dùng chung một `asset`.
- **`catalog`** giữ địa chỉ nguồn như hiện nay. Khi dựng trang, nó hỏi `media` địa chỉ và các cỡ của những ảnh đã xong. HTML mô tả trong database không đổi; `src` được thay lúc dựng trang.
- **API đọc:** mỗi ảnh có thêm `width`, `height`, `variants` (rộng, địa chỉ) và `fallbackUrl`. Trường cũ giữ nguyên nên không phá client.
- **Lệnh dựng lại toàn bộ trang** (`product_page_view`): cần vì cấu trúc trang đổi. Review lát cắt trước đã yêu cầu có lệnh này trước lần đổi đầu tiên.

## 7. Website

- Một component `Picture` trong `components/ui`, dùng cho ảnh chính, hàng ảnh nhỏ, thẻ, giỏ và ảnh lớn. Trình duyệt tự chọn cỡ theo khung và mật độ màn hình.
- Ảnh có kích thước thật nên khung giữ chỗ đúng, trang không xê dịch.
- Giỏ và sản phẩm đã lưu trên trình duyệt đang giữ địa chỉ cũ: tăng phiên bản dữ liệu, chuyển đổi, không làm mất giỏ của khách.
- Ảnh chia sẻ link và JSON-LD dùng bản JPEG.
- Giao diện giữ nguyên. Tổng JavaScript vẫn dưới 165 KB.

## 8. Tiêu chí hoàn thành

| # | Tiêu chí |
|---|---|
| 1 | Bốn trang đã đo ở lát cắt trước, cùng cách đo: LCP trung vị ≤ 2,0 giây, CLS ≤ 0,05 |
| 2 | Trang sản phẩm mẫu không còn request ảnh nào tới CDN của Sapo |
| 3 | Chạy lại toàn bộ hai lần: không thêm bản ghi, file hay lượt làm mới trang nào |
| 4 | Dừng worker giữa chừng rồi bật lại: mọi ảnh vẫn xong |
| 5 | Kho ảnh hoặc `imgproxy` ngừng: trang vẫn mở được, job thử lại sau |
| 6 | Địa chỉ nội bộ, host lạ, chuyển hướng ra ngoài, file giả ảnh, ảnh quá lớn đều bị từ chối, có lý do |
| 7 | Ảnh công khai không còn thông tin vị trí chụp |
| 8 | Giỏ lưu từ phiên bản trước vẫn mở được, có ảnh |
| 9 | Giao diện không đổi ở 390, 768, 1440 px, ngoài độ nén ảnh |

## 9. Cần chủ dự án

Không việc nào chặn phần code; máy dev dùng kho giả.

1. **14 ảnh trong mẫu lấy từ site của công ty khác** (`vesinhkhuon.com`, `keochinhhang.com`), nằm trong dữ liệu Sapo hiện tại. Đề xuất: **không chép về**, vì có thể vướng bản quyền; hệ thống liệt kê để OKS thay bằng ảnh của mình. Trong lúc chờ, trang vẫn trỏ tới ảnh ở site đó như hiện nay.
2. **Tài khoản Cloudflare có bật R2 và tên miền cho ảnh**, ví dụ `anh.oks.com.vn`. Cần trước khi lên staging.
3. **Ảnh nét hơn cho các sản phẩm chủ lực**, vì phần lớn ảnh gốc chỉ rộng khoảng 300 px.

## 10. Nguồn

- Giá R2: <https://developers.cloudflare.com/r2/pricing/> (xem 24/12/2026)
- MinIO bản cộng đồng: <https://infoq.com/news/2025/12/minio-s3-api-alternatives/>
