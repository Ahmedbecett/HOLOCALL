'use client';
import React, { useEffect, useState } from 'react';

type Screen = 'home' | 'contacts' | 'history' | 'avatar' | 'settings';
type Person = { name: string; handle: string; color: string; online: boolean; consent: boolean };
const people: Person[] = [
  { name: 'Ahmed', handle: '@ahmed', color: '#9173ff', online: true, consent: true },
  { name: 'Sara', handle: '@sara', color: '#ed7fba', online: true, consent: true },
  { name: 'Omar', handle: '@omar', color: '#49bfd0', online: false, consent: true },
  { name: 'Lana', handle: '@lana', color: '#e9a65e', online: false, consent: false },
];
const screens: { id: Screen; en: string; ar: string; icon: string }[] = [
  { id: 'home', en: 'Home', ar: 'الرئيسية', icon: '⌂' }, { id: 'contacts', en: 'Contacts', ar: 'جهات الاتصال', icon: '♧' },
  { id: 'history', en: 'Call history', ar: 'سجل المكالمات', icon: '◷' }, { id: 'avatar', en: 'My avatar', ar: 'مجسمي', icon: '◇' }, { id: 'settings', en: 'Settings', ar: 'الإعدادات', icon: '⚙' },
];

export default function Home() {
  const [lang, setLang] = useState<'ar' | 'en'>('ar');
  const [screen, setScreen] = useState<Screen>('home');
  const [caller, setCaller] = useState<Person | null>(null);
  const [incoming, setIncoming] = useState(false);
  const [active, setActive] = useState(false);
  const [seconds, setSeconds] = useState(0);
  const [notice, setNotice] = useState('');
  const [search, setSearch] = useState('');
  const [name, setName] = useState('مجسمي');
  const [outfit, setOutfit] = useState(0);
  const [pose, setPose] = useState(0);
  const [camera, setCamera] = useState(false);
  const [mic, setMic] = useState(true);
  const [acceptedConsent, setAcceptedConsent] = useState(false);
  const [authMode, setAuthMode] = useState<'login' | 'register'>('login');
  const [showAuth, setShowAuth] = useState(false);
  // الميزات الخمس الجديدة
  const [translateOn, setTranslateOn] = useState(false);
  const [targetLang, setTargetLang] = useState('en');
  const [portal, setPortal] = useState('none');
  const [isRecording, setIsRecording] = useState(false);
  const [groupRoom, setGroupRoom] = useState<string | null>(null);
  const [avatarPhoto, setAvatarPhoto] = useState<string | null>(null);
  const text = (en: string, ar: string) => lang === 'en' ? en : ar;

  useEffect(() => { if (!active) return; const id = window.setInterval(() => setSeconds(n => n + 1), 1000); return () => window.clearInterval(id); }, [active]);
  useEffect(() => { if (!notice) return; const id = window.setTimeout(() => setNotice(''), 3500); return () => window.clearTimeout(id); }, [notice]);

  const call = (person: Person) => { if (!person.consent) { setNotice(text('Call unavailable: this person has not consented.', 'الاتصال غير متاح: لم يوافق هذا الشخص.')); return; } setCaller(person); setIncoming(false); setActive(true); setSeconds(0); };
  const endCall = () => { setActive(false); setIncoming(false); setCamera(false); };
  const Avatar = ({ person }: { person: Person }) => <span className="avatar" style={{ background: `linear-gradient(145deg,${person.color},#1a1e35)` }}>{person.name.slice(0, 1)}</span>;
  const ContactRow = ({ person }: { person: Person }) => <div className="contact-row"><Avatar person={person} /><div className="contact-data"><b>{person.name} <span className={person.online ? 'online-dot' : 'offline-dot'} /></b><small>{person.handle} · {text(person.online ? 'Online now' : 'Offline', person.online ? 'متصل الآن' : 'غير متصل')}</small></div><span className={person.consent ? 'consent-pill' : 'consent-pill no-consent'}>{text(person.consent ? 'Consent verified' : 'Unavailable', person.consent ? 'موافقة موثقة' : 'غير متاح')}</span><button className="call-icon" onClick={() => call(person)}>☎</button><button className="call-icon video-icon" onClick={() => call(person)}>▣</button></div>;
  const PersonModel = ({ small = false }: { small?: boolean }) => <div className={`holo-person outfit-${outfit === 1 ? 'فيروزي' : outfit === 2 ? 'وردي' : 'نيلي'} ${pose ? 'pose-استرخاء' : ''}`} style={small ? { transform: 'scale(.82)' } : undefined}><div className="halo" /><div className="person-head">☺</div><div className="person-body"><i /><i /></div><div className="person-legs"><i /><i /></div></div>;

  const Brand = () => (
    <a className="brand" href="#" onClick={(e) => { e.preventDefault(); setScreen('home'); }}>
      <img src="/icons/holocall-icon.png" alt="HOLOCALL" className="brand-icon-img" />
      <span className="brand-text">HOLO<span>CALL</span><small>{text('Closer presence, anywhere', 'حضور أقرب، أينما كنت')}</small></span>
    </a>
  );

  // AUTH OVERLAY - PREMIUM - uses new icon everywhere
  if (showAuth) {
    return (
      <main dir={lang === 'ar' ? 'rtl' : 'ltr'} lang={lang} className="min-h-screen flex items-center justify-center p-6 relative overflow-hidden" style={{ background: 'radial-gradient(ellipse 800px 600px at 20% 0%,#1a1840 0%,transparent 50%),radial-gradient(ellipse 600px 400px at 90% 30%,#0f2a4a 0%,transparent 40%),#070a12' }}>
        <div className="absolute inset-0 opacity-[0.04]" style={{ backgroundImage: `url(/icons/holocall-icon.png)`, backgroundSize: '400px', backgroundRepeat: 'no-repeat', backgroundPosition: 'center' }} />
        <div className="w-full max-w-[420px] card p-8 relative z-10">
          <div className="text-center mb-7">
            <img src="/icons/holocall-icon.png" alt="HOLOCALL" className="w-[84px] h-[84px] rounded-2xl mx-auto mb-4 object-cover shadow-[0_0_0_1px_rgba(143,118,255,.4),0_8px_28px_rgba(107,93,255,.35)]" />
            <h1 className="text-[22px] font-bold">HOLOCALL</h1>
            <p className="text-[11px] text-[#8e94a8] mt-1">{text('Holographic presence — secure & private', 'حضور هولوغرافي — آمن وخاص')}</p>
          </div>
          <div className="flex gap-2 mb-6 p-1 bg-[#0d1018] rounded-lg border border-[#242a40]">
            <button onClick={() => setAuthMode('login')} className={`flex-1 py-2 rounded-md text-[12px] font-semibold transition ${authMode === 'login' ? 'bg-[#2a2344] text-[#d2c7ff] border border-[#8f76ff]/30' : 'text-[#8e94a8]'}`}>{text('Login', 'تسجيل الدخول')}</button>
            <button onClick={() => setAuthMode('register')} className={`flex-1 py-2 rounded-md text-[12px] font-semibold transition ${authMode === 'register' ? 'bg-[#2a2344] text-[#d2c7ff] border border-[#8f76ff]/30' : 'text-[#8e94a8]'}`}>{text('Create account', 'إنشاء حساب')}</button>
          </div>
          <div className="space-y-3">
            {authMode === 'register' && <input placeholder={text('Full name', 'الاسم الكامل')} className="search" defaultValue="" />}
            <input placeholder={text('Email', 'البريد الإلكتروني')} className="search" type="email" />
            <input placeholder={text('Password', 'كلمة المرور')} className="search" type="password" />
            {authMode === 'register' && <label className="flex gap-2 text-[10px] text-[#a4a8b7] leading-6"><input type="checkbox" className="mt-1 accent-[#8f76ff]" />{text('I agree to use my likeness only with consent', 'أوافق على استخدام صورتي فقط بموافقة')}</label>}
          </div>
          <button onClick={() => { setShowAuth(false); setNotice(text('Welcome to HOLOCALL!', 'أهلاً بك في HOLOCALL!')); }} className="primary-button w-full mt-5 justify-center">{authMode === 'login' ? text('Sign in', 'دخول') : text('Create account', 'إنشاء الحساب')} — HOLOCALL</button>
          <p className="text-center text-[10px] text-[#6f7590] mt-4">{text('By continuing you accept our Privacy & Consent policy', 'بالمتابعة توافق على سياسة الخصوصية والموافقة')}</p>
          <button onClick={() => setShowAuth(false)} className="w-full mt-3 text-[11px] text-[#8e94a8] hover:text-[#c9bbff]">{text('← Back to demo', '→ العودة للتجربة')}</button>
        </div>
        <img src="/hero-hologram.jpg" alt="" className="absolute -bottom-10 -left-10 w-[360px] opacity-[0.06] rounded-2xl hidden lg:block" />
      </main>
    );
  }

  return (
    <main dir={lang === 'ar' ? 'rtl' : 'ltr'} lang={lang} className="app-shell">
      <aside className="sidebar">
        <Brand />
        <div className="workspace-label">{text('WORKSPACE', 'مساحة العمل')} <span>● {text('Online', 'متصل')}</span></div>
        <nav>{screens.map(s => <button key={s.id} onClick={() => setScreen(s.id)} className={`nav-item ${screen === s.id ? 'selected' : ''}`}><i>{s.icon}</i>{text(s.en, s.ar)}</button>)}</nav>
        <div className="side-bottom">
          <div className="privacy-mini"><span>✳</span><div><strong>{text('Privacy first', 'الخصوصية أولاً')}</strong><small>{text('Your avatar, your choice', 'مجسمك ملكك وبموافقتك')}</small></div></div>
          <div className="user-mini"><Avatar person={{ name, color: '#8571ff', handle: '', online: true, consent: true }} /><div><b>{name}</b><small>{text('Local demo account', 'حساب تجريبي محلي')}</small></div><button onClick={() => setShowAuth(true)} className="text-[10px] text-[#8e94a8] border border-[#242a40] rounded-md px-2 py-1 hover:text-[#c9bbff]">{text('Sign in', 'دخول')}</button></div>
        </div>
      </aside>

      <section className="main-area">
        <header className="topbar">
          <div className="breadcrumbs"><img src="/icons/holocall-icon.png" alt="" className="w-5 h-5 rounded-md object-cover inline-block" /> HOLOCALL <span>/</span> <b>{text(screens.find(x => x.id === screen)!.en, screens.find(x => x.id === screen)!.ar)}</b></div>
          <div className="top-actions">
            <button className="language-toggle" onClick={() => setLang(lang === 'en' ? 'ar' : 'en')}>{lang === 'en' ? 'العربية' : 'English'}</button>
            <span className="secure"><i /> {text('Secure session', 'جلسة آمنة')}</span>
            <img src="/icons/holocall-icon.png" alt="user" className="w-8 h-8 rounded-full object-cover border border-white/10" />
          </div>
        </header>

        <div className="content">
          {screen === 'home' && <>
            <div className="welcome">
              <div>
                <p className="eyebrow">{text('YOUR HOLOCALL SPACE', 'مساحتك على HOLOCALL')}</p>
                <h1>{text('Welcome back', 'أهلاً بعودتك')} <span>✦</span></h1>
                <p className="muted">{text('Bring people closer with immersive 3D presence.', 'اجعل المسافة أقصر مع حضور ثلاثي الأبعاد.')}</p>
                <div className="flex gap-2 mt-3">
                  <button className="primary-button" onClick={() => setScreen('contacts')}>＋ {text('Start a call', 'ابدأ مكالمة')}</button>
                  <button className="text-[11px] px-3 py-2 rounded-lg border border-[#2a2f47] text-[#a99aff] hover:bg-[#1a1f36]" onClick={() => setShowAuth(true)}>{text('Create account', 'إنشاء حساب')}</button>
                </div>
              </div>
              <img src="/icons/holocall-icon.png" alt="HOLOCALL" className="w-[88px] h-[88px] rounded-2xl object-cover hidden sm:block shadow-[0_8px_28px_rgba(107,93,255,.35)] border border-white/10" />
            </div>

            <div className="metric-row">
              <div className="metric card"><span className="metric-icon">♧</span><div><small>{text('Contacts', 'جهات الاتصال')}</small><b>4</b><span>{text('2 online now', '٢ متصلان الآن')}</span></div></div>
              <div className="metric card"><span className="metric-icon">◷</span><div><small>{text('Time connected', 'وقت التواصل')}</small><b>2.4 h</b><span>{text('This week', 'هذا الأسبوع')}</span></div></div>
              <div className="metric card"><span className="metric-icon"><img src="/icons/holocall-icon.png" alt="" className="w-6 h-6 rounded-md object-cover" /></span><div><small>{text('Avatar status', 'حالة المجسم')}</small><b className="green">{text('Ready', 'جاهز')}</b><span>{text('Customize your look', 'خصّص مظهرك')}</span></div></div>
            </div>

            <div className="feature-grid">
              <section className="card stage-card">
                <div className="section-heading"><div><span className="eyebrow">{text('LIVE PREVIEW', 'معاينة')}</span><h2>{text('Hologram stage', 'مساحة الهولوغرام')}</h2></div><button className="soft-button" onClick={() => setScreen('avatar')}>{text('Customize avatar ↗', 'تخصيص المجسم ↗')}</button></div>
                <div className="holo-stage">
                  <img src="/hero-hologram.webp" alt="" className="hero-img" onError={(e) => (e.currentTarget.style.display = 'none')} />
                  <div className="stage-tag"><span className="live-dot" /> {text('Local preview · Not live', 'معاينة محلية · ليست بثاً مباشراً')}</div>
                  <PersonModel />
                  <div className="platform"><span /></div>
                  <div className="stage-caption"><b>{name} · {text('Demo avatar', 'مجسم تجريبي')}</b><small>{text('Visible on this device only', 'يظهر على هذا الجهاز فقط')}</small></div>
                  <div className="stage-controls"><button onClick={() => setOutfit((outfit + 1) % 3)}>◐</button><button onClick={() => setScreen('avatar')}>✧</button><button onClick={() => { setCaller(people[0]); setIncoming(true) }}>♩</button></div>
                </div>
                <div className="stage-foot"><span>✦ {text('Custom look · standing pose', 'مظهر مخصص · وضعية وقوف')}</span><span className="consent-label">✓ {text('Consent required', 'الموافقة مطلوبة')}</span></div>
              </section>
              <section className="card contacts-card">
                <div className="section-heading"><div><span className="eyebrow">{text('ON HOLOCALL', 'على HOLOCALL')}</span><h2>{text('Your contacts', 'جهات اتصالك')}</h2></div><button className="text-link" onClick={() => setScreen('contacts')}>{text('View all ←', 'عرض الكل ←')}</button></div>
                {people.map(p => <ContactRow key={p.handle} person={p} />)}
                <button className="invite-button" onClick={() => setNotice(text('Invitations require account services.', 'الدعوات تتطلب إعداد الخدمات.'))}>＋ {text('Invite someone', 'دعوة شخص')}</button>
              </section>
            </div>
          </>}

          {screen === 'contacts' && <><div className="page-title"><p className="eyebrow">{text('YOUR CIRCLE', 'دائرتك')}</p><h1>{text('Contacts & Rooms', 'جهات الاتصال والغرف')}</h1><p className="muted">{text('Group holographic rooms for 4 — create and invite.', 'غرف هولوغرافية جماعية لـ 4 — أنشئ وادعُ.')}</p></div>
            <div className="card p-4 mb-4">
              <div className="flex justify-between items-center mb-3"><b className="text-[12px]">{text('Holographic Rooms (up to 4)', 'الغرف الهولوغرافية (حتى 4)')}</b><button onClick={() => { const n = `غرفة ${Date.now().toString().slice(-4)}`; setGroupRoom(n); setNotice(text('Room created!','تم إنشاء الغرفة!')); }} className="primary-button text-[10px] py-1 px-3">＋ {text('Create room','إنشاء غرفة')}</button></div>
              {groupRoom ? <div className="flex items-center gap-3 p-3 bg-[#0d1018] rounded-lg border border-[#8f76ff]/20"><img src="/icons/holocall-icon.png" alt="" className="w-8 h-8 rounded-md" /><div><b className="text-[11px]">{groupRoom}</b><small className="text-[9px] text-[#8e94a8]">2/4 {text('live','مباشر')}</small></div><span className="mr-auto text-[10px] bg-[#5adfb5]/15 text-[#5adfb5] px-2 py-1 rounded-full">● {text('Live','مباشر')}</span><button onClick={()=> setGroupRoom(null)} className="text-[10px] text-[#8e94a8]">{text('Leave','مغادرة')}</button></div> : <p className="text-[10px] text-[#8e94a8]">{text('No active room — create one','لا غرفة نشطة — أنشئ واحدة')}</p>}
            </div>
            <div className="card directory"><input className="search" placeholder={text('Search…', 'ابحث…')} value={search} onChange={e => setSearch(e.target.value)} />{people.filter(p => p.name.toLowerCase().includes(search.toLowerCase()) || p.handle.includes(search)).map(p => <ContactRow key={p.handle} person={p} />)}</div></>}

          {screen === 'avatar' && <><div className="page-title"><p className="eyebrow">{text('YOUR DIGITAL IDENTITY', 'هويتك الرقمية')}</p><h1>{text('Create your avatar', 'أنشئ مجسمك')}</h1><p className="muted">{text('Personalize your look — upload 2 selfies to generate your true 3D hologram.', 'خصّص مظهرك — ارفع صورتين لإنشاء مجسمك الهولوغرافي الحقيقي.')}</p></div>
            <div className="card p-4 mb-4 flex gap-4 items-center">
              <img src="/icons/holocall-icon.png" alt="" className="w-14 h-14 rounded-xl object-cover border border-white/10" />
              <div className="flex-1">
                <b className="text-[12px]">{text('Photo → 3D Hologram', 'الصورة → مجسم ثلاثي')}</b>
                <p className="text-[10px] text-[#8e94a8]">{text('Upload front + side selfie — AI builds your hologram in 30s', 'ارفع صورة أمامية وجانبية — الذكاء يبني مجسمك في 30 ثانية')}</p>
              </div>
              <label className="primary-button cursor-pointer text-[11px]">{text('Upload photos', 'رفع الصور')}<input type="file" accept="image/*" className="hidden" onChange={e => { const f = e.target.files?.[0]; if (f) { const u = URL.createObjectURL(f); setAvatarPhoto(u); setNotice(text('Photo received — generating hologram...','تم استلام الصورة — جاري إنشاء الهولوغرام...')); }}} /></label>
              {avatarPhoto && <img src={avatarPhoto} alt="preview" className="w-10 h-10 rounded-full object-cover border border-[#8f76ff]" />}
            </div>
            <div className="avatar-layout"><div className="card avatar-preview"><div className="holo-stage"><img src={avatarPhoto || "/hero-hologram.jpg"} alt="" className="hero-img" style={{ opacity: avatarPhoto ? .32 : .14 }} /><PersonModel /><div className="platform"><span /></div></div></div><div className="card editor"><h3>{text('Appearance', 'المظهر')}</h3><label>{text('Display name', 'الاسم المعروض')}<input value={name} onChange={e => setName(e.target.value.slice(0, 24))} /></label><fieldset><legend>{text('Outfit', 'الملابس')}</legend><div className="choice-row">{['Indigo', 'Teal', 'Rose'].map((v, i) => <button key={v} className={outfit === i ? 'choice active' : 'choice'} onClick={() => setOutfit(i)}>{text(v, ['نيلي', 'فيروزي', 'وردي'][i])}</button>)}</div></fieldset><fieldset><legend>{text('Pose', 'الوضعية')}</legend><div className="choice-row">{['Standing', 'Relaxed'].map((v, i) => <button key={v} className={pose === i ? 'choice active' : 'choice'} onClick={() => setPose(i)}>{text(v, ['وقوف', 'استرخاء'][i])}</button>)}</div></fieldset><label className="consent-check"><input type="checkbox" checked={acceptedConsent} onChange={e => setAcceptedConsent(e.target.checked)} />{text('I have permission to use any images.', 'أؤكد امتلاكي الإذن.')}</label><button className="primary-button full" onClick={() => setNotice(acceptedConsent ? text('Saved! Generating 3D...','تم الحفظ! جاري التوليد...') : text('Confirm consent', 'أكد الموافقة'))}>{text('Save settings', 'حفظ')}</button></div></div></>}

          {screen === 'settings' && <><div className="page-title"><p className="eyebrow">{text('CONTROL & PRIVACY', 'التحكم والخصوصية')}</p><h1>{text('Settings & Portals', 'الإعدادات والبوابات')}</h1></div>
            <div className="card p-4 mb-4">
              <b className="text-[12px]">{text('Portal Backgrounds — البوابة','خلفيات البوابة')}</b>
              <div className="grid grid-cols-4 gap-2 mt-3">
                {[{id:'none',label:text('None','بدون')},{id:'paris-cafe',label:'Paris'},{id:'dubai-night',label:'Dubai'},{id:'tokyo-neon',label:'Tokyo'},{id:'space-station',label:'Space'},{id:'holocall-lab',label:'Lab'}].map(p=> <button key={p.id} onClick={()=>{setPortal(p.id); setNotice(text(`Portal: ${p.label}` ,`بوابة: ${p.label}`))}} className={`p-2 rounded-lg border text-[10px] ${portal===p.id?'bg-[#2a2344] border-[#8f76ff] text-[#d2c7ff]':'bg-[#0d1018] border-[#242a40] text-[#8e94a8]'}`}>{p.label}</button>)}
              </div>
              <div className="mt-3 p-3 rounded-lg border border-[#8f76ff]/20 flex gap-2 items-center" style={{background: portal==='none'?'#0d1018': portal==='paris-cafe'?'linear-gradient(135deg,#2a1a3a,#1a2a4a)': portal==='tokyo-neon'?'linear-gradient(135deg,#ff2e88,#4a1a6b)':'#13182a'}}><img src="/icons/holocall-icon.png" alt="" className="w-8 h-8 rounded-md" /><span className="text-[10px]">{text('Preview with selected portal','معاينة بالبوابة المختارة')}</span></div>
            </div>
            <div className="card settings-list">{[[text('Avatar consent', 'موافقة المجسم'), text('Never create another person\'s avatar without permission.', 'لا تنشئ مجسماً دون إذن.')], [text('Online status', 'حالة الاتصال'), text('Control who can see when you are online.', 'تحكم بمن يرى اتصالك.')], [text('Recording', 'التسجيل'), text('All recordings are stored encrypted — only you can replay.', 'كل التسجيلات مشفرة — أنت فقط تستطيع إعادة العرض.')]].map(([a, b]) => <div key={a} className="setting"><div><b>{a}</b><small>{b}</small></div></div>)}</div></>}
        </div>
      </section>

      <aside className="right-rail">
        <div>
          <div className="rail-label">{text('HOLOCALL SPACE', 'مساحة HOLOCALL')}</div>
          <div className="rail-card">
            <img src="/icons/holocall-icon.png" alt="HOLOCALL" className="rail-card-img" />
            <h3>{text('Presence makes a difference', 'الحضور يصنع الفرق')}</h3>
            <p>{text('Closer moments, with a personal experience that respects your privacy.', 'لحظات أقرب، بتجربة تحترم خصوصيتك.')}</p>
            <button onClick={() => setScreen('avatar')}>{text('Explore your avatar ↗', 'اكتشف مجسمك ↗')}</button>
          </div>
          <div className="rail-label rail-gap">{text('SYSTEM STATUS', 'حالة النظام')}</div>
          {[[text('App interface', 'واجهة التطبيق'), text('Running on this device', 'تعمل على هذا الجهاز'), true], [text('WebRTC', 'اتصال WebRTC'), text('Server setup required', 'بحاجة إعداد'), false]].map(([a, b, ok]) => <div className="system-status" key={a as string}><span className={`status-mark ${ok ? '' : 'muted-mark'}`}>{ok ? '✓' : '—'}</span><div><b>{a}</b><small>{b}</small></div></div>)}
        </div>
        <div className="rail-bottom"><span>HOLOCALL © 2026</span><button>{text('Privacy', 'الخصوصية')}</button></div>
      </aside>

      {notice && <div role="status" className="toast">{notice}<button onClick={() => setNotice('')}>×</button></div>}
      {(active || incoming) && caller && <div className="call-overlay"><div className="call-window" style={{background: portal!=='none' ? (portal==='tokyo-neon'?'radial-gradient(ellipse at 50% 0%,#ff2e88 0%,#1a1830 60%)': portal==='paris-cafe'?'radial-gradient(ellipse at 50% 0%,#2a4a7a 0%,#11131e 60%)':'radial-gradient(ellipse at 50% 0%,#292450 0%,#11131e 60%)') : undefined}}><button className="close-call" onClick={endCall}>×</button>
          <div className="flex justify-center gap-2 mb-3">
            <button onClick={()=> setTranslateOn(!translateOn)} className={`text-[10px] px-2 py-1 rounded-full border ${translateOn?'bg-[#8f76ff] text-white border-[#8f76ff]':'bg-[#1a1f36] border-[#2a2f47] text-[#8e94a8]'}`}>🌐 {text('Translate','ترجمة')} {translateOn?'ON':''}</button>
            {translateOn && <select value={targetLang} onChange={e=>setTargetLang(e.target.value)} className="text-[10px] bg-[#0d1018] border border-[#2a2f47] rounded-full px-2 py-1"><option value="en">EN</option><option value="ar">AR</option><option value="fr">FR</option><option value="es">ES</option></select>}
            <button onClick={()=> {setIsRecording(!isRecording); setNotice(isRecording? text('Recording saved','تم حفظ التسجيل'): text('● Recording...','● جاري التسجيل...'))}} className={`text-[10px] px-2 py-1 rounded-full border ${isRecording?'bg-red-500 text-white animate-pulse':'bg-[#1a1f36] border-[#2a2f47] text-[#8e94a8]'}`}>● {text('REC','تسجيل')}</button>
            <select value={portal} onChange={e=>setPortal(e.target.value)} className="text-[10px] bg-[#0d1018] border border-[#2a2f47] rounded-full px-2"><option value="none">{text('No portal','بدون بوابة')}</option><option value="paris-cafe">Paris</option><option value="tokyo-neon">Tokyo</option><option value="space-station">Space</option></select>
          </div>
          {translateOn && <p className="text-[10px] text-[#5ad8ef] mb-2">🌐 {text(`Translating to ${targetLang.toUpperCase()} — voice lip-sync ON` ,`ترجمة إلى ${targetLang.toUpperCase()} — مزامنة الشفاه مفعلة`)} </p>}
          <div className="call-wave"><Avatar person={caller} /><span /></div><p className="eyebrow">{text(incoming ? 'INCOMING CALL' : 'VIDEO CALL', incoming ? 'مكالمة واردة' : 'مكالمة فيديو')}</p><h2>{caller.name} {translateOn && <span className="text-[10px] text-[#5ad8ef]">🌐 {targetLang}</span>}</h2><div className="call-avatar-scene"><PersonModel small /></div><div className="call-actions">{incoming ? <><button className="decline" onClick={() => setIncoming(false)}>✕<small>{text('Decline', 'رفض')}</small></button><button className="accept" onClick={() => { setIncoming(false); setActive(true) }}>☎<small>{text('Accept', 'قبول')}</small></button></> : <><button onClick={() => setMic(!mic)}>{mic ? '♬' : '×'}<small>{text(mic ? 'Mute' : 'Unmute', mic ? 'كتم' : 'تشغيل')}</small></button><button onClick={()=>{setIsRecording(!isRecording); setNotice(isRecording? text('Saved to recordings','حُفظ في التسجيلات'): text('Recording started','بدأ التسجيل'))}} className={isRecording?'bg-red-600':''}>●<small>{text(isRecording?'Stop rec':'Record', isRecording?'إيقاف':'سجّل')}</small></button><button className="decline" onClick={endCall}>☎<small>{text('End', 'إنهاء')}</small></button></>}</div></div></div>}
    </main>
  );
}
