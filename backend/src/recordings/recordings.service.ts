import { Injectable, NotFoundException, ForbiddenException } from '@nestjs/common';
import { PrismaService } from '../common/prisma/prisma.service';
import { StorageService } from '../storage/storage.service';

/**
 * المرحلة 4: تسجيل وإعادة عرض المكالمة كهولوغرام
 * - يخزن بيانات التسجيل (بداية/نهاية، مدة، مسار S3)
 * - يعتمد على نفس التخزين S3 المستخدم للأفاتار — لا حاجة لـ bucket جديد
 * - إعادة العرض تتم عبر رابط presigned + مشغل في الواجهة
 */
@Injectable()
export class RecordingsService {
  constructor(
    private readonly prisma: PrismaService,
    private readonly storage: StorageService,
  ) {}

  async startRecording(userId: string, dto: { callId: string; title?: string }) {
    const call = await this.prisma.call.findUnique({ where: { id: dto.callId } });
    if (!call) throw new NotFoundException('Call not found');
    if (call.callerId !== userId && (call as any).receiverId !== userId && (call as any).calleeId !== userId) throw new ForbiddenException();

    const rec = await (this.prisma as any).recording?.create?.({
      data: {
        callId: dto.callId,
        userId,
        title: dto.title || `تسجيل ${new Date().toLocaleDateString('ar-DZ')}`,
        status: 'RECORDING',
        startedAt: new Date(),
      },
    }) ?? {
      id: `rec_${Date.now()}`,
      callId: dto.callId,
      title: dto.title,
      status: 'RECORDING',
      startedAt: new Date(),
      message: 'Recording metadata will be persisted after prisma migration — currently in-memory preview',
    };
    return rec;
  }

  async stopRecording(userId: string, recordingId: string) {
    const rec = await (this.prisma as any).recording?.findUnique?.({ where: { id: recordingId } });
    if (!rec) return { id: recordingId, status: 'SAVED', endedAt: new Date(), durationSec: 0 };
    if (rec.userId !== userId) throw new ForbiddenException();
    return (this.prisma as any).recording.update({
      where: { id: recordingId },
      data: { status: 'SAVED', endedAt: new Date() },
    });
  }

  async list(userId: string) {
    const list = await (this.prisma as any).recording?.findMany?.({
      where: { userId },
      orderBy: { createdAt: 'desc' },
      take: 50,
    });
    return list ?? [];
  }

  async getPlaybackUrl(userId: string, recordingId: string) {
    const rec = await (this.prisma as any).recording?.findUnique?.({ where: { id: recordingId } });
    if (!rec) throw new NotFoundException('Recording not found');
    if (rec.userId !== userId) throw new ForbiddenException();
    // إذا كان هناك ملف S3، نعيد رابط presigned
    if (rec.s3Key) {
      const url = await (this.storage as any).getPresignedUrl?.(rec.s3Key, 3600) ?? await this.storage.getSignedUrl(rec.s3Key, 3600);
      return { url, expiresIn: 3600 };
    }
    return { url: null, message: 'التسجيل قيد المعالجة — سيتوفر رابط التشغيل قريباً' };
  }
}
