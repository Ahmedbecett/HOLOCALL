import * as Joi from 'joi';

export const validationSchema = Joi.object({
  NODE_ENV: Joi.string()
    .valid('development', 'production', 'test')
    .default('development'),
  PORT: Joi.number().default(3000),
  API_PREFIX: Joi.string().default('api/v1'),

  // Database
  DATABASE_URL: Joi.string().required(),

  // Redis
  REDIS_HOST: Joi.string().default('localhost'),
  REDIS_PORT: Joi.number().default(6379),
  REDIS_USERNAME: Joi.string().allow('').optional(),
  REDIS_PASSWORD: Joi.string().allow('').optional(),
  REDIS_TLS: Joi.boolean().default(false),

  // JWT
  JWT_SECRET: Joi.string().required(),
  JWT_EXPIRES_IN: Joi.string().default('15m'),
  JWT_REFRESH_SECRET: Joi.string().required(),
  JWT_REFRESH_EXPIRES_IN: Joi.string().default('7d'),

  // Optional Firebase Admin. Keep disabled on free runtimes without ADC.
  ENABLE_FIREBASE_ADMIN: Joi.boolean().default(false),
  FIREBASE_PROJECT_ID: Joi.when('ENABLE_FIREBASE_ADMIN', {
    is: true,
    then: Joi.string().required(),
    otherwise: Joi.string().optional(),
  }),
  FIREBASE_STORAGE_BUCKET: Joi.when('ENABLE_FIREBASE_ADMIN', {
    is: true,
    then: Joi.string().required(),
    otherwise: Joi.string().optional(),
  }),
  FIREBASE_SIGNED_URL_EXPIRES: Joi.number().min(60).max(604800).default(3600),

  // Avatar Reconstruction
  AVATAR_RECON_PROVIDER: Joi.string().optional(),
  AVATAR_RECON_API_KEY: Joi.string().optional(),
  AVATAR_RECON_API_URL: Joi.string().optional(),

  // Email
  SMTP_HOST: Joi.string().optional(),
  SMTP_PORT: Joi.number().default(587),
  SMTP_USER: Joi.string().optional(),
  SMTP_PASSWORD: Joi.string().optional(),
  SMTP_FROM: Joi.string().optional(),

  // WebRTC
  TURN_SERVER_URL: Joi.string().optional(),
  TURN_USERNAME: Joi.string().optional(),
  TURN_PASSWORD: Joi.string().optional(),
  STUN_SERVER: Joi.string().default('stun:stun.l.google.com:19302'),

  // Rate Limiting
  RATE_LIMIT_TTL: Joi.number().default(60),
  RATE_LIMIT_MAX: Joi.number().default(100),

  // Upload
  MAX_AVATAR_FILE_SIZE: Joi.number().default(52428800),
  MAX_MESSAGE_FILE_SIZE: Joi.number().default(10485760),

  // CORS
  CORS_ORIGINS: Joi.string().default('*'),

  // Logging
  LOG_LEVEL: Joi.string()
    .valid('error', 'warn', 'info', 'debug', 'verbose')
    .default('info'),
});
