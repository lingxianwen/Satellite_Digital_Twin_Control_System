<template>
  <div class="sim-content">
    <div class="sim-section-head">
      <div>
        <h3>{{ tab === 'runtime' ? '在轨星载容器调度与算力状态' : '星务与载荷安全调试台' }}</h3>
        <p>面向抗辐射受限星上节点（只读根文件系统、无外网隔离、CPU/内存硬配额、APID 通道绑定与 FDIR 守护）</p>
      </div>
      <div class="sim-actions">
        <button data-action="secondary" type="button" :disabled="loading" @click="refresh">刷新状态</button>
        <button v-if="tab === 'shell' && admin && detail?.managed && !terminalReady" data-action="primary" type="button" :disabled="busy"
          @click="operate(detail.state === 'paused' ? 'unpause' : 'start', detail.state === 'paused' ? '恢复' : '启动')">
          {{ detail.state === 'paused' ? '恢复载荷容器' : '启动载荷容器' }}
        </button>
      </div>
    </div>
    <p v-if="issue" class="sim-notice error" role="status">{{ issue }}</p>

    <div v-if="tab === 'runtime' && engine" class="sim-metrics">
      <div><small>星载容器运行时</small><strong>Docker {{ engine.version }}</strong></div>
      <div><small>宿主机仿真算力池</small><strong>{{ engine.cpus }} 核 / {{ (engine.memoryBytes / (1024 ** 3)).toFixed(1) }} GiB</strong></div>
      <div><small>在轨载荷（运行 / 暂停 / 休眠）</small><strong>{{ engine.running }} / {{ engine.paused }} / {{ engine.stopped }}</strong></div>
      <div><small>星载安全隔离基线</small><strong>ReadOnly · NetNone · FDIR</strong></div>
    </div>
    <p v-if="engine?.warning && tab === 'runtime'" class="sim-notice" role="status">运行时提示 · {{ engine.warning }}</p>

    <section v-if="admin && tab === 'runtime'" class="onboard-deploy-bar" aria-label="部署星载载荷容器">
      <div class="deploy-title">
        <strong>快速部署星载专用容器</strong>
        <span>将抗辐射受限载荷容器绑定至目标卫星与 APID 遥测总线</span>
      </div>
      <div class="deploy-controls">
        <label class="sim-field">
          目标卫星
          <select v-model="deploySatellite">
            <option value="LOCAL-01">LOCAL-01（主星）</option>
            <option value="LOCAL-02">LOCAL-02（协星A）</option>
            <option value="LOCAL-03">LOCAL-03（协星B）</option>
            <option value="LOCAL-04">LOCAL-04（服务星）</option>
          </select>
        </label>
        <label class="sim-field">
          星载载荷构型
          <select v-model="deployProfile">
            <option value="obc-telemetry">星务遥测解包与CCSDS总线（0.25 vCPU / 64 MiB）</option>
            <option value="payload-ai">星载光学AI目标识别载荷（0.50 vCPU / 96 MiB）</option>
            <option value="isl-router">激光星间链路 DTN 路由栈（0.25 vCPU / 64 MiB）</option>
            <option value="fdir-guard">星上自主健康管理与FDIR自愈（0.25 vCPU / 64 MiB）</option>
          </select>
        </label>
        <button data-action="primary" type="button" :disabled="busy" @click="deployOnboard">
          {{ busy ? '部署中…' : '＋ 部署星载载荷容器' }}
        </button>
      </div>
    </section>

    <div class="runtime-selectors">
      <label class="sim-field">按场景筛选
        <select v-model="sceneId" @change="satelliteId = ''">
          <option value="">全部在轨环境</option>
          <option v-for="scene in scenes" :key="scene.id" :value="scene.id">{{ scene.name }}</option>
        </select>
      </label>
      <label class="sim-field">按卫星筛选
        <select v-model="satelliteId">
          <option value="">全部卫星</option>
          <option value="LOCAL-01">LOCAL-01</option>
          <option value="LOCAL-02">LOCAL-02</option>
          <option value="LOCAL-03">LOCAL-03</option>
          <option value="LOCAL-04">LOCAL-04</option>
          <option v-for="satellite in selectedScene?.satellites" :key="satellite.id" :value="satellite.id">{{ satellite.name }}</option>
        </select>
      </label>
      <label v-if="tab === 'shell'" class="sim-field">星载目标容器
        <select v-model="containerId">
          <option value="">选择星载容器</option>
          <option v-for="entry in containers" :key="entry.id" :value="entry.id">{{ entry.name }}（{{ entry.satelliteCode }}）</option>
        </select>
      </label>
    </div>

    <template v-if="tab === 'runtime'">
      <div class="sim-table-wrap runtime-table">
        <table class="sim-table">
          <thead>
            <tr>
              <th>星载容器 / ID</th>
              <th>挂载卫星</th>
              <th>星载分系统与绑定 APID</th>
              <th>抗辐射配额 / FDIR 状态</th>
              <th>运行状态</th>
              <th>调度</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="entry in containers" :key="entry.id" :class="{ picked: entry.id === containerId }">
              <td><strong>{{ entry.name }}</strong><small>{{ entry.id.slice(0, 12) }} · {{ entry.image }}</small></td>
              <td><span class="sat-chip">{{ entry.satelliteCode }}</span></td>
              <td>
                <div>{{ entry.subsystem }}</div>
                <small>APID: {{ entry.apids }}</small>
              </td>
              <td>
                <div>{{ entry.computeProfile }}</div>
                <small :class="entry.managed ? 'fdir-ok' : ''">{{ entry.fdirState }}</small>
              </td>
              <td>{{ stateName(entry.state) }}<small>{{ entry.status }}</small></td>
              <td class="sim-actions">
                <button data-action="secondary" type="button" @click="containerId = entry.id">详情</button>
                <button data-action="secondary" type="button" @click="openTerminal(entry.id)">星务调试</button>
              </td>
            </tr>
            <tr v-if="!containers.length"><td colspan="6" class="sim-empty">{{ loading ? '正在读取在轨星载容器…' : '当前筛选无星载容器，可在上方一键部署星载载荷容器。' }}</td></tr>
          </tbody>
        </table>
      </div>
      <section v-if="detail" class="sim-form-section">
        <div class="sim-section-head">
          <div>
            <h4>{{ detail.name }} · {{ detail.satelliteCode }}</h4>
            <p>{{ detail.subsystem }}（APID: {{ detail.apids }}）</p>
          </div>
          <div v-if="admin && detail.managed" class="sim-actions">
            <button v-for="action in availableActions" :key="action.value" :data-action="action.value === 'rm' || action.value === 'stop' ? 'danger' : 'secondary'"
              type="button" :disabled="busy" @click="operate(action.value, action.label)">{{ action.label }}</button>
          </div>
        </div>
        <dl class="runtime-details">
          <div><dt>挂载卫星 / 分系统</dt><dd>{{ detail.satelliteCode }} · {{ detail.subsystem }}</dd></div>
          <div><dt>绑定遥测 APID 总线</dt><dd>{{ detail.apids }}</dd></div>
          <div><dt>抗辐射算力配额</dt><dd>{{ detail.computeProfile }}（PID 上限 {{ detail.pidsLimit || '默认' }}）</dd></div>
          <div><dt>FDIR 与安全隔离</dt><dd>{{ detail.fdirState }} · 根只读={{ detail.readOnlyRootfs ? '是' : '否' }} · 网络={{ detail.networkMode }}</dd></div>
          <div><dt>星载镜像</dt><dd>{{ detail.image }}</dd></div>
          <div><dt>容器 ID</dt><dd>{{ detail.id.slice(0, 24) }}</dd></div>
          <div><dt>实时 CPU 占用</dt><dd>{{ detail.cpu }}</dd></div>
          <div><dt>实时内存预算占用</dt><dd>{{ detail.memory }}</dd></div>
          <div><dt>最近入轨启动</dt><dd>{{ time(detail.started) }}</dd></div>
          <div><dt>最近停机时间</dt><dd>{{ time(detail.finished) }}</dd></div>
        </dl>
      </section>
    </template>

    <section v-else class="runtime-terminal" aria-label="星务载荷调试终端">
      <div class="terminal-bar">
        <span class="terminal-lights" aria-hidden="true"><i></i><i></i><i></i></span>
        <strong>{{ selectedContainer?.name || '星务调试台' }} · {{ selectedContainer?.satelliteCode || '未选星' }}</strong>
        <span>{{ terminalReady ? '● 星地白名单通道已就绪' : '○ 未连接' }}</span>
      </div>
      <div ref="outputEl" class="terminal-output" role="log">
        <p v-if="!terminalReady">{{ admin ? '请选择已纳管且运行中的星载容器（非通用容器已禁止执行星务指令）。' : '仅管理员可在星载载荷容器中执行星务诊断命令。' }}</p>
        <p v-else>已接入 {{ selectedContainer?.satelliteCode }} / {{ selectedContainer?.subsystem }}。仅开放星载安全白名单指令，可点击下方星务快捷诊断按钮或输入 help。</p>
        <pre v-for="(line, index) in output" :key="index" :class="{ echo: line.echo }">{{ line.text }}</pre>
      </div>
      <form class="terminal-prompt" @submit.prevent="execute()">
        <label for="terminal-command">{{ selectedContainer?.satelliteCode || 'SAT' }}@obc $</label>
        <input id="terminal-command" ref="inputEl" v-model="input" aria-label="星务诊断命令" :disabled="!terminalReady || executing"
          autocomplete="off" spellcheck="false" maxlength="100" @keydown.up.prevent="recall(-1)" @keydown.down.prevent="recall(1)">
        <button data-action="secondary" type="submit" :disabled="!terminalReady || executing || !input.trim()">下发</button>
      </form>
      <div class="terminal-examples">
        <button v-for="item in quickCommands" :key="item.cmd" data-action="quiet" data-size="compact" type="button"
          :disabled="!terminalReady || executing" :title="item.cmd" @click="execute(item.cmd)">
          {{ item.label }}
        </button>
      </div>
    </section>
  </div>
</template>

<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import type { Scene } from '../simulation/model'
import { platformJson } from '../utils/platformApi'

type Engine = { version: string; cpus: number; memoryBytes: number; running: number; paused: number; stopped: number; images: number; warning: string }
type Container = {
  id: string; name: string; image: string; state: string; ports: string; status: string;
  satelliteCode: string; subsystem: string; apids: string; computeProfile: string; fdirState: string; managed: boolean
}
type Detail = {
  id: string; name: string; image: string; managed: boolean; command: string[] | null; state: string;
  created: string; started: string; finished: string; cpu: string; memory: string;
  satelliteCode: string; subsystem: string; apids: string; computeProfile: string; fdirState: string;
  readOnlyRootfs: boolean; networkMode: string; memoryLimitMb: number; pidsLimit: number
}

const props = defineProps<{ tab: 'runtime' | 'shell'; admin: boolean }>()
const emit = defineEmits<{ shell: [] }>()
const route = useRoute()
const api = '/api/containers/runtime'
const scenes = ref<Scene[]>([])
const sceneId = ref(typeof route.query.scene === 'string' ? route.query.scene : '')
const satelliteId = ref(typeof route.query.satellite === 'string' ? route.query.satellite : '')
const deploySatellite = ref('LOCAL-01')
const deployProfile = ref('obc-telemetry')
const selectedScene = computed(() => scenes.value.find(item => item.id === sceneId.value))
const containerId = ref('')
const containers = ref<Container[]>([])
const engine = ref<Engine>()
const detail = ref<Detail>()
const issue = ref('')
const loading = ref(false)
const busy = ref(false)
const selectedContainer = computed(() => containers.value.find(item => item.id === containerId.value))
const terminalReady = computed(() => props.admin && detail.value?.id === containerId.value && detail.value.managed && detail.value.state === 'running')

const quickCommands = [
  { cmd: 'sat-manifest', label: '星载配置清单' },
  { cmd: 'fdir-selfcheck', label: 'FDIR 安全自检' },
  { cmd: 'apid-route', label: 'APID 总线核查' },
  { cmd: 'obc-procs', label: '星务进程状态' },
  { cmd: 'mem-budget', label: '星载内存预算' },
  { cmd: 'fs-baseline', label: '只读文件系统基线' },
  { cmd: 'obc-clock', label: '星上 UTC 时钟' },
  { cmd: 'clear', label: '清屏' },
]

const input = ref('')
const output = ref<{ text: string; echo?: boolean }[]>([])
const outputEl = ref<HTMLElement>()
const inputEl = ref<HTMLInputElement>()
const executing = ref(false)
const history: string[] = []
let historyIndex = 0
let detailSequence = 0
let listSequence = 0
const life = new AbortController()
let summaryTimer: number | undefined
let detailsTimer: number | undefined

const availableActions = computed(() => {
  switch (detail.value?.state) {
    case 'running': return [{ value: 'pause', label: '挂起载荷' }, { value: 'restart', label: '热重启' }, { value: 'stop', label: '下电停止' }]
    case 'paused': return [{ value: 'unpause', label: '恢复运行' }]
    default: return [{ value: 'start', label: '上电启动' }, { value: 'rm', label: '卸载容器' }]
  }
})

function stateName(state: string) {
  return ({ running: '在轨运行', exited: '下电休眠', paused: '已挂起', created: '待上电', restarting: '热重启中', dead: 'FDIR异常' } as Record<string, string>)[state] || state
}

function time(value?: string) {
  return value && !value.startsWith('0001-') ? new Date(value).toLocaleString('zh-CN', { hour12: false }) : '—'
}

function request<T>(path: string, options?: RequestInit) {
  return platformJson<T>(api + path, { ...options, signal: AbortSignal.any([life.signal, AbortSignal.timeout(16000)]) })
}

function post<T>(path: string, data: object = {}) {
  return request<T>(path, { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(data) })
}

async function loadList() {
  const sequence = ++listSequence
  loading.value = true
  const query = new URLSearchParams({ scene: sceneId.value, satellite: satelliteId.value })
  try {
    const current = await request<Container[]>('?' + query)
    if (sequence !== listSequence) return
    containers.value = current
    if (containerId.value && !current.some(item => item.id === containerId.value)) containerId.value = ''
    if (!containerId.value && current.length) containerId.value = current[0]?.id || ''
  } catch (error) {
    if (sequence === listSequence && !life.signal.aborted) issue.value = (error as Error).message
  } finally {
    if (sequence === listSequence) loading.value = false
  }
}

async function loadDetail() {
  const id = containerId.value
  const sequence = ++detailSequence
  if (!id) { detail.value = undefined; return }
  try {
    const result = await request<Detail>('/' + id)
    if (sequence === detailSequence && id === containerId.value) detail.value = result
  } catch (error) {
    if (sequence === detailSequence && !life.signal.aborted) issue.value = (error as Error).message
  }
}

async function refresh() {
  issue.value = ''
  const [summary] = await Promise.allSettled([request<Engine>('/engine'), loadList()])
  if (summary.status === 'fulfilled') engine.value = summary.value
  else if (!life.signal.aborted) issue.value = summary.reason.message
  await loadDetail()
}

function openTerminal(id: string) {
  containerId.value = id
  emit('shell')
}

async function deployOnboard() {
  busy.value = true
  issue.value = ''
  try {
    const result = await post<{ id: string }>('/demo', {
      satellite: deploySatellite.value,
      profile: deployProfile.value,
    })
    sceneId.value = ''
    satelliteId.value = ''
    await refresh()
    containerId.value = result.id
  } catch (error) {
    if (!life.signal.aborted) issue.value = (error as Error).message
  } finally { busy.value = false }
}

async function operate(action: string, name: string) {
  const id = containerId.value
  if (action === 'rm' && !window.confirm('确认卸载该星载载荷容器？镜像将保留在镜像库中。')) return
  busy.value = true
  try {
    await post('/' + id + '/action', { action })
    await refresh()
  } catch (error) {
    if (!life.signal.aborted) issue.value = name + '失败 · ' + (error as Error).message
  } finally { busy.value = false }
}

async function execute(command = input.value.trim()) {
  if (!command || !terminalReady.value || executing.value) return
  const id = containerId.value
  history.push(command)
  historyIndex = history.length
  input.value = ''
  if (command === 'clear') { output.value = []; inputEl.value?.focus(); return }
  output.value.push({ text: `$ ${command}`, echo: true })
  if (command === 'help') {
    output.value.push({ text: quickCommands.map(c => `${c.cmd.padEnd(16)} - ${c.label}`).join('\n') })
  } else {
    executing.value = true
    try {
      const result = await post<{ output: string }>('/' + id + '/exec', { command })
      if (containerId.value === id) output.value.push({ text: result.output || '指令执行成功，无额外输出。' })
    } catch (error) {
      if (!life.signal.aborted && containerId.value === id) output.value.push({ text: (error as Error).message })
    } finally { executing.value = false }
  }
  output.value = output.value.slice(-100)
  await nextTick()
  if (outputEl.value) outputEl.value.scrollTop = outputEl.value.scrollHeight
  inputEl.value?.focus()
}

function recall(delta: number) {
  historyIndex = Math.max(0, Math.min(history.length, historyIndex + delta))
  input.value = history[historyIndex] || ''
}

watch([sceneId, satelliteId], () => { void loadList() })
watch(containerId, () => { output.value = []; detail.value = undefined; input.value = ''; void loadDetail() })
watch(() => props.tab, tab => { if (tab === 'shell' && !containerId.value) containerId.value = containers.value[0]?.id || '' })

onMounted(() => {
  void platformJson<Scene[]>('/api/simulation/scenes', { signal: AbortSignal.any([life.signal, AbortSignal.timeout(6000)]) })
    .then(items => { scenes.value = items }).catch(() => {})
  void refresh()
  summaryTimer = window.setInterval(refresh, 20 * 60_000)
  detailsTimer = window.setInterval(loadDetail, 10_000)
})

onBeforeUnmount(() => {
  life.abort()
  window.clearInterval(summaryTimer)
  window.clearInterval(detailsTimer)
})
</script>

<style scoped src="../simulation/simulation.css"></style>
<style scoped>
.onboard-deploy-bar {
  margin: 14px 0; padding: 14px 16px; border-radius: 10px;
  background: linear-gradient(135deg, rgba(14, 165, 233, 0.14), rgba(15, 34, 54, 0.9));
  border: 1px solid rgba(56, 189, 248, 0.32);
  display: flex; flex-direction: column; gap: 10px;
}
.deploy-title { display: flex; flex-wrap: wrap; align-items: baseline; gap: 10px; }
.deploy-title strong { color: #e0f2fe; font-size: 15px; }
.deploy-title span { color: #94b8d3; font-size: 13px; }
.deploy-controls { display: flex; flex-wrap: wrap; align-items: flex-end; gap: 12px; }
.deploy-controls label { min-width: 210px; flex: 1; }
.runtime-selectors { display: flex; gap: 10px; flex-wrap: wrap; margin: 14px 0; }
.runtime-selectors label { min-width: 180px; }
.runtime-table small { display: block; margin-top: 4px; color: #89a9bf; font: 12px Consolas, monospace; }
.runtime-table .picked { background: #163950; }
.sat-chip {
  display: inline-block; padding: 3px 9px; border-radius: 999px;
  background: rgba(56, 189, 248, 0.16); border: 1px solid rgba(56, 189, 248, 0.45);
  color: #bae6fd; font-weight: 600; font-size: 12.5px;
}
.fdir-ok { color: #6ee7b7 !important; }
.runtime-details { margin: 10px 0 0; display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 8px; }
.runtime-details div { padding: 10px; background: #102538; border: 1px solid #284960; min-width: 0; border-radius: 6px; }
.runtime-details dt { font-size: 12.5px; color: #9ebbcf; }
.runtime-details dd { margin: 4px 0 0; color: #e1f0f8; overflow-wrap: anywhere; font-size: 14px; }
.runtime-terminal { background: #080f17; border: 1px solid #345269; border-radius: 8px; overflow: hidden; }
.terminal-bar { display: flex; align-items: center; gap: 10px; padding: 10px 12px; background: #172836; }
.terminal-lights { display: flex; gap: 5px; }
.terminal-lights i { width: 9px; height: 9px; border-radius: 50%; background: #5a778c; }
.terminal-bar span:last-child { margin-left: auto; color: #9cc4dd; font-size: 13px; }
.terminal-output { height: 280px; overflow: auto; padding: 12px; font: 13px/1.55 Consolas, monospace; color: #d9eefb; }
.terminal-output pre { margin: 4px 0; white-space: pre-wrap; word-break: break-word; }
.terminal-output pre.echo { color: #7dd3fc; font-weight: 600; }
.terminal-prompt { display: flex; gap: 8px; align-items: center; padding: 8px 12px; border-top: 1px solid #20374b; background: #0c1724; }
.terminal-prompt label { color: #7dd3fc; font: 13px Consolas, monospace; white-space: nowrap; }
.terminal-prompt input { flex: 1; min-width: 0; background: transparent; border: 0; color: #eff7ff; font: 13px Consolas, monospace; outline: none; }
.terminal-examples { display: flex; flex-wrap: wrap; gap: 6px; padding: 10px 12px; border-top: 1px solid #1b3042; background: #0d1824; }
</style>
