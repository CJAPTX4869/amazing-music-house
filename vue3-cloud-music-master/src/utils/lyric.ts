interface MetaItem {
  t: number;
  c: { tx: string }[];
}
function paseMetaData(lyric: string) {
  // 正则匹配元数据 {"t": 0, "c": [...]}
  const metaReg = /{.*?"t":\s*(\d+)(?!.*?"tx":\s*"").*?"c":\s*(\[\{.*?\}\])/g;
  // 解析元数据
  const metadata: MetaItem[] = [];
  let metaMatch;
  while ((metaMatch = metaReg.exec(lyric)) !== null) {
    const time = Number(metaMatch[1]); // 提取时间戳
    const contentJson = metaMatch[2]; // 提取元数据内容
    try {
      // 解析元数据 JSON
      const metaItem = {
        t: time,
        c: JSON.parse(contentJson)
      };
      if (contentJson) {
        metadata.push(metaItem);
      }
    } catch (error) {
      console.error('Error parsing meta data:', error);
    }
  }
  return metadata
}
export function parseLyric(lrc: string, yrcLyric?: string): LyricItem[] {

  let lrcObj: LyricItem[] = [];
  let yrcLyricResult: string | any[] = [];
  const metadata = paseMetaData(lrc);
  
  let metaResult = metadata.map(item => {
    const { t, c } = item;
    let content: string = '';
    c.forEach(item => {
      content += item.tx
    });
    return {
      time: t,
      content,
      translateContent: ''
    }
  });

  if (yrcLyric) {
    yrcLyricResult = parseLyricWithWords(yrcLyric);
    return [...metaResult, ...yrcLyricResult];
  } else {
    lrcObj = parseBaseLyric(lrc);
    return [...metaResult, ...lrcObj];
  }


}

/**
 * 安全解码：歌词行可能整体 URL 编码（历史行为）。
 * decodeURIComponent 遇到不成对的 % 序列会抛 URIError——自动翻译合成的译文
 * 若含裸百分号会让整份歌词解析崩溃，故这里统一容错回落原文。
 */
function safeDecodeURIComponent(line: string): string {
  try {
    return decodeURIComponent(line);
  } catch {
    return line;
  }
}

export function parseBaseLyric(lyric: string) {
  const lyrics = lyric.split('\n');
  let lrcObj: LyricItem[] = [];
  const inlineTimeReg = /<(\d+):(\d+(?:\.\d+)?)>/g;
  for (let i = 0; i < lyrics.length; i++) {
    const lyric = safeDecodeURIComponent(lyrics[i]);
    const timeReg = /\[\d*:\d*((\.|:)\d*)*\]/g;
    const timeRegExpArr = lyric.match(timeReg);

    if (!timeRegExpArr) continue;
    const withWordTags = lyric.replace(timeReg, '');
    // 增强 LRC（KRC→LRC）：[行时间]<mm:ss.xx>字<mm:ss.xx>字...
    // 有行内时间就生成 words，同时把标记从显示内容里移除。
    const wordTags = [...withWordTags.matchAll(inlineTimeReg)];
    const content = withWordTags.replace(inlineTimeReg, '');
    const words: WordData[] = [];
    if (wordTags.length) {
      const prefix = withWordTags.slice(0, wordTags[0].index ?? 0);
      if (prefix.trim()) {
        words.push({ content: prefix, startTime: 0, duration: 1 });
      }
      wordTags.forEach((match, wi) => {
        const nextIndex = wordTags[wi + 1]?.index ?? withWordTags.length;
        const text = withWordTags.slice((match.index ?? 0) + match[0].length, nextIndex);
        if (!text) return;
        words.push({
          content: text,
          startTime: Math.round(Number(match[1]) * 60000 + Number(match[2]) * 1000),
          duration: 1,
        });
      });
    }
    for (let k = 0, h = timeRegExpArr.length; k < h; k++) {
      const t = timeRegExpArr[k];

      const min = Number(String(t.match(/\[\d*/i)).slice(1));
      let sec: number;
      const secondMatch = t.match(/:(\d{2}\.\d*)/);
      if (secondMatch) {
        sec = +secondMatch[1];
      } else {
        sec = 0;
      }
      const newTime = Math.round(min * 60 * 1000 + sec * 1000);
      if (content !== '') {
        lrcObj.push({
          time: newTime, content,
          // 增强 LRC 自己的单词时间为准；多行时间戳时只在第一条挂 words
          ...(k === 0 && words.length ? { words: words.map((w) => ({ ...w })) } : {}),
        });
      }
    }
  }
  // 行内标记只有起始时间，补齐每个字 duration：下一字起点-本字起点；
  // 行末用下一行时间，最后一行没有后继时用 1.5s 兜底。
  lrcObj.forEach((item, li) => {
    const ws = item.words;
    if (!ws?.length) return;
    if (ws[0].startTime === 0 && ws[0].content.trim()) {
      ws[0].startTime = item.time;
    }
    for (let wi = 0; wi < ws.length; wi++) {
      const nextStart = wi + 1 < ws.length
        ? ws[wi + 1].startTime
        : (lrcObj[li + 1]?.time ?? ws[wi].startTime + 1500);
      ws[wi].duration = Math.max(1, nextStart - ws[wi].startTime);
    }
    item.lineStartTime = ws[0].startTime;
    item.lineDuration = Math.max(1, (ws[ws.length - 1].startTime + ws[ws.length - 1].duration) - item.lineStartTime);
  });
  return lrcObj.map((item, index) => ({ ...item, index: index }))
}

export function parseRangeLyric(lyricList: LyricItem[]) {
  const map = new Map<number, RangeLyricItem>();
  if (!Array.isArray(lyricList) || !lyricList.length) return map;

  // 只用真实歌词时间区间；首句时间 > 0 时前奏没有当前行。
  // 旧实现会 unshift 一个 time=0 的“第一句副本”并直接改 lyricData，
  // 导致前奏提前高亮第一句、歌词列表还重复一条。
  for (let index = 0; index < lyricList.length; index++) {
    const cur = lyricList[index];
    const nextTime = lyricList[index + 1]?.time ?? (cur.time + 1);
    for (let start = cur.time; start < nextTime; start++) {
      map.set(start, { ...cur, index });
    }
  }
  return map;
}
export interface LyricItem {
  time: number;
  content: string;
  translateContent?: string;
  // newTime:number;
  lineStartTime?: number, lineDuration?: number, words?: WordData[],
  index?: number,
}
export interface RangeLyricItem extends LyricItem {
  index: number;
}

interface WordData {
  content: string;
  startTime: number;
  duration: number;
}

export function parseLyricWithWords(input: string): { lineStartTime: number, lineDuration: number, words: WordData[], index: number }[] {
  const result: { lineStartTime: number, lineDuration: number, words: WordData[], content: string, time: number, index: number }[] = [];

  // 正则表达式匹配歌词行的时间范围 [start, duration]，排除换行符
  const lineRegex = /\[(\d+),(\d+)\]/g;

  // 正则表达式：匹配时间戳 (startTime, duration, 0) 后面跟着一个完整的单词或空格
  const wordTimeRegex = /\((\d+),(\d+),\d+\)([^\(\)\n]+)/g;

  let lineMatch;
  let index = 0;
  // 使用 lineRegex 匹配每一行的开始和持续时间
  while ((lineMatch = lineRegex.exec(input)) !== null) {
    // 解析每一行的起始时间和持续时间
    const lineStartTime = parseInt(lineMatch[1]);
    const lineDuration = parseInt(lineMatch[2]);

    // 获取该行的歌词内容（确保只提取当前行的内容，排除换行符）
    const lineContent = input.slice(lineRegex.lastIndex, input.indexOf('\n', lineRegex.lastIndex) !== -1 ? input.indexOf('\n', lineRegex.lastIndex) : undefined).trim();

    // 提取这一行的所有字
    const words: WordData[] = [];
    let wordMatch;

    // 使用 wordTimeRegex 提取逐字的时间和字
    while ((wordMatch = wordTimeRegex.exec(lineContent)) !== null) {
      const wordStartTime = parseInt(wordMatch[1]);
      const wordDuration = parseInt(wordMatch[2]);
      const wordContent = wordMatch[3];

      // 确保每个字属于当前行的时间范围
      if (wordStartTime >= lineStartTime && wordStartTime < (lineStartTime + lineDuration)) {
        words.push({ content: wordContent, startTime: wordStartTime, duration: wordDuration });
      }
    }

    // 将解析到的行信息存储到结果中
    result.push({
      lineStartTime,
      lineDuration,
      words,
      time: lineStartTime,
      index,
      content: words.map(item => item.content).join('') // 拼接该行的文字内容
    });
    index++;
  }

  return result;
}

/* ==================== 歌词自动翻译（V3.3 新增） ==================== */

/** 可翻译行（提取规则与 parseBaseLyric 逐时间戳镜像） */
interface TranslatableLine {
  /** 原时间标签，如 [00:12.00]（一行多时间戳已按条展开，每条共用同一内容） */
  timeTag: string;
  /** 去时间戳后的歌词内容 */
  content: string;
}

/**
 * 提取可翻译行。
 * <p>
 * 与 parseBaseLyric 完全同构：一行多时间戳按条展开、去时间戳后内容非空、
 * 并剔除 [xx] 标签行（与 MusicLyric.vue 的过滤条件 /^\[[^\d\]]+\]$/ 一致）——
 * 保证译文与主歌词（过滤后）下标一一对齐，MusicLyric.vue 的现有渲染无需改动。
 */
function collectTranslatableLines(lyric: string): TranslatableLine[] {
  const timeReg = /\[\d*:\d*((\.|:)\d*)*\]/g;
  const tagLineReg = /^\[[^\d\]]+\]$/;
  const lines: TranslatableLine[] = [];
  lyric.split('\n').forEach((raw) => {
    const line = safeDecodeURIComponent(raw);
    const tags = line.match(timeReg);
    if (!tags) return;
    const content = line.replace(timeReg, '');
    if (content === '' || tagLineReg.test(content)) return;
    tags.forEach((tag) => lines.push({ timeTag: tag, content }));
  });
  return lines;
}

/**
 * 待翻译文本列表（顺序即可翻译行顺序，后端返回的译文与该顺序一一对应）
 */
export function extractTranslatableLines(lyric: string): string[] {
  return collectTranslatableLines(lyric).map((item) => item.content);
}

/**
 * 把译文按原时间标签合成为 LRC 形式的 tlyric 字符串（[原时间标签]译文）。
 * <p>
 * 借道 tlyric 字段，MusicLyric.vue 现有的下标对齐渲染与 playList 的 localStorage
 * 持久化全部复用，零组件改动。translations 必须与 extractTranslatableLines(lyric)
 * 一一对应；条数不符或任一条为空时返回空串（视为无译文，避免错位）。
 */
export function synthesizeTlyric(lyric: string, translations: string[]): string {
  const lines = collectTranslatableLines(lyric);
  if (lines.length !== translations.length) return '';
  const out: string[] = [];
  for (let i = 0; i < lines.length; i++) {
    // 译文内不允许换行（会破坏 LRC 行结构导致下标错位），压成单行空格
    const t = (translations[i] || '').replace(/[\r\n]+/g, ' ').trim();
    if (!t) return '';
    out.push(lines[i].timeTag + t);
  }
  return out.join('\n');
}
