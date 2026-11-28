import { ForbiddenException, Injectable, NotFoundException } from '@nestjs/common';
import { PrismaService } from '../common/prisma/prisma.service';
import { RegisterDeviceDto } from './dto/register-device.dto';

@Injectable()
export class DevicesService {
  constructor(private readonly prisma: PrismaService) {}

  /**
   * Register (or refresh) a device + its FCM push token for the user.
   * If the deviceId is already registered to ANOTHER user, re-attach it to
   * the current user (phones get factory-reset / accounts get re-logged).
   */
  async registerDevice(userId: string, dto: RegisterDeviceDto) {
    const existing = await this.prisma.device.findUnique({
      where: { deviceId: dto.deviceId },
    });

    if (existing && existing.userId !== userId) {
      // Device previously belonged to someone else — detach it from them.
      await this.prisma.device.delete({ where: { id: existing.id } });
    }

    return this.prisma.device.upsert({
      where: { deviceId: dto.deviceId },
      create: {
        userId,
        deviceId: dto.deviceId,
        platform: dto.platform,
        pushToken: dto.pushToken ?? null,
        deviceName: dto.deviceName ?? null,
        deviceModel: dto.deviceModel ?? null,
        lastSeenAt: new Date(),
      },
      update: {
        userId,
        platform: dto.platform,
        ...(dto.pushToken !== undefined && { pushToken: dto.pushToken }),
        ...(dto.deviceName !== undefined && { deviceName: dto.deviceName }),
        ...(dto.deviceModel !== undefined && { deviceModel: dto.deviceModel }),
        lastSeenAt: new Date(),
      },
    });
  }

  async getMyDevices(userId: string) {
    return this.prisma.device.findMany({
      where: { userId },
      orderBy: { lastSeenAt: 'desc' },
    });
  }

  async removeDevice(userId: string, deviceId: string) {
    const device = await this.prisma.device.findUnique({
      where: { deviceId },
    });

    if (!device) {
      throw new NotFoundException('Device not found');
    }

    if (device.userId !== userId) {
      throw new ForbiddenException('Not your device');
    }

    await this.prisma.device.delete({ where: { id: device.id } });
    return { removed: deviceId };
  }
}
