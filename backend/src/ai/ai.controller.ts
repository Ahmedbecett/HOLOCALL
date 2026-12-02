import { BadRequestException, Body, Controller, Get, NotFoundException, Post } from '@nestjs/common';
import { ApiBearerAuth, ApiOperation, ApiTags } from '@nestjs/swagger';
import { IsOptional, IsString, MaxLength } from 'class-validator';
import { ApiProperty, ApiPropertyOptional } from '@nestjs/swagger';
import { GeminiService } from './gemini.service';
import { PrismaService } from '../common/prisma/prisma.service';
import { CurrentUser } from '../common/decorators/current-user.decorator';

export class TranslateDto {
  @ApiProperty()
  @IsString()
  @MaxLength(4000)
  text: string;

  @ApiProperty({ description: 'Target language, e.g. ar, en, fr' })
  @IsString()
  @MaxLength(40)
  target: string;
}

export class SummarizeDto {
  @ApiPropertyOptional({ description: 'Conversation to summarize (last 50 messages)' })
  conversationId?: string;

  @ApiPropertyOptional({ description: 'Or raw text to summarize' })
  @IsOptional()
  @IsString()
  @MaxLength(8000)
  text?: string;
}

@ApiTags('ai')
@ApiBearerAuth()
@Controller('ai')
export class AiController {
  constructor(
    private readonly gemini: GeminiService,
    private readonly prisma: PrismaService,
  ) {}

  @Get('status')
  @ApiOperation({ summary: 'Whether AI features are configured on the server' })
  status() {
    return { configured: this.gemini.isConfigured };
  }

  @Post('translate')
  @ApiOperation({ summary: 'Translate text to the target language' })
  async translate(@Body() dto: TranslateDto) {
    const out = await this.gemini.generateText(
      `Translate the following text into ${dto.target}. Reply ONLY with the translation, no explanations:\n\n${dto.text}`,
    );
    if (!out) {
      return { ok: false, reason: 'AI not configured' };
    }
    return { ok: true, translated: out.trim() };
  }

  @Post('transcribe')
  @ApiOperation({ summary: 'Speech-to-text on a voice note (A: STT, consent-gated Gemini)' })
  async transcribe(
    @CurrentUser('id') userId: string,
    @Body() body: { mediaId?: string; language?: string },
  ) {
    if (!this.gemini.isConfigured) return { ok: false, reason: 'AI not configured' };
    const mediaId = String(body?.mediaId || '');
    if (!mediaId) throw new BadRequestException('mediaId required');
    const media = await this.prisma.media.findFirst({ where: { id: mediaId, ownerId: userId } });
    if (!media) throw new NotFoundException('Media not found');
    const sizeOk = media.size <= 10 * 1024 * 1024;
    if (!sizeOk) return { ok: false, reason: 'Audio too large for transcription (10MB limit)' };
    const text = await this.gemini.generateParts([
      {
        text: 'Transcribe this voice note verbatim. Reply ONLY with the transcript in its original language. If it is mostly silence/noise reply exactly: [no speech]',
      },
      {
        inline_data: {
          mime_type: media.mime || 'audio/aac',
          data: Buffer.from(media.data).toString('base64'),
        },
      },
    ]);
    if (!text) return { ok: false, reason: 'AI unavailable' };
    return { ok: true, text: text.trim(), language: body?.language || null };
  }

  @Post('summarize-voice')
  @ApiOperation({ summary: 'Transcribe + summarize a voice note (B: voice-note summaries)' })
  async summarizeVoice(@CurrentUser('id') userId: string, @Body() body: { mediaId?: string }) {
    const t = await this.transcribe(userId, body);
    if (!t.ok) return t;
    const transcript = String(t.text || '');
    if (transcript === '[no speech]')
      return { ok: true, transcript, summary: '', isVoiceSummary: true };
    const out = await this.gemini.generateText(
      `Summarize this transcript in at most 2 short sentences, same language as the transcript:\n\n${transcript.slice(0, 4000)}`,
    );
    if (!out) return { ok: false, reason: 'AI unavailable' };
    return { ok: true, transcript, summary: out.trim(), isVoiceSummary: true };
  }

  @Post('suggest-replies')
  @ApiOperation({ summary: '3 smart reply suggestions from recent chat context (B)' })
  async suggestReplies(
    @CurrentUser('id') userId: string,
    @Body() body: { conversationId?: string },
  ) {
    if (!this.gemini.isConfigured)
      return { ok: false, reason: 'AI not configured', suggestions: [] };
    const conversationId = String(body?.conversationId || '');
    const membership = await this.prisma.conversationMember.findFirst({
      where: { conversationId, userId },
    });
    if (!membership) throw new BadRequestException('Not a member of this conversation');
    const messages = await this.prisma.message.findMany({
      where: { conversationId, deletedAt: null, status: { not: 'scheduled' } },
      orderBy: { createdAt: 'desc' },
      take: 8,
      select: { senderId: true, messageType: true, encryptedPayload: true },
    });
    const lines = messages
      .reverse()
      .map((m: { senderId: string; messageType: string; encryptedPayload: unknown }) => {
        const payload = (m.encryptedPayload || {}) as Record<string, unknown>;
        const who = m.senderId === userId ? 'ME' : 'THEM';
        const content = typeof payload.content === 'string' ? payload.content : `[${m.messageType}]`;
        return `${who}: ${content}`.slice(0, 200);
      });
    const out = await this.gemini.generateText(
      'Suggest 3 short natural chat replies I could send next, matching the conversation language and tone. ' +
        'Reply ONLY with a JSON array of exactly 3 strings, no keys, no explanations.\n\n' +
        lines.join('\n'),
    );
    if (!out) return { ok: false, reason: 'AI unavailable', suggestions: [] };
    const match = out.match(/\[[\s\S]*\]/);
    let suggestions: string[] = [];
    try {
      const parsed = JSON.parse(match ? match[0] : out);
      if (Array.isArray(parsed))
        suggestions = parsed.filter((x) => typeof x === 'string').slice(0, 3);
    } catch {
      return { ok: false, reason: 'AI returned unusable suggestions', suggestions: [] };
    }
    return { ok: suggestions.length > 0, suggestions, isSuggestion: true };
  }

  @Post('rephrase')
  @ApiOperation({ summary: 'Rephrase text in a chosen tone (B)' })
  async rephrase(@Body() dto: { text?: string; tone?: string }) {
    const text = String(dto?.text || '')
      .trim()
      .slice(0, 1500);
    const tone = String(dto?.tone || 'friendly');
    if (!text) throw new BadRequestException('text required');
    const out = await this.gemini.generateText(
      `Rephrase the following message in a ${tone} tone, keeping the original language and meaning. Reply ONLY with the rephrased message:\n\n${text}`,
    );
    if (!out) return { ok: false, reason: 'AI not configured' };
    return { ok: true, rephrased: out.trim() };
  }

  @Post('summarize')
  @ApiOperation({ summary: 'Summarize a conversation (or raw text)' })
  async summarize(@CurrentUser('id') userId: string, @Body() dto: SummarizeDto) {
    let text = dto.text?.trim() || '';
    if (!text && dto.conversationId) {
      const membership = await this.prisma.conversationMember.findFirst({
        where: { conversationId: dto.conversationId, userId },
      });
      if (!membership) {
        throw new BadRequestException('Not a member of this conversation');
      }
      const messages = await this.prisma.message.findMany({
        where: { conversationId: dto.conversationId, deletedAt: null },
        orderBy: { createdAt: 'desc' },
        take: 50,
        select: { senderId: true, messageType: true, encryptedPayload: true },
      });
      const lines = messages.reverse().map((m) => {
        const payload = (m.encryptedPayload || {}) as Record<string, unknown>;
        const content =
          typeof payload.content === 'string' ? payload.content : `[${m.messageType}]`;
        return `- ${m.senderId.slice(0, 6)}: ${content}`;
      });
      text = lines.join('\n');
    }
    if (!text) {
      throw new BadRequestException('Nothing to summarize');
    }
    const out = await this.gemini.generateText(
      `Summarize this chat conversation in 3 concise bullet points. Reply with the bullets only:\n\n${text}`,
    );
    if (!out) {
      return { ok: false, reason: 'AI not configured' };
    }
    return { ok: true, summary: out.trim() };
  }
}
