import type { Metadata, Viewport } from 'next';
import './globals.css';

export const metadata: Metadata = {
  metadataBase: new URL(process.env.APP_URL || 'https://holocall-live.vercel.app'),
  title: 'HOLOCALL — حضور حقيقي، الآن',
  description:
    'HOLOCALL 2.0 — تطبيق الحضور الهولوغرافي: مكالمات WebRTC حقيقية، محادثات فورية، شخصيات ذكاء اصطناعي بحضور ثلاثي الأبعاد.',
  icons: {
    icon: [
      { url: '/icons/favicon-32.png', sizes: '32x32', type: 'image/png' },
      { url: '/icons/favicon-16.png', sizes: '16x16', type: 'image/png' },
    ],
    apple: [{ url: '/icons/apple-touch-icon.png', sizes: '180x180' }],
  },
  openGraph: {
    title: 'HOLOCALL — حضور حقيقي، الآن',
    description: 'مكالمات حضور ثلاثي الأبعاد تعمل فعليًا من المتصفح.',
    images: ['/icons/holocall-icon.png'],
  },
  manifest: '/manifest.json',
};

export const viewport: Viewport = {
  themeColor: '#070a12',
  width: 'device-width',
  initialScale: 1,
  maximumScale: 1,
};

export default function RootLayout({ children }: { children: React.ReactNode }) {
  return (
    <html lang="ar" dir="rtl" suppressHydrationWarning>
      <head>
        <link rel="preconnect" href="https://fonts.googleapis.com" />
        <link rel="preconnect" href="https://fonts.gstatic.com" crossOrigin="anonymous" />
        <link
          href="https://fonts.googleapis.com/css2?family=IBM+Plex+Sans+Arabic:wght@400;500;600;700&family=Space+Grotesk:wght@500;600;700&display=swap"
          rel="stylesheet"
        />
      </head>
      <body className="app-bg min-h-screen">{children}</body>
    </html>
  );
}
