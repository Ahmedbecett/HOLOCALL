import {
  BadRequestException,
  HttpException,
  HttpStatus,
  Injectable,
  Logger,
  UnauthorizedException,
} from '@nestjs/common';
import { createHash, randomInt, timingSafeEqual } from 'crypto';
import { PrismaService } from '../common/prisma/prisma.service';
import { ConfigService } from '@nestjs/config';
import { AuthService } from './auth.service';
import { SmsService } from './sms.service';
import { AuthTokens } from './interfaces/auth.interface';

/**
 * Phone login (Messenger-style "continue with your number").
 *
 * Security properties, all enforced here rather than in the client:
 *  * the number is normalised to E.164 and rejected if it cannot be;
 *  * codes are six digits, hashed with a server-side pepper, single use and
 *    expire in five minutes;
 *  * at most five attempts per code, and at most five codes per number per hour
 *    (the request endpoint answers 429 beyond that);
 *  * comparison is timing-safe;
 *  * an unknown number creates an account only after the code is proven.
 */
@Injectable()
export class PhoneAuthService {
  private readonly logger = new Logger(PhoneAuthService.name);
  private static readonly TTL_MS = 5 * 60 * 1000;
  private static readonly MAX_ATTEMPTS = 5;
  private static readonly MAX_PER_HOUR = 5;

  constructor(
    private readonly prisma: PrismaService,
    private readonly config: ConfigService,
    private readonly auth: AuthService,
    private readonly sms: SmsService,
  ) {}

  /** " +213 555-01-23 " -> "+2135550123"; anything else is rejected. */
  normalize(raw: string): string {
    const compact = String(raw || '').replace(/[\s\-().]/g, '');
    if (!/^\+[1-9]\d{7,14}$/.test(compact)) {
      throw new BadRequestException('Enter a valid international phone number (e.g. +213555012345)');
    }
    return compact;
  }

  private hashCode(phone: string, code: string): string {
    const pepper = this.config.get<string>('PHONE_OTP_SECRET') || this.config.get<string>('JWT_SECRET') || 'holocall';
    return createHash('sha256').update(`${phone}:${code}:${pepper}`).digest('hex');
  }

  private sameHash(a: string, b: string): boolean {
    const left = Buffer.from(a, 'utf8');
    const right = Buffer.from(b, 'utf8');
    if (left.length !== right.length) return false;
    return timingSafeEqual(left, right);
  }

  /**
   * Issues a code. Returns `devCode` only when there is no SMS provider and we
   * are not in production, so the feature is testable without leaking codes in
   * a real deployment.
   */
  async requestCode(rawPhone: string) {
    const phone = this.normalize(rawPhone);

    const hourAgo = new Date(Date.now() - 60 * 60 * 1000);
    const recent = await this.prisma.phoneOtp.count({
      where: { phone, createdAt: { gte: hourAgo } },
    });
    if (recent >= PhoneAuthService.MAX_PER_HOUR) {
      throw new HttpException('Too many codes requested for this number', HttpStatus.TOO_MANY_REQUESTS);
    }

    const code = String(randomInt(0, 1_000_000)).padStart(6, '0');
    await this.prisma.phoneOtp.create({
      data: {
        phone,
        codeHash: this.hashCode(phone, code),
        expiresAt: new Date(Date.now() + PhoneAuthService.TTL_MS),
      },
    });

    const delivered = await this.sms.send(
      phone,
      `HOLOCALL code: ${code}. It expires in 5 minutes. Never share it.`,
    );

    const isProduction = this.config.get<string>('NODE_ENV') === 'production';
    if (!delivered && isProduction) {
      // Never pretend: a production deployment without SMS cannot log anyone in.
      throw new HttpException('SMS delivery is unavailable right now', HttpStatus.SERVICE_UNAVAILABLE);
    }

    return {
      phone,
      sent: delivered,
      expiresInSeconds: PhoneAuthService.TTL_MS / 1000,
      devCode: !delivered && !isProduction ? code : undefined,
    };
  }

  /** Verifies a code, creating the account on first use. Returns real tokens. */
  async verifyCode(rawPhone: string, rawCode: string): Promise<AuthTokens & { created: boolean; userId: string }> {
    const phone = this.normalize(rawPhone);
    const code = String(rawCode || '').trim();
    if (!/^\d{6}$/.test(code)) throw new BadRequestException('Enter the six-digit code');

    const otp = await this.prisma.phoneOtp.findFirst({
      where: { phone, consumedAt: null },
      orderBy: { createdAt: 'desc' },
    });
    if (!otp) throw new UnauthorizedException('Request a new code');
    if (otp.expiresAt.getTime() < Date.now()) {
      throw new UnauthorizedException('That code has expired');
    }
    if (otp.attempts >= PhoneAuthService.MAX_ATTEMPTS) {
      throw new UnauthorizedException('Too many attempts — request a new code');
    }

    const matches = this.sameHash(otp.codeHash, this.hashCode(phone, code));
    if (!matches) {
      await this.prisma.phoneOtp.update({
        where: { id: otp.id },
        data: { attempts: { increment: 1 } },
      });
      throw new UnauthorizedException('Wrong code');
    }

    // Single use: consume before issuing tokens so a replay cannot succeed.
    const consumed = await this.prisma.phoneOtp.updateMany({
      where: { id: otp.id, consumedAt: null },
      data: { consumedAt: new Date() },
    });
    if (consumed.count !== 1) throw new UnauthorizedException('That code was already used');

    let user = await this.prisma.user.findUnique({
      where: { phone },
      include: { profile: true },
    });
    let created = false;
    if (!user) {
      const suffix = phone.replace(/\D/g, '').slice(-6) + randomInt(0, 999).toString().padStart(3, '0');
      user = await this.prisma.user.create({
        data: {
          username: `hc_${suffix}`,
          email: `${suffix}@phone.holocall.app`,
          // No password exists for phone-only accounts; login is the code.
          passwordHash: `phone-only:${randomInt(0, 1 << 30).toString(36)}`,
          displayName: phone,
          phone,
        },
        include: { profile: true },
      });
      created = true;
      this.logger.log(`Phone login created account ${user.id}`);
    } else if (user.accountStatus !== 'ACTIVE') {
      throw new UnauthorizedException('Account is not active');
    }

    const tokens = await this.auth.generateTokens(user);
    return { ...tokens, created, userId: user.id };
  }
}
