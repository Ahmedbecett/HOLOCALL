import {
  Controller,
  Get,
  Post,
  Put,
  Delete,
  Body,
  Param,
  Query,
  HttpCode,
  HttpStatus,
} from '@nestjs/common';
import { ApiTags, ApiOperation, ApiBearerAuth, ApiQuery } from '@nestjs/swagger';
import { MessagesService } from './messages.service';
import { SendMessageDto } from './dto/send-message.dto';
import { ReactMessageDto } from './dto/react-message.dto';
import { CreateConversationDto } from './dto/create-conversation.dto';
import { SetNicknameDto } from './dto/nickname.dto';
import { CurrentUser } from '../common/decorators/current-user.decorator';
import { ParseUUIDPipe } from '../common/pipes/parse-uuid.pipe';

@ApiTags('messages')
@Controller('conversations')
@ApiBearerAuth()
export class MessagesController {
  constructor(private readonly messagesService: MessagesService) {}

  @Get()
  @ApiOperation({ summary: 'Get all conversations' })
  async getConversations(@CurrentUser('id') userId: string) {
    return this.messagesService.getConversations(userId);
  }

  @Post()
  @ApiOperation({ summary: 'Create a conversation' })
  async createConversation(@CurrentUser('id') userId: string, @Body() dto: CreateConversationDto) {
    return this.messagesService.createConversation(userId, dto);
  }

  @Get('sync')
  @ApiOperation({ summary: 'Delta sync across my conversations since a timestamp' })
  @ApiQuery({ name: 'since', required: true })
  async sync(@CurrentUser('id') userId: string, @Query('since') since: string) {
    return this.messagesService.sync(userId, String(since || ''));
  }

  @Post(':id/pin')
  @ApiOperation({ summary: 'Pin or unpin a conversation (per-user)' })
  async setPinned(
    @CurrentUser('id') userId: string,
    @Param('id', new ParseUUIDPipe()) id: string,
    @Body() body: { pinned?: boolean },
  ) {
    return this.messagesService.setPinned(userId, id, body?.pinned !== false);
  }

  @Get(':id/messages')
  @ApiOperation({ summary: 'Get messages in a conversation' })
  @ApiQuery({ name: 'page', required: false })
  @ApiQuery({ name: 'limit', required: false })
  async getMessages(
    @CurrentUser('id') userId: string,
    @Param('id', new ParseUUIDPipe()) id: string,
    @Query('page') page?: number,
    @Query('limit') limit?: number,
  ) {
    return this.messagesService.getMessages(userId, id, page || 1, limit || 50);
  }

  @Get(':id/nicknames')
  @ApiOperation({ summary: 'Nicknames this user set inside a conversation' })
  async getNicknames(
    @CurrentUser('id') userId: string,
    @Param('id', new ParseUUIDPipe()) id: string,
  ) {
    return this.messagesService.getNicknames(userId, id);
  }

  @Put(':id/nicknames')
  @HttpCode(HttpStatus.OK)
  @ApiOperation({ summary: 'Set or clear your nickname for another member' })
  async setNickname(
    @CurrentUser('id') userId: string,
    @Param('id', new ParseUUIDPipe()) id: string,
    @Body() dto: SetNicknameDto,
  ) {
    return this.messagesService.setNickname(userId, id, dto.targetUserId, dto.nickname ?? '');
  }

  @Post(':id/messages')
  @ApiOperation({ summary: 'Send a message' })
  async sendMessage(
    @CurrentUser('id') userId: string,
    @Param('id', new ParseUUIDPipe()) id: string,
    @Body() dto: SendMessageDto,
  ) {
    return this.messagesService.sendMessage(userId, id, dto);
  }

  @Post(':id/read-all')
  @HttpCode(HttpStatus.OK)
  @ApiOperation({ summary: 'Mark every incoming message in the conversation as read' })
  async markAllRead(
    @CurrentUser('id') userId: string,
    @Param('id', new ParseUUIDPipe()) conversationId: string,
  ) {
    return this.messagesService.markAllRead(userId, conversationId);
  }

  @Post(':conversationId/messages/:messageId/react')
  @HttpCode(HttpStatus.OK)
  @ApiOperation({ summary: 'Add/remove an emoji reaction on a message' })
  async react(
    @CurrentUser('id') userId: string,
    @Param('conversationId', new ParseUUIDPipe()) conversationId: string,
    @Param('messageId', new ParseUUIDPipe()) messageId: string,
    @Body() dto: ReactMessageDto,
  ) {
    return this.messagesService.react(userId, conversationId, messageId, dto.emoji);
  }

  @Post(':conversationId/messages/:messageId/read')
  @ApiOperation({ summary: 'Mark message as read' })
  async markAsRead(
    @CurrentUser('id') userId: string,
    @Param('conversationId', new ParseUUIDPipe()) conversationId: string,
    @Param('messageId', new ParseUUIDPipe()) messageId: string,
  ) {
    return this.messagesService.markAsRead(userId, conversationId, messageId);
  }

  @Delete(':conversationId/messages/:messageId')
  @ApiOperation({ summary: 'Delete a message' })
  async deleteMessage(
    @CurrentUser('id') userId: string,
    @Param('conversationId', new ParseUUIDPipe()) conversationId: string,
    @Param('messageId', new ParseUUIDPipe()) messageId: string,
  ) {
    return this.messagesService.deleteMessage(userId, conversationId, messageId);
  }

  @Post(':conversationId/members')
  @ApiOperation({ summary: 'Add an accepted friend to a group conversation' })
  async addGroupMember(
    @CurrentUser('id') userId: string,
    @Param('conversationId', new ParseUUIDPipe()) conversationId: string,
    @Body() body: { userId: string },
  ) {
    return this.messagesService.addGroupMember(userId, conversationId, body?.userId);
  }

  @Delete(':conversationId/members/me')
  @ApiOperation({ summary: 'Leave a group conversation' })
  async leaveGroup(
    @CurrentUser('id') userId: string,
    @Param('conversationId', new ParseUUIDPipe()) conversationId: string,
  ) {
    return this.messagesService.leaveGroup(userId, conversationId);
  }
}
