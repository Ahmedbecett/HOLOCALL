import { IsString, IsOptional, IsEnum, IsObject, MaxLength } from 'class-validator';
import { ApiProperty, ApiPropertyOptional } from '@nestjs/swagger';

export class SendMessageDto {
  @ApiProperty({ enum: ['TEXT', 'IMAGE', 'FILE', 'AUDIO', 'LOCATION', 'SYSTEM'] })
  @IsEnum(['TEXT', 'IMAGE', 'FILE', 'AUDIO', 'LOCATION', 'SYSTEM'])
  messageType: 'TEXT' | 'IMAGE' | 'FILE' | 'AUDIO' | 'LOCATION' | 'SYSTEM';

  @ApiPropertyOptional({ description: 'Text content of the message (max 8000 chars)' })
  @IsString()
  @MaxLength(8000)
  @IsOptional()
  content?: string;

  @ApiPropertyOptional({
    description: 'ISO timestamp — schedule delivery (status=scheduled until due)',
  })
  @IsString()
  @IsOptional()
  scheduledAt?: string;

  @ApiPropertyOptional({ description: 'Storage key for uploaded media' })
  @IsString()
  @IsOptional()
  mediaStorageKey?: string;

  @ApiPropertyOptional({ description: 'Additional metadata' })
  @IsObject()
  @IsOptional()
  metadata?: Record<string, any>;
}
