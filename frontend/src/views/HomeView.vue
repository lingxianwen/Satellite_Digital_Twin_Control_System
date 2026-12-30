<template>
  <div class="home-page">
    <header class="top-bar">
      <div>
        <h1>卫星数字孪生测控系统</h1>
        <p>Satellite Digital Twin Control System</p>
      </div>

      <div class="user-box">
        <span>当前用户：<strong>{{ username }}</strong></span>
        <span class="role-pill" :class="`role-${role}`">{{ roleLabel }}</span>
        <button type="button" class="ghost-btn" @click="openAccessModal('matrix')">角色权限</button>
        <button v-if="isAdmin" type="button" class="accent-btn" @click="openAccessModal('accounts')">账号管理</button>
        <button type="button" @click="logout">退出登录</button>
      </div>
    </header>

    <main class="home-main">
      <RouterLink v-if="orbitPosition" to="/mission" class="home-orbit" aria-label="进入视景展示，查看本地卫星位置">
        <span class="home-orbit-map" :style="{ backgroundImage: `url(${worldMapUrl})` }" aria-hidden="true"><span :style="orbitPosition.marker"></span></span>
        <span class="home-orbit-details">
          <strong>{{ orbitPosition.name }}</strong>
          <span>经度 {{ orbitPosition.lon }}° · 纬度 {{ orbitPosition.lat }}° · 高度 {{ orbitPosition.alt }} km</span>
          <small>本地数据库 · {{ orbitPosition.time }}</small>
        </span>
      </RouterLink>

      <section class="role-banner" aria-label="当前角色权限概览">
        <span class="role-banner-badge" :class="`role-${role}`">{{ roleLabel }}</span>
        <p>{{ roleMeta.summary }}</p>
      </section>

      <section class="module-grid" aria-label="系统模块">
        <button class="module-card" @click="go('/mission')">
          <span class="icon" aria-hidden="true">🌐</span>
          <span class="module-copy">
            <strong>视景展示</strong>
            <em>三维空间态势、卫星跟踪与历史回放</em>
            <small class="perm-tag" :class="canOperateScene ? 'write' : canWriteTelemetry ? 'partial' : 'readonly'">
              {{ roleMeta.permissions.mission }}
            </small>
          </span>
        </button>

        <button class="module-card" @click="go('/simulation')">
          <span class="icon" aria-hidden="true">⚙️</span>
          <span class="module-copy">
            <strong>仿真控制</strong>
            <em>配置场景与卫星，查看状态并控制仿真运行</em>
            <small class="perm-tag" :class="canOperateScene ? 'write' : 'readonly'">
              {{ roleMeta.permissions.simulation }}
            </small>
          </span>
        </button>

        <button class="module-card" @click="go('/containers')">
          <span class="icon" aria-hidden="true">▤</span>
          <span class="module-copy">
            <strong>容器管理</strong>
            <em>镜像目录、容器运行状态与调试</em>
            <small class="perm-tag" :class="isAdmin ? 'write' : 'readonly'">
              {{ roleMeta.permissions.containers }}
            </small>
          </span>
        </button>

        <button
          class="module-card danger"
          :class="{ disabled: !canCommand }"
          @click="handleCommandClick"
        >
          <span class="icon" aria-hidden="true">📡</span>
          <span class="module-copy">
            <strong>遥控指令发送</strong>
            <em v-if="canCommand">指令查询、指令下发、故障注入、发送日志与权限审计</em>
            <em v-else>当前角色无操作权限，仅管理员 / 遥控操作员可用</em>
            <small class="perm-tag" :class="canCommand ? 'write' : 'denied'">
              {{ canCommand ? roleMeta.permissions.command : '权限受限' }}
            </small>
          </span>
        </button>

        <button class="module-card" @click="go('/telemetry')">
          <span class="icon" aria-hidden="true">📊</span>
          <span class="module-copy">
            <strong>遥测数据显示</strong>
            <em>遥测参数、分系统状态、实时曲线、Grafana 看板与事件日志</em>
            <small class="perm-tag" :class="canWriteTelemetry ? 'write' : 'readonly'">
              {{ roleMeta.permissions.telemetry }}
            </small>
          </span>
        </button>
      </section>

      <p v-if="permissionTip" class="permission-tip" role="alert">
        {{ permissionTip }}
      </p>
    </main>

    <!-- 角色权限矩阵 & 管理员账号管理弹窗 -->
    <div v-if="accessModalOpen" class="access-backdrop" @click.self="accessModalOpen = false">
      <div class="access-dialog" role="dialog" aria-modal="true" aria-label="角色权限与账号管理">
        <header class="access-header">
          <div>
            <h2>{{ modalTab === 'accounts' ? '系统账号与角色管理' : '四类角色权限说明' }}</h2>
            <p>当前登录：{{ username }}（{{ roleLabel }}）</p>
          </div>
          <div class="access-tabs">
            <button
              type="button"
              :class="{ active: modalTab === 'matrix' }"
              @click="modalTab = 'matrix'"
            >权限矩阵</button>
            <button
              v-if="isAdmin"
              type="button"
              :class="{ active: modalTab === 'accounts' }"
              @click="openAccountsTab"
            >账号管理</button>
            <button type="button" class="close-x" aria-label="关闭弹窗" @click="accessModalOpen = false">×</button>
          </div>
        </header>

        <div v-if="modalTab === 'matrix'" class="access-body">
          <div class="table-scroll">
            <table class="matrix-table">
              <thead>
                <tr>
                  <th>角色</th>
                  <th>视景展示</th>
                  <th>仿真控制</th>
                  <th>容器管理</th>
                  <th>遥控 / 故障注入</th>
                  <th>遥测监测</th>
                  <th>账号管理</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="item in ROLE_LIST" :key="item.role" :class="{ current: item.role === role }">
                  <td>
                    <span class="role-pill" :class="`role-${item.role}`">{{ item.label }}</span>
                    <small class="role-code">{{ item.role }}</small>
                  </td>
                  <td>{{ item.permissions.mission }}</td>
                  <td>{{ item.permissions.simulation }}</td>
                  <td>{{ item.permissions.containers }}</td>
                  <td>{{ item.permissions.command }}</td>
                  <td>{{ item.permissions.telemetry }}</td>
                  <td>{{ item.permissions.accounts }}</td>
                </tr>
              </tbody>
            </table>
          </div>
        </div>

        <div v-else class="access-body">
          <p v-if="accountNotice" :class="['account-notice', { error: accountError }]" role="status">
            {{ accountNotice }}
          </p>

          <form class="create-account-form" @submit.prevent="handleCreateAccount">
            <input
              v-model.trim="newAccount.username"
              type="text"
              placeholder="新用户名（字母/数字/._-）"
              required
              maxlength="64"
            />
            <input
              v-model="newAccount.password"
              type="password"
              placeholder="初始密码（12-128 位）"
              required
              minlength="12"
              maxlength="128"
            />
            <select v-model="newAccount.role" aria-label="新账号角色">
              <option v-for="item in ROLE_LIST" :key="item.role" :value="item.role">
                {{ item.label }} ({{ item.role }})
              </option>
            </select>
            <button type="submit" class="accent-btn" :disabled="accountBusy">
              {{ accountBusy ? '提交中…' : '＋ 新增账号' }}
            </button>
          </form>

          <div class="table-scroll">
            <table class="matrix-table">
              <thead>
                <tr>
                  <th>用户名</th>
                  <th>当前角色</th>
                  <th>创建时间</th>
                  <th>操作</th>
                </tr>
              </thead>
              <tbody>
                <tr v-if="accountsLoading">
                  <td colspan="4" class="empty-cell">正在加载账号列表…</td>
                </tr>
                <tr v-for="acc in accountList" :key="acc.username" :class="{ current: acc.username === username }">
                  <td>
                    <strong>{{ acc.username }}</strong>
                    <span v-if="acc.username === username" class="self-tag">当前</span>
                  </td>
                  <td>
                    <select
                      :value="acc.role"
                      :disabled="accountBusy || acc.username === username"
                      class="inline-role-select"
                      @change="handleRoleChange(acc.username, $event.target.value)"
                    >
                      <option v-for="item in ROLE_LIST" :key="item.role" :value="item.role">
                        {{ item.label }} ({{ item.role }})
                      </option>
                    </select>
                  </td>
                  <td class="mono-cell">{{ formatTime(acc.createdAt) }}</td>
                  <td class="account-actions">
                    <button
                      type="button"
                      class="mini-btn"
                      :disabled="accountBusy"
                      @click="handleResetPassword(acc.username)"
                    >重置密码</button>
                    <button
                      type="button"
                      class="mini-btn danger"
                      :disabled="accountBusy || acc.username === username"
                      @click="handleDeleteAccount(acc.username)"
                    >删除</button>
                  </td>
                </tr>
                <tr v-if="!accountsLoading && !accountList.length">
                  <td colspan="4" class="empty-cell">暂无账号记录</td>
                </tr>
              </tbody>
            </table>
          </div>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup>
import { computed, onMounted, onUnmounted, reactive, ref } from 'vue'
import { Cartesian3, Cartographic, JulianDate, Math as CesiumMath } from 'cesium'
import { useRouter } from 'vue-router'
import {
  createAccount,
  deleteAccount,
  listAccounts,
  logout as endSession,
  resetAccountPassword,
  updateAccountRole,
} from '../utils/platformApi'
import {
  canCommandRole,
  canOperateSceneRole,
  canWriteTelemetryRole,
  getRoleLabel,
  getRoleMeta,
  getStoredRole,
  isAdminRole,
  ROLE_LIST,
} from '../utils/roles'
import { localTelemetryStream, readLocalSatellites } from '../utils/localTelemetry'
import { j2000ToEcef } from '../utils/coordinateTransform'
import { assetUrl } from '../utils/assetUrl'

const worldMapUrl = assetUrl('/imagery/world.jpg')

const router = useRouter()

const username = localStorage.getItem('satellite_username') || 'unknown'
const role = getStoredRole()
const roleMeta = computed(() => getRoleMeta(role))
const roleLabel = computed(() => getRoleLabel(role))
const isAdmin = computed(() => isAdminRole(role))
const canOperateScene = computed(() => canOperateSceneRole(role))
const canCommand = computed(() => canCommandRole(role))
const canWriteTelemetry = computed(() => canWriteTelemetryRole(role))

const permissionTip = ref('')
const orbitPosition = ref(null)
let stopTelemetry
const localRequest = new AbortController()

// 权限矩阵与账号管理弹窗状态
const accessModalOpen = ref(false)
const modalTab = ref('matrix')
const accountList = ref([])
const accountsLoading = ref(false)
const accountBusy = ref(false)
const accountNotice = ref('')
const accountError = ref(false)
const newAccount = reactive({ username: '', password: '', role: 'viewer' })

onMounted(async () => {
  const catalog = await readLocalSatellites(AbortSignal.any([localRequest.signal, AbortSignal.timeout(4000)])).catch(() => [])
  const satellite = catalog[0]
  if (!satellite || localRequest.signal.aborted) return
  stopTelemetry = localTelemetryStream(snapshots => {
    const snapshot = snapshots[satellite.id]
    const packet = snapshot?.packets.findLast(item => item._APID === '01B1')
    if (!packet) return
    const position = ['TMEGNC1003', 'TMEGNC1004', 'TMEGNC1005'].map(code => packet._PARAMS[code]?.value)
    if (!position.every(Number.isFinite)) return
    const time = new Date(packet._TIME)
    const point = j2000ToEcef(new Cartesian3(...position), null, JulianDate.fromDate(time)).position
    const coordinates = Cartographic.fromCartesian(point)
    if (!coordinates) return
    const lon = CesiumMath.toDegrees(coordinates.longitude)
    const lat = CesiumMath.toDegrees(coordinates.latitude)
    orbitPosition.value = {
      name: satellite.satelliteName,
      lon: lon.toFixed(3),
      lat: lat.toFixed(3),
      alt: (coordinates.height / 1000).toFixed(1),
      time: time.toLocaleTimeString('zh-CN', { hour12: false }),
      marker: { left: (lon + 180) / 3.6 + '%', top: (90 - lat) / 1.8 + '%' },
    }
  }, () => { orbitPosition.value = null }, { satellite: satellite.id })
})

onUnmounted(() => {
  localRequest.abort()
  stopTelemetry?.()
})

function go(path) {
  router.push(path)
}

function handleCommandClick() {
  if (!canCommand.value) {
    permissionTip.value = `当前账号为「${roleLabel.value}」，无遥控指令发送权限，仅管理员（admin）或遥控操作员（commander）可用。`
    return
  }
  router.push('/command')
}

function openAccessModal(tab) {
  modalTab.value = tab === 'accounts' && isAdmin.value ? 'accounts' : 'matrix'
  accessModalOpen.value = true
  accountNotice.value = ''
  accountError.value = false
  if (modalTab.value === 'accounts') void loadAccountList()
}

function openAccountsTab() {
  modalTab.value = 'accounts'
  void loadAccountList()
}

async function loadAccountList() {
  if (!isAdmin.value) return
  accountsLoading.value = true
  accountNotice.value = ''
  accountError.value = false
  try {
    accountList.value = await listAccounts()
  } catch (error) {
    accountNotice.value = error.message
    accountError.value = true
  } finally {
    accountsLoading.value = false
  }
}

async function handleCreateAccount() {
  accountBusy.value = true
  accountNotice.value = ''
  accountError.value = false
  try {
    await createAccount(newAccount.username, newAccount.password, newAccount.role)
    accountNotice.value = `已创建账号 ${newAccount.username}（${getRoleLabel(newAccount.role)}）`
    newAccount.username = ''
    newAccount.password = ''
    newAccount.role = 'viewer'
    await loadAccountList()
  } catch (error) {
    accountNotice.value = error.message
    accountError.value = true
  } finally {
    accountBusy.value = false
  }
}

async function handleRoleChange(targetUsername, nextRole) {
  accountBusy.value = true
  accountNotice.value = ''
  accountError.value = false
  try {
    await updateAccountRole(targetUsername, nextRole)
    accountNotice.value = `已将 ${targetUsername} 的角色调整为「${getRoleLabel(nextRole)}」`
    await loadAccountList()
  } catch (error) {
    accountNotice.value = error.message
    accountError.value = true
    await loadAccountList()
  } finally {
    accountBusy.value = false
  }
}

async function handleResetPassword(targetUsername) {
  const nextPwd = window.prompt(`请输入账号「${targetUsername}」的新密码（12 至 128 位）：`)
  if (!nextPwd) return
  if (nextPwd.length < 12 || nextPwd.length > 128) {
    accountNotice.value = '新密码长度必须为 12 至 128 位'
    accountError.value = true
    return
  }
  accountBusy.value = true
  accountNotice.value = ''
  accountError.value = false
  try {
    await resetAccountPassword(targetUsername, nextPwd)
    accountNotice.value = `已重置账号 ${targetUsername} 的登录密码`
  } catch (error) {
    accountNotice.value = error.message
    accountError.value = true
  } finally {
    accountBusy.value = false
  }
}

async function handleDeleteAccount(targetUsername) {
  if (!window.confirm(`确认删除账号「${targetUsername}」吗？该操作不可撤销。`)) return
  accountBusy.value = true
  accountNotice.value = ''
  accountError.value = false
  try {
    await deleteAccount(targetUsername)
    accountNotice.value = `已删除账号 ${targetUsername}`
    await loadAccountList()
  } catch (error) {
    accountNotice.value = error.message
    accountError.value = true
  } finally {
    accountBusy.value = false
  }
}

function formatTime(iso) {
  if (!iso) return '—'
  const date = new Date(iso)
  return Number.isNaN(date.getTime()) ? iso : date.toLocaleString('zh-CN', { hour12: false })
}

async function logout() {
  try {
    await endSession()
    router.push('/login')
  } catch (error) {
    permissionTip.value = error.message
  }
}
</script>

<style scoped>
.home-page {
  width: 100%;
  height: 100vh;
  background:
    radial-gradient(circle at top left, rgba(56, 189, 248, 0.15), transparent 35%),
    radial-gradient(circle at bottom right, rgba(239, 68, 68, 0.13), transparent 35%),
    #020617;
  color: #e5e7eb;
  overflow: auto;
}

.top-bar {
  min-height: 86px;
  padding: 12px 42px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  background: rgba(15, 23, 42, 0.86);
  border-bottom: 1px solid rgba(148, 163, 184, 0.2);
}

.top-bar h1 {
  margin: 0;
  font-size: 24px;
  letter-spacing: 1px;
}

.top-bar p {
  margin: 6px 0 0;
  color: #94a3b8;
  font-size: 14px;
}

.user-box {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 12px;
  color: #cbd5e1;
  font-size: 14px;
}

.user-box button {
  border: 1px solid rgba(148, 163, 184, 0.24);
  border-radius: 10px;
  padding: 8px 14px;
  background: rgba(30, 41, 59, 0.9);
  color: #e5e7eb;
  font-size: 13.5px;
  cursor: pointer;
  transition: background 0.15s, border-color 0.15s;
}

.user-box button:hover {
  background: rgba(51, 65, 85, 0.95);
  border-color: rgba(148, 163, 184, 0.45);
}

.user-box .ghost-btn {
  background: rgba(15, 34, 62, 0.85);
  border-color: rgba(74, 152, 232, 0.4);
  color: #bae6fd;
}

.user-box .accent-btn,
.accent-btn {
  background: linear-gradient(180deg, #2563eb, #1d4ed8);
  border: 1px solid rgba(96, 165, 250, 0.55);
  border-radius: 10px;
  padding: 8px 14px;
  color: #ffffff;
  font-size: 13.5px;
  cursor: pointer;
}

.accent-btn:hover:not(:disabled) {
  background: linear-gradient(180deg, #3b82f6, #2563eb);
}

.role-pill,
.role-banner-badge {
  display: inline-flex;
  align-items: center;
  padding: 3px 10px;
  border-radius: 999px;
  font-size: 12.5px;
  font-weight: 600;
  border: 1px solid transparent;
}

.role-admin {
  background: rgba(59, 130, 246, 0.2);
  border-color: rgba(96, 165, 250, 0.48);
  color: #93c5fd;
}

.role-scene_operator {
  background: rgba(16, 185, 129, 0.18);
  border-color: rgba(52, 211, 153, 0.46);
  color: #6ee7b7;
}

.role-commander {
  background: rgba(245, 158, 11, 0.2);
  border-color: rgba(251, 191, 36, 0.46);
  color: #fcd34d;
}

.role-viewer {
  background: rgba(148, 163, 184, 0.18);
  border-color: rgba(148, 163, 184, 0.4);
  color: #cbd5e1;
}

.home-main {
  width: min(1180px, calc(100% - 48px));
  margin: 0 auto;
  padding: 46px 0 50px;
}

.home-orbit {
  display: flex;
  align-items: center;
  gap: 14px;
  margin-bottom: 18px;
  padding: 9px 12px;
  border: 1px solid #345b76;
  border-radius: 10px;
  background: #0d2136;
  color: #d8f2ff;
  text-decoration: none;
}

.home-orbit-map {
  position: relative;
  flex: 0 0 clamp(65px, 19vw, 116px);
  aspect-ratio: 2;
  border-radius: 4px;
  background: #123751 center / 100% 100%;
  overflow: hidden;
}

.home-orbit-map span {
  position: absolute;
  width: 8px;
  height: 8px;
  transform: translate(-50%, -50%);
  border: 1px solid #e6ffff;
  border-radius: 50%;
  background: #78e9ff;
  box-shadow: 0 0 8px #85edff;
}

.home-orbit-details { display: grid; gap: 4px; font-size: 14px; }
.home-orbit-details small { color: #a1c2d7; }

.role-banner {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 12px;
  margin-bottom: 22px;
  padding: 11px 16px;
  border-radius: 12px;
  background: rgba(15, 23, 42, 0.72);
  border: 1px solid rgba(100, 148, 196, 0.24);
}

.role-banner p {
  margin: 0;
  font-size: 14px;
  color: #b6cce2;
}

.module-grid {
  display: grid;
  grid-template-columns: repeat(6, minmax(0, 1fr));
  gap: 24px;
}

.module-card {
  grid-column: span 2;
  display: flex;
  align-items: center;
  gap: clamp(14px, 1.6vw, 22px);
  min-height: 184px;
  padding: clamp(16px, 2.2vw, 28px);
  border-radius: 22px;
  border: 1px solid rgba(148, 163, 184, 0.22);
  background: rgba(15, 23, 42, 0.82);
  color: #e5e7eb;
  text-align: left;
  cursor: pointer;
  box-shadow: 0 18px 55px rgba(0, 0, 0, 0.28);
  transition: transform 0.18s ease, border-color 0.18s ease, background 0.18s ease;
}

.module-card:nth-last-child(-n+2) {
  grid-column: span 3;
}

.module-card:hover {
  transform: translateY(-4px);
  border-color: rgba(56, 189, 248, 0.6);
  background: rgba(15, 23, 42, 0.94);
}

.module-card .icon {
  flex: 0 0 auto;
  font-size: clamp(34px, 3.4vw, 46px);
  line-height: 1;
}

.module-copy {
  display: grid;
  min-width: 0;
  gap: 8px;
}

.module-card strong {
  font-size: clamp(22px, 2.1vw, 27px);
  line-height: 1.25;
}

.module-card em {
  color: #94a3b8;
  font-style: normal;
  line-height: 1.5;
  font-size: 15px;
}

.module-card.danger {
  border-color: rgba(248, 113, 113, 0.25);
}

.module-card.danger:hover {
  border-color: rgba(248, 113, 113, 0.62);
}

.module-card.disabled {
  opacity: 0.56;
  cursor: not-allowed;
  filter: grayscale(0.45);
}

.module-card.disabled:hover {
  transform: none;
  border-color: rgba(148, 163, 184, 0.22);
  background: rgba(15, 23, 42, 0.82);
}

.perm-tag {
  justify-self: start;
  padding: 4px 10px;
  border-radius: 999px;
  font-size: 12px;
  border: 1px solid transparent;
}

.perm-tag.write {
  background: rgba(16, 185, 129, 0.15);
  color: #6ee7b7;
  border-color: rgba(52, 211, 153, 0.34);
}

.perm-tag.partial {
  background: rgba(56, 189, 248, 0.15);
  color: #7dd3fc;
  border-color: rgba(56, 189, 248, 0.34);
}

.perm-tag.readonly {
  background: rgba(148, 163, 184, 0.14);
  color: #cbd5e1;
  border-color: rgba(148, 163, 184, 0.3);
}

.perm-tag.denied {
  background: rgba(239, 68, 68, 0.16);
  color: #fca5a5;
  border-color: rgba(248, 113, 113, 0.34);
}

.permission-tip {
  margin-top: 24px;
  padding: 14px 18px;
  border-radius: 14px;
  background: rgba(127, 29, 29, 0.38);
  border: 1px solid rgba(248, 113, 113, 0.35);
  color: #fecaca;
}

/* Modal */
.access-backdrop {
  position: fixed;
  inset: 0;
  z-index: 40;
  display: grid;
  place-items: center;
  padding: 20px;
  background: rgba(2, 6, 18, 0.76);
  backdrop-filter: blur(6px);
}

.access-dialog {
  width: min(980px, 100%);
  max-height: 86vh;
  display: flex;
  flex-direction: column;
  border-radius: 18px;
  background: #0b162c;
  border: 1px solid rgba(76, 134, 212, 0.36);
  box-shadow: 0 28px 80px rgba(0, 0, 0, 0.65);
  overflow: hidden;
}

.access-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  padding: 18px 24px;
  background: rgba(14, 28, 52, 0.9);
  border-bottom: 1px solid rgba(76, 134, 212, 0.24);
}

.access-header h2 { margin: 0; font-size: 18px; color: #f0f7ff; }
.access-header p { margin: 4px 0 0; font-size: 13px; color: #8da8c6; }

.access-tabs {
  display: flex;
  align-items: center;
  gap: 8px;
}

.access-tabs button {
  padding: 7px 14px;
  border-radius: 8px;
  border: 1px solid rgba(92, 140, 200, 0.3);
  background: rgba(15, 29, 54, 0.8);
  color: #c8def4;
  font-size: 13px;
  cursor: pointer;
}

.access-tabs button.active {
  background: #1d4ed8;
  border-color: #60a5fa;
  color: #ffffff;
}

.access-tabs .close-x {
  width: 34px;
  padding: 4px;
  font-size: 20px;
  line-height: 1;
}

.access-body {
  padding: 20px 24px;
  overflow: auto;
  display: grid;
  gap: 16px;
}

.table-scroll {
  overflow-x: auto;
}

.matrix-table {
  width: 100%;
  border-collapse: collapse;
  font-size: 13.5px;
}

.matrix-table th,
.matrix-table td {
  padding: 11px 12px;
  border-bottom: 1px solid rgba(76, 118, 172, 0.22);
  text-align: left;
  vertical-align: middle;
}

.matrix-table th {
  color: #8eb3d8;
  font-weight: 600;
  background: rgba(15, 30, 56, 0.65);
  white-space: nowrap;
}

.matrix-table tr.current {
  background: rgba(37, 99, 235, 0.14);
}

.role-code {
  display: block;
  margin-top: 4px;
  color: #7c97b6;
  font-family: Consolas, monospace;
  font-size: 11.5px;
}

.self-tag {
  margin-left: 6px;
  padding: 2px 6px;
  border-radius: 6px;
  font-size: 11px;
  background: rgba(56, 189, 248, 0.2);
  color: #7dd3fc;
}

.create-account-form {
  display: grid;
  grid-template-columns: minmax(140px, 1fr) minmax(160px, 1.1fr) minmax(170px, 1fr) auto;
  gap: 10px;
  align-items: center;
}

.create-account-form input,
.create-account-form select,
.inline-role-select {
  height: 38px;
  padding: 0 10px;
  border-radius: 8px;
  border: 1px solid rgba(92, 138, 198, 0.34);
  background: rgba(7, 15, 31, 0.88);
  color: #e8f1ff;
  font-size: 13px;
}

.inline-role-select {
  height: 32px;
}

.account-notice {
  margin: 0;
  padding: 10px 14px;
  border-radius: 10px;
  font-size: 13px;
  background: rgba(16, 185, 129, 0.16);
  border: 1px solid rgba(52, 211, 153, 0.38);
  color: #a7f3d0;
}

.account-notice.error {
  background: rgba(185, 28, 28, 0.25);
  border-color: rgba(248, 113, 113, 0.45);
  color: #fecaca;
}

.account-actions {
  display: flex;
  gap: 6px;
  white-space: nowrap;
}

.mini-btn {
  padding: 5px 10px;
  border-radius: 7px;
  border: 1px solid rgba(96, 148, 210, 0.36);
  background: rgba(18, 38, 68, 0.85);
  color: #d6ecff;
  font-size: 12px;
  cursor: pointer;
}

.mini-btn.danger {
  border-color: rgba(248, 113, 113, 0.42);
  background: rgba(127, 29, 29, 0.45);
  color: #fecaca;
}

.mini-btn:disabled {
  opacity: 0.45;
  cursor: not-allowed;
}

.mono-cell {
  font-family: Consolas, monospace;
  font-size: 12.5px;
  color: #9eb7d2;
  white-space: nowrap;
}

.empty-cell {
  text-align: center;
  color: #8aa6c4;
  padding: 20px;
}

@media (max-width: 860px) {
  .top-bar {
    height: auto;
    padding: 18px 24px;
    align-items: flex-start;
    flex-direction: column;
  }

  .module-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .module-card, .module-card:nth-last-child(-n+2) {
    grid-column: auto;
  }

  .module-card:last-child {
    grid-column: 1 / -1;
  }

  .create-account-form {
    grid-template-columns: 1fr;
  }
}

@media (max-width: 540px) {
  .module-grid { grid-template-columns: minmax(0, 1fr); gap: 12px; }
  .home-main { padding-top: 28px; }
  .module-card { min-height: 140px; }
}
</style>
