import { Controller, Get } from '@nestjs/common';
import { ApiTags, ApiOperation, ApiBearerAuth } from '@nestjs/swagger';
import { IceService } from './ice.service';
import { CurrentUser } from '../common/decorators/current-user.decorator';

/**
 * GET /api/v1/ice-servers
 *
 * Protected by the global JwtAuthGuard (APP_GUARD) - only authenticated
 * HOLOCALL users can fetch the STUN/TURN configuration. TURN credentials
 * are NOT an extra API key: the same JWT the app already uses authorizes
 * this call, satisfying the "no additional API key" constraint.
 */
@ApiTags('ice')
@ApiBearerAuth()
@Controller('ice-servers')
export class IceController {
  constructor(private readonly iceService: IceService) {}

  @Get()
  @ApiOperation({
    summary: 'WebRTC ICE servers (STUN + TURN UDP/TCP/TLS) for the authenticated caller',
  })
  getIceServers(@CurrentUser('id') userId?: string) {
    return this.iceService.getIceServers(userId);
  }
}
