import { Module } from '@nestjs/common';
import { HealthController } from './health.controller';
import { CockroachdbService } from '../common/cockroach/cockroachdb.service';
import { AppwriteService } from '../appwrite/appwrite.service';
import { AiModule } from '../ai/ai.module';
import { AuthModule } from '../auth/auth.module';
import { NotificationsModule } from '../notifications/notifications.module';

@Module({
  imports: [AiModule, AuthModule, NotificationsModule],
  controllers: [HealthController],
  providers: [CockroachdbService, AppwriteService],
})
export class HealthModule {}
