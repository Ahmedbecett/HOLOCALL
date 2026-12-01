import { Injectable, Logger } from '@nestjs/common';
import { ConfigService } from '@nestjs/config';
import * as nodemailer from 'nodemailer';

/**
 * SMTP mailer with graceful degradation: when SMTP_* env vars are absent the
 * service reports unconfigured and callers fall back (e.g. FCM push for
 * password-reset codes). No credentials are ever hardcoded.
 */
@Injectable()
export class MailerService {
  private readonly logger = new Logger(MailerService.name);
  private readonly transporter: nodemailer.Transporter | null = null;
  private readonly from: string;

  readonly isConfigured: boolean;

  constructor(private readonly configService: ConfigService) {
    const host = this.configService.get<string>('SMTP_HOST');
    const port = Number(this.configService.get<string>('SMTP_PORT', '587'));
    const user = this.configService.get<string>('SMTP_USER');
    const pass = this.configService.get<string>('SMTP_PASS');

    this.isConfigured = Boolean(host && user && pass);
    this.from = this.configService.get<string>('MAIL_FROM', `HOLOCALL <${user || 'no-reply@holocall.app'}>`);

    if (this.isConfigured) {
      this.transporter = nodemailer.createTransport({
        host,
        port,
        secure: port === 465,
        auth: { user, pass },
      });
      this.logger.log(`SMTP mailer configured → ${host}:${port}`);
    } else {
      this.logger.warn('SMTP not configured — email delivery disabled (add SMTP_HOST/SMTP_PORT/SMTP_USER/SMTP_PASS)');
    }
  }

  async sendMail(to: string, subject: string, text: string): Promise<boolean> {
    if (!this.transporter) {
      return false;
    }
    try {
      await this.transporter.sendMail({ from: this.from, to, subject, text });
      return true;
    } catch (e: any) {
      this.logger.error(`sendMail failed: ${String(e?.message || e).slice(0, 200)}`);
      return false;
    }
  }
}
