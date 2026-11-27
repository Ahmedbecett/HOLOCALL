import { AccountStatus } from '@prisma/client';

export interface UserPayload {
  id: string;
  email: string;
  username: string;
  accountStatus: AccountStatus;
}

export interface AuthTokens {
  accessToken: string;
  refreshToken: string;
  expiresIn: string;
}
