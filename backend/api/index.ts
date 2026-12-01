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
 * ## Why every heavy import is DYNAMIC and guarded
 *
 * A static `import { AppModule } from '../src/app.module'` loads the whole
 * dependency graph (Prisma engines, firebase-admin, socket.io, bull, ...)
 * at MODULE-LOAD time — before this handler ever runs. If any of those
 * steps hangs or hard-crashes the isolate, the request produces ZERO bytes
 * forever and NO diagnostic can ever fire. That was the "server is silent"
 * incident: /api/ping (pure Node, no deps) answered instantly while every
 * /api/v1 route hung indefinitely.
 *
 * Now each heavy step is a dynamic import raced against its own guard, in
 * order: prisma client import → prisma engine construction → app module
 * import → Nest context creation → wiring → init. The bootStage breadcrumb
 * travels into every diagnostic response (503 watchdog / 500 fallback), so
 * production pinpoints the exact hung step. A guard timeout does NOT cache
 * anything: the pending load keeps running in the background and the next
 * warm invocation picks up wherever it reached.
 */
import { NestFactory } from '@nestjs/core';
import { ValidationPipe, Logger } from '@nestjs/common';
import { SwaggerModule, DocumentBuilder } from '@nestjs/swagger';
import helmet from 'helmet';
// compression ships a CJS `module.exports` (the middleware function itself).
// A default import compiles to `compression_1.default(...)` and crashes at
// boot under Vercel's esModuleInterop=true — namespace/require works in both.
// eslint-disable-next-line @typescript-eslint/no-var-requires
const compression = require('compression') as (...args: any[]) => any;
import serverless from 'serverless-http';
import { ConfigService } from '@nestjs/config';
import { AllExceptionsFilter } from '../src/common/filters/all-exceptions.filter';
import { TransformInterceptor } from '../src/common/interceptors/transform.interceptor';
import { RequestIdMiddleware } from '../src/common/middleware/request-id.middleware';

let cachedHandler: any = null;

// Boot-stage breadcrumb: reported in every diagnostic response so a hung
// cold start is pinpointed to the exact step.
const bootStage: { stage: string; since: number } = {
  stage: 'handler-entered',
  since: Date.now(),
};

function markStage(stage: string): void {
  bootStage.stage = stage;
  bootStage.since = Date.now();
  console.log(`[BOOT-STAGE] ${stage}`);
}

/** Race a (dynamic-import or boot) step against a guard; label the timeout. */
async function guarded<T>(step: () => Promise<T>, label: string, ms: number): Promise<T> {
  return Promise.race([
    step(),
    new Promise<never>((_, reject) =>
      setTimeout(() => reject(new Error(`GUARD_TIMEOUT:${label}(${ms}ms)`)), ms),
    ),
  ]);
}

async function createHandler(): Promise<any> {
  const logger = new Logger('VercelBootstrap');
  logger.log('Cold start: building Nest application context');

  try {
    // ---- STEP 1: prisma client import (schema + engine binding paths) ----
    markStage('import-prisma-client');
    const prismaModule = await guarded(() => import('@prisma/client'), 'import @prisma/client', 20_000);
    markStage('import-prisma-client-done');

    // ---- STEP 2: prisma engine construction (spawns the query engine) ----
    markStage('prisma-engine-construct');
    const probeClient = new prismaModule.PrismaClient();
    markStage('prisma-engine-constructed');
    void probeClient.$disconnect().catch(() => undefined);

    // ---- STEP 3: the full Nest dependency graph ----
    markStage('import-app-module');
    const appModule = await guarded(() => import('../src/app.module'), 'import src/app.module', 40_000);
    markStage('app-module-imported');

    // ---- STEP 4: Nest context ----
    markStage('nest-create');
    const app = await NestFactory.create(appModule.AppModule, { bufferLogs: true });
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
      // WATCHDOG: cold start must NEVER hang a request silently. Race boot
      // against 40s; on timeout answer an honest 503 diagnostic WITHOUT
      // caching — boot keeps running in the background and the next warm
      // invocation uses it once ready.
      const BOOT_GUARD_MS = 40_000;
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
          hint: 'Cold start exceeded the 40s watchdog. lastBootStage pinpoints the step in progress (each import/engine step is separately guarded and will surface a GUARD_TIMEOUT label if it truly hangs). Retry in a few seconds.',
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
          lastBootStage: bootStage.stage,
          error: message,
          stack,
        }),
      );
    }
  }
}
