import { Controller, Post, Get, Body, UseGuards } from '@nestjs/common';
import { ApiTags, ApiOperation, ApiBearerAuth } from '@nestjs/swagger';
import { TranslationService } from './translation.service';
import { TranslateDto, DetectLangDto } from './dto/translate.dto';
import { JwtAuthGuard } from '../auth/guards/jwt-auth.guard';

@ApiTags('translation')
@Controller('translation')
export class TranslationController {
  constructor(private readonly translation: TranslationService) {}

  @Get('languages')
  @ApiOperation({ summary: 'قائمة اللغات المدعومة للترجمة الفورية' })
  async languages() {
    return this.translation.getSupportedLanguages();
  }

  @Post('detect')
  @UseGuards(JwtAuthGuard)
  @ApiBearerAuth()
  @ApiOperation({ summary: 'كشف لغة النص تلقائياً' })
  async detect(@Body() dto: DetectLangDto) {
    return this.translation.detectLanguage(dto.text);
  }

  @Post()
  @UseGuards(JwtAuthGuard)
  @ApiBearerAuth()
  @ApiOperation({ summary: 'ترجمة فورية — مع مزامنة شفاه اختيارية' })
  async translate(@Body() dto: TranslateDto) {
    return this.translation.translate(dto);
  }
}
