import type { Metadata } from 'next';
import './globals.css';

export const metadata: Metadata = {
  title: 'HOLOCALL — حضور أقرب، أينما كنت',
  description: 'منصة تواصل هولوغرافي ثلاثي الأبعاد — مكالمات حضورية تحترم الخصوصية والموافقة، بجودة تضاهي المنصات الكبرى.',
  icons: {
    icon: [
      { url: '/favicon.ico', sizes: '32x32' },
      { url: '/icons/favicon-32.png', sizes: '32x32', type: 'image/png' },
      { url: '/icons/favicon-16.png', sizes: '16x16', type: 'image/png' },
    ],
    apple: [{ url: '/icons/apple-touch-icon.png', sizes: '180x180' }],
  },
  openGraph: {
    title: 'HOLOCALL — حضور أقرب، أينما كنت',
    description: 'مكالمات هولوغرافية ثلاثية الأبعاد — حضور حقيقي، خصوصية حقيقية',
    images: ['/icons/holocall-icon.png'],
  },
  manifest: '/manifest.json',
  themeColor: '#0a0c14',
};

export default function RootLayout({ children }: { children: React.ReactNode }) {
  return (
    <html lang="ar" dir="rtl">
      <head>
        <link rel="preconnect" href="https://fonts.googleapis.com" />
      </head>
      <body className="bg-[#070A12] text-white antialiased selection:bg-[#8b75ff]/30">
        {children}
      </body>
    </html>
  );
}
