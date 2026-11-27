import { IsUUID, IsEnum, IsOptional, IsString, MaxLength } from 'class-validator';
import { ApiProperty, ApiPropertyOptional } from '@nestjs/swagger';

export class CreateReportDto {
  @ApiProperty({ description: 'ID of the user being reported' })
  @IsUUID()
  reportedUserId: string;

  @ApiProperty({ enum: ['IMPERSONATION', 'HARASSMENT', 'INAPPROPRIATE_CONTENT', 'SPAM', 'OTHER'] })
  @IsEnum(['IMPERSONATION', 'HARASSMENT', 'INAPPROPRIATE_CONTENT', 'SPAM', 'OTHER'])
  reportType: 'IMPERSONATION' | 'HARASSMENT' | 'INAPPROPRIATE_CONTENT' | 'SPAM' | 'OTHER';

  @ApiPropertyOptional({ description: 'Additional description' })
  @IsString()
  @IsOptional()
  @MaxLength(2000)
  description?: string;
}
