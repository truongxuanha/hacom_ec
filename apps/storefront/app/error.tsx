"use client";

import { MessagePage } from "@/components/MessagePage";
import { Button } from "@/components/ui/Button";
import { ButtonLink } from "@/components/ui/ButtonLink";
import { PHONE } from "@/lib/contact";

export default function ErrorPage({ retry }: { retry: () => void }) {
  return (
    <MessagePage
      title="Trang đang gặp sự cố"
      text="Vui lòng thử lại sau ít phút, hoặc gọi OKS để được hỗ trợ ngay."
    >
      <Button variant="primary" onClick={retry}>
        Thử lại
      </Button>
      <ButtonLink variant="outline" href={PHONE.href}>
        {PHONE.text}
      </ButtonLink>
    </MessagePage>
  );
}
