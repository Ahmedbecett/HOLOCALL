/**
 * HOLOCALL Backend — Vercel serverless REST gateway (PRODUCTION ENTRY).
 *
 * Serves /api/v1/* via the rewrites in vercel.json. Live evidence from the
 * api/probe/* bisection (see git history): functions whose heavy imports
 * are STATIC boot and answer (idx1 = 200, idx2 full-clone = 200 in ~16s),
 * while function files that use dynamic import() never serve a byte on
 * this runtime. So this entry uses PURE STATIC imports — the exact shape
 * proven by idx2 — plus a request-level diagnostic fallback.
 *
 * Cold start on a fresh instance is ~16s (Nest context + Prisma engine);
 * the handler is cached across warm invocations.
 */
import { NestFactory } from '@nestjs/core';
import { ValidationPipe, Logger } from '@nestjs/common';
import { SwaggerModule, DocumentBuilder } from '@nestjs/swagger';
import helmet from 'helmet';
// eslint-disable-next-line @typescript-eslint/no-var-requires
const compression = require('compression') as (...args: any[]) => any;
import { ConfigService } from '@nestjs/config';
import { AppModule } from '../src/app.module';
import { AllExceptionsFilter } from '../src/common/filters/all-exceptions.filter';
import { TransformInterceptor } from '../src/common/interceptors/transform.interceptor';
import { RequestIdMiddleware } from '../src/common/middleware/request-id.middleware';

let cachedHandler: any = null;
let cachedHandlerPromise: Promise<any> | null = null;
let coldStartMs = -1;

async function getHandler(): Promise<any> {
  if (cachedHandler) return cachedHandler;
  if (!cachedHandlerPromise) {
    cachedHandlerPromise = createHandler().catch((err) => {
      cachedHandlerPromise = null;
      throw err;
    });
  }
  return cachedHandlerPromise;
}

async function createHandler(): Promise<any> {
  const logger = new Logger('VercelGateway');
  logger.log('Cold start: building Nest application context');
  const started = Date.now();

  const app = await NestFactory.create(AppModule, { bufferLogs: true });
  const configService = app.get(ConfigService);
  const apiPrefix = configService.get<string>('API_PREFIX', 'api/v1');

  // Security + perf (same as src/main.ts)
  app.use(helmet());
  app.use(compression());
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

  // init() wires routes WITHOUT opening a TCP listener — serverless-http
  // bridges the express instance to Vercel's request/response model.
  await app.init();
  coldStartMs = Date.now() - started;
  logger.log(`Cold start complete in ${coldStartMs}ms`);

  // DIRECT bridging: the Express instance is itself a (req, res) Node
  // handler — exactly the shape Vercel invokes us with. serverless-http
  // (AWS Lambda event adapter) HANGS here and is the proven culprit.
  cachedHandler = app.getHttpAdapter().getInstance();
  return cachedHandler;
}

export default async function handler(req: any, res: any) {
  try {
    const appHandler = await getHandler();
    return await appHandler(req, res);
  } catch (error: any) {
    const message = error?.message || String(error);
    const stack = (error?.stack || '').split('\n').slice(0, 8).join(' | ');
    console.error('[GATEWAY-FAILURE]', message, stack);
    if (!res.headersSent) {
      res.statusCode = 500;
      res.setHeader('content-type', 'application/json');
      res.end(
        JSON.stringify({
          boot: coldStartMs < 0 ? 'failed-during-cold-start' : 'failed-on-request',
          coldStartMs,
          error: message,
          stack,
          hint: 'Send this JSON to the developer — it is the real cause.',
        }),
      );
    }
  }
}
