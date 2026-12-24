import type { Metadata } from "next";
import { type ReactNode, Suspense } from "react";
import { Footer } from "@/components/layout/Footer";
import { Header } from "@/components/layout/Header";
import { HistoryGuard } from "@/components/layout/HistoryGuard";
import { MAIN_ID } from "@/components/main-id";
import { Overlays } from "@/components/overlay/Overlays";
import "./globals.css";

/**
 * No template for the title and no description: a product keeps the title Google knows, and one without a description has
 * no such tag (spec, section 8.4). Both would come from here.
 */
export const metadata: Metadata = { title: "OKS Việt Nam — Thiết bị công nghiệp" };

export default function RootLayout({ children }: { children: ReactNode }) {
  return (
    // The attribute tells Next.js that globals.css has smooth scrolling, which it turns off while it changes the page.
    <html lang="vi" data-scroll-behavior="smooth">
      <body>
        <a
          className="fixed top-2 left-2 z-50 -translate-y-20 rounded-control bg-white px-4 py-2 text-14 font-bold text-brand shadow-menu focus:translate-y-0"
          href={`#${MAIN_ID}`}
        >
          Đến nội dung chính
        </a>
        <Header />
        {children}
        <Footer />
        <Overlays />
        {/* It reads the query, which no page has when it is rendered for the cache. */}
        <Suspense>
          <HistoryGuard />
        </Suspense>
      </body>
    </html>
  );
}
