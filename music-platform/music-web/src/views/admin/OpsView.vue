<template>
  <div class="ops-page">
    <div class="ops-head">
      <h2>运维状态</h2>
      <div class="ops-head-right">
        <span class="refresh-at">更新于 {{ updatedAt }}</span>
        <el-switch v-model="auto" active-text="自动刷新" />
        <el-button type="primary" size="small" :loading="loading" @click="refreshAll">立即刷新</el-button>
      </div>
    </div>

    <!-- ============ 整体状况面板（共享组件） ============ -->
    <OpsPanels ref="panels" :auto="auto" @refreshed="onPanelRefreshed" />

    <!-- ============ 在线客户端 ============ -->
    <el-row :gutter="14" class="mt14">
      <el-col :span="24">
        <el-card shadow="never">
          <template #header>
            在线客户端（90 秒内有活动）
      <el-tag size="small" style="margin-left:8px" type="success">总在线 {{ online.onlineCount ?? 0 }}</el-tag>
          </template>
          <el-alert type="info" :closable="false" style="margin-bottom:10px"
                    title="查看者本人不计入；需要更详细的用户状态请前往『用户运维管理』页。" />
          <el-row :gutter="14">
            <el-col :span="8" v-for="p in online.platforms || []" :key="p.key">
              <div class="plat-card" :class="p.online ? 'is-online' : 'is-offline'">
                <div class="plat-head">
                  <span class="dot"></span>
                  <b>{{ p.label }}</b>
                  <span class="plat-state">{{ p.online ? '● 在线 ' + p.count + ' 人' : '○ 离线' }}</span>
                </div>
                <div v-if="p.users && p.users.length" class="plat-users">
                  <div v-for="u in p.users" :key="u.platform + u.userId" class="plat-user">
                    {{ u.nickname || u.username }} <span class="muted">@ {{ u.ip }}</span>
                  </div>
                </div>
                <div v-else class="plat-empty">暂无设备接入</div>
              </div>
            </el-col>
          </el-row>
        </el-card>
      </el-col>
    </el-row>
  </div>
</template>

<script setup lang="ts">
import { onMounted, onUnmounted, ref } from 'vue'
import { opsOnline } from '@/api/admin'
import OpsPanels from '@/components/OpsPanels.vue'

const panels = ref<InstanceType<typeof OpsPanels> | null>(null)
const online = ref<Record<string, any>>({})
const loading = ref(false)
const auto = ref(true)
const updatedAt = ref('')
let timer: number | undefined

async function loadOnline() {
  loading.value = true
  try {
    online.value = await opsOnline()
    updatedAt.value = new Date().toLocaleTimeString()
  } finally {
    loading.value = false
  }
}

function refreshAll() {
  panels.value?.load()
  loadOnline()
}

function onPanelRefreshed() {
  updatedAt.value = new Date().toLocaleTimeString()
}

onMounted(() => {
  loadOnline()
  timer = window.setInterval(() => auto.value && loadOnline(), 5000)
})
onUnmounted(() => timer && clearInterval(timer))
</script>

<style scoped lang="scss">
.ops-page { padding: 4px; }
.ops-head {
  display: flex; align-items: center; justify-content: space-between; margin-bottom: 14px;
  h2 { margin: 0; }
  .ops-head-right { display: flex; align-items: center; gap: 12px; .refresh-at { color: #909399; font-size: 12px; } }
}
.mt14 { margin-top: 14px; }
.plat-card { border: 1px solid #e4e7ed; border-radius: 10px; padding: 12px 14px; min-height: 84px;
  &.is-online { border-color: #b3e19d; background: #f0f9eb; }
  &.is-offline { background: #fafafa; }
  .plat-head { display: flex; align-items: center; gap: 8px;
    .dot { width: 8px; height: 8px; border-radius: 50%; background: #c0c4cc; }
    .plat-state { margin-left: auto; font-size: 12px; color: #909399; } }
  &.is-online .dot { background: #67c23a; box-shadow: 0 0 6px #67c23a; }
  .plat-users { margin-top: 8px; font-size: 13px;
    .plat-user { padding: 2px 0; } .muted { color: #909399; font-size: 12px; } }
  .plat-empty { margin-top: 10px; color: #c0c4cc; font-size: 12px; text-align: center; } }
</style>
