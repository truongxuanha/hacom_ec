import Link from "next/link";
import type { ReactNode } from "react";
import { Icon } from "@/components/Icon";
import { COMPANY, EMAIL, PHONE } from "@/lib/contact";
import { COLUMNS, type NavigationLink } from "@/lib/navigation";
import { BasketButton } from "./BasketButton";
import { SupportButton } from "./SupportButton";

const item = "inline-block text-left text-14 max-sm:text-13 leading-[1.65] transition-colors hover:text-white";

export function Footer() {
  return (
    <>
      <footer className="mt-[52px] bg-footer pt-[45px] pb-5 text-14 text-footer-ink max-sm:mt-[45px] max-sm:pt-[30px] max-sm:text-13">
        <div className="mx-auto grid w-page grid-cols-[1.6fr_1fr_1fr_1fr] gap-[38px] max-[951px]:grid-cols-2 max-[951px]:gap-7 max-sm:gap-5">
          <div className="leading-[1.65] max-sm:col-span-full">
            <Link
              className="mb-3.5 flex w-fit items-center gap-2.5"
              href="/"
              prefetch={false}
              aria-label="OKS Việt Nam - trang chủ"
            >
              <img
                className="h-12 w-20 flex-none rounded-chip bg-white object-contain p-1"
                src="/assets/logo.jpg"
                alt="OKS"
                width={80}
                height={48}
                loading="lazy"
              />
              <span className="text-13 leading-[1.3] font-[750] tracking-[0.025em] whitespace-nowrap text-white max-sm:text-11">
                OKS VIỆT NAM
                <span className="mt-[5px] block text-[10.5px] font-normal tracking-normal text-footer-slogan max-sm:text-11">
                  Bạn của Cơ điện &amp; Mua hàng
                </span>
              </span>
            </Link>
            <p>{COMPANY}</p>
            <p className="mt-2.5">
              VPGD: Số 95 Lê Đức Thọ, Hà Nội
              <br />
              Kho hàng: Cụm Công nghiệp vừa và nhỏ Từ Liêm
            </p>
          </div>
          <Column title="Sản phẩm">
            <Links links={COLUMNS.products} />
          </Column>
          <Column title="Thông tin">
            <Links links={COLUMNS.information} />
          </Column>
          <Column title="Liên hệ">
            <li>
              <a className={item} href={PHONE.href}>
                {PHONE.text}
              </a>
            </li>
            <li>
              <a className={item} href={EMAIL.href}>
                {EMAIL.text}
              </a>
            </li>
            <li>
              <BasketButton className={item}>Yêu cầu báo giá</BasketButton>
            </li>
            <li>
              <SupportButton variant="bare" className={item}>Hỗ trợ kỹ thuật</SupportButton>
            </li>
          </Column>
        </div>
        <div className="mx-auto mt-[30px] w-page border-t border-footer-line pt-[21px] pb-[3px] text-12 text-footer-note max-sm:text-11">
          © {new Date().getFullYear()} OKS Việt Nam.
        </div>
      </footer>
      <SupportButton
        variant="bare"
        className="fixed right-[23px] bottom-[23px] z-45 flex h-12 items-center gap-[9px] rounded-[30px] bg-brand px-[18px] text-13 font-bold text-white shadow-support transition duration-200 hover:-translate-y-[3px] hover:bg-brand-dark hover:shadow-support-hover max-sm:right-3.5 max-sm:bottom-3.5 max-sm:size-[45px] max-sm:justify-center max-sm:px-0"
      >
        <Icon name="chat" className="size-5 max-sm:size-6" />
        <span className="max-sm:sr-only">Hỗ trợ trực tuyến</span>
      </SupportButton>
    </>
  );
}

function Column({ title, children }: { title: string; children: ReactNode }) {
  return (
    <div>
      <h2 className="mt-2 mb-3.5 text-16 leading-[1.22] tracking-[-0.015em] text-footer-heading max-sm:text-14">{title}</h2>
      <ul className="grid gap-[7px] text-16">{children}</ul>
    </div>
  );
}

function Links({ links }: { links: readonly NavigationLink[] }) {
  return links.map(({ name, href }) => (
    <li key={href}>
      <Link className={item} href={href} prefetch={false}>
        {name}
      </Link>
    </li>
  ));
}
