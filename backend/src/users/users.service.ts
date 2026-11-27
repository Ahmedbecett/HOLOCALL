import { Injectable, NotFoundException } from '@nestjs/common';
import { PrismaService } from '../common/prisma/prisma.service';
import { UpdateUserDto } from './dto/update-user.dto';

@Injectable()
export class UsersService {
  constructor(private readonly prisma: PrismaService) {}

  async findById(userId: string) {
    const user = await this.prisma.user.findUnique({
      where: { id: userId },
      include: {
        profile: true,
        avatar: true,
      },
    });

    if (!user) {
      throw new NotFoundException('User not found');
    }

    const { passwordHash, ...result } = user;
    return result;
  }

  async findByUsername(username: string) {
    const user = await this.prisma.user.findUnique({
      where: { username },
      include: {
        profile: true,
        avatar: true,
      },
    });

    if (!user) {
      throw new NotFoundException('User not found');
    }

    const { passwordHash, ...result } = user;
    return result;
  }

  async update(userId: string, updateUserDto: UpdateUserDto) {
    // Check username uniqueness if changing
    if (updateUserDto.username) {
      const existing = await this.prisma.user.findUnique({
        where: { username: updateUserDto.username },
      });
      if (existing && existing.id !== userId) {
        throw new Error('Username already taken');
      }
    }

    const user = await this.prisma.user.update({
      where: { id: userId },
      data: {
        ...(updateUserDto.displayName !== undefined && { displayName: updateUserDto.displayName }),
        ...(updateUserDto.username !== undefined && { username: updateUserDto.username }),
      },
      include: {
        profile: true,
      },
    });

    const { passwordHash, ...result } = user;
    return result;
  }

  async deleteAccount(userId: string) {
    await this.prisma.user.update({
      where: { id: userId },
      data: {
        accountStatus: 'DELETED',
        deletedAt: new Date(),
      },
    });
  }

  async searchUsers(query: string, excludeUserId: string, limit: number = 20) {
    const users = await this.prisma.user.findMany({
      where: {
        AND: [
          { id: { not: excludeUserId } },
          { accountStatus: 'ACTIVE' },
          {
            OR: [
              { username: { contains: query, mode: 'insensitive' } },
              { displayName: { contains: query, mode: 'insensitive' } },
            ],
          },
        ],
      },
      select: {
        id: true,
        username: true,
        displayName: true,
        profile: {
          select: {
            profileImageKey: true,
          },
        },
        avatar: {
          select: {
            previewStorageKey: true,
            processingStatus: true,
          },
        },
      },
      take: limit,
    });

    return users;
  }
}
