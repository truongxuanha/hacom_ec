const button =
  "inline-flex min-h-[45px] items-center justify-center gap-[9px] rounded-control px-[19px] py-3 text-14 font-bold " +
  "tracking-control whitespace-nowrap transition duration-200 hover:-translate-y-px active:translate-y-px";

/** The two buttons of the prototype (.btn-primary, .btn-outline), for links and buttons alike. */
export const primaryButton = `${button} bg-action text-white shadow-button hover:bg-action-dark hover:shadow-button-hover`;
export const outlineButton = `${button} border border-line-strong bg-white text-outline hover:border-outline-line hover:bg-outline-soft`;
