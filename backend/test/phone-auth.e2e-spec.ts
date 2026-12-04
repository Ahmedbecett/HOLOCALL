/**
 * PHONE LOGIN e2e — real HTTP against the throwaway CI database.
 *
 * The CI environment has no SMS provider, so the service returns `devCode` for
 * the test to use. That is exactly the branch that must be safe: in production
 * (NODE_ENV=production) the same call refuses instead of leaking a code.
 */
/* eslint-disable @typescript-eslint/no-explicit-any */
import { Test, TestingModule } from '@nestjs/testing';
import { INestApplication, ValidationPipe } from '@nestjs/common';
import * as request from 'supertest';
import { AppModule } from '../src/app.module';

type Res = { status: number; body: any };
let APP: INestApplication;

const rnd = () => Math.floor(Math.random() * 900000) + 100000;

async function post(path: string, body: any, ok: number[]): Promise<Res> {
  const res: Res = await request(APP.getHttpServer()).post(path).send(body);
  if (!ok.includes(res.status)) {
    console.log(`::error::PHONE ${path} UNEXPECTED HTTP ${res.status} body=${JSON.stringify(res.body || {}).slice(0, 200)}`);
  }
  return res;
}

jest.setTimeout(180000);

describe('Phone login (e2e)', () => {
  beforeAll(async () => {
    const moduleFixture: TestingModule = await Test.createTestingModule({ imports: [AppModule] }).compile();
    APP = moduleFixture.createNestApplication();
    APP.setGlobalPrefix('api/v1');
    APP.useGlobalPipes(new ValidationPipe({ whitelist: true }));
    await APP.init();
    console.log('::notice::PHONE app booted');
  }, 120000);

  afterAll(async () => {
    if (APP) await APP.close();
  });

  it('sends a code, rejects wrong codes, then signs in and returns tokens', async () => {
    const phone = `+2136${rnd()}${rnd()}`.slice(0, 13);

    // A malformed number is rejected before any row is written.
    const bad = await post('/api/v1/auth/phone/request', { phone: '0555' }, [400]);
    expect(bad.status).toBe(400);

    const sent = await post('/api/v1/auth/phone/request', { phone }, [200]);
    expect(sent.status).toBe(200);
    expect(sent.body.phone).toBe(phone.replace(/[\s-]/g, ''));
    const code: string | undefined = sent.body.devCode;
    expect(typeof code).toBe('string');

    const wrong = code === '000000' ? '111111' : '000000';
    const rejected = await post('/api/v1/auth/phone/verify', { phone, code: wrong }, [401]);
    expect(rejected.status).toBe(401);

    const verified = await post('/api/v1/auth/phone/verify', { phone, code }, [200, 201]);
    expect(verified.status).toBe(200);
    expect(typeof verified.body.accessToken).toBe('string');
    expect(verified.body.accessToken.length).toBeGreaterThan(20);
    expect(verified.body.created).toBe(true);

    // The code is single use.
    const replay = await post('/api/v1/auth/phone/verify', { phone, code }, [401]);
    expect(replay.status).toBe(401);

    // A second login for the same number does not create a second account.
    const again = await post('/api/v1/auth/phone/request', { phone }, [200]);
    const code2: string = again.body.devCode;
    const second = await post('/api/v1/auth/phone/verify', { phone, code: code2 }, [200]);
    expect(second.body.created).toBe(false);
    expect(second.body.userId).toBe(verified.body.userId);
  });
});
