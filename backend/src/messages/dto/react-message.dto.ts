import { IsString, MaxLength } from 'class-validator';
import { ApiProperty } from '@nestjs/swagger';

export class ReactMessageDto {
  @ApiProperty({ description: 'Emoji reaction (send the same emoji again to remove)' })
  @IsString()
  @MaxLength(8)
  emoji: string;
}
