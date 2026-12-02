import {
  Body,
  Controller,
  Delete,
  ForbiddenException,
  Get,
  HttpCode,
  HttpStatus,
  NotFoundException,
  Param,
  Post,
  Query,
} from '@nestjs/common';
import { ApiBearerAuth, ApiOperation, ApiQuery, ApiTags } from '@nestjs/swagger';
import { IsIn, IsInt, IsOptional, IsString, MaxLength, Max, Min } from 'class-validator';
import { ApiProperty, ApiPropertyOptional } from '@nestjs/swagger';
import { RoomsService } from './rooms.service';
import { CurrentUser } from '../common/decorators/current-user.decorator';

export class CreateRoomDto {
  @ApiProperty({ description: 'Room name' })
  @IsString()
  @MaxLength(80)
  name: string;

  @ApiPropertyOptional({ description: 'Room topic' })
  @IsOptional()
  @IsString()
  @MaxLength(200)
  topic?: string;

  @ApiPropertyOptional({ description: 'Max simultaneous speakers', default: 8 })
  @IsOptional()
  @IsInt()
  @Min(2)
  @Max(50)
  maxSpeakers?: number;
}

@ApiTags('rooms')
@Controller('rooms')
@ApiBearerAuth()
export class RoomsController {
  constructor(private readonly roomsService: RoomsService) {}

  @Post()
  @HttpCode(HttpStatus.CREATED)
  @ApiOperation({ summary: 'Create a HOLO Room (voice room)' })
  async create(@CurrentUser('id') userId: string, @Body() dto: CreateRoomDto) {
    return this.roomsService.create(userId, dto);
  }

  @Get()
  @ApiOperation({ summary: 'List active rooms' })
  @ApiQuery({ name: 'mine', required: false })
  async list(@CurrentUser('id') userId: string, @Query('mine') mine?: string) {
    return this.roomsService.list(userId, mine === '1' || mine === 'true');
  }

  @Get(':id')
  @ApiOperation({ summary: 'Room details incl. live participants' })
  async get(@CurrentUser('id') userId: string, @Param('id') id: string) {
    return this.roomsService.getRoom(userId, id);
  }

  @Post(':id/join')
  @ApiOperation({ summary: 'Join a room (creates/refreshes participant; role host|speaker|listener)' })
  async join(@CurrentUser('id') userId: string, @Param('id') id: string) {
    return this.roomsService.join(userId, id);
  }

  @Post(':id/leave')
  @ApiOperation({ summary: 'Leave a room' })
  async leave(@CurrentUser('id') userId: string, @Param('id') id: string) {
    return this.roomsService.leave(userId, id);
  }

  @Post(':id/mute')
  @ApiOperation({ summary: 'Set own mic state (host can mute others)' })
  async mute(@CurrentUser('id') userId: string, @Param('id') id: string, @Body() body: { muted?: boolean; targetUserId?: string }) {
    return this.roomsService.setMuted(userId, id, body?.muted !== false, body?.targetUserId);
  }

  @Delete(':id')
  @ApiOperation({ summary: 'End room (host only)' })
  async end(@CurrentUser('id') userId: string, @Param('id') id: string) {
    return this.roomsService.end(userId, id);
  }
}
