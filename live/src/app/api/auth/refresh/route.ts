import { NextResponse } from 'next/server';
import { one } from '@/lib/db';
import { fail, signTokens, body, ApiError, verifyRefresh } from '@/lib/api';

export async function POST(req: Request) {
  try {
    const { refreshToken } = await body<{ refreshToken?: string }>(req);
    if (!refreshToken) throw new ApiError(400, 'MISSING_TOKEN', 'رمز التحديث مطلوب');
    const userId = await verifyRefresh(refreshToken);
    if (!userId) throw new ApiError(401, 'BAD_REFRESH', 'انتهت صلاحية الجلسة — سجّل الدخول');
    const user = await one<{ id: string; username: string; display_name: string | null }>(
      `SELECT id, username, display_name FROM users WHERE id = $1 AND account_status = 'ACTIVE'`,
      [userId],
    );
    if (!user) throw new ApiError(401, 'USER_GONE', 'الحساب لم يعد متاحًا');
    const tokens = await signTokens({
      id: user.id,
      username: user.username,
      displayName: user.display_name || user.username,
    });
    return NextResponse.json({
      user: { id: user.id, username: user.username, displayName: user.display_name || user.username },
      ...tokens,
    });
  } catch (e) {
    return fail(e);
  }
}
