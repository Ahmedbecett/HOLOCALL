import { ApiProperty } from '@nestjs/swagger';
import { IsString, IsUUID, MaxLength, IsOptional } from 'class-validator';

export class SetNicknameDto {
  @ApiProperty({ description: 'Member whose nickname is being changed' })
  @IsUUID()
  targetUserId: string;

  @ApiProperty({
    description: 'New nickname (1..60 chars). Send an empty string to clear it.',
    required: false,
  })
  @IsString()
  @IsOptional()
  @MaxLength(60)
  nickname?: string;
}
