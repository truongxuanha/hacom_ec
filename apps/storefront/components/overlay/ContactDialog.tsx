"use client";

import { Dialog } from "@/components/ui/Dialog";
import { closeOverlay, useOverlay } from "@/lib/overlay";
import { ContactPanel } from "./ContactPanel";

export function ContactDialog() {
  const overlay = useOverlay();
  const contact = overlay?.name === "contact" ? overlay : null;
  return (
    <Dialog title="Tư vấn kỹ thuật & tìm nguồn hàng" open={contact !== null} onClose={closeOverlay}>
      <p className="-mt-1.5 text-14 text-muted">Cho chúng tôi biết mã sản phẩm hoặc yêu cầu của bạn.</p>
      {contact?.topic && (
        <p className="mt-2 text-14 wrap-anywhere text-muted">
          Sản phẩm đang xem: <strong className="font-bold text-ink">{contact.topic}</strong>
        </p>
      )}
      <ContactPanel lead="Liên hệ trực tiếp" />
    </Dialog>
  );
}
