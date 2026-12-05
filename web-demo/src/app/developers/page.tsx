'use client';

import { useMemo, useState } from 'react';
import './developers.css';

type Language = 'en' | 'ar';
type Snippet = 'android' | 'web';

const copy = {
  en: {
    nav: ['Overview', 'Quickstart', 'SDKs & APIs', 'Security', 'Changelog'],
    badge: 'DEVELOPER PREVIEW',
    titleA: 'Make every call', titleB: 'feel closer.',
    intro: 'Add human 3D presence to your product with one integration. Build on HOLOCALL’s real-time calling and avatar technology.',
    primary: 'Explore the SDK', secondary: 'View quickstart',
    metrics: [['01', 'Integration path', 'Native Android SDK'], ['02', 'Transport', 'WebRTC · real-time'], ['03', 'Control', 'Consent-first presence']],
    overview: 'Build with HOLOCALL',
    overviewSub: 'A developer-first presence layer for products that bring people together.',
    cards: [
      ['01', 'Real-time calls', 'Use the WebRTC foundation you already know, with adaptive video and resilient call flows.'],
      ['02', 'Human 3D presence', 'Bring consented avatars into a shared scene with live motion and spatial placement.'],
      ['03', 'Your product, your brand', 'Designed for configurable experiences. White-label controls are on the platform roadmap.'],
    ],
    start: 'Get started in minutes', startSub: 'Explore the integration shape. This sandbox does not create a production credential or connect a live call.',
    project: 'Sandbox project', newProject: 'Create sample project', created: 'Sample project ready', sampleNote: 'Local preview only · no backend project was created',
    codeTitle: 'Add presence to your app', android: 'Android', web: 'Web (coming soon)', copyCode: 'Copy snippet', copied: 'Copied',
    notProduction: 'Illustrative SDK API — not yet a published package',
    steps: [['01', 'Create a project', 'Set your product name and choose the experiences you need.'], ['02', 'Add the SDK', 'Install the package and configure call permissions in your app.'], ['03', 'Ask for consent', 'Let each participant control whether their likeness is shared.']],
    securityTitle: 'Privacy is part of the integration', securityText: 'Presence should be explicit, reversible, and limited to the call. Do not use a person’s likeness without permission.',
    securityItems: ['Participant-controlled consent', 'No face data stored by this preview', 'Revoke presence at any time'],
    ctaTitle: 'Building something that brings people closer?', ctaText: 'Talk with us about integrating human presence into your product.', ctaButton: 'Contact the team', footer: 'HOLOCALL PLATFORM · DEVELOPER SANDBOX', locale: 'العربية',
    notice: 'This is a product preview. Live SDK credentials and calls are not connected yet.',
  },
  ar: {
    nav: ['نظرة عامة', 'البدء السريع', 'الحزم وواجهات API', 'الأمان', 'سجل التحديثات'],
    badge: 'معاينة للمطورين',
    titleA: 'اجعل كل مكالمة', titleB: 'أقرب حضوراً.',
    intro: 'أضف حضوراً بشرياً ثلاثي الأبعاد إلى منتجك عبر تكامل واحد، مستفيداً من تقنيات HOLOCALL للمكالمات الفورية والأفاتار.',
    primary: 'استكشف SDK', secondary: 'البدء السريع',
    metrics: [['01', 'مسار التكامل', 'Android SDK أصلي'], ['02', 'النقل', 'WebRTC · فوري'], ['03', 'التحكم', 'الموافقة أولاً']],
    overview: 'ابنِ باستخدام HOLOCALL',
    overviewSub: 'طبقة حضور للمطورين تساعد المنتجات على تقريب الناس.',
    cards: [
      ['01', 'مكالمات فورية', 'استفد من أساس WebRTC مع فيديو متكيف وتدفقات اتصال مرنة.'],
      ['02', 'حضور بشري ثلاثي الأبعاد', 'اعرض الأفاتار بموافقة صاحبه مع حركة مباشرة وموقع مكاني.'],
      ['03', 'منتجك بهويتك', 'مصمم لتجارب قابلة للتخصيص. أدوات العلامة البيضاء ضمن خارطة الطريق.'],
    ],
    start: 'ابدأ خلال دقائق', startSub: 'استكشف شكل التكامل. هذه بيئة تجريبية ولا تنشئ بيانات اعتماد حقيقية أو مكالمة مباشرة.',
    project: 'مشروع تجريبي', newProject: 'إنشاء مشروع تجريبي', created: 'المشروع التجريبي جاهز', sampleNote: 'معاينة محلية فقط · لم يتم إنشاء مشروع على الخادم',
    codeTitle: 'أضف الحضور إلى تطبيقك', android: 'Android', web: 'الويب (قريباً)', copyCode: 'نسخ المثال', copied: 'تم النسخ',
    notProduction: 'واجهة SDK توضيحية — الحزمة لم تُنشر بعد',
    steps: [['01', 'أنشئ مشروعاً', 'أدخل اسم منتجك واختر التجارب التي تحتاجها.'], ['02', 'أضف SDK', 'ثبّت الحزمة واضبط أذونات المكالمات في تطبيقك.'], ['03', 'اطلب الموافقة', 'اترك لكل مشارك قرار مشاركة صورته وحضوره.']],
    securityTitle: 'الخصوصية جزء من التكامل', securityText: 'يجب أن يكون الحضور واضحاً وقابلاً للإيقاف ومحدوداً بالمكالمة. لا تستخدم صورة أي شخص دون إذنه.',
    securityItems: ['الموافقة بيد المشارك', 'المعاينة لا تحفظ بيانات الوجه', 'إيقاف المشاركة في أي وقت'],
    ctaTitle: 'هل تبني منتجاً يقرّب الناس؟', ctaText: 'تواصل معنا لبحث دمج الحضور البشري في منتجك.', ctaButton: 'تواصل مع الفريق', footer: 'منصة HOLOCALL · بيئة المطورين', locale: 'English',
    notice: 'هذه معاينة للمنتج. مفاتيح SDK والمكالمات الحية غير متصلة بعد.',
  },
} as const;

const androidSnippet = `// Illustrative API — package is not yet published
val call = HoloCall.createCall(
    projectKey = BuildConfig.HOLOCALL_PROJECT_KEY,
    participant = currentUser,
    presenceMode = PresenceMode.OPT_IN,
)

call.onConsentRequired { participant ->
    showPresenceConsent(participant)
}

call.join(roomId = "demo-room")`;

const webSnippet = `// Web SDK is on the roadmap
import { HoloCall } from '@holocall/web';

const call = await HoloCall.create({
  projectKey: process.env.HOLOCALL_PROJECT_KEY,
  presence: 'opt-in',
});

await call.join('demo-room');`;

export default function DevelopersPage() {
  const [language, setLanguage] = useState<Language>('en');
  const [snippet, setSnippet] = useState<Snippet>('android');
  const [projectCreated, setProjectCreated] = useState(false);
  const [copied, setCopied] = useState(false);
  const [notice, setNotice] = useState(false);
  const t = copy[language];
  const rtl = language === 'ar';
  const code = useMemo(() => snippet === 'android' ? androidSnippet : webSnippet, [snippet]);

  async function copySnippet() {
    try {
      await navigator.clipboard.writeText(code);
      setCopied(true);
      window.setTimeout(() => setCopied(false), 1800);
    } catch {
      setNotice(true);
      window.setTimeout(() => setNotice(false), 3500);
    }
  }

  function scrollTo(id: string) {
    document.getElementById(id)?.scrollIntoView({ behavior: 'smooth', block: 'start' });
  }

  return (
    <main className={`dev-shell ${rtl ? 'is-rtl' : ''}`} dir={rtl ? 'rtl' : 'ltr'} lang={language}>
      <header className="dev-header">
        <a className="dev-brand" href="/" aria-label="HOLOCALL home"><span className="brand-mark">H<span>·</span></span><span>HOLO<span className="brand-light">CALL</span><small>DEVELOPER PLATFORM</small></span></a>
        <nav className="dev-nav" aria-label="Developer navigation">
          <button onClick={() => scrollTo('overview')}>{t.nav[0]}</button>
          <button onClick={() => scrollTo('quickstart')}>{t.nav[1]}</button>
          <button onClick={() => scrollTo('sdks')}>{t.nav[2]}</button>
          <button onClick={() => scrollTo('security')}>{t.nav[3]}</button>
        </nav>
        <div className="header-actions"><span className="preview-pill"><i/> {t.badge}</span><button className="locale-button" onClick={() => setLanguage(rtl ? 'en' : 'ar')}>{t.locale}</button><a className="header-cta" href="mailto:partners@holocall.app?subject=HOLOCALL%20Platform">{t.ctaButton}</a></div>
      </header>

      <section className="dev-hero">
        <div className="hero-copy">
          <div className="hero-kicker"><span className="kicker-line"/> {t.badge}</div>
          <h1>{t.titleA}<br/><span>{t.titleB}</span></h1>
          <p>{t.intro}</p>
          <div className="hero-buttons"><button className="button-primary" onClick={() => scrollTo('sdks')}>{t.primary}<span>↗</span></button><button className="button-quiet" onClick={() => scrollTo('quickstart')}>{t.secondary}<span>↓</span></button></div>
          <div className="hero-proof"><span className="proof-lock">◇</span><span>{rtl ? 'موافقة واضحة · بنية Android أولاً · مبني على WebRTC' : 'Consent-first · Android-first · Built on WebRTC'}</span></div>
        </div>
        <div className="hero-visual" aria-label="Abstract holographic call visualization">
          <div className="visual-orbit orbit-one"/><div className="visual-orbit orbit-two"/><div className="visual-orbit orbit-three"/>
          <div className="visual-center"><div className="center-core"><span>H</span></div><div className="core-ring ring-a"/><div className="core-ring ring-b"/></div>
          <div className="visual-node node-a"><span className="node-icon">◉</span><span><b>REAL-TIME</b><small>WebRTC session</small></span><i className="node-live"/></div>
          <div className="visual-node node-b"><span className="node-icon cyan">◇</span><span><b>3D PRESENCE</b><small>Consent protected</small></span><i className="node-live"/></div>
          <div className="visual-node node-c"><span className="node-icon green">⌘</span><span><b>YOUR PRODUCT</b><small>Integration layer</small></span><i className="node-live"/></div>
          <div className="visual-caption"><span className="caption-dot"/> PRESENCE ENGINE <span className="caption-divider"/> SANDBOX</div>
        </div>
      </section>

      <section className="proof-strip" aria-label="Platform foundations">
        {t.metrics.map((item) => <div className="proof-metric" key={item[0]}><span>{item[0]}</span><div><small>{item[1]}</small><b>{item[2]}</b></div></div>)}
        <div className="strip-status"><i/> {rtl ? 'منصة تجريبية قيد التطوير' : 'Platform preview · in development'}</div>
      </section>

      <section className="dev-section overview-section" id="overview">
        <div className="section-heading-dev"><div><span className="section-label">01 / PLATFORM</span><h2>{t.overview}</h2><p>{t.overviewSub}</p></div><span className="heading-aside">HOLOCALL<br/>CONNECT</span></div>
        <div className="capability-grid">{t.cards.map((card, i) => <article className="capability-card" key={card[0]}><span className={`cap-icon icon-${i}`}>{['◉', '◇', '⌘'][i]}</span><span className="cap-number">{card[0]}</span><h3>{card[1]}</h3><p>{card[2]}</p><span className="cap-arrow">↗</span></article>)}</div>
      </section>

      <section className="dev-section quickstart-section" id="quickstart">
        <div className="section-heading-dev"><div><span className="section-label">02 / QUICKSTART</span><h2>{t.start}</h2><p>{t.startSub}</p></div></div>
        <div className="quickstart-grid">
          <div className="project-panel">
            <div className="panel-overline"><span className="panel-dot"/> {t.project}</div>
            {!projectCreated ? <><div className="project-placeholder"><div className="project-plus">＋</div><b>{rtl ? 'ابدأ مساحة الاختبار' : 'Start a test workspace'}</b><p>{rtl ? 'أنشئ إعداداً محلياً لاستكشاف تدفق التكامل.' : 'Create a local sample to explore the integration flow.'}</p></div><button className="button-primary project-create" onClick={() => { setProjectCreated(true); setNotice(true); window.setTimeout(() => setNotice(false), 3500); }}>{t.newProject}<span>＋</span></button></> : <><div className="project-ready"><span className="ready-check">✓</span><div><b>{t.created}</b><small>demo-project · {rtl ? 'محلي' : 'local sandbox'}</small></div></div><div className="sample-disclaimer">ⓘ {t.sampleNote}</div><button className="reset-project" onClick={() => setProjectCreated(false)}>{rtl ? 'إعادة تعيين' : 'Reset sample'}</button></>}
            <div className="panel-foot"><span>ENVIRONMENT</span><b><i/> SANDBOX</b></div>
          </div>
          <div className="code-panel" id="sdks">
            <div className="code-head"><div><span className="section-label">SDK EXPLORER</span><h3>{t.codeTitle}</h3></div><button className="copy-button" onClick={copySnippet}>{copied ? `✓ ${t.copied}` : `▣ ${t.copyCode}`}</button></div>
            <div className="code-tabs"><button className={snippet === 'android' ? 'active' : ''} onClick={() => setSnippet('android')}>{t.android}</button><button className={snippet === 'web' ? 'active' : ''} onClick={() => setSnippet('web')}>{t.web}</button><span>PREVIEW</span></div>
            <pre className="code-block"><code>{code}</code></pre>
            <div className="code-foot"><span className="code-warning">ⓘ {t.notProduction}</span><span>UTF-8 · {snippet === 'android' ? 'Kotlin' : 'TypeScript'}</span></div>
          </div>
        </div>
        <div className="steps-grid">{t.steps.map((step) => <article className="step-card" key={step[0]}><span>{step[0]}</span><div><h3>{step[1]}</h3><p>{step[2]}</p></div><b>↗</b></article>)}</div>
      </section>

      <section className="security-band" id="security"><div className="security-symbol">◇</div><div className="security-copy"><span className="section-label">03 / TRUST BY DESIGN</span><h2>{t.securityTitle}</h2><p>{t.securityText}</p></div><div className="security-list">{t.securityItems.map((item) => <div key={item}><span>✓</span>{item}</div>)}</div></section>

      <section className="dev-cta"><div><span className="section-label">LET’S BUILD THE NEXT INTERFACE</span><h2>{t.ctaTitle}</h2><p>{t.ctaText}</p></div><a className="button-primary" href="mailto:partners@holocall.app?subject=HOLOCALL%20Platform">{t.ctaButton}<span>↗</span></a><div className="cta-glow"/></section>
      <footer className="dev-footer"><a className="dev-brand" href="/"><span className="brand-mark">H<span>·</span></span><span>HOLO<span className="brand-light">CALL</span><small>{t.footer}</small></span></a><span>{rtl ? 'واجهة توضيحية وليست تكاملاً إنتاجياً' : 'Illustrative interface · not a production integration'}</span><a href="/">{rtl ? 'العودة إلى التطبيق' : 'Back to the app'} ↑</a></footer>
      {notice && <div className="dev-toast" role="status">{projectCreated ? t.sampleNote : t.notice}<button onClick={() => setNotice(false)}>×</button></div>}
    </main>
  );
}
