<template>
  <div class="cesium-map-root">
    <div ref="containerRef" class="cesium-container"></div>

    <div class="map-top-panel">
      <div class="status-line">
        <span class="pulse"></span>
        <span>CESIUM 三维态势运行中</span>
      </div>
      <div class="time-text">{{ timeText }}</div>
      <button class="tool-btn" @click="resetView">🌍 全局视角</button>
    </div>

    <div class="sat-list-panel">
      <div class="panel-title">在轨目标</div>
      <button
        v-for="sat in satStates"
        :key="sat.id"
        class="sat-row"
        :class="{ active: selectedSatId === sat.id }"
        @click="selectSatellite(sat.id, true)"
      >
        <span>{{ sat.id }}</span>
        <em>{{ sat.system }}</em>
      </button>
    </div>

    <div v-if="selectedSat" class="telemetry-panel">
      <div class="panel-head">
        <strong>{{ selectedSat.id }}</strong>
        <button @click="clearSelection">×</button>
      </div>
      <div class="kv"><span>系统</span><b>{{ selectedSat.system }}</b></div>
      <div class="kv"><span>经度</span><b>{{ selectedSat.lon.toFixed(2) }}°</b></div>
      <div class="kv"><span>纬度</span><b>{{ selectedSat.lat.toFixed(2) }}°</b></div>
      <div class="kv"><span>高度</span><b>{{ (selectedSat.alt / 1000).toFixed(0) }} km</b></div>
      <div class="kv"><span>模型</span><b class="ok">GLB</b></div>
      <div class="kv"><span>链路</span><b class="ok">LOCKED</b></div>
      <button class="follow-btn" @click="toggleTrack">
        {{ isTracking ? '解除跟踪' : '跟踪卫星' }}
      </button>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from 'vue'
import * as Cesium from 'cesium'
import { EarthManager } from '../core/EarthManager'

type SatState = {
  id: string
  system: string
  lon: number
  lat: number
  alt: number
  speed: number
  phase: number
  inclination: number
  entity?: Cesium.Entity
  glowEntity?: Cesium.Entity
  orbitEntity?: Cesium.Entity
}

const MODEL_URI = '/models/satellite.glb'

const containerRef = ref<HTMLDivElement | null>(null)
const timeText = ref('--:--:--')
const selectedSatId = ref<string | null>(null)
const isTracking = ref(false)

let earth: EarthManager | null = null
let viewer: Cesium.Viewer | null = null
let clickHandler: Cesium.ScreenSpaceEventHandler | null = null
let timer: number | undefined
let resizeTimer: number | undefined

const satStates = ref<SatState[]>([
  { id: 'BEIDOU-01', system: 'BDS', lon: 90, lat: 20, alt: 1200000, speed: 0.85, phase: 0, inclination: 48 },
  { id: 'BEIDOU-02', system: 'BDS', lon: 140, lat: -12, alt: 1250000, speed: 0.75, phase: 72, inclination: 55 },
  { id: 'GPS-05', system: 'GPS', lon: -30, lat: 30, alt: 1800000, speed: 0.62, phase: 146, inclination: 42 },
  { id: 'GLONASS-03', system: 'GLONASS', lon: -120, lat: -20, alt: 1600000, speed: 0.68, phase: 218, inclination: 60 },
  { id: 'STARLINK-22', system: 'LEO', lon: 20, lat: 5, alt: 600000, speed: 1.2, phase: 292, inclination: 52 }
])

const selectedSat = computed(() => satStates.value.find((item) => item.id === selectedSatId.value) || null)

onMounted(() => {
  if (!containerRef.value) return

  earth = new EarthManager(containerRef.value)
  viewer = earth.getViewer()

  initScene(viewer)
  createSatellites(viewer)
  initClick(viewer)
  resetView()
  startSimulation()

  window.addEventListener('resize', handleResize)
})

onUnmounted(() => {
  stopSimulation()

  if (clickHandler && !clickHandler.isDestroyed()) {
    clickHandler.destroy()
  }
  clickHandler = null

  if (earth) {
    earth.destroy()
  }
  earth = null
  viewer = null

  window.removeEventListener('resize', handleResize)
})

function initScene(v: Cesium.Viewer) {
  const scene = v.scene
  scene.backgroundColor = Cesium.Color.fromCssColorString('#020617')
  scene.globe.show = true
  scene.globe.baseColor = Cesium.Color.fromCssColorString('#07111f')
  scene.globe.showGroundAtmosphere = true
  scene.globe.depthTestAgainstTerrain = false

  scene.screenSpaceCameraController.minimumZoomDistance = 600000
  scene.screenSpaceCameraController.maximumZoomDistance = 70000000

  // 提升鼠标拾取体验，同时避免深度导致模型被误遮挡。
  scene.pickTranslucentDepth = true
}

function createSatellites(v: Cesium.Viewer) {
  satStates.value.forEach((sat, index) => {
    const mainColor = getSatColor(index)
    const position = toCartesian(sat)
    const orientation = createOrientation(position, sat.phase)

    sat.orbitEntity = v.entities.add({
      id: `${sat.id}-ORBIT`,
      name: `${sat.id} Orbit`,
      polyline: {
        positions: createOrbitPositions(sat),
        width: selectedSatId.value === sat.id ? 4 : 2.4,
        material: new Cesium.PolylineGlowMaterialProperty({
          glowPower: 0.22,
          taperPower: 0.65,
          color: mainColor.withAlpha(0.72)
        })
      }
    })

    sat.glowEntity = v.entities.add({
      id: `${sat.id}-HALO`,
      position,
      point: {
        pixelSize: 24,
        color: mainColor.withAlpha(0.22),
        outlineColor: mainColor.withAlpha(0.55),
        outlineWidth: 2,
        disableDepthTestDistance: Number.POSITIVE_INFINITY,
        scaleByDistance: new Cesium.NearFarScalar(1200000, 1.35, 30000000, 0.28)
      }
    })

    sat.entity = v.entities.add({
      id: sat.id,
      name: sat.id,
      position,
      orientation,
      model: {
        uri: MODEL_URI,
        minimumPixelSize: 42,
        maximumScale: 4200,
        scale: 1.0,
        color: Cesium.Color.WHITE.withAlpha(0.98),
        colorBlendMode: Cesium.ColorBlendMode.HIGHLIGHT,
        colorBlendAmount: 0.12,
        silhouetteColor: mainColor.withAlpha(0.9),
        silhouetteSize: 1.2
      },
      point: {
        pixelSize: 8,
        color: mainColor,
        outlineColor: Cesium.Color.WHITE,
        outlineWidth: 1.5,
        disableDepthTestDistance: Number.POSITIVE_INFINITY,
        scaleByDistance: new Cesium.NearFarScalar(1200000, 1, 30000000, 0.25)
      },
      label: {
        text: sat.id,
        font: '14px Microsoft YaHei, sans-serif',
        fillColor: Cesium.Color.WHITE,
        outlineColor: Cesium.Color.BLACK,
        outlineWidth: 3,
        style: Cesium.LabelStyle.FILL_AND_OUTLINE,
        pixelOffset: new Cesium.Cartesian2(0, -32),
        disableDepthTestDistance: Number.POSITIVE_INFINITY,
        scaleByDistance: new Cesium.NearFarScalar(1500000, 1, 32000000, 0.35)
      }
    })
  })
}

function createOrbitPositions(sat: SatState) {
  const list: Cesium.Cartesian3[] = []
  for (let i = 0; i <= 360; i += 3) {
    const lon = normalizeLon(i + sat.phase)
    const lat = Math.sin(Cesium.Math.toRadians(i + sat.phase)) * sat.inclination
    list.push(Cesium.Cartesian3.fromDegrees(lon, lat, sat.alt))
  }
  return list
}

function startSimulation() {
  stopSimulation()

  timer = window.setInterval(() => {
    const now = new Date()
    timeText.value = now.toLocaleTimeString()

    satStates.value.forEach((sat) => {
      sat.phase = normalizeAngle(sat.phase + sat.speed * 2.2)
      sat.lon = normalizeLon(sat.phase)
      sat.lat = Math.sin(Cesium.Math.toRadians(sat.phase)) * sat.inclination

      const position = toCartesian(sat)
      const orientation = createOrientation(position, sat.phase)

      if (sat.entity) {
        sat.entity.position = new Cesium.ConstantPositionProperty(position)
        sat.entity.orientation = new Cesium.ConstantProperty(orientation)
      }

      if (sat.glowEntity) {
        sat.glowEntity.position = new Cesium.ConstantPositionProperty(position)
      }
    })

    if (viewer && selectedSat.value?.entity && isTracking.value) {
      viewer.trackedEntity = selectedSat.value.entity
    }

    viewer?.scene.requestRender()
  }, 350)
}

function stopSimulation() {
  if (timer !== undefined) {
    window.clearInterval(timer)
    timer = undefined
  }
}

function initClick(v: Cesium.Viewer) {
  clickHandler = new Cesium.ScreenSpaceEventHandler(v.scene.canvas)
  clickHandler.setInputAction((movement: Cesium.ScreenSpaceEventHandler.PositionedEvent) => {
    const picked = v.scene.pick(movement.position)
    if (Cesium.defined(picked) && picked.id?.id) {
      const id = String(picked.id.id).replace('-HALO', '')
      const sat = satStates.value.find((item) => item.id === id)
      if (sat) {
        selectSatellite(id, false)
        return
      }
    }
    clearSelection()
  }, Cesium.ScreenSpaceEventType.LEFT_CLICK)
}

function selectSatellite(id: string, fly = false) {
  selectedSatId.value = id
  isTracking.value = false
  if (viewer) viewer.trackedEntity = undefined
  refreshOrbitStyle()

  if (fly && viewer) {
    const sat = satStates.value.find((item) => item.id === id)
    if (sat) {
      viewer.camera.flyTo({
        destination: Cesium.Cartesian3.fromDegrees(sat.lon, sat.lat, 5200000),
        orientation: {
          heading: 0,
          pitch: Cesium.Math.toRadians(-72),
          roll: 0
        },
        duration: 0.8
      })
    }
  }
}

function clearSelection() {
  selectedSatId.value = null
  isTracking.value = false
  if (viewer) viewer.trackedEntity = undefined
  refreshOrbitStyle()
}

function toggleTrack() {
  if (!viewer || !selectedSat.value?.entity) return
  isTracking.value = !isTracking.value
  viewer.trackedEntity = isTracking.value ? selectedSat.value.entity : undefined
  viewer.scene.requestRender()
}

function resetView() {
  if (!viewer) return
  isTracking.value = false
  viewer.trackedEntity = undefined
  viewer.camera.flyTo({
    destination: Cesium.Cartesian3.fromDegrees(105, 25, 24500000),
    orientation: {
      heading: 0,
      pitch: Cesium.Math.toRadians(-90),
      roll: 0
    },
    duration: 1.1
  })
}

function refreshOrbitStyle() {
  satStates.value.forEach((sat, index) => {
    if (!sat.orbitEntity?.polyline) return
    const active = selectedSatId.value === sat.id
    const color = getSatColor(index)
    sat.orbitEntity.polyline.width = new Cesium.ConstantProperty(active ? 4.2 : 2.2)
    sat.orbitEntity.polyline.material = new Cesium.PolylineGlowMaterialProperty({
      glowPower: active ? 0.34 : 0.2,
      taperPower: 0.65,
      color: color.withAlpha(active ? 0.95 : 0.48)
    })
  })
  viewer?.scene.requestRender()
}

function handleResize() {
  if (resizeTimer !== undefined) window.clearTimeout(resizeTimer)
  resizeTimer = window.setTimeout(() => earth?.resize(), 120)
}

function toCartesian(sat: SatState) {
  return Cesium.Cartesian3.fromDegrees(sat.lon, sat.lat, sat.alt)
}

function createOrientation(position: Cesium.Cartesian3, phase: number) {
  const hpr = new Cesium.HeadingPitchRoll(
    Cesium.Math.toRadians(phase + 90),
    Cesium.Math.toRadians(-8),
    Cesium.Math.toRadians(0)
  )
  return Cesium.Transforms.headingPitchRollQuaternion(position, hpr)
}

function normalizeAngle(value: number) {
  return ((value % 360) + 360) % 360
}

function normalizeLon(value: number) {
  const normalized = normalizeAngle(value)
  return normalized > 180 ? normalized - 360 : normalized
}

function getSatColor(index: number) {
  const colors = [
    Cesium.Color.fromCssColorString('#22d3ee'),
    Cesium.Color.fromCssColorString('#a3e635'),
    Cesium.Color.fromCssColorString('#60a5fa'),
    Cesium.Color.fromCssColorString('#facc15'),
    Cesium.Color.fromCssColorString('#f472b6')
  ]
  return colors[index % colors.length]
}
</script>

<style scoped>
.cesium-map-root {
  position: relative;
  width: 100%;
  height: 100%;
  min-height: 0;
  overflow: hidden;
  background:
    radial-gradient(circle at 50% 42%, rgba(14, 165, 233, 0.12), transparent 42%),
    #020617;
}

.cesium-container {
  position: absolute;
  inset: 0;
  width: 100%;
  height: 100%;
}

.map-top-panel,
.sat-list-panel,
.telemetry-panel {
  position: absolute;
  z-index: 5;
  backdrop-filter: blur(14px);
  border: 1px solid rgba(56, 189, 248, 0.28);
  background: rgba(2, 6, 23, 0.62);
  box-shadow: 0 16px 48px rgba(0, 0, 0, 0.35);
}

.map-top-panel {
  left: 16px;
  right: 16px;
  top: 16px;
  height: 46px;
  border-radius: 14px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 0 14px;
  color: #e0f2fe;
}

.status-line {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 13px;
}

.pulse {
  width: 9px;
  height: 9px;
  border-radius: 50%;
  background: #22c55e;
  box-shadow: 0 0 14px #22c55e;
}

.time-text {
  font-family: Consolas, monospace;
  color: #93c5fd;
}

.tool-btn,
.follow-btn,
.panel-head button {
  border: 1px solid rgba(56, 189, 248, 0.35);
  background: rgba(14, 165, 233, 0.15);
  color: #e0f2fe;
  border-radius: 10px;
  padding: 7px 12px;
  cursor: pointer;
}

.tool-btn:hover,
.follow-btn:hover,
.panel-head button:hover {
  background: rgba(14, 165, 233, 0.28);
}

.sat-list-panel {
  left: 16px;
  top: 76px;
  width: 180px;
  border-radius: 16px;
  padding: 12px;
}

.panel-title {
  color: #67e8f9;
  font-size: 13px;
  font-weight: 700;
  margin-bottom: 10px;
}

.sat-row {
  width: 100%;
  border: 1px solid rgba(148, 163, 184, 0.18);
  background: rgba(15, 23, 42, 0.72);
  color: #cbd5e1;
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 9px 10px;
  border-radius: 10px;
  cursor: pointer;
  margin-bottom: 8px;
}

.sat-row em {
  font-style: normal;
  font-size: 11px;
  color: #38bdf8;
}

.sat-row.active,
.sat-row:hover {
  border-color: rgba(103, 232, 249, 0.65);
  background: rgba(8, 47, 73, 0.78);
  color: white;
}

.telemetry-panel {
  right: 16px;
  top: 76px;
  width: 230px;
  border-radius: 16px;
  padding: 14px;
  color: #dbeafe;
}

.panel-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 12px;
}

.panel-head strong {
  color: #f8fafc;
}

.panel-head button {
  padding: 2px 8px;
}

.kv {
  display: flex;
  justify-content: space-between;
  padding: 8px 0;
  border-bottom: 1px solid rgba(148, 163, 184, 0.12);
  font-size: 13px;
}

.kv span {
  color: #94a3b8;
}

.kv b {
  color: #e0f2fe;
}

.kv .ok {
  color: #86efac;
}

.follow-btn {
  width: 100%;
  margin-top: 14px;
}
</style>
