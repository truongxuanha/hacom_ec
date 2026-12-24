# Phần dùng chung cho backend và storefront: thiết kế và kế hoạch

Chủ dự án yêu cầu ngày 24/12/2026: dựng phần nền dùng chung trước khi làm tiếp Task 10 của [lát cắt trang sản phẩm](2026-12-24-product-detail-slice.md).

## 1. Nguyên tắc

- Gom logic **đang lặp** hoặc **chắc chắn cần** ở lát cắt kế tiếp (báo giá, bài viết, import Sapo). Không gom hai đoạn chỉ tình cờ giống nhau.
- Hành vi, giao diện, hợp đồng API và schema không đổi. Test có sẵn phải xanh mà không cần sửa điều kiện kiểm tra.
- `shared` không chứa nghiệp vụ, không phụ thuộc Spring. `platform` là hạ tầng kỹ thuật.
- Dùng hàm và object nhỏ, không dùng `BaseRepository`, `BaseService` hay class cha chung: kế thừa buộc mọi module theo một khuôn và khó tách về sau.
- Không thêm thư viện.

## 2. Backend

Đã có sẵn: lỗi (`DomainException`, `ErrorCode`), phân trang, tiền, audit, việc nền, `ETag`/`If-Match`, chống gửi trùng, cache hai tầng, rate limit, đồng bộ bảng con, `CurrentActor`.

| Phần gom | Đang lặp ở | Nơi đặt |
|---|---|---|
| Kiểm version khi `UPDATE` không trúng dòng nào, ném `PRECONDITION_FAILED` | 3 repository, `UpdateProduct` | `platform.persistence` |
| Điền `created_*`, `updated_*`, `version` lúc ghi | `users`, `brands`, `categories`, `products` | `platform.persistence` |
| Đổi thời gian sang UTC cho jOOQ | 8 chỗ | `platform.persistence` |
| Advisory lock của PostgreSQL, danh sách khóa ở một nơi để không trùng số | 3 lớp | `platform.persistence` |
| Savepoint: phần việc hỏng không kéo theo cả transaction | import; import bài viết sẽ cần | `platform.persistence` |
| Khóa bí mật: quy tắc độ dài và ký tự, so khớp theo thời gian cố định, `toString` không lộ | `TrustedCaller`, `delivery`, ba lớp cấu hình | `platform.security` |
| HTTP client gọi ra ngoài: timeout, không theo redirect, thông báo lỗi không lộ dữ liệu | `delivery`; `notification`, `search` sẽ cần | `platform.http` |
| Quy tắc chữ nhập vào (bỏ khoảng trắng, độ dài, ký tự cấm) | `catalog`; `quotation`, `content` sẽ cần | `shared.text` |

Chưa gom, có lý do:

- **Lớp ID (`ProductId`, `UserId`…):** mỗi lớp vài dòng, tách riêng để trình biên dịch chặn việc dùng nhầm id.
- **Bộ làm sạch HTML:** gom khi làm module `content`, vì khi đó mới biết bài viết cho phép những thẻ nào.

## 3. Storefront

`components/ui/`, giữ đúng giao diện prototype:

| Component | Ghi chú |
|---|---|
| `Button`, `ButtonLink` | Kiểu `primary`, `outline`; kích thước chuẩn thay cho class ghi đè bằng `!` |
| `IconButton` | Bắt buộc có tên cho trình đọc màn hình |
| `Field`, `Input`, `Textarea`, `Select` | Nhãn, gợi ý, báo lỗi, bắt buộc nhập; kiểu lấy từ các form trong prototype |
| `QuantityInput` | Dùng cho trang sản phẩm và giỏ báo giá |
| `Dialog` | Khung cho giỏ, liên hệ và xem ảnh lớn, dựa trên `<dialog>` |
| `Panel`, `Badge` | Khung trắng và nhãn đang lặp class |

- Màu viết thẳng mã hex trong component chuyển thành token ở `@theme`; các màu gần như trùng nhau vẫn giữ giá trị cũ.
- ESLint báo lỗi khi dùng thẳng `<button>`, `<input>`, `<select>`, `<textarea>`, `<dialog>` ngoài `components/ui`.
- Component chỉ thành client component khi thật sự cần. Trang vẫn trong ngân sách 165 KB.
- Admin không dùng các component này: admin dùng Ant Design (ADR-008).

## 4. Các bước

- [x] **A. Backend.** Viết test cho từng phần dùng chung trước, chuyển từng nơi đang lặp sang, chạy `verify`, cập nhật README (bảng "có sẵn gì, dùng khi nào"). Commit `refactor(backend): shared building blocks for persistence, secrets, HTTP and text`.
- [x] **B. Storefront.** Sau lượt sửa của Task 9. Viết component và test, chuyển mọi nơi đang dùng, so ảnh ở 390, 768 và 1440 px, cập nhật README. Commit `refactor(storefront): shared UI components`.
- [ ] **C. Task 10** dùng các component này, không tạo kiểu riêng.
