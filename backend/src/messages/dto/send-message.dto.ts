import { IsString, IsOptional, IsEnum, IsObject } from 'class-validator';
import { ApiProperty, ApiPropertyOptional } from '@nestjs/swagger';

export class SendMessageDto {
  @ApiProperty({ enum: ['TEXT', 'IMAGE', 'FILE', 'AUDIO', 'SYSTEM'] })
  @IsEnum(['TEXT', 'IMAGE', 'FILE', 'AUDIO', 'SYSTEM'])
  messageType: 'TEXT' | 'IMAGE' | 'FILE' | 'AUDIO' | 'SYSTEM';

  @ApiPropertyOptional({ description: 'Text content of the message' })
  @IsString()
  @IsOptional()
  content?: string;

  @ApiPropertyOptional({ description: 'Storage key for uploaded media' })
  @IsString()
  @IsOptional()
  mediaStorageKey?: string;

  @ApiPropertyOptional({ description: 'Additional metadata' })
  @IsObject()
  @IsOptional()
  metadata?: Record<string, any>;
}
