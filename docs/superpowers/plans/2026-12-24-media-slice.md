# Lát cắt ảnh (`media`) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Trang sản phẩm dùng ảnh nhẹ, nhiều cỡ, nằm trong kho của mình thay cho CDN của Sapo.

**Architecture:** `catalog` gửi địa chỉ nguồn cho `media` khi dựng trang; `media` giữ hàng đợi trong database, `worker` tải, kiểm, lưu gốc, nhờ `imgproxy` tạo các cỡ rồi lưu vào kho công khai. Ảnh xong thì `media` phát event, `catalog` dựng lại đúng các trang dùng ảnh đó, `delivery` làm mới website như hiện nay.

**Tech Stack:** Java 25, Spring Boot 4.2, jOOQ, JobRunr, AWS SDK v2 (S3), imgproxy v4.0.28, SeaweedFS 4.59 (dev, test), Next.js 16, Vitest, Playwright.

**Spec:** [2026-12-24-media-slice-design.md](../specs/2026-12-24-media-slice-design.md)

## Global Constraints

- Comment trong code bằng tiếng Anh, tài liệu bằng tiếng Việt. Commit **không** có dòng ghi nhận Claude (`Co-Authored-By`, `Generated with`).
- Nhánh `feat/media-slice`. Không push, không mở PR. Không sửa hay commit `OKS_NextJS_Components/`.
- Backend theo `apps/backend/README.md`: package mới có `package-info.java` với `@NullMarked` và annotation jMolecules đúng tầng; dùng bảng "Phần dùng chung" trước khi viết helper. Chạy trong `apps/backend`: `MVN=./scripts/mvnw-docker.sh`; cuối task chạy `$MVN verify`, Expected `BUILD SUCCESS`.
- pnpm chạy bằng `scripts/pnpm-docker.sh`, Playwright bằng `scripts/playwright-docker.sh`.
- Không đụng container `oks-preview-*`, không xóa volume `oks-pg-data`. Không dùng cổng 3000, 8080, 8081, 8000 khi tự chạy ứng dụng.
- AVIF rộng 160, 320, 480, 640, 960, 1280 px, không phóng to: ảnh gốc 300 px thì có 160 và 300. JPEG một bản, rộng tối đa 1200 px.
- Địa chỉ `<tên miền ảnh>/i/<mã băm nội dung>/<rộng>.avif`, giữ một năm: `Cache-Control: public, max-age=31536000, immutable`. JPEG: `/i/<mã băm>/<rộng>.jpg`. Mã băm: SHA-256 dạng hex của file gốc.
- Chỉ `https`, chỉ host trong danh sách (ban đầu `bizweb.dktcdn.net`), tối đa 20 MB và 50 triệu điểm ảnh; nhận JPEG, PNG, WebP, GIF theo nội dung, không SVG. Tối đa 2 lượt tải cùng lúc trên mọi worker.
- `media` không phụ thuộc `catalog`. Mọi thứ chỉ đúng với Sapo nằm trong một file `vn/oks/media/SapoPictures.java` và cấu hình.
- Khóa của kho chỉ có ở `worker`; `imgproxy` có khóa riêng, chỉ đọc kho gốc. Khóa không ra log, thông báo lỗi hay dashboard JobRunr.
- Giao diện giữ nguyên. JavaScript mỗi trang dưới 165 KB gzip.

## Review Focus

1. Vừa deploy, chưa dựng lại: trang lưu theo định dạng cũ (không có `variants`) phải đọc được và hiện ảnh nguồn (Task 4, bước 1).
2. Trang được dựng đúng lúc ảnh vừa xử lý xong không được giữ địa chỉ nguồn mãi (Task 4, bước 3).
3. Địa chỉ ảnh trong mô tả có `&amp;` phải khớp với địa chỉ đã ghi nhận (Task 4, bước 2).
4. Ảnh nhỏ hơn 160 px, ảnh PNG nền trong suốt, ảnh xoay bằng EXIF: ra đúng kích thước, JPEG nền trắng (Task 2, bước 3).
5. Giỏ phiên bản 1 có dòng hỏng lẫn dòng tốt: chỉ mất dòng hỏng (Task 5, bước 2).

## Quyết định thiết kế

| Việc | Chọn | Lý do |
|---|---|---|
| Hàng đợi | Bảng `media.sources` có lượt giữ (lease) và giờ thử lại; job JobRunr chỉ là "máy bơm" | Một job mỗi ảnh sẽ chiếm hết 5 chỗ chạy khi nhập 3.000 ảnh, làm chậm việc làm mới trang. Bản miễn phí của JobRunr không giới hạn theo loại job |
| Gộp ảnh xong gần nhau | Báo ở cuối một lượt bơm (hết ảnh, hoặc 30 giây) | Không cần thêm job hẹn giờ vào `BackgroundJobs` |
| Kho | Hai bucket: gốc (riêng tư) và công khai | Tên miền của R2 mở cả bucket |
| Ảnh lỗi tạm thời | Thử mãi, giãn dần tới 6 giờ | Kho ngừng lâu không được biến ảnh tốt thành ảnh lỗi |
| Ghi nhận ảnh | Lúc dựng trang của sản phẩm đang hiện | Bản nháp chưa cần ảnh; lệnh dựng lại toàn bộ tự ghi nhận dữ liệu đã có |

Đã thử ngày 24/12/2026 với đúng hai image trên: PUT/GET ký SigV4, `Cache-Control` giữ nguyên, ẩn danh đọc được bucket công khai và bị 403 ở bucket gốc lẫn khi liệt kê; `imgproxy` xoay đúng ảnh EXIF, trả `X-Result-Width`/`X-Result-Height`, trả 422 cho file hỏng và ảnh 54 triệu điểm ảnh.

**Thứ tự:** 1 → 2 → 3 → 4 → 5 → 6.

---

### Task 1: Dữ liệu và hàng đợi của `media`

**Files:**
- Create: `apps/backend/src/main/resources/db/migration/media/V2026_12_24_2300__media_pictures.sql`
- Create trong `vn/oks/media/`: `PictureLibrary.java`, `Picture.java`, `MediaProperties.java`, `application/port/out/PictureQueue.java`, `application/{ClaimedSource,SourceProblem}.java`, `application/command/RegisterPictures.java`, `application/ProcessPicturesJob.java`, `domain/{ContentHash,PictureWidths,Asset,SourceStatus}.java`, `adapter/out/persistence/JooqPictureQueue.java`
- Modify: `application.yml` (`spring.flyway.schemas`), `pom.xml` (`<schemas>` và một `<schema>`), `AdvisoryLock.java`
- Test: cùng package trong `src/test/java`

**Interfaces (Produces):**

```java
// vn.oks.media: called by catalog, in the caller's transaction
public interface PictureLibrary {
    /** Records addresses not seen before, and answers with the pictures that are ready, by source address. */
    Map<String, Picture> pictures(Collection<String> sourceUrls);
    /** Pictures that were rejected, or failed three times or more. */
    List<Problem> problems();
    record Problem(String sourceUrl, boolean rejected, int attempts, String reason) {}
}
/** @param variants AVIF, narrowest first; width and height are those of the widest */
public record Picture(int width, int height, List<Variant> variants, String fallbackUrl) {
    public record Variant(int width, String url) {}
}

// application.port.out
public interface PictureQueue {
    List<String> register(Collection<String> sourceUrls);            // the new ones
    Map<String, Asset> ready(Collection<String> sourceUrls);         // locks the rows FOR SHARE
    Optional<ClaimedSource> claim();                                 // at most 2 leases at once, all workers together
    Optional<Asset> asset(ContentHash hash);
    void finish(UUID sourceId, Asset asset);
    void reject(UUID sourceId, String reason);
    void retryLater(UUID sourceId, String reason);
    boolean othersAreWorking();
    int resetRejected();
    List<SourceProblem> problems();
}
public record ClaimedSource(UUID id, String url, int attempts) {}
public record Asset(ContentHash hash, int width, int height, List<Integer> widths, int fallbackWidth) {}
public record ProcessPicturesJob() implements BackgroundJob {}
```

**Schema** (`CREATE SCHEMA IF NOT EXISTS`, quyền cho `${app_role}` như `catalog`):
- `media.assets`: `hash text PK CHECK (hash ~ '^[0-9a-f]{64}$')`, `width`, `height`, `widths integer[]`, `fallback_width`, `created_at`.
- `media.sources`: `id uuid PK`, `url text UNIQUE`, `status CHECK IN ('PENDING','READY','REJECTED')`, `attempts`, `reason`, `next_attempt_at`, `leased_until`, `asset_hash FK`, `created_at`, `updated_at`; `CHECK ((status = 'READY') = (asset_hash IS NOT NULL))`; index một phần `(next_attempt_at, id) WHERE status = 'PENDING'`.
- `media.unannounced`: `source_id uuid PK FK`. Tách riêng để việc báo ảnh xong không phải khóa dòng `sources`: dựng trang giữ `FOR SHARE` ở đó sau khi đã khóa sản phẩm, khóa ngược thứ tự sẽ deadlock.

- [x] **Step 1: Test domain.** `PictureWidths.of(int original)`: 100 → [100]; 160 → [160]; 300 → [160, 300]; 1000 → [160, 320, 480, 640, 960, 1000]; 4000 → [160, 320, 480, 640, 960, 1280].
- [x] **Step 2: Test `JooqPictureQueue`** trên PostgreSQL thật:
  - `register` hai lần cùng địa chỉ: lần hai trả rỗng, một dòng. Hai transaction ghi cùng địa chỉ: một dòng, không lỗi.
  - `claim` hai lần được hai ảnh khác nhau, lần ba rỗng; hết hạn lease (5 phút, đổi `Clock`) thì lấy lại được, `attempts` tăng.
  - `retryLater`: giãn 1, 2, 4… phút theo `attempts`, tối đa 6 giờ; không bao giờ thành `REJECTED`.
  - `finish` khi đã `READY`: không đổi gì. Hai nguồn cùng mã băm: một `assets`. `finish` thêm dòng vào `unannounced`; `resetRejected` đưa `REJECTED` về `PENDING`, `attempts` về 0.
  - `finish` chờ một transaction khác đang giữ `ready(...)` trên cùng địa chỉ (chứng minh bằng `pg_stat_activity`, mẫu `ConcurrentPageRebuildTests`).
- [x] **Step 3: Test `RegisterPictures`** (implements `PictureLibrary`): có địa chỉ mới thì đúng một `ProcessPicturesJob` trong cùng transaction, rollback thì không còn gì; không có địa chỉ mới thì không có job; địa chỉ ghép từ `oks.media.public-base-url`; chưa cấu hình địa chỉ này thì vẫn ghi nhận nhưng trả rỗng.
- [x] **Step 4: Chạy test, thấy fail; viết code.** Khóa mới `MEDIA_CLAIM(7_100_003)` và `MEDIA_ANNOUNCE(7_100_004)`. `register` chèn theo thứ tự địa chỉ đã sắp xếp. `public-base-url` là gốc hoặc gốc kèm đường dẫn, không có `/` cuối, `https` hoặc `http://localhost`; ở `prod` cả `api` và `worker` đều bắt buộc có, sai thì không khởi động.
- [x] **Step 5: `$MVN verify`, commit** `feat(media): picture records and a queue of pictures to fetch`.

### Task 2: Tải, lưu và tạo cỡ ảnh

**Files:**
- Create trong `vn/oks/media/`: `SapoPictures.java`, `domain/ImageHeader.java`, `application/port/out/{PictureSource,PictureStore,PictureRenderer}.java`, `application/{RejectedPicture,UnavailableService}.java` (exception), `adapter/out/http/HttpPictureSource.java`, `adapter/out/storage/S3PictureStore.java`, `adapter/out/imgproxy/ImgproxyRenderer.java`, `adapter/out/MediaAdaptersConfiguration.java` (đặt ở package có annotation đúng tầng)
- Create: `infra/object-storage/s3.json`; Modify: `docker-compose.yml`, `application.yml`, `application-local.yml`, `application-aot-training.yml` nếu cần, `pom.xml`
- Modify: `catalog/application/command/ImportProducts.java` (bỏ `SAPO_PICTURE`, dùng `SapoPictures.overHttps`)
- Create test: `vn/oks/testsupport/MediaContainers.java` (khởi động khi được dùng lần đầu, không nằm trong `TestContainers`)

**Interfaces (Produces):**

```java
public final class SapoPictures {
    public static String overHttps(String address);               // moved from ImportProducts, same behaviour
    /** Addresses to try in order: without /thumb/<size>/ first, then as given. Others: only as given. */
    public static List<String> candidates(String address);
}
public interface PictureSource { byte[] fetch(String address); }   // throws RejectedPicture or IOException-like retryable
public interface PictureStore {
    void storeOriginal(ContentHash hash, byte[] content, String mediaType);
    void publish(String path, byte[] content, String mediaType);   // path "i/<hash>/<width>.avif"
}
public interface PictureRenderer {
    enum Format { AVIF, JPEG }
    Rendered render(ContentHash original, int maxWidth, Format format);
    record Rendered(byte[] content, int width, int height) {}
}
/** Type, width and height as the file says, before any rotation; empty when it is none of the four types. */
public record ImageHeader(Type type, int width, int height) { public static Optional<ImageHeader> read(byte[] file); }
```

`RejectedPicture(String reason)`: lỗi vĩnh viễn. `UnavailableService`: kho hoặc `imgproxy` không trả lời; Task 3 dừng cả lượt. Lỗi khác là tạm thời của riêng ảnh đó.

- [x] **Step 1: Test `ImageHeader`** với file thật nhỏ trong `src/test/resources/media/` (JPEG baseline và progressive, PNG, GIF động, WebP dạng VP8, VP8L, VP8X); SVG, HTML, file cụt, file rỗng ra rỗng, không ném lỗi. Test `SapoPictures`: `https://bizweb.dktcdn.net/thumb/grande/100/179/443/products/a.jpg?v=1` → `[https://bizweb.dktcdn.net/100/179/443/products/a.jpg?v=1, địa chỉ ban đầu]`.
- [x] **Step 2: Test `HttpPictureSource`** với `FakeServer` (cho phép cổng và `http` chỉ qua constructor của test):
  - Từ chối có lý do, không có request nào đi ra: `http://`, `https://127.0.0.1/`, `https://169.254.169.254/`, host lạ, `bizweb.dktcdn.net.evil.example`, có user info, cổng khác 443.
  - Chuyển hướng trong danh sách được theo, tối đa 3 lần; ra ngoài danh sách bị từ chối, host đó không nhận request.
  - 404 và 410 từ chối; 500, 429, timeout là tạm thời. `Content-Length` quá 20 MB bị từ chối ngay; thân dài quá 20 MB mà không khai cũng dừng ở 20 MB.
- [x] **Step 3: Test với container thật** (SeaweedFS và `imgproxy` chung một network):
  - Ghi hai lần cùng đường dẫn không lỗi; bản công khai đọc ẩn danh được, có đúng `Cache-Control` và `Content-Type`; bản gốc đọc ẩn danh nhận 403.
  - JPEG 600×400 có EXIF xoay 90° và tọa độ GPS: ra 400×600, byte kết quả không chứa EXIF GPS.
  - PNG trong suốt ra JPEG nền trắng, AVIF giữ trong suốt; GIF động ra một khung; ảnh rộng 100 px giữ 100.
  - File hỏng (422) là `RejectedPicture`; `imgproxy` hoặc kho dừng là `UnavailableService`; khóa không có trong thông báo lỗi.
- [x] **Step 4: Viết code.**
  - S3: `software.amazon.awssdk:s3` 2.46.7 với `url-connection-client`, loại Netty và Apache client; path style; `requestChecksumCalculation(WHEN_REQUIRED)` và `responseChecksumValidation(WHEN_REQUIRED)` vì R2 không nhận checksum mặc định mới của SDK. Vùng cấu hình được, mặc định `auto`.
  - `imgproxy`: `GET /unsafe/rs:fit:<rộng>:0:0/ar:1/sm:1/kcr:0/scp:1[/bg:ffffff cho JPEG]/plain/s3://<bucket gốc>/<mã băm>@<avif|jpg>`, header `Authorization: Bearer <secret>`, đọc kích thước ở `X-Result-Width`, `X-Result-Height`. 422 là từ chối, 404 và 5xx và không trả lời là `UnavailableService`.
  - Compose: hai dịch vụ `object-storage` (`chrislusf/seaweedfs:4.59`, `127.0.0.1:8333`) và `imgproxy` (`darthsim/imgproxy:v4.0.28`, `127.0.0.1:8082`), nhãn `org.springframework.boot.ignore`. Bucket `oks-originals`, `oks-pictures`; ẩn danh chỉ `Read:oks-pictures`, `imgproxy` chỉ `Read:oks-originals`. Compose tự tạo hai bucket.
  - `imgproxy` có `IMGPROXY_ALLOWED_SOURCES=s3://oks-originals/`, `IMGPROXY_MAX_SRC_RESOLUTION=50`, `IMGPROXY_ENABLE_DEBUG_HEADERS=true`, `IMGPROXY_SECRET`.
  - Cấu hình `oks.media.*`: `public-base-url`, `allowed-hosts`, `storage.{endpoint,region,access-key,secret-key,originals-bucket,pictures-bucket}`, `imgproxy.{url,secret}`; biến `OKS_MEDIA_*`. `worker` ở `prod` thiếu một trong số này thì không khởi động; ở nơi khác thiếu thì bơm ghi một dòng log và bỏ qua.
- [x] **Step 5: `$MVN verify`, commit** `feat(media): fetch pictures and make their sizes`.

### Task 3: Xử lý ảnh và báo kết quả

**Files:**
- Create trong `vn/oks/media/`: `events/{package-info,PicturesReady}.java`, `application/command/{ProcessPictures,ProcessPicture,AnnouncePictures,RetryRejectedPictures}.java`, `adapter/in/job/ProcessPicturesJobHandler.java`, `adapter/in/startup/MediaStartup.java`
- Test: `ProcessPicturesTests` (cổng giả), `MediaPipelineTests` (container thật)

**Interfaces:**
- Consumes: mọi cổng của Task 1 và 2.
- Produces: `public record PicturesReady(Set<String> sourceUrls)` (named interface `events`), phát **trong transaction**, tối đa 500 địa chỉ mỗi event.

Một ảnh: host không cho phép → từ chối; tải lần lượt `candidates` (từ chối ở địa chỉ đầu thì thử địa chỉ sau); đọc `ImageHeader`, không nhận ra → từ chối; quá 50 triệu điểm ảnh → từ chối; tính mã băm; đã có `asset` → `finish` ngay; lưu gốc; tạo JPEG 1200 và AVIF 1280, cỡ thật của bản AVIF này là kích thước ảnh; tạo các cỡ còn lại theo `PictureWidths`; lưu hết rồi mới `finish`. Không giữ kết nối database trong lúc tải và tạo ảnh.

- [x] **Step 1: Test `ProcessPictures`** (một lượt bơm):
  - Lấy ảnh tới khi hết, hoặc quá 30 giây thì tạo job mới để làm tiếp.
  - Ảnh lỗi tạm thời không chặn ảnh sau; `UnavailableService` dừng lượt, không tải thêm ảnh nào.
  - Cuối lượt: không còn ai làm (`othersAreWorking` false) hoặc lượt đã hết giờ thì báo; còn người khác làm thì để họ báo. 5 ảnh xong trong một lượt ra đúng một event.
  - Listener ném lỗi: ảnh vẫn `READY`, vẫn ở `unannounced`, lượt sau báo lại.
- [x] **Step 2: Test `MediaPipelineTests`:** nguồn giả → kho thật: đủ file, địa chỉ mở được; chạy lại hai lần không thêm dòng, file hay event; hai địa chỉ cùng nội dung chỉ tạo cỡ một lần; dừng giữa chừng (ném `Error` sau khi lưu gốc), lùi `Clock` quá lease rồi chạy lại thì xong; kho ngừng rồi có lại thì xong; `thumb` có mà gốc 404 thì dùng địa chỉ ban đầu.
- [x] **Step 3: Viết code.** `AnnouncePictures`: một transaction, `MEDIA_ANNOUNCE` trước, đọc `unannounced`, phát event, xóa đúng các dòng đã đọc. `MediaStartup` (`@WorkerRole`): đăng ký job định kỳ `media.process-pictures` mỗi 5 phút; `oks.media.retry-rejected` (`OKS_RETRY_PICTURES=true`) đưa ảnh bị từ chối vào hàng đợi lại một lần mỗi lần khởi động.
- [x] **Step 4: `$MVN verify`, commit** `feat(media): process pictures and tell who uses them`.

### Task 4: `catalog` dùng ảnh mới

**Files:**
- Create: `db/migration/catalog/V2026_12_24_2310__catalog_page_pictures.sql`, `catalog/application/port/out/DescriptionPictures.java`, `catalog/adapter/out/html/JsoupDescriptionPictures.java`, `catalog/adapter/in/event/PicturesReadyListener.java`, `catalog/application/command/{RebuildPagesOfPictures,RebuildAllPages}.java`, `catalog/application/RebuildPagesJob.java`, `catalog/adapter/in/job/RebuildPagesJobHandler.java`, `catalog/adapter/in/startup/RebuildPagesRunner.java`, `catalog/application/query/ListPictureProblems.java`, `catalog/adapter/in/web/PictureProblemController.java`
- Modify: `ProductPageView.java`, `JooqProductPageProjector.java`, `ProductPageProjector.java`, `ProductDtos.java`, `ProductWebMapper.java`, `apps/packages/api-client/{openapi.json,src/schema.d.ts}`

**Interfaces:**
- Consumes: `PictureLibrary`, `Picture`, `PicturesReady`.
- Produces (JSON): ảnh có thêm `variants: {width, url}[]` (rỗng khi chưa xong) và `fallbackUrl: string | null`; `url` vẫn là địa chỉ nguồn; `width`, `height` là của ảnh đã xử lý khi có.
- `ProductPageProjector`: thêm `List<Change> rebuildUsing(Collection<String> pictureUrls)`.

Migration: `product_page_view` thêm `picture_urls text[] NOT NULL DEFAULT '{}'` và index GIN. Cột giữ mọi địa chỉ nguồn của trang, cả ảnh trong mô tả. *(Đã đổi sau review cuối: dùng bảng `catalog.product_pictures(product_id, url)`, giữ địa chỉ của mọi sản phẩm, cả bản nháp.)*

- [x] **Step 1: Test `ProductPageView`:** JSON lưu trước lát cắt này (không có `variants`, `fallbackUrl`) đọc ra `variants` rỗng, `fallbackUrl` null; API trả 200.
- [x] **Step 2: Test `JsoupDescriptionPictures`:** ảnh đã xong thành `<picture><source type="image/avif" srcset="… 160w, … 300w"><img src="<jpeg>" alt width height></picture>`, giữ `alt`; ảnh chưa xong giữ nguyên từng ký tự; `src` có `&amp;` vẫn khớp; mô tả không có ảnh nào xong thì trả đúng chuỗi ban đầu. HTML trong `products` không đổi.
- [x] **Step 3: Test projector và event:**
  - Sản phẩm mới, ảnh chưa xong: trang có địa chỉ nguồn, có ghi nhận và một job. Bản nháp không ghi nhận gì.
  - `PicturesReady`: chỉ các trang có ảnh đó được dựng lại (kể cả ảnh chỉ nằm trong mô tả), có `ProductsChanged` và job làm mới trong cùng transaction. 5 ảnh của một sản phẩm trong một event: `revision` tăng một lần.
  - Phát lại cùng event: không đổi `revision`, không có job.
  - Dựng trang và `finish` chạy đan nhau, theo cả hai thứ tự: cuối cùng trang có ảnh mới. Dựng trang nhiều nhóm và báo ảnh chạy cùng lúc: không deadlock.
- [x] **Step 4: Test lệnh dựng lại:** `OKS_REBUILD_PAGES=true` (`oks.catalog.rebuild-pages`, chỉ `worker`) tạo một `RebuildPagesJob`; job đi theo id, mỗi nhóm 100 sản phẩm một transaction; chạy hai lần thì lần hai không đổi `revision`, không có job làm mới.
- [x] **Step 5: Test báo cáo** `GET /api/v1/admin/picture-problems`, quyền như đọc sản phẩm ở admin: mỗi dòng có `sourceUrl`, `rejected`, `attempts`, `reason`, `products` (`id`, `name`, `slug`); 401 và 403 đúng; ảnh ở `vesinhkhuon.com` có mặt kèm lý do host không được phép.
- [x] **Step 6: Viết code, cập nhật hợp đồng OpenAPI** (README backend), `$MVN verify`, chạy `check` của api-client, commit `feat(catalog): pages with pictures of our own storage`.

### Task 5: Website

**Files:**
- Create: `components/ui/Picture.tsx`, `components/ui/Picture.test.tsx`, `lib/picture.ts`, `lib/picture.test.ts` (trong `apps/storefront`)
- Modify: `Gallery.tsx`, `ImageZoom.tsx`, `ProductCard.tsx`, `ProductView.tsx`, `BasketDialog.tsx`, `lib/{browser-store,basket,saved,product-reference,description,seo}.ts`, `app/globals.css` nếu cần, `e2e/{products.ts,product.spec.ts,interactive.spec.ts}`, test liên quan

**Interfaces:**
- Consumes: trường ảnh ở Task 4.
- Produces:

```ts
export type PictureSource = Pick<Product["media"][number], "url" | "variants" | "fallbackUrl">;
export function Picture(props: { picture: PictureSource; sizes: string } & Omit<ComponentProps<"img">, "src" | "srcSet" | "sizes">): ReactNode;
export function smallPicture(picture: PictureSource): PictureSource;   // variants up to 320 px, for browser storage
// ProductReference.image: PictureSource | null
```

- [x] **Step 1: Test `Picture`:** có `variants` thì ra `<picture class="contents">` với `<source type="image/avif" srcSet sizes>` và `<img src={fallbackUrl}>`; không có thì chỉ `<img src={url}>`, không `srcset`. `alt`, `loading`, `fetchPriority`, `width`, `height` nằm ở `<img>`.
- [x] **Step 2: Test phiên bản 2 của giỏ và danh sách đã lưu.** `createBrowserStore` nhận thêm `upgrade?: (value: unknown, version: number) => unknown`, chỉ gọi cho phiên bản cũ hơn. Dữ liệu phiên bản 1 (`image` là chuỗi) đọc được đủ dòng và số lượng, ảnh thành `{ url, variants: [], fallbackUrl: null }`; dòng hỏng bị bỏ, dòng khác còn; lần ghi sau lưu phiên bản 2; phiên bản lạ bị bỏ như hiện nay. Mọi địa chỉ ảnh trong kho trình duyệt phải là `https://` hoặc `http://localhost:`, dài tối đa 2000, tối đa 6 cỡ.
- [x] **Step 3: Test `lib/description.ts` và `lib/seo.ts`:** `<source>` trong mô tả được thêm `sizes="(max-width: 767px) 92vw, 620px"`, `<img>` vẫn lazy; `og:image` và JSON-LD dùng `fallbackUrl ?? url`, kích thước `og:image` tính theo bản JPEG (rộng tối đa 1200, giữ tỷ lệ).
- [x] **Step 4: Viết code.** `sizes` theo bề rộng ảnh thật sự được vẽ, vì khung giới hạn theo chiều cao: ảnh chính cao 330 px (điện thoại 218 px) nhân tỷ lệ ảnh, không quá bề rộng khung; ảnh nhỏ 64px; giỏ 64px; thẻ đo bằng trình duyệt ở 390, 768, 1440 px. `width` và `height` của ảnh giữ chỗ như trước.
- [x] **Step 5: Playwright:** không request nào tới host của `url` khi ảnh đã có `variants`; đổi ảnh trong hàng ảnh nhỏ và ảnh lớn vẫn đúng; giỏ phiên bản 1 đặt sẵn trong `localStorage` mở được, có ảnh; CLS không tăng.
- [x] **Step 6: Chạy** typecheck, lint, test, build, test:production, test:e2e, check:bundle. Expected: đều qua, dưới 165 KB. Commit `feat(storefront): pictures in the size the screen needs`.

### Task 6: Nghiệm thu và tài liệu

- [x] **Step 1: Chạy cả hệ thống** ở database và cổng riêng (không dùng `oks-dev` và bản xem trước), nhập `tools/seed/catalog-dev.json`, tải ảnh thật từ Sapo với giới hạn 2 lượt.
- [x] **Step 2: Kiểm 9 tiêu chí** ở spec mục 8, ghi số đo thật. Tiêu chí 1: Lighthouse giả lập điện thoại, 5 lượt mỗi trang, trung vị, cho `den-thoat-hiem-exit-lamp`, `du-lieu-mau-day-du`, `dong-co-servo-bosch-rexroth-msk060c-0300-r911306052`, `chat-matit-tb1207c-threebond-150g-tuyp`. Không đạt thì tìm nguyên nhân trước khi sửa.
- [x] **Step 3: So giao diện** ở 390, 768, 1440 px giữa `a58f4ad` và bản mới, cùng dữ liệu; khác biệt ngoài độ nén ảnh thì sửa.
- [x] **Step 4: Tài liệu:** technical-design 7.5, mục 11 và ADR-011 (bỏ WebP, `imgproxy`, hai bucket); README backend (module `media`, chạy dev) và storefront; runbook (biến mới theo vai trò, `imgproxy` không mở ra ngoài, tạo bucket và khóa R2, lệnh dựng lại sau deploy lần này và khi đổi tên miền ảnh, xem ảnh lỗi, thử lại). `backend.yml`: sửa ghi chú về container của test.
- [x] **Step 5: Chạy lại toàn bộ kiểm tra** hai phía, commit `docs: media slice`. Báo kết quả, hỏi trước khi push.
