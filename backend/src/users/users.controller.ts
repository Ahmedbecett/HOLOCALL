import {
  Controller,
  Get,
  Patch,
  Body,
  Param,
  Delete,
  HttpCode,
  HttpStatus,
  Query,
} from '@nestjs/common';
import { ApiTags, ApiOperation, ApiBearerAuth } from '@nestjs/swagger';
import { UsersService } from './users.service';
import { UpdateUserDto } from './dto/update-user.dto';
import { CurrentUser } from '../common/decorators/current-user.decorator';
import { ParseUUIDPipe } from '../common/pipes/parse-uuid.pipe';

@ApiTags('users')
@Controller('users')
@ApiBearerAuth()
export class UsersController {
  constructor(private readonly usersService: UsersService) {}

  @Get('me')
  @ApiOperation({ summary: 'Get current user profile' })
  async getMe(@CurrentUser('id') userId: string) {
    return this.usersService.findById(userId);
  }

  @Patch('me')
  @ApiOperation({ summary: 'Update current user' })
  async updateMe(@CurrentUser('id') userId: string, @Body() updateUserDto: UpdateUserDto) {
    return this.usersService.update(userId, updateUserDto);
  }

  @Delete('me')
  @HttpCode(HttpStatus.NO_CONTENT)
  @ApiOperation({ summary: 'Delete account (soft delete)' })
  async deleteAccount(@CurrentUser('id') userId: string) {
    return this.usersService.deleteAccount(userId);
  }

  @Get('search')
  @ApiOperation({
    summary: 'Search all active users by username or display name (add-friend flow)',
    description:
      'Partial, case-insensitive match. Excludes self and blocked users. Each result carries the friendship status toward the caller.',
  })
  async search(@CurrentUser('id') userId: string, @Query('q') query: string) {
    return this.usersService.searchUsersWithStatus(query, userId);
  }

  @Get(':id/avatar')
  @ApiOperation({
    summary: 'Get a user avatar for call screens (accepted contacts only)',
    description:
      'Returns display name, AI-provenance flag, processing status, customization and a signed preview URL. Raw model files stay owner-only.',
  })
  async getPeerAvatar(
    @CurrentUser('id') userId: string,
    @Param('id', new ParseUUIDPipe()) id: string,
  ) {
    return this.usersService.getPeerAvatar(userId, id);
  }

  @Get(':id')
  @ApiOperation({ summary: 'Get user by ID (private fields stripped)' })
  async getUserById(
    @CurrentUser('id') viewerId: string,
    @Param('id', new ParseUUIDPipe()) id: string,
  ) {
    return this.usersService.findPublicById(viewerId, id);
  }
}
