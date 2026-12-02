import { ApiProperty } from '@nestjs/swagger';
import { IsString, MaxLength, MinLength } from 'class-validator';

export class CustomizationFromDescriptionDto {
  @ApiProperty({
    description:
      'Free-text self description in any language — converted to avatar customization by AI',
    example: 'شعري أسود مجعد وألبس جاكيت جلد أسود وأحذية رياضية بيضاء',
  })
  @IsString()
  @MinLength(3)
  @MaxLength(500)
  description: string;
}
