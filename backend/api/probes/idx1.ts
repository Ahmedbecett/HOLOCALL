/**
 * Bisection stage 1: replicate api/index's STATIC import head exactly.
 * SILENCE = one of these imports kills the isolate on the runtime.
 */
import { NestFactory } from '@nestjs/core';
import { ValidationPipe, Logger } from '@nestjs/common';
import { SwaggerModule, DocumentBuilder } from '@nestjs/swagger';
import helmet from 'helmet';
// eslint-disable-next-line @typescript-eslint/no-var-requires
const compression = require('compression') as (...args: any[]) => any;
import serverless from 'serverless-http';
import { ConfigService } from '@nestjs/config';
import { AllExceptionsFilter } from '../../src/common/filters/all-exceptions.filter';
import { TransformInterceptor } from '../../src/common/interceptors/transform.interceptor';
import { RequestIdMiddleware } from '../../src/common/middleware/request-id.middleware';

export default function handler(_req: any, res: any) {
  void NestFactory;
  void ValidationPipe;
  void Logger;
  void SwaggerModule;
  void DocumentBuilder;
  void helmet;
  void compression;
  void serverless;
  void ConfigService;
  void AllExceptionsFilter;
  void TransformInterceptor;
  void RequestIdMiddleware;
  res.statusCode = 200;
  res.setHeader('content-type', 'application/json');
  res.end(JSON.stringify({ probe: 'idx1-static-head', ok: true }));
}
