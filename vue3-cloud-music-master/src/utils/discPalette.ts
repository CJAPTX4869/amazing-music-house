/**
 * V8 唱片取色：从专辑封面 k-means 聚类生成盘体/高光/背景色板。
 * 移植自设计稿 v8.html 的 extractPalette / buildPalette。
 */
export type RGB = [number, number, number];
export type PaletteMode = 'low' | 'bright' | 'dark' | 'color';
export interface DiscPalette {
  mode: PaletteMode;
  bg0: RGB;
  bg1: RGB;
  disc: RGB;
  line: RGB;
  accent: RGB;
  top: RGB;
  mid: RGB;
  low: RGB;
  core: RGB;
}
interface HSL { h: number; s: number; l: number }
interface Cluster extends HSL { rgb: RGB; weight: number; score?: number }
interface PaletteInfo {
  hue: number;
  avgL: number;
  avgS: number;
  mode: PaletteMode;
  deep: Cluster | null;
  main: Cluster | null;
  vivid: Cluster | null;
  bright: Cluster | null;
}

const clamp = (v: number, a: number, b: number) => Math.min(b, Math.max(a, v));
const mix = (a: RGB, b: RGB, t: number): RGB => [
  a[0] + (b[0] - a[0]) * t,
  a[1] + (b[1] - a[1]) * t,
  a[2] + (b[2] - a[2]) * t,
];

export function hslToRgb(h: number, s: number, l: number): RGB {
  h = ((h % 360) + 360) % 360;
  s = clamp(s, 0, 1);
  l = clamp(l, 0, 1);
  const c = (1 - Math.abs(2 * l - 1)) * s;
  const x = c * (1 - Math.abs((h / 60) % 2 - 1));
  const m = l - c / 2;
  let r = 0;
  let g = 0;
  let b = 0;
  if (h < 60) { r = c; g = x; } else if (h < 120) { r = x; g = c; } else if (h < 180) { g = c; b = x; } else if (h < 240) { g = x; b = c; } else if (h < 300) { r = x; b = c; } else { r = c; b = x; }
  return [(r + m) * 255, (g + m) * 255, (b + m) * 255];
}

function rgbToHsl(r: number, g: number, b: number): HSL {
  r /= 255; g /= 255; b /= 255;
  const mx = Math.max(r, g, b);
  const mn = Math.min(r, g, b);
  const d = mx - mn;
  let h = 0;
  let s = 0;
  const l = (mx + mn) / 2;
  if (d) {
    s = l > 0.5 ? d / (2 - mx - mn) : d / (mx + mn);
    if (mx === r) h = ((g - b) / d) % 6;
    else if (mx === g) h = (b - r) / d + 2;
    else h = (r - g) / d + 4;
    h *= 60;
    if (h < 0) h += 360;
  }
  return { h, s, l };
}

function seeded(seed: number) {
  return () => {
    seed = (seed + 0x6D2B79F5) | 0;
    let t = Math.imul(seed ^ (seed >>> 15), 1 | seed);
    t = (t + Math.imul(t ^ (t >>> 7), 61 | t)) ^ t;
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
}

function buildPalette(info: PaletteInfo): DiscPalette {
  const h = info.hue;
  const mode = info.mode;
  let bgH = h;
  let bgS: number;
  let bgL: number;
  let discS: number;
  let discL: number;
  let accent: RGB;
  let top: RGB;
  let mid: RGB;
  let low: RGB;
  let core: RGB;

  if (mode === 'low') {
    bgH = 220; bgS = 0.09; bgL = clamp(0.095 + (1 - info.avgL) * 0.025, 0.085, 0.14);
    discS = 0.10; discL = 0.34;
    accent = hslToRgb(214, 0.28, 0.70);
    top = [232, 236, 244];
    mid = hslToRgb(215, 0.24, 0.62);
    low = hslToRgb(222, 0.16, 0.27);
    core = [248, 250, 255];
  } else {
    const deepH = info.deep ? info.deep.h : h;
    bgH = info.deep && info.deep.s > 0.12 ? deepH : h;
    bgS = clamp(0.17 + info.avgS * 0.30, 0.16, 0.42);
    bgL = clamp(0.085 + (1 - info.avgL) * 0.045 + info.avgS * 0.025, 0.085, 0.175);
    discS = clamp(0.10 + info.avgS * 0.16, 0.10, 0.22);
    discL = clamp(0.31 + (info.avgL - 0.45) * 0.05, 0.29, 0.42);
    accent = info.vivid
      ? mix(info.vivid.rgb, hslToRgb(h, 0.62, 0.66), 0.28)
      : hslToRgb(h, 0.60, 0.66);
    const brightBase = info.bright
      ? mix(info.bright.rgb, hslToRgb(h, 0.28, 0.84), 0.42)
      : hslToRgb(h, 0.30, 0.83);
    top = mix(brightBase, [255, 255, 255], 0.34);
    mid = hslToRgb(h, clamp(info.avgS + 0.20, 0.40, 0.68), 0.64);
    if (info.vivid) mid = mix(mid, info.vivid.rgb, 0.24);
    low = info.deep
      ? mix(info.deep.rgb, hslToRgb(bgH, 0.42, 0.28), 0.46)
      : hslToRgb(bgH, 0.42, 0.27);
    core = mix([255, 255, 255], accent, 0.10);
  }

  return {
    mode,
    bg0: hslToRgb(bgH, bgS, bgL + 0.032),
    bg1: hslToRgb(bgH, clamp(bgS + 0.04, 0.1, 0.46), bgL - 0.028),
    disc: hslToRgb(h, discS, discL),
    line: hslToRgb(h, 28, 0.90),
    accent, top, mid, low, core,
  };
}

export function neutralPalette(): DiscPalette {
  return buildPalette({ hue: 218, avgL: 0.45, avgS: 0.05, mode: 'low', deep: null, main: null, vivid: null, bright: null });
}

/** 浏览器端从已加载的同源/CORS 封面图采样；失败返回中性色板 */
export function extractCoverPalette(img: HTMLImageElement): DiscPalette {
  const fallback = neutralPalette();
  try {
    const size = 40;
    const canvas = document.createElement('canvas');
    canvas.width = canvas.height = size;
    const ctx = canvas.getContext('2d', { willReadFrequently: true });
    if (!ctx) return fallback;
    ctx.drawImage(img, 0, 0, size, size);
    const data = ctx.getImageData(0, 0, size, size).data;
    const pixels: RGB[] = [];
    let hx = 0; let hy = 0; let hw = 0; let sumL = 0; let sumS = 0; let n = 0;
    for (let i = 0; i < data.length; i += 4) {
      if (data[i + 3] < 180) continue;
      const r = data[i]; const g = data[i + 1]; const b = data[i + 2];
      const hsl = rgbToHsl(r, g, b);
      pixels.push([r, g, b]);
      sumL += hsl.l; sumS += hsl.s; n++;
      if (hsl.s > 0.12 && hsl.l > 0.08 && hsl.l < 0.96) {
        const w = hsl.s * hsl.s * (0.35 + 0.65 * (1 - Math.abs(hsl.l - 0.5) * 2));
        const rad = hsl.h * Math.PI / 180;
        hx += Math.cos(rad) * w; hy += Math.sin(rad) * w; hw += w;
      }
    }
    if (!n) return fallback;
    const avgL = sumL / n; const avgS = sumS / n;
    let weightedH = hw > 0.4 ? Math.atan2(hy, hx) * 180 / Math.PI : 220;
    if (weightedH < 0) weightedH += 360;

    const k = 6; const rnd = seeded(7);
    const centers: RGB[] = [];
    for (let c = 0; c < k; c++) {
      const p0 = pixels[Math.floor(rnd() * pixels.length)];
      centers.push([p0[0], p0[1], p0[2]]);
    }
    const labels = new Array<number>(pixels.length);
    for (let iter = 0; iter < 9; iter++) {
      for (let pi = 0; pi < pixels.length; pi++) {
        const px = pixels[pi]; let best = 0; let bd = Infinity;
        for (let ci = 0; ci < k; ci++) {
          const q = centers[ci];
          const dr = px[0] - q[0]; const dg = px[1] - q[1]; const db = px[2] - q[2];
          const dist = dr * dr + dg * dg + db * db;
          if (dist < bd) { bd = dist; best = ci; }
        }
        labels[pi] = best;
      }
      const sums = Array.from({ length: k }, () => [0, 0, 0, 0]);
      for (let j = 0; j < pixels.length; j++) {
        const s = sums[labels[j]]; const pp = pixels[j];
        s[0] += pp[0]; s[1] += pp[1]; s[2] += pp[2]; s[3]++;
      }
      for (let m = 0; m < k; m++) {
        if (sums[m][3]) centers[m] = [sums[m][0] / sums[m][3], sums[m][1] / sums[m][3], sums[m][2] / sums[m][3]];
      }
    }
    const clusters: Cluster[] = centers.map((rgb) => {
      const hsl = rgbToHsl(rgb[0], rgb[1], rgb[2]);
      return { rgb, h: hsl.h, s: hsl.s, l: hsl.l, weight: 0 };
    });
    labels.forEach((lb) => { clusters[lb].weight += 1 / pixels.length; });

    let deep: Cluster | null = null; let main: Cluster | null = null; let vivid: Cluster | null = null; let bright: Cluster | null = null;
    clusters.forEach((c) => {
      if (c.l < 0.34 && c.weight > 0.06) {
        const ds = c.weight * (0.55 + (1 - c.l));
        if (!deep || ds > (deep.score ?? 0)) { c.score = ds; deep = c; }
      }
      if (c.l > 0.68 && c.weight > 0.05) {
        const bs = c.weight * (c.l - 0.55) * (0.35 + c.s);
        if (!bright || bs > (bright.score ?? 0)) { c.score = bs; bright = c; }
      }
      if (c.s > 0.27 && c.weight > 0.035) {
        const vs = c.weight * c.s * c.s * (0.35 + 0.65 * c.l);
        if (!vivid || vs > (vivid.score ?? 0)) { c.score = vs; vivid = c; }
      }
      const ms = c.weight * (0.32 + c.s) * (0.55 + 0.45 * (1 - Math.abs(c.l - 0.46) * 2));
      if (!main || ms > (main.score ?? 0)) { c.score = ms; main = c; }
    });
    const neutral = avgS < 0.09 || (hw < 0.55 && avgS < 0.16);
    let hue = weightedH;
    if (vivid && vivid.s > 0.30) hue = vivid.h;
    else if (main && main.s > 0.16) hue = main.h;
    const mode: PaletteMode = neutral ? 'low' : (avgL > 0.72 ? 'bright' : (avgL < 0.27 ? 'dark' : 'color'));
    return buildPalette({ hue, avgL, avgS, mode, deep, main, vivid, bright });
  } catch {
    return fallback;
  }
}

export const rgbCss = (c: RGB) => `rgb(${c.map((v) => Math.round(clamp(v, 0, 255))).join(',')})`;
export const rgbTriplet = (c: RGB) => c.map((v) => Math.round(clamp(v, 0, 255))).join(',');
