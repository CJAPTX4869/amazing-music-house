import service from './request';

const AGENT_TIMEOUT = 60000;

export type AgentSceneMode = 'general' | 'focus' | 'energy' | 'relax';

export type AgentHistoryMessage = {
  role: 'user' | 'assistant';
  content: string;
};

export type AgentChatPayload = {
  conversationId?: number | null;
  message: string;
  currentSongId?: number | string | null;
  sceneMode?: AgentSceneMode;
  history?: AgentHistoryMessage[];
};

/** 文本版 AI 伴听：Spring 构造真实曲库候选，FastAPI 负责对话与候选内选歌。 */
export function chatAgent(payload: AgentChatPayload) {
  return service.post('/agent/chat', payload, { timeout: AGENT_TIMEOUT });
}

/** 当前用户的 AI 伴听会话列表（按最近消息排序）。 */
export function getAgentConversations() {
  return service.get('/agent/conversations', { timeout: 20000 });
}

/** 某会话完整消息历史（items/quickReplies 可直接恢复）。 */
export function getAgentMessages(conversationId: number | string) {
  return service.get(`/agent/conversations/${conversationId}/messages`, { timeout: 20000 });
}

export function deleteAgentConversation(conversationId: number | string) {
  return service.delete(`/agent/conversations/${conversationId}`, { timeout: 20000 });
}

export type AgentMemoryPayload = {
  kind?: 'preference' | 'scene' | 'artist' | 'dislike' | 'routine';
  content: string;
  importance?: number;
};

export function getAgentMemories() {
  return service.get('/agent/memories', { timeout: 20000 });
}

export function createAgentMemory(payload: AgentMemoryPayload) {
  return service.post('/agent/memories', payload, { timeout: 20000 });
}

export function deleteAgentMemory(id: number | string) {
  return service.delete(`/agent/memories/${id}`, { timeout: 20000 });
}

export function clearAgentMemories() {
  return service.delete('/agent/memories', { timeout: 20000 });
}

export type AgentPersonaPayload = {
  name: string;
  personality?: string;
  speakingStyle?: string;
  background?: string;
  examplePhrases?: string;
  voiceProvider?: string;
  voiceId?: string;
  voiceSpeed?: number | null;
  voicePitch?: number | null;
};

export function getAgentPersonas() {
  return service.get('/agent/personas', { timeout: 20000 });
}

export function createAgentPersona(payload: AgentPersonaPayload) {
  return service.post('/agent/personas', payload, { timeout: 20000 });
}

export function updateAgentPersona(id: number | string, payload: AgentPersonaPayload) {
  return service.put(`/agent/personas/${id}`, payload, { timeout: 20000 });
}

export function activateAgentPersona(id: number | string) {
  return service.post(`/agent/personas/${id}/activate`, {}, { timeout: 20000 });
}

export function deleteAgentPersona(id: number | string) {
  return service.delete(`/agent/personas/${id}`, { timeout: 20000 });
}
