import { IsString, IsOptional, IsObject, MaxLength } from 'class-validator';
import { ApiPropertyOptional } from '@nestjs/swagger';

export class UpdateProfileDto {
  @ApiPropertyOptional({ maxLength: 500 })
  @IsString()
  @IsOptional()
  @MaxLength(500)
  bio?: string;

  @ApiPropertyOptional({ example: 'DZ' })
  @IsString()
  @IsOptional()
  @MaxLength(5)
  countryCode?: string;

  @ApiPropertyOptional({ example: 'ar' })
  @IsString()
  @IsOptional()
  @MaxLength(10)
  language?: string;

  @ApiPropertyOptional()
  @IsObject()
  @IsOptional()
  privacySettings?: Record<string, any>;

  @ApiPropertyOptional()
  @IsString()
  @IsOptional()
  profileImageKey?: string;
}
