import { Body, Controller, Get, HttpCode, Post, ServiceUnavailableException } from '@nestjs/common';
import {
  ApiBearerAuth,
  ApiOperation,
  ApiProperty,
  ApiPropertyOptional,
  ApiTags,
} from '@nestjs/swagger';

import { GeminiService } from '../ai/gemini.service';
import { IsArray, IsOptional, IsString, MaxLength } from 'class-validator';
import { CompanionService, CompanionTurn } from './companion.service';

export class CompanionChatDto {
  @ApiProperty({ example: 'nova', description: 'Persona id from /ai/companion/personas' })
  @IsString()
  @MaxLength(40)
  personaId: string;

  @ApiProperty({
    type: 'array',
    description: 'Last turns, oldest first. [{ role: "user"|"assistant", text }]',
  })
  @IsArray()
  messages: CompanionTurn[];

  @ApiPropertyOptional({ example: 'ar', description: 'Device language (BCP-47)' })
  @IsOptional()
  @IsString()
  @MaxLength(20)
  language?: string;
}

/**
 * SYSTEM A — HOLOCALL AI 3D Companion (digital human).
 *
 * Deliberately separate from `messages`, `calls`, `contacts` and `moments`:
 * this controller only talks to Gemini, never to the user/chat tables, so the
 * AI persona can never be mixed with real people or real conversations.
 */
@ApiTags('ai-companion')
@ApiBearerAuth()
@Controller('ai/companion')
export class CompanionController {
  constructor(
    private readonly companion: CompanionService,
    private readonly gemini: GeminiService,
  ) {}

  @Get('personas')
  @ApiOperation({ summary: 'Available AI companion personas (display data only)' })
  personas() {
    return {
      ok: true,
      configured: this.companion.isConfigured,
      personas: this.companion.listPersonas(),
    };
  }

  @Post('chat')
  @HttpCode(200)
  @ApiOperation({ summary: 'One reply from the AI companion (Gemini, stateless)' })
  async chat(@Body() dto: CompanionChatDto) {
    // Distinguish "no key on the server" from "the provider refused/failed":
    // they need completely different fixes, so they get different reasons.
    if (!this.companion.isConfigured) {
      throw new ServiceUnavailableException({
        ok: false,
        reason: 'ai_not_configured',
        message: 'GEMINI_API_KEY is not set on the server — the AI companion is disabled.',
      });
    }
    const out = await this.companion.reply(dto.personaId, dto.messages, dto.language);
    if (!out) {
      // The key exists but Gemini did not answer (invalid key, quota, wrong
      // model name, upstream outage) — say that instead of blaming the key.
      // Real cause (no secrets): the provider status and what it means, so the
      // app can show a retryable sentence instead of a silent failure.
      const failure = this.gemini.lastFailureReason;
      throw new ServiceUnavailableException({
        ok: false,
        reason: 'ai_upstream_error',
        retryable: true,
        providerStatus: failure?.status ?? 0,
        message: (failure?.hint ??
          'مزوّد الذكاء الاصطناعي لم يُجب') + ' — أعد المحاولة بعد لحظات',
        messageEn: failure?.hint ?? 'The AI provider did not answer — try again shortly',
      });
    }
    return out;
  }
}
