import { IsString, IsOptional, IsIn, MaxLength } from 'class-validator';
import { ApiProperty, ApiPropertyOptional } from '@nestjs/swagger';

export class TranslateDto {
  @ApiProperty({ description: 'النص المراد ترجمته', example: 'مرحبا كيف حالك؟' })
  @IsString()
  @MaxLength(5000)
  text!: string;

  @ApiPropertyOptional({ description: 'من لغة', example: 'ar', default: 'auto' })
  @IsOptional()
  @IsString()
  sourceLang?: string = 'auto';

  @ApiProperty({ description: 'إلى لغة', example: 'en' })
  @IsString()
  @IsIn(['ar', 'en', 'fr', 'es', 'de', 'tr', 'ur', 'auto'])
  targetLang!: string;

  @ApiPropertyOptional({ description: 'هل الترجمة صوتية مع مزامنة الشفاه', default: false })
  @IsOptional()
  voiceSync?: boolean;
}

export class DetectLangDto {
  @ApiProperty({ example: 'Hello world' })
  @IsString()
  @MaxLength(5000)
  text!: string;
}
