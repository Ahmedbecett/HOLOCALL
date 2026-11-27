import { Module } from '@nestjs/common';
import { BullModule } from '@nestjs/bull';
import { CallsController } from './calls.controller';
import { CallsService } from './calls.service';

@Module({
  imports: [
    BullModule.registerQueue({ name: 'calls' }),
  ],
  controllers: [CallsController],
  providers: [CallsService],
  exports: [CallsService],
})
export class CallsModule {}
