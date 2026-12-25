# OKS PLATFORM — RUNBOOK VẬN HÀNH

| Mục | Nội dung |
|---|---|
| Phạm vi | Backend `apps/backend` (vai trò `api`, `worker`, `migrate`), các dịch vụ nó dùng (PostgreSQL, Valkey, kho ảnh S3, `imgproxy`), và website công khai `apps/storefront` ([mục 12](#12-storefront)) |
| Ngoài phạm vi | Nginx, Compose production, nơi lưu log/metric/trace và backup (thuộc task triển khai). Tài liệu này chỉ nêu điều ứng dụng đòi hỏi ở hạ tầng đó |
| Người đọc | Người deploy và người trực vận hành |
| Liên quan | [apps/backend/README.md](../apps/backend/README.md) và [apps/storefront/README.md](../apps/storefront/README.md) (quy ước code, lệnh build), [technical-design.md](technical-design.md) (thiết kế, ADR) |

Mọi giá trị trong ví dụ (`<...>`, `example.com`) là chỗ giữ chỗ. **Không đưa secret thật vào Git hay vào tài liệu.**

---

## 1. Thứ tự deploy

Môi trường mới thì tạo role và database trước ([mục ngay dưới](#tạo-role-và-database-ở-production)). Mỗi lần deploy:

1. Chạy `migrate` cho xong (mã thoát `0`).
2. Rồi mới khởi động hoặc thay `api` và `worker`.
3. Thay storefront sau `api`, vì nó đọc API mới. Instance mới có cache trống, nên thay từng instance một. **Lần đầu có trang danh mục thì khác:** storefront đi trước, xem [mục ngay dưới](#lần-deploy-đầu-tiên-có-trang-danh-mục).
4. Bản mới đổi dữ liệu dựng sẵn của trang hay danh sách thì [dựng lại mọi trang](#dựng-lại-mọi-trang-sản-phẩm), **sau khi instance cũ cuối cùng đã dừng**. Lần đưa ảnh về kho riêng và lần đầu có trang danh mục là hai lần như vậy. Việc phải làm trước lần đưa ảnh: [mục 13](#13-ảnh-sản-phẩm).

```bash
docker run --rm -e SPRING_PROFILES_ACTIVE=prod,migrate \
  -e DB_URL=<jdbc-url> -e DB_MIGRATOR_USERNAME=oks_migrator -e DB_MIGRATOR_PASSWORD=<mật-khẩu> \
  <image>:<tag>
```

- `migrate` không mở cổng, không cần Valkey hay OpenTelemetry. Mã thoát khác `0` thì **dừng deploy**: các instance đang chạy chưa bị đụng tới.
- `api` và `worker` ở `prod` chỉ `validate` schema, bằng user `oks_app` (chỉ có DML). Khởi động khi schema cũ hơn code thì dừng ngay. Vì vậy một instance mới không bao giờ chạy trên schema thiếu.
- Rolling deploy: migration phải tương thích ngược với bản code đang chạy (expand → migrate → contract, technical-design mục 9.5). Migration đã chạy ở môi trường thật thì không sửa.
- Migration `V2026_12_25_0900` (danh sách theo danh mục): trong lúc nó chạy, mọi thao tác ghi sản phẩm, thương hiệu, danh mục phải chờ, và ở `api` thì lỗi nếu chờ quá 5 giây; trang sản phẩm vẫn đọc được, trừ bước cuối (thêm cột và index cho `product_page_view`).
- **Không chạy `migrate` trong lúc backup.** Migration trên và `V2026_12_25_0910` (cột SEO của `catalog.categories`) phải khóa hẳn một bảng để thêm cột. Ai đang đọc bảng đó trong một transaction dài, như `pg_dump`, thì chặn chúng, và mọi lượt đọc đến sau phải xếp hàng theo. Vì vậy hai migration chờ khóa tối đa 3 giây rồi dừng với lỗi `canceling statement due to lock timeout`. Gặp lỗi này, hoặc deadlock, thì đợi backup xong rồi chạy lại `migrate`: migration bị dừng không để lại gì, và cái đã xong trước nó không chạy lại.
- Thêm vai trò (`identity.roles`): **deploy code biết vai trò đó trước**, rồi mới gán cho người dùng. Instance cũ đọc phải vai trò lạ sẽ lỗi (`RoleCode.valueOf`).

### Lần deploy đầu tiên có trang danh mục

Thứ tự: `migrate` → storefront → `api` → `worker`. Đã thử từng cặp bản cũ và mới ngày 25/12/2026.

1. **Storefront trước `api` và `worker`.** Bản mới của chúng gửi hai tag `products` và `categories`. Storefront cũ không biết hai tag này, nên từ chối cả request (`status 400`): không trang nào được làm mới hay purge.
2. **`api` cũ cuối cùng đã dừng thì làm mới mọi danh sách ở từng storefront, rồi purge cả website ở Cloudflare** (theo hostname của website; chưa thử với Cloudflare thật). Trong lúc storefront mới còn đọc `api` cũ:
   - Trang danh mục và trang đầu của `/collections/all` trả `500`. Lỗi không được giữ ở đâu, nên các trang này đúng ngay khi `api` mới chạy.
   - `/collections/all` từ trang 2 trả `404`, vì storefront không phân biệt được với số trang vượt quá. `404` này được giữ tới 1 giờ, nên mới cần bước này.
   - Trang sản phẩm không bị ảnh hưởng.

   Làm mới mọi danh sách, gọi thẳng từng instance trong mạng nội bộ; phải nhận `204`. Khởi động lại storefront cũng được, nhưng khi đó mất cả các trang sản phẩm đã cache:

   ```bash
   curl -i -X POST http://<storefront>:3000/internal/revalidate \
     -H "X-OKS-Revalidate-Key: $OKS_REVALIDATE_KEY" -d '{"tags":["products","categories"]}'
   ```

3. Instance cũ cuối cùng đã dừng thì [dựng lại mọi trang](#dựng-lại-mọi-trang-sản-phẩm).

Lỡ thay `worker` trước storefront: job lỗi `status 400` tự thử lại, và xong khi storefront mới chạy. Job đã nằm ở *Failed* thì phải bấm *Requeue* ([cách làm](#làm-mới-trang-sau-khi-sửa-sản-phẩm)).

Nâng thẳng từ bản **chưa có kho ảnh riêng** thì `api` phải đi trước storefront, vì storefront mới không đọc được `api` cũ đó: `migrate` → `api` → storefront → `worker`. Chuỗi này suy ra từ hai lần thử, chưa chạy nguyên chuỗi.

### Quay về bản cũ

Database để nguyên, không chạy ngược migration. **Thứ tự tùy bản muốn về.**

**Về bản ngay trước khi có trang danh mục: `worker` và `api` trước, storefront sau cùng** (đã thử ngày 25/12/2026).

- Chờ hàng đợi hết `RefreshPagesJob` rồi mới thay storefront. Job do bản mới tạo có hai tag mà storefront cũ từ chối.
- Trang danh mục và `/collections/all` trả `404` ở bản cũ. Trang sản phẩm chạy bình thường.
- Bản cũ không ghi danh sách theo danh mục. Vì vậy khi deploy lại bản mới, sản phẩm đã chuyển danh mục trong lúc đó còn nằm ở danh mục cũ, tới khi [dựng lại mọi trang](#dựng-lại-mọi-trang-sản-phẩm). Lần deploy lại theo đúng [mục trên](#lần-deploy-đầu-tiên-có-trang-danh-mục).

**Về bản trước khi có kho ảnh riêng: storefront trước, rồi `api` và `worker`** (đã thử ngày 25/12/2026, từ bản chưa có trang danh mục). Từ bản có trang danh mục, `RefreshPagesJob` lỗi `status 400` cho tới khi `api` và `worker` cũng về bản cũ, nên trang vừa sửa trong lúc đó có thể cũ tới 1 giờ (suy ra, chưa thử).

- **Storefront mới không chạy được với `api` cũ:** `api` cũ không gửi danh sách cỡ ảnh, nên trang nào chưa có trong cache trả `500`. Storefront cũ thì chạy được với cả `api` mới lẫn `api` cũ, và `api` cũ đọc được trang mà bản mới đã dựng.
- **Giỏ và danh sách đã lưu của khách bị mất ở bản cũ:** storefront cũ thấy dữ liệu của bản mới là trống, và ghi đè khi khách thêm hay bớt sản phẩm. Khách chưa đổi gì thì dữ liệu còn nguyên khi bản mới trở lại. Cùng chuyện này xảy ra lúc thay từng instance storefront, với khách lúc gặp instance mới, lúc gặp instance cũ: làm bước đó nhanh, vào giờ vắng.
- **`worker` cũ không biết job xử lý ảnh** (`ProcessPicturesJob`), nên job này lỗi trong lúc bản cũ chạy. Không phải sửa gì: `worker` mới khởi động là tự chạy một lượt, dù lịch 5 phút còn kẹt vì job lỗi đang chờ thử lại.
- Deploy lại bản mới thì phải [dựng lại mọi trang](#dựng-lại-mọi-trang-sản-phẩm).

### Nâng image PostgreSQL

Danh sách theo tên dùng collation `vi-x-icu`, và thứ tự của nó thuộc về thư viện ICU trong image. Image mới có ICU khác phiên bản thì hai index theo tên có thể sai thứ tự: danh sách theo tên thiếu hoặc lặp sản phẩm. PostgreSQL chỉ ghi một dòng `WARNING` (`collation "vi-x-icu" has version mismatch`).

Sau mỗi lần đổi image, kết nối vào database `oks` (collation và index thuộc về từng database, không phải cả server) và so hai phiên bản:

```sql
SELECT collversion, pg_collation_actual_version(oid) FROM pg_collation WHERE collname = 'vi-x-icu';
```

Khác nhau thì dựng lại hai index trong database `oks` bằng `oks_migrator`, từng câu một và ngoài transaction. Website vẫn chạy trong lúc đó:

```sql
REINDEX INDEX CONCURRENTLY catalog.idx_category_products_name;
REINDEX INDEX CONCURRENTLY catalog.idx_product_page_view_name;
```

Rồi bằng superuser, cũng trong database `oks`, để hết cảnh báo:

```sql
ALTER COLLATION pg_catalog."vi-x-icu" REFRESH VERSION;
```

Cuối cùng làm mới các danh sách: trang dựng từ lúc image mới chạy tới lúc `REINDEX` xong có thể sai thứ tự, và được giữ tới 1 giờ. Gửi hai tag `products` và `categories` tới từng storefront ([lệnh ở trên](#lần-deploy-đầu-tiên-có-trang-danh-mục)) hoặc khởi động lại chúng, **rồi mới** purge cả website ở Cloudflare.

Các câu lệnh đã chạy thử trên PostgreSQL 18.7. Chưa gặp một lần đổi phiên bản ICU thật.

### Tạo role và database ở production

Làm **một lần cho mỗi môi trường, trước lần `migrate` đầu tiên**. `infra/postgres/init/01-roles.sql` chỉ dành cho máy dev và test (mật khẩu của nó nằm trong file, và Docker chỉ chạy nó ở lần khởi động đầu của volume trống): ở production không dùng. Backend không tự tạo role hay database; người vận hành PostgreSQL làm, bằng superuser hoặc tài khoản quản trị có `CREATEROLE` và `CREATEDB`.

```sql
-- Bốn câu của 01-roles.sql. Ở đó là ALTER DATABASE vì image PostgreSQL đã tạo sẵn database oks.
CREATE ROLE oks_migrator LOGIN PASSWORD '<mật-khẩu-migrator>';
CREATE ROLE oks_app LOGIN PASSWORD '<mật-khẩu-app>';
CREATE DATABASE oks OWNER oks_migrator;
GRANT CONNECT ON DATABASE oks TO oks_app;
```

- Không role nào cần `SUPERUSER`, `CREATEDB` hay `CREATEROLE`. Đã chạy `prod,migrate` bằng image trên PostgreSQL 18.7 với hai role thường như trên: mã thoát `0`, đủ schema, `pg_trgm` và đủ quyền.
- Mật khẩu là giá trị giữ chỗ: sinh ngẫu nhiên, đặt trong nơi giữ secret của hạ tầng. `oks_migrator` chỉ đưa cho bước `migrate`; `oks_app` đưa cho `api` và `worker` (bảng ở mục 2).
- Nếu user của ứng dụng không tên `oks_app`, đặt `DB_APP_ROLE` cho bước `migrate`: câu `GRANT` trong migration dùng biến đó (`spring.flyway.placeholders.app_role`).

**`oks_migrator` phải là chủ của database.** Flyway tạo các schema `platform`, `identity`, `routing`, `catalog`, `media`, `jobrunr` (`spring.flyway.schemas`), và migration đầu tiên chạy `CREATE EXTENSION pg_trgm SCHEMA public`: cả hai cần quyền `CREATE` trên database, mà chủ database có sẵn. Đã thử với database do `postgres` làm chủ: `migrate` thoát mã `1` ngay ở bước tạo schema, `permission denied for database <tên>`.

**Mọi migration, từ cái đầu tiên, phải chạy bằng đúng role `oks_migrator`.** Migration đầu (`V2026_12_19_0900__platform_baseline.sql`) chạy `ALTER DEFAULT PRIVILEGES IN SCHEMA ... GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO oks_app` (và quyền trên sequence). Câu này chỉ áp cho đối tượng do **chính role đã chạy nó** tạo sau đó. Hệ quả, đã thử trên PostgreSQL 18.7:
- Một bảng được tạo bằng role khác (ví dụ chạy `migrate` bằng `postgres` cho một migration sau này) không có quyền nào cho `oks_app`: truy vấn đầu tiên chạm bảng đó, `api` lỗi `permission denied for table <tên>`. Kiểm bằng câu SQL ở dưới.
- Chạy cả chuỗi migration bằng `postgres` trên database trống thì chạy được, nhưng schema và bảng thuộc `postgres` thay vì `oks_migrator`; `01-roles.sql`, README và các test đều giả định chủ là `oks_migrator`, và một migration sau chạy bằng `oks_migrator` không còn là chủ để sửa chúng. Đừng làm vậy.

**`oks_app` được và không được** (từ `01-roles.sql`, các migration và `DatabaseRolesTests`; đã thử bằng chính role này):
- Được: kết nối; `USAGE` trên sáu schema đó; `SELECT, INSERT, UPDATE, DELETE` trên bảng của chúng và `USAGE, SELECT` trên sequence (default privileges); `SELECT` trên `platform.flyway_schema_history` (đọc lúc khởi động để `validate`, không bao giờ ghi); dùng hàm của `pg_trgm` trong `public`.
- Không được: `CREATE` bảng ở bất kỳ schema nào, kể cả `public` (`permission denied for schema ...`); `CREATE SCHEMA` (`permission denied for database ...`); `CREATE EXTENSION`; `DROP` hay `TRUNCATE` bảng; ghi vào `platform.flyway_schema_history`; `UPDATE` hay `DELETE` trên `identity.audit_log` (migration `V2026_12_19_1020` thu hồi hai quyền này: bảng chỉ thêm).

**Kiểm sau lần `migrate` đầu tiên (và khi nghi ngờ).** Bằng `oks_migrator` (hoặc superuser), kết nối vào database `oks`:

```sql
-- Chủ database: oks_migrator.
SELECT pg_get_userbyid(datdba) AS database_owner FROM pg_database WHERE datname = current_database();
-- Sáu dòng, chủ đều là oks_migrator.
SELECT nspname, pg_get_userbyid(nspowner) AS owner FROM pg_namespace
WHERE nspname IN ('platform', 'identity', 'routing', 'catalog', 'media', 'jobrunr') ORDER BY nspname;
-- Phải trả 0 dòng: bảng không do oks_migrator tạo, hoặc oks_app không đọc được.
SELECT schemaname || '.' || tablename AS wrong_table, tableowner FROM pg_tables
WHERE schemaname IN ('platform', 'identity', 'routing', 'catalog', 'media', 'jobrunr')
  AND (tableowner <> 'oks_migrator'
       OR NOT has_table_privilege('oks_app', format('%I.%I', schemaname, tablename), 'SELECT'));
```

Rồi bằng `oks_app`: câu đầu phải trả một số, câu sau phải lỗi `permission denied for schema platform`.

```bash
psql "postgresql://oks_app@<host>:5432/oks" \
  -c "SELECT count(*) FROM platform.flyway_schema_history" \
  -c "CREATE TABLE platform.must_fail(id int)"
```

## 2. Biến môi trường theo vai trò

`prod` không có giá trị mặc định cho secret hay địa chỉ dịch vụ: thiếu biến bắt buộc thì ứng dụng dừng ngay lúc khởi động.

| Biến | `api` | `worker` | `migrate` | Mặc định |
|---|:-:|:-:|:-:|---|
| `SPRING_PROFILES_ACTIVE` | `prod,api` | `prod,worker` | `prod,migrate` | không |
| `DB_URL` | bắt buộc | bắt buộc | bắt buộc | không |
| `DB_USERNAME`, `DB_PASSWORD` (user `oks_app`) | bắt buộc | bắt buộc | không dùng | không |
| `DB_MIGRATOR_USERNAME`, `DB_MIGRATOR_PASSWORD` (user `oks_migrator`) | **không đưa** | **không đưa** | bắt buộc | không |
| `DB_POOL_SIZE` | tùy chọn | tùy chọn | không dùng | `10` |
| `DB_APP_ROLE` (user nhận quyền DML trong migration) | không dùng | không dùng | tùy chọn | `oks_app` |
| `VALKEY_URL` | bắt buộc | bắt buộc | không dùng | không |
| `OTEL_TRACES_URL`, `OTEL_METRICS_URL` | bắt buộc | bắt buộc | không dùng | không |
| `JOBRUNR_DASHBOARD_USERNAME`, `JOBRUNR_DASHBOARD_PASSWORD` | không dùng | **bắt buộc** | không dùng | không |
| `JOBRUNR_WORKER_COUNT` | không dùng | tùy chọn | không dùng | `5` |
| `OKS_BOOTSTRAP_ADMIN_EMAIL`, `OKS_BOOTSTRAP_ADMIN_PASSWORD`, `OKS_BOOTSTRAP_ADMIN_NAME` | chỉ lần khởi động đầu, mục 3 | không dùng | không dùng | rỗng; tên mặc định `Administrator` |
| `OKS_INTERNAL_KEY` (key của storefront cho rate limit, mục 6) | đặt khi có storefront; thiếu thì storefront bị `429` khi có nhiều trang chưa cache, và `api` ghi một dòng `WARN` lúc khởi động | không dùng | không dùng | rỗng: không có key |
| `OKS_CATALOG_FILE` ([file nhập danh mục và sản phẩm](../apps/backend/README.md#nhập-danh-mục-và-sản-phẩm-từ-file)) | không dùng | chỉ khi cần nhập, ở một instance; gỡ sau khi xong | không dùng | rỗng: không nhập |
| `OKS_STOREFRONT_ORIGINS` (địa chỉ từng instance storefront, cách nhau bằng dấu phẩy; mục 8) | không dùng | **bắt buộc** | không dùng | không |
| `OKS_REVALIDATE_KEY` (key để yêu cầu storefront làm mới cache; mục 8) | không dùng | **bắt buộc** | không dùng | không |
| `CLOUDFLARE_ZONE_ID`, `CLOUDFLARE_API_TOKEN` | không dùng | khi có Cloudflare; đặt cả hai hoặc không đặt | không dùng | rỗng: không purge |
| `OKS_PUBLIC_BASE_URL` (địa chỉ khách dùng, ví dụ `https://example.com`) | không dùng | bắt buộc khi có Cloudflare | không dùng | rỗng |
| `OKS_MEDIA_PUBLIC_BASE_URL` (địa chỉ công khai của kho ảnh, ví dụ `https://anh.example.com`; mục 13) | **bắt buộc** | **bắt buộc**, cùng giá trị | không dùng | không |
| `OKS_MEDIA_STORAGE_ENDPOINT`, `OKS_MEDIA_STORAGE_ACCESS_KEY`, `OKS_MEDIA_STORAGE_SECRET_KEY` | **không đưa** | **bắt buộc** | không dùng | không |
| `OKS_MEDIA_STORAGE_ORIGINALS_BUCKET`, `OKS_MEDIA_STORAGE_PICTURES_BUCKET` (hai bucket khác nhau) | không dùng | **bắt buộc** | không dùng | không |
| `OKS_MEDIA_STORAGE_REGION` | không dùng | tùy chọn | không dùng | `auto`, đúng với R2 |
| `OKS_MEDIA_IMGPROXY_URL`, `OKS_MEDIA_IMGPROXY_SECRET` | **không đưa** | **bắt buộc** | không dùng | không |
| `OKS_MEDIA_ALLOWED_HOSTS` (host được phép tải ảnh, cách nhau bằng dấu phẩy) | không dùng | tùy chọn | không dùng | `bizweb.dktcdn.net` |
| `OKS_REBUILD_PAGES` ([dựng lại mọi trang](#dựng-lại-mọi-trang-sản-phẩm)) | không dùng | `true` khi cần, gỡ sau khi xong | không dùng | `false` |
| `OKS_RETRY_PICTURES` ([thử lại ảnh bị từ chối](#xem-ảnh-lỗi-và-thử-lại)) | không dùng | `true` khi cần, gỡ sau khi xong | không dùng | `false` |
| `SERVER_PORT`, `MANAGEMENT_PORT` | tùy chọn | tùy chọn | không dùng | `8080`, `8081` |

- `worker` không có thông tin đăng nhập dashboard thì **không khởi động** (`DashboardCredentialsCheck`): dashboard JobRunr không bao giờ chạy với mật khẩu mặc định ở `prod`.
- `OKS_INTERNAL_KEY`: tạo bằng `openssl rand -hex 32`, đặt cùng một giá trị cho `api` và server Next.js. Phải có ít nhất 32 ký tự ASCII nhìn thấy được, không có dấu cách hay xuống dòng; sai thì ứng dụng **không khởi động**, và thông báo lỗi chỉ nêu tên biến, không in giá trị. Đây là secret: không đưa vào biến `NEXT_PUBLIC_*` hay bất cứ thứ gì trình duyệt tải về.
- `OKS_REVALIDATE_KEY`: cùng quy tắc và cách tạo như `OKS_INTERNAL_KEY`, nhưng là **một giá trị khác**; đặt cho `worker` và mọi instance Next.js. Ai có key này và tới được `/internal/revalidate` thì xóa được cache của storefront.
- `OKS_STOREFRONT_ORIGINS`: mỗi địa chỉ chỉ gồm `http(s)://host[:port]`, không có dấu `/` ở cuối, ví dụ `http://storefront-1:3000,http://storefront-2:3000`. Phải là địa chỉ của **từng instance** trong mạng nội bộ, không phải địa chỉ qua Nginx hay cân bằng tải: mỗi instance có cache riêng. Thêm, bớt instance thì sửa biến này và khởi động lại `worker`.
- Giá trị sai ở các biến storefront và Cloudflare làm `worker` **không khởi động**; thông báo nêu tên biến, không in giá trị.
- `OKS_MEDIA_PUBLIC_BASE_URL`: `https://host[:port][/đường-dẫn]`, không có `/` ở cuối. `http` chỉ được với host `localhost`. `api` và `worker` đều dựng trang, nên lệch nhau thì trang có lúc trỏ sai chỗ.
- `OKS_MEDIA_STORAGE_ENDPOINT`, `OKS_MEDIA_IMGPROXY_URL`: chỉ gồm `http(s)://host[:port]`. `OKS_MEDIA_IMGPROXY_SECRET` theo cùng quy tắc và cách tạo như `OKS_INTERNAL_KEY`, là giá trị riêng, và bằng `IMGPROXY_SECRET` của container `imgproxy`.
- `OKS_MEDIA_ALLOWED_HOSTS`: tên miền, không phải địa chỉ IP. Ứng dụng không biết tên nào trỏ vào mạng nội bộ, nên chỉ thêm host mình tin.
- Biến ảnh thiếu ở `prod` hoặc sai ở bất kỳ môi trường nào thì ứng dụng **không khởi động**; thông báo nêu tên biến, không in giá trị.
- `CLOUDFLARE_API_TOKEN`: tạo API token chỉ có quyền *Cache Purge* cho đúng một zone, không dùng Global API Key.
- Biến của storefront: [mục 12](#12-storefront).
- `JOBRUNR_WORKER_COUNT` phải thấp hơn `DB_POOL_SIZE`: mỗi job đang chạy có thể giữ một kết nối.
- `migrate` chỉ cần `DB_URL`, `DB_MIGRATOR_USERNAME` và `DB_MIGRATOR_PASSWORD`; nó không đọc `DB_USERNAME`, `DB_PASSWORD`, `VALKEY_URL` hay `OTEL_*`.

## 3. Admin đầu tiên

- Khi `api` khởi động mà **chưa có user nào** và có cả `OKS_BOOTSTRAP_ADMIN_EMAIL` lẫn `OKS_BOOTSTRAP_ADMIN_PASSWORD`, nó tạo một Administrator có cờ `passwordChangeRequired = true`. Hai instance cùng khởi động thì chỉ một người tạo được (advisory lock của PostgreSQL).
- Mật khẩu chỉ được đọc **ở lần khởi động đầu**, khi chưa có user. Có user rồi thì các biến này bị bỏ qua, dù chứa gì.
- Địa chỉ không hợp lệ hoặc mật khẩu yếu (theo chính sách ở mục 4) trong lúc chưa có user: ứng dụng **không khởi động** và thông báo lỗi không chứa mật khẩu.
- Cặp dấu nháy bao quanh email hoặc tên (file env hay đưa nó vào giá trị) được bỏ đi; mật khẩu thì không bao giờ bị bỏ nháy.
- Sau lần khởi động đầu:
  1. Đăng nhập bằng tài khoản đó và **đổi mật khẩu ngay**. Cho tới lúc đổi, mọi API admin trả `403 identity.password-change-required`, trừ `me`, `password` và `logout`.
  2. Gỡ `OKS_BOOTSTRAP_ADMIN_PASSWORD` khỏi cấu hình deploy (và khỏi mọi nơi lưu bản sao như file env, biến CI).
- Hiện chưa có chức năng đặt lại mật khẩu hay quản lý người dùng (thuộc task admin). Đừng để mất mật khẩu của tài khoản duy nhất.

## 4. Đăng nhập: chính sách, khóa tài khoản, mở khóa

| Mục | Giá trị | Cấu hình |
|---|---|---|
| Mật khẩu mới | 8 đến 256 ký tự (quyết định của chủ dự án 22/12/2026; chuẩn hóa Unicode NFC, đếm theo ký tự người đọc thấy); không bắt buộc loại ký tự; không được trùng email hoặc phần trước `@`; phải khác mật khẩu hiện tại; không có danh sách mật khẩu hay bị lộ | hằng số trong `PasswordPolicy` |
| Khóa theo cặp (email, địa chỉ IP) | 5 lần sai | `oks.identity.login.pair-threshold` |
| Khóa theo email, từ mọi nơi | 10 lần sai (quyết định của chủ dự án 22/12/2026) | `oks.identity.login.email-threshold` |
| Cửa sổ đếm | 30 phút kể từ lần sai đầu, **không** kéo dài thêm khi có lần sai tiếp | `oks.identity.login.window` |
| Hết hạn mức | `429 identity.too-many-attempts` kèm `Retry-After`; lần thử đúng mật khẩu cũng bị từ chối | |
| Đổi mật khẩu | 5 lần / 15 phút theo user, nhóm rate limit `password-change`, **fail-closed**: Valkey ngừng thì không đổi được mật khẩu | `oks.platform.rate-limit.groups` |

Mở khóa sớm hơn 30 phút: xóa key đếm trong Valkey. Key chứa SHA-256 của email (đã chữ thường, bỏ khoảng trắng hai đầu), không chứa email.

```bash
# Một tài khoản (cả hai loại key của email đó):
hash=$(printf '%s' 'admin@example.com' | sha256sum | cut -d' ' -f1)
valkey-cli -u "$VALKEY_URL" --scan --pattern "oks:login:fail:*${hash}*" | xargs -r valkey-cli -u "$VALKEY_URL" DEL

# Mọi tài khoản:
valkey-cli -u "$VALKEY_URL" --scan --pattern 'oks:login:fail:*' | xargs -r valkey-cli -u "$VALKEY_URL" DEL
```

Dạng key: `oks:login:fail:pair:<sha256-email>:<ip>` và `oks:login:fail:email:<sha256-email>`.

Rate limit (`oks:rl:<nhóm>:<ip|user>`) là cơ chế khác, nằm ở request trước cả bước kiểm tra mật khẩu. Đổi hạn mức của một nhóm thì bucket đang có trên Valkey giữ hạn mức cũ cho tới khi hết hạn; cần áp ngay hoặc cần mở khóa một địa chỉ bị `429 platform.rate-limited` thì xóa `oks:rl:<nhóm>:*` (cùng cách như trên).

**Điểm cần biết:** vì khóa theo email từ mọi nơi, một người ngoài có thể khóa tài khoản admin 30 phút chỉ bằng 2 địa chỉ IP, mỗi địa chỉ thử sai 5 lần (đủ 10 lần). Đây là hệ quả của ngưỡng chủ dự án chọn ngày 22/12/2026 (trước đó là 4 địa chỉ IP), không phải lỗi; ngoại lệ cho IP tin cậy chưa có.

## 5. Valkey

Valkey giữ session admin (`oks:session:*`), bucket rate limit (`oks:rl:*`), bộ đếm đăng nhập sai (`oks:login:fail:*`) và cache L2 (`oks:cache:*`). Không có dữ liệu nghiệp vụ: mất toàn bộ thì admin phải đăng nhập lại và bộ đếm về 0, không hỏng dữ liệu.

**Cấu hình bắt buộc hoặc nên có**

| Việc | Lý do và cách làm |
|---|---|
| Chỉ mở trong mạng nội bộ, chỉ `api` và `worker` tới được | Xem mục 7, rủi ro R1: ai ghi được vào Valkey thì chạy được mã trên `api` |
| Bật xác thực (và TLS nếu đi qua máy khác) | Mọi client của ứng dụng đọc cùng `spring.data.redis.url`, nên đặt vào `VALKEY_URL`: `redis://:<mật-khẩu>@valkey:6379`, hoặc `rediss://...` cho TLS |
| `notify-keyspace-events` có `E`, `g`, `x` (giá trị `Egx`) | **Đặt ở server; ứng dụng không tự đặt** (`spring.session.data.redis.configure-action: none`): tự `CONFIG SET` lúc khởi động thì `api` và `worker` không khởi động được khi Valkey ngừng, hoặc khi tài khoản Valkey không có quyền `CONFIG`. Spring Session cần sự kiện này để dọn chỉ mục session của từng người dùng khi session hết hạn. Cách đặt: dòng `notify-keyspace-events Egx` trong `valkey.conf`, hoặc `valkey-server --notify-keyspace-events Egx` (như `docker-compose.yml`), hoặc tham số cấu hình của dịch vụ do nhà cung cấp quản lý (ví dụ parameter group); `CONFIG SET` bằng tay chỉ sống tới lần Valkey khởi động lại nếu không ghi vào file cấu hình. Kiểm: `valkey-cli CONFIG GET notify-keyspace-events` phải có `E`, `g`, `x` (hoặc `A`). Sau khi nối được Valkey, ứng dụng đọc giá trị này và ghi `WARN` khi thiếu (`INFO` khi tài khoản không đọc được `CONFIG`). **Nếu thiếu:** đăng nhập và hết hạn session vẫn đúng (khóa session có TTL của Valkey), nhưng mục của session đã hết hạn nằm lại trong chỉ mục `oks:session:index:*` của người dùng cho tới khi có việc xóa, và `SessionExpiredEvent` không phát ra. Đây là rác nhỏ (một id mỗi lần đăng nhập), không phải lỗ hổng; suy ra từ thiết kế của Spring Session, chưa đo |
| `maxmemory` đặt rõ | Mặc định Valkey không giới hạn bộ nhớ: cache L2 lớn dần có thể làm cả máy hết RAM |
| `maxmemory-policy` | Xem bên dưới |
| Không dùng Valkey Cluster | Một số lệnh dùng nhiều key (`CROSSSLOT`). Dùng một instance (có thể có replica để failover) |
| Không cần bật lưu bền (AOF/RDB) | Mất dữ liệu chỉ làm admin đăng nhập lại. Có bật cũng không sai |

**`maxmemory-policy`: đây là quyết định vận hành, mặc định hiện tại là `noeviction`** (đã đọc từ Valkey 9.2 chạy bằng `docker-compose.yml`).
- Đã quan sát trên instance dev: session, `oks:rl:*`, `oks:login:fail:*` và giá trị cache có TTL; còn chỉ mục của Spring Session (`oks:session:index:*`, một số `oks:session:expirations:*`) và `oks:cache-epoch:*` thì không (Spring Session tự dọn chỉ mục của nó).
- `noeviction`: khi đầy bộ nhớ, lệnh ghi bị từ chối. Đăng nhập trả `503` (tạo session không được), rate limit nhóm công khai cho qua, cache rơi về L1. Ồn ào nhưng không sai bảo mật.
- Chính sách có eviction: **session và bộ đếm đăng nhập sai cũng có thể bị xóa**, không chỉ cache. Session bị xóa thì admin bị đăng xuất; bộ đếm bị xóa thì tài khoản bị khóa được thử lại sớm hơn. Nếu buộc phải chọn, dùng `volatile-lru` (chỉ evict key có TTL, không đụng chỉ mục session và `oks:cache-epoch:*`); tránh `allkeys-*`.
- Khuyến nghị: đặt `maxmemory` đủ rộng để không bao giờ phải evict, giữ `noeviction`, và cảnh báo khi dùng trên 80%. Muốn cache evict được mà session thì không: dùng hai instance Valkey riêng, việc này hiện chưa hỗ trợ (chỉ có một `VALKEY_URL`).

**Khi Valkey ngừng**

| Việc | Hành vi |
|---|---|
| Đăng nhập | `503`, fail-closed, **với hai mã khác nhau**; frontend phải ánh xạ cả hai thành "tạm thời không đăng nhập được". `platform.service-unavailable`: mã gặp ở production, vì nhóm rate limit `login` (bật, fail-closed) hỏi Valkey trước cả bước đăng nhập (`RateLimitValkeyDownTests.failsClosedForLoginWhenValkeyDown`; `ValkeyDownAtStartupTests` chạy cấu hình prod với rate limit bật và kiểm mã trạng thái `503`); mã này cũng là câu trả lời khi đã qua bước kiểm tra mật khẩu mà không lưu được session (`LoginSessionSaveFailureTests`). `identity.login-unavailable`: câu trả lời của chính use case đăng nhập, khi rate limit tắt (`oks.platform.rate-limit.enabled=false`) hoặc đã qua rate limit mà bộ đếm đăng nhập sai không hỏi được Valkey (`LoginValkeyDownTests`, chạy với rate limit tắt). Cả hai đều có `Cache-Control: no-store` và không cấp cookie session |
| Đổi mật khẩu | `503` (nhóm `password-change` fail-closed) |
| Request admin có cookie session | `503 platform.service-unavailable` |
| **Khởi động hoặc khởi động lại `api`, `worker` khi Valkey ngừng** (thoát vì hết bộ nhớ, deploy, máy chủ khởi động lại lúc Valkey chưa lên) | **Vẫn khởi động.** Log một dòng `WARN` rồi thử lại mỗi 5 giây; khi Valkey trả lời, ứng dụng tự đăng ký nghe việc hết hạn session và kiểm tra `notify-keyspace-events`. Trong lúc chờ: liveness `UP`, readiness `DOWN`, đọc công khai trả bình thường, đăng nhập và mọi thứ cần Valkey `503`. `ValkeyDownAtStartupTests` giữ điều này |
| Đọc công khai, form công khai | Rate limit cho qua; response vẫn trả |
| Cache | L1 vẫn phục vụ đến khi hết TTL (mặc định 30 giây), không lỗi request |
| Mỗi request chạm Valkey | Chờ tới 2 giây (`spring.data.redis.timeout`) rồi lỗi |
| Readiness (`/actuator/health/readiness`, cổng 8081) | `DOWN`, vì readiness gồm `redis` (spec mục 11) |

**Đừng dùng readiness để quyết định dừng chuyển traffic tới instance.** Khi Valkey ngừng, readiness `DOWN` ở mọi instance cùng lúc: nếu load balancer loại hết, một sự cố chỉ làm hỏng đăng nhập (và được ứng dụng xử lý có kiểm soát) biến thành mất toàn bộ trang công khai. Dùng readiness để quyết định khởi động có xong chưa (rolling deploy, `depends_on`), và dùng liveness cho việc khởi động lại. Nếu cần đổi, bỏ `redis` khỏi `management.endpoint.health.group.readiness.include`.

**Sau khi nâng phiên bản ứng dụng hoặc Spring Security:** session lưu bằng JDK serialization, nên class đổi hình thì session cũ không đọc được. `TolerantSessionSerializer` coi nó là chưa đăng nhập (một dòng `WARN` không kèm stack trace) và người dùng đăng nhập lại; không có request nào lỗi.

## 6. Proxy và mạng

| Việc | Yêu cầu |
|---|---|
| Cổng 8080 (REST) | Chỉ Nginx tới được. Không publish ra ngoài |
| Cổng 8081 (actuator: health, `/actuator/prometheus`) | Chỉ mạng giám sát. Không đi qua Nginx. Ứng dụng nghe trên mọi địa chỉ (`*:8081`), nên giới hạn bằng mạng, không bằng ứng dụng |
| Cổng 8000 (dashboard JobRunr, chỉ `worker`) | Chỉ mạng nội bộ của người vận hành. Ứng dụng nghe trên mọi địa chỉ (`*:8000`), có basic auth (không có thông tin đăng nhập thì `401`). Ở máy dev, `application-local.yml` đặt `admin`/`admin`: máy dev trong mạng chung thì ai cùng mạng cũng vào được |
| `server.tomcat.remoteip.internal-proxies` | **Thu hẹp** còn địa chỉ của Nginx. Mặc định của Tomcat tin cả loopback lẫn mọi dải mạng private. Chỉ proxy được khai ở đây mới được thay địa chỉ khách và scheme bằng `X-Forwarded-For`/`X-Forwarded-Proto` |
| `X-Forwarded-For` | Địa chỉ cuối cùng không thuộc `internal-proxies` được coi là địa chỉ khách. Đứng sau Cloudflare mà Nginx không khôi phục địa chỉ thật của khách (module `real_ip` với dải IP Cloudflare) thì ứng dụng thấy địa chỉ của Cloudflare, và rate limit tính theo địa chỉ đó cho mọi khách. Cách cấu hình Nginx thuộc task triển khai; đây là điều backend cần ở đó |
| `X-Forwarded-Proto: https` | Nginx phải gửi. Thiếu thì cookie `XSRF-TOKEN` không có `Secure` (đã kiểm: có header từ proxy tin cậy thì cookie có `Secure`, không có thì không). Cookie `OKS_SESSION` luôn `Secure` ở `prod` |
| `X-OKS-Internal-Key` | **Nginx phải xóa header này khỏi mọi request từ bên ngoài:** `proxy_set_header X-OKS-Internal-Key "";` ở mọi `location` chuyển tới `api` hoặc Next.js (`location` có `proxy_set_header` riêng thì không kế thừa dòng ở cấp trên). Chỉ Next.js, gọi thẳng `api` trong mạng nội bộ, được gửi header này. Không ghi header vào access log |
| `/internal/*` của Next.js | **Không mở ra ngoài:** Nginx trả `404` cho mọi đường dẫn bắt đầu bằng `/internal/`, không chuyển tới Next.js. Chỉ `worker`, gọi thẳng từng instance trong mạng nội bộ, dùng `/internal/revalidate`. Key là lớp bảo vệ thứ hai, không thay cho việc chặn này |
| `imgproxy` (cổng 8080 của container) | **Không mở ra ngoài, không đi qua Nginx.** Chỉ `worker` tới được, và nó chỉ cần tới kho ảnh. Đặt `IMGPROXY_SECRET`, thiếu thì ai tới được cũng dùng được |
| Kho ảnh | Chỉ bucket ảnh công khai, qua tên miền ảnh; bucket ảnh gốc không bao giờ. Khách tải ảnh từ CDN, không qua Nginx |
| `worker` đi ra internet | HTTPS tới các host trong `OKS_MEDIA_ALLOWED_HOSTS` và tới kho ảnh |
| Nén response (Nginx `gzip`, Cloudflare) | **Tắt cho `/api/v1/admin/**`.** Nén biến ETag mạnh thành `W/"…"`, khiến `If-Match` bị từ chối với `412` |
| Kích thước body | `client_max_body_size 2m;` cho `/api/`. Ứng dụng nhận tới 2 MB, còn mặc định của Nginx là 1 MB: sản phẩm có mô tả dài sẽ bị Nginx từ chối bằng `413` dạng HTML |
| Cache của Cloudflare | Bypass cho `/api/*` và `/admin/*` (technical-design mục 7.6, 8) |
| `Cache-Control` của trang storefront | **Bắt buộc trước khi mở công khai:** Nginx viết lại header này, xem [cuối mục](#cache-control-của-trang-storefront) |
| Giới hạn tốc độ cho storefront | **Bắt buộc trước khi mở công khai:** `limit_req` theo địa chỉ khách thật. Mỗi slug lạ là một lần dựng trang, một lần gọi `api` và một mục trong cache; khoảng 60 địa chỉ lạ mỗi giây là đủ chiếm hết một instance. Số trang vượt quá của một danh mục có thật cũng vậy (`?page=` tới 9999, nhân ba thứ tự), nên **không miễn `limit_req` cho slug đã biết** |
| Header bảo mật của storefront | `X-Content-Type-Options: nosniff` và `Content-Security-Policy: frame-ancestors 'self'`. **Bắt buộc trước khi có biểu mẫu báo giá** (trang khác nhúng biểu mẫu vào khung để lừa khách bấm). Có sẵn trong cùng cấu hình đó |

**Rate limit cho lời gọi của Next.js (đã quyết ngày 24/12/2026).** Nhóm `public-read` (300 / phút, khóa theo địa chỉ khách) tính mọi `GET /api/v1/**`, còn Next.js render cho mọi khách từ một hoặc hai địa chỉ container. Vì vậy Next.js gửi `OKS_INTERNAL_KEY` trong header `X-OKS-Internal-Key`, và request có key đúng không bị tính vào nhóm này (chỉ nhóm này: đăng nhập, tìm kiếm, biểu mẫu và admin vẫn bị tính).
- Key sai hoặc thiếu ở một trong hai phía **không gây lỗi ngay**: request vẫn chạy và bị tính như của một khách, nên storefront chỉ hỏng (`429`) khi có nhiều trang chưa cache. Dấu hiệu: response cho Next.js có header `RateLimit`, hoặc counter `oks.ratelimit.rejected` với `group=public-read` tăng.
- Đổi key: đặt giá trị mới cho cả hai phía rồi khởi động lại. Trong lúc hai phía lệch nhau, lời gọi của Next.js bị tính như thường.

### Cache-Control của trang storefront

Next.js trả `s-maxage=3600, stale-while-revalidate=31532400`, không có `max-age`. Trình duyệt bỏ qua `s-maxage`, nên tự quyết định giữ bao lâu. Hai lỗi, đã thấy bằng trình duyệt thật ngày 24/12/2026:

- **Chromium giữ `308` vô thời hạn.** Đổi slug A thành B rồi đổi lại A: khách đã mở A trong lúc đó gặp `ERR_TOO_MANY_REDIRECTS`.
- **Firefox hiện trang cũ một lần** cho khách quay lại sau khi sản phẩm đã sửa, tới gần một năm sau.

Purge Cloudflare không chữa được, vì bản cũ nằm trong máy khách. Cấu hình sửa cả hai:

```nginx
# Trong http { }
map $upstream_http_cache_control $page_cc {
  default                  $upstream_http_cache_control;
  "~^s-maxage=(?<ttl>\d+)" "public, max-age=0, s-maxage=$ttl";
}

# Trong server { } của storefront
location /internal/ {
  return 404;
}

location / {
  proxy_pass http://storefront;   # upstream gồm các instance Next.js
  proxy_set_header Host $host;
  proxy_set_header X-OKS-Internal-Key "";

  proxy_hide_header Cache-Control;
  add_header Cache-Control $page_cc always;
  add_header X-Content-Type-Options nosniff always;
  add_header Content-Security-Policy "frame-ancestors 'self'" always;
}
```

- `max-age=0`: trình duyệt hỏi lại mỗi lần, và nhận `304` khi trang chưa đổi. `s-maxage` giữ nguyên thời hạn của Next.js cho Cloudflare.
- `always`: thiếu thì Nginx không thêm header vào `404` và `500`, mà `proxy_hide_header` đã xóa header gốc.
- `location` nào có `add_header` riêng thì **không kế thừa** `add_header` ở cấp trên. Mọi header đặt ở `server { }`, gồm cả HSTS (`Strict-Transport-Security`), phải chép lại vào `location /`, nếu không header đó mất ở mọi trang mà không có lỗi nào. `location` mới cũng vậy: chép đủ các dòng `add_header`.
- Không hạ `expireTime` trong `next.config.ts` để thay cho việc này: trang quá hạn sẽ trả `500` khi backend ngừng, thay vì hiện bản cũ.
- Cloudflare: đặt *Browser Cache TTL* là *Respect Existing Headers*. Theo tài liệu, giá trị lớn hơn `max-age` của mình sẽ được dùng thay cho nó, và hai lỗi trên trở lại.

Đã thử với nginx 1.30.9 trước bản production của storefront:

| Request | Next.js trả | Khách nhận |
|---|---|---|
| Trang, `404` của slug lạ, `308` của slug cũ, `304`; cả HTML lẫn RSC | `s-maxage=3600, stale-while-revalidate=31532400` | `public, max-age=0, s-maxage=3600` |
| Trang thiếu sản phẩm liên quan | `s-maxage=60, stale-while-revalidate=31535940` | `public, max-age=0, s-maxage=60` |
| `/_next/static/*` | `public, max-age=31536000, immutable` | giữ nguyên |
| `500`, `404` của đường dẫn không có route | `private, no-cache, no-store, ...` | giữ nguyên |
| Response không có `Cache-Control` | không có | không có |

Kiểm lại sau khi triển khai, qua địa chỉ khách dùng: `curl -sI https://<site>/<slug>` phải có `max-age=0` và, khi đã bật HSTS, `Strict-Transport-Security`; một file `/_next/static/` phải còn `immutable`.

## 7. Mô hình đe dọa (tóm tắt)

| # | Rủi ro | Đã có | Việc của hạ tầng hoặc việc còn lại |
|---|---|---|---|
| R1 | **Session là object Java serialize (JDK) trong Valkey.** Ai ghi được vào Valkey thì có thể làm ứng dụng giải mã một object độc hại: chạy mã trên `api` | Chỉ ứng dụng ghi session; `OksPrincipal` chỉ giữ UUID người dùng | **Bắt buộc:** Valkey trong mạng riêng, có xác thực, không publish cổng (mục 5). **Chưa làm:** bộ lọc giải mã (`jdk.serialFilter` / `ObjectInputFilter`) chỉ cho phép các class của session; cần thiết kế và kiểm bằng test trước khi bật, vì một danh sách thiếu sẽ làm hỏng mọi đăng nhập. Nên làm trước khi đưa admin ra internet |
| R2 | Đoán mật khẩu | Argon2id (OWASP tối thiểu), khóa theo cặp và theo email, rate limit `login` 20 / 15 phút / IP (nhóm rate limit, khác với bộ đếm lần sai 10 / 30 phút), đếm nguyên tử bằng một script Lua nên request đến cùng lúc không vượt hạn mức, người dùng không tồn tại vẫn tốn một lần băm | Hai địa chỉ IP làm khóa được một tài khoản (mục 4) |
| R3 | CSRF | `csrf.spa()`: cookie `XSRF-TOKEN` và header `X-XSRF-TOKEN` ở mọi request ghi (kể cả đăng nhập); `SameSite=Lax`; không bật CORS | Nginx gửi `X-Forwarded-Proto` (mục 6) |
| R4 | Cố định session, dùng lại session sau đổi mật khẩu | Đăng nhập đổi id session và token CSRF; đổi mật khẩu hủy mọi session khác và cấp lại id cho session hiện tại | Chưa có: hủy mọi session khi tài khoản bị khóa hoặc đổi vai trò (thuộc task quản lý người dùng; công cụ có sẵn: `SessionRevoker.revokeAllExcept(user, null)`) |
| R5 | Giả mạo địa chỉ khách, hoặc dùng key nội bộ, để né rate limit | Chỉ tin `X-Forwarded-For` từ proxy khai báo; IPv6 gộp theo /64. Key nội bộ so khớp theo thời gian cố định, chỉ miễn nhóm `public-read`, không mở quyền nào | Thu hẹp `internal-proxies`; Nginx xóa `X-OKS-Internal-Key` (mục 6). Lộ key thì đổi `OKS_INTERNAL_KEY` ở `api` và Next.js |
| R6 | Lộ thông tin trong lỗi | Lỗi RFC 9457 có nội dung chung cho `5xx`; stack trace chỉ trong log; `detail` không lặp giá trị client gửi | Log có thể chứa email người dùng (nhật ký audit cũng vậy): giới hạn quyền đọc log |
| R7 | Tài khoản ứng dụng bị chiếm qua lỗi SQL | `oks_app` chỉ có DML; `identity.audit_log` chỉ thêm, không sửa hay xóa được bằng `oks_app` | Mật khẩu `oks_migrator` chỉ đưa cho bước `migrate` |
| R8 | Dashboard JobRunr và actuator lộ ra ngoài | Basic auth cho dashboard; actuator chỉ `health`, `info`, `prometheus` | Giữ cổng 8000, 8081 ngoài internet (mục 6) |
| R9 | Hàng loạt đăng nhập từ nhiều IP làm cạn bộ nhớ hoặc CPU do Argon2 | Mỗi lần băm 19 MiB; số lần băm đồng thời bị chặn (semaphore theo số CPU) | Khi bị tấn công kiểu này, các request đăng nhập xếp hàng chờ. Chưa có số đo tải |
| R10 | Thiếu dấu vết | Đăng nhập thành công/thất bại (kèm lý do: `wrong-password`, `unknown-user`, `disabled`, `throttled` là lần bị chặn vì thử quá nhiều, `malformed-email` là địa chỉ không phải email), đăng xuất, đổi mật khẩu, tạo admin đầu tiên đều có dòng audit trong cùng transaction. Giá trị ghi cho địa chỉ sai định dạng bị cắt còn 64 ký tự, bỏ ký tự điều khiển, và không bao giờ là mật khẩu vừa gửi | Số dòng bị chặn bởi rate limit `login` (20 lần / 15 phút / IP). Một địa chỉ sai định dạng vẫn có thể là mật khẩu gõ nhầm vào ô email: 64 ký tự đầu của nó nằm trong audit log (quyền đọc log và bảng audit cần được giới hạn). Khi PostgreSQL ngừng, lần bị chặn hay sai định dạng cũng trả `500` như mọi lần đăng nhập thất bại khác |

## 8. Việc nền (JobRunr)

- Chỉ `worker` chạy job. `api` chỉ tạo job, trong cùng transaction với dữ liệu nghiệp vụ (commit thì có job, rollback thì không).
- Muốn chạy được job phải có ít nhất một `worker` đang chạy. Tiến trình chỉ có `api` thì job nằm trong hàng đợi.
- Job định kỳ đăng ký ở `worker` (`platform.idempotency-cleanup` dọn `idempotency_keys` hết hạn mỗi giờ; `media.process-pictures` xử lý ảnh mỗi 5 phút, [mục 13](#13-ảnh-sản-phẩm)). Chạy theo giờ Việt Nam (`Asia/Ho_Chi_Minh`) dù container chạy giờ UTC.
- **Hai `worker` cùng khởi động ở lần đầu tiên có một job định kỳ mới** thì có thể đụng nhau khi đăng ký lịch, và một `worker` dừng khởi động. Khởi động lại nó là xong; lịch đã có thì không bị nữa.
- **Xóa hoặc đổi tên một job định kỳ trong code không xóa lịch cũ** trong bảng JobRunr: lịch cũ vẫn kích hoạt rồi lỗi vì thiếu handler. Xóa lịch đó ở dashboard (mục Recurring Jobs) hoặc bằng `BackgroundJob.deleteRecurringJob(id)` trong một bản vá.
- Handler phải idempotent: JobRunr thử lại tối đa 10 lần với backoff tăng dần rồi chuyển job vào trạng thái lỗi để xử lý tay.
- JobRunr coi một `worker` đã chết khi nó không báo hiệu trong 20 giây (4 lần khoảng hỏi 5 giây), và job đang chạy ở đó được `worker` khác chạy lại. `worker` bị treo quá 20 giây (GC dài, máy bị tạm dừng) rồi chạy tiếp thì một job có thể chạy hai lần cùng lúc: thêm một lý do để handler phải idempotent.
- `worker` hỏi database 5 giây một lần xem có job mới không (`poll-interval-in-seconds`, mức thấp nhất JobRunr cho phép), nên job bắt đầu chậm nhất khoảng 5 giây sau khi được tạo nếu còn chỗ chạy.
- Nâng JobRunr: sinh lại script DDL và đặt phần mới vào một migration **mới** (xem [README backend, mục Việc nền](../apps/backend/README.md#việc-nền-jobrunr)).

### Nhập danh mục và sản phẩm từ file

Đặt `OKS_CATALOG_FILE` cho **một** `worker` rồi khởi động nó. Log có hai dòng tổng kết `Imported ...`, và một dòng `WARN` cho mỗi bản ghi bị từ chối.

- **Gỡ `OKS_CATALOG_FILE` ngay khi nhập xong.** Còn biến này thì mỗi lần `worker` khởi động đều nhập lại, và **ghi đè mọi thứ admin đã sửa** ở các sản phẩm có trong file.
- **Trong lúc nhập, `worker` đó chưa chạy job nào**, kể cả làm mới trang: JobRunr chỉ khởi động sau khi nhập xong. Nếu đó là `worker` duy nhất thì sửa đổi của admin trong lúc này chưa hiện ra trang; job được giữ lại và chạy sau.
- **File hỏng làm `worker` không khởi động**, nên cũng không có job nào chạy. Sửa file, hoặc gỡ `OKS_CATALOG_FILE`, rồi khởi động lại. Bản ghi hỏng thì chỉ bị từ chối, `worker` vẫn chạy.
- Lô 50 sản phẩm gặp deadlock hoặc chờ quá lâu được chạy lại một lần (`WARN ... is taken again`); lần hai vẫn lỗi thì `worker` dừng khởi động, các lô trước đã được lưu.
- Cả file nằm trong bộ nhớ của `worker` suốt lúc nhập. File xuất thật lớn hơn dữ liệu dev nhiều: thử trước ở staging với đúng giới hạn bộ nhớ của container.
- **File xuất thật từ Sapo phải nhập vào database mới.** Dữ liệu dev dùng slug làm mã nguồn, còn file thật dùng mã của Sapo, nên trên cùng một database các bản ghi sẽ bị từ chối vì trùng slug.
- Nhập lại đúng file cũ thì không ghi gì. Đã kiểm với 66 sản phẩm: số bản ghi, `revision` và số job giữ nguyên.
- Định dạng file và quy tắc: [README backend](../apps/backend/README.md#nhập-danh-mục-và-sản-phẩm-từ-file).

### Làm mới trang sau khi sửa sản phẩm

Mỗi lần sửa hoặc nhập sản phẩm, danh mục tạo job `RefreshPagesJob` trong cùng transaction. Nhập hàng loạt gom tối đa 100 tag mỗi job. `worker` chạy từng job theo đúng thứ tự:

1. `POST /internal/revalidate` tới **mọi** instance storefront. Một instance không trả `204` thì job lỗi và chạy lại sau; các instance khác vẫn được làm mới, và Cloudflare chưa bị đụng tới.
2. Gọi lại từng trang trên từng instance. Lỗi ở bước này chỉ ghi một dòng `WARN` cho mỗi instance (`... pages were not warmed up on ...`): khách kế tiếp chờ trang dựng lại, không ai thấy bản cũ. Phần còn lại của một instance bị bỏ qua sau ba trang liên tiếp không có trả lời hoặc trả `5xx`, hoặc khi đã hết `oks.delivery.warm-up-limit` (mặc định 30 giây cho **mỗi** instance; đổi bằng biến `OKS_DELIVERY_WARMUPLIMIT`, ví dụ `60s`). Request đang chạy lúc hết giờ vẫn được chờ, thêm tối đa khoảng 10 giây. Dòng `WARN` ghi số trang chưa gọi.
3. Purge các URL đó ở Cloudflare (tối đa 100 URL mỗi request), nếu đã cấu hình. Bước này chờ bước 2 ở mọi instance. Cloudflare từ chối hoặc giới hạn (`429`) thì job lỗi và chạy lại cả ba bước; chạy lại không gây hại.

**Trang nào được làm mới:** luôn có trang của sản phẩm vừa sửa. Các trang khác trong danh mục chỉ được làm mới khi khối sản phẩm liên quan của chúng phải đổi: sản phẩm được đăng, ẩn hoặc chuyển danh mục (cả danh mục cũ và mới), đổi tên, slug, thương hiệu, ảnh đầu, hoặc SKU và giá của biến thể đầu. Đổi tên hay chuyển chỗ một danh mục chỉ làm mới các trang **sản phẩm** có danh mục đó trên breadcrumb.

**Trang danh sách:** trang đầu của mỗi danh mục bị ảnh hưởng (kể cả cấp cha) được gọi lại và purge, thêm `/collections/all` nếu sản phẩm được đăng, ẩn, đổi thẻ hoặc đổi danh mục (trang này hiện số sản phẩm của các danh mục cấp một). Sửa thứ khác, như mô tả, thì không trang danh sách nào bị đụng tới. Một lần sửa hoặc một lô nhập 50 sản phẩm chỉ gọi mỗi trang này một lần, ở job cuối cùng có tag của nó. Thêm hoặc sửa một danh mục thì gọi lại và purge trang đầu của **mọi** danh mục và `/collections/all`. Đổi tên, slug hay chỗ của một danh mục có sản phẩm thì sản phẩm trong đó cũng đổi, nên trang của các danh mục liên quan được gọi hai lần: trong job của danh mục và trong job của sản phẩm. Thừa nhưng vô hại. Trang 2 trở đi và các thứ tự khác mới ngay ở Next.js, nhưng ở Cloudflare có thể cũ tối đa 1 giờ.

**Bao lâu thì trang đổi:** `worker` hỏi hàng đợi 5 giây một lần, nên mất 0 đến 5 giây cộng thời gian chạy job. Đo ngày 24/12/2026 ở máy dev, từ lúc `PUT` trả lời tới lúc trang có nội dung mới, 10 lần: trung vị 2,96 giây, chậm nhất 4,96 giây. Đo ngày 25/12/2026 với trang danh mục (đổi tên, ẩn, đăng, chuyển danh mục; tính tới khi mọi trang liên quan đều đúng, kể cả số sản phẩm cạnh các danh mục), 40 lần. Tiêu chí 4 của [spec trang danh mục](superpowers/specs/2026-12-25-category-page-slice-design.md#9-tiêu-chí-hoàn-thành) chưa đạt trọn: 39 trên 40 lần trong 5 giây, trung vị 2,61 giây, chậm nhất 5,04 giây. Vì chờ hàng đợi đã tới 5 giây nên có lần vượt 5 giây một chút. Hàng đợi dài hoặc nhiều instance thì lâu hơn.

**Đổi tên, slug hay chỗ của một danh mục lớn** dựng lại mọi sản phẩm trong nhánh trong một transaction. Khách không phải chờ. Admin lưu sản phẩm trong lúc đó thì chờ, quá 5 giây nhận `503` và phải lưu lại. Vì vậy với nhánh hàng nghìn sản phẩm, làm vào lúc không ai sửa. Đo ngày 25/12/2026 ở máy dev, chuyển một nhánh sang danh mục khác:

| Sản phẩm trong nhánh | Các thao tác ghi phải chờ | Job làm mới | Mọi trang mới sau |
|---|---|---|---|
| 640 | 2,2 giây | 15 | 14 giây |
| 10.000 | 8,4 giây | 206 | 168 giây |

Mỗi lần sửa còn ghi vào `identity.audit_log` cả nội dung trước và sau, gồm hai bản mô tả đầy đủ. Mô tả có thể dài tới 200.000 ký tự nên bảng lớn nhanh. **Phải chốt quy tắc lưu giữ (giữ bao lâu, ai xóa) trước khi chạy thật.** `oks_app` không có quyền xóa ở bảng này, nên việc xóa phải chạy bằng `oks_migrator`.

Ở máy dev, chưa đặt `OKS_STOREFRONT_ORIGINS` thì `worker` bỏ qua job và ghi một dòng `No storefront to refresh ...`.

**Dấu hiệu job lỗi:** khách vẫn thấy nội dung cũ sau khi sửa (tối đa 1 giờ, là hạn dự phòng của trang).

**Phải có cảnh báo khi `RefreshPagesJob` lỗi.** Chỉ cần một instance storefront trong `OKS_STOREFRONT_ORIGINS` ngừng là bước 1 lỗi ở mọi job, nên **không URL nào được purge ở Cloudflare**, kể cả khi các instance khác vẫn chạy tốt. Không có cảnh báo thì chỉ biết khi có người thấy nội dung cũ. Chưa có cảnh báo này; nó thuộc phần giám sát của task triển khai.

**Xem và chạy lại job lỗi:**

1. Mở dashboard JobRunr của `worker` (cổng 8000, mục 6), vào *Jobs*. Job đang chờ thử lại nằm ở *Scheduled*; đã hết 10 lần thử thì nằm ở *Failed*.
2. Mở job `RefreshPagesJob`. Tham số cho biết tag, slug và đường dẫn không có slug (`paths`); lỗi cho biết instance nào hoặc Cloudflare, kèm mã trạng thái. Key, token và nội dung trả lời không bao giờ có ở đây.
3. Sửa nguyên nhân theo bảng, rồi bấm *Requeue*.

| Lỗi | Nguyên nhân thường gặp |
|---|---|
| `<địa chỉ>: no answer (...)` | Instance ngừng, hoặc `OKS_STOREFRONT_ORIGINS` còn địa chỉ của instance đã bỏ |
| `<địa chỉ>: status 401` | `OKS_REVALIDATE_KEY` của `worker` và Next.js khác nhau |
| `<địa chỉ>: status 400` | Storefront cũ hơn `worker`, không biết một tag. Thay storefront |
| `<địa chỉ>: status 200`, `307`, `404` | Địa chỉ không trỏ thẳng vào Next.js |
| `Cloudflare ... status 429` | Vượt hạn mức; job tự thử lại. Hạn mức chung của API Cloudflare là 1.200 request mỗi 5 phút, vượt thì bị chặn 5 phút |
| `Cloudflare ... status 401`, `403` | Token sai, hết hạn hoặc thiếu quyền *Cache Purge* |

Đổi key: đặt giá trị mới cho cả hai phía rồi khởi động lại. Trong lúc hai phía lệch nhau, job lỗi `401` rồi tự chạy lại.

### Dựng lại mọi trang sản phẩm

Trang sản phẩm lưu sẵn trong `catalog.product_page_view`, và chỉ được dựng lại khi sản phẩm hay ảnh của nó đổi. Phải dựng lại tất cả khi:

- bản mới đổi cấu trúc trang (`ProductPageView`, `ProductCardView`), như lần đưa ảnh về kho riêng;
- bản mới là bản đầu tiên có danh sách theo danh mục (`catalog.category_products`): migration đã điền sẵn, nhưng instance cũ chạy tiếp lúc deploy không ghi bảng này;
- `OKS_MEDIA_PUBLIC_BASE_URL` đổi;
- đã quay về bản cũ rồi deploy lại bản mới: bản cũ ghi trang theo cấu trúc cũ trong lúc nó chạy.

Cách làm:

1. **Chờ instance cũ cuối cùng dừng**, cả `api` lẫn `worker`. Instance cũ còn chạy có thể ghi đè trang vừa dựng bằng cấu trúc cũ.
2. Đặt `OKS_REBUILD_PAGES=true` cho một `worker` rồi khởi động lại nó. Nó tạo một `RebuildPagesJob`, đi qua mọi sản phẩm, mỗi 100 sản phẩm một transaction. Bản nháp không có trang, nhưng ảnh của nó cũng được ghi nhận để tải về.
3. Xong khi log có dòng `The pages and pictures of <số> products, drafts included, are up to date`. Trang nào đổi thì tự được làm mới ở storefront và Cloudflare; trang không đổi thì để yên.
4. Gỡ `OKS_REBUILD_PAGES`. Để lại thì mỗi lần khởi động đều chạy lại, vô hại nhưng tốn công.

Với khoảng 100.000 sản phẩm, ngay sau khi mọi trang được ghi lại, danh sách `/collections/all` có thể mất hơn 50 ms tới khi autovacuum chạy xong. Trang đã cache không bị ảnh hưởng. Cửa hàng có khoảng 640 sản phẩm nên hiện chưa phải để ý.

Sản phẩm không dựng được có một dòng `ERROR` kèm id; các sản phẩm khác vẫn xong, và job báo lỗi rồi tự chạy lại.

**Cloudflare: chưa thử với dịch vụ thật.** Phần purge được viết theo tài liệu ([API](https://developers.cloudflare.com/api/resources/cache/methods/purge/), [hạn mức](https://developers.cloudflare.com/cache/how-to/purge-cache/), [purge theo URL](https://developers.cloudflare.com/cache/how-to/purge-cache/purge-by-single-file/), đọc ngày 24/12/2026) và chỉ được test với server giả. Khi bật lần đầu, phải kiểm:

- Mở một trang hai lần để có `CF-Cache-Status: HIT`, sửa sản phẩm, đợi job xong: lần mở kế tiếp phải là `MISS` với nội dung mới. Cloudflare báo thành công cả khi không xóa được gì, nên job thành công chưa đủ để kết luận.
- Cache Rule cho HTML dùng thời hạn trong `Cache-Control` của origin, không đặt *Edge TTL* riêng. Theo tài liệu, Edge TTL của rule được dùng thay cho `s-maxage`, nên trang thiếu dữ liệu (60 giây) hay trang `404` sẽ nằm lại Cloudflare suốt thời hạn của rule.
- Cache Rule cho HTML không được chỉ khớp method `GET`: theo tài liệu, rule như vậy không khớp với purge. Dùng `(http.request.method eq "GET" or http.request.method eq "PURGE")` hoặc không xét method.
- Chỉ đúng URL `https://<site>/<slug>` và `https://<site>/collections/all` bị purge. Bản có query string là mục cache khác. Cache Rule phải bỏ qua cache khi query có gì khác ngoài `page` và `sort` (`?utm_source=...`, `?_rsc=...` của Next.js), nếu không chúng cũ tới khi hết hạn. Trang danh sách có `?page=` hay `?sort=` thì được cache, và chấp nhận cũ tối đa 1 giờ.
- Cloudflare không phục vụ bản quá hạn. Theo [tài liệu](https://developers.cloudflare.com/cache/concepts/cache-control/) (đọc ngày 24/12/2026, **chưa thử**), `s-maxage` có cả nghĩa của `proxy-revalidate`: hết 1 giờ thì phải hỏi lại Next.js, `stale-while-revalidate` không có tác dụng, và `stale-if-error` tắt. Vì vậy khi mọi instance storefront ngừng, khách thấy lỗi ở những trang đã hết hạn tại Cloudflare. Kiểm bằng một trang ít người xem sau hơn 1 giờ: `CF-Cache-Status` phải là `EXPIRED`, `REVALIDATED` hoặc `MISS`, không phải `STALE` hay `UPDATING`.

## 9. Image và JVM

- Image `eclipse-temurin:25-jre`, chạy bằng user `app` (uid 999), có AOT cache của JVM tại `/app/app.aot` (khởi động nhanh hơn khoảng 39%, số đo ở README backend).
- **`JAVA_TOOL_OPTIONS` đặt ở lúc chạy sẽ thay cả chuỗi của image**. Phải giữ `-XX:AOTCache=/app/app.aot` (và các cờ heap `-XX:MaxRAMPercentage=75`, dừng khi hết bộ nhớ) trong giá trị mới. Thiếu cờ cache thì JVM vẫn chạy bình thường nhưng chậm hơn, không báo lỗi gì.
- Cache chỉ đúng với đúng các jar, đường dẫn và JVM đã dùng khi build. Image mới tự có cache mới, không cần làm gì thêm.
- **Build image phụ thuộc ngày build:** stage chạy có `apt-get upgrade` (không cài gói mới), nên cùng một commit build ở hai ngày khác nhau có thể có gói hệ điều hành khác phiên bản; base vẫn là digest đã ghim. `ARG PACKAGE_UPGRADE_STAMP` (CI truyền ngày UTC) làm layer đó không bị cache giữ cũ. Cần tái hiện đúng một image thì dùng chính image đã đẩy lên GHCR (tag theo commit), đừng build lại.
- `spring-boot-docker-compose` (tự bật compose khi dev) không nằm trong jar đóng gói; chỉ có ở lúc dev.

## 10. CI và cài đặt GitHub

Ba workflow trong `.github/workflows/`:

| Workflow | Job | Chạy khi đụng tới | Làm gì |
|---|---|---|---|
| `backend` | `verify` | `apps/backend/**`, `apps/packages/api-client/openapi.json`, `infra/**`, chính workflow | `./mvnw -B verify`: format, NullAway, mọi test, kiến trúc, độ phủ, hợp đồng OpenAPI; upload báo cáo và jar |
| `backend` | `image` | như trên | Build image từ đúng jar vừa qua `verify`, quét Trivy (fail khi có lỗ hổng HIGH/CRITICAL đã có bản vá, trừ 5 lỗ hổng của `/usr/bin/pebble` có hạn đến 05/01/2027, xem bên dưới); trên `main` mới đẩy image lên `ghcr.io/<chủ>/<repo>/backend:<commit sha>` |
| `api-client` | `check` | `apps/packages/**`, `package.json`, `pnpm-*.yaml`, `.nvmrc`, chính workflow | `pnpm install --frozen-lockfile`, sinh client, typecheck, kiểm file sinh ra không lệch bản đã commit, chạy test của client |
| `storefront` | `storefront-check` | `apps/storefront/**`, `apps/packages/**`, `docs/baseline/url-inventory.csv`, `tools/seed/catalog-dev.json`, `package.json`, `pnpm-*.yaml`, `.nvmrc`, chính workflow | typecheck, lint, Vitest, build không có biến nào, test trên bản production |
| `storefront` | `storefront-browser` | như trên | Playwright, và ngân sách JavaScript 165 KB (`check:bundle`) |
| `storefront` | `storefront-lighthouse` | như trên | LCP ≤ 2,0 s, CLS ≤ 0,05 với API giả và ảnh đã xử lý, ảnh chính 20 KB |

- Không cần repository secret: đăng nhập GHCR dùng `GITHUB_TOKEN` của workflow. Chủ repo chỉ cần bật Actions. Gói image được tạo ở lần đẩy đầu; quyền truy cập và độ hiển thị đặt trong cài đặt gói.
- Mọi action được ghim bằng mã commit đầy đủ, ghi phiên bản trong comment; Dependabot (Maven, npm, GitHub Actions, Docker; hằng tuần) cập nhật cả hai. Dependabot bỏ qua bản major của `typescript` (openapi-typescript 7 cần `typescript ^5`), `@types/node` (theo major của Node trong `.nvmrc`) và `eclipse-temurin` (major của JDK đổi cùng `java.version` và `setup-java`).
- **Branch protection (cài đặt của chủ repo, chưa làm):** tên check là `verify` và `image` (workflow `backend`), `check` (workflow `api-client`), `storefront-check` và `storefront-browser` (workflow `storefront`). **Chưa đặt `storefront-lighthouse` làm bắt buộc** cho tới khi có 10 đến 20 lượt chạy trên GitHub để biết độ dao động. Cả ba workflow có bộ lọc `paths:`, nên PR không đụng tới đường dẫn nào thì **không có check nào được tạo**. Đánh dấu chúng là bắt buộc như hiện tại sẽ chặn vĩnh viễn các PR chỉ sửa tài liệu. Chọn một: không đánh dấu bắt buộc; hoặc thêm một job luôn chạy làm cổng gộp rồi đánh dấu job đó.
- **Cổng Trivy của `image` (R107, đã quyết 22/12/2026):** xanh nhờ hai việc, mô tả ở mục con ngay dưới. Đo ngày 22/12/2026 trên `eclipse-temurin:25-jre` mới nhất: 6 lỗ hổng HIGH ở gói hệ điều hành (glibc `CVE-2026-136270`, `passwd`/`login.defs` `CVE-2026-150246`) do `apt-get upgrade` ở stage chạy xóa, và 5 lỗ hổng HIGH trong thư viện Go của `/usr/bin/pebble` (CVE-2026-97044, 97048, 97049, 97050, 97053; sửa ở Go 1.27.5) do ngoại lệ có hạn bỏ qua. Phần phụ thuộc Java của ứng dụng: 0 lỗ hổng. **Ngoại lệ hết hạn 05/01/2027.**
- Quét theo lịch chưa có: lỗ hổng mới xuất hiện không cần commit mới. Nên thêm job chạy hằng tuần (build lại và quét).
- Test của backend (Testcontainers) kéo `postgres`, `valkey`, `chrislusf/seaweedfs` và `darthsim/imgproxy` từ Docker Hub không đăng nhập. Nếu gặp giới hạn tốc độ thì thêm `docker/login-action` với token Docker Hub (một secret chủ repo phải tạo).

### Cổng Trivy và ngoại lệ pebble

Cổng giữ nguyên như spec 14.1 và 15.8: `severity: HIGH,CRITICAL`, `ignore-unfixed: true`, `exit-code: 1`, hai scanner mặc định. Không đổi gì ở đó.

**Hai việc làm cho cổng xanh:**
1. `apt-get upgrade` ở stage chạy của `apps/backend/Dockerfile` (có `ARG PACKAGE_UPGRADE_STAMP` ngay trước, `backend.yml` truyền ngày UTC): xóa các lỗ hổng gói hệ điều hành có bản vá. Hệ quả: build phụ thuộc ngày build (mục 9).
2. `apps/backend/.trivyignore.yaml`, nối vào bước Trivy bằng đầu vào `trivyignores` của `aquasecurity/trivy-action` (một file `.trivyignore.yaml`, đường dẫn tính từ gốc repo): 5 mục, mỗi mục chỉ cho đúng một CVE ở đúng file `usr/bin/pebble`, kèm `statement` và `expired_at: 2027-01-05`. `pebble` là trình quản lý service của Canonical có sẵn trong base image, không phải gói dpkg (nên `apt` không sửa được), thư viện Go của nó là 1.27.3 và bản sửa là 1.27.5. Đã kiểm trong image: `ENTRYPOINT` là `java -jar`, không script nào gọi `pebble`, thư mục `/var/lib/pebble/default/layers` rỗng (không khai báo service nào), ứng dụng không gọi nó. Không xóa file này khỏi image: đó là quyết định riêng của chủ dự án.

**Sau 05/01/2027 cổng đỏ trở lại, đúng như thiết kế.** Chưa có quét theo lịch (mục trên), nên nó hiện ra ở lần chạy `image` đầu tiên sau ngày đó (PR hoặc push có đụng tới `apps/backend/**`). Khi thấy `image` đỏ với đúng 5 CVE trên ở `usr/bin/pebble`, đó là hạn xem lại đã đến, không phải lỗi chập chờn. Việc phải làm, theo thứ tự (nên làm trước ngày hết hạn một vài ngày):
1. Xem base image đã có bản sửa chưa, không cần build image. Chạy ở bất kỳ máy nào có Docker:
   ```bash
   docker run --rm aquasec/trivy:0.70.0 image --scanners vuln --severity HIGH,CRITICAL --ignore-unfixed eclipse-temurin:25-jre
   ```
   Mục `usr/bin/pebble (gobinary)` không còn trong kết quả (hoặc không còn 5 CVE ở trên) nghĩa là base mới đã có Go từ 1.27.5. Lúc ghi mục này kết quả là 6 lỗ hổng hệ điều hành (do `apt-get upgrade` xóa) và 5 lỗ hổng `pebble`.
2. **Base mới đã sửa:** để Dependabot (docker) đổi tag và digest, hoặc làm tay (`docker pull eclipse-temurin:25-jre`, lấy dòng `Digest:` điền vào cả hai `FROM`). Trong cùng PR xóa `apps/backend/.trivyignore.yaml` và dòng `trivyignores:` ở bước `Scan the image` của `backend.yml`, rồi sửa các chỗ nhắc ngoại lệ (comment ở Dockerfile và `backend.yml`, README backend mục CI, mục này). Cổng chạy lại không còn ngoại lệ nào.
3. **Base mới vẫn chưa sửa:** gia hạn là một commit có chủ đích, không phải việc tự động. Đổi `expired_at` của cả 5 mục sang một ngày mới gần (hai tuần là hợp lý), sửa ngày ở comment của `.trivyignore.yaml` và `backend.yml`, README backend và mục này; ghi lý do trong commit (ví dụ `build(image): extend the pebble Trivy exception to <ngày>`). Nếu thấy phải gia hạn nhiều lần, quay lại hướng đổi base image (distroless hoặc chiseled, thiết kế lại image của task 18 và kiểm lại AOT cache) hoặc xóa `pebble` khỏi image (chủ dự án quyết).
4. Không thêm mục nào khác vào file ignore, không bỏ `ignore-unfixed` hay đổi mức độ, không chạy `apt-get upgrade` ở stage `extract`. CVE khác mới xuất hiện ở `pebble` hoặc nơi khác phải đọc từng cái và quyết riêng, vì file này được viết cho đúng 5 CVE đó.

## 11. Quyết định của chủ dự án

Bảng dưới không còn câu hỏi nào mở. Các điểm của trang danh mục đang làm theo mặc định và chờ chủ dự án xem lại nằm ở [spec trang danh mục, mục 10](superpowers/specs/2026-12-25-category-page-slice-design.md#10-cần-chủ-dự-án). Câu 1 đến 4 quyết ngày 22/12/2026, câu 5 chốt trong spec lát cắt trang sản phẩm ngày 24/12/2026. Tất cả đã vào code.

| # | Câu hỏi | Hiện tại | Đổi bằng |
|---|---|---|---|
| 1 | ~~Độ dài mật khẩu tối thiểu~~ **Đã quyết:** 8 ký tự (NIST SP 800-63B-4 yêu cầu 15 và danh sách mật khẩu hay bị lộ khi mật khẩu là yếu tố duy nhất; chủ dự án chọn 8, không có danh sách chặn) | 8 ký tự, không có danh sách | Một hằng số `PasswordPolicy.MIN_LENGTH` cộng test. Danh sách chặn là phần việc thêm |
| 2 | ~~Ngưỡng khóa đăng nhập~~ **Đã quyết:** 10 lần sai trong 30 phút (ngoại lệ cho IP tin cậy vẫn chưa có; hai IP khóa được một tài khoản, mục 4) | 5 lần theo cặp, 10 lần theo email, 30 phút | `oks.identity.login.*` |
| 3 | ~~Có ghi audit các lần đăng nhập bị chặn và địa chỉ sai định dạng không~~ **Đã quyết:** có (spec 8.6: email đã nhập, không bao giờ mật khẩu) | Ghi với `reason` là `throttled` hoặc `malformed-email`; giá trị sai định dạng bị cắt còn 64 ký tự và bỏ ký tự điều khiển | `Login`, `EnteredAddress` |
| 4 | ~~Base image và Trivy~~ **Đã quyết:** cách (b) và (c) bên dưới | `apt-get upgrade` ở stage chạy; ngoại lệ có hạn cho `pebble` đến 05/01/2027; cổng Trivy không nới | Mục 10, "Cổng Trivy và ngoại lệ pebble" |
| 5 | ~~Rate limit cho lời gọi render phía server của Next.js~~ **Đã quyết (24/12/2026):** key nội bộ, không chuyển tiếp địa chỉ khách (trang ISR dựng một lần cho mọi khách nên không gắn với địa chỉ nào) | Miễn nhóm `public-read` cho request có key đúng | `OKS_INTERNAL_KEY`, mục 6 |

**Câu hỏi 4, đã quyết (22/12/2026): làm (b) và (c).** Bốn cách đã đưa ra:
- (a) Chờ `eclipse-temurin:25-jre` mới rồi chạy lại `image`: không chọn (không biết bao lâu).
- (b) **Đã làm:** `apt-get update && apt-get upgrade` ở stage cuối của Dockerfile, kèm `ARG PACKAGE_UPGRADE_STAMP` làm mất cache (CI truyền ngày UTC): hết 6 lỗ hổng gói hệ điều hành. Cái giá: build không tái hiện được theo thời gian (cùng commit, hai ngày khác nhau có thể khác gói).
- (c) **Đã làm:** `apps/backend/.trivyignore.yaml` có hạn dùng cho 5 lỗ hổng của `pebble`. Cái giá: sau 05/01/2027 cổng đỏ trở lại cho tới khi có người xem lại (mục 10).
- (d) Đổi base image (distroless hoặc chiseled): không chọn; vẫn là hướng khi ngoại lệ phải gia hạn nhiều lần.

## 12. Storefront

Next.js chạy bằng `next start`, đọc mọi dữ liệu từ `api` trong mạng nội bộ. Không có database và không ghi gì ra đĩa.

**Biến môi trường.** Thiếu hoặc sai thì server dừng ngay và nêu tên biến, không in giá trị.

| Biến | Giá trị |
|---|---|
| `OKS_API_BASE_URL` | Địa chỉ `api` trong mạng nội bộ, ví dụ `http://api:8080`. Không đi qua Nginx |
| `OKS_INTERNAL_KEY` | Giống của `api` |
| `OKS_REVALIDATE_KEY` | Giống của `worker`, khác `OKS_INTERNAL_KEY` |
| `SITE_URL` | Địa chỉ khách dùng, `https://...` ở production. Dùng cho canonical và JSON-LD |
| `SITE_ENV` | `staging` hoặc `production`. **Phải có cả lúc build** |

**Trước khi triển khai**

- **Staging và production cần hai bản build.** Header `X-Robots-Tag: noindex` được ghi vào bản build theo `SITE_ENV`. Server từ chối chạy khi `SITE_ENV` lúc chạy không khớp với lúc build.
- **`lib/page-cache.ts` phải có trong image.** Next.js nạp file này lúc chạy, không gộp nó vào bản build. Chưa có Dockerfile cho storefront, và chưa thử `output: "standalone"`.
- **Nginx**, chi tiết ở [mục 6](#6-proxy-và-mạng). Chưa có file cấu hình trong repo; **không mở công khai khi thiếu một trong các việc này:**
  - Viết lại `Cache-Control` ([cấu hình đã thử](#cache-control-của-trang-storefront)).
  - Giới hạn tốc độ theo địa chỉ khách.
  - Xóa `X-OKS-Internal-Key` khỏi request của khách và trả `404` cho `/internal/`.
  - Trước khi có biểu mẫu báo giá: `nosniff` và `frame-ancestors 'self'`.
- **Cảnh báo** khi job làm mới trang lỗi ([mục 8](#làm-mới-trang-sau-khi-sửa-sản-phẩm)).
- **Khai địa chỉ từng instance** trong `OKS_STOREFRONT_ORIGINS` của `worker`. Sót một instance thì instance đó hiện nội dung cũ tới 1 giờ.
- **Trước khi hủy Sapo**, mọi ảnh phải ở trong kho riêng: xem [mục 13](#trước-khi-hủy-sapo).

**Bộ nhớ và tải.** Cache trang tối đa 256 MB, nhưng tiến trình dùng nhiều hơn. Đo ở máy dev 12 nhân ngày 24/12/2026, một instance, 60 giây, 50 kết nối, 10% slug lạ, 20 tag sản phẩm hết hạn mỗi giây:

| | Kết quả |
|---|---|
| Request | 28.943 (482 mỗi giây), không có `5xx` hay `429` |
| Trang đã cache | p50 36 ms, p95 50 ms |
| Trang phải dựng | p50 348 ms, p95 469 ms |
| Bộ nhớ storefront | 373 MB trước, 1.095 MB ngay sau, 681 MB sau 60 giây |
| Bộ nhớ backend (`api` và `worker` chung, `-Xmx768m`) | 817 MB trước, 843 MB sau |

Bảng trên đo khi không đặt giới hạn heap. **Đặt cho mỗi instance, với hai instance trên VPS 8 GB:**

- `NODE_OPTIONS=--max-old-space-size=512`
- Giới hạn bộ nhớ của container: 1,2 GB
- Cache trang 256 MB (`cacheMaxMemorySize`), tạm thời: xem ngay dưới

Số đo để chọn, cùng ngày, với API giả, 637 sản phẩm, 50 kết nối:

| `--max-old-space-size` | Bộ nhớ cao nhất | p95 |
|---|---|---|
| không đặt | 933 MB | 400 ms |
| **512** | 807 MB | 440 ms |
| 384 | 738 MB | 737 ms |

Hai lần đo có tải khác nhau nên không so trực tiếp được với nhau.

**256 MB không chứa đủ cả website.** Cả hai lần đo trên có trước trang danh sách. Đo ngày 25/12/2026 với dữ liệu giả, gồm cả câu trả lời của `api` được giữ cùng trang:

| Loại trang | Mỗi trang | 256 MB chứa được |
|---|---|---|
| Sản phẩm | khoảng 398 KB | 659 trang |
| Danh sách, 24 thẻ có ảnh | khoảng 776 KB | 338 trang |

Riêng 637 sản phẩm đã chiếm khoảng 248 MB; `/collections/all` có 27 trang cho mỗi thứ tự, khoảng 20 MB. Khi bot đọc hết website, trang lâu không ai xem bị bỏ và phải dựng lại cho khách kế tiếp (p50 348 ms ở bảng đầu). Không có gì sai hay lỗi, chỉ chậm hơn.

**Phải đo lại trên VPS trước khi mở công khai**, với dữ liệu và backend thật, và tải gồm cả trang danh mục, trang phân trang và các thứ tự. Trước đó, 256 MB và heap 512 MB chưa phải con số cuối. Đừng tăng cache khi chưa đo: nó nằm trong bộ nhớ của tiến trình, nên phải tăng cùng heap và giới hạn của container.

**Khi backend ngừng**

| Trang | Khách thấy |
|---|---|
| Đã có trong cache, kể cả quá hạn 1 giờ | Trang cũ, bình thường |
| Chưa có trong cache, hoặc vừa bị làm mới | `500` với trang lỗi có số điện thoại, không bị cache |

Khởi động lại storefront lúc backend ngừng thì cache trống, và mọi trang sản phẩm, danh mục trả `500`. Đợi backend chạy lại rồi mới khởi động lại storefront.

## 13. Ảnh sản phẩm

`worker` tải ảnh gốc về bucket riêng, nhờ `imgproxy` tạo các cỡ AVIF và một bản JPEG, rồi đưa lên bucket công khai. Khách tải file tĩnh từ CDN, không chạm tới server của mình. Ảnh chưa xử lý xong hoặc bị từ chối thì trang dùng địa chỉ nguồn, nên không lúc nào trang mất ảnh vì việc này. Thiết kế: [technical-design, mục 7.5](technical-design.md#75-ảnh).

### Chuẩn bị kho ảnh và `imgproxy`

Làm một lần cho mỗi môi trường, trước khi deploy bản có module `media`. Ứng dụng **không** tự tạo bucket. **Chưa thử với R2 thật**: máy dev và test dùng SeaweedFS; các bước dưới đây theo tài liệu Cloudflare đọc ngày 25/12/2026 ([khóa](https://developers.cloudflare.com/r2/api/tokens/), [bucket công khai](https://developers.cloudflare.com/r2/buckets/public-buckets/)).

1. Tạo hai bucket R2, ví dụ `oks-originals` và `oks-pictures`. Bucket mới mặc định là riêng tư. **Bucket ảnh gốc phải giữ riêng tư**: ảnh gốc còn vị trí chụp và thông tin máy ảnh.
2. Gắn tên miền cho bucket ảnh: *Settings* → *Custom Domains* → *Add*. Tên miền phải thuộc một zone trong cùng tài khoản Cloudflare. Không dùng `r2.dev` cho production: bị giới hạn tốc độ và không có cache. Địa chỉ này là `OKS_MEDIA_PUBLIC_BASE_URL`.
3. Tạo hai khóa S3: trang *R2 object storage* → *Overview* → *Account Details* → *Manage* cạnh *API Tokens* → *Create Account API token*. Chọn quyền, rồi giới hạn token ở đúng bucket cần. Secret chỉ hiện một lần, ngay sau khi tạo.

| Khóa | Quyền | Bucket | Đưa cho |
|---|---|---|---|
| của `worker` | *Object Read & Write* | cả hai | `OKS_MEDIA_STORAGE_ACCESS_KEY`, `OKS_MEDIA_STORAGE_SECRET_KEY` |
| của `imgproxy` | *Object Read only* | chỉ ảnh gốc | `AWS_ACCESS_KEY_ID`, `AWS_SECRET_ACCESS_KEY` của container `imgproxy` |

4. `OKS_MEDIA_STORAGE_ENDPOINT` là `https://<account-id>.r2.cloudflarestorage.com`, không kèm tên bucket.
5. Chạy `imgproxy` trong mạng nội bộ, đúng phiên bản và các biến như trong `docker-compose.yml`, đổi địa chỉ, khóa và secret. `OKS_MEDIA_IMGPROXY_URL` của `worker` là địa chỉ của container đó, ví dụ `http://imgproxy:8080`:

| Biến của `imgproxy` | Giá trị |
|---|---|
| `IMGPROXY_USE_S3`, `IMGPROXY_S3_ENDPOINT_USE_PATH_STYLE` | `true` |
| `IMGPROXY_S3_ENDPOINT`, `IMGPROXY_S3_REGION` | như của `worker`; `auto` |
| `IMGPROXY_ALLOWED_SOURCES` | `s3://<bucket-ảnh-gốc>/`, để nó không đọc nơi nào khác |
| `IMGPROXY_MAX_SRC_RESOLUTION` | `50` (triệu điểm ảnh) |
| `IMGPROXY_DOWNLOAD_TIMEOUT`, `IMGPROXY_TIMEOUT` | `15`, `18` (giây). Phải dưới 20 giây, là thời gian `worker` chờ một cỡ ảnh. Mặc định của `imgproxy` là 5 và 10, quá ngắn cho ảnh lớn hay kho ảnh chậm |
| `IMGPROXY_ENABLE_DEBUG_HEADERS` | `true`, **bắt buộc**: `worker` đọc kích thước ảnh từ các header này |
| `IMGPROXY_SECRET` | bằng `OKS_MEDIA_IMGPROXY_SECRET` |

### Lần đầu đưa ảnh về kho riêng

1. Chuẩn bị xong như trên, đặt các biến ở [mục 2](#2-biến-môi-trường-theo-vai-trò), rồi deploy theo [mục 1](#1-thứ-tự-deploy).
2. [Dựng lại mọi trang](#dựng-lại-mọi-trang-sản-phẩm). Lần dựng này ghi nhận địa chỉ của mọi ảnh; chưa làm thì ảnh của sản phẩm cũ không được tải.
3. `worker` tải dần, **tối đa 2 ảnh cùng lúc cho mọi `worker` cộng lại**, để không làm nặng server của Sapo. Ở máy dev, 109 ảnh của dữ liệu mẫu xong trong khoảng 13 giây; ảnh lớn hơn thì lâu hơn.
4. Theo dõi bằng dòng `Pictures: <số> ready, <số> rejected, <số> to be tried again` trong log, và danh sách ảnh lỗi.
5. Kiểm hai bucket với một ảnh đã xong. Lấy `<mã>` và `<rộng>`:

```sql
SELECT hash, widths FROM media.assets LIMIT 1;
```

   - `<OKS_MEDIA_PUBLIC_BASE_URL>/i/<mã>/<rộng>.avif` trả `200` với `Cache-Control: public, max-age=31536000, immutable`.
   - Ảnh gốc phải báo lỗi khi mở không có khóa: `<OKS_MEDIA_STORAGE_ENDPOINT>/<bucket-ảnh-gốc>/<mã>`. Trong *Settings* của bucket đó không được có tên miền riêng, và địa chỉ `r2.dev` phải đang tắt.

### Lịch chạy

- Lưu sản phẩm có ảnh mới thì có ngay một job xử lý ảnh. Ngoài ra lịch `media.process-pictures` chạy mỗi 5 phút, và mỗi `worker` chạy một lượt khi khởi động, để thử lại và làm nốt phần dở.
- Ảnh lỗi tạm thời được thử lại sau 1, 2, 4 phút và cứ thế gấp đôi, tối đa 6 giờ một lần, không bao giờ tự bỏ.
- **`worker` bị dừng đột ngột** (hết bộ nhớ, mất điện) giữ chỗ của ảnh nó đang làm tới 5 phút. Mất cả hai chỗ thì không `worker` nào nhận ảnh mới trong lúc đó, rồi lịch 5 phút chạy tiếp. Vì vậy có thể chờ tới khoảng 10 phút; không ảnh nào bị mất.
- **Kho ảnh hoặc `imgproxy` ngừng:** lượt chạy dừng ở ảnh đầu tiên gặp lỗi (`...; stopped by ...` trong log), lịch thử lại sau. Trang vẫn mở được. Kho ảnh ngừng thì ảnh chưa có trong cache của CDN hay trình duyệt không hiện.
- **Một ảnh luôn làm `imgproxy` quá giờ** trông giống `imgproxy` ngừng, nên lần nào tới lượt nó cũng kết thúc lượt chạy đó. Các ảnh khác được làm ở lượt sau. Dấu hiệu: cùng một địa chỉ trong danh sách ảnh lỗi với lý do `imgproxy: status 503` (quá 18 giây cho cả ảnh), `imgproxy: status 504` (quá 15 giây để lấy ảnh gốc từ kho) hoặc `imgproxy: no answer (...)` (quá 20 giây), trong khi ảnh khác vẫn xong. Thay ảnh đó ở sản phẩm.

### Xem ảnh lỗi và thử lại

`GET /api/v1/admin/picture-problems` (cần đăng nhập và quyền `catalog:read`) liệt kê ảnh bị từ chối và ảnh đã lỗi từ 3 lần, kèm lý do và sản phẩm dùng ảnh, kể cả bản nháp. `rejected: true` là không tự thử lại nữa.

| Lý do | Nghĩa và việc cần làm |
|---|---|
| `The address is not one of an allowed host ...` | Ảnh ở site khác, **cố ý không chép vì có thể vướng bản quyền**. Thay bằng ảnh của OKS. Dữ liệu mẫu có 3 ảnh của `keochinhhang.com`, đã mất ở chính site đó (`404`) |
| `The address it redirects to is not one of an allowed host ...` | Ảnh chuyển hướng ra ngoài danh sách. Thay ảnh |
| `There are more than 3 redirects` | Địa chỉ chuyển hướng vòng quanh. Thay ảnh |
| `The address cannot be read as one`, `The address it redirects to cannot be read as one` | Địa chỉ viết sai. Sửa địa chỉ hoặc thay ảnh |
| `There is no picture at this address (status 404)` | Ảnh đã mất ở nguồn. Thay ảnh |
| `The file is not a JPEG, PNG, WebP or GIF picture`, `The file is larger than 20 MB`, `The picture has more than 50 million pixels`, `The file is damaged, or has too many pixels` | Đổi sang file khác |
| `Failed this time: imgproxy: status 500` | Gần như luôn là file hỏng, dù vẫn được thử lại. Còn trong danh sách này thì thay ảnh |
| `imgproxy: status 503`, `imgproxy: status 504`, `imgproxy: no answer (...)` | Quá giờ hoặc `imgproxy` ngừng, tự thử lại. Chỉ một ảnh bị thì thay ảnh đó; nhiều ảnh thì xem `imgproxy`, và với `504` thì xem cả kho ảnh |
| `Failed this time: ...`, `imgproxy: status ...`, `Object storage: ...` khác | Lỗi tạm thời, tự thử lại. Kéo dài thì xem dịch vụ được nêu tên; `imgproxy: status 403` là sai secret hoặc khóa đọc kho ảnh |
| `The worker stopped before the picture was done` | `worker` bị dừng giữa chừng từ 3 lần trở lên khi làm ảnh này. Xem `worker` có hết bộ nhớ không; nếu luôn là ảnh này thì thay ảnh |
| `Unexpected error (...)` | Lỗi trong code. Tìm dòng `WARN Unexpected error with the picture <địa chỉ>` trong log của `worker` và báo cho dev |

Ảnh của `vesinhkhuon.com` trong dữ liệu mẫu **không có trong danh sách này**: địa chỉ của chúng là `http://`, nên đã bị bỏ khỏi mô tả lúc nhập. Tìm chúng ở dòng `WARN` của lần nhập (`... loses <số> picture(s) that cannot be shown`), có tên sản phẩm và địa chỉ.

Đã sửa nguyên nhân (ví dụ thêm host vào `OKS_MEDIA_ALLOWED_HOSTS`) thì cho chạy lại các ảnh **bị từ chối**: đặt `OKS_RETRY_PICTURES=true` cho một `worker`, khởi động lại, thấy dòng `<số> rejected pictures are tried again` thì gỡ biến. Ảnh lỗi tạm thời không cần việc này. Thay ảnh trong sản phẩm cũng không cần.

**Ảnh đã xong mà trang vẫn dùng địa chỉ cũ:** tìm dòng `ERROR ... pictures could not be announced and are tried again in the next pass`. Phần dựng trang đang lỗi; dòng đó nêu một ảnh và nguyên nhân. Ảnh lỗi được thử lại ở mỗi lượt và thường không cản ảnh khác. Riêng khi có từ 500 ảnh cũ nhất cùng lỗi mãi thì ảnh mới hơn phải chờ tới khi sửa xong; dòng `ERROR` lặp lại ở mỗi lượt.

### Đổi tên miền ảnh

1. Gắn tên miền mới vào bucket ảnh, **giữ tên miền cũ**: trang trong cache và giỏ của khách còn dùng nó.
2. Đổi `OKS_MEDIA_PUBLIC_BASE_URL` ở `api` và `worker`, deploy, rồi [dựng lại mọi trang](#dựng-lại-mọi-trang-sản-phẩm).

Không phải tải hay xử lý lại ảnh nào.

### Trước khi hủy Sapo

Làm theo thứ tự, và chỉ hủy khi mọi mục đều đạt:

1. [Dựng lại mọi trang](#dựng-lại-mọi-trang-sản-phẩm) phải đã chạy xong ít nhất một lần, có dòng log `... drafts included, are up to date`. Chưa chạy thì ảnh của sản phẩm cũ và bản nháp chưa được ghi nhận, và **không có gì báo là thiếu**.
2. Chạy ba câu sau (đã thử trên PostgreSQL 18 với dữ liệu mẫu, cả khi đủ và khi thiếu):

```sql
-- 1. Chỉ được có một dòng, READY. Dòng có status trống là ảnh chưa bao giờ được ghi nhận.
SELECT s.status, count(DISTINCT p.url) AS pictures
FROM catalog.product_pictures p LEFT JOIN media.sources s ON s.url = p.url
WHERE p.url ILIKE 'https://bizweb.dktcdn.net/%'
GROUP BY s.status;

-- 2. Phải trả 0 dòng: ảnh trong bộ ảnh sản phẩm, kể cả bản nháp, chưa được ghi nhận.
SELECT p.slug, p.status, m.url
FROM catalog.product_media m JOIN catalog.products p ON p.id = m.product_id
WHERE m.url ILIKE 'https://bizweb.dktcdn.net/%'
  AND NOT EXISTS (SELECT FROM media.sources s WHERE s.url = m.url);

-- 3. File không phải ảnh còn trỏ về Sapo: tài liệu, và link trong mô tả.
SELECT p.slug, p.status, 'document' AS place, d.url
FROM catalog.product_documents d JOIN catalog.products p ON p.id = d.product_id
WHERE d.url ILIKE '%//bizweb.dktcdn.net/%'
UNION ALL
SELECT p.slug, p.status, 'description', link[1]
FROM catalog.products p,
     regexp_matches(p.description_html, '<a\s[^>]*href="([^"]*//bizweb\.dktcdn\.net/[^"]*)"', 'gi') AS link
ORDER BY 1, 3, 4;
```

3. Câu 1 hoặc 2 còn ảnh chưa xong: xem [ảnh lỗi](#xem-ảnh-lỗi-và-thử-lại), thay ảnh hoặc chờ, rồi chạy lại.
4. **Tài liệu không được chép về.** Kho ảnh chỉ nhận ảnh; PDF và file khác ở Sapo sẽ mất cùng Sapo. Mỗi dòng của câu 3 phải tải file về, đưa lên chỗ khác và sửa địa chỉ trong sản phẩm. Câu 3 không thấy file mà một trang khác hay bài viết trỏ tới.
5. Sao lưu bucket ảnh gốc: sau khi hủy Sapo, đó là bản duy nhất.

Giỏ và danh sách đã lưu từ trước khi có kho ảnh vẫn giữ địa chỉ Sapo trong trình duyệt của khách, tới khi khách thêm lại sản phẩm đó. Hủy Sapo thì các dòng này mất ảnh, còn sản phẩm và số lượng vẫn đúng.

### Cột dễ hiểu nhầm

`media.assets.width` và `height` là kích thước của **bản AVIF rộng nhất** (tối đa 1280 px), không phải của ảnh gốc.
