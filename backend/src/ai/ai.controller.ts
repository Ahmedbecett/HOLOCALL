import { BadRequestException, Body, Controller, Get, Post } from '@nestjs/common';
import { ApiBearerAuth, ApiOperation, ApiTags } from '@nestjs/swagger';
import { IsString, MaxLength } from 'class-validator';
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
      const lines = messages
        .reverse()
        .map((m) => {
          const payload = (m.encryptedPayload || {}) as Record<string, unknown>;
          const content = typeof payload.content === 'string' ? payload.content : `[${m.messageType}]`;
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
