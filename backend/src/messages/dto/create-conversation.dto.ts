import { IsUUID } from 'class-validator';
import { ApiProperty } from '@nestjs/swagger';

export class CreateConversationDto {
  @ApiProperty({ description: 'Other user ID for the conversation' })
  @IsUUID()
  otherUserId: string;
}
