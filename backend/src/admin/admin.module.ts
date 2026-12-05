import { Module } from '@nestjs/common';
import { AdminController } from './admin.controller';
import { AdminService } from './admin.service';
import { AdminGuard } from './admin.guard';
import { IceModule } from '../ice/ice.module';
import { AiModule } from '../ai/ai.module';

@Module({
  imports: [IceModule, AiModule],
  controllers: [AdminController],
  providers: [AdminService, AdminGuard],
})
export class AdminModule {}
