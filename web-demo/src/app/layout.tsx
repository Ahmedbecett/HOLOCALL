import type { Metadata } from 'next';
import './globals.css';

export const metadata: Metadata = {
  title: 'HOLOCALL - See the person. Feel the presence.',
  description: 'HOLOCALL - Social communication platform with realistic 3D digital human avatars',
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
