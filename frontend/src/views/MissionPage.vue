<template>
  <div class="mission-page">
    <div ref="containerRef" class="cesium-stage"></div>

    <div v-if="activeSatellites.length === 0" class="empty-state">
      <h2>请选择卫星</h2>
      <p>选择卫星后会把卫星对应 bucket 传给后端，并开始接收实时遥测。</p>
    </div>

    <aside class="info-panel" :class="{ 'hidden-ui': !ui1Visible }">
      <div class="panel-header">
        <h3>卫星管理</h3>
        <span :class="isConnected ? 'online' : 'offline'">{{ isConnected ? 'ONLINE' : 'OFFLINE' }}</span>
      </div>

      <div class="satellite-list">
        <div
          v-for="satellite in satellites"
          :key="satellite.id"
          class="satellite-row"
          :class="{ selected: selectedSatelliteId === satellite.id, active: satellite.active }"
          @click="focusSatellite(satellite.id)"
        >
          <input
            v-model="satellite.active"
            type="checkbox"
            class="satellite-toggle"
            @click.stop
            @change="toggleSatelliteActive(satellite.id)"
          />
          <div class="satellite-meta">
            <span class="satellite-id">{{ satellite.name }}</span>
            <small>{{ satellite.id }} / {{ satellite.bucket }}</small>
          </div>
          <span class="satellite-time">{{ satellite.launchTime }}</span>
        </div>
      </div>
    </aside>

    <section class="ui1-chart-panel" :class="{ 'hidden-ui': !ui1Visible }">
      <div class="panel-header">
        <h3>数据吞吐量监测</h3>
        <span class="unit-badge">已选: {{ activeSatellites.length }}</span>
      </div>
      <div class="throughput-chart">
        <div
          v-for="(bar, index) in throughputBars"
          :key="index"
          class="throughput-bar"
          :style="{ height: `${bar}%` }"
        ></div>
      </div>
      <div class="chart-footer">
        <span>实时包数</span>
        <b>{{ totalPackets }}</b>
      </div>
      <div class="chart-footer">
        <span>最后时间</span>
        <b>{{ lastPacketTime || '--' }}</b>
      </div>
    </section>

    <section class="top-right-panel" :class="{ 'hidden-ui': !ui1Visible || !focusedSatellite }">
      <div class="satellite-badge">
        <div class="satellite-avatar">SAT</div>
        <strong>{{ focusedSatellite?.name || '--' }}</strong>
        <span>{{ focusedSatellite?.bucket || '--' }}</span>
      </div>
    </section>

    <section class="detail-panel" :class="{ 'hidden-ui': !ui1Visible || !focusedSatellite }">
      <div class="panel-header">
        <h3>卫星详情</h3>
      </div>
      <div class="detail-content">
        <div v-for="item in detailRows" :key="item.label" class="detail-row">
          <span>{{ item.label }}</span>
          <b>{{ item.value }}</b>
        </div>
      </div>
    </section>

    <section class="position-panel" :class="{ 'hidden-ui': !ui1Visible || !focusedSatellite }">
      <div class="panel-header">
        <h3>轨道信息</h3>
      </div>
      <div class="detail-content">
        <div class="detail-row"><span>轨道类型</span><b>{{ focusedSatellite?.orbitType || '--' }}</b></div>
        <div class="detail-row"><span>经度</span><b>{{ formatNumber(currentState.lon, 6) }} deg</b></div>
        <div class="detail-row"><span>纬度</span><b>{{ formatNumber(currentState.lat, 6) }} deg</b></div>
        <div class="detail-row"><span>高度</span><b>{{ formatNumber(currentState.height, 2) }} m</b></div>
        <div class="detail-row"><span>数据模式</span><b>{{ focusedSatellite?.hasLiveData ? '实时/历史数据' : '等待数据' }}</b></div>
      </div>
    </section>

    <div class="ui2-container" :class="{ 'hidden-ui': !ui2Visible || activeSatellites.length === 0 }">
      <div class="left-container">
        <section class="chart-panel">
          <div class="panel-header compact">
            <h3>数据库参数实时监测</h3>
            <span>{{ focusedSatellite?.bucket || '--' }}</span>
          </div>
          <div class="line-chart">
            <svg viewBox="0 0 440 220" preserveAspectRatio="none">
              <polyline :points="chartLinePoints" fill="none" stroke="#22d3ee" stroke-width="3" />
              <polyline :points="chartLinePointsAlt" fill="none" stroke="#a3e635" stroke-width="2" opacity="0.8" />
            </svg>
          </div>
          <div class="chart-stats">
            <div><span>遥测参数</span><b>{{ recentParams[0]?.value || '--' }}</b></div>
            <div><span>实时位置</span><b>{{ formatNumber(currentState.height / 1000, 2) }} km</b></div>
          </div>
        </section>

        <section class="history-panel">
          <div class="panel-header compact">
            <h3>历史查询</h3>
            <span>{{ historyLoading ? '查询中' : `${historyRows.length} 条` }}</span>
          </div>
          <div class="history-controls">
            <input v-model="historyForm.startTime" type="datetime-local" />
            <input v-model="historyForm.endTime" type="datetime-local" />
            <button @click="querySelectedHistory" :disabled="historyLoading || activeSatellites.length === 0">并行查询</button>
          </div>
          <div class="history-table">
            <div v-for="row in historyRows.slice(0, 8)" :key="row.key" class="history-row">
              <span>{{ row.satellite }}</span>
              <b>{{ row.time }}</b>
              <em>{{ row.paramCount }} 参数</em>
            </div>
            <div v-if="historyRows.length === 0" class="empty-small">暂无历史数据</div>
          </div>
        </section>

        <section class="temperature-gauges">
          <div class="panel-header compact">
            <h3>实时温度监测</h3>
          </div>
          <div class="gauge-grid">
            <div v-for="gauge in gauges" :key="gauge.label" class="gauge-item">
              <div class="gauge-value">{{ gauge.value }}</div>
              <div class="gauge-circle" :style="{ '--percent': gauge.percent }">
                <span>{{ gauge.label }}</span>
              </div>
            </div>
          </div>
        </section>
      </div>

      <div class="right-container">
        <section class="satellite-view-panel">
          <div class="panel-header compact">
            <h3>卫星视角</h3>
            <span class="view-badge">多星并行</span>
          </div>
          <select v-model="selectedSatelliteId" @change="focusSatellite(selectedSatelliteId)">
            <option v-for="satellite in activeSatellites" :key="satellite.id" :value="satellite.id">
              {{ satellite.name }} / {{ satellite.bucket }}
            </option>
          </select>
          <div class="params-info">
            <div v-for="item in recentParams.slice(0, 4)" :key="item.code" class="param-card">
              <span>{{ item.name }}</span>
              <b>{{ item.value }}</b>
            </div>
            <div v-if="recentParams.length === 0" class="empty-small">等待该星遥测</div>
          </div>
        </section>

        <section class="propulsion-panel">
          <div class="panel-header compact">
            <h3>推进系统</h3>
          </div>
          <div class="meter-row"><span>推进剂容量</span><b>{{ formatNumber(propellantPercent, 1) }}%</b></div>
          <div class="meter"><i :style="{ width: `${propellantPercent}%` }"></i></div>
          <div class="mini-grid">
            <div><span>压力 A</span><b>{{ formatNumber(pressureA, 2) }}</b></div>
            <div><span>压力 B</span><b>{{ formatNumber(pressureB, 2) }}</b></div>
          </div>
        </section>

        <section class="attitude-panel">
          <div class="panel-header compact">
            <h3>姿态参数</h3>
          </div>
          <div class="detail-row"><span>Roll</span><b>{{ formatNumber(currentState.roll, 2) }} deg</b></div>
          <div class="detail-row"><span>Pitch</span><b>{{ formatNumber(currentState.pitch, 2) }} deg</b></div>
          <div class="detail-row"><span>Yaw</span><b>{{ formatNumber(currentState.yaw, 2) }} deg</b></div>
        </section>

        <section class="orbit-params-panel">
          <div class="panel-header compact">
            <h3>轨道参数监测</h3>
          </div>
          <div class="detail-row"><span>倾角</span><b>{{ focusedSatellite?.inclination || '--' }} deg</b></div>
          <div class="detail-row"><span>周期</span><b>{{ focusedSatellite?.period || '--' }}</b></div>
          <div class="detail-row"><span>链路</span><b class="ok">{{ focusedSatellite?.active ? 'LOCKED' : '--' }}</b></div>
        </section>
      </div>
    </div>

    <div class="control-panel">
      <button @click="selectAllSatellites">选择全部</button>
      <button @click="clearAllSatellites">清空选择</button>
      <button class="integrated-btn" @click="toggleUIAndView">{{ ui1Visible ? '进入综合监测' : '返回卫星管理' }}</button>
      <button @click="toggleTrack" :disabled="!focusedSatellite">{{ isTracking ? '解除跟踪' : '跟踪卫星' }}</button>
      <button @click="resetView" :disabled="!focusedSatellite">全局视角</button>
      <button @click="connect" :disabled="activeSatellites.length === 0">重连遥测</button>
      <button class="danger" @click="close">断开</button>
    </div>
  </div>
</template>

<script setup lang="ts">
import { telemetrySocketUrl } from '../utils/platformApi'
import { computed, nextTick, onMounted, onUnmounted, reactive, ref, watch } from 'vue'
import * as Cesium from 'cesium'
import { EarthManager } from '../core/EarthManager'
import { useTelemetryWs } from '../hooks/useTelemetryWs'

type ParamItem = {
  paramCode?: string
  paramName?: string
  rawValue?: unknown
  value?: unknown
  engineeringValue?: unknown
  unit?: string
}

type TelemetryPacket = {
  _APID?: string
  _TIME?: string
  type?: string
  Satellite?: string
  satellite?: string
  satelliteId?: string
  satId?: string
  bucket?: string
  id?: string
  _PARAMS?: Record<string, ParamItem>
  [key: string]: unknown
}

type SatelliteState = {
  lon: number
  lat: number
  height: number
  yaw: number
  pitch: number
  roll: number
}

type SatelliteItem = {
  id: string
  name: string
  bucket: string
  launchTime: string
  orbitType: string
  inclination: number
  period: string
  active: boolean
  hasLiveData: boolean
  state: SatelliteState
  entity?: Cesium.Entity
  trailEntity?: Cesium.Entity
}

type HistoryRow = {
  key: string
  satellite: string
  time: string
  paramCount: number
}

const API_BASE = ''
const WS_URL = telemetrySocketUrl()
const REALTIME_BUCKETS_ENDPOINT = `${API_BASE}/api/telemetry/realtime/buckets`
const HISTORY_QUERY_ENDPOINT = `${API_BASE}/api/telemetry/query`
const MODEL_URI = '/models/satellite.glb'

const defaultState = (lon: number, lat: number, height = 1_000_000): SatelliteState => ({
  lon,
  lat,
  height,
  yaw: 0,
  pitch: 0,
  roll: 0
})

const satellites = reactive<SatelliteItem[]>([
  { id: 'ST-001', name: 'xw_test', bucket: 'xw_test', launchTime: '2023-06-15', orbitType: 'LEO', inclination: 48, period: '96 min', active: false, hasLiveData: false, state: defaultState(116, 39, 1_000_000) },
  { id: 'DN-002', name: 'xw01', bucket: 'xw01', launchTime: '2023-08-22', orbitType: 'MEO', inclination: 55, period: '118 min', active: false, hasLiveData: false, state: defaultState(132, 18, 1_250_000) },
  { id: 'SAT-003', name: 'xw02', bucket: 'xw02', launchTime: '2024-01-08', orbitType: 'LEO', inclination: 42, period: '92 min', active: false, hasLiveData: false, state: defaultState(90, -12, 900_000) },
  { id: 'SAT-004', name: 'xw03', bucket: 'xw03', launchTime: '2024-03-19', orbitType: 'SSO', inclination: 60, period: '101 min', active: false, hasLiveData: false, state: defaultState(-40, 25, 1_100_000) }
])

const fieldAliases = {
  lon: ['lon', 'lng', 'longitude', '经度', '地理经度', '卫星经度', 'sat_lon', 'satellite_lon'],
  lat: ['lat', 'latitude', '纬度', '地理纬度', '卫星纬度', 'sat_lat', 'satellite_lat'],
  height: ['height', 'alt', 'altitude', '高程', '高度', '轨道高度', '卫星高度', 'sat_height', 'sat_alt'],
  yaw: ['yaw', 'heading', '偏航', '偏航角'],
  pitch: ['pitch', '俯仰', '俯仰角'],
  roll: ['roll', '滚转', '滚转角'],
  x: ['x', 'pos_x', 'position_x', 'j2000_x', 'ecef_x'],
  y: ['y', 'pos_y', 'position_y', 'j2000_y', 'ecef_y'],
  z: ['z', 'pos_z', 'position_z', 'j2000_z', 'ecef_z']
}

const containerRef = ref<HTMLDivElement | null>(null)
const selectedSatelliteId = ref('')
const ui1Visible = ref(true)
const ui2Visible = ref(false)
const isTracking = ref(true)
const latestPacket = ref<TelemetryPacket | null>(null)
const latestPacketsByBucket = reactive<Record<string, TelemetryPacket>>({})
const throughputBars = ref<number[]>(Array.from({ length: 34 }, () => 12))
const historyRows = ref<HistoryRow[]>([])
const historyLoading = ref(false)
const historyForm = reactive({
  startTime: '',
  endTime: ''
})

let earth: EarthManager | null = null
let viewer: Cesium.Viewer | null = null
let resizeTimer: number | undefined
let realtimeBucketAbort: AbortController | null = null
let historyAbort: AbortController | null = null

const {
  isConnected,
  totalPackets,
  lastPacketTime,
  connect,
  close
} = useTelemetryWs({
  wsUrl: WS_URL,
  autoReconnect: true,
  reconnectInterval: 3000,
  onPacket: handlePacket
})

const activeSatellites = computed(() => satellites.filter((item) => item.active))
const focusedSatellite = computed(() => {
  return activeSatellites.value.find((item) => item.id === selectedSatelliteId.value) || activeSatellites.value[0] || null
})
const currentState = computed(() => focusedSatellite.value?.state || defaultState(0, 0, 0))

const recentParams = computed(() => {
  if (!focusedSatellite.value) return []
  const params = latestPacketsByBucket[focusedSatellite.value.bucket]?._PARAMS
  if (!params) return []

  return Object.entries(params).slice(0, 8).map(([code, item]) => ({
    code,
    name: item.paramName || item.paramCode || code,
    value: formatParamValue(item)
  }))
})

const detailRows = computed(() => {
  const sat = focusedSatellite.value
  if (!sat) return []
  return [
    { label: '卫星名称', value: sat.name },
    { label: 'Bucket', value: sat.bucket },
    { label: '数据状态', value: sat.hasLiveData ? '已接收' : '等待数据' },
    { label: '参数数量', value: String(recentParams.value.length) },
    { label: 'Yaw', value: `${formatNumber(sat.state.yaw, 2)} deg` },
    { label: 'Pitch', value: `${formatNumber(sat.state.pitch, 2)} deg` },
    { label: 'Roll', value: `${formatNumber(sat.state.roll, 2)} deg` }
  ]
})

const chartLinePoints = computed(() => buildLinePoints(throughputBars.value, 440, 220))
const chartLinePointsAlt = computed(() => buildLinePoints(throughputBars.value.map((value) => 100 - value * 0.65), 440, 220))
const propellantPercent = computed(() => clamp(74 + currentState.value.roll * 0.2, 0, 100))
const pressureA = computed(() => 2.4 + Math.abs(currentState.value.pitch) * 0.03)
const pressureB = computed(() => 2.1 + Math.abs(currentState.value.yaw) * 0.01)
const gauges = computed(() => [
  { label: '结构', value: `${formatNumber(22 + currentState.value.pitch * 0.08, 1)} degC`, percent: `${clamp(45 + currentState.value.pitch, 0, 100)}%` },
  { label: '设备', value: `${formatNumber(36 + currentState.value.roll * 0.06, 1)} degC`, percent: `${clamp(62 + currentState.value.roll, 0, 100)}%` },
  { label: '流体', value: `${formatNumber(18 + currentState.value.yaw * 0.02, 1)} degC`, percent: `${clamp(38 + currentState.value.yaw * 0.2, 0, 100)}%` }
])

onMounted(async () => {
  await nextTick()
  initHistoryDefaults()
  initCesium()
  window.addEventListener('resize', handleResize)
})

onUnmounted(() => {
  close()
  realtimeBucketAbort?.abort()
  historyAbort?.abort()
  window.removeEventListener('resize', handleResize)
  if (earth) earth.destroy()
  earth = null
  viewer = null
})

watch(
  () => activeSatellites.value.map((item) => item.bucket).join(','),
  () => syncSelectedBucketsToBackend()
)

watch(
  () => satellites.map((item) => ({ id: item.id, active: item.active, ...item.state })),
  () => updateAllCesiumSatellites(),
  { deep: true }
)

function initCesium() {
  if (!containerRef.value) return

  earth = new EarthManager(containerRef.value as unknown as string)
  viewer = earth.getViewer()
  viewer.scene.backgroundColor = Cesium.Color.fromCssColorString('#020617')

  satellites.forEach((satellite, index) => createSatelliteEntity(satellite, index))
  updateAllCesiumSatellites()
}

function createSatelliteEntity(satellite: SatelliteItem, index: number) {
  if (!viewer) return

  const color = getSatColor(index)
  const position = toCartesian(satellite.state)

  satellite.trailEntity = viewer.entities.add({
    id: `${satellite.id}-TRAIL`,
    show: false,
    polyline: {
      positions: [position],
      width: 2.8,
      material: new Cesium.PolylineGlowMaterialProperty({
        glowPower: 0.22,
        color: color.withAlpha(0.72)
      })
    }
  })

  satellite.entity = viewer.entities.add({
    id: satellite.id,
    name: satellite.name,
    show: false,
    position,
    orientation: createOrientation(position, satellite.state),
    model: {
      uri: MODEL_URI,
      minimumPixelSize: 68,
      maximumScale: 12000,
      runAnimations: true,
      silhouetteColor: color.withAlpha(0.9),
      silhouetteSize: 1.1
    },
    point: {
      pixelSize: 9,
      color,
      outlineColor: Cesium.Color.WHITE,
      outlineWidth: 1.5,
      disableDepthTestDistance: Number.POSITIVE_INFINITY
    },
    label: {
      text: satellite.name,
      font: '14px Microsoft YaHei, sans-serif',
      fillColor: Cesium.Color.WHITE,
      outlineColor: Cesium.Color.BLACK,
      outlineWidth: 3,
      style: Cesium.LabelStyle.FILL_AND_OUTLINE,
      pixelOffset: new Cesium.Cartesian2(0, -34),
      disableDepthTestDistance: Number.POSITIVE_INFINITY
    }
  })
}

function toggleSatelliteActive(id: string) {
  const satellite = satellites.find((item) => item.id === id)
  if (!satellite) return

  if (satellite.active) {
    selectedSatelliteId.value = satellite.id
    isTracking.value = true
  } else if (selectedSatelliteId.value === satellite.id) {
    selectedSatelliteId.value = activeSatellites.value[0]?.id || ''
  }

  updateAllCesiumSatellites()
}

function focusSatellite(id: string) {
  const satellite = satellites.find((item) => item.id === id)
  if (!satellite) return

  if (!satellite.active) {
    satellite.active = true
  }

  selectedSatelliteId.value = satellite.id
  isTracking.value = true
  updateAllCesiumSatellites()
}

function selectAllSatellites() {
  satellites.forEach((satellite) => {
    satellite.active = true
  })
  selectedSatelliteId.value = satellites[0]?.id || ''
  updateAllCesiumSatellites()
}

function clearAllSatellites() {
  satellites.forEach((satellite) => {
    satellite.active = false
  })
  selectedSatelliteId.value = ''
  historyRows.value = []
  close()
  updateAllCesiumSatellites()
}

async function syncSelectedBucketsToBackend() {
  const buckets = activeSatellites.value.map((item) => item.bucket)

  if (buckets.length === 0) {
    close()
    updateAllCesiumSatellites()
    return
  }

  realtimeBucketAbort?.abort()
  realtimeBucketAbort = new AbortController()

  try {
    await fetch(REALTIME_BUCKETS_ENDPOINT, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(buckets),
      signal: realtimeBucketAbort.signal
    })
    connect()
  } catch (error) {
    if (!(error instanceof DOMException && error.name === 'AbortError')) {
      console.error('[MissionPage] realtime buckets update failed:', error)
    }
  }
}

async function querySelectedHistory() {
  if (activeSatellites.value.length === 0) return

  if (!historyForm.startTime || !historyForm.endTime) {
    alert('请选择开始时间和结束时间')
    return
  }

  if (new Date(historyForm.startTime) >= new Date(historyForm.endTime)) {
    alert('开始时间必须早于结束时间')
    return
  }

  historyAbort?.abort()
  historyAbort = new AbortController()
  historyLoading.value = true

  try {
    const results = await Promise.all(
      activeSatellites.value.map(async (satellite) => {
        const params = new URLSearchParams({
          startTime: historyForm.startTime,
          endTime: historyForm.endTime,
          buckets: satellite.bucket
        })

        const response = await fetch(`${HISTORY_QUERY_ENDPOINT}?${params.toString()}`, {
          signal: historyAbort?.signal
        })

        if (!response.ok) {
          throw new Error(`${satellite.bucket} history query failed: HTTP ${response.status}`)
        }

        const packets = await response.json()
        const list = Array.isArray(packets) ? packets : []

        list.forEach((packet) => applyPacketToSatellite(packet as TelemetryPacket, satellite, true))

        return list.map((packet, index) => ({
          key: `${satellite.bucket}-${packet._TIME || index}`,
          satellite: satellite.bucket,
          time: String(packet._TIME || '--'),
          paramCount: packet._PARAMS ? Object.keys(packet._PARAMS).length : 0
        }))
      })
    )

    historyRows.value = results.flat().sort((a, b) => a.time.localeCompare(b.time))
  } catch (error) {
    if (!(error instanceof DOMException && error.name === 'AbortError')) {
      console.error('[MissionPage] history query failed:', error)
      alert('历史查询失败，请检查后端 /api/telemetry/query')
    }
  } finally {
    historyLoading.value = false
  }
}

function handlePacket(packet: TelemetryPacket) {
  if (!packet || packet.type === 'CMD') return

  latestPacket.value = packet
  bumpThroughput()

  const satellite = resolvePacketSatellite(packet)
  if (!satellite || !satellite.active) return

  applyPacketToSatellite(packet, satellite, false)
}

function applyPacketToSatellite(packet: TelemetryPacket, satellite: SatelliteItem, fromHistory: boolean) {
  latestPacketsByBucket[satellite.bucket] = packet

  const extracted = extractSatelliteState(packet, satellite.state)
  if (!extracted) return

  Object.assign(satellite.state, extracted)
  satellite.hasLiveData = true

  if (!fromHistory) {
    updateAllCesiumSatellites()
  }
}

function resolvePacketSatellite(packet: TelemetryPacket) {
  const bucket = String(packet.Satellite || packet.bucket || packet.satellite || '').trim()
  if (bucket) {
    return satellites.find((item) => item.bucket === bucket || item.name === bucket || item.id === bucket) || null
  }

  const incomingId = String(packet.satelliteId || packet.satId || packet.id || '').trim()
  if (incomingId) {
    return satellites.find((item) => item.id === incomingId || item.name === incomingId || item.bucket === incomingId) || null
  }

  return null
}

function extractSatelliteState(packet: TelemetryPacket, fallback: SatelliteState): Partial<SatelliteState> | null {
  const params = packet._PARAMS || {}
  const direct = packet as Record<string, unknown>

  const x = readNumber(params, direct, fieldAliases.x)
  const y = readNumber(params, direct, fieldAliases.y)
  const z = readNumber(params, direct, fieldAliases.z)

  let position: Partial<SatelliteState> = {}
  if (isFiniteNumber(x) && isFiniteNumber(y) && isFiniteNumber(z)) {
    const cartesian = new Cesium.Cartesian3(normalizeAxis(x), normalizeAxis(y), normalizeAxis(z))
    const cartographic = Cesium.Cartographic.fromCartesian(cartesian)
    position = {
      lon: Cesium.Math.toDegrees(cartographic.longitude),
      lat: Cesium.Math.toDegrees(cartographic.latitude),
      height: cartographic.height
    }
  } else {
    const lon = readNumber(params, direct, fieldAliases.lon)
    const lat = readNumber(params, direct, fieldAliases.lat)
    const height = readNumber(params, direct, fieldAliases.height)

    if (isFiniteNumber(lon) && isFiniteNumber(lat)) {
      position = {
        lon: normalizeLon(lon),
        lat: clamp(lat, -90, 90),
        height: normalizeHeight(height ?? fallback.height)
      }
    }
  }

  const attitude = {
    yaw: readNumber(params, direct, fieldAliases.yaw) ?? fallback.yaw,
    pitch: readNumber(params, direct, fieldAliases.pitch) ?? fallback.pitch,
    roll: readNumber(params, direct, fieldAliases.roll) ?? fallback.roll
  }

  if (position.lon === undefined || position.lat === undefined) {
    return Object.keys(attitude).length > 0 ? attitude : null
  }

  return { ...position, ...attitude }
}

function readNumber(
  params: Record<string, ParamItem>,
  direct: Record<string, unknown>,
  aliases: string[]
) {
  const wanted = aliases.map(normalizeKey)

  for (const [key, value] of Object.entries(direct)) {
    if (key === '_PARAMS') continue
    if (matchesAlias(normalizeKey(key), wanted)) {
      const num = toNumber(value)
      if (isFiniteNumber(num)) return num
    }
  }

  for (const [code, item] of Object.entries(params)) {
    const keys = [code, item.paramCode, item.paramName].filter(Boolean).map((value) => normalizeKey(String(value)))
    if (keys.some((key) => matchesAlias(key, wanted))) {
      const num = toNumber(item.value ?? item.engineeringValue ?? item.rawValue)
      if (isFiniteNumber(num)) return num
    }
  }

  return null
}

function updateAllCesiumSatellites() {
  if (!viewer) return

  satellites.forEach((satellite) => {
    const show = satellite.active
    if (!satellite.entity) return

    const position = toCartesian(satellite.state)
    satellite.entity.show = show
    satellite.entity.position = new Cesium.ConstantPositionProperty(position)
    satellite.entity.orientation = new Cesium.ConstantProperty(createOrientation(position, satellite.state))

    if (satellite.trailEntity?.polyline) {
      satellite.trailEntity.show = show
      const oldPositions = satellite.trailEntity.polyline.positions?.getValue(Cesium.JulianDate.now()) || []
      satellite.trailEntity.polyline.positions = new Cesium.ConstantProperty([...oldPositions, position].slice(-120))
    }
  })

  const focused = focusedSatellite.value
  if (!focused) {
    viewer.trackedEntity = undefined
    viewer.selectedEntity = undefined
  } else if (isTracking.value && focused.entity) {
    viewer.trackedEntity = focused.entity
    viewer.selectedEntity = focused.entity
  }

  viewer.scene.requestRender()
}

function toggleUIAndView() {
  ui1Visible.value = !ui1Visible.value
  ui2Visible.value = !ui2Visible.value
  window.setTimeout(() => earth?.viewer?.resize(), 120)
}

function resetView() {
  const focused = focusedSatellite.value
  if (!viewer || !focused) return

  isTracking.value = false
  viewer.trackedEntity = undefined
  viewer.camera.flyTo({
    destination: Cesium.Cartesian3.fromDegrees(focused.state.lon, focused.state.lat, 8_000_000),
    orientation: {
      heading: 0,
      pitch: Cesium.Math.toRadians(-72),
      roll: 0
    },
    duration: 0.8
  })
}

function toggleTrack() {
  const focused = focusedSatellite.value
  if (!viewer || !focused?.entity) return

  isTracking.value = !isTracking.value
  viewer.trackedEntity = isTracking.value ? focused.entity : undefined
  viewer.scene.requestRender()
}

function initHistoryDefaults() {
  const end = new Date()
  const start = new Date(end.getTime() - 60 * 60 * 1000)
  historyForm.startTime = toDatetimeLocal(start)
  historyForm.endTime = toDatetimeLocal(end)
}

function toDatetimeLocal(date: Date) {
  const pad = (n: number) => String(n).padStart(2, '0')
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}T${pad(date.getHours())}:${pad(date.getMinutes())}`
}

function toCartesian(state: SatelliteState) {
  return Cesium.Cartesian3.fromDegrees(state.lon, state.lat, state.height)
}

function createOrientation(position: Cesium.Cartesian3, state: SatelliteState) {
  const hpr = new Cesium.HeadingPitchRoll(
    Cesium.Math.toRadians(state.yaw),
    Cesium.Math.toRadians(state.pitch),
    Cesium.Math.toRadians(state.roll)
  )
  return Cesium.Transforms.headingPitchRollQuaternion(position, hpr)
}

function bumpThroughput() {
  const next = Math.min(100, 18 + Math.log(totalPackets.value + 2) * 16)
  throughputBars.value = [...throughputBars.value.slice(1), next]
}

function buildLinePoints(values: number[], width: number, height: number) {
  if (values.length === 0) return ''
  const step = width / Math.max(values.length - 1, 1)
  return values.map((value, index) => `${index * step},${height - (clamp(value, 0, 100) / 100) * height}`).join(' ')
}

function handleResize() {
  if (resizeTimer !== undefined) window.clearTimeout(resizeTimer)
  resizeTimer = window.setTimeout(() => earth?.viewer?.resize(), 120)
}

function formatParamValue(item: ParamItem) {
  const value = item.value ?? item.engineeringValue ?? item.rawValue ?? '--'
  return `${value}${item.unit ? ` ${item.unit}` : ''}`
}

function formatNumber(value: number, digits: number) {
  return Number.isFinite(value) ? value.toFixed(digits) : '--'
}

function normalizeKey(value: string) {
  return value.trim().toLowerCase().replace(/[\s_()（）:：-]/g, '')
}

function matchesAlias(key: string, aliases: string[]) {
  return aliases.some((alias) => key === alias || key.includes(alias) || alias.includes(key))
}

function toNumber(value: unknown) {
  if (typeof value === 'number') return value
  if (typeof value === 'string') {
    const matched = value.match(/-?\d+(\.\d+)?/)
    return matched ? Number(matched[0]) : Number.NaN
  }
  return Number.NaN
}

function isFiniteNumber(value: unknown): value is number {
  return typeof value === 'number' && Number.isFinite(value)
}

function normalizeHeight(value: number) {
  if (!Number.isFinite(value)) return 1_000_000
  return Math.abs(value) < 10000 ? value * 1000 : value
}

function normalizeAxis(value: number) {
  return Math.abs(value) < 100000 ? value * 1000 : value
}

function normalizeLon(value: number) {
  const normalized = ((value + 180) % 360 + 360) % 360 - 180
  return normalized === -180 ? 180 : normalized
}

function clamp(value: number, min: number, max: number) {
  return Math.min(max, Math.max(min, value))
}

function getSatColor(index: number) {
  const colors = [
    Cesium.Color.fromCssColorString('#22d3ee'),
    Cesium.Color.fromCssColorString('#a3e635'),
    Cesium.Color.fromCssColorString('#60a5fa'),
    Cesium.Color.fromCssColorString('#facc15')
  ]
  return colors[index % colors.length]
}
</script>

<style scoped>
.mission-page {
  position: relative;
  width: 100vw;
  height: 100vh;
  overflow: hidden;
  background: #020617;
  color: #f8fafc;
  font-family: "Microsoft YaHei", Arial, sans-serif;
}

.cesium-stage {
  position: absolute;
  inset: 0;
}

.empty-state {
  position: absolute;
  left: 50%;
  top: 50%;
  z-index: 8;
  width: 360px;
  padding: 24px;
  transform: translate(-50%, -50%);
  border: 1px solid rgba(56, 189, 248, 0.28);
  border-radius: 12px;
  background: rgba(2, 6, 23, 0.76);
  text-align: center;
  backdrop-filter: blur(14px);
}

.empty-state h2 {
  margin: 0 0 10px;
  color: #67e8f9;
}

.empty-state p {
  margin: 0;
  color: #94a3b8;
  line-height: 1.6;
}

.hidden-ui {
  opacity: 0;
  pointer-events: none;
  transform: translateY(10px);
}

.info-panel,
.ui1-chart-panel,
.top-right-panel,
.detail-panel,
.position-panel,
.chart-panel,
.history-panel,
.temperature-gauges,
.satellite-view-panel,
.propulsion-panel,
.attitude-panel,
.orbit-params-panel,
.control-panel {
  position: absolute;
  z-index: 10;
  border: 1px solid rgba(56, 189, 248, 0.28);
  border-radius: 12px;
  background: rgba(2, 6, 23, 0.76);
  box-shadow: 0 16px 48px rgba(0, 0, 0, 0.35);
  backdrop-filter: blur(14px);
  transition: all 0.25s ease;
}

.panel-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding-bottom: 10px;
  margin-bottom: 10px;
  border-bottom: 1px solid rgba(148, 163, 184, 0.16);
}

.panel-header h3 {
  margin: 0;
  color: #67e8f9;
  font-size: 16px;
}

.panel-header.compact h3 {
  font-size: 14px;
}

.online { color: #22c55e; }
.offline { color: #ef4444; }

.info-panel {
  top: 18px;
  left: 18px;
  width: 340px;
  max-height: 540px;
  padding: 16px;
}

.satellite-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.satellite-row {
  display: grid;
  grid-template-columns: 22px 1fr auto;
  align-items: center;
  gap: 10px;
  padding: 10px;
  border: 1px solid rgba(148, 163, 184, 0.14);
  border-radius: 8px;
  background: rgba(15, 23, 42, 0.72);
  cursor: pointer;
}

.satellite-row:hover,
.satellite-row.selected {
  border-color: rgba(103, 232, 249, 0.72);
  background: rgba(8, 47, 73, 0.78);
}

.satellite-row.active .satellite-id {
  color: #86efac;
}

.satellite-toggle {
  width: 16px;
  height: 16px;
  accent-color: #22d3ee;
}

.satellite-meta {
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.satellite-id {
  color: #e0f2fe;
  font-weight: 700;
}

.satellite-meta small,
.satellite-time {
  color: #94a3b8;
  font-size: 12px;
}

.ui1-chart-panel {
  left: 18px;
  bottom: 18px;
  width: 360px;
  padding: 16px;
}

.throughput-chart {
  height: 150px;
  display: flex;
  align-items: end;
  gap: 5px;
  padding: 12px;
  border-radius: 8px;
  background: rgba(15, 23, 42, 0.72);
}

.throughput-bar {
  flex: 1;
  min-height: 8px;
  border-radius: 3px 3px 0 0;
  background: linear-gradient(180deg, #22d3ee, #0284c7);
}

.unit-badge,
.view-badge {
  color: #93c5fd;
  font-size: 12px;
}

.chart-footer,
.detail-row,
.param-card,
.meter-row,
.mini-grid div,
.history-row {
  display: flex;
  justify-content: space-between;
  gap: 12px;
  padding: 8px 0;
  border-bottom: 1px solid rgba(148, 163, 184, 0.14);
  color: #94a3b8;
  font-size: 13px;
}

.chart-footer b,
.detail-row b,
.param-card b,
.meter-row b,
.mini-grid b,
.history-row b {
  color: #e0f2fe;
  font-family: Consolas, monospace;
}

.history-row em {
  color: #86efac;
  font-style: normal;
}

.top-right-panel {
  top: 18px;
  right: 18px;
  width: 240px;
  padding: 14px;
}

.satellite-badge {
  display: grid;
  grid-template-columns: 58px 1fr;
  gap: 6px 12px;
  align-items: center;
}

.satellite-avatar {
  grid-row: span 2;
  width: 58px;
  height: 58px;
  display: grid;
  place-items: center;
  border-radius: 50%;
  color: #020617;
  background: linear-gradient(135deg, #67e8f9, #a3e635);
  font-weight: 900;
}

.satellite-badge strong {
  color: #f8fafc;
}

.satellite-badge span {
  color: #94a3b8;
  font-size: 12px;
}

.detail-panel {
  top: 118px;
  right: 18px;
  width: 330px;
  padding: 16px;
}

.position-panel {
  right: 18px;
  bottom: 18px;
  width: 330px;
  padding: 16px;
}

.ui2-container {
  position: absolute;
  inset: 0;
  z-index: 9;
  pointer-events: none;
  padding: 18px;
  display: flex;
  justify-content: space-between;
  transition: all 0.25s ease;
}

.left-container,
.right-container {
  display: flex;
  flex-direction: column;
  gap: 14px;
  pointer-events: auto;
}

.chart-panel {
  position: static;
  width: 460px;
  height: 310px;
  padding: 14px;
}

.history-panel,
.temperature-gauges {
  position: static;
  width: 460px;
  padding: 14px;
}

.line-chart {
  height: 180px;
  border-radius: 8px;
  background: rgba(15, 23, 42, 0.72);
  overflow: hidden;
}

.line-chart svg {
  width: 100%;
  height: 100%;
}

.chart-stats,
.gauge-grid,
.mini-grid {
  display: grid;
  grid-template-columns: repeat(2, 1fr);
  gap: 10px;
  margin-top: 10px;
}

.chart-stats div,
.gauge-item {
  padding: 10px;
  border-radius: 8px;
  background: rgba(15, 23, 42, 0.72);
}

.chart-stats span,
.gauge-item span,
.mini-grid span {
  display: block;
  color: #94a3b8;
  font-size: 12px;
}

.chart-stats b,
.gauge-value {
  color: #e0f2fe;
  font-family: Consolas, monospace;
}

.history-controls {
  display: grid;
  grid-template-columns: 1fr 1fr auto;
  gap: 8px;
}

input,
select {
  width: 100%;
  height: 36px;
  border: 1px solid rgba(56, 189, 248, 0.35);
  border-radius: 8px;
  background: #0f172a;
  color: #e0f2fe;
  outline: none;
}

input {
  padding: 0 8px;
}

.history-table {
  margin-top: 10px;
  max-height: 160px;
  overflow: auto;
}

.gauge-grid {
  grid-template-columns: repeat(3, 1fr);
}

.gauge-circle {
  width: 72px;
  height: 72px;
  margin: 10px auto 0;
  display: grid;
  place-items: center;
  border-radius: 50%;
  background:
    radial-gradient(circle at center, #020617 57%, transparent 58%),
    conic-gradient(#22d3ee var(--percent), rgba(148, 163, 184, 0.2) 0);
}

.right-container {
  width: 340px;
  margin-top: 62px;
}

.satellite-view-panel,
.propulsion-panel,
.attitude-panel,
.orbit-params-panel {
  position: static;
  padding: 14px;
}

.params-info {
  margin-top: 10px;
}

.empty-small {
  color: #94a3b8;
  font-size: 13px;
  padding: 8px 0;
}

.meter {
  height: 8px;
  overflow: hidden;
  border-radius: 99px;
  background: rgba(148, 163, 184, 0.16);
}

.meter i {
  display: block;
  height: 100%;
  border-radius: inherit;
  background: linear-gradient(90deg, #22c55e, #a3e635);
}

.ok {
  color: #86efac !important;
}

.control-panel {
  left: 50%;
  top: 18px;
  display: flex;
  gap: 8px;
  padding: 10px;
  transform: translateX(-50%);
}

button {
  border: 1px solid rgba(56, 189, 248, 0.36);
  border-radius: 8px;
  padding: 8px 12px;
  color: #e0f2fe;
  background: rgba(14, 165, 233, 0.18);
  cursor: pointer;
  white-space: nowrap;
}

button:hover:not(:disabled) {
  background: rgba(14, 165, 233, 0.3);
}

button:disabled {
  opacity: 0.45;
  cursor: not-allowed;
}

.integrated-btn {
  border-color: rgba(251, 191, 36, 0.55);
  background: rgba(245, 158, 11, 0.22);
}

.danger {
  border-color: rgba(248, 113, 113, 0.45);
  background: rgba(220, 38, 38, 0.24);
}

@media (max-width: 1100px) {
  .detail-panel,
  .position-panel,
  .top-right-panel {
    display: none;
  }

  .control-panel {
    max-width: calc(100vw - 24px);
    flex-wrap: wrap;
    justify-content: center;
  }
}
</style>
