/**
 * HOLOCALL Backend — Vercel serverless entry (REST).
 *
 * The classic server entrypoint (src/main.ts) boots a long-running HTTP
 * listener + Socket.IO signaling gateway; Vercel's serverless functions
 * can only serve request/response, so this adapter builds the same Nest
 * application (same pipes, filters, interceptors, Swagger) WITHOUT the
 * listener and hands it to serverless-http per invocation.
 *
 * Scope: ALL REST endpoints (auth/login, users, contacts, calls, messages,
 * avatars, devices/FCM...). WebSocket signaling (/socket.io + /signaling)
 * is NOT supported by serverless — it keeps living on the Render free
 * deployment (WS_SIGNALING_URL in the Android app is unchanged).
 *
 * The handler is cached across warm invocations; cold starts rebuild it.
 */
import { NestFactory } from '@nestjs/core';
import { ValidationPipe, Logger } from '@nestjs/common';
import { SwaggerModule, DocumentBuilder } from '@nestjs/swagger';
import helmet from 'helmet';
// compression ships a CJS `module.exports` (the middleware function itself).
// CI's tsc (esModuleInterop=false) accepts a namespace import, but Vercel's
// @vercel/node FORCES esModuleInterop=true, where `import * as compression`
// is a non-callable namespace (TS2349). A plain require() works identically
// in both environments — same trick documented in src/main.ts.
// eslint-disable-next-line @typescript-eslint/no-var-requires
const compression = require('compression') as (...args: any[]) => any;
import serverless from 'serverless-http';
import { AppModule } from '../src/app.module';
import { ConfigService } from '@nestjs/config';
import { AllExceptionsFilter } from '../src/common/filters/all-exceptions.filter';
import { TransformInterceptor } from '../src/common/interceptors/transform.interceptor';
import { RequestIdMiddleware } from '../src/common/middleware/request-id.middleware';

let cachedHandler: any = null;

// Boot-stage breadcrumb: the 503 watchdog diagnostic reports the LAST
// completed stage so a hung cold start is pinpointed (e.g. stuck inside
// NestFactory.create = module init, vs stuck before init = wiring).
const bootStage: { stage: string; since: number } = {
  stage: 'not-started',
  since: Date.now(),
};

function markStage(stage: string): void {
  bootStage.stage = stage;
  bootStage.since = Date.now();
  console.log(`[BOOT-STAGE] ${stage}`);
}

async function createHandler(): Promise<any> {
  const logger = new Logger('VercelBootstrap');
  logger.log('Cold start: building Nest application context');

  try {
    markStage('nest-create');
    const app = await NestFactory.create(AppModule, { bufferLogs: true });
    markStage('modules-created');
    const configService = app.get(ConfigService);
    const apiPrefix = configService.get<string>('API_PREFIX', 'api/v1');

    // Security + perf (same as src/main.ts)
    app.use(helmet());
    app.use(compression());
    markStage('middleware-set');

    app.setGlobalPrefix(apiPrefix);

    app.enableCors({
      origin: configService.get<string>('CORS_ORIGINS', '*').split(','),
      credentials: true,
    });

    app.useGlobalPipes(
      new ValidationPipe({
        whitelist: true,
        forbidNonWhitelisted: true,
        transform: true,
        transformOptions: {
          enableImplicitConversion: true,
        },
      }),
    );

    app.useGlobalFilters(new AllExceptionsFilter());
    app.useGlobalInterceptors(new TransformInterceptor());
    app.use(new RequestIdMiddleware().use.bind(new RequestIdMiddleware()));

    // Swagger (same docs as the classic deployment)
    const swaggerConfig = new DocumentBuilder()
      .setTitle('HOLOCALL API')
      .setDescription('HOLOCALL Backend API - Social Communication Platform with 3D Digital Humans')
      .setVersion('1.0')
      .addBearerAuth()
      .addTag('auth', 'Authentication endpoints')
      .addTag('users', 'User management')
      .addTag('profiles', 'User profiles')
      .addTag('contacts', 'Contacts and friendships')
      .addTag('avatars', 'Digital avatar management')
      .addTag('calls', 'Call management')
      .addTag('messages', 'Messaging')
      .addTag('reports', 'Content reporting')
      .addTag('notifications', 'User notifications')
      .build();
    const document = SwaggerModule.createDocument(app, swaggerConfig);
    SwaggerModule.setup('api/docs', app, document);
    markStage('swagger-done');

    // init() wires routes WITHOUT opening a TCP listener — serverless-http
    // bridges the express instance to Vercel's request/response model.
    await app.init();
    markStage('init-done');
    cachedHandler = serverless(app.getHttpAdapter().getInstance());
    return cachedHandler;
  } catch (error: any) {
    // DIAGNOSTIC PROBE: never die silently. Whatever kills the cold start
    // (missing module, engine file, env validation, Redis client...) is
    // surfaced as JSON in the HTTP response itself.
    const message = error?.message || String(error);
    const stack = (error?.stack || '').split('\n').slice(0, 8).join(' | ');
    console.error('[BOOT-FAILURE]', message, stack);
    return async (_req: any, res: any) => {
      res.statusCode = 500;
      res.setHeader('content-type', 'application/json');
      res.end(
        JSON.stringify({
          boot: 'failed',
          error: message,
          stack,
          hint: 'Send this JSON to the developer — it is the real cause.',
        }),
      );
    };
  }
}

export default async function handler(req: any, res: any) {
  try {
    if (!cachedHandler) {
      // WATCHDOG: cold start (Nest context + Prisma connect) must NEVER hang
      // a request silently. Race boot against 12s; on timeout answer an
      // honest 503 diagnostic WITHOUT caching — boot keeps running in the
      // background and the next invocation uses it once ready (e.g. a
      // suspended Neon compute that woke up mid-flight).
      const BOOT_GUARD_MS = 25_000;
      const bootPromise = createHandler();
      const winner = await Promise.race([
        bootPromise,
        new Promise<null>((resolve) => setTimeout(() => resolve(null), BOOT_GUARD_MS)),
      ]);
      if (winner) {
        return await winner(req, res);
      }
      // Boot still pending — do NOT cache, keep waiting in background.
      void bootPromise.then((h) => {
        cachedHandler = h;
      });
      res.statusCode = 503;
      res.setHeader('content-type', 'application/json');
      res.end(
        JSON.stringify({
          boot: 'slow',
          lastBootStage: bootStage.stage,
          hint: 'Cold start exceeded the 25s watchdog. lastBootStage pinpoints where it is stuck (prisma connect is guarded to 8s and cannot be the sole cause of >25s). The function keeps booting; retry in a few seconds.',
        }),
      );
      return;
    }
    return await cachedHandler(req, res);
  } catch (error: any) {
    const message = error?.message || String(error);
    const stack = (error?.stack || '').split('\n').slice(0, 8).join(' | ');
    console.error('[REQUEST-FAILURE]', message, stack);
    if (!res.headersSent) {
      res.statusCode = 500;
      res.setHeader('content-type', 'application/json');
      res.end(
        JSON.stringify({
          stage: 'request',
          error: message,
          stack,
        }),
      );
    }
  }
}

