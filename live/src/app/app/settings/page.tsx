'use client';

import { useEffect, useState } from 'react';
import {
  LogOut,
  Shield,
  Bell,
  Smartphone,
  Radio,
  CheckCircle2,
  XCircle,
  Loader2,
  Trash2,
  Activity,
} from 'lucide-react';
import { useRouter } from 'next/navigation';
import { apiClient, tokens } from '@/lib/client';
import { useApp } from '@/components/AppShell';
import { Toggle } from '@/components/ui';

export default function SettingsPage() {
  const router = useRouter();
  const { me, reload, notice } = useApp();
  const [health, setHealth] = useState<Record<string, unknown> | null>(null);
  const [showOnline, setShowOnline] = useState(Boolean(me?.privacySettings?.showOnline ?? true));
  const [readReceipts, setReadReceipts] = useState(Boolean(me?.privacySettings?.readReceipts ?? true));
  const [deviceConsent, setDeviceConsent] = useState(false);
  const [saving, setSaving] = useState(false);

  useEffect(() => {
    setShowOnline(Boolean(me?.privacySettings?.showOnline ?? true));
    setReadReceipts(Boolean(me?.privacySettings?.readReceipts ?? true));
  }, [me]);

  useEffect(() => {
    apiClient
      .health()
      .then(setHealth)
      .catch(() => setHealth({ status: 'degraded' }));
  }, []);

  const persist = async (patch: Record<string, unknown>) => {
    setSaving(true);
    try {
      await apiClient.updateMe({ privacySettings: patch });
      await reload();
    } catch (e) {
      notice.error((e as Error).message);
    } finally {
      setSaving(false);
    }
  };

  const logout = () => {
    tokens.clear();
    router.replace('/');
  };

  const dbOk = health?.database === 'connected';
  const aiOk = health?.ai === 'configured';

  return (
    <div className="mx-auto max-w-[900px] space-y-3">
      <header>
        <p className="text-[10px] font-bold uppercase tracking-[.16em] text-violet-400">التحكم</p>
        <h1 className="font-display text-[24px] font-bold">الإعدادات</h1>
      </header>

      <section className="card p-4">
        <h2 className="mb-2.5 flex items-center gap-1.5 text-[13px] font-bold">
          <Shield size={14} className="text-violet-400" /> الخصوصية
        </h2>
        <div className="grid gap-2">
          <Toggle
            checked={showOnline}
            onChange={(v) => {
              setShowOnline(v);
              persist({ showOnline: v });
            }}
            label="إظهار حالة الاتصال"
            hint="عند الإيقاف لا يظهر للآخرين أنك متصل الآن."
          />
          <Toggle
            checked={readReceipts}
            onChange={(v) => {
              setReadReceipts(v);
              persist({ readReceipts: v });
            }}
            label="إشعارات القراءة"
            hint="علامتا ✓✓ تعنيان أن الطرف الآخر قرأ رسالتك."
          />
        </div>
        {saving && <p className="mt-2 flex items-center gap-1 text-[10px] text-dim-500"><Loader2 size={10} className="animate-spin" /> جارٍ الحفظ…</p>}
      </section>

      <section className="card p-4">
        <h2 className="mb-2.5 flex items-center gap-1.5 text-[13px] font-bold">
          <Smartphone size={14} className="text-ice-400" /> الجهاز في المكالمة
        </h2>
        <Toggle
          checked={deviceConsent}
          onChange={(v) => {
            setDeviceConsent(v);
            apiClient
              .shareDevice({
                consent: v,
                manufacturer: navigator.userAgent.includes('Android') ? 'Android' : navigator.userAgent.includes('iPhone') ? 'Apple' : 'Web',
                model: navigator.platform || 'Browser',
                network: (navigator as unknown as { connection?: { effectiveType?: string } }).connection?.effectiveType,
                battery: undefined,
              })
              .then(() => notice.success(v ? 'سيُشارك طراز جهازك في مكالماتك فقط' : 'أوقفنا مشاركة معلومات الجهاز'))
              .catch(() => undefined);
          }}
          label="مشاركة معلومات جهازي"
          hint="الطراز وشبكة الاتصال فقط، وفي المكالمة وحدها — بدون بيانات شخصية."
        />
      </section>

      <section className="card p-4">
        <h2 className="mb-2.5 flex items-center gap-1.5 text-[13px] font-bold">
          <Activity size={14} className="text-mint-400" /> حالة النظام (حقيقية)
        </h2>
        <div className="grid gap-1.5 text-[11.5px]">
          {[
            { label: 'قاعدة البيانات (PostgreSQL)', ok: dbOk, detail: String(health?.database ?? '…') },
            { label: 'الذكاء الاصطناعي (Gemini)', ok: aiOk, detail: String(health?.ai ?? '…') },
            { label: 'مفتاح الجلسات (JWT)', ok: health?.jwt === 'configured', detail: String(health?.jwt ?? '…') },
            { label: 'خادم الإشارات (WebSocket)', ok: true, detail: 'مدمج في هذا الخادم' },
          ].map((row) => (
            <div key={row.label} className="flex items-center justify-between rounded-lg bg-ink-850 px-3 py-2">
              <span className="flex items-center gap-1.5">
                {row.ok ? <CheckCircle2 size={13} className="text-mint-400" /> : <XCircle size={13} className="text-amber-400" />}
                {row.label}
              </span>
              <span className={`text-[10px] ${row.ok ? 'text-mint-400' : 'text-amber-300'}`}>{row.detail}</span>
            </div>
          ))}
        </div>
        <p className="mt-2 text-[9.5px] text-dim-600">
          الذكاء الاصطناعي بدون مفتاح يعمل بالوضع المحلي — والرفاق يوضّحون ذلك في كل رد.
        </p>
      </section>

      <section className="card p-4">
        <h2 className="mb-2 flex items-center gap-1.5 text-[13px] font-bold">
          <LogOut size={14} className="text-rose-400" /> الجلسة
        </h2>
        <p className="mb-2.5 text-[11px] text-dim-500">
          تسجيل الدخول من متصفح آخر يعمل في الوقت نفسه — الجلسات مستقلة.
        </p>
        <div className="flex flex-wrap gap-2">
          <button onClick={logout} className="btn btn-danger text-[12px]">
            <LogOut size={14} /> تسجيل الخروج
          </button>
          <button
            onClick={() => {
              apiClient.heartbeat().then(() => notice.success('نبضة حضور أُرسلت')).catch(() => undefined);
            }}
            className="btn btn-ghost text-[12px]"
          >
            <Radio size={14} /> اختبار الحضور
          </button>
          <button
            onClick={() => {
              if (!confirm('حذف الحساب نهائيًا؟ لا يمكن التراجع.')) return;
              fetch('/api/me', { method: 'DELETE', headers: { authorization: `Bearer ${tokens.access}` } })
                .then(() => {
                  tokens.clear();
                  router.replace('/');
                })
                .catch(() => notice.error('تعذّر حذف الحساب'));
            }}
            className="btn btn-ghost text-[12px] text-rose-300"
          >
            <Trash2 size={14} /> حذف الحساب
          </button>
        </div>
      </section>

      <p className="pb-4 text-center text-[10px] text-dim-600">
        HOLOCALL Live v2.0 — يشارك قاعدة البيانات والهوية مع تطبيق Android الأصلي.
      </p>
    </div>
  );
}
