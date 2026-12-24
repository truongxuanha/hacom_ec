import type { Metadata } from "next";
import { MessagePage } from "@/components/MessagePage";
import { ButtonLink } from "@/components/ui/ButtonLink";
import { PHONE } from "@/lib/contact";

export const metadata: Metadata = { title: "Không tìm thấy trang" };

export default function NotFound() {
  return (
    <MessagePage
      title="Không tìm thấy trang"
      text="Địa chỉ này không đúng hoặc trang không còn nữa. Gọi OKS để được hỗ trợ tìm sản phẩm."
    >
      <ButtonLink variant="primary" href="/">
        Về trang chủ
      </ButtonLink>
      <ButtonLink variant="outline" href={PHONE.href}>
        {PHONE.text}
      </ButtonLink>
    </MessagePage>
  );
}
