<script setup lang="ts">
import { ref, computed, type Ref, watch, nextTick, type CSSProperties, onMounted, onBeforeUnmount } from 'vue';
import { useRouter } from 'vue-router';
import { BackToTop } from '@vicons/carbon';
import { throttle } from '@/utils';
import {
  KeyboardArrowDownOutlined, FullscreenOutlined, FullscreenExitOutlined,
  BrushOutlined
} from '@vicons/material';
import { ChatbubbleEllipsesOutline, EllipsisHorizontalOutline } from '@vicons/ionicons5';
import color from 'color';
import { useMainStore } from '@/stores/main';
import useThemeStyle from '@/hook/useThemeStyle';
import { useBlurLineGradient } from './hook/useBlurLineGradient';
import { analyze } from '@/utils/image';

export interface MusicDetailExpose {
  show: () => void;
  close: () => void;
  toggle: () => void;
  active: Ref<boolean>;
}

const mainStore = useMainStore();
useThemeStyle();
const { updateFooterMaskColor, resetBackground } = useBlurLineGradient();

/* ===== 播放页（对齐网易云播放页）派生数据 ===== */
// 背景层：专辑封面重模糊 + 压暗；封面缺失时不渲染该层，露出 canvas 底色
const coverBgStyle = computed(() => {
  const url = mainStore.currentPlaySong?.al?.picUrl;
  return url
    ? { backgroundImage: `url("${url}")` }
    : {};
});
// 音质标签：只有接口真的返回了对应音质才显示（不硬造 SQ/HQ）
const qualityTag = computed(() => {
  const song = mainStore.currentPlaySong;
  if (!song) return '';
  if (song.hr) return 'HR';
  if (song.sq) return 'SQ';
  if (song.h) return 'HQ';
  return '';
});
// 歌手文案：ar 缺失或为空时兜底，避免详情页出现空白行
const artistText = computed(() => {
  const ar = mainStore.currentPlaySong?.ar;
  if (!Array.isArray(ar) || ar.length === 0) return '未知歌手';
  const names = ar.map((item: any) => item?.name).filter(Boolean);
  return names.length
    ? names.join(' / ')
    : '未知歌手';
});
/**
 * 播放页「背景透明度」滑块 → 遮罩层的不透明度
 * <p>
 * 滑块语义 = 背景图可见度（0% 只剩底色，100% 背景最明显），所以遮罩必须**反向递减**：
 * 旧写法把遮罩与滑块同向叠加，导致 85% 可见度只有 11%、100% 时背景被白色完全盖住。
 * 用自定义背景时：φ = M0×(1-var)/(0.75×var)，100% 不加蒙；
 * 封面模式（没设自定义背景）保持原来被认可的那套曲线。
 */
const maskLayerOpacity = computed(() => {
  const v = Math.min(1, Math.max(0, (mainStore.playerBgOpacity ?? 70) / 100));
  if (mainStore.appBgImage) {
    const m0 = mainStore.isDark
      ? 0.9
      : 0.75;
    const phi = (m0 * (1 - v)) / (0.75 * Math.max(v, 0.001));
    return String(Math.min(1, Math.max(0, phi)));
  }
  return String(Math.min(1, v / 0.7));
});

/* ===== 播放页专属外观设置：背景透明度 / 歌词字体颜色 =====
   只写 playerBgOpacity、playerLyricColor 两个播放页字段，
   与主页「外观设置 → 自定义背景」的 appBgImage / appBgMask 完全独立 */
const LYRIC_COLOR_SWATCHES = ['#ffffff', '#eaeaea', '#f0c02e', '#f0655a', '#f25d8e', '#4a7cf0', '#41b3e0', '#7ec832'];
// 调色盘初值：未自定义时给出当前主题下的默认歌词色
const defaultLyricColor = computed(() => (mainStore.isDark
  ? '#ffffff'
  : '#1a1a1a'));
const handleBgOpacityChange = (value: number) => {
  mainStore.setPlayerBgOpacity(value);
};
const handleLyricColorChange = (value: string | null) => {
  mainStore.setPlayerLyricColor(value || '');
};
const handleResetLyricColor = () => {
  mainStore.setPlayerLyricColor('');
  window.$message?.success('歌词颜色已恢复默认');
};
// 自动翻译歌词开关（V3.3 新增）：切歌时对无官方译文的歌词调后端 /translate 补译文
const handleAutoTranslateChange = (value: boolean) => {
  mainStore.setAutoTranslateLyric(value);
};
const scrollContainerRef = ref<HTMLElement>(null as unknown as HTMLElement);
const myCanvas = ref<HTMLCanvasElement>();
const titleRef = ref<HTMLElement>();
const isShowTag = ref(false);
const showTopLyric = ref(false);
const tagPositionStyle = ref<CSSProperties>();
const fullScreen = ref(false);
const showBackTop = ref(false);
const target = () => scrollContainerRef.value;

// 查看评论：收起播放弹层后跳转歌曲评论页（V3.1）
const router = useRouter();
const goCommentPage = () => {
  const songId = mainStore.currentPlaySong?.id;
  if (!songId) return;
  mainStore.setShowMusicDetail(false);
  router.push(`/comment/song/${songId}`);
};

let colorRequestSeq = 0;
const fillBackground = async (updateMask = true) => {
  const requestSeq = ++colorRequestSeq;
  const songAtStart = mainStore.currentPlaySong;
  if (!songAtStart) return;
  const songId = songAtStart.id;
  const picUrl = songAtStart.al?.picUrl;
  await nextTick();
  let ctx = myCanvas.value!.getContext('2d', { willReadFrequently: true }) as CanvasRenderingContext2D;
  // 播放页改为整屏铺满（与网易云播放页一致），画布尺寸同步为整屏，保证取色坐标与视口一致
  let width = window.innerWidth;
  let height = window.innerHeight - 68;
  if (requestSeq !== colorRequestSeq || !mainStore.currentPlaySong) return;
  let baseColor = mainStore.theme === 'dark'
    ? '#121212'
    : 'white';
  ctx.fillStyle = baseColor;
  ctx.fillRect(
    0, 0, width, height
  );
  let primary;
  let resultColor = mainStore.primaryColorMap[songId];
  if (!resultColor) {
    // al / picUrl 可能缺失（歌曲专辑信息不全），analyze 内部已兜底，这里保证不抛错
    const result = await analyze(picUrl);
    // 异步取色期间已经切歌/主题改变：旧封面结果绝不能按新歌 id 写入缓存
    if (requestSeq !== colorRequestSeq || mainStore.currentPlaySong?.id !== songId) return;
    mainStore.updatePrimaryColorMap(songId, result);
    primary = result;
  } else {
    primary = resultColor;
  }
  let bgColor = color(baseColor).mix(color(primary), 0.2)
    .hex();
  myCanvas.value!.width = width;
  myCanvas.value!.height = height;
  let gradient = ctx!.createLinearGradient(
    width / 2, 0, width / 2, height
  );
  gradient.addColorStop(0, bgColor);
  gradient.addColorStop(1, baseColor);
  ctx.fillStyle = gradient;
  mainStore.canvasBackground = `linear-gradient(${baseColor}, ${bgColor})`;
  ctx.fillRect(
    0, 0, width, height
  );
  if (updateMask) {
    updateFooterMaskColor(ctx);
  }
};

const handleScroll = (e: Event) => {
  let target = e.target as HTMLElement;
  if (target.scrollTop >= 120) {
    showTopLyric.value = true;
  } else if (target.scrollTop === 0) {
    showTopLyric.value = false;
  }
  updateFooterMaskColor(myCanvas.value!.getContext('2d')!);
};

const handleUpdateShow = (value: boolean) => {
  showBackTop.value = value;
};

const handleContextMenu = (ev: MouseEvent) => {
  ev.preventDefault();
  return false;
};

const handleTransitionAfterEnter = () => {
  updateFooterMaskColor(myCanvas.value!.getContext('2d')!);
};

const setTagPositionStyle = async () => {
  await nextTick();
  isShowTag.value = false;
  let left = titleRef.value!.offsetLeft + titleRef.value!.offsetWidth + 20;
  tagPositionStyle.value = { left: left + 'px', top: '-15px' };
  isShowTag.value = true;
};

const toggleFullScreen = () => {
  if (!document.fullscreenElement) {
    document.documentElement.requestFullscreen();
    fullScreen.value = true;
  } else if (document.exitFullscreen) {
    document.exitFullscreen();
    fullScreen.value = false;
  }
};

watch(() => mainStore.theme, () => {
  resetBackground();
  fillBackground(mainStore.showMusicDetail);
});

watch(() => mainStore.showMusicDetail, async (val) => {
  if (!val) {
    showBackTop.value = false;
  }
  if (!isShowTag.value) {
    setTagPositionStyle();
  }
});

watch(
  () => mainStore.currentPlaySong, (val, oldVal) => {
    if (oldVal && val.id === oldVal.id) return;
    if (oldVal && val.id !== oldVal.id) {
      resetBackground();
    }
    if (mainStore.showMusicDetail) {
      fillBackground();
    } else {
      fillBackground(false);
    }
    isShowTag.value = false;
    if (mainStore.showMusicDetail) {
      setTagPositionStyle();
    }
  }, { immediate: true }
);

onMounted(() => {
  document.addEventListener("fullscreenchange", handleFullscreenchange);
  window.addEventListener('resize', handleResize);
});

onBeforeUnmount(() => {
  window.removeEventListener('resize', handleResize);
  document.removeEventListener("fullscreenchange", handleFullscreenchange);
});

const handleResize = throttle(() => {
  if (mainStore.showMusicDetail) {
    fillBackground(true);
  }
}, 300);

const handleFullscreenchange = () => {
  fullScreen.value = !!document.fullscreenElement;
  setTimeout(() => {
    fillBackground(true);
  });
};
</script>

<template>
  <transition name="bottom-slide-transform" @after-enter="handleTransitionAfterEnter">
    <div v-show="mainStore.showMusicDetail" class="fixed inset-x-0 m-auto music-detail"
      :class="[mainStore.isDark ? 'detail-dark' : 'detail-light', mainStore.appBgImage ? 'detail-has-appbg' : '']"
      :style="{ '--player-bg-opacity': String(mainStore.playerBgOpacity / 100) }">
      <!-- 背景层：设了主页自定义背景就用那张图铺满，否则用封面重模糊；最上面是压暗遮罩。
           两者的可见度都由播放页自己的「背景透明度」滑块控制（不动主页的遮罩强度） -->
      <div v-if="mainStore.appBgImage" class="detail-bg detail-bg-app"
        :style="{ backgroundImage: `url(${mainStore.appBgImage})` }" />
      <div v-else class="detail-bg" :style="coverBgStyle" />
      <!-- 遮罩强度按 alpha 递减补偿：遮罩与背景图是相乘关系，
           不做补偿时 55% 只剩约 24% 可见度；补偿后中低档位背景清楚得多，
           默认 70% 处与原来完全一致 -->
      <div class="detail-bg-mask" :style="{ opacity: maskLayerOpacity }" />
      <div class="box-border flex items-center detail-header" style="height:var(--detail-header-h, 77px);">
        <div class="flex items-center">
          <div class="ml-4 cursor-pointer detail-header-back">
            <n-icon size="35" :component="KeyboardArrowDownOutlined" @click="mainStore.setShowMusicDetail(false)" />
          </div>
        </div>
        <!-- 滚动后吸附在顶部的歌名 + 当前歌词（网易云放在左侧） -->
        <transition v-show="showTopLyric" name="slide">
          <div class="ml-6 text-left top-lyric">
            <p class="top-song-name">
              {{ mainStore.currentPlaySong?.name }}
            </p>
            <p class="opacity-50">
              {{ mainStore.currentPlayLyric }}
            </p>
          </div>
        </transition>
        <div class="flex items-center ml-auto detail-header-actions">
          <!-- 窄窗：被隐藏的全屏/评论收进「更多」 -->
          <n-popover trigger="click" placement="bottom-end">
            <template #trigger>
              <div class="ml-4 cursor-pointer detail-more-btn" title="更多操作">
                <n-icon size="24" :component="EllipsisHorizontalOutline" />
              </div>
            </template>
            <div class="detail-more-panel">
              <button type="button" @click="toggleFullScreen()">{{ fullScreen ? '退出全屏' : '全屏显示' }}</button>
              <button type="button" @click="goCommentPage()">查看评论</button>
            </div>
          </n-popover>
          <!-- 播放页专属设置：歌词字体颜色 + 背景透明度（同一个按钮、同一个弹层） -->
          <n-popover trigger="click" placement="bottom-end">
            <template #trigger>
              <div class="ml-4 cursor-pointer player-setting-btn" title="歌词颜色 / 背景透明度">
                <n-icon size="24" :component="BrushOutlined" />
              </div>
            </template>
            <div class="setting-panel">
              <p class="setting-title">歌词字体颜色</p>
              <n-color-picker :value="mainStore.playerLyricColor || defaultLyricColor" :show-alpha="false"
                :swatches="LYRIC_COLOR_SWATCHES" :on-update:value="handleLyricColorChange" />
              <div class="flex items-center justify-between">
                <span class="setting-tip">当前行用所选颜色高亮，其余行自动减淡</span>
                <n-button size="tiny" quaternary @click="handleResetLyricColor">默认</n-button>
              </div>

              <div class="setting-divider" />

              <p class="setting-title">背景透明度</p>
              <div class="flex items-center">
                <div style="width:170px">
                  <n-slider :value="mainStore.playerBgOpacity" :min="0" :max="100" :step="1"
                    :on-update:value="handleBgOpacityChange" />
                </div>
                <span class="setting-value">{{ mainStore.playerBgOpacity }}%</span>
              </div>
              <p class="setting-tip">0% 只剩底色，100% 背景最明显（只影响播放页，不动主页自定义背景）</p>
              <p v-if="mainStore.appBgImage" class="setting-tip">
                当前用的是主页「自定义背景」那张图，拉到 0% 可完全隐藏
              </p>

              <div class="setting-divider" />

              <div class="flex items-center justify-between">
                <span class="setting-title">自动翻译歌词</span>
                <n-switch :value="mainStore.autoTranslateLyric" size="small"
                  :on-update:value="handleAutoTranslateChange" />
              </div>
              <p class="setting-tip">没有官方译文的歌词自动补译文（走后端多源翻译 + 缓存）</p>
            </div>
          </n-popover>

          <div class="ml-4 cursor-pointer detail-header-fullscreen">
            <n-icon size="30" :component="fullScreen ? FullscreenExitOutlined : FullscreenOutlined"
              class="ml-4 cursor-pointer" @click="toggleFullScreen" />
          </div>
          <div class="ml-4 mr-2 cursor-pointer detail-header-comment" title="查看评论" @click="goCommentPage">
            <n-icon size="28" :component="ChatbubbleEllipsesOutline" />
          </div>
        </div>
      </div>
      <div ref="scrollContainerRef" class="detail-content" @scroll="handleScroll">
        <div class="detail-main">
          <div class="detail-left">
            <rotate-cd />
          </div>
          <div class="detail-right">
            <!-- 歌曲信息区：左对齐（网易云播放页的排版） -->
            <div class="song-info">
              <div class="song-title-row">
                <h1 ref="titleRef" class="song-title">
                  {{ mainStore.currentPlaySong?.name }}
                  <span class="song-subname" v-if="mainStore.currentPlaySong?.tns?.length">( {{
                    mainStore.currentPlaySong.tns[0] }} )</span>
                </h1>
                <span v-if="qualityTag" class="quality-tag">{{ qualityTag }}</span>
              </div>
              <p v-if="mainStore.currentPlaySong?.alia?.length" class="song-alias">
                {{ mainStore.currentPlaySong.alia[0] }}
              </p>
              <p class="song-meta">
                <span class="meta-label">专辑：</span>
                <span class="meta-value">{{ mainStore.currentPlaySong?.al?.name || '未知专辑' }}</span>
                <span class="meta-label">歌手：</span>
                <span class="meta-value">{{ artistText }}</span>
              </p>
            </div>
            <music-lyric />
          </div>
        </div>
      </div>
    </div>
  </transition>
  <transition name="bottom-slide-transform">
    <canvas v-show="mainStore.showMusicDetail" ref="myCanvas" class="background" @contextmenu="handleContextMenu" />
  </transition>

  <n-back-top style="z-index: 9999;" :show="showBackTop" :on-update:show="handleUpdateShow" :listen-to="target"
    :bottom="90" :right="400">
    <n-icon :component="BackToTop" />
  </n-back-top>
</template>

<style scoped>
.music-detail {
  --detail-header-h: 77px;
  bottom: 68px;
  width: 100vw;
  height: calc(100vh - 68px);
  z-index: 1000;
  overflow: hidden;
}

/* ===== 背景层：专辑封面重模糊 + 压暗（网易云播放页观感）===== */
.detail-bg {
  position: absolute;
  inset: -12%;
  background-position: center;
  background-size: cover;
  background-repeat: no-repeat;
  pointer-events: none;
}

/* 主页自定义背景：整屏铺满、不模糊不变形（可见度仍由「背景透明度」滑块控制） */
.detail-bg-app {
  inset: 0;
  filter: none !important;
  transform: none !important;
}

/* 不透明度由播放页的「背景透明度」滑块驱动（.music-detail 上的 --player-bg-opacity） */
.detail-dark .detail-bg {
  opacity: var(--player-bg-opacity, .7);
  filter: blur(64px) saturate(1.45) brightness(.85);
  transform: scale(1.14);
}

.detail-light .detail-bg {
  opacity: var(--player-bg-opacity, .7);
  filter: blur(60px) saturate(1.15) brightness(1.05);
  transform: scale(1.12);
}

.detail-bg-mask {
  position: absolute;
  inset: 0;
  pointer-events: none;
}

/* 深色：唱片一侧留一点光晕，往下逐层压黑，歌词区略深但保留封面色彩 */
/* 遮罩 alpha 同样跟着滑块走：0% 时背景完全让给底色，100% 时压暗最强 */
.detail-dark .detail-bg-mask {
  background:
    radial-gradient(62% 62% at 27% 46%,
      rgba(0, 0, 0, calc(var(--player-bg-opacity, .7) * 0)) 0%,
      rgba(0, 0, 0, calc(var(--player-bg-opacity, .7) * .6)) 72%,
      rgba(0, 0, 0, calc(var(--player-bg-opacity, .7) * 1.05)) 100%),
    linear-gradient(180deg,
      rgba(0, 0, 0, calc(var(--player-bg-opacity, .7) * .17)) 0%,
      rgba(0, 0, 0, calc(var(--player-bg-opacity, .7) * .54)) 55%,
      rgba(0, 0, 0, calc(var(--player-bg-opacity, .7) * 1)) 100%);
}

/* 用自定义背景图时，压暗整体降一档：同样滑块值下背景图更清亮（滑块语义不变） */
.detail-has-appbg.detail-dark .detail-bg-mask {
  background:
    radial-gradient(62% 62% at 27% 46%,
      rgba(0, 0, 0, calc(var(--player-bg-opacity, .7) * 0)) 0%,
      rgba(0, 0, 0, calc(var(--player-bg-opacity, .7) * .34)) 72%,
      rgba(0, 0, 0, calc(var(--player-bg-opacity, .7) * .6)) 100%),
    linear-gradient(180deg,
      rgba(0, 0, 0, calc(var(--player-bg-opacity, .7) * .1)) 0%,
      rgba(0, 0, 0, calc(var(--player-bg-opacity, .7) * .3)) 55%,
      rgba(0, 0, 0, calc(var(--player-bg-opacity, .7) * .58)) 100%);
}

.detail-has-appbg.detail-light .detail-bg-mask {
  background:
    radial-gradient(58% 58% at 26% 46%,
      rgba(255, 255, 255, calc(var(--player-bg-opacity, .7) * .32)) 0%,
      rgba(255, 255, 255, calc(var(--player-bg-opacity, .7) * .56)) 68%,
      rgba(255, 255, 255, calc(var(--player-bg-opacity, .7) * .66)) 100%),
    linear-gradient(180deg,
      rgba(255, 255, 255, calc(var(--player-bg-opacity, .7) * .43)) 0%,
      rgba(255, 255, 255, calc(var(--player-bg-opacity, .7) * .56)) 55%,
      rgba(255, 255, 255, calc(var(--player-bg-opacity, .7) * .67)) 100%);
}

/* 浅色：整体提亮，保证深色文字可读（强度同样跟滑块走） */
.detail-light .detail-bg-mask {
  background:
    radial-gradient(58% 58% at 26% 46%,
      rgba(255, 255, 255, calc(var(--player-bg-opacity, .7) * .64)) 0%,
      rgba(255, 255, 255, calc(var(--player-bg-opacity, .7) * 1.11)) 68%,
      rgba(255, 255, 255, calc(var(--player-bg-opacity, .7) * 1.31)) 100%),
    linear-gradient(180deg,
      rgba(255, 255, 255, calc(var(--player-bg-opacity, .7) * .86)) 0%,
      rgba(255, 255, 255, calc(var(--player-bg-opacity, .7) * 1.11)) 55%,
      rgba(255, 255, 255, calc(var(--player-bg-opacity, .7) * 1.34)) 100%);
}

.detail-header {
  position: relative;
  z-index: 2;
}

.top-lyric {
  overflow: hidden;
}

.top-song-name {
  font-size: 16px;
  font-weight: 600;
}

.detail-content {
  position: relative;
  z-index: 2;
  display: flex;
  flex-direction: column;
  height: calc(100vh - 68px - var(--detail-header-h));
  box-sizing: border-box;
  overflow-y: auto;
  overflow-x: hidden;
}

/* 两栏：左唱片、右「信息 + 歌词」；尺寸随视口缩放，窗口与全屏下比例一致。
   1) margin-bottom:auto + 小上边距 → 整块靠上，给歌词留出更多行；
   2) 左右内边距不对称（右大左小）→ 整块重心左移，与网易云一致；
   3) 空间不足时从顶部正常滚动，不会截头 */
.detail-main {
  display: flex;
  align-items: flex-start;
  justify-content: center;
  /* 唱片与歌词之间的间距：加大后歌词整体右移、唱片更贴左（对齐参考图） */
  gap: clamp(24px, 6vw, 130px);
  padding: clamp(2px, 1vh, 14px) clamp(16px, 2vw, 48px) 0 clamp(16px, 2vw, 48px);
  margin: 0 0 auto 0;
}

.detail-left {
  align-self: center;
  flex: 0 0 auto;
}

.detail-right {
  flex: 0 1 auto;
  width: clamp(280px, 46vw, 560px);
  min-width: 0;
}

.song-info {
  padding-bottom: 4px;
}

.song-title-row {
  display: flex;
  align-items: center;
}

.song-title {
  margin: 0;
  font-size: clamp(22px, 3vw, 30px);
  font-weight: 600;
  line-height: 1.35;
  display: inline-block;
}

.song-subname {
  font-size: .62em;
  opacity: .6;
}

/* 音质标签：与网易云一致的描边小方标（仅接口返回对应音质时渲染） */
.quality-tag {
  flex: none;
  margin-left: 8px;
  padding: 0 4px;
  font-size: 11px;
  line-height: 16px;
  border: 1px solid currentColor;
  border-radius: 2px;
  opacity: .75;
  color: #d0a05a;
}

.song-alias {
  margin-top: 6px;
  font-size: 13px;
  opacity: .58;
}

.song-meta {
  margin-top: 12px;
  font-size: 13px;
  opacity: .66;
  display: flex;
  align-items: baseline;
  flex-wrap: wrap;
}

.song-meta .meta-label {
  flex: none;
}

.song-meta .meta-value {
  margin-right: 16px;
  word-break: break-all;
}

/* ===== 播放页外观设置弹层 ===== */
.player-setting-btn {
  display: flex;
  align-items: center;
  justify-content: center;
  width: 34px;
  height: 34px;
  border-radius: 50%;
  transition: background .2s ease;
}

.player-setting-btn:hover {
  background: rgba(128, 128, 128, .18);
}

.setting-panel {
  width: 234px;
}

.setting-title {
  margin-bottom: 10px;
  font-size: 13px;
  font-weight: 600;
}

.setting-value {
  margin-left: 10px;
  width: 38px;
  font-size: 12px;
  text-align: right;
  opacity: .7;
}

.setting-tip {
  margin-top: 8px;
  font-size: 12px;
  line-height: 1.5;
  opacity: .55;
}

.setting-divider {
  height: 1px;
  margin: 14px 0 12px;
  background: rgba(128, 128, 128, .22);
}

.background {
  position: fixed;
  width: 100vw;
  height: calc(100vh - 68px);
  bottom: 68px;
  left: 0;
  right: 0;
  margin: auto;
  z-index: 999;
}

::deep(.n-back-top-placeholder) {
  z-index: 8888 !important;
}

/* 从底部弹出或隐藏过渡 */
.bottom-slide-transform-leave-active {
  transition: height .2s cubic-bezier(0.4, 0, 0.2, 1);
}

.bottom-slide-transform-enter-active {
  transition: height .6s cubic-bezier(0.4, 0, 0.2, 1);
  ;
}

.bottom-slide-transform-enter-from {
  height: 0;
}

.bottom-slide-transform-enter-to {
  height: calc(100vh - 68px);
}

.bottom-slide-transform-leave-to {
  height: 0;
}

::deep(.n-divider:not(.n-divider--vertical)) {
  margin: 10px 0;
}

/* ===== 2e 窗口尺寸适配：宽 + 高两维分档 ===== */
.detail-main { width: 100%; box-sizing: border-box; }
.detail-more-btn { display: none; align-items: center; justify-content: center; }
.detail-more-panel { display: flex; flex-direction: column; gap: 4px; min-width: 118px; }
.detail-more-panel button { padding: 6px 8px; border: 0; border-radius: 6px; background: transparent; color: inherit; font: inherit; font-size: 13px; text-align: left; cursor: pointer; }
.detail-more-panel button:hover { background: rgba(128,128,128,.12); }

@media (min-width: 1200px) {
  .detail-main { max-width: 1500px; margin-left: auto; margin-right: auto; }
}

/* 中窗：双栏收紧，唱片 180–240 */
@media (min-width: 768px) and (max-width: 1199px) {
  .detail-main { gap: clamp(18px, 3vw, 44px); padding-left: clamp(12px, 2vw, 24px); padding-right: clamp(12px, 2vw, 24px); }
  .detail-left :deep(.wrapContainer) { --cd-size: clamp(180px, 24vw, 240px); }
  .detail-right { width: clamp(260px, 48vw, 460px); }
  .song-title { font-size: clamp(20px, 2.6vw, 26px); }
  .top-lyric { max-width: 34vw; }
}

/* 窄窗/半屏：上下堆叠，唱片约 160，歌词在下；次要入口隐藏避免挤爆头部 */
@media (max-width: 767px) {
  .music-detail { --detail-header-h: 60px; }
  .detail-main { flex-direction: column; align-items: center; gap: 10px; padding: 2px 16px 24px; margin: 0; }
  .detail-left { align-self: center; }
  .detail-left :deep(.wrapContainer) { --cd-size: 160px; }
  .detail-right { width: 100%; max-width: 560px; }
  .song-title { font-size: 21px; }
  .song-meta { margin-top: 8px; font-size: 12px; }
  .detail-header-actions > div { margin-left: 10px; }
  .detail-header-actions .player-setting-btn { margin-left: 8px; }
  .detail-header-fullscreen, .detail-header-comment { display: none; }
  .detail-header .top-lyric { display: none; }
  .detail-header-actions { margin-right: 4px; }
  .detail-more-btn { display: flex; width: 32px; height: 32px; }
}

/* 小窗/1/4 屏：极简，只留唱片 + 歌词（容器内约 3-5 行）+ 下方播放条 */
@media (max-width: 479px) {
  .music-detail { --detail-header-h: 52px; }
  .detail-main { padding: 0 12px 24px; gap: 0; }
  .detail-left :deep(.wrapContainer) { --cd-size: 112px; }
  .song-info { display: none; }
  .detail-header-actions .player-setting-btn { width: 30px; height: 30px; }
  .detail-header-actions > div { margin-left: 6px; }
}

/* 高度 <500：不论宽度都强制左右紧凑排，缩小头部与唱片，底部留给控制条 */
@media (max-height: 499px) {
  .music-detail { --detail-header-h: 44px; bottom: 0; height: 100vh; }
  .detail-content { height: calc(100vh - var(--detail-header-h)); }
  .detail-main { flex-direction: row !important; align-items: center !important; gap: 14px !important; padding: 0 14px 80px !important; margin: 0 auto !important; max-width: 760px; flex-wrap: nowrap; }
  .detail-left { align-self: center; }
  .detail-left :deep(.wrapContainer) { --cd-size: clamp(96px, 32vh, 140px); }
  .detail-right { flex: 1 1 auto; width: auto !important; min-width: 0; max-width: 560px; }
  .song-info { display: none !important; }
  .detail-header .top-lyric { display: none; }
  .detail-header-fullscreen, .detail-header-comment { display: none; }
  .detail-more-btn { display: flex; width: 30px; height: 30px; }
  .detail-content { overflow-y: auto; }
}
</style>
