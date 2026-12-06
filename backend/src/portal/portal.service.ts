import { Injectable } from '@nestjs/common';

/**
 * المرحلة 5: وضع البوابة — خلفيات حية
 * يغير المشهد حول المجسم بدون WebRTC إضافي — مجرد خلفية مرئية
 */
@Injectable()
export class PortalService {
  getPortals() {
    return [
      { id: 'none', name: 'بدون', ar: 'بدون', preview: 'transparent', premium: false },
      { id: 'paris-cafe', name: 'Paris Café', ar: 'مقهى باريس', preview: 'linear-gradient(135deg,#2a1a3a,#1a2a4a)', premium: false, bg: '/hero-hologram.jpg' },
      { id: 'dubai-night', name: 'Dubai Night', ar: 'دبي ليلاً', preview: 'linear-gradient(135deg,#0f2a5a,#1a0a2e)', premium: false },
      { id: 'tokyo-neon', name: 'Tokyo Neon', ar: 'طوكيو نيون', preview: 'linear-gradient(135deg,#ff2e88,#4a1a6b)', premium: true },
      { id: 'space-station', name: 'Space Station', ar: 'محطة فضاء', preview: 'linear-gradient(135deg,#0a0f2a,#1a3a5a)', premium: true },
      { id: 'forest-temple', name: 'Forest Temple', ar: 'معبد الغابة', preview: 'linear-gradient(135deg,#0f2a1a,#2a3a0f)', premium: true },
      { id: 'holocall-lab', name: 'HOLOCALL Lab', ar: 'مختبر HOLOCALL', preview: 'radial-gradient(ellipse at center,#1a1840,#070a12)', premium: false },
    ];
  }
}
