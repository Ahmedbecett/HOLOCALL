import { Body, Controller, Get, Headers, Post } from '@nestjs/common';
import { ApiBearerAuth, ApiOperation, ApiTags } from '@nestjs/swagger';
import { SubscriptionPlan } from '@prisma/client';
import { IsEnum } from 'class-validator';
import { CurrentUser } from '../common/decorators/current-user.decorator';
import { Public } from '../common/decorators/public.decorator';
import { BillingWebhookEvent, SubscriptionsService } from './subscriptions.service';

export class CreateCheckoutDto {
  @IsEnum(SubscriptionPlan)
  planId!: SubscriptionPlan;
}

@ApiTags('subscriptions')
@Controller('subscriptions')
export class SubscriptionsController {
  constructor(private readonly subscriptionsService: SubscriptionsService) {}

  @Public()
  @Get('plans')
  @ApiOperation({ summary: 'List HOLOCALL membership plans and entitlements' })
  listPlans() {
    return { plans: this.subscriptionsService.listPlans() };
  }

  @ApiBearerAuth()
  @Get('me')
  @ApiOperation({ summary: 'Get authenticated user subscription status and entitlements' })
  getMySubscription(@CurrentUser('id') userId: string) {
    return this.subscriptionsService.getMySubscription(userId);
  }

  @ApiBearerAuth()
  @Post('checkout')
  @ApiOperation({ summary: 'Create a checkout session for PLUS or CREATOR tier' })
  createCheckout(@CurrentUser('id') userId: string, @Body() dto: CreateCheckoutDto) {
    return this.subscriptionsService.createCheckoutSession(userId, dto.planId);
  }

  @ApiBearerAuth()
  @Post('cancel')
  @ApiOperation({ summary: 'Cancel active paid subscription (keeps access until period end)' })
  cancel(@CurrentUser('id') userId: string) {
    return this.subscriptionsService.cancelSubscription(userId);
  }

  @Public()
  @Post('webhook')
  @ApiOperation({ summary: 'Signed billing provider webhook to synchronize subscription status' })
  handleWebhook(
    @Headers('x-holocall-signature') signature: string | undefined,
    @Body() event: BillingWebhookEvent,
  ) {
    const rawPayload = JSON.stringify(event ?? {});
    return this.subscriptionsService.handleWebhook(rawPayload, signature, event);
  }
}
