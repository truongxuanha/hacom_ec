import type { FakeProduct } from "../tests/production/fake-api";

export const id = (n: number) => `0197f3a0-0000-7abc-8def-${String(n).padStart(12, "0")}`;

/** A picture that OKS keeps in several sizes. `url` is its address at the old shop, which nobody needs any more. */
export function processed(name: string, width: number, height: number) {
  const variants = [...[160, 320, 480, 640, 960, 1280].filter((size) => size < width), Math.min(width, 1280)].map((size) => ({
    url: `https://pictures.example/i/${name}/${size}.avif`,
    width: size,
  }));
  const fallbackUrl = `https://pictures.example/i/${name}/${Math.min(width, 1200)}.jpg`;
  return { url: `https://old-shop.example/${name}.jpg`, alt: `Ảnh ${name}`, width, height, variants, fallbackUrl };
}

const GROUP = { id: id(900), name: "Thiết bị Điện & Tự động hóa", slug: "thiet-bi-dien-tu-dong-hoa" };
const CATEGORY = {
  id: id(901),
  name: "Thiết bị bảo vệ, đóng cắt: MCCB, Contactor, Meter,...",
  slug: "thiet-bi-bao-ve-dong-cat-mccb-contactor-meter",
};

/** Has a value for everything the API can say. */
export const COMPLETE: FakeProduct = {
  id: id(1),
  name: "Động cơ Servo Bosch Rexroth MSK060C-0300",
  categoryId: CATEGORY.id,
  brand: { id: id(800), name: "Bosch Rexroth" },
  breadcrumb: [GROUP, CATEGORY],
  summary: "Dòng tóm tắt thứ nhất.\nDòng tóm tắt thứ hai.",
  descriptionHtml:
    "<h2>Giới thiệu</h2><p>Mô-men 10<sup>-3</sup> và H<sub>2</sub>O, <strong>đậm</strong>, <em>nghiêng</em>.</p>" +
    "<h3>Đặc điểm</h3><ul><li>Mục một</li></ul><ol><li>Bước một</li></ol><h4>Ghi chú</h4>" +
    '<p><a href="https://example.com/x" rel="noopener nofollow">Liên kết ngoài</a></p>' +
    '<p><img src="https://cdn.example/trong-mo-ta.jpg" alt="Ảnh trong mô tả" width="400" height="300"></p>',
  specifications: [
    { label: "Điện áp", value: "220 V" },
    { label: "Công suất", value: "750 W" },
  ],
  documents: [{ name: "Hướng dẫn lắp đặt", url: "https://example.com/huong-dan.pdf" }],
  media: [
    { url: "https://cdn.example/servo.jpg", alt: "Động cơ nhìn từ bên trái", width: 800, height: 600, variants: [], fallbackUrl: null },
    { url: "https://cdn.example/servo-2.jpg", alt: null, width: null, height: null, variants: [], fallbackUrl: null },
  ],
  variants: [{ id: id(701), name: null, price: { amount: "1250000", currency: "VND" }, sku: "MSK060C-0300" }],
};

/** Has a name and nothing else. */
export const BARE: FakeProduct = { id: id(2), name: "Sản phẩm chỉ có tên", categoryId: null };

/** A description of real length, with a table that fits no screen. */
export const LONG: FakeProduct = {
  id: id(3),
  name: "Sản phẩm có mô tả rất dài",
  categoryId: id(902),
  breadcrumb: [{ id: id(902), name: "Phòng sạch - Cleanroom", slug: "phong-sach-cleanroom" }],
  descriptionHtml:
    `<table><thead><tr>${cells("th", "Cột số")}</tr></thead><tbody>` +
    `<tr>${cells("td", "Giá trị")}</tr>`.repeat(20) +
    `</tbody></table><p>https://example.com/${"rat-dai-khong-co-cho-ngat".repeat(20)}</p>` +
    "<p>Một đoạn văn dài. </p>".repeat(200),
};

function cells(tag: string, text: string): string {
  return Array.from({ length: 14 }, (_, i) => `<${tag}>${text} ${i + 1}</${tag}>`).join("");
}
