import {
  ExceptionFilter,
  Catch,
  ArgumentsHost,
  HttpException,
  HttpStatus,
  Logger,
} from '@nestjs/common';
import { Request, Response } from 'express';
import { v4 as uuidv4 } from 'uuid';

@Catch()
export class AllExceptionsFilter implements ExceptionFilter {
  private readonly logger = new Logger(AllExceptionsFilter.name);

  catch(exception: unknown, host: ArgumentsHost) {
    const ctx = host.switchToHttp();
    const response = ctx.getResponse<Response>();
    const request = ctx.getRequest<Request>();

    const requestId = (request.headers['x-request-id'] as string) || uuidv4();

    let status = HttpStatus.INTERNAL_SERVER_ERROR;
    let message = 'Internal server error';
    let errorCode = 'INTERNAL_ERROR';

    if (exception instanceof HttpException) {
      status = exception.getStatus();
      const exceptionResponse = exception.getResponse();

      if (typeof exceptionResponse === 'object' && exceptionResponse !== null) {
        const resp = exceptionResponse as Record<string, any>;
        message = resp.message || exception.message;
        errorCode = resp.error || errorCode;
      } else {
        message = exception.message;
      }
    } else if (exception instanceof Error) {
      const code =
        (exception as { code?: string; errorCode?: string }).code ||
        (exception as { errorCode?: string }).errorCode ||
        '';
      this.logger.error(`Unhandled exception (${code || 'ERR'}): ${exception.message}`, exception.stack);

      if (
        code === 'P1001' ||
        code === 'P1002' ||
        code === 'P1008' ||
        code === 'P1017' ||
        code === 'P2024' ||
        /Can't reach database server|Server has closed the connection|Connection terminated unexpectedly/i.test(
          exception.message,
        )
      ) {
        status = HttpStatus.SERVICE_UNAVAILABLE;
        errorCode = 'DB_UNAVAILABLE';
        message = 'Database is waking up — please retry in a few seconds';
      } else if (code === 'P2021' || code === 'P2022') {
        status = HttpStatus.INTERNAL_SERVER_ERROR;
        errorCode = 'SCHEMA_DRIFT';
        message = `Database schema mismatch (${code}) — automatic sync retry required`;
      } else {
        message = exception.message;
      }
    }

    response.status(status).json({
      success: false,
      data: null,
      error: {
        code: errorCode,
        message: Array.isArray(message) ? message : [message],
        statusCode: status,
        path: request.url,
        requestId,
      },
      requestId,
      timestamp: new Date().toISOString(),
    });
  }
}
