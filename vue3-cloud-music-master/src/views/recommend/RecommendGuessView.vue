<script setup lang="ts">
import { onMounted, ref } from 'vue';
import { useRouter } from 'vue-router';
import { getRecommendGuess, createTempPlaylist } from '@/service/recommend';
import { adaptRecommendItems } from '@/utils/recommend-song';
import { useMainStore } from '@/stores/main';
import LoadImg from '@/components/Base/LoadImg.vue';
import HeartIcon from '@/components/common/HeartIcon.vue';
import ArtistLinks from '@/components/common/ArtistLinks.vue';

const router = useRouter();
const mainStore = useMainStore();

const loading = ref(false);
const error = ref(false);
const list = ref<any[]>([]);
const topTags = ref<string[]>([]);
const playBusy = ref(false);
const tempBusyId = ref<number | null>(null);
let requestSeq = 0;

async function load() {
  const seq = ++requestSeq;
  loading.value = true;
  error.value = false;
  try {
    const res: any = await getRecommendGuess(10);
    if (seq !== requestSeq) return;
    if (res?.data?.code !== 200 || !res?.data?.data) throw new Error('recommend response invalid');
    const payload = res.data.data;
    topTags.value = Array.isArray(payload.topTags) ? payload.topTags : [];
    list.value = mainStore.mapSongListAddLike(adaptRecommendItems(payload.items));
  } catch {
    if (seq === requestSeq) {
      list.value = [];
      error.value = true;
    }
  } finally {
    if (seq === requestSeq) loading.value = false;
  }
}

async function playAll() {
  if (!list.value.length || playBusy.value) return;
  playBusy.value = true;
  try {
    await mainStore.initPlayList(list.value, 0, 'recommend-guess');
  } finally {
    playBusy.value = false;
  }
}

/**
 * 猜你喜欢里播放某一首：
 * 以它为锚点向 /recommend/temp-playlist 要19首，锚点自己放第一首 = 20首临时队列。
 * 临时队列只进播放器，不写歌单表。
 * 失败/超时退回当前猜你喜欢列表，不能卡住播放。
 */
async function playGuess(index: number, item: any) {
  if (tempBusyId.value !== null) return;
  tempBusyId.value = item.id;
  try {
    const res: any = await createTempPlaylist(item.id, 19);
    if (res?.data?.code !== 200 || !res?.data?.data) throw new Error('temp playlist failed');
    const payload = res.data.data;
    const rest = adaptRecommendItems(payload.items).filter((song: any) => song.id !== item.id);
    const queue = [item, ...rest].slice(0, 20);
    if (queue.length <= 1) throw new Error('empty temp playlist');
    await mainStore.initPlayList(queue, 0, `recommend-temp-${item.id}`);
    window.$message?.success(`已生成 ${queue.length} 首临时推荐队列`);
  } catch {
    window.$message?.warning('临时队列生成失败，已用猜你喜欢列表播放');
    await mainStore.initPlayList(list.value, index, 'recommend-guess');
  } finally {
    tempBusyId.value = null;
  }
}

function goSimilar(item: any) {
  router.push(`/recommend/similar/${item.id}`);
}

function onLikeSuccess(item: any, like: boolean) {
  item.like = like;
}

onMounted(load);
</script>

<template>
  <div class="recommend-page p-6">
    <header class="page-head">
      <div>
        <p class="eyebrow">推荐</p>
        <h1 class="page-title">猜你喜欢</h1>
        <p class="page-sub">
          {{ topTags.length
            ? `根据你常听的 ${topTags.join(' / ')}，今日为你挑选 ${list.length || 10} 首`
            : `根据你的听歌行为，今日为你挑选 ${list.length || 10} 首` }}
        </p>
      </div>
      <n-button type="primary" round :loading="playBusy" :disabled="loading || !list.length" @click="playAll">
        ▶ 播放全部
      </n-button>
    </header>

    <div v-if="loading" class="guess-grid">
      <div v-for="n in 6" :key="n" class="recommend-card skeleton-card">
        <n-skeleton height="112px" width="112px" :sharp="false" />
        <div class="skeleton-lines">
          <n-skeleton text :repeat="4" :sharp="false" />
        </div>
      </div>
    </div>

    <n-empty v-else-if="error" description="推荐加载失败，请重试">
      <template #extra><n-button @click="load">重试</n-button></template>
    </n-empty>

    <n-empty v-else-if="!list.length" description="暂时没有合适的推荐">
      <template #extra><n-button @click="router.push('/discovery')">去发现音乐</n-button></template>
    </n-empty>

    <div v-else class="guess-grid">
      <article
        v-for="(item, index) in list"
        :key="item.id"
        class="recommend-card"
        @dblclick="playGuess(index, item)"
      >
        <div class="cover-box">
          <load-img
            loading-height="112px"
            class-name="w-28 h-28 rounded-lg"
            :src="item.al?.picUrl"
            :show-message="false"
          />
          <button
            class="play-circle"
            :class="{ busy: tempBusyId === item.id }"
            :disabled="tempBusyId !== null"
            :title="tempBusyId === item.id ? '正在生成临时队列…' : '播放并生成临时队列'"
            @click.stop="playGuess(index, item)"
          >
            <span v-if="tempBusyId === item.id" class="mini-spinner" />
            <span v-else>▶</span>
          </button>
        </div>
        <div class="card-body">
          <div class="title-row">
            <h3 class="song-title" :title="item.name">{{ item.name }}</h3>
            <heart-icon
              :id="item.id"
              :like="item.like"
              :size="18"
              :like-success="(like: boolean) => onLikeSuccess(item, like)"
            />
          </div>
          <p class="artist"><ArtistLinks :item="item" /></p>
          <p class="reason" :title="item.recommendReason">
            <span class="reason-label">推荐理由</span>{{ item.recommendReason || '根据你的听歌偏好推荐' }}
          </p>
          <div class="card-actions">
            <button class="text-btn" :disabled="tempBusyId !== null" @click.stop="playGuess(index, item)">
              {{ tempBusyId === item.id ? '生成队列…' : '播放' }}
            </button>
            <button class="text-btn" @click.stop="goSimilar(item)">相似歌曲</button>
          </div>
        </div>
      </article>
    </div>

    <p v-if="list.length" class="page-hint">双击歌曲或点击播放按钮：以该歌为锚点生成 20 首临时推荐队列</p>
  </div>
</template>

<style scoped lang="scss">
.recommend-page {
  color: inherit;
}
.page-head {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 20px;
}
.eyebrow {
  font-size: 12px;
  letter-spacing: .14em;
  opacity: .5;
  margin: 0 0 4px;
}
.page-title {
  margin: 0;
  font-size: 28px;
  font-weight: 700;
  line-height: 1.2;
}
.page-sub {
  margin: 8px 0 0;
  font-size: 13px;
  opacity: .62;
}
.page-hint {
  margin: 18px 0 0;
  font-size: 12px;
  opacity: .48;
}
.guess-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 14px;
}
.recommend-card {
  display: flex;
  gap: 14px;
  padding: 14px;
  border: 1px solid rgba(128, 128, 128, .2);
  border-radius: 14px;
  background: rgba(128, 128, 128, .035);
  transition: border-color .18s ease, background-color .18s ease, transform .18s ease;
  min-width: 0;
}
.recommend-card:hover {
  border-color: var(--primary, #18a058);
  background: rgba(128, 128, 128, .075);
  transform: translateY(-1px);
}
.cover-box {
  position: relative;
  flex: none;
  width: 112px;
  height: 112px;
  border-radius: 10px;
  overflow: hidden;
}
.cover-box :deep(img) {
  object-fit: cover;
}
.play-circle {
  position: absolute;
  inset: 0;
  margin: auto;
  display: flex;
  align-items: center;
  justify-content: center;
  width: 42px;
  height: 42px;
  border-radius: 50%;
  border: 0;
  color: #fff;
  background: rgba(0, 0, 0, .55);
  cursor: pointer;
  opacity: 0;
  transition: opacity .18s ease, transform .18s ease;
  font-size: 15px;
}
.recommend-card:hover .play-circle,
.play-circle:focus-visible,
.play-circle.busy {
  opacity: 1;
}
.play-circle:hover {
  transform: scale(1.06);
}
.play-circle.busy {
  background: var(--primary, #18a058);
}
.mini-spinner {
  width: 15px;
  height: 15px;
  border: 2px solid rgba(255, 255, 255, .35);
  border-top-color: #fff;
  border-radius: 50%;
  animation: spin .7s linear infinite;
}
@keyframes spin { to { transform: rotate(360deg); } }
.card-body {
  min-width: 0;
  flex: 1;
  display: flex;
  flex-direction: column;
}
.title-row {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 8px;
}
.song-title {
  margin: 0;
  font-size: 16px;
  font-weight: 600;
  line-height: 1.4;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.artist {
  margin: 4px 0 0;
  font-size: 13px;
  opacity: .65;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.reason {
  margin: 10px 0 0;
  font-size: 12px;
  line-height: 1.55;
  opacity: .68;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}
.reason-label {
  display: inline-block;
  margin-right: 6px;
  padding: 1px 6px;
  border-radius: 4px;
  font-size: 11px;
  opacity: .8;
  background: rgba(128, 128, 128, .15);
}
.card-actions {
  display: flex;
  gap: 14px;
  margin-top: auto;
  padding-top: 8px;
}
.text-btn {
  padding: 0;
  border: 0;
  background: transparent;
  color: var(--primary, #18a058);
  font-size: 12px;
  cursor: pointer;
}
.text-btn:disabled, .play-circle:disabled { cursor: default; }
.text-btn:disabled { opacity: .6; }
.skeleton-card { align-items: flex-start; }
.skeleton-lines { flex: 1; min-width: 0; padding-top: 4px; }
@media (max-width: 900px) {
  .guess-grid { grid-template-columns: 1fr; }
}
@media (max-width: 600px) {
  .page-head { align-items: flex-start; flex-direction: column; }
  .cover-box { width: 92px; height: 92px; }
  .cover-box :deep(.w-28) { width: 92px !important; height: 92px !important; }
  .song-title { font-size: 15px; }
}
</style>
