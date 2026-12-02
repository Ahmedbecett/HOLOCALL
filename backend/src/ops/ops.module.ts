import { Module } from '@nestjs/common';
import { OpsController } from './ops.controller';
import { PrismaModule } from '../common/prisma/prisma.module';
import { AppwriteModule } from '../appwrite/appwrite.module';

@Module({
  imports: [PrismaModule, AppwriteModule],
  controllers: [OpsController],
})
export class OpsModule {}
