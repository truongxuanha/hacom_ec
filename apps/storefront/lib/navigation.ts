import type { IconName } from "./icons";

export interface NavigationLink {
  name: string;
  href: string;
}

export interface CategoryGroup extends NavigationLink {
  icon: IconName;
  children: readonly NavigationLink[];
}

/** The category tree of the current site (spec, section 8.6), until there is an API for it. */
export const CATEGORIES: readonly CategoryGroup[] = [
  {
    name: "Thiết bị Điện & Tự động hóa",
    href: "/thiet-bi-dien-tu-dong-hoa",
    icon: "bolt",
    children: [
      {
        name: "Thiết bị bảo vệ, đóng cắt: MCCB, Contactor, Meter,...",
        href: "/thiet-bi-bao-ve-dong-cat-mccb-contactor-meter",
      },
      {
        name: "Bộ nguồn và Phụ kiện: Cáp, Đầu nối, Phụ kiện lắp đặt....",
        href: "/bo-nguon-va-phu-kien-cap-dau-noi-phu-kien-lap-dat",
      },
      {
        name: "Điều khiển tự động hóa: PLC, Biến tần, Cảm biến, Timer,...",
        href: "/dieu-khien-tu-dong-hoa-plc-bien-tan-cam-bien-timer",
      },
      {
        name: "Chiếu sáng và Đèn báo, Đèn chỉ thị, Đèn UV, Đèn Exit,...",
        href: "/chieu-sang-va-den-bao-den-chi-thi-den-uv-den-exit",
      },
    ],
  },
  {
    name: "Phụ tùng & Vật tư Cơ khí",
    href: "/phu-tung-vat-tu-co-khi",
    icon: "gear",
    children: [
      {
        name: "Phụ tùng dự phòng thay thế: Vòng bi, Đai, Xích, Băng tải,...",
        href: "/phu-tung-du-phong-thay-the-vong-bi-dai-xich-bang-tai",
      },
      {
        name: "Vật tư tiêu hao: Dầu mỡ bôi trơn, keo, silicon, sơn...",
        href: "/vat-tu-tieu-hao-dau-mo-boi-tron-keo-silicon-son",
      },
      {
        name: "Thiết bị ngành Nước: Bơm, Van, Ống, Phụ kiện lắp đặt,...",
        href: "/thiet-bi-nganh-nuoc-bom-van-ong-phu-kien-lap-dat",
      },
      {
        name: "Thiết bị ngành Khí nén, Hơi: Van, Xy lanh, Đầu nối, Lọc,...",
        href: "/thiet-bi-nganh-khi-nen-hoi-van-xy-lanh-dau-noi-loc",
      },
      {
        name: "Thiết bị Thủy lực: Xy lanh, Ống tuy ô, Roăng, Phớt,....",
        href: "/thiet-bi-thuy-luc-xy-lanh-ong-tuy-o-roang-phot",
      },
    ],
  },
  {
    name: "Dụng cụ Cơ & Điện (Tools)",
    href: "/dung-cu-co-dien-tools",
    icon: "tool",
    children: [
      { name: "Dụng cụ Cơ khí cầm tay", href: "/dung-cu-co-khi-cam-tay" },
      { name: "Dụng cụ dùng Điện", href: "/dung-cu-dung-dien" },
      { name: "Dùng Khí nén -Thủy lực", href: "/dung-khi-nen-thuy-luc" },
      { name: "Dụng cụ đo - Cơ & Điện", href: "/dung-cu-do-co-dien" },
      { name: "Dụng cụ - Thiết bị hàn", href: "/dung-cu-thiet-bi-han" },
      { name: "Tiêu hao - Mài mòn", href: "/tieu-hao-mai-mon" },
      { name: "Hộp - Bộ - Thùng Dụng cụ", href: "/hop-bo-thung-dung-cu" },
    ],
  },
  {
    name: "Phòng sạch - Cleanroom",
    href: "/phong-sach-cleanroom",
    icon: "shield",
    children: [
      {
        name: "Thiết kế Thi công phòng sạch: Panel, HVAC, sàn Epoxy,...",
        href: "/thiet-ke-thi-cong-phong-sach-panel-hvac-san-epoxy",
      },
      {
        name: "Trang thiết bị phòng sạch: Quần áo, Mũ, Giày, Dụng cụ Inox",
        href: "/trang-thiet-bi-phong-sach-quan-ao-mu-giay-dung-cu-inox",
      },
    ],
  },
  {
    name: "Dịch vụ kỹ thuật Cơ Điện",
    href: "/dich-vu-ky-thuat-co-dien",
    icon: "factory",
    children: [
      {
        name: "Gia công chế tạo Đồ gá, Thiết bị, Dụng cụ phụ trợ sản xuất",
        href: "/gia-cong-che-tao-do-ga-thiet-bi-dung-cu-phu-tro-san-xuat",
      },
      {
        name: "Thiết kế Gia công chi tiết Nhựa, Cao su công nghiệp",
        href: "/thiet-ke-gia-cong-chi-tiet-nhua-cao-su-cong-nghiep",
      },
      {
        name: "Thiết kế Gia công chế tạo Khuôn, Mẫu, Chi tiết kim loại",
        href: "/thiet-ke-gia-cong-che-tao-khuon-mau-chi-tiet-kim-loai",
      },
      { name: "Thi công, bảo trì Hệ thống Cơ điện M&E", href: "/thi-cong-bao-tri-he-thong-co-dien-m-e" },
    ],
  },
];

export const HOME_LINK: NavigationLink = { name: "Trang chủ", href: "/" };
export const PRODUCTS_LINK: NavigationLink = { name: "Sản phẩm", href: "/collections/all" };

/** The way to a product or a category, without the page itself: on the page and for search engines. */
export function breadcrumbOf(page: {
  breadcrumb: readonly { name: string; slug: string }[];
}): readonly NavigationLink[] {
  return [HOME_LINK, PRODUCTS_LINK, ...page.breadcrumb.map(({ name, slug }) => ({ name, href: `/${slug}` }))];
}

/** The page of all products: its heading and title. */
export const ALL_PRODUCTS = "Tất cả sản phẩm";

/** The bar below the header. */
export const MAIN_LINKS: readonly NavigationLink[] = [
  HOME_LINK,
  PRODUCTS_LINK,
  { name: "Dịch vụ", href: "/dich-vu-ky-thuat-co-dien" },
  { name: "Catalogue kỹ thuật", href: "/thong-so-ky-thuat-catalogue-tu-nha-san-xuat" },
  { name: "Tin tức & kiến thức", href: "/tin-tuc" },
  { name: "Giới thiệu", href: "/gioi-thieu" },
];

export const SUPPLIERS: NavigationLink = { name: "Nhà cung cấp", href: "/doi-tac-nha-cung-cap-cua-oks" };

/** The lists in the footer. */
export const COLUMNS = {
  products: CATEGORIES,
  information: [
    { name: "Về OKS", href: "/gioi-thieu" },
    { name: "Dịch vụ kỹ thuật", href: "/dich-vu-ky-thuat-co-dien" },
    { name: "Catalogue & thông số", href: "/thong-so-ky-thuat-catalogue-tu-nha-san-xuat" },
    { name: "Tin tức & kiến thức", href: "/tin-tuc" },
    SUPPLIERS,
  ],
} as const satisfies Record<string, readonly NavigationLink[]>;
