import { IsUUID, IsOptional, IsArray, IsString, ArrayMaxSize, MaxLength } from 'class-validator';
import { ApiProperty, ApiPropertyOptional } from '@nestjs/swagger';

export class CreateConversationDto {
  @ApiPropertyOptional({ description: 'Other user ID for a DIRECT conversation' })
  @IsOptional()
  @IsUUID()
  otherUserId?: string;

  @ApiPropertyOptional({ description: 'Accepted friend IDs for a GROUP conversation' })
  @IsOptional()
  @IsArray()
  @IsUUID('each', { each: true })
  @ArrayMaxSize(20)
  groupMemberIds?: string[];

  @ApiPropertyOptional({ description: 'Group display name' })
  @IsOptional()
  @IsString()
  @MaxLength(80)
  groupName?: string;
}
