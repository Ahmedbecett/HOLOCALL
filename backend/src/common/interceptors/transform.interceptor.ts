import { Injectable, NestInterceptor, ExecutionContext, CallHandler } from '@nestjs/common';
import { Observable } from 'rxjs';
import { map } from 'rxjs/operators';

/**
 * PASS-THROUGH interceptor.
 *
 * The Android app (Gson + `Response<T>.body()`) consumes ENDPOINT DATA
 * directly (e.g. `accessToken` at the top level of AuthResponse). Wrapping
 * payloads in an envelope made every field arrive nested and silently null
 * on the client. The contract is therefore: handlers return their data,
 * the HTTP layer ships it as-is. Errors keep the AllExceptionsFilter shape
 * ({ success:false, error:{ code, message } }), which the app surfaces by
 * HTTP code + message fallback.
 */
@Injectable()
export class TransformInterceptor<T> implements NestInterceptor<T, T> {
  intercept(_context: ExecutionContext, next: CallHandler): Observable<T> {
    return next.handle().pipe(map((data) => data));
  }
}
