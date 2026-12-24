import type { Metadata } from "next";
import Link from "next/link";
import { outlineButton, primaryButton } from "@/components/button-styles";
import { MessagePage } from "@/components/MessagePage";
import { PHONE } from "@/lib/contact";

export const metadata: Metadata = { title: "Không tìm thấy trang" };

export default function NotFound() {
  return (
    <MessagePage
      title="Không tìm thấy trang"
      text="Địa chỉ này không đúng hoặc trang không còn nữa. Gọi OKS để được hỗ trợ tìm sản phẩm."
    >
      <Link className={primaryButton} href="/" prefetch={false}>
        Về trang chủ
      </Link>
      <a className={outlineButton} href={PHONE.href}>
        {PHONE.text}
      </a>
    </MessagePage>
  );
}
