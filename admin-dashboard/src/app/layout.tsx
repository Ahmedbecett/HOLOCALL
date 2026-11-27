import type { Metadata } from 'next';
import './globals.css';

export const metadata: Metadata = {
  title: 'HOLOCALL Admin Dashboard',
  description: 'HOLOCALL Platform Administration',
};

export default function RootLayout({
  children,
}: {
  children: React.ReactNode;
}) {
  return (
    <html lang="en">
      <body className="bg-[#090B12] text-white font-sans">
        {children}
      </body>
    </html>
  );
}
