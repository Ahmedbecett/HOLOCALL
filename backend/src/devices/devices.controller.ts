import { Body, Controller, Delete, Get, Param, Put } from '@nestjs/common';
import { ApiBearerAuth, ApiOperation, ApiTags } from '@nestjs/swagger';
import { DevicesService } from './devices.service';
import { RegisterDeviceDto } from './dto/register-device.dto';
import { CurrentUser } from '../common/decorators/current-user.decorator';

@ApiTags('devices')
@ApiBearerAuth()
@Controller('devices')
export class DevicesController {
  constructor(private readonly devicesService: DevicesService) {}

  @Put()
  @ApiOperation({
    summary: 'Register / refresh a device and its FCM push token',
    description: 'Called on app start and whenever Firebase delivers a refreshed token.',
  })
  async registerDevice(@CurrentUser('id') userId: string, @Body() dto: RegisterDeviceDto) {
    return this.devicesService.registerDevice(userId, dto);
  }

  @Get('me')
  @ApiOperation({ summary: 'List my registered devices' })
  async getMyDevices(@CurrentUser('id') userId: string) {
    return this.devicesService.getMyDevices(userId);
  }

  @Delete(':deviceId')
  @ApiOperation({ summary: 'Unregister a device (logout / uninstall)' })
  async removeDevice(@CurrentUser('id') userId: string, @Param('deviceId') deviceId: string) {
    return this.devicesService.removeDevice(userId, deviceId);
  }
}
