import { CanActivate, ExecutionContext, ForbiddenException, Injectable } from '@nestjs/common';
import { ConfigService } from '@nestjs/config';
import { timingSafeEqual } from 'crypto';

/**
 * Protects /api/v1/admin/* endpoints.
 *
 * Accepts either:
 *  - A valid `x-admin-api-key` matching `ADMIN_API_KEY`, OR
 *  - An authenticated JWT user whose ID is listed in `ADMIN_USER_IDS`.
 *
 * When neither env var is configured (local dev), still requires an
 * authenticated user so endpoints are never anonymously open.
 */
@Injectable()
export class AdminGuard implements CanActivate {
  constructor(private readonly configService: ConfigService) {}

  canActivate(context: ExecutionContext): boolean {
    const req = context.switchToHttp().getRequest();
    const configuredKey = this.configService.get<string>('ADMIN_API_KEY')?.trim();
    const allowedIds = (this.configService.get<string>('ADMIN_USER_IDS') || '')
      .split(',')
      .map((s) => s.trim())
      .filter(Boolean);

    const providedKey = String(req.headers?.['x-admin-api-key'] || '').trim();
    if (configuredKey && providedKey) {
      const a = Buffer.from(configuredKey, 'utf8');
      const b = Buffer.from(providedKey, 'utf8');
      if (a.length === b.length && timingSafeEqual(a, b)) {
        return true;
      }
      throw new ForbiddenException('Invalid admin API key');
    }

    const userId: string | undefined = req.user?.id;
    if (allowedIds.length > 0) {
      if (userId && allowedIds.includes(userId)) return true;
      throw new ForbiddenException('Admin privileges required');
    }

    if (configuredKey) {
      throw new ForbiddenException('Admin API key required');
    }

    if (!userId) {
      throw new ForbiddenException('Authentication required');
    }

    return true;
  }
}
