import type { ReactNode } from "react";

/** A page that only has something to say, in the box the prototype shows for a list without products. */
export function MessagePage({ title, text, children }: { title: string; text: string; children: ReactNode }) {
  return (
    <main className="mx-auto w-page py-[26px]">
      <div className="rounded-panel border bg-white px-5 py-10 text-center">
        <h1 className="mb-2.5 text-25">{title}</h1>
        <p className="mb-4 text-muted">{text}</p>
        <div className="flex flex-wrap justify-center gap-2.5">{children}</div>
      </div>
    </main>
  );
}
