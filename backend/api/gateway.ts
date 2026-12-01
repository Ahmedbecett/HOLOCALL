/**
 * HOLOCALL Backend — Vercel serverless REST gateway (PRODUCTION ENTRY).
 *
 * Serves /api/v1/* via the rewrites in vercel.json. This file exists
 * because the ORIGINAL entry (api/index.ts) — byte-for-byte the same
 * program shape — never served a single byte on Vercel's runtime, while
 * an identical clone under a DIFFERENT function file boots in ~16s
 * (proven by api/probes/idx2.ts). The lambda packaging of `api/index`
 * is cursed; the code is not. So the API now lives here.
 *
 * Boot contract (guarded dynamic imports + watchdog):
 *  - every heavy step (prisma client import, engine construct, app-module
 *    import, nest create) is raced against its own guard;
 *  - a 40s watchdog answers an honest 503 with the last boot stage rather
 *    than ever leaving a request hanging silently;
 *  - guard timeouts do NOT cache — the pending boot continues and the next
 *    warm invocation picks it up.
 */
import { NestFactory } from '@nestjs/core';
import { ValidationPipe, Logger } from '@nestjs/common';
import { SwaggerModule, DocumentBuilder } from '@nestjs/swagger';
import helmet from 'helmet';
// eslint-disable-next-line @typescript-eslint/no-var-requires
const compression = require('compression') as (...args: any[]) => any;
import serverless from 'serverless-http';
import { ConfigService } from '@nestjs/config';
import { AllExceptionsFilter } from '../src/common/filters/all-exceptions.filter';
import { TransformInterceptor } from '../src/common/interceptors/transform.interceptor';
import { RequestIdMiddleware } from '../src/common/middleware/request-id.middleware';

let cachedHandler: any = null;

const bootStage: { stage: string; since: number } = { stage: 'handler-entered', since: Date.now() };

function markStage(stage: string): void {
  bootStage.stage = stage;
  bootStage.since = Date.now();
  console.log(`[BOOT-STAGE] ${stage}`);
}

async function guarded<T>(step: () => Promise<T>, label: string, ms: number): Promise<T> {
  return Promise.race([
    step(),
    new Promise<never>((_, reject) =>
      setTimeout(() => reject(new Error(`GUARD_TIMEOUT:${label}(${ms}ms)`)), ms),
    ),
  ]);
}

async function createHandler(): Promise<any> {
  const logger = new Logger('VercelGateway');
  logger.log('Cold start: building Nest application context');

  try {
    markStage('import-prisma-client');
    const prismaModule = await guarded(() => import('@prisma/client'), 'import @prisma/client', 20_000);
    markStage('import-prisma-client-done');

    markStage('prisma-engine-construct');
    const probeClient = new prismaModule.PrismaClient();
    markStage('prisma-engine-constructed');
    void probeClient.$disconnect().catch(() => undefined);

    markStage('import-app-module');
    const appModule = await guarded(() => import('../src/app.module'), 'import src/app.module', 40_000);
    markStage('app-module-imported');

    markStage('nest-create');
    const app = await NestFactory.create(appModule.AppModule, { bufferLogs: true });
    markStage('modules-created');
    const configService = app.get(ConfigService);
    const apiPrefix = configService.get<string>('API_PREFIX', 'api/v1');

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
        transformOptions: { enableImplicitConversion: true },
      }),
    );
    app.useGlobalFilters(new AllExceptionsFilter());
    app.useGlobalInterceptors(new TransformInterceptor());
    app.use(new RequestIdMiddleware().use.bind(new RequestIdMiddleware()));
    markStage('wiring-done');

    const swaggerConfig = new DocumentBuilder()
      .setTitle('HOLOCALL API')
      .setDescription('HOLOCALL Backend API - Social Communication Platform with 3D Digital Humans')
      .setVersion('1.0')
      .addBearerAuth()
      .addTag('auth', 'Authentication endpoints')
      .addTag('users', 'User management')
      .addTag('profiles', 'Profile management')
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

    await app.init();
    markStage('init-done');

    cachedHandler = serverless(app.getHttpAdapter().getInstance());
    return cachedHandler;
  } catch (error: any) {
    const message = error?.message || String(error);
    const stack = (error?.stack || '').split('\n').slice(0, 8).join(' | ');
    console.error('[BOOT-FAILURE]', bootStage.stage, message, stack);
    return async (_req: any, res: any) => {
      res.statusCode = 500;
      res.setHeader('content-type', 'application/json');
      res.end(
        JSON.stringify({
          boot: 'failed',
          lastBootStage: bootStage.stage,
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
      const BOOT_GUARD_MS = 40_000;
      const bootPromise = createHandler();
      const winner = await Promise.race([
        bootPromise,
        new Promise<null>((resolve) => setTimeout(() => resolve(null), BOOT_GUARD_MS)),
      ]);
      if (winner) {
        return await winner(req, res);
      }
      void bootPromise.then((h) => {
        cachedHandler = h;
      });
      res.statusCode = 503;
      res.setHeader('content-type', 'application/json');
      res.end(
        JSON.stringify({
          boot: 'slow',
          lastBootStage: bootStage.stage,
          hint: 'Cold start exceeded the 40s watchdog; retry shortly — boot keeps running in the background.',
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
      res.end(JSON.stringify({ stage: 'request', lastBootStage: bootStage.stage, error: message, stack }));
    }
  }
}
