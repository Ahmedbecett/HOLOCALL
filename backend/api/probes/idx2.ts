/**
 * Bisection stage 2: a full working clone of api/index (static AppModule
 * import + NestFactory.create + pipes/filters/swagger + init + serverless).
 * If THIS answers while /api/v1 stays silent, the api/index FUNCTION
 * itself (its lambda packaging/config) is broken — not the code shape.
 */
import { NestFactory } from '@nestjs/core';
import { ValidationPipe, Logger } from '@nestjs/common';
import { SwaggerModule, DocumentBuilder } from '@nestjs/swagger';
import helmet from 'helmet';
// eslint-disable-next-line @typescript-eslint/no-var-requires
const compression = require('compression') as (...args: any[]) => any;
import serverless from 'serverless-http';
import { ConfigService } from '@nestjs/config';
import { AppModule } from '../../src/app.module';
import { AllExceptionsFilter } from '../../src/common/filters/all-exceptions.filter';
import { TransformInterceptor } from '../../src/common/interceptors/transform.interceptor';
import { RequestIdMiddleware } from '../../src/common/middleware/request-id.middleware';

export default async function handler(_req: any, res: any) {
  const started = Date.now();
  const app = await NestFactory.create(AppModule, { bufferLogs: true });
  const configService = app.get(ConfigService);
  const apiPrefix = configService.get<string>('API_PREFIX', 'api/v1');
  app.use(helmet());
  app.use(compression());
  app.setGlobalPrefix(apiPrefix);
  app.useGlobalPipes(new ValidationPipe({ whitelist: true }));
  app.useGlobalFilters(new AllExceptionsFilter());
  app.useGlobalInterceptors(new TransformInterceptor());
  app.use(new RequestIdMiddleware().use.bind(new RequestIdMiddleware()));
  await app.init();
  void serverless;
  res.statusCode = 200;
  res.setHeader('content-type', 'application/json');
  res.end(JSON.stringify({ probe: 'idx2-full-clone', ok: true, bootMs: Date.now() - started }));
}
