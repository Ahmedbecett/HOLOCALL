import { Injectable, Logger } from '@nestjs/common';
import { ConfigService } from '@nestjs/config';

/**
 * SMS delivery for phone login.
 *
 * Twilio is used when TWILIO_ACCOUNT_SID / TWILIO_AUTH_TOKEN / TWILIO_FROM are
 * configured. Without them the service reports `available = false` and the
 * caller decides what to do (in development it returns the code so the flow can
 * be tested end to end; in production it refuses instead of pretending a
 * message was sent).
 */
@Injectable()
export class SmsService {
  private readonly logger = new Logger(SmsService.name);

  constructor(private readonly config: ConfigService) {}

  get available(): boolean {
    return Boolean(
      this.config.get<string>('TWILIO_ACCOUNT_SID') &&
        this.config.get<string>('TWILIO_AUTH_TOKEN') &&
        this.config.get<string>('TWILIO_FROM'),
    );
  }

  /** Returns true when the provider accepted the message. Never throws. */
  async send(phone: string, body: string): Promise<boolean> {
    if (!this.available) {
      this.logger.warn(`No SMS provider configured — code for ${phone} was not sent`);
      return false;
    }
    const sid = this.config.get<string>('TWILIO_ACCOUNT_SID') as string;
    const token = this.config.get<string>('TWILIO_AUTH_TOKEN') as string;
    const from = this.config.get<string>('TWILIO_FROM') as string;
    try {
      const response = await fetch(
        `https://api.twilio.com/2010-04-01/Accounts/${sid}/Messages.json`,
        {
          method: 'POST',
          headers: {
            Authorization: `Basic ${Buffer.from(`${sid}:${token}`).toString('base64')}`,
            'Content-Type': 'application/x-www-form-urlencoded',
          },
          body: new URLSearchParams({ To: phone, From: from, Body: body }).toString(),
        },
      );
      if (!response.ok) {
        const text = await response.text();
        this.logger.warn(`SMS provider rejected the message (${response.status}): ${text.slice(0, 200)}`);
        return false;
      }
      return true;
    } catch (error) {
      this.logger.warn(`SMS delivery failed: ${(error as Error).message}`);
      return false;
    }
  }
}
