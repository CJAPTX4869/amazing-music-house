<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref } from 'vue';
import { useMainStore } from '@/stores/main';
import { chatAgent, getAgentConversations, getAgentMessages, deleteAgentConversation, getAgentMemories, createAgentMemory, deleteAgentMemory, clearAgentMemories, getAgentPersonas, createAgentPersona, updateAgentPersona, activateAgentPersona, deleteAgentPersona, type AgentSceneMode } from '@/service/agent';
import { adaptRecommendSong } from '@/utils/recommend-song';
import LoadImg from '@/components/Base/LoadImg.vue';

type Recommendation = { song: any; reason: string };
type ChatMessage = {
  id: number;
  role: 'user' | 'assistant';
  content: string;
  items?: Recommendation[];
  quickReplies?: string[];
  loading?: boolean;
  welcome?: boolean;
  fallback?: boolean;
};

const mainStore = useMainStore();
const open = ref(false);
const sceneMode = ref<AgentSceneMode>('general');
const input = ref('');
const sending = ref(false);
const listRef = ref<HTMLElement | null>(null);
const conversationId = ref<number | null>(null);
const conversationList = ref<any[]>([]);
const sessionsOpen = ref(false);
const sessionsLoading = ref(false);
const historyLoaded = ref(false);
const memoryOpen = ref(false);
const memoryLoading = ref(false);
const memorySaving = ref(false);
const memories = ref<any[]>([]);
const memoryInput = ref('');
const personaOpen = ref(false);
const personaLoading = ref(false);
const personaSaving = ref(false);
const personas = ref<any[]>([]);
const activePersonaId = ref<number | null>(null);
const editingPersonaId = ref<number | null>(null);
const activePersonaName = ref('小奇');
const moreOpen = ref(false);
const FAB_SIZE = 52;
const FAB_EDGE = 14;
const FAB_TOP_SAFE = 72;
const FAB_BOTTOM_SAFE = 112;
type DockSide = 'left' | 'right';
type DockSlot = 'top' | 'middle' | 'bottom';
const dockSide = ref<DockSide>('right');
const dockSlot = ref<DockSlot>('middle');
const viewport = reactive({ w: typeof window === 'undefined' ? 1440 : window.innerWidth, h: typeof window === 'undefined' ? 900 : window.innerHeight });
const fabDrag = reactive({ active: false, moved: false, pointerId: 0, startX: 0, startY: 0, startLeft: 0, startTop: 0, left: 0, top: 0 });
let suppressFabClick = false;
const personaForm = reactive({
  name: '小奇', personality: '', speakingStyle: '', background: '', examplePhrases: '',
  voiceProvider: 'deepseek', voiceId: 'stella', voiceSpeed: 1, voicePitch: 0,
});

const scenes: { value: AgentSceneMode; label: string; hint: string }[] = [
  { value: 'general', label: '默认', hint: '按你的听歌画像' },
  { value: 'focus', label: '专注', hint: '学习/工作时的安静' },
  { value: 'energy', label: '活力', hint: '热血、明亮、有节奏' },
  { value: 'relax', label: '放松', hint: '夜晚/独处的温柔' },
];

const welcomeQuickReplies = ['来点适合专注的', '来点热血的', '聊聊当前这首歌'];
let messageSeq = 0;

function newId() {
  messageSeq += 1;
  return messageSeq;
}

function welcomeText() {
  return `嗨，我是${activePersonaName.value || '小奇'}。告诉我你现在想听什么感觉，或让我围绕正在听的歌找点相似的。我只会从本地曲库里挑真实可播放的歌。`;
}

function welcomeMessage(): ChatMessage {
  return {
    id: newId(),
    role: 'assistant',
    content: welcomeText(),
    quickReplies: [...welcomeQuickReplies],
    welcome: true,
  };
}

const messages = ref<ChatMessage[]>([welcomeMessage()]);

function normalizeServerMessage(m: any): ChatMessage {
  return {
    id: Number(m?.id) || newId(),
    role: m?.role === 'user' ? 'user' : 'assistant',
    content: String(m?.content || ''),
    items: Array.isArray(m?.items) ? m.items.filter((it: any) => it?.song?.id != null) : [],
    quickReplies: Array.isArray(m?.quickReplies) ? m.quickReplies.filter((q: any) => typeof q === 'string' && q.trim()) : [],
    fallback: !!m?.fallback,
  };
}

async function refreshConversations() {
  const res: any = await getAgentConversations();
  if (res?.data?.code === 200 && res?.data?.data) {
    conversationList.value = Array.isArray(res.data.data.conversations) ? res.data.data.conversations : [];
  }
}

async function loadConversation(id: number) {
  sessionsOpen.value = false;
  try {
    const res: any = await getAgentMessages(id);
    if (res?.data?.code !== 200 || !res?.data?.data) throw new Error(res?.data?.message || '会话加载失败');
    const data = res.data.data;
    conversationId.value = data.conversation?.id ?? id;
    sceneMode.value = (data.conversation?.sceneMode === 'focus' || data.conversation?.sceneMode === 'energy' || data.conversation?.sceneMode === 'relax') ? data.conversation.sceneMode : 'general';
    const loaded = Array.isArray(data.messages) ? data.messages.map(normalizeServerMessage) : [];
    messages.value = loaded.length ? loaded : [welcomeMessage()];
    historyLoaded.value = true;
    scrollToBottom();
  } catch (e: any) {
    window.$message?.error(e?.message || '会话加载失败，请稍后重试');
  }
}

async function loadLatestConversation() {
  if (historyLoaded.value) return;
  historyLoaded.value = true;
  try {
    await refreshConversations();
    if (conversationList.value.length) await loadConversation(Number(conversationList.value[0].id));
  } catch {
    // 后端不可达时仍允许当前页面继续发送；不首次展示红色错误打断用户
  }
}

async function toggleSessions() {
  moreOpen.value = false;
  memoryOpen.value = false;
  personaOpen.value = false;
  sessionsOpen.value = !sessionsOpen.value;
  if (!sessionsOpen.value) return;
  sessionsLoading.value = true;
  try { await refreshConversations(); } catch { window.$message?.warning('会话列表加载失败'); }
  finally { sessionsLoading.value = false; }
}

const memoryKindLabel: Record<string, string> = { preference: '偏好', scene: '场景', artist: '歌手', dislike: '不喜欢', routine: '习惯' };

async function refreshMemories() {
  memoryLoading.value = true;
  try {
    const res: any = await getAgentMemories();
    if (res?.data?.code === 200 && res?.data?.data) memories.value = Array.isArray(res.data.data.memories) ? res.data.data.memories : [];
  } finally { memoryLoading.value = false; }
}

async function toggleMemories() {
  moreOpen.value = false;
  memoryOpen.value = !memoryOpen.value;
  sessionsOpen.value = false;
  personaOpen.value = false;
  if (!memoryOpen.value) return;
  try { await refreshMemories(); } catch { window.$message?.warning('记忆加载失败'); }
}

function guessMemoryKind(text: string): 'preference' | 'scene' | 'artist' | 'dislike' | 'routine' {
  if (text.includes('不喜欢') || text.includes('讨厌')) return 'dislike';
  if (text.includes('晚上') || text.includes('睡前') || text.includes('学习') || text.includes('下雨')) return 'scene';
  if (text.includes('歌手') || text.includes('喜欢听')) return 'artist';
  if (text.includes('平时') || text.includes('经常') || text.includes('总是')) return 'routine';
  return 'preference';
}

async function addMemory() {
  const content = memoryInput.value.trim();
  if (!content || memorySaving.value) return;
  memorySaving.value = true;
  try {
    const res: any = await createAgentMemory({ kind: guessMemoryKind(content), content, importance: 0.8 });
    if (res?.data?.code !== 200) throw new Error(res?.data?.message || '保存失败');
    memoryInput.value = '';
    await refreshMemories();
  } catch (e: any) { window.$message?.error(e?.message || '记忆保存失败'); }
  finally { memorySaving.value = false; }
}

async function removeMemory(item: any, event: Event) {
  event.stopPropagation();
  if (!item?.id) return;
  if (!window.confirm(`让${activePersonaName.value || '小奇'}忘记这条记忆？`)) return;
  try {
    const res: any = await deleteAgentMemory(item.id);
    if (res?.data?.code !== 200) throw new Error(res?.data?.message || '删除失败');
    await refreshMemories();
  } catch (e: any) { window.$message?.error(e?.message || '删除失败'); }
}

async function clearMemories() {
  if (!memories.value.length) return;
  if (!window.confirm(`清空${activePersonaName.value || '小奇'}记住的全部音乐偏好？`)) return;
  try {
    const res: any = await clearAgentMemories();
    if (res?.data?.code !== 200) throw new Error(res?.data?.message || '清空失败');
    await refreshMemories();
  } catch (e: any) { window.$message?.error(e?.message || '清空失败'); }
}

async function removeConversation(item: any, event: Event) {
  event.stopPropagation();
  if (!item?.id) return;
  if (!window.confirm(`删除会话「${item.title || '新的对话'}」？消息会从会话列表移除。`)) return;
  try {
    const res: any = await deleteAgentConversation(item.id);
    if (res?.data?.code !== 200) throw new Error(res?.data?.message || '删除失败');
    if (conversationId.value === item.id) {
      conversationId.value = null;
      messages.value = [welcomeMessage()];
      sceneMode.value = 'general';
    }
    await refreshConversations();
  } catch (e: any) {
    window.$message?.error(e?.message || '删除失败，请稍后重试');
  }
}

function fillPersonaForm(p: any | null) {
  editingPersonaId.value = p?.id ?? null;
  personaForm.name = p?.name || '新角色';
  personaForm.personality = p?.personality || '';
  personaForm.speakingStyle = p?.speakingStyle || '';
  personaForm.background = p?.background || '';
  personaForm.examplePhrases = p?.examplePhrases || '';
  personaForm.voiceProvider = p?.voiceProvider || 'deepseek';
  personaForm.voiceId = p?.voiceId || 'stella';
  personaForm.voiceSpeed = p?.voiceSpeed ?? 1;
  personaForm.voicePitch = p?.voicePitch ?? 0;
}

async function refreshPersonas() {
  personaLoading.value = true;
  try {
    const res: any = await getAgentPersonas();
    if (res?.data?.code === 200 && res?.data?.data) {
      personas.value = Array.isArray(res.data.data.personas) ? res.data.data.personas : [];
      activePersonaId.value = res.data.data.activeId ?? null;
      const active = personas.value.find((p) => p.id === activePersonaId.value);
      if (active?.name) activePersonaName.value = active.name;
      for (const message of messages.value) if (message.welcome) message.content = welcomeText();
      if (editingPersonaId.value == null && !personaOpen.value) fillPersonaForm(active || personas.value[0] || null);
    }
  } finally { personaLoading.value = false; }
}

function selectPersona(p: any) {
  fillPersonaForm(p);
}

function newPersona() {
  fillPersonaForm(null);
}

async function savePersona() {
  const payload = {
    name: personaForm.name.trim(),
    personality: personaForm.personality,
    speakingStyle: personaForm.speakingStyle,
    background: personaForm.background,
    examplePhrases: personaForm.examplePhrases,
    voiceProvider: personaForm.voiceProvider,
    voiceId: personaForm.voiceId,
    voiceSpeed: Number(personaForm.voiceSpeed) || 1,
    voicePitch: Number(personaForm.voicePitch) || 0,
  };
  if (!payload.name) { window.$message?.warning('角色名不能为空'); return; }
  if (personaSaving.value) return;
  personaSaving.value = true;
  try {
    const res: any = editingPersonaId.value
      ? await updateAgentPersona(editingPersonaId.value, payload)
      : await createAgentPersona(payload);
    if (res?.data?.code !== 200 || !res?.data?.data) throw new Error(res?.data?.message || '保存失败');
    editingPersonaId.value = res.data.data.id;
    await refreshPersonas();
    window.$message?.success('角色设置已保存');
  } catch (e: any) { window.$message?.error(e?.message || '角色保存失败'); }
  finally { personaSaving.value = false; }
}

async function activatePersona(id: number) {
  if (!id) return;
  try {
    const res: any = await activateAgentPersona(id);
    if (res?.data?.code !== 200) throw new Error(res?.data?.message || '切换失败');
    await refreshPersonas();
    fillPersonaForm(personas.value.find((p) => p.id === id) || null);
  } catch (e: any) { window.$message?.error(e?.message || '角色切换失败'); }
}

async function removePersona(p: any, event: Event) {
  event.stopPropagation();
  if (!p?.id) return;
  if (!window.confirm(`删除角色「${p.name}」？`)) return;
  try {
    const res: any = await deleteAgentPersona(p.id);
    if (res?.data?.code !== 200) throw new Error(res?.data?.message || '删除失败');
    await refreshPersonas();
    fillPersonaForm(personas.value[0] || null);
  } catch (e: any) { window.$message?.error(e?.message || '角色删除失败'); }
}

async function togglePersonas() {
  moreOpen.value = false;
  personaOpen.value = !personaOpen.value;
  sessionsOpen.value = false;
  memoryOpen.value = false;
  if (!personaOpen.value) return;
  try { await refreshPersonas(); fillPersonaForm(personas.value.find((p) => p.id === activePersonaId.value) || personas.value[0] || null); }
  catch { window.$message?.warning('角色配置加载失败'); }
}

function sessionTime(value: any) {
  if (!value) return '';
  return String(value).replace('T', ' ').slice(5, 16);
}

function scrollToBottom() {
  nextTick(() => {
    const el = listRef.value;
    if (!el) return;
    const stick = () => { if (listRef.value) listRef.value.scrollTop = listRef.value.scrollHeight; };
    stick();
    requestAnimationFrame(stick);
    window.setTimeout(stick, 120);
    window.setTimeout(stick, 350);
  });
}

function dockY(slot: DockSlot) {
  const bottomTop = Math.max(FAB_TOP_SAFE, viewport.h - FAB_BOTTOM_SAFE - FAB_SIZE);
  if (slot === 'top') return FAB_TOP_SAFE;
  if (slot === 'bottom') return bottomTop;
  return Math.max(FAB_TOP_SAFE, Math.min(bottomTop, Math.round((viewport.h - FAB_SIZE) / 2)));
}

const fabStyle = computed(() => {
  if (fabDrag.active) return { left: `${fabDrag.left}px`, top: `${fabDrag.top}px`, right: 'auto' };
  const top = `${dockY(dockSlot.value)}px`;
  return dockSide.value === 'left'
    ? { left: `${FAB_EDGE}px`, top, right: 'auto' }
    : { right: `${FAB_EDGE}px`, top, left: 'auto' };
});

function persistDock() {
  try { localStorage.setItem('aiCompanionDock', JSON.stringify({ side: dockSide.value, slot: dockSlot.value })); } catch { /* ignore */ }
}

function readDock() {
  try {
    const raw = JSON.parse(localStorage.getItem('aiCompanionDock') || 'null');
    if (raw && (raw.side === 'left' || raw.side === 'right')) dockSide.value = raw.side;
    if (raw && (raw.slot === 'top' || raw.slot === 'middle' || raw.slot === 'bottom')) dockSlot.value = raw.slot;
  } catch { /* ignore */ }
}

function clampFab(left: number, top: number) {
  const maxLeft = Math.max(FAB_EDGE, viewport.w - FAB_EDGE - FAB_SIZE);
  const maxTop = Math.max(FAB_TOP_SAFE, viewport.h - FAB_BOTTOM_SAFE - FAB_SIZE);
  return { left: Math.max(FAB_EDGE, Math.min(maxLeft, left)), top: Math.max(FAB_TOP_SAFE, Math.min(maxTop, top)) };
}

function onFabPointerDown(e: PointerEvent) {
  if (e.button !== 0) return;
  const el = e.currentTarget as HTMLElement;
  const rect = el.getBoundingClientRect();
  fabDrag.active = true;
  fabDrag.moved = false;
  fabDrag.pointerId = e.pointerId;
  fabDrag.startX = e.clientX;
  fabDrag.startY = e.clientY;
  fabDrag.startLeft = rect.left;
  fabDrag.startTop = rect.top;
  fabDrag.left = rect.left;
  fabDrag.top = rect.top;
  try { el.setPointerCapture?.(e.pointerId); } catch { /* ignore */ }
}

function onFabPointerMove(e: PointerEvent) {
  if (!fabDrag.active || e.pointerId !== fabDrag.pointerId) return;
  const dx = e.clientX - fabDrag.startX;
  const dy = e.clientY - fabDrag.startY;
  if (!fabDrag.moved && Math.abs(dx) + Math.abs(dy) < 5) return;
  fabDrag.moved = true;
  const p = clampFab(fabDrag.startLeft + dx, fabDrag.startTop + dy);
  fabDrag.left = p.left;
  fabDrag.top = p.top;
}

function onFabPointerUp(e: PointerEvent) {
  if (!fabDrag.active || e.pointerId !== fabDrag.pointerId) return;
  const moved = fabDrag.moved;
  const left = fabDrag.left;
  const top = fabDrag.top;
  fabDrag.active = false;
  if (!moved) return;
  suppressFabClick = true;
  window.setTimeout(() => { suppressFabClick = false; }, 120);
  dockSide.value = left + FAB_SIZE / 2 < viewport.w / 2 ? 'left' : 'right';
  dockSlot.value = top + FAB_SIZE / 2 < viewport.h * 0.34 ? 'top'
    : top + FAB_SIZE / 2 > viewport.h * 0.68 ? 'bottom' : 'middle';
  persistDock();
}

function onWindowResize() {
  viewport.w = window.innerWidth;
  viewport.h = window.innerHeight;
}

onMounted(() => {
  readDock();
  window.addEventListener('resize', onWindowResize);
});
onBeforeUnmount(() => window.removeEventListener('resize', onWindowResize));

function openPanel() {
  if (suppressFabClick) return;
  if (!mainStore.isLogin) {
    window.$message?.warning('登录后可以使用 AI 伴听');
    return;
  }
  open.value = true;
  moreOpen.value = false;
  void loadLatestConversation();
  void refreshPersonas().catch(() => {});
  scrollToBottom();
}

function startNewChat() {
  conversationId.value = null;
  messages.value = [welcomeMessage()];
  sceneMode.value = 'general';
  input.value = '';
  historyLoaded.value = true;
  sessionsOpen.value = false;
  memoryOpen.value = false;
  personaOpen.value = false;
  moreOpen.value = false;
  scrollToBottom();
}

function selectScene(mode: AgentSceneMode) {
  sceneMode.value = mode;
}

function moreAction(action: 'sessions' | 'memories' | 'personas' | 'new' | 'close') {
  moreOpen.value = false;
  if (action === 'sessions') void toggleSessions();
  else if (action === 'memories') void toggleMemories();
  else if (action === 'personas') void togglePersonas();
  else if (action === 'new') startNewChat();
  else if (action === 'close') open.value = false;
}

function historyOfChat(): { role: 'user' | 'assistant'; content: string }[] {
  return messages.value
    .filter((m) => !m.loading && !m.welcome && m.content)
    .slice(-6)
    .map((m) => ({ role: m.role, content: m.content.slice(0, 1000) }));
}

function onAiKeydown(e: KeyboardEvent) {
  if (e.key !== 'Enter' || e.shiftKey || e.isComposing) return;
  e.preventDefault();
  void send();
}

function useQuick(text: string) {
  if (sending.value) return;
  input.value = text;
  void send();
}

async function send(preset?: string) {
  const text = (preset ?? input.value).trim();
  if (!text || sending.value) return;
  if (!mainStore.isLogin) {
    window.$message?.warning('登录后可以使用 AI 伴听');
    return;
  }
  const history = historyOfChat();
  const userMessage: ChatMessage = { id: newId(), role: 'user', content: text };
  const pending: ChatMessage = {
    id: newId(),
    role: 'assistant',
    content: '',
    items: [],
    quickReplies: [],
    loading: true,
  };
  messages.value.push(userMessage, pending);
  input.value = '';
  sending.value = true;
  scrollToBottom();
  try {
    const res: any = await chatAgent({
      conversationId: conversationId.value,
      message: text,
      currentSongId: mainStore.currentPlaySong?.id ?? null,
      sceneMode: sceneMode.value,
      history,
    });
    if (res?.data?.code !== 200 || !res?.data?.data) {
      throw new Error(res?.data?.message || 'AI 伴听返回异常');
    }
    const data = res.data.data;
    if (data.conversationId) conversationId.value = Number(data.conversationId);
    historyLoaded.value = true;
    pending.content = String(data.reply || '').trim() || '我暂时没有找到合适的歌，可以换个说法再试试。';
    pending.items = Array.isArray(data.items) ? data.items.filter((it: any) => it?.song?.id != null) : [];
    pending.quickReplies = Array.isArray(data.quickReplies) ? data.quickReplies.filter((q: any) => typeof q === 'string' && q.trim()) : [];
    pending.fallback = !!data.fallback;
    pending.loading = false;
  } catch (error: any) {
    pending.content = 'AI 伴听暂时没有响应。可以稍后再试，或直接去猜你喜欢/每日推荐里听歌。';
    pending.items = [];
    pending.quickReplies = ['换一批', '来点安静的'];
    pending.fallback = true;
    pending.loading = false;
  } finally {
    sending.value = false;
    scrollToBottom();
  }
}

function songsOf(message: ChatMessage) {
  return (message.items || [])
    .filter((it) => it?.song?.id != null)
    .map((it) => mainStore.mapSongListAddLike([adaptRecommendSong(it.song, it.reason || '')])[0])
    .filter(Boolean);
}

async function playMessage(message: ChatMessage, index = 0) {
  const songs = songsOf(message);
  if (!songs.length || !songs[index]) return;
  try {
    await mainStore.initPlayList(songs, index, `ai-companion-${message.id}`);
  } catch {
    window.$message?.error('播放队列启动失败，请稍后重试');
  }
}

function coverOf(song: any) {
  return song?.al?.picUrl || song?.coverUrl || '';
}
</script>

<template>
  <template v-if="mainStore.isLogin">
    <button
      v-if="!open"
      type="button"
      class="ai-fab"
      :class="{ dragging: fabDrag.active }"
      :style="fabStyle"
      aria-label="打开 AI 伴听"
      title="打开 AI 伴听"
      @pointerdown="onFabPointerDown"
      @pointermove="onFabPointerMove"
      @pointerup="onFabPointerUp"
      @pointercancel="onFabPointerUp"
      @click="openPanel"
    >
      <span class="ai-fab-orb">{{ activePersonaName.slice(0, 1) || '奇' }}</span>
      <span class="ai-fab-dot"></span>
    </button>

    <section v-if="open" class="ai-panel" :class="{ 'is-dark': mainStore.isDark, 'dock-left': dockSide === 'left', 'has-drawer': sessionsOpen || memoryOpen || personaOpen }" aria-label="AI 伴听面板">
      <header class="ai-head">
        <div class="ai-avatar">{{ activePersonaName.slice(0, 1) || '奇' }}</div>
        <div class="ai-heading">
          <div class="ai-title">{{ activePersonaName || '小奇' }} <span class="ai-tag">AI 伴听</span></div>
          <div class="ai-subtitle">从本地曲库里，陪你想听什么</div>
        </div>
        <button type="button" class="icon-btn ai-more-btn" title="更多" aria-label="更多" :aria-expanded="moreOpen" @click="moreOpen = !moreOpen">⋯</button>
      </header>

      <div v-if="moreOpen" class="ai-more-layer">
        <button type="button" class="ai-more-backdrop" aria-label="关闭更多菜单" @click="moreOpen = false"></button>
        <div class="ai-more-menu" role="menu">
          <button type="button" class="ai-more-item" role="menuitem" title="会话列表" @click="moreAction('sessions')"><span class="ai-more-icon">☰</span><span>会话记录</span></button>
<button type="button" class="ai-more-item" role="menuitem" title="小奇记忆" @click="moreAction('memories')"><span class="ai-more-icon">✎</span><span>{{ activePersonaName || '小奇' }}记忆</span></button>
          <button type="button" class="ai-more-item" role="menuitem" title="人设设置" @click="moreAction('personas')"><span class="ai-more-icon">☻</span><span>角色设置</span></button>
          <span class="ai-more-divider"></span>
          <button type="button" class="ai-more-item" role="menuitem" title="开始新对话" @click="moreAction('new')"><span class="ai-more-icon">↻</span><span>开始新对话</span></button>
          <button type="button" class="ai-more-item" role="menuitem" title="收起 AI 伴听" @click="moreAction('close')"><span class="ai-more-icon">×</span><span>收起面板</span></button>
        </div>
      </div>

      <div v-if="sessionsOpen" class="session-drawer">
        <div class="session-head">
          <span>会话记录</span>
          <div class="session-head-actions">
            <button type="button" class="session-new" @click="startNewChat">＋ 新对话</button>
            <button type="button" class="session-close" title="关闭会话列表" @click="sessionsOpen = false">关闭</button>
          </div>
        </div>
        <p v-if="sessionsLoading" class="session-empty">正在加载…</p>
        <p v-else-if="!conversationList.length" class="session-empty">还没有历史会话。说一句话就会自动保存。</p>
        <button
          v-for="item in conversationList"
          :key="item.id"
          type="button"
          class="session-item"
          :class="{ active: conversationId === item.id }"
          @click="loadConversation(item.id)"
        >
          <span class="session-copy">
            <span class="session-title">{{ item.title || '新的对话' }}</span>
            <span class="session-meta">{{ sessionTime(item.lastMessageAt || item.createdAt) }} · {{ item.messageCount || 0 }} 条</span>
          </span>
          <span class="session-del" title="删除会话" @click="removeConversation(item, $event)">×</span>
        </button>
      </div>

      <div v-if="memoryOpen" class="session-drawer memory-drawer">
        <div class="session-head">
          <span>{{ activePersonaName || '小奇' }}记得的音乐偏好</span>
          <button type="button" class="session-new" @click="memoryOpen = false">关闭</button>
        </div>
        <p class="memory-hint">只记住你明确说过的音乐偏好；可随时删除或清空。</p>
        <div class="memory-add">
          <input v-model="memoryInput" maxlength="500" placeholder="例如：我晚上喜欢安静的纯音乐" @keydown.enter.prevent="addMemory" />
          <button type="button" :disabled="memorySaving || !memoryInput.trim()" @click="addMemory">＋ 记住</button>
        </div>
        <p v-if="memoryLoading" class="session-empty">正在加载…</p>
        <p v-else-if="!memories.length" class="session-empty">还没有记忆。可以手动添加，或对{{ activePersonaName || '小奇' }}说“我晚上喜欢轻音乐”之类的话。</p>
        <div v-for="mem in memories" :key="mem.id" class="memory-item">
          <span class="memory-kind">{{ memoryKindLabel[mem.kind] || mem.kind }}</span>
          <span class="memory-content">{{ mem.content }}</span>
          <button type="button" class="memory-del" title="删除记忆" @click="removeMemory(mem, $event)">×</button>
        </div>
        <button v-if="memories.length" type="button" class="memory-clear" @click="clearMemories">清空全部记忆</button>
      </div>

      <div v-if="personaOpen" class="session-drawer persona-drawer">
        <div class="session-head">
          <span>角色设置</span>
          <div class="session-head-actions">
            <button type="button" class="session-new" @click="newPersona">＋ 新角色</button>
            <button type="button" class="session-close" title="关闭角色设置并返回聊天" @click="personaOpen = false">关闭</button>
          </div>
        </div>
        <div class="persona-tabs">
          <button
            v-for="p in personas"
            :key="p.id"
            type="button"
            class="persona-tab"
            :class="{ active: editingPersonaId === p.id, current: p.id === activePersonaId }"
            @click="selectPersona(p)"
          >{{ p.name }}<i v-if="p.id === activePersonaId">当前</i></button>
        </div>
        <p v-if="personaLoading" class="session-empty">正在加载…</p>
        <template v-else>
          <label class="persona-field"><span>角色名</span><input v-model="personaForm.name" maxlength="40" /></label>
          <label class="persona-field"><span>性格描述</span><textarea v-model="personaForm.personality" rows="2" maxlength="1000" placeholder="温柔、耐心、懂音乐…" /></label>
          <label class="persona-field"><span>说话语气 / 风格</span><textarea v-model="personaForm.speakingStyle" rows="2" maxlength="1000" placeholder="口语化、简洁、不说教…" /></label>
          <label class="persona-field"><span>身份 / 背景</span><textarea v-model="personaForm.background" rows="2" maxlength="1000" /></label>
          <label class="persona-field"><span>口头禅 / 示例</span><input v-model="personaForm.examplePhrases" maxlength="1000" /></label>
          <div class="persona-voice-row">
            <label class="persona-field"><span>音色（DeepSeek: stella / tide）</span><input v-model="personaForm.voiceId" maxlength="80" placeholder="stella" /></label>
            <label class="persona-field small"><span>语速</span><input v-model.number="personaForm.voiceSpeed" type="number" min="0.5" max="2" step="0.1" /></label>
            <label class="persona-field small"><span>音高</span><input v-model.number="personaForm.voicePitch" type="number" min="-12" max="12" /></label>
          </div>
          <p class="memory-hint">自定义二次元音色/TTS 接入后生效；DeepSeek 官方目前仅 stella / tide，不支持音高/语速，请勿把占位配置当已生效。</p>
          <div class="persona-actions">
            <button v-if="editingPersonaId && editingPersonaId !== activePersonaId" type="button" class="persona-activate" @click="activatePersona(editingPersonaId)">设为当前角色</button>
            <button type="button" class="persona-save" :disabled="personaSaving" @click="savePersona">{{ personaSaving ? '保存中…' : (editingPersonaId ? '保存修改' : '创建角色') }}</button>
            <button v-if="editingPersonaId" type="button" class="persona-delete" @click="removePersona(personas.find((p) => p.id === editingPersonaId) || {}, $event)">删除</button>
          </div>
        </template>
      </div>

      <div class="scene-row">
        <button
          v-for="scene in scenes"
          :key="scene.value"
          type="button"
          class="scene-chip"
          :class="{ active: sceneMode === scene.value }"
          :title="scene.hint"
          @click="selectScene(scene.value)"
        >
          {{ scene.label }}
        </button>
        <span class="scene-hint">{{ scenes.find((s) => s.value === sceneMode)?.hint }}</span>
      </div>

      <div class="now-playing" :class="{ empty: !mainStore.currentPlaySong }">
        <template v-if="mainStore.currentPlaySong">
          <load-img
            class-name="now-cover"
            loading-height="36px"
            :src="mainStore.currentPlaySong.al?.picUrl || mainStore.currentPlaySong.coverUrl || ''"
            :show-message="false"
          />
          <div class="now-copy">
            <span class="now-label">正在听</span>
            <span class="now-name">{{ mainStore.currentPlaySong.name }}</span>
          </div>
          <span class="now-badge">{{ sceneMode === 'general' ? '默认' : scenes.find((s) => s.value === sceneMode)?.label }}</span>
        </template>
        <template v-else>
          <span class="now-cover now-cover-placeholder"></span>
          <div class="now-copy">
            <span class="now-label">正在听</span>
            <span class="now-empty">还没有在播放的歌曲，也可以直接告诉我你的口味。</span>
          </div>
          <span class="now-badge">{{ sceneMode === 'general' ? '默认' : scenes.find((s) => s.value === sceneMode)?.label }}</span>
        </template>
      </div>

      <div ref="listRef" class="ai-messages">
        <template v-for="message in messages" :key="message.id">
          <div v-if="message.role === 'user'" class="msg-row user-row">
            <div class="bubble user-bubble">{{ message.content }}</div>
          </div>
          <div v-else class="msg-row ai-row">
            <div class="mini-avatar">{{ activePersonaName.slice(0, 1) || '奇' }}</div>
            <div class="bubble ai-bubble">
              <p v-if="message.loading" class="ai-loading"><span></span><span></span><span></span><i>{{ activePersonaName || '小奇' }}正在想…</i></p>
              <p v-else class="ai-text">{{ message.content }}</p>

              <template v-if="!message.loading && message.items?.length">
                <div class="ai-songs">
                  <button
                    v-for="(item, index) in message.items"
                    :key="`${message.id}-${item.song?.id || index}`"
                    type="button"
                    class="ai-song"
                    :title="`播放《${item.song?.title || '未知歌曲'}》`"
                    @click="playMessage(message, index)"
                  >
                    <load-img
                      class-name="song-cover"
                      loading-height="40px"
                      :src="coverOf(item.song)"
                      :show-message="false"
                    />
                    <span class="song-copy">
                      <span class="song-name">{{ item.song?.title || '未知歌曲' }}</span>
                      <span class="song-artist">{{ item.song?.artist || '未知歌手' }}</span>
                      <span v-if="item.reason" class="song-reason">{{ item.reason }}</span>
                    </span>
                    <span class="song-play">▶</span>
                  </button>
                </div>
                <button type="button" class="play-all-btn" @click="playMessage(message, 0)">▶ 播放这组歌曲</button>
              </template>

              <div v-if="!message.loading && message.quickReplies?.length" class="quick-row">
                <button
                  v-for="q in message.quickReplies"
                  :key="q"
                  type="button"
                  class="quick-chip"
                  :disabled="sending"
                  @click="useQuick(q)"
                >
                  {{ q }}
                </button>
              </div>
              <div v-if="!message.loading && message.fallback" class="fallback-note">本次使用本地规则推荐</div>
            </div>
          </div>
        </template>
      </div>

      <footer class="ai-composer">
        <div class="ai-composer-row">
          <textarea
            v-model="input"
            class="ai-input"
            rows="1"
            maxlength="500"
            placeholder="例如：想听适合夜晚独处的日语歌…"
            :aria-label="`告诉${activePersonaName || '小奇'}你想听什么`"
            @keydown="onAiKeydown"
          />
          <button type="button" class="ai-send" :disabled="sending || !input.trim()" title="发送" aria-label="发送消息" @click="send()">
            {{ sending ? '…' : '发送' }}
          </button>
        </div>
        <p class="ai-footnote">只从本地曲库候选里选歌 · 不读取音频 · 不编造歌词</p>
      </footer>
    </section>
  </template>
</template>

<style scoped lang="scss">
.ai-fab {
  position: fixed;
  right: 14px;
  top: 50%;
  z-index: 1100;
  display: grid;
  place-items: center;
  width: 52px;
  height: 52px;
  padding: 0;
  border: 2px solid rgba(255, 255, 255, .22);
  border-radius: 50%;
  color: #fff;
  background: linear-gradient(135deg, #3c7df2, #7d5fea 55%, #c55de8);
  box-shadow: 0 10px 28px rgba(70, 92, 218, .32);
  font-size: 19px;
  font-weight: 650;
  cursor: grab;
  touch-action: none;
  transition: transform .16s ease, box-shadow .16s ease;
}
.ai-fab:hover { transform: translateY(-2px); box-shadow: 0 14px 32px rgba(70, 92, 218, .4); }
.ai-fab.dragging { cursor: grabbing; transition: none; }
.ai-fab-orb { display: grid; place-items: center; width: 100%; height: 100%; border-radius: 50%; font-size: 19px; font-weight: 700; }
.ai-fab-dot { position: absolute; right: 2px; top: 2px; width: 10px; height: 10px; border-radius: 50%; background: #22c55e; border: 2px solid #fff; box-sizing: border-box; }
.ai-panel {
  position: fixed;
  right: 18px;
  top: 76px;
  max-height: min(680px, calc(100vh - 181px));
  z-index: 1300;
  width: min(388px, calc(100vw - 24px));
  display: flex;
  flex-direction: column;
  overflow: hidden;
  color: #1e2734;
  background: rgba(255, 255, 255, .95);
  border: 1px solid rgba(150, 174, 220, .35);
  border-radius: 22px;
  box-shadow: 0 22px 60px rgba(25, 50, 95, .22);
  backdrop-filter: blur(18px);
}
.ai-panel.dock-left { right: auto; left: 18px; }
.ai-panel.has-drawer { min-height: min(620px, calc(100vh - 181px)); }
.ai-panel.is-dark { color: #e9eef8; background: rgba(27, 31, 43, .96); border-color: rgba(130, 155, 205, .25); box-shadow: 0 22px 60px rgba(0,0,0,.45); }
.ai-head { display: flex; align-items: center; gap: 10px; padding: 16px 14px 10px 16px; }
.ai-avatar { flex: none; display: grid; place-items: center; width: 38px; height: 38px; border-radius: 12px; color: #fff; font-size: 16px; font-weight: 700; background: linear-gradient(135deg, #3c7df2, #9b62eb); box-shadow: 0 7px 16px rgba(89, 93, 226, .28); }
.ai-heading { flex: 1; min-width: 0; }
.ai-title { display: flex; align-items: center; gap: 8px; font-size: 16px; font-weight: 700; }
.ai-tag { padding: 2px 7px; border-radius: 999px; font-size: 12px; font-weight: 600; color: var(--primary, #18a058); background: color-mix(in srgb, var(--primary, #18a058) 12%, transparent); }
.ai-subtitle { position: relative; margin-top: 3px; padding-left: 11px; font-size: 12px; color: #6b7280; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.ai-panel.is-dark .ai-subtitle { color: #8a93a6; }
.ai-subtitle::before { content: ''; position: absolute; left: 0; top: 50%; width: 6px; height: 6px; margin-top: -3px; border-radius: 50%; background: #22c55e; box-shadow: 0 0 0 2px rgba(34,197,94,.12); }
.icon-btn.ai-more-btn { width: 32px; height: 32px; border-radius: 8px; font-size: 18px; letter-spacing: 1px; opacity: .8; }
.ai-more-layer { position: absolute; inset: 0; z-index: 30; pointer-events: none; }
.ai-more-backdrop { position: absolute; inset: 0; z-index: 0; border: 0; background: transparent; pointer-events: auto; cursor: default; }
.ai-more-menu { position: absolute; top: 66px; right: 12px; z-index: 1; width: 200px; display: flex; flex-direction: column; gap: 0; padding: 4px; border: 1px solid rgba(128,128,128,.2); border-radius: 12px; background: rgba(255,255,255,.98); box-shadow: 0 4px 12px rgba(16,24,40,.10); pointer-events: auto; }
.ai-panel.is-dark .ai-more-menu { background: rgba(30,35,49,.98); border-color: rgba(130,155,205,.25); box-shadow: 0 12px 32px rgba(0,0,0,.35); }
.ai-more-item { display: flex; align-items: center; gap: 12px; width: 100%; padding: 8px 12px; border: 0; border-radius: 8px; color: inherit; background: transparent; font: inherit; font-size: 13px; text-align: left; cursor: pointer; }
.ai-more-item:hover { background: rgba(128,128,128,.11); }
.ai-more-icon { width: 18px; text-align: center; font-size: 15px; opacity: .7; }
.ai-more-divider { display: block; height: 1px; margin: 4px 0; background: rgba(128,128,128,.16); }
.session-drawer { position: absolute; z-index: 20; top: 62px; left: 12px; right: 12px; max-height: calc(100% - 170px); overflow-y: auto; padding: 10px; border: 1px solid rgba(128,128,128,.2); border-radius: 14px; background: inherit; box-shadow: 0 10px 30px rgba(0,0,0,.2); backdrop-filter: blur(22px); }
.ai-panel:not(.is-dark) .session-drawer { background: rgba(255,255,255,.98); }
.session-head { display: flex; align-items: center; justify-content: space-between; padding: 2px 3px 8px; font-size: 12px; font-weight: 650; }
.session-head-actions { display: flex; align-items: center; gap: 4px; }
.session-close { padding: 4px 7px; border: 0; border-radius: 7px; color: inherit; background: transparent; font: inherit; font-size: 11px; font-weight: 500; opacity: .55; cursor: pointer; }
.session-close:hover { opacity: 1; background: rgba(128,128,128,.1); }
.session-new { padding: 4px 9px; border: 0; border-radius: 999px; color: var(--primary, #18a058); background: color-mix(in srgb, var(--primary, #18a058) 12%, transparent); font-size: 11px; cursor: pointer; }
.session-empty { margin: 8px 3px; font-size: 12px; opacity: .5; line-height: 1.6; }
.session-item { display: flex; align-items: center; gap: 6px; width: 100%; padding: 8px 6px; border: 0; border-radius: 9px; color: inherit; background: transparent; text-align: left; cursor: pointer; }
.session-item:hover, .session-item.active { background: rgba(128,128,128,.11); }
.session-copy { display: flex; flex-direction: column; flex: 1; min-width: 0; }
.session-title { font-size: 12px; font-weight: 600; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.session-meta { margin-top: 2px; font-size: 10px; opacity: .45; }
.session-del { flex: none; width: 22px; height: 22px; border-radius: 50%; display: grid; place-items: center; font-size: 15px; opacity: .4; }
.session-del:hover { opacity: 1; background: rgba(240,90,90,.15); color: #d85858; }
.memory-drawer { max-height: calc(100% - 150px); }
.memory-hint { margin: 0 3px 8px; font-size: 11px; opacity: .5; line-height: 1.5; }
.memory-add { display: flex; gap: 6px; margin-bottom: 8px; }
.memory-add input { flex: 1; min-width: 0; padding: 7px 8px; border: 1px solid rgba(128,128,128,.22); border-radius: 8px; color: inherit; background: rgba(128,128,128,.06); font: inherit; font-size: 12px; outline: none; }
.memory-add input:focus { border-color: var(--primary, #18a058); }
.memory-add button { flex: none; padding: 6px 10px; border: 0; border-radius: 8px; color: #fff; background: var(--primary, #18a058); font-size: 11px; cursor: pointer; }
.memory-add button:disabled { opacity: .4; cursor: default; }
.memory-item { display: flex; align-items: flex-start; gap: 6px; padding: 7px 3px; border-top: 1px solid rgba(128,128,128,.12); }
.memory-kind { flex: none; margin-top: 1px; padding: 2px 6px; border-radius: 999px; font-size: 10px; color: var(--primary, #18a058); background: color-mix(in srgb, var(--primary, #18a058) 11%, transparent); }
.memory-content { flex: 1; min-width: 0; font-size: 12px; line-height: 1.5; overflow-wrap: anywhere; }
.memory-del { flex: none; width: 22px; height: 22px; border: 0; border-radius: 50%; color: inherit; background: transparent; font-size: 15px; opacity: .4; cursor: pointer; }
.memory-del:hover { opacity: 1; background: rgba(240,90,90,.15); color: #d85858; }
.memory-clear { display: block; margin: 9px auto 0; padding: 4px 10px; border: 0; border-radius: 999px; color: #d85858; background: transparent; font-size: 11px; cursor: pointer; opacity: .7; }
.memory-clear:hover { opacity: 1; background: rgba(240,90,90,.1); }
.persona-drawer { max-height: calc(100% - 140px); }
.persona-tabs { display: flex; flex-wrap: wrap; gap: 5px; margin: 2px 3px 8px; }
.persona-tab { padding: 4px 9px; border: 1px solid rgba(128,128,128,.18); border-radius: 999px; color: inherit; background: transparent; font-size: 11px; cursor: pointer; }
.persona-tab.active { border-color: var(--primary, #18a058); color: var(--primary, #18a058); background: color-mix(in srgb, var(--primary, #18a058) 10%, transparent); }
.persona-tab i { margin-left: 4px; font-style: normal; font-size: 9px; opacity: .65; }
.persona-field { display: flex; flex-direction: column; gap: 3px; margin-bottom: 7px; font-size: 11px; opacity: .9; }
.persona-field > span { opacity: .55; font-size: 10px; }
.persona-field input, .persona-field textarea { box-sizing: border-box; width: 100%; padding: 6px 8px; border: 1px solid rgba(128,128,128,.22); border-radius: 8px; color: inherit; background: rgba(128,128,128,.06); font: inherit; font-size: 12px; line-height: 1.45; outline: none; resize: vertical; }
.persona-field input:focus, .persona-field textarea:focus { border-color: var(--primary, #18a058); }
.persona-voice-row { display: flex; gap: 6px; }
.persona-voice-row .persona-field { flex: 1; min-width: 0; }
.persona-voice-row .persona-field.small { flex: 0 0 60px; }
.persona-actions { display: flex; align-items: center; flex-wrap: wrap; gap: 6px; margin-top: 7px; }
.persona-actions button { padding: 5px 10px; border: 1px solid rgba(128,128,128,.22); border-radius: 8px; color: inherit; background: transparent; font-size: 11px; cursor: pointer; }
.persona-actions .persona-save, .persona-actions .persona-activate { color: #fff; border-color: transparent; background: var(--primary, #18a058); }
.persona-actions .persona-delete { margin-left: auto; color: #d85858; }
.persona-actions button:disabled { opacity: .45; cursor: default; }
.icon-btn { flex: none; width: 28px; height: 28px; border: 0; border-radius: 50%; color: inherit; background: rgba(128,128,128,.1); font-size: 18px; line-height: 1; cursor: pointer; opacity: .65; }
.icon-btn:hover { opacity: 1; background: rgba(128,128,128,.18); }
.close-btn { font-size: 22px; }
.scene-row { display: flex; align-items: center; flex-wrap: wrap; gap: 6px; padding: 0 16px 10px 16px; }
.scene-chip { padding: 5px 11px; border: 1px solid transparent; border-radius: 999px; color: inherit; background: rgba(128,128,128,.1); font-size: 12px; cursor: pointer; transition: all .15s ease; }
.scene-chip.active { color: var(--primary, #18a058); border-color: color-mix(in srgb, var(--primary, #18a058) 35%, transparent); background: color-mix(in srgb, var(--primary, #18a058) 12%, transparent); font-weight: 650; }
.scene-hint { margin-left: 2px; font-size: 11px; opacity: .45; white-space: nowrap; }
.now-playing { display: flex; align-items: center; gap: 9px; min-height: 50px; margin: 0 16px 9px; padding: 8px 10px; border-radius: 13px; background: rgba(128,128,128,.08); }
.now-playing.empty { min-height: 50px; }
.now-cover { width: 36px; height: 36px; border-radius: 8px; overflow: hidden; flex: none; }
.now-cover-placeholder { display: block; background: linear-gradient(135deg, #3c7df2, #9b62eb); opacity: .85; }
.now-copy { display: flex; flex-direction: column; min-width: 0; flex: 1; line-height: 1.35; }
.now-label { flex: none; font-size: 10px; letter-spacing: .05em; opacity: .5; }
.now-name { font-size: 12px; font-weight: 600; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.now-empty { font-size: 12px; opacity: .55; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.now-badge { flex: none; padding: 3px 8px; border-radius: 999px; font-size: 10px; color: var(--primary, #18a058); background: color-mix(in srgb, var(--primary, #18a058) 10%, transparent); }
.ai-messages { flex: 1 1 auto; min-height: 0; overflow-y: auto; padding: 1px 14px 8px 14px; }
.msg-row { display: flex; align-items: flex-start; gap: 7px; margin-bottom: 10px; }
.user-row { justify-content: flex-end; }
.mini-avatar { flex: none; display: grid; place-items: center; width: 24px; height: 24px; margin-top: 2px; border-radius: 8px; color: #fff; background: linear-gradient(135deg, #3c7df2, #9b62eb); font-size: 12px; font-weight: 700; }
.bubble { max-width: calc(100% - 34px); padding: 9px 12px; border-radius: 14px; font-size: 13px; line-height: 1.6; overflow-wrap: anywhere; }
.user-bubble { color: #fff; background: linear-gradient(135deg, #527ff0, #7260e4); border-top-right-radius: 4px; }
.ai-bubble { background: rgba(128,128,128,.06); border-top-left-radius: 4px; }
.is-dark .ai-bubble { background: rgba(255,255,255,.075); }
.ai-text { margin: 0; white-space: pre-wrap; }
.ai-loading { display: flex; align-items: center; gap: 3px; margin: 1px 0; font-style: normal; opacity: .6; }
.ai-loading span { width: 5px; height: 5px; border-radius: 50%; background: currentColor; animation: aiDot 1.1s infinite ease-in-out; }
.ai-loading span:nth-child(2) { animation-delay: .15s; }
.ai-loading span:nth-child(3) { animation-delay: .3s; }
.ai-loading i { margin-left: 5px; font-size: 12px; font-style: normal; }
@keyframes aiDot { 0%, 80%, 100% { opacity: .25; transform: translateY(0); } 40% { opacity: 1; transform: translateY(-2px); } }
.ai-songs { display: flex; flex-direction: column; gap: 5px; margin-top: 9px; }
.ai-song { display: flex; align-items: center; gap: 8px; width: 100%; padding: 6px 7px; border: 1px solid rgba(128,128,128,.12); border-radius: 10px; color: inherit; text-align: left; background: rgba(255,255,255,.55); cursor: pointer; transition: background .15s ease, transform .15s ease; }
.ai-song:hover { background: rgba(128,128,128,.13); transform: translateX(1px); }
.is-dark .ai-song { background: rgba(255,255,255,.055); }
.is-dark .ai-song:hover { background: rgba(255,255,255,.11); }
.song-cover { flex: none; width: 40px; height: 40px; border-radius: 7px; overflow: hidden; }
.song-copy { display: flex; flex-direction: column; flex: 1; min-width: 0; line-height: 1.35; }
.song-name { font-size: 12px; font-weight: 650; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.song-artist { font-size: 11px; opacity: .55; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.song-reason { margin-top: 2px; font-size: 10px; opacity: .5; display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical; overflow: hidden; }
.song-play { flex: none; width: 23px; height: 23px; display: grid; place-items: center; border-radius: 50%; color: #fff; background: color-mix(in srgb, var(--primary, #18a058) 82%, black); font-size: 9px; }
.play-all-btn { margin-top: 8px; padding: 5px 11px; border: 0; border-radius: 999px; color: var(--primary, #18a058); background: color-mix(in srgb, var(--primary, #18a058) 11%, transparent); font-size: 11px; font-weight: 650; cursor: pointer; }
.play-all-btn:hover { background: color-mix(in srgb, var(--primary, #18a058) 18%, transparent); }
.quick-row { display: flex; flex-wrap: wrap; gap: 5px; margin-top: 8px; }
.quick-chip { padding: 4px 9px; border: 1px solid rgba(128,128,128,.18); border-radius: 999px; color: inherit; background: transparent; font-size: 11px; cursor: pointer; opacity: .8; }
.quick-chip:hover { opacity: 1; border-color: var(--primary, #18a058); color: var(--primary, #18a058); }
.quick-chip:disabled { opacity: .4; cursor: default; }
.fallback-note { margin-top: 6px; font-size: 10px; opacity: .4; }
.ai-composer { flex: none; padding: 10px 14px 10px; border-top: 1px solid rgba(128,128,128,.12); }
.ai-composer-row { display: flex; align-items: flex-end; gap: 8px; }
.ai-input { display: block; flex: 1; min-width: 0; width: 100%; box-sizing: border-box; resize: none; padding: 8px 12px; border: 1px solid rgba(128,128,128,.2); border-radius: 12px; color: inherit; background: rgba(128,128,128,.06); font: inherit; font-size: 13px; line-height: 1.45; outline: none; }
.ai-input:focus { border-color: color-mix(in srgb, var(--primary, #18a058) 55%, transparent); }
.ai-send { flex: none; min-width: 58px; height: 36px; padding: 0 15px; display: grid; place-items: center; border: 0; border-radius: 999px; color: #fff; background: var(--primary, #18a058); font-size: 12px; font-weight: 650; cursor: pointer; }
.ai-send:disabled { opacity: .38; cursor: default; }
.ai-footnote { margin: 8px 0 0; font-size: 10px; opacity: .48; }
@media (max-width: 720px) {
  .ai-panel { right: 8px; top: 8px; max-height: min(680px, calc(100vh - 96px)); width: calc(100vw - 16px); border-radius: 18px; }
  .ai-panel.dock-left { right: auto; left: 8px; }
  .ai-panel.has-drawer { min-height: min(620px, calc(100vh - 96px)); }
}
</style>
