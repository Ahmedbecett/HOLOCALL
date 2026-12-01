import { Module } from '@nestjs/common';
import { OpsController } from './ops.controller';
import { PrismaModule } from '../common/prisma/prisma.module';

@Module({
  imports: [PrismaModule],
  controllers: [OpsController],
})
export class OpsModule {}
