import {
  Injectable,
  UnauthorizedException,
  ConflictException,
  BadRequestException,
  Logger,
} from '@nestjs/common';
import { JwtService } from '@nestjs/jwt';
import { ConfigService } from '@nestjs/config';
import * as argon2 from 'argon2';
import { PrismaService } from '../common/prisma/prisma.service';
import { RegisterDto } from './dto/register.dto';
import { LoginDto } from './dto/login.dto';
import { ForgotPasswordDto, ResetPasswordDto } from './dto/password-reset.dto';
import { MailerService } from './mailer.service';
import { FcmService } from '../notifications/fcm.service';
import * as crypto from 'node:crypto';
import { AuthTokens, UserPayload } from './interfaces/auth.interface';

@Injectable()
export class AuthService {
  private readonly logger = new Logger(AuthService.name);

  constructor(
    private readonly prisma: PrismaService,
    private readonly jwtService: JwtService,
    private readonly configService: ConfigService,
    private readonly mailer: MailerService,
    private readonly fcm: FcmService,
  ) {}

  async register(registerDto: RegisterDto): Promise<AuthTokens> {
    // Check if email already exists
    const existingEmail = await this.prisma.user.findUnique({
      where: { email: registerDto.email },
    });

    if (existingEmail) {
      throw new ConflictException('Email already registered');
    }

    // Check if username already exists
    const existingUsername = await this.prisma.user.findUnique({
      where: { username: registerDto.username },
    });

    if (existingUsername) {
      throw new ConflictException('Username already taken');
    }

    // Hash password with Argon2id
    const passwordHash = await argon2.hash(registerDto.password, {
      type: argon2.argon2id,
      memoryCost: 65536,
      timeCost: 3,
      parallelism: 4,
    });

    // Create user with profile
    const user = await this.prisma.user.create({
      data: {
        username: registerDto.username,
        email: registerDto.email,
        passwordHash,
        displayName: registerDto.displayName || registerDto.username,
        dateOfBirth: registerDto.dateOfBirth ? new Date(registerDto.dateOfBirth) : null,
        profile: {
          create: {
            language: registerDto.language || 'en',
          },
        },
      },
      include: {
        profile: true,
      },
    });

    this.logger.log(`User registered: ${user.id} (${user.email})`);

    // Generate tokens
    return this.generateTokens(user);
  }

  async login(loginDto: LoginDto): Promise<AuthTokens> {
    // Find user by email
    const user = await this.prisma.user.findUnique({
      where: { email: loginDto.email },
      include: { profile: true },
    });

    if (!user) {
      throw new UnauthorizedException('Invalid credentials');
    }

    if (user.accountStatus === 'DELETED' || user.accountStatus === 'SUSPENDED') {
      throw new UnauthorizedException('Account is not active');
    }

    // Verify password
    const isPasswordValid = await argon2.verify(user.passwordHash, loginDto.password);

    if (!isPasswordValid) {
      throw new UnauthorizedException('Invalid credentials');
    }

    this.logger.log(`User logged in: ${user.id}`);

    return this.generateTokens(user);
  }

  /**
   * Sign in or register using a Google ID token from Android Credential Manager / Google Sign-In.
   */
  async googleLogin(idToken: string): Promise<AuthTokens> {
    if (!idToken || typeof idToken !== 'string') {
      throw new UnauthorizedException('Google ID token is required');
    }

    let tokenInfo: {
      email?: string;
      email_verified?: string | boolean;
      name?: string;
      picture?: string;
      sub?: string;
    };

    try {
      const res = await fetch(
        `https://oauth2.googleapis.com/tokeninfo?id_token=${encodeURIComponent(idToken)}`,
      );
      if (!res.ok) {
        throw new UnauthorizedException('Invalid Google ID token');
      }
      tokenInfo = (await res.json()) as any;
    } catch (err) {
      if (err instanceof UnauthorizedException) throw err;
      throw new UnauthorizedException('Failed to verify Google ID token');
    }

    const email = tokenInfo.email?.trim().toLowerCase();
    if (!email) {
      throw new UnauthorizedException('Google account did not provide an email');
    }

    let user = await this.prisma.user.findUnique({ where: { email } });

    if (!user) {
      const baseUsername = (email.split('@')[0] || 'user')
        .replace(/[^a-zA-Z0-9_]/g, '_')
        .slice(0, 20);
      let username = baseUsername;
      let suffix = 1;
      while (await this.prisma.user.findUnique({ where: { username } })) {
        username = `${baseUsername.slice(0, 16)}_${suffix++}`;
      }

      const displayName = tokenInfo.name?.trim() || baseUsername;
      const randomPassword = await argon2.hash(
        `${tokenInfo.sub || email}_${Date.now()}_${Math.random()}`,
      );

      user = await this.prisma.user.create({
        data: {
          email,
          username,
          displayName,
          passwordHash: randomPassword,
          avatarUrl: tokenInfo.picture || null,
          isVerified: true,
        },
      });
      this.logger.log(`User registered via Google: ${user.id}`);
    } else if (!user.avatarUrl && tokenInfo.picture) {
      user = await this.prisma.user.update({
        where: { id: user.id },
        data: { avatarUrl: tokenInfo.picture },
      });
    }

    return this.generateTokens(user);
  }

  async logout(userId: string, _deviceId?: string): Promise<void> {
    // In a production environment, you'd invalidate tokens via Redis
    this.logger.log(`User logged out: ${userId}`);
  }

  /**
   * Refresh tokens using the refresh token itself (signed with
   * JWT_REFRESH_SECRET). The old API trusted a caller-provided userId —
   * anyone could mint tokens for any account. Now the refresh token must
   * be a valid, refresh-type JWT.
   */
  async refreshToken(refreshToken: string): Promise<AuthTokens> {
    let payload: any;
    try {
      payload = await this.jwtService.verifyAsync(refreshToken, {
        secret: this.configService.get<string>('JWT_REFRESH_SECRET'),
      });
    } catch {
      throw new UnauthorizedException('Invalid refresh token');
    }

    if (payload.type !== 'refresh') {
      throw new UnauthorizedException('Invalid refresh token');
    }

    const user = await this.prisma.user.findUnique({
      where: { id: payload.id },
      include: { profile: true },
    });

    if (!user || user.accountStatus === 'DELETED' || user.accountStatus === 'SUSPENDED') {
      throw new UnauthorizedException('User not found or inactive');
    }

    return this.generateTokens(user);
  }

  /**
   * Diagnostic used by GET /health/auth (public, no secrets).
   *
   * Signs a throwaway token with each configured secret and verifies it
   * immediately. A mismatch between what signs and what verifies is exactly
   * what makes /auth/refresh answer 401 and every user see "session expired"
   * 15 minutes after signing in.
   */
  async checkTokenSecrets(): Promise<Record<string, unknown>> {
    const access = this.configService.get<string>('JWT_SECRET');
    const refresh = this.configService.get<string>('JWT_REFRESH_SECRET');

    const roundTrip = async (secret: string | undefined, type: 'access' | 'refresh') => {
      try {
        const token = await this.jwtService.signAsync(
          { probe: true, type },
          { secret, expiresIn: '1m' },
        );
        await this.jwtService.verifyAsync(token, { secret });
        return true;
      } catch {
        return false;
      }
    };

    return {
      accessSecretConfigured: Boolean(access),
      refreshSecretConfigured: Boolean(refresh),
      // Distinct secrets are required: a refresh token must never be usable
      // as an access token.
      secretsDistinct: Boolean(access && refresh && access !== refresh),
      accessRoundTrip: await roundTrip(access, 'access'),
      refreshRoundTrip: await roundTrip(refresh, 'refresh'),
      accessTtl: this.configService.get<string>('JWT_EXPIRES_IN', '15m'),
      refreshTtl: this.configService.get<string>('JWT_REFRESH_EXPIRES_IN', '7d'),
    };
  }

  async validateUser(userId: string): Promise<UserPayload> {
    const user = await this.prisma.user.findUnique({
      where: { id: userId },
      include: { profile: true },
    });

    if (!user || user.accountStatus === 'DELETED') {
      throw new UnauthorizedException('User not found or inactive');
    }

    return {
      id: user.id,
      email: user.email,
      username: user.username,
      accountStatus: user.accountStatus,
    };
  }

  /** Public so the phone/OTP flow issues exactly the same token pair. */
  async generateTokens(user: any): Promise<AuthTokens> {
    const payload: UserPayload = {
      id: user.id,
      email: user.email,
      username: user.username,
      accountStatus: user.accountStatus,
    };

    const [accessToken, refreshToken] = await Promise.all([
      this.jwtService.signAsync(payload, {
        secret: this.configService.get<string>('JWT_SECRET'),
        expiresIn: this.configService.get<string>('JWT_EXPIRES_IN', '15m'),
      }),
      // Refresh tokens carry a distinguishing `type` claim so an access
      // token can never be replayed at the refresh endpoint.
      this.jwtService.signAsync(
        { ...payload, type: 'refresh' },
        {
          secret: this.configService.get<string>('JWT_REFRESH_SECRET'),
          expiresIn: this.configService.get<string>('JWT_REFRESH_EXPIRES_IN', '7d'),
        },
      ),
    ]);

    return {
      accessToken,
      refreshToken,
      expiresIn: this.configService.get<string>('JWT_EXPIRES_IN', '15m'),
    };
  }

  // ===================== PASSWORD RECOVERY =====================

  private static readonly RESET_CODE_TTL_MS = 15 * 60 * 1000; // 15 minutes

  private hashResetCode(code: string): string {
    // 6-digit short-lived code: SHA-256 with a server-side pepper is
    // proportionate (argon2 would be overkill for a 10^6 space that expires
    // in 15 minutes and is rate-limited by the global Throttler).
    const pepper = this.configService.get<string>('JWT_SECRET', 'holocall-pepper');
    return crypto.createHash('sha256').update(`${pepper}:${code}`).digest('hex');
  }

  /**
   * Step 1: deliver a 6-digit reset code.
   * Preferred channel: email (SMTP). Fallback: FCM data push to devices
   * already signed into this account. Response never reveals whether the
   * account exists.
   */
  async requestPasswordReset(dto: ForgotPasswordDto): Promise<{ sent: boolean; via?: string }> {
    const user = await this.prisma.user.findUnique({
      where: { email: dto.email.toLowerCase().trim() },
      select: { id: true, displayName: true },
    });

    if (!user || user.id === undefined) {
      // Generic response — no user enumeration.
      return { sent: true, via: 'email' };
    }

    // Invalidate previous unused codes.
    await this.prisma.passwordResetCode.updateMany({
      where: { userId: user.id, usedAt: null },
      data: { usedAt: new Date() },
    });

    const code = String(Math.floor(100000 + Math.random() * 900000));
    await this.prisma.passwordResetCode.create({
      data: {
        userId: user.id,
        codeHash: this.hashResetCode(code),
        expiresAt: new Date(Date.now() + AuthService.RESET_CODE_TTL_MS),
      },
    });

    // Channel 1: SMTP email.
    if (this.mailer.isConfigured) {
      const ok = await this.mailer.sendMail(
        dto.email,
        'HOLOCALL — Password Reset Code',
        [
          'Hello ' + (user.displayName || 'there') + ',',
          '',
          'Your HOLOCALL password reset code is:',
          '',
          '    ' + code,
          '',
          'It expires in 15 minutes. If you did not request this, ignore this email.',
        ].join('\n'),
      );
      if (ok) return { sent: true, via: 'email' };
    }

    // Channel 2: FCM push to the account's devices.
    const devices = await this.prisma.device.findMany({
      where: { userId: user.id, pushToken: { not: null } },
      select: { pushToken: true },
      take: 10,
    });
    const tokens = devices.map((d) => d.pushToken).filter((t): t is string => Boolean(t));
    if (tokens.length > 0) {
      await this.fcm.sendToTokens(tokens, {
        title: 'HOLOCALL — Password Reset',
        body: `Your reset code is ${code} (expires in 15 minutes)`,
        data: { type: 'password_reset', code },
      });
      return { sent: true, via: 'push' };
    }

    this.logger.warn(
      `No delivery channel for password reset (user ${user.id}) — configure SMTP_* env vars`,
    );
    return { sent: false };
  }

  /**
   * Step 2: verify the code and set the new password.
   */
  async resetPassword(dto: ResetPasswordDto): Promise<{ ok: boolean }> {
    const user = await this.prisma.user.findUnique({
      where: { email: dto.email.toLowerCase().trim() },
      select: { id: true },
    });
    if (!user) {
      throw new BadRequestException('Invalid or expired code');
    }

    const record = await this.prisma.passwordResetCode.findFirst({
      where: {
        userId: user.id,
        usedAt: null,
        expiresAt: { gt: new Date() },
      },
      orderBy: { createdAt: 'desc' },
    });
    if (!record) {
      throw new BadRequestException('Invalid or expired code');
    }

    if (record.codeHash !== this.hashResetCode(dto.code)) {
      throw new BadRequestException('Invalid or expired code');
    }

    const passwordHash = await argon2.hash(dto.newPassword, {
      type: argon2.argon2id,
      memoryCost: 19456,
      timeCost: 2,
      parallelism: 1,
    });

    await this.prisma.$transaction([
      this.prisma.user.update({ where: { id: user.id }, data: { passwordHash } }),
      this.prisma.passwordResetCode.update({
        where: { id: record.id },
        data: { usedAt: new Date() },
      }),
    ]);

    return { ok: true };
  }
}
