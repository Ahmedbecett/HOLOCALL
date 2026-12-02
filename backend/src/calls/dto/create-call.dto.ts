import { IsUUID, IsEnum } from 'class-validator';
import { ApiProperty } from '@nestjs/swagger';

export class CreateCallDto {
  @ApiProperty({ description: 'Receiver user ID' })
  @IsUUID()
  receiverId: string;

  @ApiProperty({ enum: ['AUDIO', 'VIDEO', 'HOLOGRAM', 'STANDARD', 'AR'], default: 'HOLOGRAM' })
  @IsEnum(['AUDIO', 'VIDEO', 'HOLOGRAM', 'STANDARD', 'AR'])
  callType: 'AUDIO' | 'VIDEO' | 'HOLOGRAM' | 'STANDARD' | 'AR';
}
