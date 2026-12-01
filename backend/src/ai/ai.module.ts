import { Module } from '@nestjs/common';
import { GeminiService } from './gemini.service';
import { AiController } from './ai.controller';

/**
 * AI integrations for HOLOCALL.
 * Gemini is optional: without GEMINI_API_KEY every dependent feature
 * degrades gracefully (no AI analysis, app behavior unchanged).
 */
@Module({
  controllers: [AiController],
  providers: [GeminiService],
  exports: [GeminiService],
})
export class AiModule {}
