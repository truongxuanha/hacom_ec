import { type ReactNode, Suspense } from "react";
import { ListStatus } from "./ListStatus";

/** Around every page of one list: it stays when the visitor changes the page or the order, and only then. */
export default function ListLayout({ children }: { children: ReactNode }) {
  return (
    <>
      {children}
      {/* It reads the query, which no page has when it is rendered for the cache. */}
      <Suspense>
        <ListStatus />
      </Suspense>
    </>
  );
}
