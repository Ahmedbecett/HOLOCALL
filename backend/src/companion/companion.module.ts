import { Module } from '@nestjs/common';
import { AiModule } from '../ai/ai.module';
import { CompanionController } from './companion.controller';
import { CompanionService } from './companion.service';

/**
 * SYSTEM A — AI 3D companion (digital human).
 * Isolated module: no PrismaService, no chat/call/contact dependencies.
 */
@Module({
  imports: [AiModule],
  controllers: [CompanionController],
  providers: [CompanionService],
  exports: [CompanionService],
})
export class CompanionModule {}
