import { Module } from '@nestjs/common';
import { HealthController } from './health.controller';
import { PrismaService } from '../common/prisma/prisma.service';
import { CockroachdbService } from '../common/cockroach/cockroachdb.service';

@Module({
  controllers: [HealthController],
  providers: [PrismaService, CockroachdbService],
})
export class HealthModule {}
