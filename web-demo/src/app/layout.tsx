import type { Metadata } from 'next';
import './globals.css';

export const metadata: Metadata = {
  title: 'HOLOCALL — حضور أقرب، أينما كنت',
  description: 'مساحة تواصل تفاعلية لتخصيص مجسمك الرقمي ومكالمات الحضور ثلاثي الأبعاد، مع احترام الموافقة والخصوصية.',
};

export default function RootLayout({
  children,
}: {
  children: React.ReactNode;
}) {
  return (
    <html lang="en" dir="ltr">
      <body className="bg-[#090B12] text-white font-sans">
        {children}
      </body>
    </html>
  );
}
