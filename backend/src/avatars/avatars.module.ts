import { Module } from '@nestjs/common';
import { BullModule } from '@nestjs/bull';
import { AvatarsController } from './avatars.controller';
import { AvatarsService } from './avatars.service';
import { AvatarReconstructionProvider } from './providers/avatar-reconstruction.provider';
import { AvatarReconstructionProcessor } from './processors/avatar-reconstruction.processor';
import { StorageModule } from '../storage/storage.module';
import { NotificationsModule } from '../notifications/notifications.module';
import { AiModule } from '../ai/ai.module';

@Module({
  imports: [
    BullModule.registerQueue({ name: 'avatar-reconstruction' }),
    StorageModule,
    NotificationsModule,
    AiModule,
  ],
  controllers: [AvatarsController],
  providers: [AvatarsService, AvatarReconstructionProvider, AvatarReconstructionProcessor],
  exports: [AvatarsService],
})
export class AvatarsModule {}
