import { IsArray, IsString, IsOptional, IsEnum } from 'class-validator';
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
}
