'use client';

import { useEffect, useState } from 'react';
import { Save, Loader2, Camera, ShieldCheck, Sparkles, Clock, MessageSquare, Users } from 'lucide-react';
import { apiClient, tokens, type Me } from '@/lib/client';
import { useApp } from '@/components/AppShell';
import { Avatar } from '@/components/ui';
import HolographicPresence from '@/components/Presence';

export default function ProfilePage() {
  const { me, counts, reload, notice } = useApp();
  const [displayName, setDisplayName] = useState(me?.display_name || '');
  const [bio, setBio] = useState(me?.bio || '');
  const [saving, setSaving] = useState(false);
  const [meData, setMeData] = useState<Me | null>(null);

  useEffect(() => {
    setDisplayName(me?.display_name || '');
    setBio(me?.bio || '');
  }, [me]);

  useEffect(() => {
    apiClient
      .me()
      .then(setMeData)
      .catch(() => undefined);
  }, []);

  const save = async () => {
    setSaving(true);
    try {
      await apiClient.updateMe({ displayName, bio });
      await reload();
      notice.success('حُفظ ملفك');
    } catch (e) {
      notice.error((e as Error).message);
    } finally {
      setSaving(false);
    }
  };

  return (
    <div className="mx-auto max-w-[980px] space-y-3">
      <header>
        <p className="text-[10px] font-bold uppercase tracking-[.16em] text-violet-400">هويتك</p>
        <h1 className="font-display text-[24px] font-bold">ملفي وحضوري</h1>
      </header>

      <div className="grid gap-3 lg:grid-cols-[320px_1fr]">
        <section className="card p-4">
          <div className="flex flex-col items-center gap-2 text-center">
            <div className="relative">
              <Avatar name={me?.displayName || 'me'} size={84} online ring />
              <span className="absolute -bottom-1 -left-1 grid h-7 w-7 place-items-center rounded-full border border-line bg-ink-800 text-dim-400">
                <Camera size={13} />
              </span>
            </div>
            <p className="mt-1 font-display text-[17px] font-bold">{me?.displayName}</p>
            <p className="text-[11px] text-dim-500">@{me?.username}</p>
            <span className="chip chip-violet">
              <Sparkles size={10} /> {me?.avatarStatus === 'COMPLETED' ? 'مجسم جاهز' : 'مجسم أساسي'}
            </span>
          </div>

          <div className="mt-4 grid grid-cols-3 gap-2 border-t border-line-soft pt-3 text-center">
            {[
              { icon: <Users size={12} />, label: 'أصدقاء', value: counts.friends },
              { icon: <MessageSquare size={12} />, label: 'غير مقروء', value: counts.unread },
              { icon: <Clock size={12} />, label: 'فائتة', value: counts.missed },
            ].map((s) => (
              <div key={s.label}>
                <p className="flex items-center justify-center gap-1 text-[9.5px] text-dim-500">{s.icon}{s.label}</p>
                <p className="font-display text-[16px] font-bold">{s.value}</p>
              </div>
            ))}
          </div>

          <div className="mt-4 rounded-xl border border-mint-400/15 bg-mint-400/[.05] p-3">
            <p className="flex items-center gap-1.5 text-[11px] font-bold text-mint-400">
              <ShieldCheck size={12} /> حدود الخصوصية
            </p>
            <ul className="mt-1.5 space-y-1 text-[10px] leading-4 text-dim-500">
              <li>• لا يُنشأ مجسم لأي شخص دون موافقته.</li>
              <li>• كلمة المرور مشفّرة بـ Argon2id.</li>
              <li>• لا يمكن الاتصال بك إلا من أصدقائك.</li>
            </ul>
          </div>
        </section>

        <div className="space-y-3">
          <section className="card overflow-hidden">
            <div className="border-b border-line-soft px-4 py-3">
              <p className="text-[10px] font-bold uppercase tracking-[.14em] text-violet-400">معاينة</p>
              <h2 className="font-display text-[15px] font-bold">حضورك كما يراه الآخرون</h2>
            </div>
            <HolographicPresence
              className="h-[250px] w-full"
              level={0.18}
              color="#8f76ff"
              color2="#4fd2ea"
              seed={me?.id || 'me'}
              label={me?.displayName}
              sublabel="معاينة حية — هذا ما يظهر في المكالمة الثلاثية"
            />
          </section>

          <section className="card p-4">
            <h2 className="mb-3 text-[13px] font-bold">بياناتك</h2>
            <div className="grid gap-3 sm:grid-cols-2">
              <div>
                <label className="label">الاسم المعروض</label>
                <input value={displayName} onChange={(e) => setDisplayName(e.target.value)} className="field" maxLength={60} />
              </div>
              <div>
                <label className="label">البريد الإلكتروني</label>
                <input value={me?.email || ''} disabled className="field opacity-60" dir="ltr" />
              </div>
              <div className="sm:col-span-2">
                <label className="label">نبذة</label>
                <textarea
                  value={bio}
                  onChange={(e) => setBio(e.target.value)}
                  className="field min-h-[84px] resize-none"
                  maxLength={300}
                  placeholder="اكتب شيئًا قصيرًا عنك…"
                />
              </div>
            </div>
            <div className="mt-3 flex items-center justify-between">
              <p className="text-[10px] text-dim-600">
                عضو منذ {meData ? new Date(meData.user.created_at).toLocaleDateString('ar') : '—'}
              </p>
              <button onClick={save} disabled={saving} className="btn btn-primary text-[12px]">
                {saving ? <Loader2 size={14} className="animate-spin" /> : <Save size={14} />} حفظ
              </button>
            </div>
          </section>
        </div>
      </div>
    </div>
  );
}
