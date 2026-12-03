import { Module } from '@nestjs/common';
import { JwtModule } from '@nestjs/jwt';
import { CallsModule } from '../calls/calls.module';
import { SignalingGateway } from './signaling.gateway';

@Module({
  imports: [JwtModule, CallsModule],
  providers: [SignalingGateway],
})
export class SignalingModule {}
