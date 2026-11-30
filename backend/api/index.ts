/**
 * HOLOCALL Backend — Vercel serverless entry (REST).
 *
 * The classic server entrypoint (src/main.ts) boots a long-running HTTP
 * listener + Socket.IO signaling gateway; Vercel's serverless functions
 * can only serve request/response, so this adapter builds the same Nest
 * application (same pipes, filters, interceptors, Swagger) WITHOUT the
 * listener and passes Vercel requests directly to Express.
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
import type { RequestListener } from 'http';
import { AppModule } from '../src/app.module';
import { ConfigService } from '@nestjs/config';
import { AllExceptionsFilter } from '../src/common/filters/all-exceptions.filter';
import { TransformInterceptor } from '../src/common/interceptors/transform.interceptor';
import { RequestIdMiddleware } from '../src/common/middleware/request-id.middleware';

let handlerPromise: Promise<RequestListener> | undefined;

async function createHandler(): Promise<RequestListener> {
  const logger = new Logger('VercelBootstrap');
  logger.log('Cold start: building Nest application context');

  const app = await NestFactory.create(AppModule, { bufferLogs: false, abortOnError: false });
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

  // Vercel supplies native Node req/res objects, not AWS Lambda events.
  // Initialize routes without opening a TCP listener.
  await app.init();
  logger.log('Nest application initialized; handing requests to Express');
  return app.getHttpAdapter().getInstance();
}

export default async function handler(req: any, res: any) {
  try {
    // Share in-flight bootstrap across concurrent cold-start requests.
    if (!handlerPromise) {
      handlerPromise = createHandler().catch((error) => {
        handlerPromise = undefined;
        throw error;
      });
    }
    const expressHandler = await handlerPromise;
    return expressHandler(req, res);
  } catch (error) {
    // Keep diagnostics in logs, never expose credentials or stacks.
    new Logger('VercelBootstrap').error('Application bootstrap failed', error);
    res.statusCode = 500;
    res.setHeader('content-type', 'application/json');
    res.end(JSON.stringify({ statusCode: 500, message: 'Application initialization failed' }));
  }
}
