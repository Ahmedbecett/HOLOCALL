import { IsEnum, IsOptional, IsString, Length } from 'class-validator';
import { ApiProperty, ApiPropertyOptional } from '@nestjs/swagger';

export class RegisterDeviceDto {
  @ApiProperty({ description: 'Unique device identifier from the client', example: 'a1b2c3d4e5f6' })
  @IsString()
  @Length(8, 128)
  deviceId: string;

  @ApiProperty({ enum: ['ANDROID', 'IOS', 'WEB'] })
  @IsEnum(['ANDROID', 'IOS', 'WEB'])
  platform: 'ANDROID' | 'IOS' | 'WEB';

  @ApiPropertyOptional({
    description: 'FCM push token (register again whenever the token refreshes)',
  })
  @IsString()
  @IsOptional()
  @Length(1, 4096)
  pushToken?: string;

  @ApiPropertyOptional({ description: 'Human-friendly device name', example: 'Pixel 8' })
  @IsString()
  @IsOptional()
  @Length(1, 100)
  deviceName?: string;

  @ApiPropertyOptional({ description: 'Device model', example: 'Pixel 8 (shakitu)' })
  @IsString()
  @IsOptional()
  @Length(1, 100)
  deviceModel?: string;
}
