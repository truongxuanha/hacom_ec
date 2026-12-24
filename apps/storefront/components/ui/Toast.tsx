"use client";

import { useEffect, useState } from "react";
import { useToast } from "@/lib/toast";

/**
 * Shows and announces the message of `notify`. The layout has one, and so has each open Dialog: the page behind a dialog
 * can neither cover it nor be heard. Both have the same place, so that only the upper one is seen.
 */
export function Toast() {
  const message = useToast();
  // Screen readers announce what changes in a region they know. A message that came together with the dialog has to wait
  // until they do.
  const [isKnown, setIsKnown] = useState(false);
  useEffect(() => {
    const timer = setTimeout(() => setIsKnown(true), 100);
    return () => clearTimeout(timer);
  }, []);
  return (
    <div role="status" className="pointer-events-none fixed inset-x-5 bottom-7 z-60 flex justify-center">
      {isKnown && message && (
        <span
          key={message.id}
          className="max-w-[560px] animate-[toast-in_0.2s_ease] rounded-field bg-toast px-5 py-3.5 text-center text-14 font-[650] wrap-anywhere text-white shadow-toast"
        >
          {message.text}
        </span>
      )}
    </div>
  );
}
