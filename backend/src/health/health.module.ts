import { Module } from '@nestjs/common';
import { HealthController } from './health.controller';
import { PrismaService } from '../common/prisma/prisma.service';
import { CockroachdbService } from '../common/cockroach/cockroachdb.service';
import { AppwriteService } from '../appwrite/appwrite.service';
import { AiModule } from '../ai/ai.module';
import { AuthModule } from '../auth/auth.module';

@Module({
  imports: [AiModule, AuthModule],
  controllers: [HealthController],
  providers: [PrismaService, CockroachdbService, AppwriteService],
})
export class HealthModule {}
