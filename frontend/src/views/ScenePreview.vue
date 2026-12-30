<template>
  <div class="mission-dashboard">
    <header class="mission-masthead">
      <div class="masthead-context">
        <RouterLink data-action="quiet" to="/home" class="masthead-home">← 首页</RouterLink>
        <RouterLink data-action="quiet" to="/simulation" class="masthead-home">仿真控制</RouterLink>
        <RouterLink data-action="quiet" to="/mission" class="masthead-home">实时视景</RouterLink>
      </div>
      <div class="masthead-title">
        <h1>卫星数字孪生测控系统</h1>
        <p>视景展示</p>
      </div>
      <div class="masthead-link" :class="{ connected: status === '运行中' }">
        <span class="link-light" aria-hidden="true"></span>
        <span>运行场景</span>
        <strong>{{ status }}</strong>
      </div>
    </header>

    <main class="mission-deck">
      <aside class="mission-rail mission-left">
        <section class="mission-panel">
          <div class="mission-panel-title">
            <h3>场景卫星</h3>
            <span class="mission-badge">{{ orbits.length }} 颗</span>
          </div>
          <div class="info-content">
            <div
              v-for="orbit in orbits" :key="orbit.satellite.id"
              class="satellite-row" :class="{ selected: selectedId === orbit.satellite.id }"
            >
              <input
                type="checkbox" class="satellite-toggle" :checked="!hidden.has(orbit.satellite.id)"
                :aria-label="'显示 ' + orbit.satellite.name" @change="toggleSatellite(orbit.satellite.id)"
              >
              <button
                type="button" class="satellite-pick" :aria-pressed="selectedId === orbit.satellite.id"
                @click="selectSatellite(orbit.satellite.id)"
              >
                <span class="preview-satellite-label">
                  <i :style="{ background: orbit.color }" aria-hidden="true"></i>
                  <span class="satellite-time">{{ orbit.satellite.name }}</span>
                </span>
                <span class="satellite-id">{{ orbit.satellite.code }}</span>
              </button>
            </div>
          </div>
        </section>
      </aside>

      <section class="cesium-main-view" aria-label="三维空间态势">
        <div class="mission-stage-label">
          <h2>{{ scene.name }}</h2>
          <span>{{ cameraMode }}</span>
        </div>
        <div ref="canvas" class="cesium-viewer"></div>
        <p v-if="error" class="preview-error" role="alert">{{ error }}</p>
      </section>

      <aside class="mission-rail mission-right">
        <section v-if="selectedOrbit" class="mission-panel">
          <div class="mission-panel-title"><h3>卫星轨道</h3></div>
          <dl class="preview-details">
            <div><dt>卫星</dt><dd>{{ selectedOrbit.satellite.name }}</dd></div>
            <div><dt>卫星类型</dt><dd>{{ satelliteTypes[selectedOrbit.satellite.type] }}</dd></div>
            <div><dt>模型构型</dt><dd>{{ selectedModel?.name }}</dd></div>
            <div><dt>半长轴</dt><dd>{{ (selectedOrbit.radius / 1000).toFixed(1) }} km</dd></div>
            <div><dt>偏心率</dt><dd>{{ selectedOrbit.eccentricity }}</dd></div>
            <div><dt>轨道倾角</dt><dd>{{ selectedOrbit.inclination }}°</dd></div>
          </dl>
        </section>
        <section v-if="proximity" class="mission-panel">
          <div class="mission-panel-title"><h3>星间距离</h3></div>
          <p class="preview-distance" aria-label="当前星间距离"><strong>{{ distanceKm.toFixed(1) }}</strong> km</p>
        </section>
      </aside>

      <section class="mission-panel control-panel">
        <div class="mission-panel-title">
          <h3>视景控制</h3>
          <span class="mission-badge">轨道仿真 ×{{ orbitPreviewSpeed }}</span>
        </div>
        <div class="mission-actions">
          <button data-action="secondary" class="control-btn" type="button" @click="showGlobe">全局视图</button>
          <button data-action="primary" class="control-btn integrated-btn" type="button" :disabled="!selectedOrbit" @click="trackSatellite">跟踪卫星</button>
          <button data-action="secondary" v-if="selectedModel" class="control-btn" type="button" @click="modelOpen = true">查看／操控 3D 模型</button>
          <button data-action="secondary" class="control-btn" type="button" @click="toggleCooperation">{{ showCooperation ? '隐藏协同波束' : '显示协同波束' }}</button>
          <button data-action="secondary" v-if="isGroup" class="control-btn" type="button" @click="trackGroup">{{ groupView }}</button>
          <a data-action="secondary" class="control-btn proximity-window-link" :href="assetUrl('/float.html?source=scene&view=' + scene.mode)"
            target="_blank" rel="noopener">{{ proximity ? '打开抵近窗口' : '打开独立视景' }}</a>
        </div>
        <div class="mission-status-strip">
          <div><span>仿真时间</span><strong>{{ localDateTime(displayClock).replace('T', ' ') }}</strong></div>
          <div><span>运行速度</span><strong>{{ runtime.speed }}×</strong></div>
          <div><span>数据来源</span><strong>本地轨道仿真</strong></div>
        </div>
      </section>
    </main>
    <SatelliteModelDialog
      v-if="modelOpen && selectedOrbit && selectedModel"
      :title="selectedOrbit.satellite.name" :model="selectedModel" editable
      @apply="applyPreviewModel" @close="modelOpen = false"
    />
  </div>
</template>

<script setup lang="ts">
import { computed, onActivated, onBeforeUnmount, onDeactivated, onMounted, ref } from 'vue'
import * as Cesium from 'cesium'
import SatelliteModelDialog from '../components/SatelliteModelDialog.vue'
import { localDateTime, satelliteTypes } from '../simulation/model'
import type { Scene } from '../simulation/model'
import { sceneClock, sceneEndTime, stateText } from '../simulation/runtime'
import type { Runtime } from '../simulation/runtime'
import { orbitPreviewSpeed, previewOrbitLine, previewPosition } from '../simulation/scenePreview'
import type { PreviewOrbit } from '../simulation/scenePreview'
import { sceneSatelliteModel } from '../simulation/satelliteModels'
import type { SatelliteModel } from '../simulation/satelliteModels'
import { buildNodeTransformations, satelliteModelGraphics } from '../simulation/satelliteModelGraphics'
import { DEFAULT_ARM_POSE, IDLE_THRUSTERS, readLiveManeuver, subscribeTwinEvents } from '../simulation/digitalTwinBus'
import { platformJson } from '../utils/platformApi'
import { createLocalEarthViewer } from '../utils/localEarth'
import { assetUrl } from '../utils/assetUrl'

const props = defineProps<{ scene: Scene; runtime: Runtime; orbits: PreviewOrbit[] }>()
const selectedId = ref(props.orbits[0]?.satellite.id || '')
const selectedOrbit = computed(() => props.orbits.find(orbit => orbit.satellite.id === selectedId.value))
const modelOverrides = ref<Record<string, SatelliteModel>>({})
const selectedModel = computed(() => {
  if (!selectedOrbit.value) return undefined
  return modelOverrides.value[selectedOrbit.value.satellite.id]
    ?? sceneSatelliteModel(selectedOrbit.value.satellite, props.orbits.indexOf(selectedOrbit.value))
})
const showCooperation = ref(true)
let nadirBeam: Cesium.Entity | undefined
let nadirFootprint: Cesium.Entity | undefined
let stopTwinSub: (() => void) | undefined
let thrusterTimer: number | undefined
let thrusterPhase = 0
const modelOpen = ref(false)
const hidden = ref(new Set<string>())
const canvas = ref<HTMLElement>()
const error = ref('')
const cameraMode = ref('全局视图')
const proximity = props.scene.mode === 'proximity'
const isGroup = props.orbits.length > 1
const groupView = proximity ? '抵近视角' : '编队视角'
const startTime = new Date(props.scene.start).getTime()
const displayClock = ref(sceneClock(props.scene, props.runtime))
const status = computed(() => displayClock.value >= sceneEndTime(props.scene) ? '已结束'
  : props.runtime.state === 'idle' ? '已停止' : stateText[props.runtime.state])
const distanceKm = ref(0)
const positions = props.orbits.map(() => new Cesium.Cartesian3())
const positionProperties = props.orbits.map(() => new Cesium.ConstantPositionProperty())
const orientationProperties = props.orbits.map(() => new Cesium.ConstantProperty(Cesium.Quaternion.IDENTITY))
const models = new Map<string, Cesium.Entity>()
const paths = new Map<string, Cesium.Entity>()
const groupPosition = new Cesium.ConstantPositionProperty()
const midpoint = new Cesium.Cartesian3()
let viewer: Cesium.Viewer | undefined
let formationLink: Cesium.Entity | undefined
let formationLabel: Cesium.Entity | undefined
let targetRing: Cesium.Entity | undefined
let groupTarget: Cesium.Entity | undefined
let refreshInfo: number | undefined
let lastClock = -Infinity

function orientationFromForwardUp(forward: Cesium.Cartesian3, upHint: Cesium.Cartesian3) {
  const xAxis = Cesium.Cartesian3.normalize(forward, new Cesium.Cartesian3())
  const dot = Cesium.Cartesian3.dot(upHint, xAxis)
  let upOrtho = Cesium.Cartesian3.subtract(upHint, Cesium.Cartesian3.multiplyByScalar(xAxis, dot, new Cesium.Cartesian3()), new Cesium.Cartesian3())
  if (Cesium.Cartesian3.magnitudeSquared(upOrtho) < 1e-6) {
    upOrtho = Cesium.Cartesian3.cross(Cesium.Cartesian3.UNIT_Z, xAxis, new Cesium.Cartesian3())
  }
  const zAxis = Cesium.Cartesian3.normalize(upOrtho, new Cesium.Cartesian3())
  const yAxis = Cesium.Cartesian3.normalize(Cesium.Cartesian3.cross(zAxis, xAxis, new Cesium.Cartesian3()), new Cesium.Cartesian3())
  return Cesium.Quaternion.fromRotationMatrix(new Cesium.Matrix3(
    xAxis.x, yAxis.x, zAxis.x,
    xAxis.y, yAxis.y, zAxis.y,
    xAxis.z, yAxis.z, zAxis.z,
  ))
}

function updatePositions() {
  const clock = sceneClock(props.scene, props.runtime)
  if (clock === lastClock) return
  lastClock = clock
  const elapsed = Math.max(0, clock - startTime) / 1000
  props.orbits.forEach((orbit, index) => {
    previewPosition(orbit, elapsed, proximity && index === 0, positions[index])
    positionProperties[index]!.setValue(positions[index]!)
  })
  props.orbits.forEach((orbit, index) => {
    const pos = positions[index]!
    const radial = Cesium.Cartesian3.normalize(pos, new Cesium.Cartesian3())
    const normal = Cesium.Cartesian3.normalize(Cesium.Cartesian3.cross(orbit.u, orbit.v, new Cesium.Cartesian3()), new Cesium.Cartesian3())
    const along = Cesium.Cartesian3.normalize(Cesium.Cartesian3.cross(normal, radial, new Cesium.Cartesian3()), new Cesium.Cartesian3())
    if (proximity && index === 0 && positions[1]) {
      const toTarget = Cesium.Cartesian3.subtract(positions[1], pos, new Cesium.Cartesian3())
      const pursuingForward = Cesium.Cartesian3.dot(toTarget, along) >= 0 && Cesium.Cartesian3.magnitudeSquared(toTarget) > 1e-4
      orientationProperties[index]!.setValue(orientationFromForwardUp(pursuingForward ? toTarget : along, radial))
    } else {
      orientationProperties[index]!.setValue(orientationFromForwardUp(along, radial))
    }
  })
  if (isGroup) {
    Cesium.Cartesian3.midpoint(positions[0]!, positions[positions.length - 1]!, midpoint)
    groupPosition.setValue(midpoint)
  }
}

function updateInfo() {
  displayClock.value = sceneClock(props.scene, props.runtime)
  if (proximity) distanceKm.value = Cesium.Cartesian3.distance(positions[0]!, positions[1]!) / 1000
}

function showGlobe() {
  if (!viewer) return
  viewer.trackedEntity = undefined
  viewer.camera.lookAtTransform(Cesium.Matrix4.IDENTITY)
  const orbit = props.orbits[0]!
  const radial = Cesium.Cartesian3.normalize(positions[0]!, new Cesium.Cartesian3())
  const normal = Cesium.Cartesian3.cross(orbit.u, orbit.v, new Cesium.Cartesian3())
  const outward = Cesium.Cartesian3.normalize(
    Cesium.Cartesian3.add(radial, normal, new Cesium.Cartesian3()), new Cesium.Cartesian3(),
  )
  const destination = Cesium.Cartesian3.multiplyByScalar(outward, Math.max(21_000_000, orbit.radius * 2.8), new Cesium.Cartesian3())
  const direction = Cesium.Cartesian3.negate(outward, new Cesium.Cartesian3())
  const vertical = Math.abs(direction.z) > 0.98 ? Cesium.Cartesian3.UNIT_Y : Cesium.Cartesian3.UNIT_Z
  const right = Cesium.Cartesian3.cross(direction, vertical, new Cesium.Cartesian3())
  const up = Cesium.Cartesian3.normalize(Cesium.Cartesian3.cross(right, direction, new Cesium.Cartesian3()), new Cesium.Cartesian3())
  viewer.camera.setView({ destination, orientation: { direction, up } })
  cameraMode.value = '全局视图'
}

function selectSatellite(id: string) {
  selectedId.value = id
  if (cameraMode.value === '卫星跟踪') trackSatellite()
}

function toggleSatellite(id: string) {
  const model = models.get(id)
  if (!model) return
  if (hidden.value.has(id)) hidden.value.delete(id)
  else hidden.value.add(id)
  model.show = !hidden.value.has(id)
  for (const orbit of props.orbits) {
    const path = paths.get(orbit.key)
    if (path) path.show = props.orbits.some(item => item.key === orbit.key && !hidden.value.has(item.satellite.id))
  }
  if (formationLink) formationLink.show = hidden.value.size === 0
  if (formationLabel) formationLabel.show = hidden.value.size === 0
  if (targetRing) targetRing.show = hidden.value.size === 0
  if (!model.show && viewer?.trackedEntity === model) showGlobe()
}

function trackSatellite() {
  const model = models.get(selectedId.value)
  if (!viewer || !model) return
  if (!model.show) toggleSatellite(selectedId.value)
  viewer.trackedEntity = model
  cameraMode.value = '卫星跟踪'
}

function toggleCooperation() {
  showCooperation.value = !showCooperation.value
  if (formationLink) formationLink.show = showCooperation.value && hidden.value.size === 0
  if (formationLabel) formationLabel.show = showCooperation.value && hidden.value.size === 0
  if (nadirBeam) nadirBeam.show = showCooperation.value
  if (nadirFootprint) nadirFootprint.show = showCooperation.value
  viewer?.scene.requestRender()
}

function applyPreviewModel(nextModel: SatelliteModel) {
  const id = selectedId.value
  if (!id) return
  modelOverrides.value = { ...modelOverrides.value, [id]: nextModel }
  const entity = models.get(id)
  if (entity) {
    entity.model = satelliteModelGraphics(nextModel, props.scene.mode === 'formation' ? 36 : 56)
    viewer?.scene.requestRender()
  }
}

function trackGroup() {
  if (!viewer || !groupTarget) return
  for (const id of [...hidden.value]) toggleSatellite(id)
  viewer.trackedEntity = groupTarget
  cameraMode.value = groupView
}

onMounted(() => {
  if (!canvas.value) return
  try {
    viewer = createLocalEarthViewer(canvas.value, {
      animation: false, timeline: false, baseLayerPicker: false, geocoder: false,
      sceneModePicker: false, navigationHelpButton: false, fullscreenButton: false,
      selectionIndicator: false, infoBox: false, homeButton: false,
    })
    viewer.cesiumWidget.creditContainer.style.display = 'none'
    updatePositions()
    updateInfo()

    props.orbits.forEach((orbit, index) => {
      const { satellite, color } = orbit
      const tint = Cesium.Color.fromCssColorString(color)
      const satelliteModel = sceneSatelliteModel(satellite, index)
      models.set(satellite.id, viewer!.entities.add({
        id: satellite.id,
        name: satellite.name,
        position: positionProperties[index],
        orientation: orientationProperties[index],
        model: satelliteModelGraphics(satelliteModel, props.scene.mode === 'formation' ? 36 : 56),
        viewFrom: satelliteModel.articulated
          ? new Cesium.Cartesian3(-8, -12, 9) : new Cesium.Cartesian3(-12_000, -10_000, 14_000),
      }))
      if (!paths.has(orbit.key)) {
        paths.set(orbit.key, viewer!.entities.add({
          polyline: {
            positions: previewOrbitLine(orbit),
            width: 1.5,
            arcType: Cesium.ArcType.NONE,
            material: new Cesium.ColorMaterialProperty(tint.withAlpha(0.62)),
          },
        }))
      }
    })

    if (isGroup) {
      formationLink = viewer.entities.add({
        show: showCooperation.value,
        polyline: {
          positions: new Cesium.CallbackProperty(() => positions, false), width: 1.8,
          arcType: Cesium.ArcType.NONE,
          material: new Cesium.ColorMaterialProperty(Cesium.Color.fromCssColorString('#4df7d6').withAlpha(0.78)),
        },
      })
      if (!proximity) {
        formationLabel = viewer.entities.add({
          show: showCooperation.value,
          position: groupPosition,
          label: {
            text: new Cesium.CallbackProperty(() => `编队协同链 · ${props.orbits.length} 星联动`, false),
            font: 'bold 12px "Microsoft YaHei", sans-serif', fillColor: Cesium.Color.fromCssColorString('#6ff9dc'),
            style: Cesium.LabelStyle.FILL_AND_OUTLINE, outlineColor: Cesium.Color.BLACK, outlineWidth: 3,
            showBackground: false,
            disableDepthTestDistance: Number.POSITIVE_INFINITY,
          },
        })
      }
      if (proximity && positions.length >= 2) {
        formationLabel = viewer.entities.add({
          position: groupPosition,
          label: {
            text: new Cesium.CallbackProperty(() => `${(Cesium.Cartesian3.distance(positions[0]!, positions[1]!) / 1000).toFixed(1)} km`, false),
            font: 'bold 12px monospace', fillColor: Cesium.Color.fromCssColorString('#63f7cf'),
            style: Cesium.LabelStyle.FILL_AND_OUTLINE, outlineColor: Cesium.Color.BLACK, outlineWidth: 3,
            showBackground: false,
            disableDepthTestDistance: Number.POSITIVE_INFINITY,
          },
        })
        const ringBuf = Array.from({ length: 65 }, () => new Cesium.Cartesian3())
        targetRing = viewer.entities.add({
          polyline: {
            arcType: Cesium.ArcType.NONE,
            positions: new Cesium.CallbackProperty(() => {
              const tPos = positions[1]!
              const dist = Math.max(10_000, Cesium.Cartesian3.distance(positions[0]!, tPos))
              const r = dist * 0.22
              const R = Cesium.Cartesian3.normalize(tPos, new Cesium.Cartesian3())
              const norm = Cesium.Cartesian3.normalize(Cesium.Cartesian3.cross(props.orbits[1]!.u, props.orbits[1]!.v, new Cesium.Cartesian3()), new Cesium.Cartesian3())
              const V = Cesium.Cartesian3.normalize(Cesium.Cartesian3.cross(norm, R, new Cesium.Cartesian3()), new Cesium.Cartesian3())
              const tmp = new Cesium.Cartesian3()
              for (let k = 0; k < 65; k++) {
                const a = (k / 64) * Math.PI * 2
                Cesium.Cartesian3.clone(tPos, ringBuf[k]!)
                Cesium.Cartesian3.add(ringBuf[k]!, Cesium.Cartesian3.multiplyByScalar(R, r * Math.cos(a), tmp), ringBuf[k]!)
                Cesium.Cartesian3.add(ringBuf[k]!, Cesium.Cartesian3.multiplyByScalar(V, r * Math.sin(a), tmp), ringBuf[k]!)
              }
              return ringBuf
            }, false),
            width: 1.4,
            material: new Cesium.ColorMaterialProperty(Cesium.Color.fromCssColorString('#ff7878').withAlpha(0.60)),
          },
        })
      }
      const range = proximity ? 1_250_000 : 2_600_000
      groupTarget = viewer.entities.add({ position: groupPosition, viewFrom: new Cesium.Cartesian3(-range / 2, -range / 2, range) })
    }
    // Mission payload nadir beam & Earth surface coverage footprint for the selected satellite
    const selectedSatPosition = () => {
      const idx = Math.max(0, props.orbits.findIndex(o => o.satellite.id === selectedId.value))
      return positions[idx] || positions[0]!
    }
    const nadirBuf = [new Cesium.Cartesian3(), new Cesium.Cartesian3()]
    nadirBeam = viewer.entities.add({
      show: showCooperation.value,
      polyline: {
        arcType: Cesium.ArcType.NONE,
        positions: new Cesium.CallbackProperty(() => {
          const satPos = selectedSatPosition()
          const c = Cesium.Cartographic.fromCartesian(satPos)
          if (!c) return []
          Cesium.Cartesian3.clone(satPos, nadirBuf[0]!)
          Cesium.Cartesian3.fromRadians(c.longitude, c.latitude, 0, Cesium.Ellipsoid.WGS84, nadirBuf[1]!)
          return nadirBuf
        }, false),
        width: 1.5,
        material: new Cesium.ColorMaterialProperty(Cesium.Color.fromCssColorString('#66d9ff').withAlpha(0.58)),
      },
    })
    nadirFootprint = viewer.entities.add({
      show: showCooperation.value,
      position: new Cesium.CallbackProperty(() => {
        const satPos = selectedSatPosition()
        const c = Cesium.Cartographic.fromCartesian(satPos)
        return c ? Cesium.Cartesian3.fromRadians(c.longitude, c.latitude, 1500) : satPos
      }, false) as unknown as Cesium.PositionProperty,
      ellipse: {
        semiMajorAxis: 480_000,
        semiMinorAxis: 480_000,
        material: Cesium.Color.fromCssColorString('#38bdf8').withAlpha(0.16),
        outline: true,
        outlineColor: Cesium.Color.fromCssColorString('#6ee7ff').withAlpha(0.75),
        outlineWidth: 2,
      },
    })
    const applyManeuverState = (targetSatId: string, payload: Record<string, unknown>) => {
      const orbit = props.orbits.find(o => o.satellite.id === targetSatId || o.satellite.code === targetSatId || o.satellite.sourceCode === targetSatId)
      if (!orbit) return
      const id = orbit.satellite.id
      const idx = props.orbits.indexOf(orbit)
      const cur = modelOverrides.value[id] ?? sceneSatelliteModel(orbit.satellite, idx)
      const next: SatelliteModel = {
        ...cur,
        appearance: {
          ...cur.appearance,
          cutaway: payload.cutaway !== undefined ? Boolean(payload.cutaway) : cur.appearance.cutaway,
          wingAngle: Number.isFinite(Number(payload.wingAngle)) ? Number(payload.wingAngle) : cur.appearance.wingAngle,
          thrusters: payload.thrusters && typeof payload.thrusters === 'object'
            ? { ...IDLE_THRUSTERS, ...(payload.thrusters as Record<string, boolean>) }
            : cur.appearance.thrusters,
          armPose: payload.armPose && typeof payload.armPose === 'object'
            ? { ...DEFAULT_ARM_POSE, ...(payload.armPose as Record<string, number>) }
            : cur.appearance.armPose,
        },
      }
      modelOverrides.value = { ...modelOverrides.value, [id]: next }
      const entity = models.get(id)
      if (entity) {
        entity.model = satelliteModelGraphics(next, props.scene.mode === 'formation' ? 36 : 56)
        viewer?.scene.requestRender()
      }
    }

    // Restore live maneuvers/ignition states from local storage & backend registry
    props.orbits.forEach(o => {
      const localState = readLiveManeuver(o.satellite.id)
      if (localState.updatedAt > 0) applyManeuverState(o.satellite.id, localState as unknown as Record<string, unknown>)
    })
    void platformJson<Record<string, Record<string, unknown>>>('/api/simulation/maneuvers').then(states => {
      Object.entries(states || {}).forEach(([satId, state]) => applyManeuverState(satId, state))
    }).catch(() => {})

    stopTwinSub = subscribeTwinEvents(ev => {
      if (ev.type === 'model:updated') {
        const entity = models.get(ev.satelliteId)
        if (entity) {
          modelOverrides.value = { ...modelOverrides.value, [ev.satelliteId]: ev.model }
          entity.model = satelliteModelGraphics(ev.model, props.scene.mode === 'formation' ? 36 : 56)
          viewer?.scene.requestRender()
        }
      } else if (ev.type === 'maneuver:updated') {
        applyManeuverState(ev.state.satelliteId, ev.state as unknown as Record<string, unknown>)
      } else if (ev.type === 'ai:apply-maneuver') {
        applyManeuverState(String(ev.payload.satelliteId || selectedId.value), ev.payload)
      }
    })
    thrusterTimer = window.setInterval(() => {
      if (!viewer) return
      thrusterPhase += 0.05
      let moved = false
      props.orbits.forEach((o, idx) => {
        const m = modelOverrides.value[o.satellite.id] ?? sceneSatelliteModel(o.satellite, idx)
        if (!m.articulated) return
        const t = m.appearance.thrusters
        const firing = Boolean(t && (t.main || t.yawPos || t.yawNeg || t.pitchPos || t.pitchNeg))
        if (!firing && !m.appearance.cutaway) return
        const entity = models.get(o.satellite.id)
        if (!entity?.model) return
        const transforms = buildNodeTransformations(m, {
          pulsePhase: thrusterPhase,
          wheelSpinRad: thrusterPhase * (firing ? 10.5 : 1.8),
        })
        if (transforms) {
          entity.model.nodeTransformations = new Cesium.PropertyBag(transforms)
          moved = true
        }
      })
      if (moved) viewer.scene.requestRender()
    }, 50)
    viewer.scene.preUpdate.addEventListener(updatePositions)
    refreshInfo = window.setInterval(updateInfo, 250)
    showGlobe()
  } catch (cause) {
    console.error('初始化仿真视景失败', cause)
    error.value = '三维视景初始化失败，请刷新页面重试。'
  }
})

onBeforeUnmount(() => {
  stopTwinSub?.()
  window.clearInterval(refreshInfo)
  window.clearInterval(thrusterTimer)
  viewer?.destroy()
})

onActivated(() => {
  if (viewer) {
    viewer.useDefaultRenderLoop = true
    viewer.resize()
    viewer.scene.requestRender()
    if (refreshInfo === undefined) refreshInfo = window.setInterval(updateInfo, 250)
  }
})

onDeactivated(() => {
  if (viewer) viewer.useDefaultRenderLoop = false
  window.clearInterval(refreshInfo)
  refreshInfo = undefined
})
</script>

<style scoped src="../assets/mission-dashboard.css"></style>
<style scoped>
.preview-satellite-label { display: flex; align-items: center; gap: 7px; min-width: 0; }
.proximity-window-link { display: inline-flex; align-items: center; text-decoration: none; }
.preview-satellite-label i { width: 8px; height: 8px; flex: none; border-radius: 50%; }
.preview-details { display: grid; gap: 0; margin: 0; padding: 4px 11px; }
.preview-details div { display: flex; align-items: baseline; justify-content: space-between; gap: 8px; padding: 9px 0; }
.preview-details div + div { border-top: 1px solid #244866; }
.preview-details dt { color: var(--mission-muted); flex: none; }
.preview-details dd { margin: 0; text-align: right; }
.preview-distance { margin: 11px 13px 16px; color: var(--mission-muted); }
.preview-distance strong { color: var(--mission-cyan); font-size: 30px; font-variant-numeric: tabular-nums; }
.preview-error { position: absolute; inset: auto 12px 10px; margin: 0; padding: 9px; background: #371d29; color: #ffcedb; }
</style>
