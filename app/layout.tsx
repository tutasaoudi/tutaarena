import type { Metadata } from "next";

export const metadata: Metadata = {
  title: "tutaarena · Browser-Use Gateway",
  description: "Vercel gateway proxying browser-use tasks to a local qwen3-vl:4b agent on a VPS",
};

export default function RootLayout({ children }: { children: React.ReactNode }) {
  return (
    <html lang="ar" dir="rtl">
      <body>{children}</body>
    </html>
  );
}
