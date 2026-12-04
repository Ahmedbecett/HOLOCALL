import { ApiProperty } from '@nestjs/swagger';
import { IsString, Length, Matches } from 'class-validator';

export class RequestPhoneOtpDto {
  @ApiProperty({ example: '+213555012345', description: 'E.164 phone number' })
  @IsString()
  @Matches(/^\+[1-9]\d{7,14}$/, { message: 'phone must be an E.164 number like +213555012345' })
  phone: string;
}

export class VerifyPhoneOtpDto extends RequestPhoneOtpDto {
  @ApiProperty({ example: '123456' })
  @IsString()
  @Length(6, 6)
  code: string;
}
