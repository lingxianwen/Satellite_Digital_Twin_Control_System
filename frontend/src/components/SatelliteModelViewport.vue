<template>
  <div class="satellite-model-viewport" :class="{ compact, firing: anyThrusterActive }" aria-label="卫星三维预览">
    <div class="viewport-backdrop" :class="{ firing: anyThrusterActive, mainBurn: liveThrusters.main }" aria-hidden="true"></div>
    <div ref="surface" class="model-canvas"></div>

    <div v-if="!error && !compact" class="viewport-toolbar">
      <div class="viewport-group" role="group" aria-label="视角预设">
        <button data-action="secondary" data-size="compact" type="button" @click="setPreset(-1.15, -0.28, true)">重置</button>
        <button data-action="secondary" data-size="compact" type="button" @click="setPreset(-Math.PI / 2, -0.08)">正面</button>
        <button data-action="secondary" data-size="compact" type="button" @click="setPreset(0, -0.10)">侧面</button>
        <button data-action="secondary" data-size="compact" type="button" @click="setPreset(-1.57, -1.42)">俯视</button>
        <button data-action="secondary" data-size="compact" type="button" @click="setPreset(0.85, -0.24)">尾部推进</button>
        <button data-action="secondary" data-size="compact" type="button" title="放大模型" aria-label="放大三维模型" @click="zoomBy(0.78)">＋</button>
        <button data-action="secondary" data-size="compact" type="button" title="缩小模型" aria-label="缩小三维模型" @click="zoomBy(1.28)">－</button>
      </div>
      <div class="viewport-group" role="group" aria-label="显示与子系统控制">
        <button data-action="tab" data-size="compact" type="button" :aria-pressed="showAxes" @click="toggleAxes">坐标轴</button>
        <button data-action="tab" data-size="compact" type="button" :aria-pressed="autoRotate" @click="toggleAutoRotate">自动旋转</button>
        <button v-if="model.articulated" data-action="tab" data-size="compact" type="button" :aria-pressed="cutaway" @click="toggleCutaway">内部透视</button>
        <button v-if="model.articulated" data-action="tab" data-size="compact" type="button" :aria-pressed="maneuverDemo" @click="toggleManeuverDemo">转向点火</button>
        <button v-if="model.hasArm" data-action="tab" data-size="compact" type="button" :aria-pressed="armDemo" @click="toggleArmDemo">机械臂演示</button>
      </div>
    </div>

    <button
      v-if="!error && compact"
      data-action="quiet"
      data-size="compact"
      type="button"
      class="compact-reset"
      title="重置视角"
      aria-label="重置三维视角"
      @click="setPreset(-1.15, -0.28, true)"
    >重置</button>

    <!-- 内部系统实时信息面板（开启内部透视或点火演练时展示） -->
    <aside v-if="!error && !compact && model.articulated && (cutaway || anyThrusterActive)" class="internal-hud" aria-label="内部子系统状态">
      <div class="internal-hud-head">
        <strong>内部子系统与推进联动</strong>
        <span :class="['ignition-pill', { firing: anyThrusterActive }]">{{ ignitionLabel }}</span>
      </div>
      <div class="internal-hud-grid">
        <div><span>燃烧室压强 / 温度</span><strong>{{ chamberStats }}</strong></div>
        <div><span>推进剂贮箱</span><strong>{{ tankPressure }} MPa · 74.2%</strong></div>
        <div><span>反作用飞轮</span><strong>{{ wheelRpm }} RPM</strong></div>
        <div><span>星务 / 电源</span><strong>28.1 V · SOC 84%</strong></div>
        <div v-if="model.hasArm" class="hud-span">
          <span>6-DOF 机械臂</span>
          <strong>肩 {{ Math.round(liveArm.shoulderPitch) }}° / 肘 {{ Math.round(liveArm.elbowPitch) }}° / 爪 {{ Math.round(liveArm.gripper) }}°</strong>
        </div>
      </div>
    </aside>

    <div v-if="!error && !compact" class="viewport-legend" aria-hidden="true">
      <span><i style="background:#56dcff"></i>+X 载荷/对接面</span>
      <span><i style="background:#ffbe5c"></i>+Y 太阳翼轴</span>
      <span><i style="background:#a39bff"></i>+Z 天顶面</span>
      <span v-if="cutaway || anyThrusterActive"><i style="background:#ff8a2b"></i>燃烧室/马赫环等离子体</span>
    </div>
    <p v-else-if="error" class="model-error" role="status">{{ error }}</p>
  </div>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import * as Cesium from 'cesium'
import { buildNodeTransformations, satelliteModelGraphics } from '../simulation/satelliteModelGraphics'
import { ThrusterVfxController } from '../simulation/thrusterVfx'
import type { SatelliteModel } from '../simulation/satelliteModels'
import { ARM_PRESETS, DEFAULT_ARM_POSE, IDLE_THRUSTERS } from '../simulation/digitalTwinBus'
import type { RoboticArmPose, ThrusterState } from '../simulation/digitalTwinBus'

const props = withDefaults(defineProps<{
  model: SatelliteModel
  attitude?: { roll: number; pitch: number; yaw: number }
  compact?: boolean
  autoRotateDefault?: boolean
  cutawayProp?: boolean
  thrustersProp?: ThrusterState
  armPoseProp?: RoboticArmPose
}>(), {
  compact: false,
  autoRotateDefault: true,
})

const emit = defineEmits<{
  'update:cutaway': [value: boolean]
}>()

const surface = ref<HTMLElement>()
const error = ref('')
const showAxes = ref(!props.compact)
const autoRotate = ref(props.autoRotateDefault)
const cutaway = ref(Boolean(props.cutawayProp ?? props.model.appearance.cutaway))
const maneuverDemo = ref(false)
const armDemo = ref(false)

const liveThrusters = reactive<ThrusterState>({
  ...IDLE_THRUSTERS,
  ...(props.model.appearance.thrusters || {}),
  ...(props.thrustersProp || {}),
})
const liveThrottles = reactive({
  main: liveThrusters.main ? 1 : 0,
  yawPos: liveThrusters.yawPos ? 1 : 0,
  yawNeg: liveThrusters.yawNeg ? 1 : 0,
  pitchPos: liveThrusters.pitchPos ? 1 : 0,
  pitchNeg: liveThrusters.pitchNeg ? 1 : 0,
})
let particleCooldownSec = 0
const liveArm = reactive<RoboticArmPose>({
  ...DEFAULT_ARM_POSE,
  ...(props.model.appearance.armPose || {}),
  ...(props.armPoseProp || {}),
})
const targetArm = reactive<RoboticArmPose>({ ...liveArm })
const demoAttitude = reactive({ roll: 0, pitch: 0, yaw: 0 })

const center = Cesium.Cartesian3.fromDegrees(0, 0)
const enuFrame = Cesium.Transforms.eastNorthUpToFixedFrame(center)
const invEnuFrame = Cesium.Matrix4.inverse(enuFrame, new Cesium.Matrix4())
const lastLightDir = new Cesium.Cartesian3()

let viewer: Cesium.Viewer | undefined
let entity: Cesium.Entity | undefined
let vfx: ThrusterVfxController | undefined
let guideEntities: Cesium.Entity[] = []
let resizeObserver: ResizeObserver | undefined
let rafId: number | undefined
let lastFrameMs = 0
let fitRequest = 0
let fitted = false
let userDragging = false
let currentHeading = -1.15
let currentPitch = -0.28
let currentRange = 6.5
let baseRange = 6.5
let minRange = 1.2
let maxRange = 28
let wheelSpinRad = 0
let animClockSec = 0
let maneuverClockSec = 0

const anyThrusterActive = computed(() =>
  liveThrusters.main || liveThrusters.yawPos || liveThrusters.yawNeg || liveThrusters.pitchPos || liveThrusters.pitchNeg,
)
const ignitionLabel = computed(() => {
  const active: string[] = []
  if (liveThrusters.main) active.push('主推变轨点火')
  if (liveThrusters.yawPos) active.push('右偏航 RCS')
  if (liveThrusters.yawNeg) active.push('左偏航 RCS')
  if (liveThrusters.pitchPos) active.push('抬头 RCS')
  if (liveThrusters.pitchNeg) active.push('低头 RCS')
  return active.length ? `🔥 ${active.join(' + ')}` : '推进待机'
})
const chamberStats = computed(() => {
  if (liveThrusters.main) return '1.86 MPa · 2,840 K'
  if (anyThrusterActive.value) return '0.94 MPa · 1,180 K'
  return '0.00 MPa · 296 K'
})
const tankPressure = computed(() => (liveThrusters.main ? '2.64' : anyThrusterActive.value ? '2.69' : '2.74'))
const wheelRpm = computed(() => (anyThrusterActive.value ? '5,420' : '3,180'))

function localPoint(x: number, y: number, z: number) {
  return Cesium.Matrix4.multiplyByPoint(enuFrame, new Cesium.Cartesian3(x, y, z), new Cesium.Cartesian3())
}

function orientation() {
  const { roll = 0, pitch = 0, yaw = 0 } = props.attitude || {}
  return Cesium.Transforms.headingPitchRollQuaternion(center, new Cesium.HeadingPitchRoll(
    Cesium.Math.toRadians(yaw + demoAttitude.yaw),
    Cesium.Math.toRadians(pitch + demoAttitude.pitch),
    Cesium.Math.toRadians(roll + demoAttitude.roll),
  ))
}

function clearGuides() {
  if (!viewer) return
  for (const g of guideEntities) viewer.entities.remove(g)
  guideEntities = []
}

function buildGuides(radius = 2.6) {
  if (!viewer) return
  clearGuides()
  if (props.compact) return
  const ringPts = (r: number) => Array.from({ length: 73 }, (_, i) => {
    const a = (i / 72) * Math.PI * 2
    return localPoint(r * Math.cos(a), r * Math.sin(a), -radius * 0.44)
  })
  const makeGuide = (opts: Cesium.Entity.ConstructorOptions) => {
    const e = viewer!.entities.add({ show: showAxes.value, ...opts })
    guideEntities.push(e)
  }
  makeGuide({ polyline: { positions: ringPts(radius * 1.12), width: 1.2, arcType: Cesium.ArcType.NONE, material: new Cesium.ColorMaterialProperty(Cesium.Color.fromCssColorString('#3d7ea8').withAlpha(0.42)) } })
  makeGuide({ polyline: { positions: ringPts(radius * 0.68), width: 1, arcType: Cesium.ArcType.NONE, material: new Cesium.ColorMaterialProperty(Cesium.Color.fromCssColorString('#4a95bf').withAlpha(0.28)) } })
  for (let k = 0; k < 2; k++) {
    const p0 = k === 0 ? localPoint(-radius * 1.15, 0, -radius * 0.44) : localPoint(0, -radius * 1.15, -radius * 0.44)
    const p1 = k === 0 ? localPoint(radius * 1.15, 0, -radius * 0.44) : localPoint(0, radius * 1.15, -radius * 0.44)
    makeGuide({ polyline: { positions: [p0, p1], width: 1, arcType: Cesium.ArcType.NONE, material: new Cesium.ColorMaterialProperty(Cesium.Color.fromCssColorString('#356d91').withAlpha(0.26)) } })
  }
  const axisLen = radius * 0.92
  const axesSpec: { vec: [number, number, number]; color: string; label: string }[] = [
    { vec: [axisLen, 0, 0], color: '#56dcff', label: '+X' },
    { vec: [0, axisLen, 0], color: '#ffbe5c', label: '+Y' },
    { vec: [0, 0, axisLen * 0.85], color: '#a39bff', label: '+Z' },
  ]
  for (const ax of axesSpec) {
    const tip = localPoint(ax.vec[0], ax.vec[1], ax.vec[2])
    const c = Cesium.Color.fromCssColorString(ax.color)
    makeGuide({
      polyline: {
        positions: [center, tip], width: 2.2, arcType: Cesium.ArcType.NONE,
        material: new Cesium.PolylineArrowMaterialProperty(c.withAlpha(0.9)),
      },
    })
    makeGuide({
      position: tip,
      label: {
        text: ax.label, font: 'bold 12px monospace', fillColor: c,
        outlineColor: Cesium.Color.BLACK, outlineWidth: 3, style: Cesium.LabelStyle.FILL_AND_OUTLINE,
        pixelOffset: new Cesium.Cartesian2(0, -8),
      },
    })
  }
}

function updateKeyLight() {
  if (!viewer) return
  const dir = Cesium.Cartesian3.normalize(Cesium.Cartesian3.negate(viewer.camera.directionWC, new Cesium.Cartesian3()), new Cesium.Cartesian3())
  const right = Cesium.Cartesian3.normalize(viewer.camera.rightWC, new Cesium.Cartesian3())
  const up = Cesium.Cartesian3.normalize(viewer.camera.upWC, new Cesium.Cartesian3())
  const sunFrom = new Cesium.Cartesian3()
  Cesium.Cartesian3.add(dir, Cesium.Cartesian3.multiplyByScalar(right, 0.72, new Cesium.Cartesian3()), sunFrom)
  Cesium.Cartesian3.add(sunFrom, Cesium.Cartesian3.multiplyByScalar(up, 0.58, new Cesium.Cartesian3()), sunFrom)
  Cesium.Cartesian3.normalize(sunFrom, sunFrom)
  const lightDir = Cesium.Cartesian3.negate(sunFrom, new Cesium.Cartesian3())

  // Subtle flickering firelight warmth & intensity surge when thrusters are igniting
  const firing = anyThrusterActive.value
  const flicker = firing ? 0.5 + 0.5 * Math.sin(animClockSec * 29.0) * Math.cos(animClockSec * 17.0) : 0
  const targetIntensity = liveThrusters.main ? 2.55 + 0.38 * flicker : firing ? 2.45 + 0.18 * flicker : 2.4
  const lightColor = liveThrusters.main
    ? new Cesium.Color(1.0, 0.93 + 0.04 * flicker, 0.82 + 0.05 * flicker, 1.0)
    : firing
      ? new Cesium.Color(0.96, 0.97, 1.0, 1.0)
      : new Cesium.Color(1.0, 0.985, 0.94, 1.0)

  if (viewer.scene.light instanceof Cesium.DirectionalLight) {
    if (Cesium.Cartesian3.distanceSquared(lightDir, lastLightDir) > 1e-4) {
      viewer.scene.light.direction = lightDir
      Cesium.Cartesian3.clone(lightDir, lastLightDir)
    }
    viewer.scene.light.intensity = targetIntensity
    viewer.scene.light.color = lightColor
  } else {
    viewer.scene.light = new Cesium.DirectionalLight({
      direction: lightDir,
      color: lightColor,
      intensity: targetIntensity,
    })
    Cesium.Cartesian3.clone(lightDir, lastLightDir)
  }
}

function applyLiveArticulation() {
  if (!viewer || !entity?.model) return
  const orient = orientation()
  if (props.model.articulated) {
    const transforms = buildNodeTransformations(props.model, {
      wingAngle: props.model.appearance.wingAngle,
      cutaway: cutaway.value,
      wheelSpinRad,
      pulsePhase: animClockSec,
      thrusters: { ...liveThrusters },
      throttles: { ...liveThrottles },
      armPose: { ...liveArm },
    })
    if (transforms) {
      entity.model.nodeTransformations = new Cesium.PropertyBag(transforms)
    }
    vfx?.update(center, orient, props.model.appearance.scale, liveThrusters, cutaway.value, animClockSec, liveThrottles)
  }
  entity.orientation = new Cesium.ConstantProperty(orient)
  updateKeyLight()
  viewer.scene.requestRender()
}

function syncCameraAnglesFromViewer() {
  if (!viewer || !fitted) return
  const offset = Cesium.Matrix4.equalsEpsilon(viewer.camera.transform, Cesium.Matrix4.IDENTITY, 1e-6)
    ? Cesium.Matrix4.multiplyByPoint(invEnuFrame, viewer.camera.positionWC, new Cesium.Cartesian3())
    : viewer.camera.position
  const dist = Cesium.Cartesian3.magnitude(offset)
  if (!Number.isFinite(dist) || dist < 0.05) return
  currentRange = Cesium.Math.clamp(dist, minRange, maxRange)
  const horiz = Math.hypot(offset.x, offset.y)
  currentPitch = Cesium.Math.clamp(-Math.atan2(offset.z, Math.max(1e-6, horiz)), -Math.PI / 2 + 0.04, Math.PI / 2 - 0.04)
  if (horiz > 1e-4) {
    currentHeading = Math.atan2(-offset.x, -offset.y)
  }
}

function applyCameraView() {
  if (!viewer) return
  viewer.camera.lookAt(center, new Cesium.HeadingPitchRange(currentHeading, currentPitch, currentRange))
  updateKeyLight()
  viewer.scene.requestRender()
}

function zoomBy(factor: number) {
  if (!viewer || !fitted) return
  syncCameraAnglesFromViewer()
  currentRange = Cesium.Math.clamp(currentRange * factor, minRange, maxRange)
  applyCameraView()
}

function onWheel(event: WheelEvent) {
  if (!viewer || !fitted) return
  event.preventDefault()
  event.stopPropagation()
  syncCameraAnglesFromViewer()
  const rawDelta = event.deltaMode === 1 ? event.deltaY * 16 : event.deltaMode === 2 ? event.deltaY * 120 : event.deltaY
  const sensitivity = event.ctrlKey ? 0.008 : 0.0016
  const factor = Math.exp(Cesium.Math.clamp(rawDelta * sensitivity, -0.45, 0.45))
  currentRange = Cesium.Math.clamp(currentRange * factor, minRange, maxRange)
  applyCameraView()
}

function setPreset(heading: number, pitch: number, resetZoom = false) {
  if (!viewer) return
  currentHeading = heading
  currentPitch = pitch
  if (resetZoom) currentRange = baseRange
  applyCameraView()
}

function stepAnimation(nowMs: number) {
  if (!viewer) return
  if (lastFrameMs === 0) lastFrameMs = nowMs
  const dt = Math.min(0.05, Math.max(0.001, (nowMs - lastFrameMs) / 1000))
  lastFrameMs = nowMs
  animClockSec += dt
  let needsRender = false

  // 1) Smooth camera turntable rotation
  if (autoRotate.value && !userDragging && fitted) {
    currentHeading += 0.34 * dt
    viewer.camera.lookAt(center, new Cesium.HeadingPitchRange(currentHeading, currentPitch, currentRange))
    needsRender = true
  }

  // 2) Realistic multi-phase Impulse-Turn & Main Engine Ignition choreography
  if (maneuverDemo.value && props.model.articulated) {
    maneuverClockSec += dt
    const cycle = maneuverClockSec % 9.6
    if (cycle < 2.8) {
      // Phase 1: Full-power main apogee thruster ignition + slight attitude trim
      demoAttitude.yaw = Math.sin(cycle * 2.2) * 3.5
      demoAttitude.pitch = Math.cos(cycle * 1.8) * 2.0
      Object.assign(liveThrusters, { main: true, yawPos: false, yawNeg: false, pitchPos: false, pitchNeg: false })
    } else if (cycle < 4.5) {
      // Phase 2: Right yaw impulse acceleration -> YawPos RCS pair blasts
      const u = (cycle - 2.8) / 1.7
      demoAttitude.yaw = Math.sin(u * Math.PI * 0.5) * 36
      demoAttitude.pitch = 0
      Object.assign(liveThrusters, { main: false, yawPos: u < 0.72, yawNeg: u >= 0.78, pitchPos: false, pitchNeg: false })
    } else if (cycle < 6.8) {
      // Phase 3: Left yaw slew -> YawNeg RCS fires, then counter-brakes with YawPos
      const u = (cycle - 4.5) / 2.3
      demoAttitude.yaw = 36 - Math.sin(u * Math.PI * 0.5) * 70
      demoAttitude.pitch = 0
      Object.assign(liveThrusters, { main: false, yawPos: u >= 0.78, yawNeg: u < 0.72, pitchPos: false, pitchNeg: false })
    } else {
      // Phase 4: Combined pitch-up maneuver + main engine delta-V burn!
      const u = (cycle - 6.8) / 2.8
      demoAttitude.yaw = -34 * (1 - u)
      demoAttitude.pitch = Math.sin(u * Math.PI) * 22
      Object.assign(liveThrusters, { main: u > 0.25, yawPos: false, yawNeg: false, pitchPos: u < 0.65, pitchNeg: u >= 0.75 })
    }
    needsRender = true
  }

  // 3) Smooth 6-DOF Robotic Arm choreography & joint interpolation
  if (props.model.hasArm) {
    if (armDemo.value) {
      const keys = ['stowed', 'ready', 'grapple', 'refuel'] as const
      const phaseIdx = Math.floor((animClockSec / 3.2) % keys.length)
      Object.assign(targetArm, ARM_PRESETS[keys[phaseIdx]!]!.pose)
    }
    let moved = false
    const blend = Math.min(1, dt * 5.2)
    for (const k of Object.keys(liveArm) as (keyof RoboticArmPose)[]) {
      const diff = targetArm[k] - liveArm[k]
      if (Math.abs(diff) > 0.12) {
        liveArm[k] += diff * blend
        moved = true
      } else {
        liveArm[k] = targetArm[k]
      }
    }
    if (moved) needsRender = true
  }

  // 4) Smooth per-thruster ignition throttle envelopes (crisp startup flash + silky vacuum shutoff)
  if (props.model.articulated) {
    let anyThrottle = false
    for (const k of ['main', 'yawPos', 'yawNeg', 'pitchPos', 'pitchNeg'] as const) {
      const target = liveThrusters[k] ? 1 : 0
      const cur = liveThrottles[k]
      if (Math.abs(target - cur) > 0.005) {
        const rate = target > cur ? 11.5 : 5.5
        liveThrottles[k] = cur + (target - cur) * Math.min(1, dt * rate)
        needsRender = true
      } else {
        liveThrottles[k] = target
      }
      if (liveThrottles[k] > 0.01) anyThrottle = true
    }
    if (anyThrottle) {
      particleCooldownSec = 0.65
      wheelSpinRad += 10.5 * dt
      needsRender = true
    } else if (particleCooldownSec > 0) {
      particleCooldownSec = Math.max(0, particleCooldownSec - dt)
      needsRender = true
    } else if (cutaway.value) {
      wheelSpinRad += 1.8 * dt
      needsRender = true
    }
  }

  if (needsRender) applyLiveArticulation()
  rafId = window.requestAnimationFrame(stepAnimation)
}

function startAnimLoop() {
  if (rafId !== undefined) return
  lastFrameMs = 0
  rafId = window.requestAnimationFrame(stepAnimation)
}

function stopAnimLoop() {
  if (rafId !== undefined) {
    window.cancelAnimationFrame(rafId)
    rafId = undefined
  }
}

function toggleAxes() {
  showAxes.value = !showAxes.value
  for (const g of guideEntities) g.show = showAxes.value
  viewer?.scene.requestRender()
}

function toggleAutoRotate() {
  autoRotate.value = !autoRotate.value
}

function toggleCutaway() {
  cutaway.value = !cutaway.value
  emit('update:cutaway', cutaway.value)
  applyLiveArticulation()
}

function toggleManeuverDemo() {
  maneuverDemo.value = !maneuverDemo.value
  if (maneuverDemo.value) {
    maneuverClockSec = 0
    // Reveal internal propulsion ignition & frame dramatic 3/4 aft-side angle showing BOTH internal fire & main/RCS plumes!
    if (!cutaway.value) {
      cutaway.value = true
      emit('update:cutaway', true)
    }
    if (!props.compact && fitted) {
      setPreset(0.85, -0.24)
    }
  } else {
    demoAttitude.roll = 0
    demoAttitude.pitch = 0
    demoAttitude.yaw = 0
    Object.assign(liveThrusters, IDLE_THRUSTERS, props.thrustersProp || {})
    applyLiveArticulation()
  }
}

function toggleArmDemo() {
  armDemo.value = !armDemo.value
  if (!armDemo.value && props.armPoseProp) {
    Object.assign(targetArm, props.armPoseProp)
  }
}

async function fit() {
  if (!viewer || !entity) return
  const request = ++fitRequest
  const activeViewer = viewer
  currentHeading = -1.15
  currentPitch = -0.28
  activeViewer.camera.lookAtTransform(Cesium.Matrix4.IDENTITY)
  const flight = activeViewer.zoomTo(entity, new Cesium.HeadingPitchRange(currentHeading, currentPitch, 0))
  activeViewer.scene.requestRender()
  if (!await flight || request !== fitRequest || viewer !== activeViewer) return
  const measured = Cesium.Cartesian3.distance(activeViewer.camera.positionWC, center)
  currentRange = Math.max(2.6, measured * (props.compact ? 0.90 : 1.08))
  baseRange = currentRange
  minRange = Math.max(1.0, baseRange * 0.25)
  maxRange = Math.max(22, baseRange * 5.0)
  buildGuides(Math.max(1.4, currentRange * 0.42))
  activeViewer.camera.lookAt(center, new Cesium.HeadingPitchRange(currentHeading, currentPitch, currentRange))
  fitted = true
  updateKeyLight()
  activeViewer.scene.requestRender()
}

watch(() => props.cutawayProp, val => {
  if (val !== undefined && val !== cutaway.value) {
    cutaway.value = val
    applyLiveArticulation()
  }
})

watch(() => props.thrustersProp, val => {
  if (!val) return
  maneuverDemo.value = false
  Object.assign(liveThrusters, IDLE_THRUSTERS, val)
  // If user triggers main engine manually from dialog while looking from pure front, gently frame aft 3/4 angle
  if (val.main && !props.compact && fitted && Math.abs(currentHeading + Math.PI / 2) < 0.7) {
    setPreset(0.85, -0.24)
  }
  applyLiveArticulation()
}, { deep: true })

watch(() => props.armPoseProp, val => {
  if (!val) return
  armDemo.value = false
  Object.assign(targetArm, val)
}, { deep: true })

watch(() => props.model, (model, previous) => {
  if (!entity || !viewer) return
  if (model.appearance.cutaway !== undefined && props.cutawayProp === undefined) {
    cutaway.value = Boolean(model.appearance.cutaway)
  }
  if (model.appearance.armPose && !props.armPoseProp) {
    Object.assign(targetArm, model.appearance.armPose)
  }
  if (model.appearance.thrusters && !props.thrustersProp) {
    Object.assign(liveThrusters, IDLE_THRUSTERS, model.appearance.thrusters)
  }
  const urlChanged = previous.url !== model.url
  const scaleChanged = previous.appearance.scale !== model.appearance.scale
  const tintChanged = previous.appearance.tint !== model.appearance.tint
  if (urlChanged) {
    vfx?.setModelFile(model.file)
  }
  if (urlChanged || scaleChanged || tintChanged) {
    entity.model = satelliteModelGraphics(model, 0, {
      wingAngle: model.appearance.wingAngle,
      cutaway: cutaway.value,
      wheelSpinRad,
      pulsePhase: animClockSec,
      thrusters: { ...liveThrusters },
      armPose: { ...liveArm },
    })
    if (urlChanged || scaleChanged) fit()
  } else {
    applyLiveArticulation()
  }
  viewer.scene.requestRender()
}, { deep: true })

watch(() => props.attitude, () => {
  if (!entity || !viewer) return
  applyLiveArticulation()
})

onMounted(() => {
  if (!surface.value) return
  try {
    viewer = new Cesium.Viewer(surface.value, {
      globe: false, skyBox: false, skyAtmosphere: false, imageryProvider: false,
      baseLayerPicker: false, geocoder: false, homeButton: false, navigationHelpButton: false,
      fullscreenButton: false, animation: false, timeline: false, sceneModePicker: false,
      infoBox: false, selectionIndicator: false, requestRenderMode: true, maximumRenderTimeChange: Infinity,
      contextOptions: { webgl: { alpha: true, antialias: true } },
    })
    viewer.clock.shouldAnimate = true
    viewer.scene.backgroundColor = new Cesium.Color(0, 0, 0, 0)
    viewer.scene.highDynamicRange = false
    viewer.cesiumWidget.creditContainer.style.display = 'none'
    viewer.scene.screenSpaceCameraController.enableTranslate = false
    viewer.scene.screenSpaceCameraController.enableZoom = false
    viewer.scene.screenSpaceCameraController.minimumZoomDistance = 1.0
    viewer.scene.screenSpaceCameraController.maximumZoomDistance = 80
    viewer.scene.preRender.addEventListener(updateKeyLight)
    viewer.canvas.addEventListener('pointerdown', onPointerDown)
    viewer.canvas.addEventListener('wheel', onWheel, { passive: false })
    window.addEventListener('pointerup', onPointerUp)
    entity = viewer.entities.add({
      position: center,
      orientation: orientation(),
      model: satelliteModelGraphics(props.model, 0, {
        wingAngle: props.model.appearance.wingAngle,
        cutaway: cutaway.value,
        wheelSpinRad,
        pulsePhase: animClockSec,
        thrusters: { ...liveThrusters },
        armPose: { ...liveArm },
      }),
    })
    vfx = new ThrusterVfxController(viewer, props.model.file)
    buildGuides(2.4)
    resizeObserver = new ResizeObserver(() => {
      viewer?.resize()
      viewer?.scene.requestRender()
    })
    resizeObserver.observe(surface.value)
    fit()
    startAnimLoop()
  } catch (cause) {
    console.error('卫星模型预览初始化失败', cause)
    error.value = '当前浏览器未能打开三维模型。'
  }
})

function onPointerDown() { userDragging = true }
function onPointerUp() {
  if (!userDragging) return
  syncCameraAnglesFromViewer()
  userDragging = false
}

onBeforeUnmount(() => {
  fitRequest++
  stopAnimLoop()
  viewer?.canvas.removeEventListener('pointerdown', onPointerDown)
  viewer?.canvas.removeEventListener('wheel', onWheel)
  window.removeEventListener('pointerup', onPointerUp)
  resizeObserver?.disconnect()
  vfx?.destroy()
  vfx = undefined
  viewer?.destroy()
  viewer = undefined
})
</script>

<style scoped>
.satellite-model-viewport { position: relative; min-height: 180px; height: 100%; overflow: hidden; background: #07111f; }
.satellite-model-viewport.compact { min-height: 150px; }
.viewport-backdrop {
  position: absolute; inset: 0; pointer-events: none;
  background:
    radial-gradient(ellipse 75% 65% at 50% 44%, #153456 0%, #0b1c32 52%, #050c17 100%),
    linear-gradient(180deg, transparent 78%, rgba(72, 168, 224, 0.09) 100%);
  transition: background 0.35s ease;
}
.viewport-backdrop.firing {
  background:
    radial-gradient(ellipse 68% 60% at 50% 46%, rgba(44, 108, 162, 0.42) 0%, #0b1c32 56%, #050c17 100%),
    radial-gradient(ellipse 46% 36% at 48% 54%, rgba(56, 189, 248, 0.14) 0%, transparent 72%);
}
.viewport-backdrop.mainBurn {
  background:
    radial-gradient(ellipse 58% 50% at 48% 52%, rgba(249, 115, 22, 0.22) 0%, rgba(16, 40, 72, 0.85) 54%, #050c17 100%),
    radial-gradient(ellipse 75% 65% at 50% 44%, rgba(56, 189, 248, 0.14) 0%, transparent 72%);
}
.model-canvas { position: absolute; inset: 0; }
.viewport-toolbar {
  position: absolute; left: 8px; right: 8px; top: 8px; display: flex; flex-wrap: wrap;
  justify-content: space-between; gap: 6px; pointer-events: none; z-index: 3;
}
.viewport-group { display: flex; flex-wrap: wrap; gap: 4px; pointer-events: auto; }
.viewport-toolbar button {
  padding: 4px 9px; border: 1px solid #2d526c; border-radius: 4px;
  background: rgba(11, 27, 44, 0.88); color: #daefff; font: inherit; font-size: 12px; cursor: pointer;
  backdrop-filter: blur(4px);
}
.viewport-toolbar button[aria-pressed="true"] { background: #1e4b6d; border-color: #69c9ec; color: #e9f9ff; }
.compact-reset {
  position: absolute; right: 6px; top: 6px; padding: 2px 7px; border: 1px solid rgba(64, 118, 156, 0.65);
  border-radius: 4px; background: rgba(10, 24, 40, 0.72); color: #cfe8fa; font: inherit; font-size: 11px;
  cursor: pointer; opacity: 0; transition: opacity 0.16s;
}
.satellite-model-viewport.compact:hover .compact-reset,
.compact-reset:focus-visible { opacity: 1; }
.internal-hud {
  position: absolute; right: 10px; bottom: 34px; width: min(256px, calc(100% - 20px)); padding: 10px 12px;
  border-radius: 7px; border: 1px solid rgba(72, 148, 198, 0.55);
  background: rgba(7, 18, 34, 0.88); backdrop-filter: blur(6px); color: #d8eeff;
  font-size: 12px; z-index: 3; pointer-events: none;
}
.internal-hud-head {
  display: flex; align-items: center; justify-content: space-between; gap: 6px;
  padding-bottom: 5px; margin-bottom: 6px; border-bottom: 1px solid rgba(68, 128, 172, 0.35);
}
.internal-hud-head strong { font-size: 12px; color: #8ad8ff; }
.ignition-pill {
  padding: 2px 7px; border-radius: 999px; font-size: 11px;
  background: rgba(56, 114, 158, 0.36); color: #b7daf2;
}
.ignition-pill.firing {
  background: rgba(234, 88, 12, 0.38); color: #ffedd5; border: 1px solid rgba(251, 146, 60, 0.75);
  box-shadow: 0 0 10px rgba(249, 115, 22, 0.35);
}
.internal-hud-grid { display: grid; grid-template-columns: 1fr 1fr; gap: 6px 8px; }
.internal-hud-grid > div { display: flex; flex-direction: column; gap: 1px; }
.internal-hud-grid .hud-span { grid-column: 1 / -1; padding-top: 4px; border-top: 1px dashed rgba(70, 124, 168, 0.35); }
.internal-hud-grid span { font-size: 11px; color: #87aec9; }
.internal-hud-grid strong { font-size: 12px; color: #effaff; font-variant-numeric: tabular-nums; }
.viewport-legend {
  position: absolute; left: 10px; bottom: 8px; display: flex; flex-wrap: wrap; gap: 10px;
  font-size: 12px; color: #a7c9e0; pointer-events: none; z-index: 3;
  text-shadow: 0 1px 3px rgba(0, 0, 0, 0.9);
}
.viewport-legend span { display: inline-flex; align-items: center; gap: 4px; }
.viewport-legend i { width: 8px; height: 2px; border-radius: 1px; display: inline-block; }
.model-error { position: absolute; inset: auto 10px 10px; color: #ffd4cb; font-size: 12px; }
</style>
