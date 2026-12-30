<template>
  <div class="float-workbench">
    <header class="float-header">
      <a data-action="quiet" :href="appRouteUrl('/mission')" class="float-button">← 视景展示</a>
      <div class="float-title"><h1>{{ viewTitle }}</h1><p>{{ mode === 'rendezvous' ? '固定双星（追赶星 · 目标星）抵近与点火修正演练' : mode === 'scene' ? scene?.name || '等待场景配置' : '轨道位置与遥测监测' }}</p></div>
      <span class="source-badge" :class="{ live: tracks.length }">{{ sourceLabel }}</span>
    </header>

    <main class="float-layout">
      <section class="float-panel float-theatre">
        <div class="float-panel-head">
          <h2>三维视景</h2>
          <div class="float-actions">
            <button v-for="tab in tabs" :key="tab.value" data-action="tab" type="button" class="float-button"
              :aria-pressed="view === tab.value" :disabled="mode === 'scene' || mode === 'rendezvous'" @click="view = tab.value">{{ tab.label }}</button>
            <button data-action="secondary" type="button" class="float-button" :disabled="!tracks.length"
              @click="stage?.focusGroup()">{{ view === 'ordinary' ? '跟踪卫星' : '聚焦卫星' }}</button>
            <button data-action="secondary" type="button" class="float-button" @click="stage?.globeView()">地球全景</button>
          </div>
        </div>
        <ProximityStage
          ref="stage"
          :satellites="tracks"
          :reading="reading"
          :proximity-mode="view === 'proximity' || mode === 'rendezvous'"
          :hold-point="mode === 'rendezvous' ? rzvFrame?.holdWorldPos : undefined"
          :drift-error="mode === 'rendezvous' ? rzvState.driftError : 0"
          :orbit-lines="orbitLines"
        />
        <div class="float-footer">
          <label>数据来源
            <select v-model="mode">
              <option value="rendezvous">固定双星抵近演练</option>
              <option value="database">本地数据库</option>
              <option v-if="openerAvailable" value="upstream">主窗口遥测</option>
              <option v-if="sceneOrbits" value="scene">当前运行场景</option>
            </select>
          </label>
          <label v-if="mode !== 'scene' && mode !== 'rendezvous'">遥测卫星
            <select v-model="selectedId" :disabled="!options.length">
              <option v-if="!options.length" value="">暂无可用卫星</option>
              <option v-for="item in options" :key="item.id" :value="item.id">{{ item.satelliteName }}</option>
            </select>
          </label>
          <label v-if="view === 'proximity' && mode === 'database'">目标卫星
            <select v-model="targetId">
              <option v-for="item in options.filter(item => item.id !== selectedId)" :key="item.id" :value="item.id">{{ item.satelliteName }}</option>
            </select>
          </label>
          <label v-if="mode === 'scene' && allScenes.length > 1">场景
            <select :value="scene?.id || ''" @change="switchScene(($event.target as HTMLSelectElement).value)">
              <option v-for="item in allScenes" :key="item.id" :value="item.id">{{ item.name }}</option>
            </select>
          </label>
          <label v-if="mode === 'scene'">检查卫星
            <select v-model="selectedId">
              <option v-for="orbit in sceneOrbits" :key="orbit.satellite.id" :value="orbit.satellite.id">{{ orbit.satellite.name }}</option>
            </select>
          </label>
          <label v-if="mode === 'rendezvous'">检查卫星
            <select v-model="selectedId">
              <option :value="RENDEZVOUS_CHASER_ID">追赶星 · 灵眸服务星</option>
              <option :value="RENDEZVOUS_TARGET_ID">目标星 · 天枢参考星</option>
            </select>
          </label>
          <button data-action="secondary" type="button" class="float-button" :disabled="!selectedTrack" @click="inspection = true">查看 3D 模型</button>
          <p v-if="issue" class="source-error" role="status">{{ issue }}</p>
        </div>
      </section>

      <aside class="float-side">
        <section v-if="mode === 'rendezvous'" class="float-panel rzv-panel">
          <div class="float-panel-head">
            <h2>轨道偏移与点火修正</h2>
            <span :class="['rzv-phase', rzvState.phase]">{{ rzvPhaseLabel }}</span>
          </div>
          <p class="rzv-status">{{ rzvState.statusText }}</p>
          <div class="rzv-cw-bar">
            <span>C-W 动力学 · RK4</span>
            <span>n={{ CW_MEAN_MOTION.toFixed(5) }} rad/s · T={{ CW_PERIOD_MIN.toFixed(1) }} min</span>
          </div>
          <div class="rzv-metrics">
            <div><span>偏离标称位</span><strong>{{ Math.round(rzvState.driftError) }} m</strong></div>
            <div><span>累计 Δv</span><strong>{{ rzvState.deltaVUsed.toFixed(2) }} m/s</strong></div>
            <div><span>推进剂余量</span><strong>{{ rzvState.propellantPct.toFixed(1) }}%</strong></div>
            <div><span>径向速度 vr</span><strong>{{ rzvState.relVel[0].toFixed(2) }} m/s</strong></div>
            <div><span>沿轨速度 vv</span><strong>{{ rzvState.relVel[1].toFixed(2) }} m/s</strong></div>
            <div><span>法向速度 vh</span><strong>{{ rzvState.relVel[2].toFixed(2) }} m/s</strong></div>
          </div>
          <div class="rzv-btn-grid">
            <button type="button" class="float-button rzv-warn" @click="triggerRzvDrift('mild')">⚠ 制造轨道偏移</button>
            <button type="button" class="float-button rzv-warn" @click="triggerRzvDrift('severe')">⚠ 大幅偏航偏移</button>
            <button type="button" class="float-button rzv-primary rzv-span" :disabled="rzvState.driftError < 8 && !rzvState.autoCorrect" @click="triggerRzvAutoCorrect">
              🔥 一键点火修正（C-W 闭环 · K99001）
            </button>
            <button type="button" class="float-button" :aria-pressed="rzvState.cutaway" @click="toggleRzvCutaway">
              {{ rzvState.cutaway ? '关闭内部透视' : '开启内部透视' }}
            </button>
            <button type="button" class="float-button" @click="triggerRzvReset">重置标称位</button>
          </div>
          <div class="rzv-manual">
            <div class="rzv-manual-head">
              <span class="rzv-manual-title">手动点火（K99001–K99007）</span>
              <label class="rzv-tc-check" :title="canSendCmd ? '同步下发真实 EB90/CCSDS 遥控帧并留存审计记录' : '当前角色无遥控发令权限'">
                <input v-model="rzvSendRealTc" type="checkbox" :disabled="!canSendCmd">
                <span>真实遥控帧</span>
              </label>
            </div>
            <div class="rzv-thruster-grid">
              <button type="button" class="float-button rzv-span" :class="{ firing: rzvState.thrusters.main }" @click="toggleRzvThruster('main')">🔥 主推进点火 K99001 (+V)</button>
              <button type="button" class="float-button" :class="{ firing: rzvState.thrusters.yawNeg }" @click="toggleRzvThruster('yawNeg')">↺ 左偏航 K99003</button>
              <button type="button" class="float-button" :class="{ firing: rzvState.thrusters.yawPos }" @click="toggleRzvThruster('yawPos')">↻ 右偏航 K99002</button>
              <button type="button" class="float-button" :class="{ firing: rzvState.thrusters.pitchPos }" @click="toggleRzvThruster('pitchPos')">↑ 抬头 K99004</button>
              <button type="button" class="float-button" :class="{ firing: rzvState.thrusters.pitchNeg }" @click="toggleRzvThruster('pitchNeg')">↓ 低头 K99005</button>
              <button type="button" class="float-button rzv-stop rzv-span" @click="triggerRzvCutoff">⏹ 全通道熄火 K99007</button>
            </div>
            <p v-if="rzvTcNotice" :class="['rzv-tc-notice', { error: rzvTcError }]">{{ rzvTcNotice }}</p>
          </div>
        </section>
        <section class="float-panel">
          <div class="float-panel-head"><h2>遥测位置</h2><span class="reading-time">{{ sampleTime ? clockLabel(sampleTime) : '等待位置' }}</span></div>
          <div v-if="!coordinates.length" class="position-row">{{ tracks.length ? '当前相对遥测只提供星间位移。' : '收到位置记录后显示经纬度和离地高度。' }}</div>
          <div v-for="item in coordinates" :key="item.id" class="position-row">
            <strong>{{ item.name }}</strong>
            <span>经度 {{ item.longitude }}° · 纬度 {{ item.latitude }}° · 高度 {{ item.altitude }} km</span>
          </div>
        </section>
        <section v-show="view === 'proximity' || mode === 'rendezvous'" class="float-panel distance-panel">
          <div class="float-panel-head"><h2>星间距离</h2></div>
          <div class="distance-value">
            <strong>{{ reading ? (mode === 'rendezvous' ? reading.distance.toFixed(1) : (reading.distance / 1000).toFixed(2)) : '—' }}</strong>
            <span>{{ mode === 'rendezvous' ? 'm' : 'km' }}</span>
          </div>
          <dl class="relative-values">
            <div v-for="(axis, index) in axes" :key="axis.label">
              <dt :style="{ color: axis.color }">{{ axis.label }}</dt>
              <dd>{{ reading ? (mode === 'rendezvous' ? reading.relative[index]!.toFixed(1) + ' m' : (reading.relative[index]! / 1000).toFixed(2) + ' km') : '—' }}</dd>
            </div>
          </dl>
        </section>
        <section v-show="view === 'proximity'" class="float-panel">
          <div class="float-panel-head"><h2>星间距离趋势</h2></div>
          <div ref="distanceChartEl" class="float-chart" aria-label="星间距离趋势"></div>
        </section>
        <section v-show="view === 'proximity'" class="float-panel">
          <div class="float-panel-head"><h2>相对位移</h2></div>
          <div ref="offsetChartEl" class="float-chart" aria-label="径向、沿轨和法向位移趋势"></div>
        </section>
        <details class="float-panel optical-panel" @toggle="imageOpen = ($event.target as HTMLDetailsElement).open">
          <summary class="float-panel-head">相机图像</summary>
          <ProximityImages
            v-if="imageOpen"
            :satellite-code="imageSatellite"
            :satellite-id="selectedTrack?.id"
            :satellite-name="selectedTrack?.name"
            :reading="reading"
            :firing="selectedTrackFiring"
            :altitude-km="selectedAltitudeKm"
            :pair-options="satPairOptions"
            :capture-sat-pair="captureSatPair"
            :capture-frame="captureStageFrame"
          />
        </details>
      </aside>
    </main>

    <SatelliteModelDialog v-if="inspection && selectedTrack"
      :title="selectedTrack.name" :model="selectedTrack.model" :attitude="attitudeDeltas[selectedTrack.id]" @close="inspection = false" />
  </div>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, shallowRef, watch } from 'vue'
import { Cartesian3, Cartographic, JulianDate, Math as CesiumMath } from 'cesium'
import * as echarts from 'echarts'
import ProximityImages from '../components/ProximityImages.vue'
import ProximityStage from '../components/ProximityStage.vue'
import SatelliteModelDialog from '../components/SatelliteModelDialog.vue'
import { orbitProximityReading, relativePosition, telemetryProximityReading } from '../simulation/proximityDisplay'
import type { ProximityReading, RelativeVector } from '../simulation/proximityDisplay'
import { cacheSceneRuntime, hydrateSceneRuntimes, readSceneRuntime, removeSceneRuntime, sceneClock, sceneRuntimeKey, stateText } from '../simulation/runtime'
import type { Runtime } from '../simulation/runtime'
import { DEFAULT_ARM_POSE, IDLE_THRUSTERS, readLiveManeuver, saveLiveManeuver, subscribeTwinEvents } from '../simulation/digitalTwinBus'
import type { ThrusterState } from '../simulation/digitalTwinBus'
import {
  CW_MEAN_MOTION, CW_PERIOD_MIN,
  RENDEZVOUS_CHASER_ID, RENDEZVOUS_TARGET_ID,
  computeRendezvousFrame, computeRendezvousOrbitLine, createInitialRendezvousState, createRendezvousModels,
  cutoffRendezvousThrusters, injectOrbitDrift, resetRendezvousNominal,
  startAutoCorrection, stepRendezvous, toggleManualThruster,
} from '../simulation/rendezvousDemo'
import { canCommandRole, getStoredRole } from '../utils/roles'
import { presetSatelliteModel, readDisplayModel, sceneSatelliteModel } from '../simulation/satelliteModels'
import type { SatelliteModel } from '../simulation/satelliteModels'
import { previewOrbitLine, previewOrbits, previewPosition, previewVelocity } from '../simulation/scenePreview'
import { getCurrentScene, listScenes } from '../simulation/sceneSources'
import type { Scene } from '../simulation/model'
import { localTelemetryStream, readLocalSatellites } from '../utils/localTelemetry'
import type { LocalPacket } from '../utils/localTelemetry'
import { j2000ToEcef } from '../utils/coordinateTransform'
import { platformJson } from '../utils/platformApi'
import { appRouteUrl } from '../utils/assetUrl'

type Source = 'rendezvous' | 'database' | 'upstream' | 'scene'
type View = 'ordinary' | 'proximity' | 'formation' | 'custom'
type Metadata = { id: string; satelliteName: string; satelliteCode: string; bucket: string; local?: boolean }
type TrackPoint = { position: Cartesian3; velocity?: Cartesian3; inertial?: Cartesian3; time: number }

const tabs = [
  { value: 'ordinary', label: '单星视图' },
  { value: 'proximity', label: '双星抵近视图' },
  { value: 'formation', label: '多星编队视图' },
] as const
const axes = [
  { label: '径向 X', color: '#66d9ff' },
  { label: '沿轨 Y', color: '#ffd086' },
  { label: '法向 Z', color: '#a5a2fb' },
]
const url = new URL(window.location.href)
const openerAvailable = Boolean(window.opener)
const requestedView = url.searchParams.get('view')
const requestedSceneId = url.searchParams.get('scene') || ''
const requestedSatellite = url.searchParams.get('satellite') || ''
const view = ref<View>(tabs.find(tab => tab.value === requestedView)?.value || 'proximity')
const mode = ref<Source>(url.searchParams.get('source') === 'rendezvous' ? 'rendezvous'
  : url.searchParams.get('source') === 'scene' ? 'scene'
  : openerAvailable && requestedSatellite && !requestedSatellite.startsWith('LOCAL-') ? 'upstream' : 'database')
const viewTitle = computed(() => tabs.find(tab => tab.value === view.value)?.label || '自定义场景视图')
const selectedId = ref(requestedSatellite)
const targetId = ref('')
const stage = ref<InstanceType<typeof ProximityStage>>()
const metadata = shallowRef<Metadata[]>([])
const positions = shallowRef<Record<string, TrackPoint>>({})
const upstream = shallowRef<{ reading?: ProximityReading; point?: TrackPoint; history: boolean }>()
const allScenes = shallowRef<Scene[]>([])
const scene = shallowRef<Scene>()
const runtime = shallowRef<Runtime>()
const sceneOrbits = computed(() => scene.value && runtime.value ? previewOrbits(scene.value) : undefined)

function fallbackPreviewRuntime(targetScene: Scene): Runtime {
  const startMs = Date.parse(targetScene.start) || Date.now()
  return { state: 'running', speed: 1, clock: startMs, lastTick: Date.now(), steps: 0, samples: [{ clock: startMs, speed: 1 }] }
}

function switchScene(sceneId: string) {
  const picked = allScenes.value.find(item => item.id === sceneId)
  if (!picked) return
  baseModels.clear()
  modelOverrides.value = {}
  attitudeDeltas.value = {}
  lastManeuverAt.clear()
  scene.value = picked
  runtime.value = readSceneRuntime(picked.id) || fallbackPreviewRuntime(picked)
  view.value = picked.mode
  selectedId.value = picked.satellites[0]?.id || ''
  history.value = []
  void hydrateLiveManeuvers()
}
const clock = ref(Date.now())
const issue = ref('')
const inspection = ref(false)
const imageOpen = ref(false)
const distanceChartEl = ref<HTMLElement>()
const offsetChartEl = ref<HTMLElement>()
const history = shallowRef<ProximityReading[]>([])
const baseModels = new Map<string, SatelliteModel>()
const modelOverrides = shallowRef<Record<string, SatelliteModel>>({})
const attitudeDeltas = shallowRef<Record<string, { roll: number; pitch: number; yaw: number }>>({})
const lastManeuverAt = new Map<string, number>()
const context = new AbortController()
let distanceChart: echarts.ECharts | undefined
let offsetChart: echarts.ECharts | undefined
let observer: ResizeObserver | undefined
let clockTimer: number | undefined
let stopLocal: (() => void) | undefined
let stopTwinSub: (() => void) | undefined
let replaying = false

const options = computed(() => metadata.value.filter(item => mode.value === 'database' ? item.local : !item.local))
const chosenSatellite = computed(() => options.value.find(item => item.id === selectedId.value))
const imageSatellite = computed(() => mode.value === 'scene'
  ? sceneOrbits.value?.find(item => item.satellite.id === selectedId.value)?.satellite.sourceCode
  : chosenSatellite.value?.local ? undefined : chosenSatellite.value?.satelliteCode)
const selectedTrackFiring = computed(() => {
  const t = selectedTrack.value?.model.appearance.thrusters
  return Boolean(t && (t.main || t.yawPos || t.yawNeg || t.pitchPos || t.pitchNeg))
})
const selectedAltitudeKm = computed(() => {
  const pos = selectedTrack.value?.position
  if (!pos) return undefined
  const c = Cartographic.fromCartesian(pos)
  return c ? c.height / 1000 : undefined
})
const captureStageFrame = () => stage.value?.captureFrame() ?? null
const satPairOptions = computed(() => {
  const list = tracks.value
  if (list.length < 2) return []
  const pairs: Array<{ key: string; fromId: string; toId: string; label: string }> = []
  for (let i = 0; i < list.length; i++) {
    for (let j = 0; j < list.length; j++) {
      if (i === j) continue
      const from = list[i]!
      const to = list[j]!
      pairs.push({
        key: `${from.id}::${to.id}`,
        fromId: from.id,
        toId: to.id,
        label: `${from.name} 拍 ${to.name}`,
      })
    }
  }
  return pairs
})
const captureSatPair = (fromId: string, toId: string, fovDeg: number) =>
  stage.value?.captureSatelliteCamera(fromId, toId, fovDeg) ?? null
const sceneTime = computed(() => scene.value && runtime.value ? sceneClock(scene.value, runtime.value, clock.value) : 0)
const elapsed = computed(() => scene.value ? Math.max(0, sceneTime.value - Date.parse(scene.value.start)) / 1000 : 0)
const rzvModels = createRendezvousModels()
const rzvState = ref(createInitialRendezvousState())
const rzvClock = ref(Date.now())
const canSendCmd = canCommandRole(getStoredRole())
const rzvSendRealTc = ref(canSendCmd)
const rzvTcNotice = ref('')
const rzvTcError = ref(false)
const rzvCmdMap = new Map<string, { id: number; cmdCode: string; cmdName: string }>()
let rzvLastStepMs = Date.now()
let rzvLastSyncKey = ''
let rzvTimer: number | undefined

const THRUSTER_TO_CODE: Record<keyof ThrusterState, string> = {
  main: 'K99001',
  yawPos: 'K99002',
  yawNeg: 'K99003',
  pitchPos: 'K99004',
  pitchNeg: 'K99005',
}

async function loadRendezvousCommands() {
  try {
    const data = await platformJson<{ records?: Array<{ id: number; cmdCode: string; cmdName: string }> } | Array<{ id: number; cmdCode: string; cmdName: string }>>(
      `/api/commands?sourceSheet=${encodeURIComponent('推进点火遥控指令')}&pageNo=1&pageSize=20`,
    )
    const list = Array.isArray(data) ? data : (data?.records || [])
    for (const cmd of list) {
      if (cmd?.cmdCode && cmd?.id) rzvCmdMap.set(String(cmd.cmdCode).toUpperCase(), cmd)
    }
  } catch {
    // Non-blocking when unauthenticated or offline
  }
}

async function dispatchRzvTelecommand(code: string) {
  if (!rzvSendRealTc.value || !canSendCmd) return
  if (!rzvCmdMap.size) await loadRendezvousCommands()
  const cmd = rzvCmdMap.get(code.toUpperCase())
  if (!cmd) {
    rzvTcError.value = true
    rzvTcNotice.value = `未找到预置遥控指令 ${code}（仅演示本地动力学）`
    return
  }
  try {
    const res = await platformJson<{ finalHex?: string }>('/api/commands/send', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        commandId: cmd.id,
        satelliteName: RENDEZVOUS_CHASER_ID,
        params: {},
      }),
    })
    rzvTcError.value = false
    const hex = res?.finalHex ? ` · 帧=${res.finalHex.slice(0, 18)}…` : ''
    rzvTcNotice.value = `✅ 已下发真实遥控帧 ${cmd.cmdCode}「${cmd.cmdName}」并留存审计${hex}`
  } catch (err) {
    rzvTcError.value = true
    rzvTcNotice.value = `遥控帧下发失败：${(err as Error).message}`
  }
}
const rzvOrbitLine = [{ key: 'rendezvous-leo', positions: computeRendezvousOrbitLine(240), color: '#38bdf8' }]
const orbitLines = computed(() => {
  if (mode.value === 'rendezvous') return rzvOrbitLine
  if (mode.value === 'scene' && sceneOrbits.value?.length) {
    const seen = new Set<string>()
    return sceneOrbits.value.flatMap(orbit => {
      if (seen.has(orbit.key)) return []
      seen.add(orbit.key)
      return [{ key: `${scene.value?.id || 'scene'}:${orbit.key}`, positions: previewOrbitLine(orbit), color: orbit.color }]
    })
  }
  return []
})
const rzvFrame = computed(() => mode.value === 'rendezvous' ? computeRendezvousFrame(rzvState.value, rzvClock.value) : undefined)
const rzvChaserModel = computed<SatelliteModel>(() => ({
  ...rzvModels.chaser,
  appearance: {
    ...rzvModels.chaser.appearance,
    cutaway: rzvState.value.cutaway,
    thrusters: { ...rzvState.value.thrusters },
  },
}))
const rzvPhaseLabel = computed(() => ({
  holding: '标称保持',
  drifted: '轨道偏移',
  correcting: '点火修正中',
  manual: '手动点火',
  converged: '已回归标称位',
})[rzvState.value.phase])

function syncRzvTwin(force = false) {
  const s = rzvState.value
  const t = s.thrusters
  const key = `${+s.cutaway}|${+t.main}${+t.yawPos}${+t.yawNeg}${+t.pitchPos}${+t.pitchNeg}|${s.phase}`
  if (!force && key === rzvLastSyncKey) return
  rzvLastSyncKey = key
  const payload = {
    satelliteId: RENDEZVOUS_CHASER_ID,
    cutaway: s.cutaway,
    attitudeDelta: { ...s.attitudeDelta },
    thrusters: { ...s.thrusters },
    armPose: { ...DEFAULT_ARM_POSE },
    updatedAt: Date.now(),
  }
  saveLiveManeuver(payload)
  if (force) {
    void platformJson('/api/simulation/maneuvers', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ ...payload, cmdCode: 'RENDEZVOUS', cmdName: '双星抵近演练', label: rzvPhaseLabel.value }),
    }).catch(() => {})
  }
}

function triggerRzvDrift(preset: 'mild' | 'severe') {
  injectOrbitDrift(rzvState.value, preset)
  syncRzvTwin(true)
}
function triggerRzvAutoCorrect() {
  startAutoCorrection(rzvState.value)
  syncRzvTwin(true)
  void dispatchRzvTelecommand('K99001')
}
function toggleRzvThruster(key: keyof ThrusterState) {
  toggleManualThruster(rzvState.value, key)
  syncRzvTwin(true)
  void dispatchRzvTelecommand(rzvState.value.manualThrusters[key] ? THRUSTER_TO_CODE[key] : 'K99007')
}
function toggleRzvCutaway() {
  rzvState.value.cutaway = !rzvState.value.cutaway
  syncRzvTwin(true)
  if (rzvState.value.cutaway) void dispatchRzvTelecommand('K99008')
}
function triggerRzvCutoff() {
  cutoffRendezvousThrusters(rzvState.value)
  syncRzvTwin(true)
  void dispatchRzvTelecommand('K99007')
}
function triggerRzvReset() {
  resetRendezvousNominal(rzvState.value)
  history.value = []
  syncRzvTwin(true)
}

const sourceLabel = computed(() => mode.value === 'rendezvous' ? '固定双星 · 点火演练'
  : mode.value === 'database' ? '本地数据库 · 仿真遥测'
  : mode.value === 'scene' ? '当前场景 · 轨道仿真' : upstream.value?.history ? '历史回放' : '主窗口遥测')

function baseModelFor(id: string) {
  let model = baseModels.get(id)
  if (!model) {
    if (mode.value === 'scene') {
      const idx = sceneOrbits.value?.findIndex(item => item.satellite.id === id) ?? -1
      const orbit = idx >= 0 ? sceneOrbits.value?.[idx] : undefined
      model = orbit ? sceneSatelliteModel(orbit.satellite, idx) : presetSatelliteModel(0)
    } else {
      model = readDisplayModel(id, presetSatelliteModel(Math.max(0, metadata.value.findIndex(item => item.id === id))))
    }
    baseModels.set(id, model)
  }
  return model
}

function modelFor(id: string) {
  return modelOverrides.value[id] ?? baseModelFor(id)
}

function findMatchingSatelliteId(rawId: string, allowFallback: boolean) {
  if (mode.value === 'scene') {
    const orbits = sceneOrbits.value || []
    const matched = orbits.find(o =>
      o.satellite.id === rawId || o.satellite.code === rawId || o.satellite.sourceCode === rawId
    )
    if (matched) return matched.satellite.id
    if (allowFallback) return selectedId.value || orbits[0]?.satellite.id
    return undefined
  }
  const available = options.value
  const matched = available.find(item =>
    item.id === rawId || item.satelliteCode === rawId || item.bucket === rawId
  )
  if (matched) return matched.id
  if (allowFallback) return selectedId.value || available[0]?.id
  return undefined
}

function applyManeuverState(rawId: string, payload: Record<string, unknown>, allowFallback = false) {
  const targetId = findMatchingSatelliteId(rawId, allowFallback)
  if (!targetId) return
  const incomingAt = Number(payload.updatedAt) || Date.now()
  const prevAt = lastManeuverAt.get(targetId) || 0
  if (incomingAt < prevAt) return
  lastManeuverAt.set(targetId, incomingAt)

  const cur = modelFor(targetId)
  const nextModel: SatelliteModel = {
    ...cur,
    appearance: {
      ...cur.appearance,
      cutaway: payload.cutaway !== undefined ? Boolean(payload.cutaway) : cur.appearance.cutaway,
      wingAngle: payload.wingAngle !== undefined && Number.isFinite(Number(payload.wingAngle))
        ? Number(payload.wingAngle) : cur.appearance.wingAngle,
      thrusters: payload.thrusters && typeof payload.thrusters === 'object'
        ? { ...IDLE_THRUSTERS, ...(payload.thrusters as Record<string, boolean>) }
        : cur.appearance.thrusters,
      armPose: payload.armPose && typeof payload.armPose === 'object'
        ? { ...DEFAULT_ARM_POSE, ...(payload.armPose as Record<string, number>) }
        : cur.appearance.armPose,
    },
  }
  modelOverrides.value = { ...modelOverrides.value, [targetId]: nextModel }

  if (payload.attitudeDelta && typeof payload.attitudeDelta === 'object') {
    const d = payload.attitudeDelta as Record<string, unknown>
    attitudeDeltas.value = {
      ...attitudeDeltas.value,
      [targetId]: {
        roll: Number(d.roll) || 0,
        pitch: Number(d.pitch) || 0,
        yaw: Number(d.yaw) || 0,
      },
    }
  }
}

async function hydrateLiveManeuvers() {
  const ids = mode.value === 'scene'
    ? (sceneOrbits.value || []).map(o => o.satellite.id)
    : options.value.map(item => item.id)
  for (const id of ids) {
    const localState = readLiveManeuver(id)
    if (localState.updatedAt > 0) {
      applyManeuverState(id, localState as unknown as Record<string, unknown>, false)
    }
  }
  try {
    const remoteStates = await platformJson<Record<string, Record<string, unknown>>>('/api/simulation/maneuvers')
    if (remoteStates && typeof remoteStates === 'object') {
      const entries = Object.entries(remoteStates)
        .sort((a, b) => (Number(a[1]?.updatedAt) || 0) - (Number(b[1]?.updatedAt) || 0))
      for (const [satId, state] of entries) {
        if (state && typeof state === 'object') applyManeuverState(satId, state, false)
      }
    }
  } catch {
    // Keep localStorage / BroadcastChannel state if backend endpoint is unavailable or unauthenticated
  }
}

const reading = computed<ProximityReading | undefined>(() => {
  if (mode.value === 'rendezvous') return rzvFrame.value?.reading
  if (view.value !== 'proximity') return
  if (mode.value === 'upstream') return upstream.value?.reading
  if (mode.value === 'scene') {
    const orbits = sceneOrbits.value
    if (orbits?.[0] && orbits[1]) return orbitProximityReading([orbits[0], orbits[1]], elapsed.value, sceneTime.value)
    return
  }
  const chaser = positions.value[selectedId.value]
  const target = positions.value[targetId.value]
  if (!chaser?.inertial || !target?.inertial || !target.velocity || chaser.time !== target.time) return
  const delta = Cartesian3.subtract(chaser.inertial, target.inertial, new Cartesian3())
  const radial = Cartesian3.normalize(target.inertial, new Cartesian3())
  const normal = Cartesian3.normalize(Cartesian3.cross(target.inertial, target.velocity, new Cartesian3()), new Cartesian3())
  const along = Cartesian3.cross(normal, radial, new Cartesian3())
  const relative: RelativeVector = [Cartesian3.dot(delta, radial), Cartesian3.dot(delta, along), Cartesian3.dot(delta, normal)]
  return { target: target.position, chaser: chaser.position, distance: Cartesian3.magnitude(delta), relative, time: target.time }
})

const tracks = computed(() => {
  if (mode.value === 'rendezvous' && rzvFrame.value) {
    return [
      {
        id: RENDEZVOUS_CHASER_ID,
        name: '灵眸服务星',
        model: rzvChaserModel.value,
        time: rzvClock.value,
        attitudeDelta: rzvState.value.attitudeDelta,
        position: rzvFrame.value.chaserPos,
        velocity: rzvFrame.value.targetVel,
      },
      {
        id: RENDEZVOUS_TARGET_ID,
        name: '天枢参考星',
        model: rzvModels.target,
        time: rzvClock.value,
        position: rzvFrame.value.targetPos,
        velocity: rzvFrame.value.targetVel,
      },
    ]
  }
  if (mode.value === 'scene') {
    return (sceneOrbits.value || []).map((orbit, index) => {
      const id = orbit.satellite.id
      const isChaser = view.value === 'proximity' && index === 0
      return {
        id, name: orbit.satellite.name, model: modelFor(id), time: sceneTime.value,
        attitudeDelta: attitudeDeltas.value[id],
        position: previewPosition(orbit, elapsed.value, isChaser),
        velocity: previewVelocity(orbit, elapsed.value, isChaser),
      }
    })
  }
  if (mode.value === 'upstream') {
    const id = selectedId.value
    const name = chosenSatellite.value?.satelliteName || id
    if (view.value === 'proximity' && reading.value) {
      const { chaser, target, time } = reading.value
      return [
        { id, name, model: modelFor(id), attitudeDelta: attitudeDeltas.value[id], position: chaser, time },
        { id: 'relative-reference', name: '目标星相对参考', model: modelFor('relative-reference'), position: target, time },
      ]
    }
    const point = upstream.value?.point
    return point ? [{ id, name, model: modelFor(id), attitudeDelta: attitudeDeltas.value[id], ...point }] : []
  }
  const ids = view.value === 'formation' ? options.value.map(item => item.id)
    : view.value === 'proximity' ? [selectedId.value, targetId.value] : [selectedId.value]
  return ids.flatMap(id => {
    const point = positions.value[id]
    const satellite = options.value.find(item => item.id === id)
    return point && satellite
      ? [{ id, name: satellite.satelliteName, model: modelFor(id), attitudeDelta: attitudeDeltas.value[id], ...point }]
      : []
  })
})

const selectedTrack = computed(() => tracks.value.find(item => item.id === selectedId.value) || tracks.value[0])
const sampleTime = computed(() => selectedTrack.value?.time)
const coordinates = computed(() => tracks.value.flatMap(item => {
  // A relative telemetry plot has no absolute position for the reference target.
  if (mode.value === 'upstream' && view.value === 'proximity' && reading.value) return []
  const ground = Cartographic.fromCartesian(item.position)
  return ground ? [{ id: item.id, name: item.name,
    longitude: CesiumMath.toDegrees(ground.longitude).toFixed(4),
    latitude: CesiumMath.toDegrees(ground.latitude).toFixed(4), altitude: (ground.height / 1000).toFixed(2) }] : []
}))

function clockLabel(time: number) {
  return new Date(time).toLocaleTimeString('zh-CN', { hour12: false })
}

function pointFrom(params: Record<string, { value?: number | string }>, time: number, local: boolean): TrackPoint | undefined {
  const number = (code: string) => {
    const value = params[code]?.value
    return typeof value === 'number' || typeof value === 'string' && value.trim() ? Number(value) : NaN
  }
  const groups = [
    ['TMEGNC1003', 'TMEGNC1004', 'TMEGNC1005', 'TMEGNC1006', 'TMEGNC1007', 'TMEGNC1008'],
    ['TMEGNC2075', 'TMEGNC2076', 'TMEGNC2077', 'TMEGNC2078', 'TMEGNC2079', 'TMEGNC2080'],
  ]
  const group = groups.find(codes => codes.slice(0, 3).map(number).every(Number.isFinite))
  if (!group) return
  const values = group.slice(0, 3).map(number)
  const xyz = values as RelativeVector
  const scale = !local && Math.hypot(...xyz) < 100_000 ? 1000 : 1
  const inertial = Cartesian3.multiplyByScalar(new Cartesian3(...xyz), scale, new Cartesian3())
  if (Cartesian3.magnitude(inertial) < 6_000_000) return
  const speed = group.slice(3).map(number)
  const position = j2000ToEcef(inertial, null, JulianDate.fromDate(new Date(time))).position
  return { position, inertial, time, velocity: speed.every(Number.isFinite) ? new Cartesian3(...speed as RelativeVector) : undefined }
}

function pointFromPacket(packets: LocalPacket[]) {
  const packet = packets.findLast(item => item._APID === '01B1')
  return packet ? pointFrom(packet._PARAMS, Date.parse(packet._TIME), true) : undefined
}

function selectValidSatellite() {
  const available = options.value
  if (!available.some(item => item.id === selectedId.value)) selectedId.value = available[0]?.id || ''
  if (!available.some(item => item.id === targetId.value && item.id !== selectedId.value)) {
    targetId.value = available.find(item => item.id !== selectedId.value)?.id || ''
  }
}

function requestSync() {
  if (mode.value === 'upstream' && selectedId.value) {
    window.opener?.postMessage({ type: 'float:ready', satelliteId: selectedId.value }, window.location.origin)
  }
}
function receivePosition(event: MessageEvent) {
  if (mode.value !== 'upstream' || event.source !== window.opener || event.origin !== window.location.origin) return
  const data = event.data
  if (data?.type === 'replay:start' || data?.type === 'replay:stop') {
    const next = data.type === 'replay:start'
    if (next !== replaying) { upstream.value = undefined; history.value = [] }
    replaying = next
    return
  }
  const historyFrame = data?.type === 'replay:frame'
  if (!historyFrame && data?.type !== 'realtime:sync' || historyFrame !== replaying || !data.params) return
  if (historyFrame ? data.bucket !== chosenSatellite.value?.bucket : String(data.satelliteId) !== selectedId.value) return
  const time = Date.parse(data.time) || Date.now()
  const relative = relativePosition(data.params)
  upstream.value = { reading: relative ? telemetryProximityReading(relative, time) : undefined,
    point: pointFrom(data.params, time, false), history: historyFrame }
}

function syncRuntime(event: StorageEvent) {
  if (scene.value && event.key === sceneRuntimeKey(scene.value.id)) runtime.value = readSceneRuntime(scene.value.id)
}

watch([mode, metadata], () => {
  if (mode.value === 'rendezvous') {
    view.value = 'proximity'
    selectedId.value = RENDEZVOUS_CHASER_ID
    return
  }
  if (mode.value === 'scene') {
    if (!sceneOrbits.value || !scene.value) return
    if (!requestedView || !tabs.some(tab => tab.value === requestedView)) {
      view.value = scene.value.mode
    }
    if (!sceneOrbits.value.some(orbit => orbit.satellite.id === selectedId.value)) {
      selectedId.value = sceneOrbits.value[0]?.satellite.id || ''
    }
  } else {
    if (mode.value === 'upstream' && view.value === 'formation') view.value = 'proximity'
    selectValidSatellite()
    requestSync()
  }
})
watch([mode, view, selectedId, targetId], () => { history.value = []; inspection.value = false })
watch(selectedId, () => {
  if (mode.value === 'scene' || mode.value === 'rendezvous') return
  selectValidSatellite()
  upstream.value = undefined
  requestSync()
})
watch(view, value => { if (value === 'formation' && mode.value === 'upstream') mode.value = 'database' })
watch(reading, next => {
  if (!next || next.time === history.value.at(-1)?.time) return
  if ((mode.value === 'scene' || mode.value === 'rendezvous') && Math.abs(next.time - (history.value.at(-1)?.time || 0)) < 450) return
  history.value = [...history.value.slice(-59), next]
})

function renderCharts() {
  const isMeters = mode.value === 'rendezvous'
  const unit = isMeters ? ' m' : ' km'
  const div = isMeters ? 1 : 1000
  const series = (values: number[], color: string, name: string): echarts.LineSeriesOption => ({
    name, type: 'line', showSymbol: values.length < 2, data: values, lineStyle: { width: 2, color }, itemStyle: { color },
  })
  const common: echarts.EChartsOption = {
    animation: false, grid: { top: 24, left: 15, right: 15, bottom: 20, containLabel: true },
    xAxis: { type: 'category', data: history.value.map(item => clockLabel(item.time)), axisLabel: { color: '#9cb9ce' } },
    yAxis: { type: 'value', scale: true, axisLabel: { color: '#9cb9ce' }, splitLine: { lineStyle: { color: '#22374a' } } },
    tooltip: { trigger: 'axis', valueFormatter: value => Number(value).toFixed(isMeters ? 1 : 2) + unit },
  }
  distanceChart?.setOption({ ...common, series: [series(history.value.map(item => item.distance / div), '#72ddff', '星间距离')] })
  offsetChart?.setOption({
    ...common, legend: { top: 2, textStyle: { color: '#b3cfe3', fontSize: 11 } },
    series: axes.map((axis, index) => series(history.value.map(item => item.relative[index]! / div), axis.color, axis.label)),
  })
}
watch(history, renderCharts)

onMounted(async () => {
  if (distanceChartEl.value) distanceChart = echarts.init(distanceChartEl.value)
  if (offsetChartEl.value) offsetChart = echarts.init(offsetChartEl.value)
  observer = new ResizeObserver(() => { distanceChart?.resize(); offsetChart?.resize() })
  if (distanceChartEl.value) observer.observe(distanceChartEl.value)
  if (offsetChartEl.value) observer.observe(offsetChartEl.value)
  clockTimer = window.setInterval(() => { if (mode.value === 'scene') clock.value = Date.now() }, 150)
  rzvLastStepMs = Date.now()
  rzvTimer = window.setInterval(() => {
    if (mode.value !== 'rendezvous') return
    const now = Date.now()
    const dt = (now - rzvLastStepMs) / 1000
    rzvLastStepMs = now
    stepRendezvous(rzvState.value, dt)
    rzvClock.value = now
    syncRzvTwin(false)
  }, 100)
  if (mode.value === 'rendezvous') {
    view.value = 'proximity'
    selectedId.value = RENDEZVOUS_CHASER_ID
  }
  window.addEventListener('message', receivePosition)
  window.addEventListener('storage', syncRuntime)
  const signal = AbortSignal.any([context.signal, AbortSignal.timeout(5000)])
  const [local, remote, activeScene, scenesList] = await Promise.allSettled([
    readLocalSatellites(signal),
    platformJson<Metadata[]>('/api/telemetry/meta/satellites', { signal }),
    getCurrentScene(),
    listScenes(),
    hydrateSceneRuntimes(),
  ])
  void loadRendezvousCommands()
  if (context.signal.aborted) return
  const scenes = scenesList.status === 'fulfilled' && Array.isArray(scenesList.value) ? scenesList.value : []
  const currentScene = activeScene.status === 'fulfilled' ? activeScene.value : undefined
  if (currentScene && !scenes.some(s => s.id === currentScene.id)) scenes.unshift(currentScene)
  allScenes.value = scenes

  // Resolve matching scene even when URL omits ?source=scene (e.g. /float.html?satellite=<scene-sat-uuid>)
  const matchSatInScene = (s: Scene) =>
    requestedSatellite && s.satellites.find(sat => sat.id === requestedSatellite || sat.code === requestedSatellite || sat.sourceCode === requestedSatellite)
  const sceneByParam = requestedSceneId ? scenes.find(s => s.id === requestedSceneId) : undefined
  const sceneBySat = requestedSatellite
    ? scenes.slice().sort((a, b) => {
        const aLive = readSceneRuntime(a.id)?.state === 'running' ? 1 : 0
        const bLive = readSceneRuntime(b.id)?.state === 'running' ? 1 : 0
        if (aLive !== bLive) return bLive - aLive
        if (currentScene && a.id === currentScene.id) return -1
        if (currentScene && b.id === currentScene.id) return 1
        return 0
      }).find(s => Boolean(matchSatInScene(s)))
    : undefined

  const resolved = sceneByParam || (mode.value !== 'rendezvous' ? sceneBySat : undefined) || currentScene
  if (resolved) {
    scene.value = resolved
    runtime.value = readSceneRuntime(resolved.id) || fallbackPreviewRuntime(resolved)
    if (mode.value !== 'rendezvous' && (sceneByParam || sceneBySat || url.searchParams.get('source') === 'scene')) {
      mode.value = 'scene'
      view.value = (requestedView && tabs.some(tab => tab.value === requestedView) ? requestedView : resolved.mode) as View
      const matchedSat = matchSatInScene(resolved)
      selectedId.value = matchedSat?.id || resolved.satellites[0]?.id || ''
      issue.value = ''
    }
  }
  metadata.value = [
    ...(local.status === 'fulfilled' ? local.value : []),
    ...(remote.status === 'fulfilled' && Array.isArray(remote.value) ? remote.value : []).map(item => ({
      ...item, id: String(item.id || item.satelliteCode), satelliteName: item.satelliteName || item.satelliteCode,
      bucket: item.bucket || item.satelliteCode,
    })),
  ]
  if (mode.value === 'scene' && !sceneOrbits.value) {
    mode.value = 'database'
    issue.value = '当前场景没有可用的运行轨道，已切换到本地数据库。'
  }
  await hydrateLiveManeuvers()
  stopTwinSub = subscribeTwinEvents(ev => {
    if (ev.type === 'model:updated') {
      const targetId = findMatchingSatelliteId(ev.satelliteId, false)
      if (targetId) {
        modelOverrides.value = { ...modelOverrides.value, [targetId]: ev.model }
      }
    } else if (ev.type === 'maneuver:updated') {
      if (mode.value !== 'rendezvous' || ev.state.satelliteId !== RENDEZVOUS_CHASER_ID) {
        applyManeuverState(ev.state.satelliteId, ev.state as unknown as Record<string, unknown>, false)
      }
    } else if (ev.type === 'ai:apply-maneuver') {
      applyManeuverState(String(ev.payload.satelliteId || selectedId.value), ev.payload, true)
    } else if (ev.type === 'runtime:updated') {
      if (ev.runtime) {
        const rt = ev.runtime as unknown as Runtime
        if (rt && Object.hasOwn(stateText, rt.state) && Number.isFinite(rt.clock)) {
          cacheSceneRuntime(ev.sceneId, rt)
        }
      } else {
        removeSceneRuntime(ev.sceneId, false)
      }
      if (scene.value && ev.sceneId === scene.value.id) runtime.value = readSceneRuntime(scene.value.id)
    } else if (ev.type === 'scene:updated') {
      void Promise.allSettled([listScenes(), getCurrentScene()]).then(async ([listRes, curRes]) => {
        if (context.signal.aborted) return
        const nextList = listRes.status === 'fulfilled' && Array.isArray(listRes.value) ? listRes.value : allScenes.value
        const cur = curRes.status === 'fulfilled' ? curRes.value : undefined
        if (cur && !nextList.some(s => s.id === cur.id)) nextList.unshift(cur)
        allScenes.value = nextList
        const kept = (scene.value && nextList.find(s => s.id === scene.value!.id)) || cur
        if (!kept) return
        baseModels.clear()
        modelOverrides.value = {}
        attitudeDeltas.value = {}
        lastManeuverAt.clear()
        scene.value = kept
        runtime.value = readSceneRuntime(kept.id) || fallbackPreviewRuntime(kept)
        if (mode.value === 'scene' && !kept.satellites.some(sat => sat.id === selectedId.value)) {
          selectedId.value = kept.satellites[0]?.id || ''
        }
        await hydrateLiveManeuvers()
      }).catch(() => {})
    }
  })
  if (local.status === 'fulfilled') {
    stopLocal = localTelemetryStream(snapshots => {
      const next = { ...positions.value }
      for (const [id, snapshot] of Object.entries(snapshots)) {
        const point = pointFromPacket(snapshot.packets)
        if (point) next[id] = point
      }
      positions.value = next
      if (mode.value === 'database') issue.value = ''
    }, error => { if (mode.value === 'database') issue.value = '读取本地数据库失败：' + error.message })
  } else if (mode.value === 'database') issue.value = '本地数据库不可用，请检查后端服务。'
})

onBeforeUnmount(() => {
  context.abort()
  stopLocal?.()
  stopTwinSub?.()
  window.clearInterval(clockTimer)
  window.clearInterval(rzvTimer)
  window.removeEventListener('message', receivePosition)
  window.removeEventListener('storage', syncRuntime)
  observer?.disconnect()
  distanceChart?.dispose()
  offsetChart?.dispose()
})
</script>

<style>
html, body, #float-app { width: 100%; min-height: 100%; margin: 0; background: #080f1c; }
</style>

<style scoped>
.float-workbench { display: flex; flex-direction: column; height: 100dvh; overflow: hidden; background: #080f1c; color: #e6f3ff; font: 14px "Microsoft YaHei", Arial, sans-serif; color-scheme: dark; }
.float-workbench :deep(*) { box-sizing: border-box; }
.float-header {
  flex: none;
  min-height: 64px; padding: 8px 18px; display: grid; grid-template-columns: minmax(100px, 1fr) auto minmax(100px, 1fr);
  align-items: center; gap: 10px; border-bottom: 1px solid #294661; background: linear-gradient(120deg, #11283f, #102438 65%, #0a192a);
}
.float-header > a { justify-self: start; }
.float-title { text-align: center; }
h1, h2, p { margin: 0; }
h1 { font-size: clamp(18px, 1.8vw, 26px); letter-spacing: .06em; }
.float-title p { color: #a2bfd6; margin-top: 2px; font-size: 12px; }
.source-badge { justify-self: end; color: #ffd493; border: 1px solid #725533; border-radius: 4px; padding: 6px 9px; background: #302416; white-space: nowrap; }
.source-badge.live { color: #8bf0c6; border-color: #3a8269; background: #123429; }
.float-layout {
  display: grid; flex: 1; min-height: 0;
  grid-template-columns: minmax(0, 1fr) clamp(360px, 29vw, 440px);
  gap: 10px; padding: 10px;
}
.float-side {
  display: flex; flex-direction: column; gap: 8px;
  min-height: 0; overflow-y: auto; padding-right: 3px; scrollbar-width: thin;
}
.float-panel { flex: none; min-width: 0; border: 1px solid #294964; background: #0d1b2b; }
.float-theatre { display: grid; min-height: 0; grid-template-rows: auto minmax(0, 1fr) auto; overflow: hidden; }
.float-panel-head { min-height: 40px; padding: 6px 10px; display: flex; align-items: center; justify-content: space-between; gap: 10px; background: #10283e; border-bottom: 1px solid #294964; }
h2, .optical-panel summary { font-size: 14px; font-weight: 700; }
.float-actions { display: flex; flex-wrap: wrap; gap: 6px; align-items: center; }
.float-button, .float-footer select {
  display: inline-flex; align-items: center; padding: 5px 9px; color: #dbefff; background: #112940; border: 1px solid #345c7e;
  border-radius: 4px; font: inherit; font-size: 13px; cursor: pointer; text-decoration: none; white-space: nowrap;
}
.float-button:hover { color: #98e5fc; border-color: #68beda; }
.float-footer { min-height: 49px; display: flex; flex-wrap: wrap; align-items: center; gap: 8px 15px; padding: 7px 10px; border-top: 1px solid #294964; }
.float-footer label { display: flex; align-items: center; gap: 6px; color: #aec8de; font-size: 13px; }
.position-row { display: grid; gap: 5px; padding: 9px 11px; font-size: 13px; color: #aec8de; }
.position-row strong { color: #dceeff; }
.position-row + .position-row { border-top: 1px solid #223c53; }
.source-error { color: #ffcd9f; font-size: 13px; }
.reading-time { color: #a7bfd3; font-size: 12.5px; font-variant-numeric: tabular-nums; }
.distance-value { display: flex; gap: 7px; align-items: baseline; padding: 13px 12px 9px; color: #85dcff; }
.distance-value strong { font-size: 34px; font-variant-numeric: tabular-nums; }
.relative-values { display: grid; grid-template-columns: repeat(3, 1fr); margin: 0; gap: 5px; padding: 0 10px 10px; }
.relative-values div { background: #12273c; padding: 6px 7px; min-width: 0; }
.relative-values dt, .relative-values dd { margin: 0; font-size: 12.5px; font-variant-numeric: tabular-nums; }
.relative-values dd { padding-top: 3px; }
.float-chart { height: clamp(120px, 16vh, 160px); }
.optical-panel summary { display: list-item; cursor: pointer; }
.rzv-panel { border-color: #35678a; }
.rzv-phase { padding: 2px 8px; border-radius: 999px; font-size: 11.5px; font-weight: 700; background: #14364d; color: #9de1ff; }
.rzv-phase.drifted { background: rgba(217, 119, 6, 0.28); color: #fcd34d; border: 1px solid rgba(251, 191, 36, 0.55); }
.rzv-phase.correcting, .rzv-phase.manual { background: rgba(234, 88, 12, 0.30); color: #ffedd5; border: 1px solid rgba(251, 146, 60, 0.7); }
.rzv-phase.converged, .rzv-phase.holding { background: rgba(16, 185, 129, 0.22); color: #86efac; border: 1px solid rgba(52, 211, 153, 0.45); }
.rzv-status { padding: 8px 10px; font-size: 12.5px; line-height: 1.45; color: #cde8fc; border-bottom: 1px solid #1e3b55; }
.rzv-cw-bar { display: flex; justify-content: space-between; gap: 6px; padding: 5px 10px; font-size: 11px; color: #7dd3fc; background: #0a1f33; border-bottom: 1px solid #1a3750; font-variant-numeric: tabular-nums; }
.rzv-manual-head { display: flex; justify-content: space-between; align-items: center; padding: 0 10px 6px; gap: 8px; }
.rzv-manual-head .rzv-manual-title { padding: 0; }
.rzv-tc-check { display: inline-flex; align-items: center; gap: 4px; font-size: 11.5px; color: #9dd4f5; cursor: pointer; }
.rzv-tc-check input { accent-color: #38bdf8; }
.rzv-tc-notice { margin: 0 10px 10px; padding: 6px 8px; border-radius: 4px; font-size: 11.5px; line-height: 1.4; color: #86efac; background: rgba(16, 185, 129, 0.14); border: 1px solid rgba(52, 211, 153, 0.35); word-break: break-all; }
.rzv-tc-notice.error { color: #fecaca; background: rgba(185, 28, 28, 0.22); border-color: rgba(248, 113, 113, 0.4); }
.rzv-metrics { display: grid; grid-template-columns: repeat(3, 1fr); gap: 5px; padding: 8px 10px; }
.rzv-metrics div { background: #12273c; padding: 6px; display: grid; gap: 2px; min-width: 0; }
.rzv-metrics span { font-size: 11px; color: #95b8d1; }
.rzv-metrics strong { font-size: 13px; color: #eff8ff; font-variant-numeric: tabular-nums; }
.rzv-btn-grid, .rzv-thruster-grid { display: grid; grid-template-columns: 1fr 1fr; gap: 6px; padding: 0 10px 10px; }
.rzv-btn-grid .float-button, .rzv-thruster-grid .float-button { justify-content: center; font-size: 12.5px; padding: 6px 8px; }
.rzv-span { grid-column: 1 / -1; }
.rzv-warn { border-color: #9a6b28 !important; color: #fde68a !important; background: #2c2011 !important; }
.rzv-primary { border-color: #fb923c !important; background: rgba(234, 88, 12, 0.34) !important; color: #fff7ed !important; font-weight: 700; }
.rzv-primary:disabled { opacity: 0.45; cursor: not-allowed; }
.rzv-manual { border-top: 1px dashed #294964; padding-top: 8px; }
.rzv-manual-title { display: block; padding: 0 10px 6px; font-size: 11.5px; color: #99bbd4; }
.rzv-thruster-grid .float-button.firing { background: rgba(234, 88, 12, 0.42); border-color: #fb923c; color: #ffedd5; box-shadow: 0 0 10px rgba(249, 115, 22, 0.32); }
.rzv-stop { border-color: #8f3b44 !important; color: #fecdd3 !important; background: #2e151a !important; }
@media (max-width: 920px) {
  .float-workbench { height: auto; min-height: 100dvh; overflow: visible; }
  .float-layout { grid-template-columns: 1fr; }
  .float-side { overflow-y: visible; padding-right: 0; }
  .float-theatre { grid-template-rows: auto minmax(420px, 52vh) auto; }
}
@media (max-width: 530px) {
  .float-header { grid-template-columns: auto 1fr auto; padding: 9px 8px; gap: 6px; }
  .source-badge { padding: 5px; font-size: 11px; }
  .float-layout { padding: 6px; }
  .float-theatre .float-panel-head { display: grid; }
  .float-theatre { grid-template-rows: auto minmax(340px, 54vh) auto; }
}
</style>
