import { Module } from '@nestjs/common';
import { MessagesController } from './messages.controller';
import { MessagesService } from './messages.service';
import { NotificationsModule } from '../notifications/notifications.module';
import { StorageModule } from '../storage/storage.module';

@Module({
  imports: [StorageModule],
  controllers: [MessagesController],
  imports: [NotificationsModule],
  providers: [MessagesService],
  exports: [MessagesService],
})
export class MessagesModule {}
