import { IsArray, IsString, IsOptional, IsEnum, IsBoolean, ArrayMaxSize } from 'class-validator';
import { ApiProperty, ApiPropertyOptional } from '@nestjs/swagger';

export class CreateAvatarJobDto {
  @ApiPropertyOptional({
    description:
      'Storage keys (`uploads/<userId>/...`) or DB media keys (`media:<id>`) for uploaded input photos',
    type: [String],
  })
  @IsOptional()
  @IsArray()
  @IsString({ each: true })
  @ArrayMaxSize(4)
  inputFileKeys?: string[];

  @ApiPropertyOptional({
    description:
      'Optional direct base64/data-URI JPEG or PNG photos (1-4 views) for zero-S3 serverless reconstruction',
    type: [String],
  })
  @IsOptional()
  @IsArray()
  @IsString({ each: true })
  @ArrayMaxSize(4)
  photosBase64?: string[];

  @ApiPropertyOptional({ enum: ['LOW', 'MEDIUM', 'HIGH'], default: 'MEDIUM' })
  @IsEnum(['LOW', 'MEDIUM', 'HIGH'])
  @IsOptional()
  qualityLevel?: 'LOW' | 'MEDIUM' | 'HIGH';

  @ApiProperty({ description: 'Version of the consent agreement the user accepted' })
  @IsString()
  consentVersion: string;

  @ApiProperty({
    description:
      'Must be true: photos belong to the user AND the depicted person consented to avatar creation',
  })
  @IsBoolean()
  consentConfirmed: boolean;
}
