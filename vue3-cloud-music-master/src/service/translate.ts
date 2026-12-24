import service from './request';

/**
 * 批量文本翻译（歌词自动翻译，V3.3 新增）
 * <p>
 * 后端代理多供应商降级链（微软 → 谷歌 → 腾讯 → [DLX/LLM 兜底]），结果缓存于 music_db。
 * 注意：后端业务错误也返回 HTTP 200（code=1008 表示上游全部失败），
 * 调用方需按 res.data.code 判定并静默降级，失败不影响播放主流程。
 */
export function translateTexts(texts: string[], to = 'zh-CN') {
  // 后端按链最多试 3 个免费源（每个 20s），axios 超时须大于最坏链路耗时，
  // 否则后端还在切供应商时前端先报"网络异常"。调用方 fire-and-forget，等待期间不影响播放。
  return service.post('/translate', { texts, to }, { timeout: 65000 });
}
