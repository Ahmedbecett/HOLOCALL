import { ApiPropertyOptional } from '@nestjs/swagger';
import { IsEnum, IsIn, IsOptional, IsString, MaxLength, ValidateNested } from 'class-validator';
import { Type } from 'class-transformer';

const OUTFIT_STYLES = ['CASUAL', 'FORMAL', 'SPORT', 'TRADITIONAL', 'TECHWEAR'] as const;
const POSES = ['RELAXED', 'CONFIDENT', 'FRIENDLY', 'ATTENTIVE', 'CELEBRATION'] as const;
const BACKGROUNDS = ['STUDIO', 'GRADIENT', 'OFFICE', 'OUTDOOR', 'NEBULA', 'SUNSET'] as const;

class OutfitDto {
  @ApiPropertyOptional({ enum: OUTFIT_STYLES })
  @IsEnum(OUTFIT_STYLES)
  @IsOptional()
  style?: (typeof OUTFIT_STYLES)[number];

  @ApiPropertyOptional({ description: 'Primary clothing color hex', example: '#1E293B' })
  @IsString()
  @IsOptional()
  @MaxLength(9)
  primaryColor?: string;

  @ApiPropertyOptional({ description: 'Secondary clothing color hex' })
  @IsString()
  @IsOptional()
  @MaxLength(9)
  secondaryColor?: string;

  @ApiPropertyOptional({ enum: ['SNEAKERS', 'SHOES', 'BOOTS', 'SANDALS'] })
  @IsEnum(['SNEAKERS', 'SHOES', 'BOOTS', 'SANDALS'])
  @IsOptional()
  shoes?: string;

  @ApiPropertyOptional({ enum: ['NONE', 'GLASSES', 'HAT', 'HEADPHONES'] })
  @IsEnum(['NONE', 'GLASSES', 'HAT', 'HEADPHONES'])
  @IsOptional()
  accessory?: string;
}

class AppearanceDto {
  @ApiPropertyOptional({ description: 'Hair style preset key' })
  @IsString()
  @IsOptional()
  @MaxLength(40)
  hairStyle?: string;

  @ApiPropertyOptional({ description: 'Hair color hex' })
  @IsString()
  @IsOptional()
  @MaxLength(9)
  hairColor?: string;

  @ApiPropertyOptional({ description: 'Eye color hex' })
  @IsString()
  @IsOptional()
  @MaxLength(9)
  eyeColor?: string;

  @ApiPropertyOptional({ description: 'Skin tone preset key', example: 'TONE_03' })
  @IsString()
  @IsOptional()
  @MaxLength(20)
  skinTone?: string;

  @ApiPropertyOptional({ description: 'Body build preset key', example: 'BUILD_AVERAGE' })
  @IsString()
  @IsOptional()
  @MaxLength(20)
  bodyBuild?: string;
}

class PoseDto {
  @ApiPropertyOptional({ enum: POSES })
  @IsEnum(POSES)
  @IsOptional()
  style?: (typeof POSES)[number];

  @ApiPropertyOptional({ description: 'Standing orientation angle in degrees (0-360)', example: 0 })
  @IsOptional()
  @IsIn([0, 15, 30, 45, 60, 90, 180, 270, 315, 330, 345, 360])
  facingAngle?: number;
}

class BackgroundDto {
  @ApiPropertyOptional({ enum: BACKGROUNDS })
  @IsEnum(BACKGROUNDS)
  @IsOptional()
  scene?: (typeof BACKGROUNDS)[number];

  @ApiPropertyOptional({ description: 'Custom backdrop color hex (STUDIO/GRADIENT only)' })
  @IsString()
  @IsOptional()
  @MaxLength(9)
  color?: string;
}

export class UpdateAvatarCustomizationDto {
  @ApiPropertyOptional({ type: OutfitDto, description: 'Clothing selection' })
  @IsOptional()
  @ValidateNested()
  @Type(() => OutfitDto)
  outfit?: OutfitDto;

  @ApiPropertyOptional({ type: AppearanceDto, description: 'Appearance overrides' })
  @IsOptional()
  @ValidateNested()
  @Type(() => AppearanceDto)
  appearance?: AppearanceDto;

  @ApiPropertyOptional({ type: PoseDto, description: 'Standing pose' })
  @IsOptional()
  @ValidateNested()
  @Type(() => PoseDto)
  pose?: PoseDto;

  @ApiPropertyOptional({ type: BackgroundDto, description: 'Call background scene' })
  @IsOptional()
  @ValidateNested()
  @Type(() => BackgroundDto)
  background?: BackgroundDto;
}
