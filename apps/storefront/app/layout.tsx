import type { Metadata } from "next";
import type { ReactNode } from "react";
import "./globals.css";

/**
 * No template for the title and no description: a product keeps the title Google knows, and one without a description has
 * no such tag (spec, section 8.4). Both would come from here.
 */
export const metadata: Metadata = { title: "OKS Việt Nam — Thiết bị công nghiệp" };

export default function RootLayout({ children }: { children: ReactNode }) {
  return (
    <html lang="vi">
      <body>{children}</body>
    </html>
  );
}
