"use client";

import { type ReactNode, useId, useLayoutEffect, useRef } from "react";
import { classes } from "./classes";
import { IconButton } from "./IconButton";

const SIZES = {
  form: "max-w-[650px]",
  picture: "max-w-[960px]",
};

interface Props {
  /** Names the dialog and is its heading. */
  title: string;
  size?: keyof typeof SIZES;
  open: boolean;
  /** The visitor wants to leave: with the button, Escape, a click on the backdrop. `open` has to become false. */
  onClose: () => void;
  children: ReactNode;
}

/**
 * A box above the page, which cannot be used or scrolled meanwhile (globals.css). The browser keeps the focus inside
 * and gives it back afterwards. What was typed into the content stays when the dialog closes.
 */
export function Dialog({ title, size = "form", open, onClose, children }: Props) {
  const ref = useRef<HTMLDialogElement>(null);
  const titleId = useId();
  const pressedOnBackdrop = useRef(false);

  // Not useEffect: when React takes an open dialog out of the page, it must be closed before that to return the focus.
  useLayoutEffect(() => {
    const dialog = ref.current;
    if (!open || dialog === null) return;
    dialog.showModal();
    return () => dialog.close();
  }, [open]);

  return (
    <dialog
      ref={ref}
      aria-labelledby={titleId}
      className={classes(
        "m-auto max-h-[90dvh] w-[calc(100%-44px)] flex-col rounded-[15px] bg-white text-16 text-ink shadow-dialog open:flex",
        "animate-[drop-in_0.22s_ease_both] backdrop:bg-backdrop backdrop:backdrop-blur-[2px]",
        "max-sm:max-h-[94dvh] max-sm:w-[calc(100%-20px)]",
        SIZES[size],
      )}
      // Also comes, later, when the effect has closed the dialog: `open` is false by then, or it is open again.
      onClose={(event) => {
        if (open && !event.currentTarget.open) onClose();
      }}
      // The children cover the dialog, so that only the backdrop is left of it. A click that began on a child, as when
      // selecting text, ends here too.
      onPointerDown={(event) => (pressedOnBackdrop.current = event.target === event.currentTarget)}
      onClick={(event) => {
        if (pressedOnBackdrop.current && event.target === event.currentTarget) onClose();
      }}
    >
      <div className="relative pt-[26px] pr-[58px] pb-2 pl-[26px] max-sm:pt-5 max-sm:pl-5">
        <h2 id={titleId} className="text-[24px] wrap-anywhere max-sm:text-[22px]">
          {title}
        </h2>
        <IconButton
          variant="soft"
          icon="close"
          label="Đóng"
          className="absolute top-[17px] right-[17px]"
          onClick={onClose}
        />
      </div>
      {/* Room at the top for the focus of the first control. */}
      <div className="min-h-0 overflow-y-auto overscroll-contain px-[26px] pt-1.5 pb-[26px] max-sm:px-5 max-sm:pb-5">
        {children}
      </div>
    </dialog>
  );
}
