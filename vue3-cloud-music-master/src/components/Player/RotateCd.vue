<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue';
import { MusicalNotes } from '@vicons/ionicons5';
import { useMainStore } from '@/stores/main';
import useThemeStyle from '@/hook/useThemeStyle';
import playBar from '@/assets/img/play-bar.png';
import sheenUrl from '@/assets/img/record-sheen-v8.png';
import { extractCoverPalette, neutralPalette, rgbCss, rgbTriplet, type DiscPalette } from '@/utils/discPalette';

let rotate = ref(0);
let cancelAnimationFrameId: number;
const mainStore = useMainStore();
const { baseColor } = useThemeStyle();
// 封面兜底：部分歌曲专辑信息不全（al 缺失或 picUrl 为空）时用占位图标，避免破图
const coverUrl = computed(() => mainStore.currentPlaySong?.al?.picUrl || '');

/* ---------- V8 唱盘：封面 k-means 取色 ---------- */
const v8Palette = ref<DiscPalette>(neutralPalette());
const coverImgRef = ref<HTMLImageElement | null>(null);
const v8Switching = ref(false);
let v8SwitchTimer: number | undefined;

const v8Style = computed(() => ({
  '--v8-bg0': rgbCss(v8Palette.value.bg0),
  '--v8-bg1': rgbCss(v8Palette.value.bg1),
  '--v8-disc': rgbTriplet(v8Palette.value.disc),
  '--v8-line': rgbTriplet(v8Palette.value.line),
  '--v8-accent': rgbTriplet(v8Palette.value.accent),
  '--v8-sheen': `url("${sheenUrl}")`,
}));

const v8TintStyle = computed(() => {
  const p = v8Palette.value;
  return {
    background: `linear-gradient(158deg, ${rgbCss(p.top)} 0%, ${rgbCss(p.core)} 30%, ${rgbCss(p.mid)} 58%, ${rgbCss(p.low)} 100%)`,
  };
});

const applyPaletteFromImage = (img: HTMLImageElement | null) => {
  if (!img || !img.complete || !img.naturalWidth) return;
  v8Palette.value = extractCoverPalette(img);
};

const handleCoverLoad = (event: Event) => {
  applyPaletteFromImage(event.target as HTMLImageElement);
};

watch(coverUrl, async () => {
  v8Palette.value = neutralPalette();
  v8Switching.value = false;
  clearTimeout(v8SwitchTimer);
  v8SwitchTimer = window.setTimeout(() => {
    v8Switching.value = true;
    v8SwitchTimer = window.setTimeout(() => { v8Switching.value = false; }, 660);
  }, 20);
  await nextTick();
  applyPaletteFromImage(coverImgRef.value);
});

onMounted(() => {
  applyPaletteFromImage(coverImgRef.value);
});

gameLoopStart();

function gameLoopStart() {
  watch([() => mainStore.playing, () => mainStore.playWaiting], ([playing, playWaiting]) => {
    if (playing && !playWaiting) {
      cancelAnimationFrame(cancelAnimationFrameId);
      cancelAnimationFrameId = window.requestAnimationFrame(loopSetRotate);
    } else {
      window.cancelAnimationFrame(cancelAnimationFrameId);
    }
  });
}

let start: undefined | number;
const loopSetRotate = (timestamp: number) => {
  if (start === undefined) {
    start = timestamp;
  }
  const elapsed = timestamp - start;
  if (elapsed > 1000) { // 在一秒后推进角度
    rotate.value = rotate.value + 12;
    start = timestamp;
  }
  cancelAnimationFrameId = window.requestAnimationFrame(loopSetRotate);
};

onBeforeUnmount(() => {
  clearTimeout(v8SwitchTimer);
  window.cancelAnimationFrame(cancelAnimationFrameId);
});
</script>

<template>
  <div class="wrapContainer" :style="v8Style">
    <!-- 唱针独立于唱片主题：换盘不换唱针，V8 / V14 都保留 -->
    <div class="playerBarContainer" :style="{ transform: mainStore.playing ? 'rotate(0deg)' : 'rotate(-40deg)' }">
      <img :src="playBar" class="playBar" alt="">
      <div class="playBarSupport">
        <div class="center">
          <div class="dot" />
        </div>
      </div>
    </div>
    <!-- ===== V8：AI sheen 反射材质 + 封面聚类色板 + 八层玻璃唱片 ===== -->
    <div class="disc-v8-stage" :class="{ 'is-paused': !mainStore.playing, 'v8-switching': v8Switching }">
      <div class="disc-v8">
        <div class="disc-v8-rotor" :style="{ transform: `rotate(${rotate}deg)` }">
          <div class="disc-v8-body"></div>
          <div class="disc-v8-grooves"></div>
          <div class="disc-v8-cover">
            <img v-if="coverUrl" ref="coverImgRef" crossorigin="anonymous" :src="coverUrl" alt="专辑封面" @load="handleCoverLoad">
            <div v-else class="disc-v8-coverFallback">
              <n-icon :component="MusicalNotes" :size="36" />
            </div>
          </div>
          <!-- V8 的 sheen 材质也属于盘面，随盘旋转；最外层 specular 保持固定光源感 -->
          <img class="disc-v8-sheen disc-v8-sheen--rotating" :src="sheenUrl" alt="" aria-hidden="true">
          <div class="disc-v8-sheen-tint" :style="v8TintStyle"></div>
        </div>
        <!-- 固定光源：与旋转的材质叠出真实唱片的双层反光 -->
        <img class="disc-v8-sheen disc-v8-sheen--fixed" :src="sheenUrl" alt="" aria-hidden="true">
        <div class="disc-v8-specular"></div>
        <div class="disc-v8-sweep"></div>
        <div class="disc-v8-outer-rim"></div>
      </div>
    </div>
  </div>
</template>

<style lang="less" scoped>
.wrapContainer {
  position: relative;
  flex: none;
  /* 唱片尺寸随视口缩放：窗口与全屏下唱片、唱针的相对位置保持一致
     （32vw ≈ 参考图里唱片占窗口宽度的比例，窄窗下限 200px 防止挤没） */
  --cd-size: clamp(210px, 34vw, 400px);
  --groove-gap: calc(var(--cd-size) / 36);
  width: var(--cd-size);
  height: var(--cd-size);

  /* 唱针：支点在唱片左上方，播放时压在唱片上，暂停时甩开（仅 V14 经典盘） */
  .playerBarContainer {
    position: absolute;
    top: calc(var(--cd-size) * -0.21);
    left: calc(var(--cd-size) * 0.46);
    width: calc(var(--cd-size) * 0.29);
    height: calc(var(--cd-size) * 0.44);
    z-index: 3;
    transform-origin: 0 0;
    transition: transform 300ms linear;
    transform: rotate(0deg);

    >img {
      position: absolute;
      width: 100%;
      height: 100%;
    }

    .playBarSupport {
      position: absolute;
      left: 0;
      top: 0;
      width: calc(var(--cd-size) * 0.076);
      height: calc(var(--cd-size) * 0.076);
      z-index: 4;
      background: #E4E4E4;
      border-radius: 50%;
      transform: translate(-30%, -35%);

      .center {
        position: absolute;
        top: 0;
        left: 0;
        right: 0;
        bottom: 0;
        margin: auto;
        width: 58%;
        height: 58%;
        border-radius: 50%;
        background: #FFFFFF;

        .dot {
          position: absolute;
          top: 0;
          left: 0;
          right: 0;
          bottom: 0;
          margin: auto;
          width: 34%;
          height: 34%;
          background: #E4E4E4;
          border-radius: 50%;
        }
      }
    }
  }

  >.cd {
    position: absolute;
    top: 0;
    left: 0;
    width: 100%;
    height: 100%;
    border-radius: 50%;
    box-sizing: border-box;
    padding: calc(var(--cd-size) * 0.03);
    z-index: 2;

    .blackCenter {
      position: relative;
      width: 100%;
      height: 100%;
      border-radius: 50%;
      background: #000;
      box-shadow: 0px 0px 6px 5px #000;
      transition: transform 1s linear;

      .circleItem {
        position: absolute;
        top: 0;
        left: 0;
        right: 0;
        bottom: 0;
        margin: auto;
        width: calc(100% - (var(--i) - 1) * var(--groove-gap));
        height: calc(100% - (var(--i) - 1) * var(--groove-gap));
        border: 1px solid rgba(255, 255, 255, .05);
      }
    }

    .imgBg {
      position: absolute;
      top: 0;
      left: 0;
      right: 0;
      bottom: 0;
      margin: auto;
      width: 62%;
      height: 62%;
      border-radius: 50%;
      overflow: hidden;
      z-index: 6;
      box-shadow: 0 0 0 1px rgba(255, 255, 255, .1);

      img {
        display: block;
        width: 100%;
        height: 100%;
        object-fit: cover;
        border-radius: 50%;
        background: v-bind(baseColor);
      }

      .coverFallback {
        width: 100%;
        height: 100%;
        display: flex;
        align-items: center;
        justify-content: center;
        background: #2a2a2e;
        color: rgba(255, 255, 255, .5);
      }
    }

    .blackCenter::after {
      content: '';
      display: block;
      position: absolute;
      top: 50%;
      left: 50%;
      width: 100%;
      height: 100%;
      transform: translate(-50%, -50%);
      border-radius: 50%;
      background: conic-gradient(transparent 0deg 10deg,
          rgba(255, 255, 255, .1) 40deg 45deg,
          transparent 75deg 190deg,
          rgba(255, 255, 255, .1) 220deg 225deg,
          transparent 255deg 360deg);
    }

    .blackCenter::before {
      content: '';
      display: block;
      position: absolute;
      top: 0;
      left: 0;
      width: 100%;
      height: 100%;
      border-radius: 50%;
      background: repeating-radial-gradient(circle, darkkhaki, darkkhaki, 1px, transparent 1px, transparent 5px);
      opacity: .06;
    }
  }
}

.cd-dark {
  background: rgb(28, 28, 32);
}

.cd-light {
  background: #DBDCDA;
}

/* ================= V8 唱片（移植自设计稿 v8.html） ================= */
.disc-v8-stage {
  position: relative;
  width: 100%;
  height: 100%;
  isolation: isolate;
}

.disc-v8-stage::before {
  content: '';
  position: absolute;
  inset: 7%;
  border-radius: 50%;
  background: rgba(var(--v8-accent), .28);
  filter: blur(44px);
  pointer-events: none;
  z-index: 0;
}

.disc-v8 {
  position: absolute;
  inset: 0;
  border-radius: 50%;
  overflow: hidden;
  isolation: isolate;
  /* V8 设计稿的 player 背景以圆形载体落到独立唱盘上，浅色主题下也保留玻璃盘对比 */
  background: radial-gradient(circle at 50% 42%, var(--v8-bg0) 0%, var(--v8-bg1) 78%);
  box-shadow: 0 18px 44px rgba(0, 0, 0, .38);
  z-index: 1;
}

.disc-v8-body {
  position: absolute;
  inset: 0;
  border-radius: 50%;
  background:
    radial-gradient(circle at 50% 47%, rgba(var(--v8-disc), .13) 0%, rgba(var(--v8-disc), .055) 56%, transparent 70%),
    radial-gradient(circle at 50% 50%, transparent 64%, rgba(var(--v8-disc), .15) 86%, rgba(0, 0, 0, .24) 100%),
    linear-gradient(148deg, rgba(255, 255, 255, .075) 0%, transparent 36%, rgba(0, 0, 0, .10) 70%, rgba(0, 0, 0, .20) 100%);
}

.disc-v8-rotor {
  position: absolute;
  inset: 0;
  border-radius: 50%;
  will-change: transform;
  transition: transform 1s linear;
}

.disc-v8-grooves {
  position: absolute;
  inset: 0;
  border-radius: 50%;
  background:
    repeating-radial-gradient(circle at 50% 50%,
      rgba(var(--v8-line), .052) 0 .65px, transparent .65px 3.1px),
    repeating-radial-gradient(circle at 50% 50%,
      rgba(255, 255, 255, .022) 0 1px, transparent 1px 9px);
  -webkit-mask: radial-gradient(circle closest-side, transparent 69.5%, #000 71%, #000 95.5%, transparent 98.6%);
  mask: radial-gradient(circle closest-side, transparent 69.5%, #000 71%, #000 95.5%, transparent 98.6%);
}

.disc-v8-cover {
  position: absolute;
  inset: 0;
  margin: auto;
  width: 70%;
  height: 70%;
  border-radius: 50%;
  overflow: hidden;
  background: #20242d;
  box-shadow:
    0 0 0 1px rgba(255, 255, 255, .58),
    0 0 0 3px rgba(0, 0, 0, .14),
    0 12px 28px rgba(0, 0, 0, .42);
  z-index: 1;
}

.disc-v8-cover::after {
  content: '';
  position: absolute;
  inset: 0;
  border-radius: 50%;
  pointer-events: none;
  box-shadow: inset 0 0 0 1px rgba(255, 255, 255, .22), inset 0 -18px 34px rgba(0, 0, 0, .14);
}

.disc-v8-cover img {
  position: absolute;
  inset: 0;
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
}

.disc-v8-coverFallback {
  width: 100%;
  height: 100%;
  display: flex;
  align-items: center;
  justify-content: center;
  background: #20242d;
  color: rgba(255, 255, 255, .55);
}

.v8-switching .disc-v8-cover {
  animation: v8-cover-pulse 560ms cubic-bezier(.4, 0, .2, 1);
}

@keyframes v8-cover-pulse {
  0% { transform: scale(1); }
  34% { transform: scale(.962); }
  100% { transform: scale(1); }
}

/* AI 生成并抠出的真实反射材质：固定光源，不随盘转 */
.disc-v8-sheen {
  position: absolute;
  inset: 0;
  width: 100%;
  height: 100%;
  object-fit: contain;
  pointer-events: none;
  mix-blend-mode: screen;
  transition: opacity 520ms cubic-bezier(.4, 0, .2, 1);
  filter: saturate(.90) contrast(1.03);
  z-index: 2;
}

.disc-v8-sheen--rotating {
  opacity: .36;
}

.disc-v8-sheen--fixed {
  opacity: .52;
  z-index: 2;
}

.is-paused .disc-v8-sheen--rotating {
  opacity: .24;
}

.is-paused .disc-v8-sheen--fixed {
  opacity: .34;
}

.disc-v8-sheen-tint {
  position: absolute;
  inset: 0;
  pointer-events: none;
  mix-blend-mode: screen;
  opacity: .26;
  -webkit-mask: var(--v8-sheen) center / 100% 100% no-repeat;
  mask: var(--v8-sheen) center / 100% 100% no-repeat;
  transition: opacity 520ms cubic-bezier(.4, 0, .2, 1);
  z-index: 2;
}

.is-paused .disc-v8-sheen-tint {
  opacity: .15;
}

.disc-v8-outer-rim {
  position: absolute;
  inset: 0;
  border-radius: 50%;
  pointer-events: none;
  box-shadow:
    inset 0 0 0 1px rgba(255, 255, 255, .13),
    inset 0 0 26px rgba(255, 255, 255, .045),
    0 0 34px rgba(var(--v8-accent), .13);
  z-index: 3;
}

.disc-v8-specular {
  position: absolute;
  inset: 0;
  border-radius: 50%;
  pointer-events: none;
  opacity: .75;
  background: radial-gradient(circle at 67% 29%, rgba(255, 255, 255, .16), transparent 23%);
  z-index: 3;
}

.disc-v8-sweep {
  position: absolute;
  inset: 0;
  border-radius: 50%;
  pointer-events: none;
  opacity: 0;
  mix-blend-mode: screen;
  background: conic-gradient(from 198deg, transparent 0 68%, rgba(255, 255, 255, .30) 80%, rgba(var(--v8-accent), .16) 88%, transparent 98%);
  -webkit-mask: radial-gradient(circle closest-side, transparent 69%, #000 71%, #000 96%, transparent 99%);
  mask: radial-gradient(circle closest-side, transparent 69%, #000 71%, #000 96%, transparent 99%);
  z-index: 3;
}

.v8-switching .disc-v8-sweep {
  animation: v8-sweep 640ms cubic-bezier(.4, 0, .2, 1);
}

@keyframes v8-sweep {
  0% { opacity: 0; transform: rotate(-14deg); }
  28% { opacity: .85; }
  100% { opacity: 0; transform: rotate(12deg); }
}
</style>
