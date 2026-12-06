'use client';

import { useEffect, useRef } from 'react';

/**
 * HolographicPresence — the app's identity visual.
 *
 * A real time-drawn canvas "hologram" of a person: layered volumetric bands,
 * head/shoulders silhouette, animated scanlines, orbiting light rings and a
 * projection cone from a pedestal. It reacts to live values:
 *  - `level`  (0..1) microphone level → shoulders breathe, mouth opens
 *  - `talking` → mouth animation + spectrum bars
 *  - `color` / `color2` → persona or caller palette
 * Everything is drawn from code (no video, no image asset), so it stays crisp
 * at any size and costs one rAF loop.
 */

export type PresenceProps = {
  level?: number;
  talking?: boolean;
  color?: string;
  color2?: string;
  label?: string;
  sublabel?: string;
  /** Render only the figure (for use inside a call stage). */
  bare?: boolean;
  className?: string;
  seed?: string;
};

function hashSeed(input: string) {
  let h = 2166136261;
  for (let i = 0; i < input.length; i++) {
    h ^= input.charCodeAt(i);
    h = Math.imul(h, 16777619);
  }
  return (h >>> 0) / 4294967295;
}

export default function HolographicPresence({
  level = 0,
  talking = false,
  color = '#8f76ff',
  color2 = '#4fd2ea',
  label,
  sublabel,
  bare = false,
  className = '',
  seed = 'holocall',
}: PresenceProps) {
  const canvasRef = useRef<HTMLCanvasElement | null>(null);
  const live = useRef({ level, talking, color, color2 });
  live.current = { level, talking, color, color2 };

  useEffect(() => {
    const canvas = canvasRef.current;
    if (!canvas) return;
    const ctx = canvas.getContext('2d');
    if (!ctx) return;

    let raf = 0;
    let width = 0;
    let height = 0;
    const dpr = Math.min(window.devicePixelRatio || 1, 2);
    const variance = hashSeed(seed);

    const resize = () => {
      const rect = canvas.getBoundingClientRect();
      width = Math.max(1, rect.width);
      height = Math.max(1, rect.height);
      canvas.width = Math.round(width * dpr);
      canvas.height = Math.round(height * dpr);
      ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
    };
    resize();
    const ro = new ResizeObserver(resize);
    ro.observe(canvas);

    const hexToRgb = (hex: string) => {
      const m = /^#?([a-f\d]{2})([a-f\d]{2})([a-f\d]{2})$/i.exec(hex.trim());
      if (!m) return { r: 143, g: 118, b: 255 };
      return { r: parseInt(m[1], 16), g: parseInt(m[2], 16), b: parseInt(m[3], 16) };
    };
    const rgba = (hex: string, a: number) => {
      const { r, g, b } = hexToRgb(hex);
      return `rgba(${r},${g},${b},${a})`;
    };

    let t = 0;
    const draw = () => {
      t += 0.016;
      const { level: lv, talking: tl, color: c1, color2: c2 } = live.current;
      const w = width;
      const h = height;
      ctx.clearRect(0, 0, w, h);

      const cx = w / 2;
      const baseY = h * 0.9;
      const scale = Math.min(w, h * 1.05);
      const bob = Math.sin(t * 0.9) * scale * 0.006;
      const breathe = Math.sin(t * 1.7) * 0.5 + 0.5;
      const energy = Math.min(1, lv * 2.4 + (tl ? 0.35 : 0.06) + breathe * 0.12);

      /* ---------- pedestal + projection cone ---------- */
      const pedY = baseY;
      const coneTop = h * 0.2;
      const coneGrad = ctx.createLinearGradient(0, coneTop, 0, pedY);
      coneGrad.addColorStop(0, rgba(c1, 0.02));
      coneGrad.addColorStop(1, rgba(c1, 0.16 * (0.6 + energy)));
      ctx.beginPath();
      ctx.moveTo(cx - scale * 0.13, coneTop);
      ctx.lineTo(cx + scale * 0.13, coneTop);
      ctx.lineTo(cx + scale * 0.29, pedY);
      ctx.lineTo(cx - scale * 0.29, pedY);
      ctx.closePath();
      ctx.fillStyle = coneGrad;
      ctx.fill();

      // pedestal rings
      for (let i = 0; i < 3; i++) {
        const p = i / 3;
        ctx.beginPath();
        ctx.ellipse(cx, pedY, scale * (0.3 - p * 0.09), scale * (0.055 - p * 0.016), 0, 0, Math.PI * 2);
        ctx.strokeStyle = rgba(i === 0 ? c2 : c1, 0.5 - p * 0.13);
        ctx.lineWidth = 1.4;
        ctx.shadowColor = rgba(c2, 0.8);
        ctx.shadowBlur = 16 - i * 4;
        ctx.stroke();
      }
      ctx.shadowBlur = 0;

      /* ---------- body: volumetric bands ---------- */
      const bodyTop = h * 0.44 + bob;
      const bodyBottom = pedY - h * 0.04;
      const bands = 26;
      for (let i = 0; i < bands; i++) {
        const p = i / bands;
        const y = bodyTop + (bodyBottom - bodyTop) * p;
        const shoulder = 0.16 + Math.sin(p * Math.PI) * 0.13 * (1 + energy * 0.18);
        const widthAt = scale * shoulder * (1 - p * 0.1);
        const wobble = Math.sin(t * 2.2 + p * 9) * scale * 0.006;
        ctx.beginPath();
        ctx.ellipse(cx + wobble, y, widthAt, scale * 0.016, 0, 0, Math.PI * 2);
        const alpha = 0.05 + p * 0.22;
        ctx.fillStyle = rgba(i % 3 === 0 ? c2 : c1, alpha * (0.7 + energy * 0.5));
        ctx.fill();
      }

      /* ---------- head ---------- */
      const headY = h * 0.31 + bob;
      const headR = scale * 0.088;
      const headGrad = ctx.createRadialGradient(cx - headR * 0.3, headY - headR * 0.4, headR * 0.2, cx, headY, headR * 1.5);
      headGrad.addColorStop(0, rgba('#ffffff', 0.5));
      headGrad.addColorStop(0.35, rgba(c2, 0.55));
      headGrad.addColorStop(1, rgba(c1, 0.05));
      ctx.beginPath();
      ctx.ellipse(cx, headY, headR * 0.9, headR * 1.12, 0, 0, Math.PI * 2);
      ctx.fillStyle = headGrad;
      ctx.fill();
      ctx.strokeStyle = rgba(c2, 0.5 + energy * 0.3);
      ctx.lineWidth = 1.2;
      ctx.stroke();

      // neck
      ctx.beginPath();
      ctx.moveTo(cx - headR * 0.3, headY + headR * 0.98);
      ctx.lineTo(cx + headR * 0.3, headY + headR * 0.98);
      ctx.lineTo(cx + headR * 0.42, bodyTop + scale * 0.02);
      ctx.lineTo(cx - headR * 0.42, bodyTop + scale * 0.02);
      ctx.closePath();
      ctx.fillStyle = rgba(c1, 0.18 + energy * 0.12);
      ctx.fill();

      // eyes
      const eyeY = headY - headR * 0.08;
      const eyeDx = headR * 0.34;
      const blink = Math.sin(t * 1.1 + variance * 6) > 0.985 ? 0.12 : 1;
      for (const dx of [-eyeDx, eyeDx]) {
        ctx.beginPath();
        ctx.ellipse(cx + dx, eyeY, headR * 0.13, headR * 0.07 * blink, 0, 0, Math.PI * 2);
        ctx.fillStyle = rgba('#ffffff', 0.82);
        ctx.fill();
      }

      // mouth — opens with the live mic level
      const mouthY = headY + headR * 0.45;
      const open = Math.max(0.1, Math.min(1, energy * (tl ? 1.25 : 0.55)));
      ctx.beginPath();
      ctx.ellipse(cx, mouthY, headR * 0.2, headR * 0.16 * open, 0, 0, Math.PI * 2);
      ctx.fillStyle = rgba(c2, 0.28 + open * 0.5);
      ctx.fill();

      /* ---------- scanlines + noise ---------- */
      const scanY = ((t * 0.18) % 1) * h;
      const scanGrad = ctx.createLinearGradient(0, scanY - 26, 0, scanY + 26);
      scanGrad.addColorStop(0, rgba(c2, 0));
      scanGrad.addColorStop(0.5, rgba(c2, 0.16));
      scanGrad.addColorStop(1, rgba(c2, 0));
      ctx.fillStyle = scanGrad;
      ctx.fillRect(0, scanY - 26, w, 52);

      ctx.globalAlpha = 0.16;
      for (let y = 0; y < h; y += 4) {
        ctx.fillStyle = y % 8 === 0 ? 'rgba(255,255,255,.035)' : 'rgba(255,255,255,.012)';
        ctx.fillRect(0, y, w, 1);
      }
      ctx.globalAlpha = 1;

      /* ---------- orbiting rings ---------- */
      for (let i = 0; i < 3; i++) {
        const phase = t * (0.5 + i * 0.22) + i * 2.1;
        const rx = scale * (0.2 + i * 0.045);
        const ry = scale * (0.035 + i * 0.01);
        const ry2 = Math.sin(phase) * ry;
        ctx.beginPath();
        ctx.ellipse(cx, h * (0.42 + i * 0.13), rx, Math.abs(ry2) + 2, 0, 0, Math.PI * 2);
        ctx.strokeStyle = rgba(i % 2 ? c2 : c1, 0.32 + i * 0.06);
        ctx.lineWidth = 1.1;
        ctx.shadowColor = rgba(i % 2 ? c2 : c1, 0.7);
        ctx.shadowBlur = 12;
        ctx.stroke();
      }
      ctx.shadowBlur = 0;

      /* ---------- floating particles ---------- */
      for (let i = 0; i < 26; i++) {
        const seedv = (i * 577.13 + variance * 1000) % 1;
        const px = cx + Math.sin(t * 0.5 + i * 2.3) * scale * (0.12 + seedv * 0.28);
        const py = (h * 0.24 + ((t * 22 + i * 41) % (h * 0.62))) % h;
        const r = 0.7 + ((i * 7) % 5) * 0.42;
        ctx.beginPath();
        ctx.arc(px, py, r, 0, Math.PI * 2);
        ctx.fillStyle = rgba(i % 3 ? c1 : c2, 0.18 + energy * 0.32);
        ctx.fill();
      }

      /* ---------- spectrum under the figure when talking ---------- */
      if (tl || lv > 0.06) {
        const bars = 28;
        for (let i = 0; i < bars; i++) {
          const p = i / bars;
          const amp = (Math.sin(t * 6 + i) * 0.5 + 0.5) * energy;
          const bx = cx - scale * 0.24 + scale * 0.48 * p;
          const bh = 3 + amp * 22;
          ctx.fillStyle = rgba(i % 2 ? c2 : c1, 0.25 + amp * 0.5);
          ctx.fillRect(bx, pedY - bh - 6, Math.max(2, scale * 0.008), bh);
        }
      }

      raf = requestAnimationFrame(draw);
    };

    draw();
    return () => {
      cancelAnimationFrame(raf);
      ro.disconnect();
    };
  }, [seed]);

  if (bare) {
    return <canvas ref={canvasRef} className={className || 'h-full w-full'} aria-hidden />;
  }

  return (
    <div className={`relative overflow-hidden rounded-[18px] border border-line bg-ink-950/80 ${className}`}>
      <div className="pointer-events-none absolute inset-0 bg-[radial-gradient(circle_at_50%_30%,rgba(143,118,255,.16),transparent_60%)]" />
      <canvas ref={canvasRef} className="h-full w-full" role="img" aria-label={label || 'حضور هولوغرافي'} />
      <div className="pointer-events-none absolute inset-x-0 top-0 flex items-center justify-between p-3">
        <span className="chip chip-violet backdrop-blur">
          <span className="inline-block h-1.5 w-1.5 rounded-full bg-violet-400" />
          حضور ثلاثي الأبعاد
        </span>
        {talking && (
          <span className="chip chip-live backdrop-blur">
            <span className="inline-block h-1.5 w-1.5 rounded-full bg-mint-400 pulse-dot" />
            يتحدث الآن
          </span>
        )}
      </div>
      {(label || sublabel) && (
        <div className="pointer-events-none absolute inset-x-0 bottom-0 bg-gradient-to-t from-ink-950 via-ink-950/70 to-transparent p-4 pt-10">
          {label && <p className="text-[15px] font-bold">{label}</p>}
          {sublabel && <p className="text-[11px] text-dim-400">{sublabel}</p>}
        </div>
      )}
    </div>
  );
}
