import { Controller, Get, Post, Delete, Body, Param, Query } from '@nestjs/common';
import { ApiTags, ApiOperation, ApiBearerAuth, ApiQuery } from '@nestjs/swagger';
import { ContactsService } from './contacts.service';
import { SendFriendRequestDto } from './dto/send-friend-request.dto';
import { CurrentUser } from '../common/decorators/current-user.decorator';
import { ParseUUIDPipe } from '../common/pipes/parse-uuid.pipe';

@ApiTags('contacts')
@Controller('contacts')
@ApiBearerAuth()
export class ContactsController {
  constructor(private readonly contactsService: ContactsService) {}

  @Get()
  @ApiOperation({ summary: 'Get contacts list' })
  @ApiQuery({ name: 'page', required: false })
  @ApiQuery({ name: 'limit', required: false })
  async getContacts(
    @CurrentUser('id') userId: string,
    @Query('page') page?: number,
    @Query('limit') limit?: number,
  ) {
    return this.contactsService.getContacts(userId, page || 1, limit || 50);
  }

  @Get('requests')
  @ApiOperation({ summary: 'Get pending friend requests (incoming)' })
  async getPendingRequests(@CurrentUser('id') userId: string) {
    return this.contactsService.getPendingRequests(userId);
  }

  @Get('requests/sent')
  @ApiOperation({ summary: 'Get pending friend requests I sent (outgoing)' })
  async getSentRequests(@CurrentUser('id') userId: string) {
    return this.contactsService.getSentRequests(userId);
  }

  @Post('requests')
  @ApiOperation({ summary: 'Send friend request' })
  async sendRequest(@CurrentUser('id') userId: string, @Body() dto: SendFriendRequestDto) {
    return this.contactsService.sendRequest(userId, dto);
  }

  @Post('requests/:id/accept')
  @ApiOperation({ summary: 'Accept friend request' })
  async acceptRequest(
    @CurrentUser('id') userId: string,
    @Param('id', new ParseUUIDPipe()) id: string,
  ) {
    return this.contactsService.acceptRequest(userId, id);
  }

  @Post('requests/:id/reject')
  @ApiOperation({ summary: 'Reject friend request' })
  async rejectRequest(
    @CurrentUser('id') userId: string,
    @Param('id', new ParseUUIDPipe()) id: string,
  ) {
    return this.contactsService.rejectRequest(userId, id);
  }

  @Post('users/:id/block')
  @ApiOperation({ summary: 'Block a user (G)' })
  async block(@CurrentUser('id') userId: string, @Param('id', new ParseUUIDPipe()) id: string) {
    return this.contactsService.blockUser(userId, id);
  }

  @Post('users/:id/unblock')
  @ApiOperation({ summary: 'Unblock a user (G)' })
  async unblock(@CurrentUser('id') userId: string, @Param('id', new ParseUUIDPipe()) id: string) {
    return this.contactsService.unblockUser(userId, id);
  }

  @Get('blocked')
  @ApiOperation({ summary: 'Users I blocked (G)' })
  async blocked(@CurrentUser('id') userId: string) {
    return this.contactsService.listBlocked(userId);
  }

  @Delete(':id')
  @ApiOperation({ summary: 'Remove contact' })
  async removeContact(
    @CurrentUser('id') userId: string,
    @Param('id', new ParseUUIDPipe()) id: string,
  ) {
    return this.contactsService.removeContact(userId, id);
  }
}
