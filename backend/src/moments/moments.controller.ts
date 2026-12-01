import { Body, Controller, Delete, Get, Param, Post } from '@nestjs/common';
import { ApiBearerAuth, ApiOperation, ApiTags } from '@nestjs/swagger';
import { CurrentUser } from '../common/decorators/current-user.decorator';
import { MomentsService } from './moments.service';
import { IsIn, IsOptional, IsString, IsUUID, MaxLength } from 'class-validator';
import { ApiProperty, ApiPropertyOptional } from '@nestjs/swagger';

export class CreateMomentDto {
  @ApiProperty({ enum: ['TEXT', 'IMAGE'] })
  @IsIn(['TEXT', 'IMAGE'])
  kind: string;

  @ApiPropertyOptional()
  @IsOptional()
  @IsString()
  @MaxLength(2000)
  text?: string;

  @ApiPropertyOptional()
  @IsOptional()
  @IsUUID()
  mediaId?: string;
}

@ApiTags('moments')
@ApiBearerAuth()
@Controller('moments')
export class MomentsController {
  constructor(private readonly momentsService: MomentsService) {}

  @Post()
  @ApiOperation({ summary: 'Create a 24h moment (text or image) for friends' })
  create(@CurrentUser('id') userId: string, @Body() dto: CreateMomentDto) {
    return this.momentsService.create(userId, dto);
  }

  @Get()
  @ApiOperation({ summary: 'Active moments of me + my friends (expiresAt > now)' })
  list(@CurrentUser('id') userId: string) {
    return this.momentsService.list(userId);
  }

  @Post(':id/view')
  @ApiOperation({ summary: 'Mark a moment as viewed' })
  view(@CurrentUser('id') userId: string, @Param('id') momentId: string) {
    return this.momentsService.view(userId, momentId);
  }

  @Get(':id/viewers')
  @ApiOperation({ summary: 'Viewers of my moment' })
  viewers(@CurrentUser('id') userId: string, @Param('id') momentId: string) {
    return this.momentsService.viewers(userId, momentId);
  }

  @Delete(':id')
  @ApiOperation({ summary: 'Delete my moment' })
  remove(@CurrentUser('id') userId: string, @Param('id') momentId: string) {
    return this.momentsService.remove(userId, momentId);
  }
}
