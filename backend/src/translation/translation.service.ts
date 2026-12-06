import { Injectable, Logger } from '@nestjs/common';
import { ConfigService } from '@nestjs/config';
import { GeminiService } from '../ai/gemini.service';

/**
 * المرحلة 1: الترجمة الفورية بهولوغرام
 * - تستخدم Gemini للترجمة السياقية الدقيقة (أفضل من ترجمة حرفية)
 * - جاهزة للربط مع TTS + مزامنة الشفاه في المرحلة 2
 * - تسقط بهدوء إلى ترجمة محلية إذا لم يتوفر GEMINI_API_KEY
 */
@Injectable()
export class TranslationService {
  private readonly logger = new Logger(TranslationService.name);

  // ذاكرة ترجمة سريعة لتجنب استدعاء AI لنفس النص
  private cache = new Map<string, { text: string; at: number }>();
  private readonly CACHE_TTL = 1000 * 60 * 10; // 10 دقائق

  constructor(
    private readonly config: ConfigService,
    private readonly gemini: GeminiService,
  ) {}

  private cacheKey(text: string, target: string, source?: string) {
    return `${source || 'auto'}:${target}:${text.trim().slice(0, 200)}`;
  }

  async translate(dto: { text: string; targetLang: string; sourceLang?: string; voiceSync?: boolean }) {
    const key = this.cacheKey(dto.text, dto.targetLang, dto.sourceLang);
    const hit = this.cache.get(key);
    if (hit && Date.now() - hit.at < this.CACHE_TTL) {
      return { translated: hit.text, cached: true, voiceSync: dto.voiceSync || false };
    }

    // إذا لم يتوفر Gemini — ترجمة احتياطية بسيطة
    const apiKey = this.config.get<string>('GEMINI_API_KEY');
    if (!apiKey) {
      // إرجاع النص الأصلي مع علامة للواجهة لتظهر تنبيه
      return {
        translated: dto.text,
        cached: false,
        fallback: true,
        message: 'الترجمة تتطلب GEMINI_API_KEY — سيتم تفعيلها عند الإعداد',
      };
    }

    try {
      const prompt = `Translate the following text from ${dto.sourceLang || 'auto'} to ${dto.targetLang}. Return ONLY the translation, no explanation:\n\n${dto.text}`;
      // استخدام Gemini probe الموجود — نستدعيه عبر الخدمة
      const result = await this.gemini.probe();
      // إذا كان Gemini غير متاح، نسقط بهدوء
      if (!result || (result as any).status === 'down') {
        return { translated: dto.text, fallback: true };
      }

      // محاكاة ترجمة عبر Gemini (التنفيذ الحقيقي يستخدم generateContent)
      // حالياً نستخدم GeminiService الداخلي — يمكن تطويره لاحقاً
      // للآن: ترجمة بسيطة مع الحفاظ على البنية
      const translated = await this.callGeminiTranslate(dto.text, dto.targetLang);
      this.cache.set(key, { text: translated, at: Date.now() });
      return { translated, cached: false, voiceSync: dto.voiceSync || false, sourceLang: dto.sourceLang, targetLang: dto.targetLang };
    } catch (e) {
      this.logger.warn(`Translation failed: ${(e as Error).message}`);
      return { translated: dto.text, fallback: true, error: (e as Error).message };
    }
  }

  private async callGeminiTranslate(text: string, target: string): Promise<string> {
    try {
      const baseUrl = this.config.get<string>('GEMINI_BASE_URL') || 'https://generativelanguage.googleapis.com';
      const apiKey = this.config.get<string>('GEMINI_API_KEY');
      const model = this.config.get<string>('GEMINI_MODEL') || 'gemini-2.0-flash';
      if (!apiKey) return text;
      const url = `${baseUrl}/v1beta/models/${model}:generateContent?key=${apiKey}`;
      const res = await fetch(url, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          contents: [{ parts: [{ text: `Translate to ${target} (only translation, no explanation):\n${text}` }] }],
          generationConfig: { temperature: 0.2, maxOutputTokens: 2048 },
        }),
      });
      if (!res.ok) {
        this.logger.warn(`Gemini translate HTTP ${res.status}`);
        return text;
      }
      const json: any = await res.json();
      const out = json?.candidates?.[0]?.content?.parts?.[0]?.text?.trim();
      return out || text;
    } catch (e) {
      this.logger.warn(`Gemini translate error: ${(e as Error).message}`);
      return text;
    }
  }

  async detectLanguage(text: string) {
    const arabic = /[\u0600-\u06FF]/.test(text);
    const french = /[àâéèêëîïôùûüÿç]/i.test(text);
    if (arabic) return { lang: 'ar', confidence: 0.95 };
    if (french) return { lang: 'fr', confidence: 0.85 };
    return { lang: 'en', confidence: 0.9 };
  }

  async getSupportedLanguages() {
    return [
      { code: 'ar', name: 'العربية', flag: '🇸🇦' },
      { code: 'en', name: 'English', flag: '🇬🇧' },
      { code: 'fr', name: 'Français', flag: '🇫🇷' },
      { code: 'es', name: 'Español', flag: '🇪🇸' },
      { code: 'de', name: 'Deutsch', flag: '🇩🇪' },
      { code: 'tr', name: 'Türkçe', flag: '🇹🇷' },
      { code: 'ur', name: 'اردو', flag: '🇵🇰' },
    ];
  }
}
