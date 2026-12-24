<script setup lang="ts">
import StopIcon from '@/components/Icon/StopIcon.vue';
import OrderPlay from '@/components/Icon/OrderPlay.vue';
import RandomIcon from '@/components/Icon/RandomIcon.vue';
import SingleLoop from '@/components/Icon/SingleLoop.vue';
import { formateSongsAuthor } from '@/utils';
import { List, MusicalNotes, ChatbubbleEllipsesOutline, EllipsisHorizontalOutline } from '@vicons/ionicons5';
import {
  SkipPreviousSharp, SkipNextSharp,
  PlayArrowSharp, VolumeUpRound,
  KeyboardArrowDownOutlined,
  VolumeOffRound, KeyboardArrowUpOutlined, AddBoxOutlined
} from '@vicons/material';
import { useThemeVars } from 'naive-ui';
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from 'vue';
import { useRouter } from 'vue-router';
import { useMainStore } from '@/stores/main';
import dayjs from 'dayjs';
import type { PlayListExpose } from './PlayList.vue';
import { useElementHover } from '@vueuse/core';
import obverser from '@/utils/obverser';
import type { HeartIconExpose } from '../common/HeartIcon.vue';
import { useAudioLoadProgress } from './hook/useAudioLoadProgress';
import { newBehaviorSessionId, trackBehavior } from '@/utils/behaviorReport';

let slideValueChange = false;// 记录slider值是否手动发生了改变
let triggerOriginalAudioTimeUpdate = true;
let progressRafId = 0;
let progressRafRunning = false;
let lastProgressSecond = -1;
const progressWidth = 500;
const themeVars = useThemeVars();
const mainStore = useMainStore();
// 查看评论：跳转当前播放歌曲的评论页（V3.1；先收起播放详情弹层避免遮挡）
const router = useRouter();
const goCommentPage = () => {
  const songId = mainStore.currentPlaySong?.id;
  if (!songId) return;
  mainStore.setShowMusicDetail(false);
  router.push(`/comment/song/${songId}`);
};
// 触发显示打开歌曲详情交互元素
const triggerRef = ref();
const isHover = useElementHover(triggerRef);
const heardLikeRef = ref<HeartIconExpose>();
const subscribeModalRef = ref<{ show: () => void }>();
let isLoad = false;
// audio元素
const audioRef = ref<HTMLAudioElement>();
const { updateBuffer, progressValue } = useAudioLoadProgress(audioRef, mainStore.currentPlaySong?.dt / 1000);
// 进度条百分比
const percentage = ref(0);
// 当前播放时间
const currentPlayTime = ref('00:00');
// 音量大小
// 0 是合法音量：不能用 `+localStorage.volume || 100`，否则静音偏好会被当成未设置。
const storedVolume = localStorage.volume === undefined || localStorage.volume === ''
  ? Number.NaN
  : Number(localStorage.volume);
const volume = ref(Number.isFinite(storedVolume) ? Math.min(100, Math.max(0, storedVolume)) : 100);
// 播放列表组件ref
const playListRef = ref<PlayListExpose>();
//computed
const primaryColor = computed(() => themeVars.value.primaryColor);
const currentSong = computed(() => mainStore.currentPlaySong);
const isShow = computed(() => !!mainStore.playList.length);
const currentPlayModeIcon = computed(() => {
  if (mainStore.playMode === 'order') {
    return OrderPlay;
  } else if (mainStore.playMode === 'random') {
    return RandomIcon;
  } else {
    return SingleLoop;
  }
});
/** 播放页的「背景透明度」（0-1） */
const playerBgAlpha = computed(() => Math.min(1, Math.max(0, (mainStore.playerBgOpacity ?? 70) / 100)));

/** 播放态底栏用的背景图：自定义背景优先，否则封面 */
const fullbarImage = computed(() => mainStore.showMusicDetail
  ? (mainStore.appBgImage || mainStore.currentPlaySong?.al?.picUrl || '')
  : '');

/**
 * 底栏第一层（底色）
 * <p>
 * 播放态：铺播放页画布底色 canvasBackground（播放页最底层就是不透明画布）。
 * 主页态：设了自定义背景就保持全透 —— 背景图 + 蒙版已经由 AppBackground 铺满视口，
 *         这里再叠一层同强度白/深色会让底栏"更白"，和页面观感不一致。
 * 没设背景则保持原来的主题色 var(--n-color)。
 * 三层都用 background-attachment: fixed，按视口铺，切片与上方页面完全对齐。
 */
const fullbarStyle = computed(() => {
  if (mainStore.showMusicDetail) {
    // 播放页画布是 100vw × (100vh-68px)（不覆盖底栏），所以这里把同一套渐变
    // 按"画布那块区域"铺（top 对齐、no-repeat），底栏自身补画布底部那一档底色，
    // 这样低透明度档位下底栏与页面上方的渐变取值也一致。
    return {
      backgroundImage: mainStore.canvasBackground,
      backgroundSize: '100% calc(100vh - 68px)',
      backgroundPosition: 'top left',
      backgroundRepeat: 'no-repeat',
      backgroundColor: mainStore.isDark
        ? '#121212'
        : 'white'
    };
  }
  if (mainStore.appBgImage) {
    return { background: 'transparent' };
  }
  return { background: 'var(--n-color)' };
});

/** 底栏第二层：背景图（不透明度 = 播放页「背景透明度」，与播放页同源） */
const fullbarImageStyle = computed(() => {
  if (!mainStore.showMusicDetail || !fullbarImage.value) return null;
  const custom = !!mainStore.appBgImage;
  const shared = {
    backgroundImage: `url("${fullbarImage.value}")`,
    backgroundSize: 'cover',
    backgroundPosition: 'center',
    opacity: String(playerBgAlpha.value)
  };
  if (custom) {
    // 自定义背景：与播放页同源 —— 按视口铺、background-attachment: fixed，
    // 元素只负责裁出底栏这 68px（外层 .footer-fullbar-clip 负责裁切）
    return {
      ...shared,
      inset: '0',
      backgroundAttachment: 'fixed',
      filter: 'none'
    };
  }
  // 封面模式：复刻播放页 .detail-bg 的几何（inset:-12% + scale(1.12)），
  // 这样底栏取到的与页面上方是同一块区域（模糊后的平均色才对得上）
  return {
    ...shared,
    left: '-12%',
    width: '124%',
    top: 'calc(68px - 100vh - 0.12 * (100vh - 68px))',
    height: 'calc(124vh - 84.32px)',
    transform: 'scale(1.12)',
    filter: mainStore.isDark
      ? 'blur(64px) saturate(1.45) brightness(.85)'
      : 'blur(60px) saturate(1.15) brightness(1.05)'
  };
});

/**
 * 底栏第三层：压暗遮罩
 * <p>
 * 系数按"播放页遮罩在视口底部那一档"标定（径向 + 线形两层叠加后的实际值），
 * 所以底栏和页面上方的合成结果一致；默认背景透明度 70% 时四档分别是：
 * 深色+自定义 0.94、深色+封面 1.32、浅色+自定义 1.02、浅色+封面 1.39。
 */
const fullbarMaskStyle = computed(() => {
  if (!mainStore.showMusicDetail) return null;
  const v = playerBgAlpha.value;
  const hasCustom = !!mainStore.appBgImage;
  // 与播放页完全同一条曲线：自定义背景时遮罩反向递减（100% 不加蒙），封面模式维持原曲线
  const phi = hasCustom
    ? Math.min(1, Math.max(0, ((mainStore.isDark
      ? 0.9
      : 0.75) * (1 - v)) / (0.75 * Math.max(v, 0.001))))
    : Math.min(1, v / 0.7);
  // 系数与 MusicDetail.vue 的遮罩定义一一对应：[径向, 线形]
  const pair = mainStore.isDark
    ? (hasCustom
      ? [0.6, 0.58]
      : [1.05, 1])
    : (hasCustom
      ? [0.66, 0.67]
      : [1.31, 1.34]);
  const a1 = Math.min(1, pair[0] * phi * v);
  const a2 = Math.min(1, pair[1] * phi * v);
  // 页面遮罩是两层叠加，合成值不是线性相加
  const eff = Math.min(1, 1 - (1 - a1) * (1 - a2));
  const rgb = mainStore.isDark
    ? '0, 0, 0'
    : '255, 255, 255';
  return { background: `rgba(${rgb}, ${eff.toFixed(3)})` };
});
const activeStyle = computed(() => {
  let transformStyle;
  if (!mainStore.showMusicDetail) {
    transformStyle = 'translateY(0)';
  } else {
    transformStyle = 'translateY(-54px)';
  }
  return { transform: transformStyle };
});

/**
 * 推荐行为埋点：按“当前歌曲的一段聆听会话”累计真实播放秒数。
 * play 只在会话首次真正播放时上报；pause/切歌时上报累计 progress；
 * ended 上报 complete。eventId 由上报工具生成，后端可按唯一键幂等。
 */
interface PlaySession {
  songId: number;
  sessionId: string;
  totalSeconds: number;
  listenedSeconds: number;
  lastReportedSeconds: number;
  lastAudioTime: number;
  lastTickMs: number;
  playSent: boolean;
}
let playSession: PlaySession | null = null;

const currentDurationSeconds = () => {
  const fromSong = Number(currentSong.value?.dt || 0) / 1000;
  if (Number.isFinite(fromSong) && fromSong > 0) return fromSong;
  const fromAudio = Number(audioRef.value?.duration || 0);
  return Number.isFinite(fromAudio) && fromAudio > 0 ? fromAudio : 0;
};

const handlePlayStart = () => {
  const audio = audioRef.value;
  const song = currentSong.value;
  if (!audio || !song?.id) return;
  if (!playSession || playSession.songId !== song.id) {
    playSession = {
      songId: song.id,
      sessionId: newBehaviorSessionId(),
      totalSeconds: currentDurationSeconds(),
      listenedSeconds: 0,
      lastReportedSeconds: 0,
      lastAudioTime: audio.currentTime,
      lastTickMs: performance.now(),
      playSent: false,
    };
  }
  if (!playSession.playSent) {
    playSession.playSent = true;
    trackBehavior({
      songId: playSession.songId,
      action: 'play',
      sessionId: playSession.sessionId,
      playSeconds: 0,
      totalSeconds: playSession.totalSeconds,
    });
  }
  playSession.lastAudioTime = audio.currentTime;
  playSession.lastTickMs = performance.now();
};

const accumulatePlayProgress = (audio: HTMLAudioElement) => {
  if (!playSession || playSession.songId !== currentSong.value?.id) return;
  const now = performance.now();
  const deltaAudio = audio.currentTime - playSession.lastAudioTime;
  const deltaWall = (now - playSession.lastTickMs) / 1000;
  playSession.lastAudioTime = audio.currentTime;
  playSession.lastTickMs = now;
  // 正常 timeupdate 的增量；拖进度条/跳歌造成的跳变不计入真实播放时长。
  if (deltaAudio > 0 && deltaAudio <= Math.max(2.5, deltaWall + 1.5)) {
    playSession.listenedSeconds = Math.min(
      playSession.totalSeconds > 0 ? playSession.totalSeconds : Number.MAX_SAFE_INTEGER,
      playSession.listenedSeconds + deltaAudio
    );
  }
};

const reportPlayProgress = (action: 'progress' | 'complete' | 'skip' = 'progress') => {
  if (!playSession) return;
  // 少于 0.5 秒的误触不写入；complete 至少也要有真实播放时长。
  if (playSession.listenedSeconds < 0.5) return;
  if (action !== 'complete'
    && playSession.listenedSeconds - playSession.lastReportedSeconds < 0.5) return;
  const played = Math.round(playSession.listenedSeconds * 1000) / 1000;
  playSession.lastReportedSeconds = playSession.listenedSeconds;
  trackBehavior({
    songId: playSession.songId,
    action,
    sessionId: playSession.sessionId,
    playSeconds: played,
    totalSeconds: playSession.totalSeconds,
  });
};

const finishPlaySession = (action: 'progress' | 'complete' | 'skip' = 'progress') => {
  if (!playSession) return;
  reportPlayProgress(action);
  playSession = null;
};

const handleAudioPause = () => {
  if (audioRef.value) accumulatePlayProgress(audioRef.value);
  reportPlayProgress('progress');
};

const handlePageHide = () => {
  if (audioRef.value) accumulatePlayProgress(audioRef.value);
  reportPlayProgress('progress');
};

const loadCurrentPrevAndNext = async (val: any) => {
  if (!val) return;
  // 加载上一首和下一首的歌曲url
  let next = mainStore.playList[val.nextIndex];
  let prev = mainStore.playList[val.prevIndex];
  if (next && !next.url) {
    mainStore.setMusicData({ data: mainStore.playList, id: next.id, index: val.nextIndex, showMessage: false });
  }
  if (prev && !prev.url) {
    mainStore.setMusicData({ data: mainStore.playList, id: prev.id, index: val.prevIndex, showMessage: false });
  }
  localStorage.playList = JSON.stringify(mainStore.playList);
};
const requestSongData = async () => {
  const res = await mainStore.setMusicData({ data: mainStore.playList, id: mainStore.currentPlaySong.id, index: mainStore.currentPlayIndex });
  if (res.success) {
    audioRef.value?.load();
    localStorage.playList = JSON.stringify(mainStore.playList);
    resetState();
    if (mainStore.playing) {
      audioRef.value?.play();
    }
  }
}
watch(
  () => mainStore.currentPlaySong, (val, oldVal) => {
    if (!val) return;
    loadCurrentPrevAndNext(val);
    if (oldVal && val.id !== oldVal.id) {
      // 旧歌切走前先把这段真实聆听时长写到 behavior_log
      finishPlaySession('progress');
      // 检测当前是否正在播放
      if (!audioRef.value?.paused) {
        mainStore.playing = false;
      }
      // 重新加载媒体资源
      audioRef.value?.load();
      resetState();
      tryPlay();
    }
    document.title = val.name;
    // 如果url 没有加载重新获取
    if (!val.url) {
      requestSongData();
    }
  }, { immediate: true }
);
watch(() => mainStore.playList, (val) => {
  if (val.length === 0) {
    percentage.value = 0;
  }
});
/** 进度条/时间文字逐帧读同一个 audio.currentTime；拖动期间暂停写入，避免被 rAF 覆盖拖动值。 */
const syncProgressFromAudio = (force = false) => {
  const audio = audioRef.value;
  const durationMs = currentSong.value?.dt || 0;
  if (!audio || slideValueChange || durationMs <= 0) return;
  const time = Number.isFinite(audio.currentTime) ? audio.currentTime : 0;
  const pct = Math.max(0, Math.min(100, (time * 1000 / durationMs) * 100));
  percentage.value = Math.round(pct * 100) / 100;
  const second = Math.floor(time);
  if (force || second !== lastProgressSecond) {
    currentPlayTime.value = dayjs(time * 1000).format('mm:ss');
    lastProgressSecond = second;
  }
};
const progressRafStep = () => {
  if (!progressRafRunning) return;
  syncProgressFromAudio();
  progressRafId = requestAnimationFrame(progressRafStep);
};
const startProgressRaf = () => {
  if (progressRafRunning) return;
  progressRafRunning = true;
  progressRafId = requestAnimationFrame(progressRafStep);
};
const stopProgressRaf = (syncFinal = true) => {
  progressRafRunning = false;
  if (progressRafId) cancelAnimationFrame(progressRafId);
  progressRafId = 0;
  if (syncFinal) syncProgressFromAudio(true);
};
watch(() => mainStore.playing, (val) => {
  if (val) {
    tryPlay();
    startProgressRaf();
  } else {
    audioRef.value?.pause();
    stopProgressRaf();
  }
});
// 点击切换上一首
const handlePrevClick = async () => {
  if (isLoad) return;
  isLoad = true;
  // V3.1 修复：切歌链路抛异常时也必须复位 isLoad，否则上/下一首永久失效
  try {
    await mainStore.togglePrev();
  } finally {
    isLoad = false;
  }
};
// 点击切换下一首
const handleNextClick = async () => {
  if (isLoad) return;
  isLoad = true;
  try {
    await mainStore.toggleNext();
  } finally {
    isLoad = false;
  }
};
const resetState = () => {
  currentPlayTime.value = '00:00';
  percentage.value = 0;
  progressValue.value = 0;
  lastProgressSecond = -1;
  audioRef.value!.currentTime = 0;
  mainStore.playWaiting = true;
};
// 切换播放状态
const togglePlayStatus = async () => {
  if (audioRef.value?.paused) {
    tryPlay();
  } else {
    audioRef.value?.pause();
    mainStore.changePlaying(false);
  }
};
const tryPlay = () => {
  if (audioRef.value && audioRef.value!.readyState >= 2 && audioRef.value?.paused) {
    audioRef.value?.play();
  }
  mainStore.changePlaying(true);
};
const handleEnded = () => {
  if (audioRef.value) accumulatePlayProgress(audioRef.value);
  reportPlayProgress('complete');
  playSession = null;
  // 如果为单曲循环模式,则重新播放
  if (mainStore.playMode === 'singleLoop') {
    audioRef.value!.currentTime = 0;
    audioRef.value?.play();
  } else {
    mainStore.toggleNext();
  }
  obverser.emit('ended');
};
// 播放进度变化
const handleTimeupdate = (event: Event) => {
  if (triggerOriginalAudioTimeUpdate) {
    const target = event.target as HTMLAudioElement;
    accumulatePlayProgress(target);
    updatePlayTime(target.currentTime);
  }
};

const updatePlayTime = async (time: number, triggerPlay = false) => {
  // 正常播放期间由 rAF 逐帧刷新进度/时间；这里只处理显式 seek（如点歌词行），
  // 避免 timeupdate 的整数百分比把 rAF 的平滑值往回拉。
  if (triggerPlay) {
    currentPlayTime.value = dayjs(time * 1000).format('mm:ss');
    const durationMs = currentSong.value?.dt || 0;
    if (durationMs > 0) percentage.value = Math.round(((time * 1000) / durationMs) * 10000) / 100;
    tryPlay();
    await nextTick();
    if (audioRef.value) {
      audioRef.value!.currentTime = time;
    }
  }
  obverser.emit('timeUpdate', Math.round(time * 1000));
};
// 媒体的第一帧加载完成 url 可以正常播放
const handleLoadeddata = () => {
  if (mainStore.playing && audioRef.value?.paused) {
    audioRef.value?.play();
  }
};
//处理数据还未加载完成时,播放暂停
const handleWaiting = () => {
  mainStore.playWaiting = true;
};
// 因为缺少数据而暂停或延迟的状态结束，播放准备开始
const handlePlaying = () => {
  mainStore.playWaiting = false;
};
const MAX_RETRY_COUNT = 1; // 最大重试次数 
let retryCount = 0; // 当前重试次数
// V3.1 修复：换歌后重置重试计数（原实现一次失败后，后续每首歌只剩一次机会且永不重置）
watch(() => mainStore.currentPlaySong?.id, () => {
  retryCount = 0;
});
const handleError = () => {
  if (audioRef.value?.error?.code === 4 || audioRef.value?.error?.code === 2) {
    if (retryCount >= MAX_RETRY_COUNT) {
      // window.$message.error('重试次数已达上限，无法获取歌曲资源。');
      return;
    }
    window.$message.warning('歌曲资源过期,准备尝试重新获取');

    if (isLoad) return;
    isLoad = true;

    mainStore.setMusicData({ data: mainStore.playList, id: mainStore.currentPlaySong.id, index: mainStore.currentPlayIndex }).then(res => {
      localStorage.playList = JSON.stringify(mainStore.playList);
      isLoad = false;
      // 重新加载资源
      if (res.success) {
        audioRef.value?.load();
        resetState();
        if (mainStore.playing) {
          audioRef.value?.play();
        }
      }
    }).catch((error) => {
      console.error('Error while setting music data:', error);
      // V3.1 修复：重试失败也必须复位 isLoad，否则上/下一首永久失效
      isLoad = false;
    });

    retryCount++; // 增加重试次数
  }
};


// 处理鼠标在进度条上抬起或者按下操作
const handleSliderDone = () => {
  let currentClickTime = Math.round((currentSong.value?.dt * percentage.value) / 100);
  currentPlayTime.value = dayjs(currentClickTime).format('mm:ss');
  audioRef.value!.currentTime = currentClickTime / 1000;
  slideValueChange = false;
  // 进度 UI 立即恢复跟随 audio 的 timeupdate，不再依赖歌词滚动完成（无歌词/未展开详情时不发 scrollComplete）
  triggerOriginalAudioTimeUpdate = true;
  obverser.emit(
    'slideValueChange', Math.round(currentClickTime), true
  );
};
const handleSliderChange = () => {
  slideValueChange = true;
  let currentTime = (currentSong.value?.dt * percentage.value) / 100;
  currentPlayTime.value = dayjs(currentTime).format('mm:ss');
};
// 音量统一由 watcher 同步到真实 audio 元素（不能只改 UI/localStorage）
watch(volume, v => {
  localStorage.volume = String(v);
  if (audioRef.value) audioRef.value.volume = v / 100;
});
// 音量滑动选择器监听回调
const handleVolumeChange = (value: number) => {
  volume.value = value;
};
// 点击音量选择：非零时静音，当前为 0 恢复 100
const handleVolumeClick = () => {
  volume.value = volume.value === 0 ? 100 : 0;
};
// 点击切换播放模式
const handlePlayModeClick = () => {
  const playMode = mainStore.playMode;
  if (playMode === 'order') {
    mainStore.changePlayMode('random');
    window.$message.info('随机播放');
  } else if (playMode === 'random') {
    mainStore.changePlayMode('singleLoop');
    window.$message.info('单曲循环');
  } else {
    mainStore.changePlayMode('order');
    window.$message.info('顺序播放');
  }
};
// 点击空格播放
const handlePressSpace = (e: KeyboardEvent) => {
  // 正在输入框/可编辑区域中打字时，不拦截任何按键
  // （原实现无条件 preventDefault，会导致全站输入框无法输入字符）
  const target = e.target as HTMLElement | null;
  const isEditing = !!target && (
    target.tagName === 'INPUT'
    || target.tagName === 'TEXTAREA'
    || target.isContentEditable
  );
  if (isEditing) return;
  // 仅在真正执行「空格暂停/播放」时才阻止默认行为（避免页面滚动）
  if (e.code === 'Space' && mainStore.currentPlaySong) {
    e.preventDefault();
    togglePlayStatus();
  }
};
// 点击箭头打开歌曲详情
const handleArrowClick = () => {
  mainStore.toggleShowMusicDetail();
};
const likeSuccess = (like: boolean) => {
  mainStore.updatePlayListLike(like);
};
const handleLikeHeartClick = () => {
  heardLikeRef.value?.triggerLike();
};

onMounted(() => {
  if (audioRef.value) audioRef.value.volume = volume.value / 100;
  if (mainStore.playing) startProgressRaf();
  document.body.addEventListener('keypress', handlePressSpace);
  window.addEventListener('pagehide', handlePageHide);
  obverser.on('selectLyricPlay', (time) => {
    updatePlayTime(time, true);
  });
  obverser.on('scrollComplete', () => {
    triggerOriginalAudioTimeUpdate = true;
  });
});
onUnmounted(() => {
  stopProgressRaf(false);
  document.body.removeEventListener('keypress', handlePressSpace);
  window.removeEventListener('pagehide', handlePageHide);
  finishPlaySession('progress');
});
</script>
<template>

  <div class="footer-player overflow-hidden" style="">
    <!-- 整屏宽底栏底：app 整体是 82vw 居中，底栏两侧原本各留 9vw 露出背景图，
         这里用一层 fixed 底把底栏补到整屏宽（内容仍留在 82vw 之内） -->
    <div class="footer-fullbar" :style="fullbarStyle" />
    <div v-if="fullbarImageStyle" class="footer-fullbar-clip">
      <div class="footer-fullbar-img" :style="fullbarImageStyle" />
    </div>
    <div v-if="fullbarMaskStyle" class="footer-fullbar-mask" :style="fullbarMaskStyle" />
    <slider-bar v-show="mainStore.showMusicDetail"
      style="position: fixed;bottom: 54px;width: 75vw;z-index: 999;overflow: hidden;" width="75vw" v-model="percentage"
      :load-value="progressValue" @on-done="handleSliderDone" @change="handleSliderChange" />
    <div class="footer-content flex items-center p-2" :style="{
      transform: mainStore.showMusicDetail ? 'translateY(14px)' : 'translateY(0px)', padding: mainStore.showMusicDetail ? '0px' : '4px '
    }">
      <div v-if="isShow" :class="['overflow-hidden h-12', 'footer-song-block']">
        <div :style="activeStyle" class="transition-ease">
          <div class="flex items-center h-full">
            <div ref="triggerRef" class="relative" @click="handleArrowClick">
              <!-- 圆形封面：播放时旋转、暂停即停（与详情页唱片机联动一致）
                   空封面不渲染 img（空 src 会请求当前页面导致破图），用占位圆 -->
              <img v-if="currentSong?.al?.picUrl" crossorigin="anonymous"
                class="w-12 h-12 rounded-full overflow-hidden footer-cover-spin" :src="currentSong?.al?.picUrl"
                :preview-disabled="true"
                :style="{ filter: isHover ? 'blur(1px)' : 'none', animationPlayState: (mainStore.playing && !mainStore.playWaiting) ? 'running' : 'paused' }" />
              <div v-else
                class="w-12 h-12 rounded-full bg-gray-200 dark:bg-gray-200/30 flex items-center justify-center">
                <n-icon :size="20" class="opacity-50" :component="MusicalNotes" />
              </div>
              <transition v-show="isHover" name="fade">
                <div class="absolute top-0 left-0 z-10 w-12 h-12 rounded-full bg-black/60 flex-items-justify-center">
                  <n-icon :component="KeyboardArrowUpOutlined" size="35" color="white" />
                </div>
              </transition>
            </div>
            <div class="ml-4">
              <p class="flex items-center text-base">
                <n-ellipsis style="max-width: 150px">
                  {{ currentSong?.name }}
                </n-ellipsis>
                <heart-icon :id="mainStore.currentPlaySong.id" class="ml-2" :like="mainStore.currentPlaySong.like"
                  @like-success="likeSuccess" />
              </p>
              <n-ellipsis>
                <p>{{ formateSongsAuthor(currentSong?.ar || []) }}</p>
              </n-ellipsis>
            </div>
          </div>
          <div class="flex items-center h-12">
            <n-icon size="35" :component="KeyboardArrowDownOutlined" class="ml-4"
              @click="mainStore.setShowMusicDetail(false)" />
            <div class="ml-4">
              <div class="circleContainer" @click="handleLikeHeartClick">
                <heart-icon :id="mainStore.currentPlaySong.id" ref="heardLikeRef" :like="mainStore.currentPlaySong.like"
                  :size="25" :trigger-click="true" @like-success="likeSuccess" />
              </div>
            </div>
            <div class="ml-4 circleContainer" @click="subscribeModalRef?.show()">
              <n-icon :component="AddBoxOutlined" :size="20" />
            </div>
            <div class="ml-4 circleContainer" title="查看评论" @click="goCommentPage">
              <n-icon :component="ChatbubbleEllipsesOutline" :size="20" />
            </div>
            <div class="pl-4">
              <span class="mr-2 text-xs opacity-50">{{ currentPlayTime }}</span>
              <span>/</span>
              <span class="ml-2 text-xs opacity-50">
                <n-time format="mm:ss" :time="currentSong?.dt" />
              </span>
            </div>
          </div>
        </div>
      </div>
      <div
        :style="{ opacity: isShow ? '1' : '0.6', transform: mainStore.showMusicDetail ? 'translateY(14px)' : 'translateY(0px)' }"
        class="flex flex-col flex-1 items-center transition footer-center">
        <div v-if="!isShow" class="absolute z-50 w-full footer-player" />
        <div style="width:25%" class="flex justify-evenly items-center">
          <n-icon class="custom-icon" :size="22" :component="currentPlayModeIcon" @click="handlePlayModeClick" />
          <n-icon class="prev custom-icon" :size="22" :component="SkipPreviousSharp" @click="handlePrevClick" />
          <div
            class="flex justify-center items-center w-8 h-8  bg-neutral-200/60 hover:bg-neutral-200 dark:bg-slate-100/20 dark:hover:bg-slate-100/40 rounded-full"
            @click="togglePlayStatus">
            <n-icon :size="mainStore.playing ? 14 : 20" :component="mainStore.playing ? StopIcon : PlayArrowSharp" />
          </div>
          <n-icon class="next custom-icon" :size="22" :component="SkipNextSharp" @click="handleNextClick" />
        </div>
        <div class="flex items-center mt-1 footer-progress-row">
          <span v-show="isShow" class="mr-2 text-xs opacity-50">{{ currentPlayTime
          }}</span>
          <div class="flex flex-1 items-center footer-progress-wrap" :style="{ width: progressWidth + 'px' }">
            <slider-bar v-model="percentage" :load-value="progressValue" width="100%" @on-done="handleSliderDone"
              @change="handleSliderChange" />
          </div>
          <span v-show="isShow" class="ml-2 text-xs opacity-50">
            <n-time format="mm:ss" :time="currentSong?.dt" />
          </span>
        </div>
      </div>
      <div v-if="isShow" class="flex justify-end items-center footer-tools">
        <n-popover placement="bottom" trigger="hover" class="footer-volume">
          <template #trigger>
            <n-icon :component="volume === 0 ? VolumeOffRound : VolumeUpRound" :size="25" class="mr-2 custom-icon"
              @click="handleVolumeClick" />
          </template>
          <n-slider :value="volume" :tooltip="false" vertical style="height:100px" @update-value="handleVolumeChange" />
        </n-popover>
        <n-icon :component="List" :size="25" class="mr-2 custom-icon" @click="playListRef?.show()" />
      </div>
      <n-popover v-if="isShow" placement="top-end" trigger="click">
        <template #trigger>
          <div class="footer-more-btn" title="更多操作"><n-icon :component="EllipsisHorizontalOutline" :size="20" /></div>
        </template>
        <div class="footer-more-panel">
          <button type="button" @click="playListRef?.show()">播放列表</button>
          <button type="button" @click="handleVolumeClick()">{{ volume === 0 ? '取消静音' : '静音' }}</button>
        </div>
      </n-popover>
      <audio crossorigin="anonymous" ref="audioRef" id="audioEle" :src="currentSong?.url" preload="auto"
        @play="handlePlayStart" @pause="handleAudioPause"
        @timeupdate="handleTimeupdate" @ended="handleEnded" @playing="handlePlaying" @progress="updateBuffer"
        @loadeddata="handleLoadeddata" @error="handleError" @waiting="handleWaiting" />
    </div>
  </div>
  <music-detail v-if="mainStore.currentPlaySong?.id" ref="musicDetailRef" />
  <subscribe-play-list-modal v-if="mainStore.currentPlaySong?.id" ref="subscribeModalRef"
    :tracks="mainStore.currentPlaySong?.id" />
  <play-list ref="playListRef" />
</template>
<style scoped>
/* 底栏圆形封面旋转：播放中转动，暂停/缓冲时停在当前角度 */
.footer-cover-spin {
  animation: footer-cover-rotate 12s linear infinite;
  animation-play-state: paused;
  will-change: transform;
}

@keyframes footer-cover-rotate {
  to {
    transform: rotate(360deg);
  }
}

.footer-player {
  height: 68px;
  /* bottom:0px; */
  /* box-sizing: border-box; */
}

/* 整屏宽的底栏底（仅背景，不改变任何布局/功能） */
.footer-fullbar {
  position: fixed;
  left: 0;
  right: 0;
  bottom: 0;
  height: 68px;
  z-index: 0;
  pointer-events: none;
}

/* 底栏"窗口"：把按播放页几何摆放的背景层裁成最下面 68px */
.footer-fullbar-clip {
  position: fixed;
  left: 0;
  right: 0;
  bottom: 0;
  height: 68px;
  overflow: hidden;
  z-index: 0;
  pointer-events: none;
}

/* 播放态底栏的背景图层（几何由内联样式给出，与播放页一致） */
.footer-fullbar-img {
  position: absolute;
  z-index: 0;
  pointer-events: none;
}

/* 播放态底栏的压暗层（与播放页遮罩同档） */
.footer-fullbar-mask {
  position: fixed;
  left: 0;
  right: 0;
  bottom: 0;
  height: 68px;
  z-index: 0;
  pointer-events: none;
}

/* 底栏内容压在底色之上 */
.footer-content {
  position: relative;
  z-index: 1;
}

/* footer slider 用 width="100%"；SliderBar 根节点需要有宽度，内部百分比轨道才有参照 */
.footer-progress-wrap :deep(.group) {
  width: 100%;
  min-width: 0;
}

:deep(.custom-icon:hover) {
  color: v-bind(primaryColor);
}

:deep(.n-icon) {
  cursor: pointer;
}

.transition-ease {
  transition: transform .6s ease;
}

.circleContainer {
  @apply w-10 h-10 rounded-full border border-gray-200 dark:border-gray-200/30 border-solid hover:bg-gray-100 dark:hover:bg-gray-100/20 flex-items-justify-center;
}

/* ===== 2e 窗口尺寸适配：底栏控制区也随窗口宽度收紧 ===== */
@media (max-width: 1199px) {
  .footer-song-block { max-width: 210px; }
  .footer-progress-row { width: 100%; max-width: 460px; min-width: 0; }
  .footer-progress-wrap { width: 100% !important; max-width: 460px; }
}

@media (max-width: 767px) {
  .footer-song-block { display: none; }
  .footer-center { min-width: 0; }
  .footer-progress-wrap { min-width: 0; }
  .footer-progress-row { max-width: none; }
  .footer-content { padding-left: 8px !important; padding-right: 8px !important; }
  .footer-progress-wrap { max-width: none; }
  .footer-tools { margin-left: 4px; }
  .footer-volume { display: none !important; }
}

@media (max-width: 479px) {
  .footer-center > div:first-child { width: 100% !important; }
  .footer-tools { display: none !important; }
  .footer-more-btn { display: flex !important; align-items: center; justify-content: center; flex: none; width: 28px; height: 28px; margin-left: 4px; border-radius: 50%; cursor: pointer; color: inherit; }
}

.footer-more-btn { display: none; }
.footer-more-panel { display: flex; flex-direction: column; gap: 4px; min-width: 106px; }
.footer-more-panel button { padding: 7px 9px; border: 0; border-radius: 6px; background: transparent; color: inherit; font: inherit; font-size: 13px; text-align: left; cursor: pointer; }
.footer-more-panel button:hover { background: rgba(128,128,128,.12); }

/* 2e 极端比例：高度 <500 时控制条用半透明玻璃条浮在底部 */
@media (max-height: 499px) {
  .footer-player {
    position: fixed;
    left: 0;
    right: 0;
    bottom: 0;
    z-index: 1002;
    height: 68px;
    border-top: 1px solid rgba(255, 255, 255, .18);
    box-shadow: 0 -8px 24px rgba(0, 0, 0, .18);
    background: rgba(18, 20, 28, .32);
    backdrop-filter: blur(14px);
    -webkit-backdrop-filter: blur(14px);
  }
  .footer-fullbar { opacity: .55; }
}
</style>
