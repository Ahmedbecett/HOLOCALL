import * as Joi from 'joi';

export const validationSchema = Joi.object({
  NODE_ENV: Joi.string().valid('development', 'production', 'test').default('development'),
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

  // S3 — OPTIONAL with graceful degradation: upload endpoints return a
  // clean 503 "Storage not configured" until credentials are provided
  // (Supabase → Storage → S3 credentials). Auth, contacts, calls and
  // messages work without it. This pattern mirrors the FCM handling.
  S3_ENDPOINT: Joi.string().optional(),
  S3_REGION: Joi.string().default('auto'),
  S3_ACCESS_KEY: Joi.string().optional(),
  S3_SECRET_KEY: Joi.string().optional(),
  S3_BUCKET: Joi.string().optional(),
  S3_PRESIGNED_URL_EXPIRES: Joi.number().default(3600),

  // Firebase — keyless ADC (Cloud Run) preferred. No JSON key required.
  // FCM_PROJECT_ID is the Firebase project for FCM. On Cloud Run the
  // runtime SA holocall-runtime@holocall-d288b.iam.gserviceaccount.com is
  // used via ADC; set only this env var.
  // GOOGLE_APPLICATION_CREDENTIALS may point to a WIF external-account file
  // for Render→GCP federation (see deploy/cloud-run/wif-for-render.md).
  // Legacy JSON env vars are deprecated but kept for backward compat.
  FCM_PROJECT_ID: Joi.string().optional(),
  GOOGLE_CLOUD_PROJECT: Joi.string().optional(),
  GCP_PROJECT_ID: Joi.string().optional(),
  GCE_METADATA_HOST: Joi.string().optional(),
  GOOGLE_APPLICATION_CREDENTIALS: Joi.string().optional(),
  K_SERVICE: Joi.string().optional(),
  // Legacy / deprecated — Org policy blocks new private-key creation
  FCM_PRIVATE_KEY: Joi.string().optional(),
  FCM_CLIENT_EMAIL: Joi.string().optional(),
  FIREBASE_SERVICE_ACCOUNT_JSON: Joi.string().optional(),
  FIREBASE_SERVICE_ACCOUNT_JSON_BASE64: Joi.string().optional(),

  // Avatar Reconstruction & Independent Rigging Layer
  AVATAR_RECON_PROVIDER: Joi.string()
    .valid('parametric', 'placeholder', 'tripo', 'hunyuan3d', 'trellis', 'meshy', 'http')
    .optional(),
  AVATAR_RECON_API_KEY: Joi.string().optional(),
  AVATAR_RECON_API_URL: Joi.string().optional(),
  AVATAR_RECON_HUNYUAN_URL: Joi.string().optional(),
  AVATAR_RECON_TRELLIS_URL: Joi.string().optional(),
  AVATAR_RECON_POLL_TIMEOUT_MS: Joi.number().optional(),
  AVATAR_RECON_POLL_INTERVAL_MS: Joi.number().optional(),
  AVATAR_RECON_MAX_JOBS_PER_HOUR: Joi.number().optional(),
  AVATAR_RECON_FALLBACK_TO_PARAMETRIC: Joi.boolean().optional(),
  AVATAR_RIGGING_PROVIDER: Joi.string().valid('none', 'tripo', 'blender').optional(),
  AVATAR_RIGGING_API_URL: Joi.string().optional(),
  AVATAR_RIGGING_API_KEY: Joi.string().optional(),

  // Gemini (optional AI layer): without a key the app behaves identically —
  // appearance analysis and description-to-customization are disabled.
  GEMINI_API_KEY: Joi.string().optional(),
  GEMINI_MODEL: Joi.string().optional(),
  GEMINI_MODEL_FALLBACKS: Joi.string().optional(),
  GEMINI_BASE_URL: Joi.string().optional(),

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
  TURN_STATIC_AUTH_SECRET: Joi.string().optional(),
  TURN_TTL_SECONDS: Joi.number().optional(),
  TURN_MAX_CREDENTIALS_PER_HOUR: Joi.number().optional(),
  METERED_TURN_USERNAME: Joi.string().optional(),
  METERED_TURN_PASSWORD: Joi.string().optional(),
  METERED_TURN_DOMAIN: Joi.string().optional(),
  STUN_SERVER: Joi.string().default('stun:stun.l.google.com:19302'),

  // Admin & Billing
  ADMIN_USER_IDS: Joi.string().optional(),
  ADMIN_API_KEY: Joi.string().optional(),
  STRIPE_WEBHOOK_SECRET: Joi.string().optional(),
  SUBSCRIPTION_CHECKOUT_BASE_URL: Joi.string().optional(),

  // Rate Limiting
  RATE_LIMIT_TTL: Joi.number().default(60),
  RATE_LIMIT_MAX: Joi.number().default(100),

  // Upload
  MAX_AVATAR_FILE_SIZE: Joi.number().default(52428800),
  MAX_MESSAGE_FILE_SIZE: Joi.number().default(10485760),
  ALLOWED_IMAGE_TYPES: Joi.string().default('image/jpeg,image/png,image/webp'),
  ALLOWED_MODEL_TYPES: Joi.string().default('model/gltf-binary'),

  // CORS
  CORS_ORIGINS: Joi.string().default('*'),

  // Logging
  LOG_LEVEL: Joi.string().valid('error', 'warn', 'info', 'debug', 'verbose').default('info'),
});
