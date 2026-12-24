import { EMAIL, PHONE } from "@/lib/contact";

/** The phone number and the e-mail address, after a few words on what they are for. */
export function ContactPanel({ lead }: { lead: string }) {
  return (
    <div className="mt-[15px] rounded-[8px] border border-notice-line bg-notice p-[13px] text-14 text-notice-ink">
      {lead}: <ContactLink {...PHONE} /> · <ContactLink {...EMAIL} />
    </div>
  );
}

function ContactLink({ text, href }: { text: string; href: string }) {
  return (
    <a className="whitespace-nowrap underline underline-offset-3 hover:text-brand" href={href}>
      {text}
    </a>
  );
}
