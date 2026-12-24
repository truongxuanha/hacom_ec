"use client";

import { outlineButton, primaryButton } from "@/components/button-styles";
import { MessagePage } from "@/components/MessagePage";
import { PHONE } from "@/lib/contact";

export default function ErrorPage({ retry }: { retry: () => void }) {
  return (
    <MessagePage
      title="Trang đang gặp sự cố"
      text="Vui lòng thử lại sau ít phút, hoặc gọi OKS để được hỗ trợ ngay."
    >
      <button className={primaryButton} type="button" onClick={retry}>
        Thử lại
      </button>
      <a className={outlineButton} href={PHONE.href}>
        {PHONE.text}
      </a>
    </MessagePage>
  );
}
