import { Injectable, Logger } from '@nestjs/common';
import { ConfigService } from '@nestjs/config';
import * as nodemailer from 'nodemailer';

/**
 * Mailer with two delivery channels, tried in order:
 *
 * 1. Brevo API v3 (HTTPS) — preferred. `POST https://api.brevo.com/v3/smtp/email`
 *    with the `api-key` header (BREVO_API_KEY). HTTPS is the most reliable
 *    path from Vercel serverless (no raw SMTP sockets needed).
 * 2. Classic SMTP (SMTP_HOST/SMTP_PORT/SMTP_USER/SMTP_PASS) — fallback for
 *    any provider; kept for local/dev.
 *
 * When neither is configured the service reports unconfigured and callers
 * fall back (e.g. FCM push for password-reset codes). No credentials are
 * ever hardcoded.
 */
@Injectable()
export class MailerService {
  private readonly logger = new Logger(MailerService.name);
  private readonly transporter: nodemailer.Transporter | null = null;
  private readonly from: string;
  private readonly brevoApiKey: string | null;
  private readonly brevoEndpoint: string;

  readonly isConfigured: boolean;

  constructor(private readonly configService: ConfigService) {
    const host = this.configService.get<string>('SMTP_HOST');
    const port = Number(this.configService.get<string>('SMTP_PORT', '587'));
    const user = this.configService.get<string>('SMTP_USER');
    const pass = this.configService.get<string>('SMTP_PASS');

    this.brevoApiKey = this.configService.get<string>('BREVO_API_KEY') || null;
    this.brevoEndpoint =
      this.configService.get<string>('BREVO_API_ENDPOINT') || 'https://api.brevo.com/v3/smtp/email';

    this.from =
      this.configService.get<string>('MAIL_FROM', '') ||
      `HOLOCALL <${user || 'no-reply@holocall.app'}>`;

    this.isConfigured = Boolean(this.brevoApiKey) || Boolean(host && user && pass);

    if (this.brevoApiKey) {
      this.logger.log('Brevo API mailer configured (HTTPS v3)');
    } else if (host && user && pass) {
      this.transporter = nodemailer.createTransport({
        host,
        port,
        secure: port === 465,
        auth: { user, pass },
      });
      this.logger.log(`SMTP mailer configured -> ${host}:${port}`);
    } else {
      this.logger.warn(
        'No mailer configured — set BREVO_API_KEY (+ MAIL_FROM) or SMTP_* to enable email delivery',
      );
    }
  }

  /** Brevo transactional email via HTTPS API. */
  private async sendViaBrevo(
    to: string,
    subject: string,
    html: string,
    text: string,
  ): Promise<boolean> {
    try {
      const controller = new AbortController();
      const timeout = setTimeout(() => controller.abort(), 15_000);
      const res = await (globalThis as any).fetch(this.brevoEndpoint, {
        method: 'POST',
        headers: {
          accept: 'application/json',
          'content-type': 'application/json',
          'api-key': this.brevoApiKey!,
        },
        body: JSON.stringify({
          sender: this.parseFrom(),
          to: [{ email: to }],
          subject,
          htmlContent: html,
          textContent: text,
        }),
        signal: controller.signal,
      });
      clearTimeout(timeout);
      if (!res.ok) {
        const body = await res.text().catch(() => '');
        this.logger.error(`Brevo API ${res.status}: ${body.slice(0, 200)}`);
        return false;
      }
      return true;
    } catch (e: any) {
      this.logger.error(`Brevo API failed: ${String(e?.message || e).slice(0, 200)}`);
      return false;
    }
  }

  /** "HOLOCALL <no-reply@x>" -> { name, email }; plain email also accepted. */
  private parseFrom(): { name: string; email: string } {
    const m = /^(.*)<(.+)>\s*$/.exec(this.from.trim());
    if (m) {
      return { name: m[1].trim().replace(/^"|"$/g, '') || 'HOLOCALL', email: m[2].trim() };
    }
    return { name: 'HOLOCALL', email: this.from.trim() };
  }

  async sendMail(to: string, subject: string, text: string): Promise<boolean> {
    const html = this.wrapHtml(subject, text);
    if (this.brevoApiKey) {
      const ok = await this.sendViaBrevo(to, subject, html, text);
      if (ok) return true;
      // fall through to SMTP if Brevo fails and SMTP exists
      if (!this.transporter) return false;
    }
    if (!this.transporter) {
      return false;
    }
    try {
      await this.transporter.sendMail({ from: this.from, to, subject, text, html });
      return true;
    } catch (e: any) {
      this.logger.error(`sendMail failed: ${String(e?.message || e).slice(0, 200)}`);
      return false;
    }
  }

  /** Bilingual dark-styled template for transactional mail. */
  private wrapHtml(subject: string, text: string): string {
    const body = text
      .split('\n')
      .map((l) => `<p style="margin:0 0 12px;line-height:1.6">${l.replace(/[<>&]/g, '')}</p>`)
      .join('');
    return `<div style="background:#090B12;padding:32px;font-family:Segoe UI,Arial,sans-serif;color:#FFFFFF">
      <div style="max-width:520px;margin:0 auto;background:#121827;border-radius:16px;padding:32px;border:1px solid #2A3040">
        <div style="font-size:22px;font-weight:800;color:#397BFF;letter-spacing:1px;margin-bottom:8px">HOLOCALL</div>
        <div style="color:#A5AEC0;font-size:13px;margin-bottom:24px">See the person. Feel the presence.</div>
        ${body}
        <div style="color:#5A6378;font-size:11px;margin-top:24px;border-top:1px solid #2A3040;padding-top:12px">
          This is an automated HOLOCALL security message. / رسالة أمنية آلية من HOLOCALL
        </div>
      </div>
    </div>`;
  }
}
