import { IsString, IsOptional, IsEnum, IsNumber, MaxLength, IsUUID } from 'class-validator';
import { ApiProperty, ApiPropertyOptional } from '@nestjs/swagger';

export enum RecordingStatus {
  RECORDING = 'RECORDING',
  SAVED = 'SAVED',
  ARCHIVED = 'ARCHIVED',
}

export class CreateRecordingDto {
  @ApiProperty({ description: 'معرف المكالمة' })
  @IsUUID()
  callId!: string;

  @ApiPropertyOptional({ description: 'عنوان التسجيل', example: 'مكالمة مع أحمد - مشروع HOLOCALL' })
  @IsOptional()
  @IsString()
  @MaxLength(120)
  title?: string;
}

export class UpdateRecordingDto {
  @ApiPropertyOptional()
  @IsOptional()
  @IsString()
  @MaxLength(120)
  title?: string;

  @ApiPropertyOptional({ enum: RecordingStatus })
  @IsOptional()
  @IsEnum(RecordingStatus)
  status?: RecordingStatus;
}
