import { getApiBase } from '@/config';

/**
 * 推荐行为上报（静默、可失败、幂等）。
 *
 * - 只排队有登录 token 时产生的事件；每个事件使用随机 eventId，重复发送由后端唯一键忽略；
 * - 队列在内存中，网络恢复后下一次 trackBehavior 会继续重试；
 * - fetch 使用 keepalive，pagehide 时的最后一条 progress 也有机会发出；
 * - 上报失败绝不影响播放、收藏等主流程，也不弹 toast。
 */
export type BehaviorAction =
  | 'play'
  | 'progress'
  | 'complete'
  | 'skip'
  | 'favorite'
  | 'unfavorite'
  | 'download';

export interface BehaviorEventInput {
  songId: number;
  action: BehaviorAction;
  sessionId?: string;
  scene?: string;
  playSeconds?: number;
  totalSeconds?: number;
  anchorSongId?: number | null;
  requestId?: string | null;
  clientTime?: number;
}

interface QueuedEvent extends BehaviorEventInput {
  eventId: string;
}

interface QueueEntry {
  token: string;
  event: QueuedEvent;
}

const MAX_QUEUE = 200;
const MAX_BATCH = 50;
let queue: QueueEntry[] = [];
let flushing = false;

function newId(): string {
  const cryptoObj = (globalThis as any).crypto as { randomUUID?: () => string } | undefined;
  const raw = typeof cryptoObj?.randomUUID === 'function'
    ? cryptoObj.randomUUID()
    : `${Date.now()}-${Math.random().toString(36).slice(2)}`;
  return `evt-${raw}`.replace(/[^A-Za-z0-9_-]/g, '').slice(0, 64);
}

export function newBehaviorSessionId(): string {
  return newId();
}

export function trackBehavior(input: BehaviorEventInput): void {
  const token = localStorage.getItem('music_token');
  // 匿名播放不记录：没有 user_id 的行为对个性化没有意义，也不能在登录后错误归因。
  if (!token) return;
  const event: QueuedEvent = {
    ...input,
    playSeconds: Math.max(0, Number(input.playSeconds) || 0),
    totalSeconds: Math.max(0, Number(input.totalSeconds) || 0),
    clientTime: input.clientTime ?? Date.now(),
    eventId: newId(),
  };
  queue.push({ token, event });
  if (queue.length > MAX_QUEUE) queue = queue.slice(queue.length - MAX_QUEUE);
  void flushBehavior();
}

/**
 * 发送队列。网络异常保留事件，下次调用继续重试；401 时丢弃该 token 的队首批次，避免串号。
 */
export async function flushBehavior(): Promise<void> {
  if (flushing || queue.length === 0) return;
  flushing = true;
  let batch: QueueEntry[] = [];
  try {
    while (queue.length > 0) {
      const token = queue[0].token;
      batch = [];
      while (queue.length > 0 && queue[0].token === token && batch.length < MAX_BATCH) {
        batch.push(queue.shift() as QueueEntry);
      }
      const url = `${getApiBase().replace(/\/$/, '')}/behavior/report`;
      let response: Response;
      try {
        response = await fetch(url, {
          method: 'POST',
          headers: {
            'Content-Type': 'application/json',
            Authorization: `Bearer ${token}`,
          },
          body: JSON.stringify({ events: batch.map((e) => e.event) }),
          keepalive: true,
        });
      } catch {
        // 断网/超时：队首批次放回队列，下一次事件触发时重试
        queue = batch.concat(queue);
        return;
      }
      if (response.status === 401) {
        // 过期 token 的批次丢弃；不要把它重试到另一个已登录用户身上
        batch = [];
        continue;
      }
      if (!response.ok) {
        if (response.status >= 400 && response.status < 500) {
          batch = [];
          continue;
        }
        queue = batch.concat(queue);
        return;
      }
      const json = await response.json().catch(() => null);
      if (!json || json.code !== 200) {
        if (json?.code === 401) {
          batch = [];
          continue;
        }
        if (typeof json?.code === 'number' && json.code >= 400 && json.code < 500) {
          batch = [];
          continue;
        }
        queue = batch.concat(queue);
        return;
      }
      batch = [];
    }
  } catch {
    // 静默：行为上报不能影响主流程
  } finally {
    flushing = false;
  }
}

/** 主要给调试/测试使用。 */
export function pendingBehaviorCount(): number {
  return queue.length;
}
