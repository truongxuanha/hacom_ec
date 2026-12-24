import Link from "next/link";
import { Icon } from "@/components/Icon";
import { EMAIL, PHONE } from "@/lib/contact";
import { MAIN_LINKS, PRODUCTS_LINK, SUPPLIERS } from "@/lib/navigation";
import { BasketButton, BasketCount } from "./BasketButton";
import { CategoryMenu, CategoryMenuButton } from "./CategoryMenu";
import { SearchBox } from "./SearchBox";
import { SupportButton } from "./SupportButton";

const topLink = "items-center gap-1.5 whitespace-nowrap transition-colors hover:text-brand";
const barItem =
  "relative flex flex-none items-center gap-[7px] text-14 font-bold whitespace-nowrap transition-colors max-lg:focus-visible:-outline-offset-3 max-sm:text-13";

export function Header() {
  return (
    <>
      <div className="bg-topbar text-12 text-topbar-ink shadow-[inset_0_1px_#dde6ec]">
        <div className="mx-auto flex h-[33px] w-page items-center justify-between gap-[15px] max-sm:h-[31px] max-sm:gap-2">
          <div className="flex items-center gap-[22px]">
            <span className="flex items-center gap-1.5 whitespace-nowrap max-sm:hidden">
              <Icon name="clock" className="size-3.5" /> Thứ 2 – Thứ 7: 8:00 – 17:00
            </span>
            <a className={`flex max-sm:text-[10.5px] ${topLink}`} href={EMAIL.href}>
              <Icon name="mail" className="size-3.5" /> {EMAIL.text}
            </a>
          </div>
          <div className="flex items-center gap-[22px] max-sm:hidden">
            <a className={`flex ${topLink}`} href={PHONE.href}>
              <Icon name="phone" className="size-3.5" /> {PHONE.text}
            </a>
            <Link className={`flex px-1.5 ${topLink}`} href={SUPPLIERS.href} prefetch={false}>
              {SUPPLIERS.name}
            </Link>
          </div>
        </div>
      </div>
      <header className="relative z-30 bg-white shadow-[0_1px_#d9e4ec]">
        <div className="mx-auto flex h-[83px] w-page items-center justify-between gap-[30px] max-2xl:gap-[18px] max-lg:h-[77px] max-lg:gap-[15px] max-sm:grid max-sm:h-auto max-sm:grid-cols-[1fr_auto] max-sm:gap-y-[9px] max-sm:pt-2.5 max-sm:pb-[11px]">
          <Link
            className="flex flex-[0_0_240px] items-center gap-[13px] max-2xl:basis-[205px] max-2xl:gap-2 max-lg:flex-none max-sm:gap-1.5"
            href="/"
            prefetch={false}
            aria-label="OKS Việt Nam - trang chủ"
          >
            <img
              className="h-[50px] w-[90px] flex-none object-contain max-sm:h-[38px] max-sm:w-[73px]"
              src="/assets/logo.jpg"
              alt="OKS"
              width={90}
              height={50}
            />
            <span className="block max-w-[132px] text-12 leading-[1.35] font-[750] text-[#13365a] max-2xl:max-w-[110px] max-lg:hidden max-sm:block max-sm:max-w-[118px] max-sm:text-11">
              OKS VIỆT NAM
              <span className="mt-[5px] block text-11 font-normal text-[#697f91] max-sm:hidden">
                Bạn của Cơ điện &amp; Mua hàng
              </span>
            </span>
          </Link>
          <SearchBox />
          <div className="ml-0.5 flex flex-none items-center gap-6 max-2xl:gap-4 max-sm:col-start-2 max-sm:row-start-1 max-sm:ml-0 max-sm:gap-[18px]">
            <Link className={headAction} href="/saved" prefetch={false}>
              <Icon name="heart" className={headIcon} />
              <HeadText title="Đã lưu" text="Sản phẩm yêu thích" />
            </Link>
            <BasketButton className={headAction}>
              <span className="relative h-[28.5px]">
                <Icon name="list" className={headIcon} />
                <BasketCount className="absolute -top-2 left-3.5" />
              </span>
              <HeadText title="Yêu cầu báo giá" text="Danh sách của bạn" />
            </BasketButton>
          </div>
        </div>
        <nav className="border-t" aria-label="Điều hướng chính">
          <div className="mx-auto flex h-[50px] w-page items-stretch gap-[2.3vw] [scrollbar-width:none] max-2xl:gap-[18px] max-lg:h-12 max-lg:gap-5 max-lg:overflow-x-auto max-sm:h-11 max-sm:w-full max-sm:gap-[17px] max-sm:px-3.5">
            <CategoryMenuButton />
            {MAIN_LINKS.map((link) => (
              <Link
                key={link.name}
                // A page inside this part of the site says so with data-section: the header is in the layout, which
                // does not know the page.
                className={`${barItem} max-lg:-mx-1 max-lg:px-1 after:absolute after:inset-x-0 max-lg:after:inset-x-1 after:bottom-0 after:h-0.5 after:scale-x-0 after:bg-brand after:transition-transform after:duration-200 hover:text-brand hover:after:scale-x-100 ${link === PRODUCTS_LINK ? "in-[body:has([data-section=products])]:text-brand" : ""}`}
                href={link.href}
                prefetch={false}
              >
                {link.name}
              </Link>
            ))}
            <SupportButton className={`${barItem} ml-auto text-brand max-2xl:hidden`}>
              <Icon name="headset" className="size-5" /> Hỗ trợ kỹ thuật
            </SupportButton>
          </div>
          <CategoryMenu />
        </nav>
      </header>
    </>
  );
}

const headAction =
  "group flex items-center gap-2.5 text-left text-13 leading-[1.35] font-bold transition-colors duration-200 hover:text-brand";
const headIcon = "size-6 text-brand transition-transform duration-200 group-hover:-translate-y-0.5";

/** Narrow screens show the icon alone; the text stays as its name. */
function HeadText({ title, text }: { title: string; text: string }) {
  return (
    <span className="max-lg:sr-only">
      {title}
      <small className="block text-11 leading-[1.4] font-normal text-muted">{text}</small>
    </span>
  );
}
