import { Module } from '@nestjs/common';
import { ConfigModule } from '@nestjs/config';
import { ThrottlerModule } from '@nestjs/throttler';
import { BullModule } from '@nestjs/bull';
import { PrismaModule } from './common/prisma/prisma.module';
import { AuthModule } from './auth/auth.module';
import { UsersModule } from './users/users.module';
import { ProfilesModule } from './profiles/profiles.module';
import { ContactsModule } from './contacts/contacts.module';
import { AvatarsModule } from './avatars/avatars.module';
import { CallsModule } from './calls/calls.module';
import { MessagesModule } from './messages/messages.module';
import { MomentsModule } from './moments/moments.module';
import { AppwriteModule } from './appwrite/appwrite.module';
import { RoomsModule } from './rooms/rooms.module';
import { NotificationsModule } from './notifications/notifications.module';
import { DevicesModule } from './devices/devices.module';
import { ReportsModule } from './reports/reports.module';
import { StorageModule } from './storage/storage.module';
import { AdminModule } from './admin/admin.module';
import { HealthModule } from './health/health.module';
import { SignalingModule } from './signaling/signaling.module';
import { IceModule } from './ice/ice.module';
import { OpsModule } from './ops/ops.module';
import { CompanionModule } from './companion/companion.module';
import { MediaModule } from './media/media.module';
import { SubscriptionsModule } from './subscriptions/subscriptions.module';
import { TranslationModule } from './translation/translation.module';
import { RecordingsModule } from './recordings/recordings.module';
import { PortalModule } from './portal/portal.module';
import { validationSchema } from './config/validation.schema';

@Module({
  imports: [
    // Configuration
    ConfigModule.forRoot({
      isGlobal: true,
      validationSchema: validationSchema as any,
      envFilePath: ['.env.local', '.env'],
    }),

    // Rate Limiting
    ThrottlerModule.forRoot([
      {
        ttl: 60000,
        limit: 100,
      },
    ]),

    // Bull Queue (Redis). lazyConnect: do NOT open a Redis socket during
    // cold start — on Vercel serverless there is no Redis configured yet
    // and a connect storm at boot could crash the function before the
    // first request. The connection is attempted lazily when a queue
    // operation (avatar reconstruction) actually runs.
    BullModule.forRoot({
      redis: {
        host: process.env.REDIS_HOST || 'localhost',
        port: parseInt(process.env.REDIS_PORT || '6379', 10),
        username: process.env.REDIS_USERNAME || undefined,
        password: process.env.REDIS_PASSWORD || undefined,
        ...(process.env.REDIS_TLS === 'true' ? { tls: {} } : {}),
        lazyConnect: true,
        maxRetriesPerRequest: 1,
        enableOfflineQueue: false,
      },
    }),

    // Common modules
    PrismaModule,

    // Feature modules
    AuthModule,
    UsersModule,
    ProfilesModule,
    ContactsModule,
    AvatarsModule,
    CallsModule,
    MessagesModule,
    MomentsModule,
    AppwriteModule,
    RoomsModule,
    NotificationsModule,
    DevicesModule,
    ReportsModule,
    StorageModule,
    AdminModule,
    HealthModule,
    SignalingModule,
    IceModule,
    OpsModule,
    CompanionModule,
    MediaModule,
    SubscriptionsModule,
    TranslationModule,
    RecordingsModule,
    PortalModule,
  ],
})
export class AppModule {}
