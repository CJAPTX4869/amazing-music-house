<template>
  <div class="online-page">
    <div class="ops-head">
      <h2>用户运维管理</h2>
      <div class="ops-head-right">
        <span class="refresh-at">更新于 {{ updatedAt }}</span>
        <el-switch v-model="auto" active-text="自动刷新" />
        <el-button type="primary" size="small" :loading="loading" @click="refreshAll">立即刷新</el-button>
      </div>
    </div>

    <!-- ============ 整体状况（与运维状态页同源） ============ -->
    <h3 class="sec-title">整体状况</h3>
    <OpsPanels ref="panels" :auto="auto" @refreshed="onPanelRefreshed" />

    <!-- ============ 在线客户端（详细） ============ -->
    <h3 class="sec-title">在线客户端（90 秒内有活动）</h3>
    <el-alert type="info" :closable="false" style="margin-bottom:14px"
              title="统计规则：每个客户端登录后，只要 90 秒内有任意请求即视为在线；完全离线 90 秒后自动从列表消失。查看者本人不计入（避免自指噪音），其他用户不受影响。" />

    <div class="total-bar">
      <el-tag type="success" effect="dark" size="large">在线 {{ online.onlineCount ?? 0 }}</el-tag>
      <el-tag effect="plain" size="large">总用户 {{ online.total ?? 0 }}</el-tag>
      <span class="muted">网页端 {{ cnt('web') }} · 管理后台 {{ cnt('admin') }} · 桌面端 {{ cnt('desktop') }} · 移动端 {{ cnt('mobile') }}</span>
    </div>

    <el-row :gutter="14" class="mt14">
      <el-col :span="12" v-for="p in online.platforms || []" :key="p.key">
        <el-card shadow="never" :class="p.online ? 'plat online' : 'plat offline'">
          <template #header>
            <div class="plat-head">
              <span class="dot"></span>
              <b>{{ p.label }}</b>
              <span class="plat-state">{{ p.online ? '● 在线 ' + p.count + ' 人' : '○ 离线' }}</span>
            </div>
          </template>
          <div v-if="!p.users || !p.users.length" class="plat-empty">暂无设备接入</div>
          <div v-for="u in p.users || []" :key="p.key + u.userId" class="user-card">
            <!-- 头像：后端公开接口 /api/users/{id}/avatar，无头像时显示首字 -->
            <el-avatar :size="48" :src="avatarSrc(u)" @error="() => true">
              {{ (u.nickname || u.username || '?').slice(0, 1) }}
            </el-avatar>
            <div class="user-info">
              <div class="user-name">
                {{ u.nickname || u.username }}
                <el-tag size="small" effect="plain" style="margin-left:6px">已登录</el-tag>
                <el-tag size="small" effect="dark" style="margin-left:4px">{{ p.label }}</el-tag>
              </div>
              <div class="user-line">
                <span class="muted">账号</span> {{ u.username }}
                <el-divider direction="vertical" />
                <span class="muted">用户ID</span> {{ u.userId }}
              </div>
              <div class="user-line">
                <span class="muted">IP:端口</span>
                <b>{{ u.ip }}:{{ u.port }}</b>
              </div>
              <div class="user-line">
                <span class="muted">最后活跃</span> {{ ago(u.lastSeenMs) }}
                <el-divider direction="vertical" />
                <span class="muted">精确时间</span> {{ clock(u.lastSeenMs) }}
              </div>
              <div class="user-line">
                <span class="muted">剩余在线窗口</span>
                <b :class="{ expiring: remainSec(u.lastSeenMs) < 30 }">{{ remainSec(u.lastSeenMs) }} 秒</b>
                <el-divider direction="vertical" />
                <span class="muted">90 秒无请求将自动离线</span>
              </div>
            </div>
          </div>
        </el-card>
      </el-col>
    </el-row>

    <!-- ============ 用户状态总表（全部用户，含离线） ============ -->
    <el-card shadow="never" class="mt14">
      <template #header>
        <div class="table-head">
          <b>用户状态总表</b>
          <div class="table-tools">
            <el-radio-group v-model="filterMode" size="small">
              <el-radio-button label="all">全部 {{ (online.users || []).length }}</el-radio-button>
              <el-radio-button label="online">在线 {{ online.onlineCount ?? 0 }}</el-radio-button>
              <el-radio-button label="offline">离线 {{ (online.users || []).length - (online.onlineCount ?? 0) }}</el-radio-button>
            </el-radio-group>
            <el-input v-model="keyword" placeholder="搜索昵称 / 账号" size="small" clearable
                      style="width:180px;margin-left:10px" />
          </div>
        </div>
      </template>
      <el-table :data="filteredUsers" size="small" :row-class-name="rowClass">
        <el-table-column label="用户" min-width="180">
          <template #default="{ row }">
            <div class="cell-user">
              <el-avatar :size="32" :src="avatarSrc(row)" @error="() => true">
                {{ (row.nickname || row.username || '?').slice(0, 1) }}
              </el-avatar>
              <div class="cell-user-text">
                <div>{{ row.nickname || row.username }}
                  <el-tag v-if="row.role === 1" size="small" type="warning" effect="plain">管理员</el-tag>
                </div>
                <div class="cell-sub">@{{ row.username }}</div>
              </div>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="在线状态" width="110">
          <template #default="{ row }">
            <span class="state" :class="row.online ? 'on' : 'off'">
              {{ row.online ? '● 在线' : '○ 离线' }}
            </span>
          </template>
        </el-table-column>
        <el-table-column label="最近平台" width="100">
          <template #default="{ row }">
            {{ row.platforms || '—' }}
          </template>
        </el-table-column>
        <el-table-column label="IP:端口" width="150">
          <template #default="{ row }">
            {{ row.ip ? row.ip + ':' + row.port : '—' }}
          </template>
        </el-table-column>
        <el-table-column label="最后活跃" min-width="140">
          <template #default="{ row }">
            {{ row.lastSeenMs ? ago(row.lastSeenMs) + '（' + clock(row.lastSeenMs) + '）' : '从未活跃' }}
          </template>
        </el-table-column>
        <el-table-column label="注册时间" width="110">
          <template #default="{ row }">
            {{ (row.createTime || '').slice(0, 10) || '—' }}
          </template>
        </el-table-column>
      </el-table>
    </el-card>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from 'vue'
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

const platforms = computed(() => online.value.platforms || [])
const filterMode = ref<'all' | 'online' | 'offline'>('all')
const keyword = ref('')
const filteredUsers = computed(() => {
  let list = online.value.users || []
  if (filterMode.value === 'online') list = list.filter((u: any) => u.online)
  if (filterMode.value === 'offline') list = list.filter((u: any) => !u.online)
  const k = keyword.value.trim().toLowerCase()
  if (k) list = list.filter((u: any) =>
    (u.nickname || '').toLowerCase().includes(k) || (u.username || '').toLowerCase().includes(k))
  return list
})
function rowClass({ row }: { row: any }) {
  return row.online ? 'row-online' : 'row-offline'
}
function cnt(key: string) {
  const p = platforms.value.find((x: any) => x.key === key)
  return p ? p.count : 0
}
function avatarSrc(u: any) {
  return u.avatar ? `/api/users/${u.userId}/avatar` : ''
}
function ago(ms: number) {
  const sec = Math.max(0, Math.round((Date.now() - ms) / 1000))
  return sec < 60 ? sec + ' 秒前' : Math.floor(sec / 60) + ' 分钟前'
}
function clock(ms: number) {
  return new Date(ms).toLocaleTimeString('zh-CN', { hour12: false })
}
function remainSec(ms: number) {
  return Math.max(0, 90 - Math.round((Date.now() - ms) / 1000))
}

onMounted(() => {
  loadOnline()
  timer = window.setInterval(() => auto.value && loadOnline(), 5000)
})
onUnmounted(() => timer && clearInterval(timer))
</script>

<style scoped lang="scss">
.online-page { padding: 4px; }
.ops-head {
  display: flex; align-items: center; justify-content: space-between; margin-bottom: 12px;
  h2 { margin: 0; }
  .ops-head-right { display: flex; align-items: center; gap: 12px; .refresh-at { color: #909399; font-size: 12px; } }
}
.sec-title { margin: 18px 0 10px; font-size: 16px; }
.total-bar {
  display: flex; align-items: center; gap: 14px; margin-bottom: 14px;
  .muted { color: #909399; font-size: 13px; }
}
.mt14 { margin-top: 14px; }
.plat {
  min-height: 120px;
  &.online { border-color: #b3e19d; background: #f0f9eb; }
  &.offline { background: #fafafa; }
  .plat-head { display: flex; align-items: center; gap: 8px;
    .dot { width: 9px; height: 9px; border-radius: 50%; background: #c0c4cc; }
    .plat-state { margin-left: auto; font-size: 12px; color: #909399; } }
  &.online .plat-head .dot { background: #67c23a; box-shadow: 0 0 8px #67c23a; }
  .plat-empty { color: #c0c4cc; font-size: 13px; text-align: center; padding: 22px 0; }
}
.table-head { display: flex; align-items: center; justify-content: space-between;
  .table-tools { display: flex; align-items: center; } }
.cell-user { display: flex; align-items: center; gap: 8px;
  .cell-user-text { line-height: 1.3; .cell-sub { font-size: 12px; color: #909399; } } }
.state.on { color: #67c23a; font-weight: 600; }
.state.off { color: #c0c4cc; }
:deep(.row-online) { background: #f0f9eb; }
.user-card {
  display: flex; gap: 12px; padding: 10px 6px; border-bottom: 1px dashed #ebeef5;
  &:last-child { border-bottom: none; }
  .user-info { flex: 1; min-width: 0;
    .user-name { font-weight: 600; }
    .user-line { font-size: 13px; color: #606266; padding-top: 3px;
      .muted { color: #909399; margin-right: 4px; } b { font-family: Consolas, monospace; }
      .expiring { color: #e6a23c; } } }
}
</style>
