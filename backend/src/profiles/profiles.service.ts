import { Injectable, NotFoundException } from '@nestjs/common';
import { PrismaService } from '../common/prisma/prisma.service';
import { UpdateProfileDto } from './dto/update-profile.dto';

@Injectable()
export class ProfilesService {
  constructor(private readonly prisma: PrismaService) {}

  async findByUserId(userId: string) {
    const profile = await this.prisma.profile.findUnique({
      where: { userId },
    });

    if (!profile) {
      throw new NotFoundException('Profile not found');
    }

    return profile;
  }

  async update(userId: string, updateProfileDto: UpdateProfileDto) {
    const profile = await this.prisma.profile.update({
      where: { userId },
      data: {
        ...(updateProfileDto.bio !== undefined && { bio: updateProfileDto.bio }),
        ...(updateProfileDto.countryCode !== undefined && {
          countryCode: updateProfileDto.countryCode,
        }),
        ...(updateProfileDto.language !== undefined && { language: updateProfileDto.language }),
        ...(updateProfileDto.privacySettings !== undefined && {
          privacySettings: updateProfileDto.privacySettings,
        }),
        ...(updateProfileDto.profileImageKey !== undefined && {
          profileImageKey: updateProfileDto.profileImageKey,
        }),
      },
    });

    return profile;
  }

  async updatePrivacySettings(userId: string, privacySettings: Record<string, any>) {
    const existing = await this.prisma.profile.findUnique({
      where: { userId },
    });

    if (!existing) {
      throw new NotFoundException('Profile not found');
    }

    const mergedSettings = {
      ...(existing.privacySettings as object),
      ...privacySettings,
    };

    return this.prisma.profile.update({
      where: { userId },
      data: { privacySettings: mergedSettings },
    });
  }
}
