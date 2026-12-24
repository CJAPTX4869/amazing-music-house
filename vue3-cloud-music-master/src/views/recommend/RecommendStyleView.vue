<script setup lang="ts">
import { computed, onMounted, ref } from 'vue';
import { useRouter } from 'vue-router';
import { getRecommendStyle, type RecommendStyleFilters } from '@/service/recommend';
import { adaptRecommendItems } from '@/utils/recommend-song';
import { useMainStore } from '@/stores/main';
import LoadImg from '@/components/Base/LoadImg.vue';
import HeartIcon from '@/components/common/HeartIcon.vue';
import ArtistLinks from '@/components/common/ArtistLinks.vue';
import { NIcon } from 'naive-ui';
import { ChevronDownOutline } from '@vicons/ionicons5';

const DIMENSIONS = [
  { key: 'style', label: '曲风' },
  { key: 'emotion', label: '情绪' },
  { key: 'scene', label: '场景' },
  { key: 'language_group', label: '语种' },
  { key: 'theme', label: '主题' }
] as const;
type DimKey = (typeof DIMENSIONS)[number]['key'];
type FilterMap = Record<DimKey, string[]>;

const router = useRouter();
const mainStore = useMainStore();

const emptyFilters = (): FilterMap => ({ style: [], emotion: [], scene: [], language_group: [], theme: [] });
const cloneFilters = (source: FilterMap): FilterMap => ({
  style: [...source.style],
  emotion: [...source.emotion],
  scene: [...source.scene],
  language_group: [...source.language_group],
  theme: [...source.theme]
});

const loading = ref(false);
const error = ref(false);
const list = ref<any[]>([]);
const topTags = ref<string[]>([]);
const options = ref<Partial<Record<DimKey, string[]>>>({});
const selected = ref<FilterMap>(emptyFilters());
const draft = ref<FilterMap>(emptyFilters());
const showFilter = ref(false);
const activeTab = ref<DimKey>('style');
const playBusy = ref(false);
let requestSeq = 0;

const selectedList = computed(() =>
  DIMENSIONS.flatMap((dim) => selected.value[dim.key].map((tag) => ({ dim: dim.key, tag })))
);
const draftCount = computed(() => DIMENSIONS.reduce((sum, dim) => sum + draft.value[dim.key].length, 0));
const triggerLabel = computed(() => {
  const items = selectedList.value;
  if (!items.length) return '全部';
  if (items.length === 1) return items[0].tag;
  return `${items[0].tag} 等 ${items.length} 项`;
});

function normalizeFromPayload(raw: any): FilterMap {
  const out = emptyFilters();
  for (const dim of DIMENSIONS) {
    const arr = raw?.[dim.key];
    if (Array.isArray(arr)) out[dim.key] = arr.map(String);
  }
  return out;
}

async function loadStyle() {
  const seq = ++requestSeq;
  loading.value = true;
  error.value = false;
  try {
    const res: any = await getRecommendStyle(cloneFilters(selected.value) as RecommendStyleFilters, 30);
    if (seq !== requestSeq) return;
    if (res?.data?.code !== 200 || !res?.data?.data) throw new Error('style recommend response invalid');
    const payload = res.data.data;
    options.value = payload.options || {};
    topTags.value = Array.isArray(payload.topTags) ? payload.topTags : [];
    // 后端无筛选时会按用户画像给默认风格；同步到筛选按钮和弹层
    selected.value = normalizeFromPayload(payload.filters);
    list.value = mainStore.mapSongListAddLike(adaptRecommendItems(payload.items || []));
  } catch {
    if (seq === requestSeq) {
      list.value = [];
      error.value = true;
    }
  } finally {
    if (seq === requestSeq) loading.value = false;
  }
}

function openFilter() {
  draft.value = cloneFilters(selected.value);
  // 默认选中项在哪个维度，就打开哪个 tab（例如默认“治愈”时打开“情绪”）
  const firstChosen = DIMENSIONS.find((dim) => selected.value[dim.key].length > 0);
  if (firstChosen) activeTab.value = firstChosen.key;
  showFilter.value = true;
}

function toggleDraft(dim: DimKey, tag: string) {
  const arr = draft.value[dim];
  const idx = arr.indexOf(tag);
  if (idx >= 0) arr.splice(idx, 1);
  else arr.push(tag);
}

function applyFilters() {
  selected.value = cloneFilters(draft.value);
  showFilter.value = false;
  loadStyle();
}

function clearDraft() {
  draft.value = emptyFilters();
}

function fmtDuration(ms: number) {
  const s = Math.max(0, Math.floor((ms || 0) / 1000));
  return `${String(Math.floor(s / 60)).padStart(2, '0')}:${String(s % 60).padStart(2, '0')}`;
}

function queueKey() {
  const parts = selectedList.value.map((item) => `${item.dim}-${item.tag}`);
  return parts.length ? parts.join('|') : 'all';
}

async function playAt(index: number, item: any) {
  if (playBusy.value) return;
  playBusy.value = true;
  try {
    await mainStore.initPlayList(list.value, index, `recommend-style-${queueKey()}`);
  } finally {
    playBusy.value = false;
  }
}

async function playAll() {
  if (!list.value.length) return;
  await playAt(0, list.value[0]);
}

function goSimilar(item: any) {
  router.push(`/recommend/similar/${item.id}`);
}

function goAlbum(item: any) {
  if (item?.albumId) router.push(`/album/${item.albumId}`);
}

function onLikeSuccess(item: any, like: boolean) {
  item.like = like;
}

onMounted(loadStyle);
</script>

<template>
  <div class="recommend-page style-page p-6" :class="{ 'is-dark': mainStore.isDark }">
    <header class="style-head">
      <div>
        <p class="eyebrow">推荐</p>
        <div class="style-title-row">
          <h1 class="page-title">风格推荐</h1>
          <span class="title-note">按标签找歌</span>
        </div>
        <p class="page-sub">定制你的今日专属好音乐</p>
      </div>
      <button class="style-play" :disabled="loading || !list.length || playBusy" @click="playAll">
        <span class="play-triangle">▶</span>
        <span>{{ playBusy ? '准备中…' : '播放全部' }}</span>
      </button>
    </header>

    <div class="filter-row">
      <button class="filter-trigger" :aria-expanded="showFilter" aria-haspopup="dialog" @click="openFilter">
        <span class="filter-kicker">筛选</span>
        <span class="filter-value">{{ triggerLabel }}</span>
        <NIcon size="15" :component="ChevronDownOutline" :class="{ rotated: showFilter }" />
      </button>
      <span v-if="topTags.length" class="top-tags-hint">常听：{{ topTags.slice(0, 3).join(' / ') }}</span>
      <span class="result-count">共 {{ list.length }} 首</span>
    </div>

    <div v-if="showFilter" class="filter-backdrop" @click="showFilter = false" />
    <section v-if="showFilter" class="filter-pop" role="dialog" aria-label="风格推荐筛选">
      <div class="filter-tabs">
        <button
          v-for="dim in DIMENSIONS"
          :key="dim.key"
          class="filter-tab"
          :class="{ active: activeTab === dim.key }"
          @click="activeTab = dim.key"
        >
          {{ dim.label }}
          <span v-if="draft[dim.key].length" class="tab-count">{{ draft[dim.key].length }}</span>
        </button>
      </div>
      <div class="filter-options">
        <button
          v-for="value in options[activeTab] || []"
          :key="value"
          class="option-chip"
          :class="{ chosen: draft[activeTab].includes(value) }"
          @click="toggleDraft(activeTab, value)"
        >
          {{ value }}
        </button>
        <span v-if="!(options[activeTab] || []).length" class="filter-empty">暂无可选标签</span>
      </div>
      <p class="filter-tip">同类多选是“或”；同时选了不同类别时，只显示都符合的歌曲。</p>
      <div class="filter-footer">
        <button class="filter-ghost" @click="clearDraft">清空已选</button>
        <span class="filter-chosen">{{ draftCount }} 项已选</span>
        <div class="filter-actions">
          <button class="filter-cancel" @click="showFilter = false">取消</button>
          <button class="filter-confirm" @click="applyFilters">确认</button>
        </div>
      </div>
    </section>

    <div v-if="loading" class="style-list">
      <div v-for="n in 8" :key="n" class="style-row skeleton-row">
        <n-skeleton width="28px" height="18px" />
        <n-skeleton width="64px" height="64px" :sharp="false" />
        <div class="skeleton-text"><n-skeleton text :repeat="3" :sharp="false" /></div>
      </div>
    </div>

    <n-empty v-else-if="error" description="风格推荐加载失败，请重试">
      <template #extra><n-button @click="loadStyle">重试</n-button></template>
    </n-empty>

    <n-empty v-else-if="!list.length" description="这个标签组合暂时没有歌曲">
      <template #extra><n-button @click="clearDraft(); applyFilters()">试试其他标签</n-button></template>
    </n-empty>

    <ol v-else class="style-list">
      <li
        v-for="(item, index) in list"
        :key="item.id"
        class="style-row"
        @dblclick="playAt(index, item)"
      >
        <span class="index">{{ String(index + 1).padStart(2, '0') }}</span>
        <div class="cover-box">
          <load-img
            loading-height="64px"
            class-name="w-16 h-16 rounded-md"
            :src="item.al?.picUrl"
            :show-message="false"
          />
          <button class="cover-play" title="播放" @click.stop="playAt(index, item)">▶</button>
        </div>
        <div class="main-info">
          <div class="title-row">
            <span class="song-title" :title="item.name">{{ item.name }}</span>
            <heart-icon
              :id="item.id"
              :like="item.like"
              :size="18"
              :like-success="(like: boolean) => onLikeSuccess(item, like)"
            />
          </div>
          <p class="artist"><ArtistLinks :item="item" /></p>
          <p v-if="item.recommendReason" class="reason" :title="item.recommendReason">{{ item.recommendReason }}</p>
        </div>
        <button
          v-if="item.albumId"
          type="button"
          class="album album-link"
          :title="item.al?.name"
          @click.stop="goAlbum(item)"
        >{{ item.al?.name }}</button>
        <span v-else class="album" :title="item.al?.name">{{ item.al?.name }}</span>
        <span class="duration">{{ fmtDuration(item.dt) }}</span>
        <button class="similar-btn" @click.stop="goSimilar(item)">相似</button>
      </li>
    </ol>
  </div>
</template>

<style scoped lang="scss">
.style-page {
  --style-ink: #172b46;
  --style-muted: #607995;
  color: inherit;
}
.style-head {
  position: relative;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 18px;
  margin-bottom: 16px;
  padding: 30px 30px 28px;
  overflow: hidden;
  border-radius: 24px;
  border: 1px solid rgba(112, 168, 240, .24);
  background: linear-gradient(115deg, #e2f0ff 0%, #f0f7ff 52%, #fbfdff 100%);
  color: var(--style-ink);
}
.style-head::before {
  content: '';
  position: absolute;
  width: 260px;
  height: 260px;
  right: 8%;
  top: -185px;
  border-radius: 50%;
  background: radial-gradient(circle, rgba(255, 255, 255, .95), rgba(255, 255, 255, 0) 68%);
  pointer-events: none;
}
.eyebrow { margin: 0 0 4px; font-size: 12px; letter-spacing: .14em; opacity: .5; }
.style-title-row { display: flex; align-items: center; gap: 12px; flex-wrap: wrap; }
.page-title { margin: 0; font-size: 28px; font-weight: 750; line-height: 1.2; letter-spacing: -.02em; }
.title-note {
  padding: 4px 10px;
  border-radius: 999px;
  border: 1px solid rgba(80, 124, 170, .16);
  background: rgba(255, 255, 255, .62);
  color: var(--style-muted);
  font-size: 12px;
}
.page-sub { margin: 9px 0 0; font-size: 14px; color: var(--style-muted); }
.style-play {
  flex: none;
  display: inline-flex;
  align-items: center;
  gap: 8px;
  padding: 12px 22px;
  border: 0;
  border-radius: 999px;
  background: var(--primary, #18a058);
  color: #fff;
  font-size: 14px;
  font-weight: 650;
  cursor: pointer;
  box-shadow: 0 10px 24px -12px var(--primary, #18a058);
  transition: transform .16s ease, filter .16s ease;
}
.style-play:hover:not(:disabled) { transform: translateY(-1px); filter: brightness(1.04); }
.style-play:disabled { opacity: .45; cursor: default; }
.play-triangle { font-size: 11px; }

.filter-row {
  position: relative;
  z-index: 30;
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
  margin-bottom: 14px;
}
.filter-trigger {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  padding: 9px 14px;
  border: 1px solid rgba(128, 128, 128, .14);
  border-radius: 999px;
  background: rgba(128, 128, 128, .06);
  color: inherit;
  font-size: 13px;
  cursor: pointer;
  transition: border-color .15s ease, background-color .15s ease;
}
.filter-trigger:hover { border-color: var(--primary, #18a058); background: rgba(128, 128, 128, .09); }
.filter-kicker { opacity: .5; font-size: 12px; }
.filter-value { font-weight: 600; }
.filter-trigger .n-icon { transition: transform .15s ease; }
.filter-trigger .n-icon.rotated { transform: rotate(180deg); }
.top-tags-hint { font-size: 12px; opacity: .55; }
.result-count { margin-left: auto; font-size: 12px; opacity: .5; }

.filter-backdrop { position: fixed; inset: 0; z-index: 25; }
.filter-pop {
  position: absolute;
  z-index: 30;
  top: 60px;
  left: 24px;
  width: min(680px, calc(100vw - 330px));
  margin-top: 8px;
  overflow: hidden;
  border-radius: 18px;
  border: 1px solid rgba(255, 255, 255, .7);
  background: #fff;
  color: #303133;
  box-shadow: 0 18px 50px rgba(32, 56, 86, .20), 0 2px 8px rgba(32, 56, 86, .08);
}
.filter-tabs { display: flex; gap: 6px; padding: 18px 22px 0; border-bottom: 1px solid #f0f1f3; }
.filter-tab {
  position: relative;
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 0 10px 14px;
  border: 0;
  background: transparent;
  color: #606570;
  font-size: 14px;
  cursor: pointer;
}
.filter-tab.active { color: #1f2329; font-weight: 700; }
.filter-tab.active::after {
  content: '';
  position: absolute;
  left: 10px;
  right: 10px;
  bottom: 0;
  height: 3px;
  border-radius: 2px 2px 0 0;
  background: var(--primary, #18a058);
}
.tab-count {
  min-width: 17px;
  padding: 1px 5px;
  border-radius: 999px;
  background: var(--primary, #18a058);
  color: #fff;
  font-size: 10px;
  font-weight: 600;
  line-height: 1.5;
  text-align: center;
}
.filter-options { display: flex; flex-wrap: wrap; gap: 10px; padding: 20px 22px 8px; }
.option-chip {
  min-width: 74px;
  padding: 6px 14px;
  border: 1px solid transparent;
  border-radius: 999px;
  background: #f4f5f7;
  color: #555b66;
  font-size: 13px;
  cursor: pointer;
  transition: all .14s ease;
}
.option-chip:hover { background: #e9edf4; color: #2c3747; }
.option-chip.chosen {
  border-color: var(--primary, #18a058);
  background: color-mix(in srgb, var(--primary, #18a058) 11%, #fff);
  color: var(--primary, #18a058);
  font-weight: 600;
}
.filter-empty { padding: 8px 2px; font-size: 13px; color: #8a909b; }
.filter-tip { margin: 4px 22px 0; color: #9aa0aa; font-size: 12px; line-height: 1.6; }
.filter-footer { display: flex; align-items: center; gap: 10px; padding: 16px 22px 20px; }
.filter-ghost { padding: 6px 0; border: 0; background: transparent; color: #7b8390; font-size: 12px; cursor: pointer; }
.filter-ghost:hover { color: #303133; }
.filter-chosen { color: #9aa0aa; font-size: 12px; }
.filter-actions { display: flex; gap: 10px; margin-left: auto; }
.filter-cancel,
.filter-confirm {
  min-width: 104px;
  padding: 10px 22px;
  border-radius: 999px;
  font-size: 13px;
  cursor: pointer;
}
.filter-cancel { border: 1px solid #e9ebef; background: #fff; color: #5f6671; }
.filter-confirm {
  border: 0;
  background: var(--primary, #18a058);
  color: #fff;
  font-weight: 650;
  box-shadow: 0 8px 18px -10px var(--primary, #18a058);
}

.style-page.is-dark .style-head {
  --style-ink: #edf5ff;
  --style-muted: #a5bcd6;
  border-color: rgba(140, 180, 230, .18);
  background: linear-gradient(115deg, #203552 0%, #192c44 52%, #152638 100%);
}
.style-page.is-dark .style-head::before { opacity: .12; }
.style-page.is-dark .title-note { background: rgba(255, 255, 255, .09); border-color: rgba(255, 255, 255, .1); color: #d6e7fb; }
.style-page.is-dark .filter-pop { background: #272b33; color: #e8ecf3; border-color: rgba(255, 255, 255, .08); }
.style-page.is-dark .filter-tabs { border-bottom-color: rgba(255, 255, 255, .08); }
.style-page.is-dark .filter-tab { color: #aeb7c4; }
.style-page.is-dark .filter-tab.active { color: #f2f5fa; }
.style-page.is-dark .option-chip { background: rgba(255, 255, 255, .08); color: #cbd3df; }
.style-page.is-dark .option-chip:hover { background: rgba(255, 255, 255, .14); color: #fff; }
.style-page.is-dark .filter-cancel { background: transparent; color: #c6ceda; border-color: rgba(255, 255, 255, .12); }
.style-page.is-dark .filter-ghost:hover { color: #fff; }
.style-page.is-dark .filter-tip,
.style-page.is-dark .filter-chosen { color: #8590a0; }

.style-list { list-style: none; margin: 0; padding: 0; }
.style-row {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 10px 12px;
  border-radius: 12px;
  transition: background-color .16s ease;
  min-width: 0;
}
.style-row:hover { background: rgba(128, 128, 128, .10); }
.index { width: 26px; flex: none; opacity: .45; text-align: center; font-size: 13px; font-variant-numeric: tabular-nums; }
.cover-box { position: relative; flex: none; width: 64px; height: 64px; border-radius: 10px; overflow: hidden; }
.cover-box :deep(img) { object-fit: cover; }
.cover-play {
  position: absolute; inset: 0; margin: auto; width: 32px; height: 32px; border: 0; border-radius: 50%;
  color: #fff; background: rgba(0, 0, 0, .55); opacity: 0; cursor: pointer; transition: opacity .16s ease;
}
.style-row:hover .cover-play, .cover-play:focus-visible { opacity: 1; }
.main-info { flex: 1; min-width: 0; }
.title-row { display: flex; align-items: center; gap: 8px; min-width: 0; }
.song-title { font-weight: 600; font-size: 15px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.artist { margin: 2px 0 0; font-size: 12px; opacity: .58; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.reason { margin: 3px 0 0; font-size: 12px; line-height: 1.4; opacity: .52; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.album { width: 18%; max-width: 190px; font-size: 12px; opacity: .55; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.album-link { padding: 0; border: 0; background: transparent; color: inherit; text-align: left; font-family: inherit; cursor: pointer; }
.album-link:hover { color: var(--primary, #18a058); text-decoration: underline; }
.duration { width: 48px; flex: none; font-size: 12px; opacity: .55; font-variant-numeric: tabular-nums; text-align: right; }
.similar-btn {
  flex: none; padding: 3px 8px; border: 1px solid rgba(128, 128, 128, .3); border-radius: 999px;
  background: transparent; color: inherit; font-size: 11px; cursor: pointer; opacity: .6;
}
.similar-btn:hover { opacity: 1; border-color: var(--primary, #18a058); color: var(--primary, #18a058); }
.skeleton-row { pointer-events: none; }
.skeleton-text { flex: 1; min-width: 0; }
@media (max-width: 1050px) { .album { display: none; } }
@media (max-width: 760px) {
  .style-head { align-items: flex-start; flex-wrap: wrap; padding: 22px; }
  .style-play { margin-left: 0; }
  .filter-pop { left: 0; width: min(680px, calc(100vw - 40px)); top: 62px; }
  .filter-tabs { overflow-x: auto; }
  .filter-tab { flex: none; }
  .filter-footer { flex-wrap: wrap; }
  .reason { display: none; }
  .duration { display: none; }
}
</style>
