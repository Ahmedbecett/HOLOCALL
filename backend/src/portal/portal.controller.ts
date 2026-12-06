import { Controller, Get } from '@nestjs/common';
import { ApiTags, ApiOperation } from '@nestjs/swagger';
import { PortalService } from './portal.service';

@ApiTags('portal')
@Controller('portal')
export class PortalController {
  constructor(private readonly portal: PortalService) {}
  @Get('backgrounds')
  @ApiOperation({ summary: 'قائمة خلفيات وضع البوابة' })
  backgrounds() { return this.portal.getPortals(); }
}
