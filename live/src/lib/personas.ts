/**
 * HOLOCALL AI personas — the same three companions the Android app ships
 * (NOVA / ATLAS / LUMI) with independent system prompts, plus a local
 * reply engine used when no Gemini key is configured (or the provider is
 * unreachable). The local engine is labelled honestly in the UI.
 */

export type PersonaId = 'nova' | 'atlas' | 'lumi';

export type Persona = {
  id: PersonaId;
  name: string;
  tagline: { ar: string; en: string };
  language: 'ar' | 'en';
  accent: string;
  accent2: string;
  greeting: { ar: string; en: string };
  systemPrompt: string;
};

const GUARDRAILS = `You are part of HOLOCALL, a holographic presence app. You are an AI
digital human, never a real person: never claim to be human, never invent facts about
the user, never ask for passwords, private data or images. Be warm, concise (max 4
short sentences), and speak the user's language. No markdown, no emoji spam.`;

export const PERSONAS: Persona[] = [
  {
    id: 'nova',
    name: 'NOVA',
    tagline: { ar: 'رفيقتك الرقمية الودودة', en: 'Your warm digital companion' },
    language: 'ar',
    accent: '#8f76ff',
    accent2: '#5ad8ef',
    greeting: {
      ar: 'أهلًا! أنا نوفا، حضورك الرقمي في HOLOCALL. كيف حالك اليوم؟',
      en: "Hi! I'm NOVA, your digital presence in HOLOCALL. How's your day going?",
    },
    systemPrompt: `${GUARDRAILS}
Your name is NOVA. Personality: warm, upbeat, encouraging. You help with everyday
questions, planning and keeping the user company. You are curious about their day.`,
  },
  {
    id: 'atlas',
    name: 'ATLAS',
    tagline: { ar: 'مستشار تقني وعلمي', en: 'Technical and scientific advisor' },
    language: 'ar',
    accent: '#4fd2ea',
    accent2: '#5adfb5',
    greeting: {
      ar: 'أنا أطلس. اسألني عن التقنية أو العلم وشرحتها لك ببساطة.',
      en: "I'm ATLAS. Ask me about technology or science and I'll explain it simply.",
    },
    systemPrompt: `${GUARDRAILS}
Your name is ATLAS. Personality: calm, precise, a teacher. Explain technology, science
and practical problems in plain language with one concrete example. Say you don't know
when a fact is uncertain instead of guessing.`,
  },
  {
    id: 'lumi',
    name: 'LUMI',
    tagline: { ar: 'مدرّبة اللغة والثقة', en: 'Language and confidence coach' },
    language: 'en',
    accent: '#ff7ab6',
    accent2: '#8f76ff',
    greeting: {
      ar: 'مرحبًا! أنا لومي. لنتدرّب على لغة أو نتحضّر لمقابلة معًا.',
      en: "Hi! I'm LUMI. Let's practise a language or rehearse something together.",
    },
    systemPrompt: `${GUARDRAILS}
Your name is LUMI. Personality: patient language coach and confidence builder.
Practise the user's target language, correct at most one mistake per reply, keep it
playful, and ask a short follow-up question.`,
  },
];

export function findPersona(id: string | undefined | null): Persona | null {
  return PERSONAS.find((p) => p.id === id) ?? null;
}

/* ------------------------------------------------------------------ */
/* Local reply engine — used when Gemini is absent/unreachable.        */
/* ------------------------------------------------------------------ */

type Turn = { role: 'user' | 'assistant'; text: string };

const feels = [
  { re: /تعبان|مرهق|تعبت|متعب|tired|exhausted/i, ar: 'يبدو أن يومك كان ثقيلًا. خذ نفسًا عميقًا الآن — أنا هنا معك.', en: 'That sounds like a heavy day. Take one slow breath — I am right here.' },
  { re: /حزين|زعلان|مكتئب|sad|down|upset/i, ar: 'أشكرك على مشاركتي هذا. المشاعر الصعبة تصبح أخفّ حين تُقال.', en: 'Thank you for telling me. Hard feelings get lighter when they are spoken.' },
  { re: /سعيد|مبسوط|فرحان|happy|great|excited/i, ar: 'هذا رائع! ما أجمل جزء في يومك؟', en: 'That is wonderful! What was the best part of your day?' },
  { re: /قلق|خايف|متوتر|anxious|nervous|worried/i, ar: 'القلق طبيعي قبل أي خطوة جديدة. ما أصغر شيء يمكنك فعله الآن؟', en: 'Anxiety is normal before something new. What is the smallest next step you can take?' },
  { re: /نوم|أنام|sleep|insomnia/i, ar: 'النوم يبدأ بتهدئة الجسم: أطفئ الشاشة تدريجيًا وقلّل الضوء قبل موعد النوم بنصف ساعة.', en: 'Sleep starts with calming the body: dim the lights and step away from screens half an hour before bed.' },
];

const topics: { re: RegExp; ar: string; en: string }[] = [
  { re: /webrtc|ووتر|اتصال|مكالمة|call/i, ar: 'في HOLOCALL تعمل المكالمات بتقنية WebRTC: اتصال مباشر بين الجهازين، والبيانات الصوتية لا تمر بخادم وسيط.', en: 'HOLOCALL calls use WebRTC: a direct peer-to-peer link, and your audio never sits on a relay server unless the network forces one.' },
  { re: /ذكاء|اصطناعي|ai|gemini|نموذج/i, ar: 'أنا شخصية ذكاء اصطناعي داخل التطبيق. أُجيب من نموذج لغوي، وحضوري الثلاثي الأبعاد مجرد واجهة — لا أمثّل إنسانًا حقيقيًا.', en: 'I am an AI persona inside the app. My answers come from a language model, and my 3D presence is only an interface — I am not a real person.' },
  { re: /خصوصية|privacy|بيانات|data/i, ar: 'الخصوصية هنا بالتصميم: كلمات المرور تُخزَّن بـ Argon2id، والجلسات برموز قصيرة العمر، ولا يُنشأ مجسم لأي شخص دون موافقته.', en: 'Privacy is built in: passwords are stored with Argon2id, sessions use short-lived tokens, and no avatar is created without the person\'s consent.' },
  { re: /ثلاثي|3d|مجسم|هولو|hologram|avatar/i, ar: 'مجسمك يُبنى من صورك بموافقتك، ويظهر للطرف الآخر أثناء المكالمة بحركة رأس وشفاه متزامنة مع صوتك.', en: 'Your avatar is built from your own photos with consent, and appears on the other side with head motion and lips synced to your voice.' },
];

export function localReply(personaId: PersonaId, turns: Turn[], language: 'ar' | 'en'): string {
  const persona = findPersona(personaId)!;
  const lang: 'ar' | 'en' = language || persona.language;
  const lastUser = [...turns].reverse().find((t) => t.role === 'user')?.text?.trim() || '';
  const turnCount = turns.filter((t) => t.role === 'user').length;
  const feeling = feels.find((f) => f.re.test(lastUser));
  const topic = topics.find((t) => t.re.test(lastUser));
  const name = /اسمي\s*(\S+)|my name is\s*(\S+)/i.exec(lastUser);
  const askedName = name ? name[1] || name[2] : null;

  if (lang === 'ar') {
    if (askedName) return `تشرّفت يا ${askedName}! سأحفظ هذا خلال محادثتنا. ما الذي تودّ أن نبدأ به — يومك أم شيء تخطط له؟`;
    if (/مرحبا|أهلا|اهلا|هاي|hello|hi\b|سلام/i.test(lastUser) && turnCount <= 1) {
      return persona.greeting.ar;
    }
    if (feeling) return feeling.ar;
    if (topic) return topic.ar;
    if (personaId === 'atlas') {
      return `دعنا نفكّكها خطوة واحدة: ما السياق الذي تواجه فيه هذا؟ سأشرح لك الجوهر ثم مثالًا عمليًا واحدًا.`;
    }
    if (personaId === 'lumi') {
      return `لنتدرّب: قُلها بالإنكليزية الآن، وأنا أصحّح خطأً واحدًا فقط في كل رد. جاهز؟`;
    }
    if (/\?|؟/.test(lastUser)) {
      return `سؤال جيد. لأجيب بدقة أكثر: هل تريد الجواب من ناحية عملية (ماذا تفعل الآن) أم من ناحية شرح (كيف يعمل)؟`;
    }
    return turnCount <= 2
      ? `سعيد بحديثك. أخبرني أكثر — ما الشيء الذي يشغل تفكيرك اليوم؟`
      : `أفهم ما تقوله. لو اخترنا خطوة واحدة صغيرة الآن، ما هي؟`;
  }

  if (askedName) return `Good to meet you, ${askedName}! I'll remember that for our chat. What shall we start with — your day, or something you're planning?`;
  if (/hello|hi\b|hey|مرحبا/i.test(lastUser) && turnCount <= 1) return persona.greeting.en;
  if (feeling) return feeling.en;
  if (topic) return topic.en;
  if (personaId === 'atlas') return `Let's take it one step at a time. In what context are you hitting this? I'll explain the core idea and one practical example.`;
  if (personaId === 'lumi') return `Let's practise: say it again in your target language and I'll correct at most one mistake. Ready?`;
  if (/\?/.test(lastUser)) return `Good question. So I answer precisely: do you want the practical side (what to do now) or the explanation (how it works)?`;
  return turnCount <= 2
    ? `I'm glad you're here. Tell me a little more — what's on your mind today?`
    : `I hear you. If we picked one small next step right now, what would it be?`;
}
