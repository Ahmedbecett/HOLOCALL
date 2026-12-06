'use client';

import { useEffect, useRef, useState } from 'react';
import { initials, hue } from '@/lib/client';
import { X, Loader2, Check, AlertTriangle } from 'lucide-react';

export function Avatar({
  name,
  size = 40,
  online,
  ring,
}: {
  name: string;
  size?: number;
  online?: boolean;
  ring?: boolean;
}) {
  const h = hue(name);
  return (
    <div className="relative shrink-0" style={{ width: size, height: size }}>
      <div
        className={`flex h-full w-full items-center justify-center rounded-full font-bold text-white/95 ${
          ring ? 'ring-2 ring-violet-500/60' : ''
        }`}
        style={{
          fontSize: size * 0.36,
          background: `linear-gradient(140deg, hsl(${h} 70% 62%), hsl(${(h + 44) % 360} 62% 34%))`,
          boxShadow: 'inset 0 1px 0 rgba(255,255,255,.4), 0 4px 14px rgba(0,0,0,.35)',
        }}
      >
        {initials(name)}
      </div>
      {online !== undefined && (
        <span
          className={`absolute -bottom-0.5 -left-0.5 h-2.5 w-2.5 rounded-full border-2 border-ink-900 ${
            online ? 'bg-mint-400' : 'bg-dim-600'
          }`}
        />
      )}
    </div>
  );
}

export function Toggle({
  checked,
  onChange,
  label,
  hint,
}: {
  checked: boolean;
  onChange: (v: boolean) => void;
  label: string;
  hint?: string;
}) {
  return (
    <button
      type="button"
      onClick={() => onChange(!checked)}
      className="flex w-full items-center justify-between gap-4 rounded-xl border border-line-soft bg-ink-850 px-3.5 py-3 text-right transition hover:border-line"
    >
      <span className="min-w-0">
        <span className="block text-[12.5px] font-semibold">{label}</span>
        {hint && <span className="mt-0.5 block text-[10.5px] leading-4 text-dim-500">{hint}</span>}
      </span>
      <span
        className={`relative h-6 w-11 shrink-0 rounded-full transition ${
          checked ? 'bg-violet-600' : 'bg-ink-700'
        }`}
      >
        <span
          className={`absolute top-0.5 h-5 w-5 rounded-full bg-white shadow transition-all ${
            checked ? 'right-0.5' : 'right-[22px]'
          }`}
        />
      </span>
    </button>
  );
}

export function Toast({
  message,
  tone = 'info',
  onClose,
}: {
  message: string;
  tone?: 'info' | 'error' | 'success';
  onClose: () => void;
}) {
  useEffect(() => {
    const id = setTimeout(onClose, 4200);
    return () => clearTimeout(id);
  }, [message, onClose]);

  const tones = {
    info: 'border-violet-500/40 bg-ink-800 text-white',
    error: 'border-rose-400/40 bg-[#2a1420] text-rose-200',
    success: 'border-mint-400/40 bg-[#0f2320] text-mint-400',
  } as const;

  return (
    <div className="pointer-events-none fixed inset-x-0 bottom-24 z-[95] flex justify-center px-4 md:bottom-8">
      <div
        role="status"
        className={`pointer-events-auto flex items-center gap-2.5 rounded-xl border px-4 py-2.5 text-[12.5px] shadow-panel backdrop-blur-md ${tones[tone]}`}
      >
        {tone === 'error' ? (
          <AlertTriangle size={15} />
        ) : tone === 'success' ? (
          <Check size={15} />
        ) : (
          <span className="h-1.5 w-1.5 rounded-full bg-violet-400" />
        )}
        <span className="max-w-[70vw] leading-5">{message}</span>
        <button onClick={onClose} className="text-dim-500 hover:text-white" aria-label="إغلاق">
          <X size={14} />
        </button>
      </div>
    </div>
  );
}

export function Spinner({ label }: { label?: string }) {
  return (
    <div className="flex items-center justify-center gap-2 py-8 text-[12px] text-dim-400">
      <Loader2 size={16} className="animate-spin" />
      {label || 'جارٍ التحميل…'}
    </div>
  );
}

export function Empty({
  icon,
  title,
  hint,
  action,
}: {
  icon: React.ReactNode;
  title: string;
  hint?: string;
  action?: React.ReactNode;
}) {
  return (
    <div className="flex flex-col items-center justify-center gap-2 rounded-xl border border-dashed border-line-soft py-10 text-center">
      <span className="text-dim-500">{icon}</span>
      <p className="text-[13px] font-semibold">{title}</p>
      {hint && <p className="max-w-[280px] text-[11px] leading-5 text-dim-500">{hint}</p>}
      {action}
    </div>
  );
}

export function Sparkline({ values, color = '#8f76ff', height = 44 }: { values: number[]; color?: string; height?: number }) {
  const max = Math.max(1, ...values);
  const points = values
    .map((v, i) => `${(i / Math.max(1, values.length - 1)) * 100},${height - (v / max) * (height - 6) - 3}`)
    .join(' ');
  const id = useRef(`sp-${Math.random().toString(36).slice(2, 8)}`).current;
  return (
    <svg viewBox={`0 0 100 ${height}`} preserveAspectRatio="none" className="h-11 w-full">
      <defs>
        <linearGradient id={id} x1="0" y1="0" x2="0" y2="1">
          <stop offset="0%" stopColor={color} stopOpacity="0.45" />
          <stop offset="100%" stopColor={color} stopOpacity="0" />
        </linearGradient>
      </defs>
      <polyline points={`0,${height} ${points} 100,${height}`} fill={`url(#${id})`} stroke="none" />
      <polyline points={points} fill="none" stroke={color} strokeWidth="1.6" strokeLinejoin="round" strokeLinecap="round" />
    </svg>
  );
}

export function useNotice() {
  const [notice, setNotice] = useState<{ message: string; tone: 'info' | 'error' | 'success' } | null>(null);
  return {
    notice,
    info: (message: string) => setNotice({ message, tone: 'info' }),
    error: (message: string) => setNotice({ message, tone: 'error' }),
    success: (message: string) => setNotice({ message, tone: 'success' }),
    clear: () => setNotice(null),
  };
}
