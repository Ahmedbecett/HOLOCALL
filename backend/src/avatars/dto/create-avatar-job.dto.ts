import { IsArray, IsString, IsOptional, IsEnum, IsBoolean } from 'class-validator';
import { ApiProperty, ApiPropertyOptional } from '@nestjs/swagger';

export class CreateAvatarJobDto {
  @ApiProperty({ description: 'Storage keys for uploaded input files', type: [String] })
  @IsArray()
  @IsString({ each: true })
  inputFileKeys: string[];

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
