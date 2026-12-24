import type { ReactNode } from "react";
import { MAIN_ID } from "./main-id";
import { Panel } from "./ui/Panel";

/** A page that only has something to say, in the box the prototype shows for a list without products. */
export function MessagePage({ title, text, children }: { title: string; text: string; children: ReactNode }) {
  return (
    <main id={MAIN_ID} tabIndex={-1} className="mx-auto w-page py-[26px]">
      <Panel className="px-5 py-10 text-center">
        <h1 className="mb-2.5 text-25">{title}</h1>
        <p className="mb-4 text-muted">{text}</p>
        <div className="flex flex-wrap justify-center gap-2.5">{children}</div>
      </Panel>
    </main>
  );
}
