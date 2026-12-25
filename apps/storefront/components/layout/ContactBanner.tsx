import { Icon } from "@/components/Icon";
import { ButtonLink } from "@/components/ui/ButtonLink";
import { PHONE } from "@/lib/contact";
import { SupportButton } from "./SupportButton";

/** The dark box below a list, for those who did not find what they need. */
export function ContactBanner() {
  return (
    <section
      className="mt-[50px] flex items-center justify-between gap-[30px] rounded-card bg-banner px-[35px] py-[33px] text-white max-sm:mt-[45px] max-sm:block max-sm:px-5 max-sm:py-[25px]"
      aria-labelledby="tieu-de-lien-he"
    >
      <div>
        <h2 id="tieu-de-lien-he" className="text-25 max-sm:text-[22px] max-sm:tracking-[-0.036em]">
          Chưa tìm thấy linh kiện bạn cần?
        </h2>
        <p className="mt-[7px] text-15 text-banner-ink max-sm:text-14">
          Gửi mã sản phẩm hoặc thông số kỹ thuật để OKS hỗ trợ tìm nguồn hàng.
        </p>
      </div>
      <div className="flex flex-wrap gap-3 max-sm:mt-[15px] max-sm:gap-2">
        <SupportButton variant="primary" size="banner">
          <Icon name="mail" className="size-5" /> Gửi yêu cầu
        </SupportButton>
        <ButtonLink variant="dark" size="banner" href={PHONE.href}>
          <Icon name="phone" className="size-5" /> {PHONE.text}
        </ButtonLink>
      </div>
    </section>
  );
}
