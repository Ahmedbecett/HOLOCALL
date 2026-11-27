import { DevicePlatform } from '@prisma/client';
import { IsEnum, IsOptional, IsString, MaxLength, MinLength } from 'class-validator';

export class RegisterDeviceDto {
  @IsString()
  @MinLength(6)
  @MaxLength(256)
  deviceId: string;

  @IsEnum(DevicePlatform)
  platform: DevicePlatform;

  @IsString()
  @MinLength(20)
  @MaxLength(4096)
  pushToken: string;

  @IsOptional()
  @IsString()
  @MaxLength(120)
  deviceName?: string;
}
