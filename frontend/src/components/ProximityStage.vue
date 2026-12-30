<template>
  <div class="proximity-stage">
    <div ref="surface" class="proximity-canvas" aria-label="三维卫星视景"></div>

    <div v-if="!error && satellites.length" class="stage-hud-top">
      <div v-if="isProximity || orbitLines?.length" class="stage-chips" role="group" aria-label="态势图层">
        <button v-if="isProximity" data-action="tab" type="button" :aria-pressed="overlays.frame" @click="toggleOverlay('frame')">LVLH 坐标轴</button>
        <button v-if="isProximity" data-action="tab" type="button" :aria-pressed="overlays.trails" @click="toggleOverlay('trails')">轨迹尾迹</button>
        <button v-if="orbitLines?.length" data-action="tab" type="button" :aria-pressed="overlays.orbit" @click="toggleOverlay('orbit')">轨道线</button>
      </div>
      <div class="stage-cameras" role="group" aria-label="相机视角">
        <button data-action="secondary" type="button" :aria-pressed="cameraMode === 'group'" @click="focusGroup">{{ isProximity ? '双星抵近' : '聚焦卫星' }}</button>
        <template v-if="isProximity">
          <button data-action="secondary" type="button" :aria-pressed="cameraMode === 'chaser'" @click="focusChaser">追赶星视角</button>
          <button data-action="secondary" type="button" :aria-pressed="cameraMode === 'target'" @click="focusTarget">目标星视角</button>
        </template>
        <button
          data-action="secondary"
          type="button"
          :aria-pressed="cameraMode === 'inspect'"
          :title="satellites.length > 1 ? '点击特写检视卫星，再次点击可切换检视对象' : '特写检视当前卫星'"
          @click="inspectClose"
        >{{ inspectButtonLabel }}</button>
        <button data-action="secondary" type="button" @click="globeView">地球全景</button>
      </div>
    </div>

    <div v-if="!error && isProximity && hudMetrics" class="stage-telemetry-card" aria-label="抵近态势参数">
      <div class="hud-head">
        <span>RPO · LVLH 相对态势</span>
        <span class="hud-phase" :class="hudMetrics.phaseClass">{{ hudMetrics.phase }}</span>
      </div>
      <div class="hud-grid">
        <div><label>相对距离</label><strong>{{ hudMetrics.rangeText }}</strong></div>
        <div><label>接近速率</label><strong>{{ hudMetrics.rateText }}</strong></div>
        <div><label>方位角</label><strong>{{ hudMetrics.azText }}</strong></div>
        <div><label>俯仰角</label><strong>{{ hudMetrics.elText }}</strong></div>
        <div class="hud-span">
          <label>ΔR / ΔV / ΔH</label>
          <strong class="mono">
            <em style="color:#66d9ff">{{ hudMetrics.drText }}</em> /
            <em style="color:#ffd086">{{ hudMetrics.dvText }}</em> /
            <em style="color:#b1adff">{{ hudMetrics.dhText }}</em>
          </strong>
        </div>
      </div>
    </div>

    <div v-if="!error && isProximity" class="stage-legend" aria-hidden="true">
      <span><i style="background:#4effc0"></i>LOS 瞄准线</span>
      <span><i style="background:#ffc96b"></i>V-bar 沿轨</span>
    </div>

    <p v-if="error || !satellites.length" class="proximity-status" role="status">{{ error || '等待有效的遥测位置' }}</p>
  </div>
</template>

<script setup lang="ts">
import { onBeforeUnmount, onMounted, reactive, ref, watch, computed } from 'vue'
import * as Cesium from 'cesium'
import { buildNodeTransformations, satelliteModelGraphics } from '../simulation/satelliteModelGraphics'
import { createLocalEarthViewer } from '../utils/localEarth'
import type { SatelliteModel } from '../simulation/satelliteModels'
import type { ProximityReading } from '../simulation/proximityDisplay'

export interface StageSatellite {
  id: string
  name: string
  position: Cesium.Cartesian3
  velocity?: Cesium.Cartesian3
  model: SatelliteModel
  attitudeDelta?: { roll: number; pitch: number; yaw: number }
}

export interface StageOrbitLine {
  key: string
  positions: Cesium.Cartesian3[]
  color?: string
}

const props = defineProps<{
  satellites: StageSatellite[]
  reading?: ProximityReading
  proximityMode?: boolean
  holdPoint?: Cesium.Cartesian3
  driftError?: number
  orbitLines?: StageOrbitLine[]
}>()

const surface = ref<HTMLElement>()
const error = ref('')
const overlays = reactive({
  frame: true,
  trails: true,
  orbit: false,
})

const isProximity = computed(() => Boolean(props.proximityMode || (props.satellites.length === 2 && props.reading)))

type SatState = {
  entity: Cesium.Entity
  position: Cesium.ConstantPositionProperty
  orientation: Cesium.ConstantProperty
  model: SatelliteModel
  modelSig: string
  trail: Cesium.Cartesian3[]
  trailEntity: Cesium.Entity
}
type CameraMode = 'free' | 'group' | 'chaser' | 'target' | 'inspect'

const states = new Map<string, SatState>()
const groupCenter = new Cesium.Cartesian3()
const cameraOffset = new Cesium.Cartesian3()
const cameraMode = ref<CameraMode>('free')
const inspectIndex = ref(0)
let viewer: Cesium.Viewer | undefined
let resize: ResizeObserver | undefined
let thrusterTimer: number | undefined
let thrusterPhase = 0
let nominalRange = 0
let lastDistSample: { time: number; dist: number; rate: number } | undefined

function modelVisualSignature(model: SatelliteModel) {
  const a = model.appearance
  const t = a.thrusters
  const p = a.armPose
  return [
    model.url,
    a.scale,
    a.tint,
    a.wingAngle ?? 0,
    a.cutaway ? 1 : 0,
    t ? `${+Boolean(t.main)}${+Boolean(t.yawPos)}${+Boolean(t.yawNeg)}${+Boolean(t.pitchPos)}${+Boolean(t.pitchNeg)}` : '00000',
    p ? `${p.baseYaw},${p.shoulderPitch},${p.elbowPitch},${p.wristPitch},${p.wristRoll},${p.gripper}` : '',
  ].join('|')
}

function tickStageThrusters() {
  if (!viewer) return
  thrusterPhase += 0.05
  let moved = false
  for (const state of states.values()) {
    const m = state.model
    if (!m.articulated) continue
    const t = m.appearance.thrusters
    const firing = Boolean(t && (t.main || t.yawPos || t.yawNeg || t.pitchPos || t.pitchNeg))
    if (!firing && !m.appearance.cutaway) continue
    if (!state.entity.model) continue
    const transforms = buildNodeTransformations(m, {
      pulsePhase: thrusterPhase,
      wheelSpinRad: thrusterPhase * (firing ? 10.5 : 1.8),
    })
    if (transforms) {
      state.entity.model.nodeTransformations = new Cesium.PropertyBag(transforms)
      moved = true
    }
  }
  if (moved) viewer.scene.requestRender()
}

const inspectButtonLabel = computed(() => {
  if (cameraMode.value !== 'inspect' || props.satellites.length < 2) return '特写检视'
  const idx = inspectIndex.value % props.satellites.length
  return isProximity.value ? (idx === 0 ? '特写 · 追赶星' : '特写 · 目标星') : `特写 · #${idx + 1}`
})

function inspectBaseRange(model: SatelliteModel) {
  const s = model.appearance?.scale || 1
  if (model.file === 'satellite.glb') return 18_000 * s
  if (model.file === 'cubesat.glb') return Math.max(6.5, 8.2 * s)
  if (model.articulated) return Math.max(11, 13.8 * s)
  return Math.max(12, 14 * s)
}

// Persistent overlay buffers & entities: created ONCE with static material to eliminate flicker/shimmer.
const overlayEntities = new Map<string, Cesium.Entity>()
const overlayBuffers = new Map<string, Cesium.Cartesian3[]>()
const overlayPositions = new Map<string, Cesium.ConstantPositionProperty>()
const orbitEntities = new Map<string, Cesium.Entity>()
const lastLightDir = new Cesium.Cartesian3()

function syncOrbitLines() {
  if (!viewer) return
  const lines = props.orbitLines || []
  const wanted = new Set(lines.map(item => item.key))
  for (const [key, ent] of orbitEntities) {
    if (!wanted.has(key)) {
      viewer.entities.remove(ent)
      orbitEntities.delete(key)
    }
  }
  const showOrbit = overlays.orbit && cameraMode.value !== 'inspect'
  for (const line of lines) {
    let ent = orbitEntities.get(line.key)
    if (!ent && line.positions.length >= 2) {
      const col = Cesium.Color.fromCssColorString(line.color || '#38bdf8')
      ent = viewer.entities.add({
        show: showOrbit,
        polyline: {
          positions: line.positions,
          width: 1.6,
          arcType: Cesium.ArcType.NONE,
          material: new Cesium.ColorMaterialProperty(col.withAlpha(0.70)),
        },
      })
      orbitEntities.set(line.key, ent)
    } else if (ent) {
      ent.show = showOrbit
    }
  }
}

const hudMetrics = computed(() => {
  const r = props.reading
  if (!r) return undefined
  const dist = r.distance
  const useMeters = dist < 2000
  const fmtDist = (v: number) => useMeters ? `${v.toFixed(1)} m` : `${(v / 1000).toFixed(2)} km`
  const [dr, dv, dh] = r.relative
  const az = Math.atan2(dr, dv) * 180 / Math.PI
  const el = Math.atan2(dh, Math.hypot(dr, dv)) * 180 / Math.PI

  let rate = 0
  if (lastDistSample && r.time > lastDistSample.time) {
    const dt = (r.time - lastDistSample.time) / 1000
    rate = (dist - lastDistSample.dist) / dt
    lastDistSample = { time: r.time, dist, rate }
  } else if (!lastDistSample || r.time < lastDistSample.time) {
    lastDistSample = { time: r.time, dist, rate: 0 }
  } else {
    rate = lastDistSample.rate
  }

  const rateText = Math.abs(rate) < 1000
    ? `${rate >= 0 ? '+' : ''}${rate.toFixed(1)} m/s`
    : `${rate >= 0 ? '+' : ''}${(rate / 1000).toFixed(2)} km/s`

  let phase = '远距导引'
  let phaseClass = 'far'
  if (dist < 100) { phase = '最终逼近'; phaseClass = 'final' }
  else if (dist < 10_000) { phase = '近距绕飞'; phaseClass = 'near' }
  else if (dist < 150_000) { phase = '中距交会'; phaseClass = 'mid' }

  return {
    rangeText: fmtDist(dist),
    rateText,
    azText: `${az.toFixed(1)}°`,
    elText: `${el.toFixed(1)}°`,
    drText: fmtDist(dr),
    dvText: fmtDist(dv),
    dhText: fmtDist(dh),
    phase,
    phaseClass,
  }
})

/** Build orientation quaternion aligning model +X (glTF +Z payload/docking face) to forward and +Z (glTF +Y top) to up. */
function orientationFromForwardUp(forward: Cesium.Cartesian3, upHint: Cesium.Cartesian3): Cesium.Quaternion {
  const xAxis = Cesium.Cartesian3.normalize(forward, new Cesium.Cartesian3())
  const dot = Cesium.Cartesian3.dot(upHint, xAxis)
  let upOrtho = Cesium.Cartesian3.subtract(upHint, Cesium.Cartesian3.multiplyByScalar(xAxis, dot, new Cesium.Cartesian3()), new Cesium.Cartesian3())
  if (Cesium.Cartesian3.magnitudeSquared(upOrtho) < 1e-6) {
    const fallback = Math.abs(xAxis.z) < 0.9 ? Cesium.Cartesian3.UNIT_Z : Cesium.Cartesian3.UNIT_X
    upOrtho = Cesium.Cartesian3.cross(fallback, xAxis, new Cesium.Cartesian3())
  }
  const zAxis = Cesium.Cartesian3.normalize(upOrtho, new Cesium.Cartesian3())
  const yAxis = Cesium.Cartesian3.normalize(Cesium.Cartesian3.cross(zAxis, xAxis, new Cesium.Cartesian3()), new Cesium.Cartesian3())
  const rot = new Cesium.Matrix3(
    xAxis.x, yAxis.x, zAxis.x,
    xAxis.y, yAxis.y, zAxis.y,
    xAxis.z, yAxis.z, zAxis.z,
  )
  return Cesium.Quaternion.fromRotationMatrix(rot, new Cesium.Quaternion())
}

/** Compute LVLH unit basis (radial outward R, along-track V, orbit normal H) at target position. */
function computeLvlhBasis(target: StageSatellite, chaser?: StageSatellite) {
  const R = Cesium.Cartesian3.normalize(target.position, new Cesium.Cartesian3())
  if (Cesium.Cartesian3.magnitudeSquared(R) < 0.5) Cesium.Cartesian3.clone(Cesium.Cartesian3.UNIT_X, R)

  let V: Cesium.Cartesian3
  if (target.velocity && Cesium.Cartesian3.magnitudeSquared(target.velocity) > 1e-3) {
    const vDot = Cesium.Cartesian3.dot(target.velocity, R)
    const vTang = Cesium.Cartesian3.subtract(target.velocity, Cesium.Cartesian3.multiplyByScalar(R, vDot, new Cesium.Cartesian3()), new Cesium.Cartesian3())
    V = Cesium.Cartesian3.normalize(vTang, new Cesium.Cartesian3())
  } else if (chaser) {
    const delta = Cesium.Cartesian3.subtract(chaser.position, target.position, new Cesium.Cartesian3())
    const dDot = Cesium.Cartesian3.dot(delta, R)
    const dTang = Cesium.Cartesian3.subtract(delta, Cesium.Cartesian3.multiplyByScalar(R, dDot, new Cesium.Cartesian3()), new Cesium.Cartesian3())
    V = Cesium.Cartesian3.magnitudeSquared(dTang) > 1e-3
      ? Cesium.Cartesian3.normalize(dTang, new Cesium.Cartesian3())
      : Cesium.Cartesian3.normalize(Cesium.Cartesian3.cross(Cesium.Cartesian3.UNIT_Z, R, new Cesium.Cartesian3()), new Cesium.Cartesian3())
  } else {
    V = Cesium.Cartesian3.normalize(Cesium.Cartesian3.cross(Cesium.Cartesian3.UNIT_Z, R, new Cesium.Cartesian3()), new Cesium.Cartesian3())
  }
  const H = Cesium.Cartesian3.normalize(Cesium.Cartesian3.cross(R, V, new Cesium.Cartesian3()), new Cesium.Cartesian3())
  // Re-orthogonalize V so R, V, H is strictly right-handed
  const V2 = Cesium.Cartesian3.normalize(Cesium.Cartesian3.cross(H, R, new Cesium.Cartesian3()), new Cesium.Cartesian3())
  return { R, V: V2, H }
}

function setPolyline(
  key: string,
  points: Cesium.Cartesian3[],
  width: number,
  color: Cesium.Color,
  show: boolean,
) {
  if (!viewer) return
  let buf = overlayBuffers.get(key)
  if (!buf) {
    buf = points.map(p => Cesium.Cartesian3.clone(p))
    overlayBuffers.set(key, buf)
  } else {
    buf.length = 0
    for (let i = 0; i < points.length; i++) buf.push(points[i]!)
  }
  let e = overlayEntities.get(key)
  if (!e) {
    // Solid ColorMaterialProperty avoids Cesium PolylineGlow shader strobe on dynamic CallbackProperty lines.
    e = viewer.entities.add({
      show,
      polyline: {
        positions: new Cesium.CallbackProperty(() => buf!, false),
        width,
        arcType: Cesium.ArcType.NONE,
        material: new Cesium.ColorMaterialProperty(color),
      },
    })
    overlayEntities.set(key, e)
  } else {
    e.show = show
  }
}

function setArrow(key: string, start: Cesium.Cartesian3, end: Cesium.Cartesian3, width: number, color: Cesium.Color, show: boolean) {
  if (!viewer) return
  let buf = overlayBuffers.get(key)
  if (!buf) {
    buf = [Cesium.Cartesian3.clone(start), Cesium.Cartesian3.clone(end)]
    overlayBuffers.set(key, buf)
  } else {
    buf.length = 0
    buf.push(start, end)
  }
  let e = overlayEntities.get(key)
  if (!e) {
    e = viewer.entities.add({
      show,
      polyline: {
        positions: new Cesium.CallbackProperty(() => buf!, false),
        width,
        arcType: Cesium.ArcType.NONE,
        material: new Cesium.PolylineArrowMaterialProperty(color),
      },
    })
    overlayEntities.set(key, e)
  } else {
    e.show = show
  }
}

function setLabel(key: string, position: Cesium.Cartesian3, text: string, color: Cesium.Color, show: boolean, bg = false, font = 'bold 12px monospace') {
  if (!viewer) return
  let posProp = overlayPositions.get(key)
  if (!posProp) {
    posProp = new Cesium.ConstantPositionProperty(Cesium.Cartesian3.clone(position))
    overlayPositions.set(key, posProp)
  } else {
    posProp.setValue(position)
  }
  let e = overlayEntities.get(key)
  if (!e) {
    e = viewer.entities.add({
      show,
      position: posProp,
      label: {
        text, font, fillColor: color,
        outlineColor: Cesium.Color.BLACK, outlineWidth: 3, style: Cesium.LabelStyle.FILL_AND_OUTLINE,
        showBackground: bg, backgroundColor: new Cesium.Color(0.03, 0.08, 0.16, 0.84),
        backgroundPadding: new Cesium.Cartesian2(7, 4),
        pixelOffset: new Cesium.Cartesian2(0, -10),
        disableDepthTestDistance: Number.POSITIVE_INFINITY,
      },
    })
    overlayEntities.set(key, e)
  } else {
    e.show = show
    const currentText = e.label?.text?.getValue(viewer.clock.currentTime)
    if (currentText !== text && e.label) e.label.text = new Cesium.ConstantProperty(text)
  }
}

function hideOverlays() {
  for (const e of overlayEntities.values()) e.show = false
}

function formatRange(meters: number) {
  return meters < 2000 ? `${meters.toFixed(1)} m` : `${(meters / 1000).toFixed(2)} km`
}

function updateOverlays() {
  if (!viewer) return
  if (cameraMode.value === 'inspect' && props.satellites.length) {
    const inspected = props.satellites[inspectIndex.value % props.satellites.length]!
    const partner = props.satellites.length > 1
      ? props.satellites[(inspectIndex.value + 1) % props.satellites.length]
      : undefined
    const { R, V, H } = computeLvlhBasis(inspected, partner)
    // Scale LVLH triad cleanly to close-up satellite framing so arrows + labels stay readable in inspect mode.
    const axisLen = Math.max(3.5, inspectBaseRange(inspected.model) * 0.42)
    const frameShow = overlays.frame
    const axesDefs: [string, Cesium.Cartesian3, string, string][] = [
      ['lvlh-r', R, '#56dcff', '+R 径向'],
      ['lvlh-v', V, '#ffc96b', '+V 沿轨'],
      ['lvlh-h', H, '#b1adff', '+H 法向'],
    ]
    for (const [key, dir, hex, text] of axesDefs) {
      const col = Cesium.Color.fromCssColorString(hex)
      const tip = Cesium.Cartesian3.add(inspected.position, Cesium.Cartesian3.multiplyByScalar(dir, axisLen, new Cesium.Cartesian3()), new Cesium.Cartesian3())
      setArrow(key, inspected.position, tip, 2.2, col.withAlpha(0.90), frameShow)
      setLabel(key + '-lbl', tip, text, col, frameShow, true)
    }
    for (const extraKey of ['los-line', 'los-lbl', 'hold-deviation', 'hold-lbl', 'hold-beacon']) {
      const ent = overlayEntities.get(extraKey)
      if (ent) ent.show = false
    }
    return
  }
  if (!isProximity.value || props.satellites.length < 2) {
    hideOverlays()
    return
  }
  const chaser = props.satellites[0]!
  const target = props.satellites[1]!
  const { R, V, H } = computeLvlhBasis(target, chaser)
  const delta = Cesium.Cartesian3.subtract(chaser.position, target.position, new Cesium.Cartesian3())
  const dist = Math.max(1, Cesium.Cartesian3.magnitude(delta))

  // 1) Target-centered LVLH Reference Frame Triad (+R / +V / +H)
  const axisLen = Math.max(300, dist * 0.42)
  const frameShow = overlays.frame
  const axesDefs: [string, Cesium.Cartesian3, string, string][] = [
    ['lvlh-r', R, '#56dcff', '+R 径向'],
    ['lvlh-v', V, '#ffc96b', '+V 沿轨'],
    ['lvlh-h', H, '#b1adff', '+H 法向'],
  ]
  for (const [key, dir, hex, text] of axesDefs) {
    const col = Cesium.Color.fromCssColorString(hex)
    const tip = Cesium.Cartesian3.add(target.position, Cesium.Cartesian3.multiplyByScalar(dir, axisLen, new Cesium.Cartesian3()), new Cesium.Cartesian3())
    setArrow(key, target.position, tip, 2.2, col.withAlpha(0.86), frameShow)
    setLabel(key + '-lbl', tip, text, col, frameShow, true)
  }

  // 2) Crisp Line-of-Sight Vector + Midpoint Range Badge (no dark box, no glow strobe)
  const losCol = Cesium.Color.fromCssColorString('#50f7c7')
  const mid = Cesium.Cartesian3.midpoint(target.position, chaser.position, new Cesium.Cartesian3())
  setPolyline('los-line', [target.position, chaser.position], 1.8, losCol.withAlpha(0.80), true)
  setLabel('los-lbl', mid, `LOS ${formatRange(dist)}`, losCol, true, false, 'bold 12px monospace')

  // 3) Optional rendezvous nominal hold-point beacon & drift deviation vector
  const showHold = Boolean(props.holdPoint && (props.driftError ?? 0) > 18)
  if (props.holdPoint) {
    const amberCol = Cesium.Color.fromCssColorString('#ff9f43')
    const emeraldCol = Cesium.Color.fromCssColorString('#34d399')
    setPolyline('hold-deviation', [chaser.position, props.holdPoint], 1.6, amberCol.withAlpha(0.78), showHold)
    setLabel('hold-lbl', props.holdPoint, `◎ 标称抵近位 (偏差 ${Math.round(props.driftError ?? 0)} m)`, emeraldCol, showHold, false, 'bold 12px "Microsoft YaHei", sans-serif')
    let beacon = overlayEntities.get('hold-beacon')
    let posProp = overlayPositions.get('hold-beacon')
    if (!posProp) {
      posProp = new Cesium.ConstantPositionProperty(Cesium.Cartesian3.clone(props.holdPoint))
      overlayPositions.set('hold-beacon', posProp)
    } else {
      posProp.setValue(props.holdPoint)
    }
    if (!beacon) {
      beacon = viewer.entities.add({
        show: showHold,
        position: posProp,
        point: {
          pixelSize: 12,
          color: emeraldCol.withAlpha(0.88),
          outlineColor: Cesium.Color.WHITE,
          outlineWidth: 2,
          disableDepthTestDistance: Number.POSITIVE_INFINITY,
        },
      })
      overlayEntities.set('hold-beacon', beacon)
    } else {
      beacon.show = showHold
    }
  } else {
    const dev = overlayEntities.get('hold-deviation')
    const lbl = overlayEntities.get('hold-lbl')
    const bcn = overlayEntities.get('hold-beacon')
    if (dev) dev.show = false
    if (lbl) lbl.show = false
    if (bcn) bcn.show = false
  }
}

function updateLighting() {
  if (!viewer) return
  const dir = Cesium.Cartesian3.normalize(Cesium.Cartesian3.negate(viewer.camera.directionWC, new Cesium.Cartesian3()), new Cesium.Cartesian3())
  const right = Cesium.Cartesian3.normalize(viewer.camera.rightWC, new Cesium.Cartesian3())
  const up = Cesium.Cartesian3.normalize(viewer.camera.upWC, new Cesium.Cartesian3())
  const sunFrom = new Cesium.Cartesian3()
  Cesium.Cartesian3.add(dir, Cesium.Cartesian3.multiplyByScalar(right, 0.78, new Cesium.Cartesian3()), sunFrom)
  Cesium.Cartesian3.add(sunFrom, Cesium.Cartesian3.multiplyByScalar(up, 0.50, new Cesium.Cartesian3()), sunFrom)
  const lightDir = Cesium.Cartesian3.negate(Cesium.Cartesian3.normalize(sunFrom, sunFrom), new Cesium.Cartesian3())
  if (viewer.scene.light instanceof Cesium.DirectionalLight) {
    if (Cesium.Cartesian3.distanceSquared(lightDir, lastLightDir) > 1e-4) {
      viewer.scene.light.direction = lightDir
      Cesium.Cartesian3.clone(lightDir, lastLightDir)
    }
    if (Math.abs(viewer.scene.light.intensity - 2.35) > 0.01) {
      viewer.scene.light.intensity = 2.35
    }
  } else {
    viewer.scene.light = new Cesium.DirectionalLight({
      direction: lightDir,
      color: new Cesium.Color(1.0, 0.985, 0.96, 1.0),
      intensity: 2.35,
    })
    Cesium.Cartesian3.clone(lightDir, lastLightDir)
  }
}

function update() {
  if (!viewer) return
  const visible = new Set(props.satellites.map(item => item.id))
  for (const [id, state] of states) {
    if (!visible.has(id)) {
      viewer.entities.remove(state.entity)
      viewer.entities.remove(state.trailEntity)
      states.delete(id)
    }
  }

  const chaser = props.satellites[0]
  const target = props.satellites[1]
  const palette = ['#65dcff', '#ffc775', '#a09dff', '#63f2bb']

  props.satellites.forEach((item, index) => {
    // Compute realistic orbital/rendezvous attitude orientation!
    let orient: Cesium.Quaternion
    if (isProximity.value && chaser && target) {
      const { R: targetR, V: orbitV } = computeLvlhBasis(target, chaser)
      if (index === 0) {
        // Point chaser docking collar / arm toward target only when trailing behind (+V pursuit) so main exhaust always shoots backward (-V).
        const toTarget = Cesium.Cartesian3.subtract(target.position, chaser.position, new Cesium.Cartesian3())
        const radialUp = Cesium.Cartesian3.normalize(chaser.position, new Cesium.Cartesian3())
        const pursuingForward = Cesium.Cartesian3.dot(toTarget, orbitV) >= 0
        const fwd = pursuingForward && Cesium.Cartesian3.magnitudeSquared(toTarget) > 1e-4
          ? Cesium.Cartesian3.normalize(toTarget, new Cesium.Cartesian3())
          : orbitV
        const upHint = Math.abs(Cesium.Cartesian3.dot(fwd, radialUp)) > 0.96
          ? orbitV
          : radialUp
        orient = orientationFromForwardUp(fwd, upHint)
      } else {
        // Target holds LVLH nadir/along-track attitude (+X along +V, -X main exhaust toward -V)
        orient = orientationFromForwardUp(orbitV, targetR)
      }
    } else {
      const { R, V } = computeLvlhBasis(item)
      orient = orientationFromForwardUp(V, R)
    }
    const delta = item.attitudeDelta
    if (delta && (delta.roll || delta.pitch || delta.yaw)) {
      const localDelta = Cesium.Quaternion.fromHeadingPitchRoll(new Cesium.HeadingPitchRoll(
        Cesium.Math.toRadians(delta.yaw || 0),
        Cesium.Math.toRadians(delta.pitch || 0),
        Cesium.Math.toRadians(delta.roll || 0),
      ))
      orient = Cesium.Quaternion.multiply(orient, localDelta, new Cesium.Quaternion())
    }
    const prevState = states.get(item.id)
    if (prevState) {
      const prevQ = prevState.orientation.getValue(viewer!.clock.currentTime)
      if (prevQ && Cesium.Quaternion.dot(prevQ, orient) < 0) {
        Cesium.Quaternion.negate(orient, orient)
      }
    }

    const color = Cesium.Color.fromCssColorString(palette[index % palette.length]!)
    const rolePrefix = isProximity.value ? (index === 0 ? '追赶星 · ' : '目标星 · ') : ''
    const displayText = rolePrefix + item.name
    const sig = modelVisualSignature(item.model)
    const state = states.get(item.id)
    if (state) {
      state.position.setValue(item.position)
      state.orientation.setValue(orient)
      if (state.modelSig !== sig) {
        state.entity.model = satelliteModelGraphics(item.model, 64)
        state.model = item.model
        state.modelSig = sig
      } else if (state.model !== item.model) {
        state.model = item.model
      }
      if (state.entity.name !== displayText) {
        state.entity.name = displayText
        state.entity.label!.text = new Cesium.ConstantProperty(displayText)
      }
      if (!state.trail.length || Cesium.Cartesian3.distance(item.position, state.trail.at(-1)!) > 200) {
        state.trail.push(Cesium.Cartesian3.clone(item.position))
        if (state.trail.length > 90) state.trail.shift()
      }
      state.trailEntity.show = overlays.trails
    } else {
      const position = new Cesium.ConstantPositionProperty(item.position)
      const orientation = new Cesium.ConstantProperty(orient)
      const entity = viewer!.entities.add({
        id: item.id, name: displayText, position, orientation,
        model: satelliteModelGraphics(item.model, 64),
        label: {
          text: displayText, font: 'bold 12px "Microsoft YaHei", sans-serif',
          fillColor: index === 0 ? Cesium.Color.LIGHTCYAN : Cesium.Color.WHEAT,
          style: Cesium.LabelStyle.FILL_AND_OUTLINE,
          outlineColor: Cesium.Color.BLACK, outlineWidth: 3,
          showBackground: false,
          pixelOffset: new Cesium.Cartesian2(0, -40), verticalOrigin: Cesium.VerticalOrigin.BOTTOM,
          disableDepthTestDistance: Number.POSITIVE_INFINITY,
        },
      })
      const trail = [Cesium.Cartesian3.clone(item.position)]
      const trailEntity = viewer!.entities.add({
        show: overlays.trails,
        polyline: {
          positions: new Cesium.CallbackProperty(() => trail, false),
          arcType: Cesium.ArcType.NONE,
          width: index === 0 ? 1.5 : 1.2,
          material: new Cesium.ColorMaterialProperty(color.withAlpha(0.45)),
        },
      })
      states.set(item.id, { entity, position, orientation, model: item.model, modelSig: sig, trail, trailEntity })
    }
  })

  if (props.satellites.length) {
    const positions = props.satellites.map(item => item.position)
    const bounds = Cesium.BoundingSphere.fromPoints(positions)
    Cesium.Cartesian3.clone(bounds.center, groupCenter)
    if (Cesium.Cartesian3.magnitude(groupCenter) < 1) Cesium.Cartesian3.clone(positions[0]!, groupCenter)
    const range = Math.max(550, bounds.radius * 3.8)
    if (cameraMode.value === 'group' && nominalRange) {
      Cesium.Cartesian3.multiplyByScalar(viewer.camera.position, range / nominalRange, cameraOffset)
      viewer.camera.lookAt(groupCenter, cameraOffset)
      nominalRange = range
    } else if (cameraMode.value === 'chaser' && chaser && target) {
      positionChaseCamera(chaser.position, target.position, false)
    } else if (cameraMode.value === 'target' && chaser && target) {
      positionChaseCamera(target.position, chaser.position, true)
    } else if (cameraMode.value === 'inspect') {
      const sat = props.satellites[inspectIndex.value % props.satellites.length]
      if (sat) {
        // Keep the camera smoothly locked in the moving satellite's local ENU frame while preserving user orbit/zoom!
        Cesium.Cartesian3.clone(viewer.camera.position, cameraOffset)
        const baseRange = inspectBaseRange(sat.model)
        const mag = Cesium.Cartesian3.magnitude(cameraOffset)
        if (!Number.isFinite(mag) || mag < baseRange * 0.2 || mag > baseRange * 25) {
          viewer.camera.lookAt(sat.position, new Cesium.HeadingPitchRange(-0.88, -0.28, baseRange))
        } else {
          viewer.camera.lookAt(sat.position, cameraOffset)
        }
      }
    }
  }
  syncLabelVisibility()
  updateOverlays()
  updateLighting()
  viewer.scene.requestRender()
}

function positionChaseCamera(fromPos: Cesium.Cartesian3, lookAtPos: Cesium.Cartesian3, fromTargetSide: boolean) {
  if (!viewer) return
  viewer.camera.lookAtTransform(Cesium.Matrix4.IDENTITY)
  const dir = Cesium.Cartesian3.normalize(Cesium.Cartesian3.subtract(lookAtPos, fromPos, new Cesium.Cartesian3()), new Cesium.Cartesian3())
  const radial = Cesium.Cartesian3.normalize(fromPos, new Cesium.Cartesian3())
  const dist = Math.max(100, Cesium.Cartesian3.distance(fromPos, lookAtPos))
  // Over-the-shoulder distance scales naturally with separation so foreground model + target frame cleanly
  const backDist = Math.max(200, Math.min(dist * 0.42, fromTargetSide ? dist * 0.36 : dist * 0.42))
  const right = Cesium.Cartesian3.normalize(Cesium.Cartesian3.cross(dir, radial, new Cesium.Cartesian3()), new Cesium.Cartesian3())
  const eye = Cesium.Cartesian3.clone(fromPos, new Cesium.Cartesian3())
  Cesium.Cartesian3.subtract(eye, Cesium.Cartesian3.multiplyByScalar(dir, backDist, new Cesium.Cartesian3()), eye)
  Cesium.Cartesian3.add(eye, Cesium.Cartesian3.multiplyByScalar(radial, backDist * 0.34, new Cesium.Cartesian3()), eye)
  Cesium.Cartesian3.add(eye, Cesium.Cartesian3.multiplyByScalar(right, backDist * (fromTargetSide ? -0.22 : 0.22), new Cesium.Cartesian3()), eye)
  const viewDir = Cesium.Cartesian3.normalize(Cesium.Cartesian3.subtract(lookAtPos, eye, new Cesium.Cartesian3()), new Cesium.Cartesian3())
  viewer.camera.setView({ destination: eye, orientation: { direction: viewDir, up: radial } })
}

function syncLabelVisibility() {
  if (!props.satellites.length) return
  const inspectedId = cameraMode.value === 'inspect'
    ? props.satellites[inspectIndex.value % props.satellites.length]?.id
    : undefined
  for (const [id, state] of states) {
    if (state.entity.label) {
      state.entity.label.show = new Cesium.ConstantProperty(id !== inspectedId)
    }
    state.trailEntity.show = overlays.trails
  }
  for (const ent of orbitEntities.values()) {
    ent.show = overlays.orbit && cameraMode.value !== 'inspect'
  }
}

function focusGroup() {
  if (!viewer || !props.satellites.length) return
  viewer.trackedEntity = undefined
  nominalRange = Math.max(550, Cesium.BoundingSphere.fromPoints(props.satellites.map(item => item.position)).radius * 3.8)
  cameraMode.value = 'group'
  syncLabelVisibility()
  updateOverlays()
  viewer.camera.lookAt(groupCenter, new Cesium.HeadingPitchRange(-0.52, -0.44, nominalRange))
  updateLighting()
  viewer.scene.requestRender()
}

function focusChaser() {
  if (!viewer || props.satellites.length < 2) return
  viewer.trackedEntity = undefined
  cameraMode.value = 'chaser'
  syncLabelVisibility()
  updateOverlays()
  positionChaseCamera(props.satellites[0]!.position, props.satellites[1]!.position, false)
  updateLighting()
  viewer.scene.requestRender()
}

function focusTarget() {
  if (!viewer || props.satellites.length < 2) return
  viewer.trackedEntity = undefined
  cameraMode.value = 'target'
  syncLabelVisibility()
  updateOverlays()
  positionChaseCamera(props.satellites[1]!.position, props.satellites[0]!.position, true)
  updateLighting()
  viewer.scene.requestRender()
}

function inspectClose() {
  if (!viewer || !props.satellites.length) return
  // If already inspecting in a multi-satellite view, clicking again cycles to the next satellite.
  if (cameraMode.value === 'inspect' && props.satellites.length > 1) {
    inspectIndex.value = (inspectIndex.value + 1) % props.satellites.length
  } else {
    inspectIndex.value = 0
  }
  const targetSat = props.satellites[inspectIndex.value % props.satellites.length]
  if (!targetSat) return
  viewer.trackedEntity = undefined
  cameraMode.value = 'inspect'
  syncLabelVisibility()
  updateOverlays()
  const dist = inspectBaseRange(targetSat.model)
  viewer.camera.lookAt(targetSat.position, new Cesium.HeadingPitchRange(-0.88, -0.28, dist))
  updateLighting()
  viewer.scene.requestRender()
}

function globeView() {
  if (!viewer) return
  cameraMode.value = 'free'
  syncLabelVisibility()
  viewer.trackedEntity = undefined
  viewer.camera.lookAtTransform(Cesium.Matrix4.IDENTITY)
  if (!props.satellites.length) {
    viewer.camera.setView({
      destination: Cesium.Cartesian3.fromDegrees(116.0, 39.0, 18_000_000),
      orientation: { heading: 0, pitch: -Math.PI / 2, roll: 0 },
    })
    viewer.scene.requestRender()
    return
  }
  const upward = Cesium.Cartesian3.normalize(groupCenter, new Cesium.Cartesian3())
  const destination = Cesium.Cartesian3.multiplyByScalar(upward, 22_000_000, new Cesium.Cartesian3())
  const direction = Cesium.Cartesian3.negate(upward, new Cesium.Cartesian3())
  const vertical = Math.abs(direction.z) > 0.98 ? Cesium.Cartesian3.UNIT_Y : Cesium.Cartesian3.UNIT_Z
  const right = Cesium.Cartesian3.cross(direction, vertical, new Cesium.Cartesian3())
  const up = Cesium.Cartesian3.normalize(Cesium.Cartesian3.cross(right, direction, new Cesium.Cartesian3()), new Cesium.Cartesian3())
  viewer.camera.setView({ destination, orientation: { direction, up } })
  viewer.scene.requestRender()
}

function toggleOverlay(key: keyof typeof overlays) {
  overlays[key] = !overlays[key]
  for (const state of states.values()) state.trailEntity.show = overlays.trails
  for (const ent of orbitEntities.values()) ent.show = overlays.orbit && cameraMode.value !== 'inspect'
  updateOverlays()
  viewer?.scene.requestRender()
}

const snapCanvas = document.createElement('canvas')
snapCanvas.width = 640
snapCanvas.height = 360

function captureFrame(): HTMLCanvasElement | null {
  if (!viewer || viewer.isDestroyed()) return null
  viewer.scene.render()
  return viewer.canvas
}

/**
 * Render an authentic real-time 3D camera frame mounted on `fromId` looking directly at `toId`,
 * without disturbing the user's visible main viewport (everything saves & restores synchronously).
 */
function captureSatelliteCamera(fromId: string, toId: string, fovDeg = 12): HTMLCanvasElement | null {
  if (!viewer || viewer.isDestroyed()) return null
  const fromState = states.get(fromId)
  const toState = states.get(toId)
  if (!fromState || !toState) return null

  const frustum = viewer.camera.frustum
  if (!(frustum instanceof Cesium.PerspectiveFrustum)) return null

  const now = viewer.clock.currentTime
  const fromPos = fromState.position.getValue(now)
  const toPos = toState.position.getValue(now)
  if (!fromPos || !toPos) return null

  const delta = Cesium.Cartesian3.subtract(toPos, fromPos, new Cesium.Cartesian3())
  const dist = Cesium.Cartesian3.magnitude(delta)
  if (!Number.isFinite(dist) || dist < 1) return null

  const dir = Cesium.Cartesian3.normalize(delta, new Cesium.Cartesian3())
  const radial = Cesium.Cartesian3.normalize(fromPos, new Cesium.Cartesian3())
  // Ensure upHint is not collinear with viewing direction
  const upHint = Math.abs(Cesium.Cartesian3.dot(dir, radial)) > 0.96
    ? Cesium.Cartesian3.UNIT_Z
    : radial
  const eye = Cesium.Cartesian3.add(
    fromPos,
    Cesium.Cartesian3.multiplyByScalar(dir, Math.min(4.0, dist * 0.08), new Cesium.Cartesian3()),
    new Cesium.Cartesian3(),
  )

  // Save exact camera state & temporary visibility flags
  const savedTransform = Cesium.Matrix4.clone(viewer.camera.transform)
  const savedPos = Cesium.Cartesian3.clone(viewer.camera.position)
  const savedDir = Cesium.Cartesian3.clone(viewer.camera.direction)
  const savedUp = Cesium.Cartesian3.clone(viewer.camera.up)
  const savedRight = Cesium.Cartesian3.clone(viewer.camera.right)
  const savedFov = frustum.fov

  const savedFromShow = fromState.entity.show
  const savedFromTrail = fromState.trailEntity.show
  const savedToTrail = toState.trailEntity.show
  const savedToLabelShow = toState.entity.label?.show
  const savedOverlays = new Map<string, boolean>()
  for (const [k, ent] of overlayEntities) {
    savedOverlays.set(k, ent.show)
    ent.show = false
  }
  const savedOrbits = new Map<string, boolean>()
  for (const [k, ent] of orbitEntities) {
    savedOrbits.set(k, ent.show)
    ent.show = false
  }

  try {
    fromState.entity.show = false
    fromState.trailEntity.show = false
    toState.trailEntity.show = false
    if (toState.entity.label) toState.entity.label.show = new Cesium.ConstantProperty(false)

    viewer.camera.lookAtTransform(Cesium.Matrix4.IDENTITY)
    frustum.fov = Cesium.Math.toRadians(Cesium.Math.clamp(fovDeg, 2, 65))
    viewer.camera.setView({
      destination: eye,
      orientation: { direction: dir, up: upHint },
    })
    viewer.dataSourceDisplay.update(now)
    updateLighting()
    viewer.scene.render()

    const ctx = snapCanvas.getContext('2d')
    const src = viewer.canvas
    if (!ctx || src.width === 0 || src.height === 0) return null
    const srcRatio = src.width / src.height
    const dstRatio = snapCanvas.width / snapCanvas.height
    let sx = 0, sy = 0, sw = src.width, sh = src.height
    if (srcRatio > dstRatio) {
      sw = src.height * dstRatio
      sx = (src.width - sw) / 2
    } else {
      sh = src.width / dstRatio
      sy = (src.height - sh) / 2
    }
    ctx.drawImage(src, sx, sy, sw, sh, 0, 0, snapCanvas.width, snapCanvas.height)
    return snapCanvas
  } finally {
    // Restore visibility, frustum, exact camera frame, and re-render main viewport synchronously
    fromState.entity.show = savedFromShow
    fromState.trailEntity.show = savedFromTrail
    toState.trailEntity.show = savedToTrail
    if (toState.entity.label && savedToLabelShow !== undefined) {
      toState.entity.label.show = savedToLabelShow
    }
    for (const [k, show] of savedOverlays) {
      const ent = overlayEntities.get(k)
      if (ent) ent.show = show
    }
    for (const [k, show] of savedOrbits) {
      const ent = orbitEntities.get(k)
      if (ent) ent.show = show
    }
    frustum.fov = savedFov
    viewer.camera.lookAtTransform(savedTransform)
    Cesium.Cartesian3.clone(savedPos, viewer.camera.position)
    Cesium.Cartesian3.clone(savedDir, viewer.camera.direction)
    Cesium.Cartesian3.clone(savedUp, viewer.camera.up)
    Cesium.Cartesian3.clone(savedRight, viewer.camera.right)
    viewer.dataSourceDisplay.update(now)
    updateLighting()
    viewer.scene.render()
  }
}

defineExpose({ focusGroup, focusChaser, focusTarget, inspectClose, globeView, captureFrame, captureSatelliteCamera })

watch(() => props.satellites.map(item => item.id).join('|'), () => {
  for (const s of states.values()) s.trail.length = 0
  lastDistSample = undefined
})
watch(() => props.orbitLines, () => {
  syncOrbitLines()
  viewer?.scene.requestRender()
}, { deep: false })
watch(() => [props.satellites, props.reading, props.proximityMode, props.holdPoint, props.driftError], () => {
  const prevCount = states.size
  update()
  if (props.satellites.length && props.satellites.length !== prevCount) focusGroup()
})

onMounted(() => {
  if (!surface.value) return
  try {
    viewer = createLocalEarthViewer(surface.value, {
      animation: false, timeline: false, baseLayerPicker: false, geocoder: false,
      sceneModePicker: false, navigationHelpButton: false, fullscreenButton: false,
      selectionIndicator: false, infoBox: false, homeButton: false,
      requestRenderMode: true, maximumRenderTimeChange: Infinity,
      contextOptions: { webgl: { preserveDrawingBuffer: true, antialias: true } },
    })
    viewer.cesiumWidget.creditContainer.style.display = 'none'
    viewer.scene.screenSpaceCameraController.minimumZoomDistance = 3
    viewer.scene.preRender.addEventListener(updateLighting)
    // Release world-space chase camera modes when user drags manually; keep ENU-locked 'group' & 'inspect' orbiting smoothly!
    viewer.canvas.addEventListener('pointerdown', () => {
      if (cameraMode.value === 'chaser' || cameraMode.value === 'target') cameraMode.value = 'free'
    })
    syncOrbitLines()
    update()
    if (props.satellites.length) focusGroup()
    thrusterTimer = window.setInterval(tickStageThrusters, 50)
    resize = new ResizeObserver(() => {
      viewer?.resize()
      viewer?.scene.requestRender()
    })
    resize.observe(surface.value)
  } catch (cause) {
    console.error('三维视景初始化失败', cause)
    error.value = '三维视景初始化失败，仍可查看遥测数据。'
  }
})

onBeforeUnmount(() => {
  window.clearInterval(thrusterTimer)
  resize?.disconnect()
  viewer?.destroy()
})
</script>

<style scoped>
.proximity-stage { position: relative; height: 100%; min-height: 360px; background: #040a14; overflow: hidden; }
.proximity-canvas { position: absolute; inset: 0; }
.stage-hud-top {
  position: absolute; left: 10px; right: 10px; top: 10px; display: flex; flex-wrap: wrap;
  justify-content: space-between; align-items: flex-start; gap: 8px; pointer-events: none; z-index: 4;
}
.stage-chips, .stage-cameras { display: flex; flex-wrap: wrap; gap: 5px; pointer-events: auto; }
.stage-hud-top button {
  padding: 5px 10px; border: 1px solid rgba(74, 134, 178, 0.72); border-radius: 4px;
  background: rgba(8, 22, 38, 0.86); color: #d8eeff; font: inherit; font-size: 12px;
  cursor: pointer; backdrop-filter: blur(6px); transition: background 0.15s, border-color 0.15s;
}
.stage-hud-top button:hover { border-color: #70d3f7; color: #effaff; }
.stage-hud-top button[aria-pressed="true"] {
  background: rgba(24, 78, 114, 0.90); border-color: #5cd0f5; color: #effaff;
}
.stage-telemetry-card {
  position: absolute; left: 12px; bottom: 12px; width: min(320px, calc(100% - 24px));
  padding: 10px 12px; border: 1px solid rgba(64, 132, 176, 0.65); border-radius: 6px;
  background: rgba(7, 19, 34, 0.86); backdrop-filter: blur(7px); color: #dceeff; z-index: 4;
  pointer-events: none;
}
.hud-head {
  display: flex; justify-content: space-between; align-items: center; gap: 8px;
  font-size: 12px; font-weight: 700; color: #8ad8f7; letter-spacing: 0.04em;
  border-bottom: 1px solid rgba(56, 108, 146, 0.45); padding-bottom: 5px; margin-bottom: 7px;
}
.hud-phase { padding: 2px 7px; border-radius: 10px; font-size: 11px; font-weight: 600; }
.hud-phase.far { background: rgba(54, 116, 162, 0.4); color: #9cd9ff; }
.hud-phase.mid { background: rgba(212, 152, 52, 0.35); color: #ffd485; }
.hud-phase.near { background: rgba(24, 168, 128, 0.38); color: #7ef7cc; }
.hud-phase.final { background: rgba(220, 78, 86, 0.45); color: #ffb3b7; }
.hud-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 6px 12px; }
.hud-grid > div { display: flex; flex-direction: column; gap: 2px; }
.hud-grid .hud-span { grid-column: 1 / -1; margin-top: 2px; padding-top: 5px; border-top: 1px dashed rgba(62, 112, 148, 0.38); }
.hud-grid label { font-size: 11px; color: #8eb2cc; }
.hud-grid strong { font-size: 13px; font-variant-numeric: tabular-nums; color: #ebf7ff; }
.hud-grid strong.mono { font-family: Consolas, monospace; font-size: 12px; }
.hud-grid em { font-style: normal; }
.stage-legend {
  position: absolute; right: 12px; bottom: 12px; display: flex; flex-wrap: wrap; gap: 10px;
  padding: 6px 10px; border-radius: 4px; background: rgba(7, 19, 34, 0.80);
  border: 1px solid rgba(56, 108, 146, 0.48); font-size: 12px; color: #b5d3e8;
  backdrop-filter: blur(5px); pointer-events: none; z-index: 4;
}
.stage-legend span { display: inline-flex; align-items: center; gap: 5px; }
.stage-legend i { width: 9px; height: 3px; border-radius: 2px; display: inline-block; }
.proximity-status { position: absolute; inset: auto 12px 10px; padding: 6px 8px; background: #0d2034; color: #c4e3f6; z-index: 5; }
@media (max-width: 720px) {
  .stage-legend { display: none; }
}
</style>
