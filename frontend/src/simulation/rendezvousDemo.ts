import * as Cesium from 'cesium'
import { DEFAULT_ARM_POSE, IDLE_THRUSTERS } from './digitalTwinBus'
import type { ThrusterState } from './digitalTwinBus'
import type { ProximityReading, RelativeVector } from './proximityDisplay'
import { builtinSatelliteModel } from './satelliteModels'
import type { SatelliteModel } from './satelliteModels'

export const RENDEZVOUS_CHASER_ID = 'CHASER-01'
export const RENDEZVOUS_TARGET_ID = 'TARGET-01'
export const NOMINAL_HOLD_LVLH: RelativeVector = [0, -450, 0]

// Earth standard gravitational parameter (m^3/s^2) and 450 km circular LEO reference orbit
const EARTH_MU = 3.986004418e14
const ORBIT_RADIUS = 6_828_137 // ~450 km altitude
export const CW_MEAN_MOTION = Math.sqrt(EARTH_MU / (ORBIT_RADIUS ** 3)) // ~0.001119 rad/s
export const CW_PERIOD_MIN = (2 * Math.PI / CW_MEAN_MOTION) / 60 // ~93.5 min
// Visual orbital revolution multiplier so Earth scrolls smoothly beneath the station-keeping pair without altering C-W burn dynamics.
export const RENDEZVOUS_ORBIT_VISUAL_SPEED = 6

export type RendezvousPhase = 'holding' | 'drifted' | 'correcting' | 'manual' | 'converged'

export interface RendezvousState {
  orbitAngle: number
  relPos: RelativeVector       // LVLH [x=radial +R, y=along-track +V, z=cross-track +H] (m)
  relVel: RelativeVector       // LVLH [vx, vy, vz] (m/s)
  holdPoint: RelativeVector    // [0, -450, 0] m
  thrusters: ThrusterState
  manualThrusters: ThrusterState
  attitudeDelta: { roll: number; pitch: number; yaw: number }
  cutaway: boolean
  autoCorrect: boolean
  phase: RendezvousPhase
  timeScale: number            // Simulation time multiplier for visible C-W Coriolis drift
  deltaVUsed: number           // Cumulative delta-V (m/s)
  propellantPct: number        // 0..100
  driftError: number           // Meters from holdPoint
  cwAcceleration: RelativeVector // Last instantaneous C-W Coriolis/gravity-gradient accel (m/s^2)
  statusText: string
}

// Precomputed inclined orbital plane passing over East Asia (~116E, ~34N)
const planeNormal = Cesium.Cartesian3.normalize(new Cesium.Cartesian3(-0.46, 0.56, 0.69), new Cesium.Cartesian3())
const orbitU = Cesium.Cartesian3.normalize(new Cesium.Cartesian3(-0.44, 0.89, 0.06), new Cesium.Cartesian3())
const orbitV = Cesium.Cartesian3.normalize(Cesium.Cartesian3.cross(planeNormal, orbitU, new Cesium.Cartesian3()), new Cesium.Cartesian3())

function clamp(v: number, min: number, max: number) {
  return Math.max(min, Math.min(max, v))
}

function hypot3(v: RelativeVector) {
  return Math.hypot(v[0], v[1], v[2])
}

/**
 * Clohessy-Wiltshire (Hill) linear relative orbital dynamics in LVLH frame:
 *   x'' =  2*n*y' + 3*n^2*x + u_x   (Radial +R)
 *   y'' = -2*n*x'           + u_y   (Along-track +V)
 *   z'' = -n^2*z            + u_z   (Cross-track +H)
 */
function cwDerivative(
  pos: RelativeVector,
  vel: RelativeVector,
  thrust: RelativeVector,
  n: number,
): [RelativeVector, RelativeVector] {
  const n2 = n * n
  const ax = 2 * n * vel[1] + 3 * n2 * pos[0] + thrust[0]
  const ay = -2 * n * vel[0] + thrust[1]
  const az = -n2 * pos[2] + thrust[2]
  return [
    [vel[0], vel[1], vel[2]],
    [ax, ay, az],
  ]
}

function rk4StepCw(
  pos: RelativeVector,
  vel: RelativeVector,
  thrust: RelativeVector,
  dt: number,
  n: number,
): { pos: RelativeVector; vel: RelativeVector } {
  const [p1, v1] = cwDerivative(pos, vel, thrust, n)
  const [p2, v2] = cwDerivative(
    [pos[0] + p1[0] * dt * 0.5, pos[1] + p1[1] * dt * 0.5, pos[2] + p1[2] * dt * 0.5],
    [vel[0] + v1[0] * dt * 0.5, vel[1] + v1[1] * dt * 0.5, vel[2] + v1[2] * dt * 0.5],
    thrust,
    n,
  )
  const [p3, v3] = cwDerivative(
    [pos[0] + p2[0] * dt * 0.5, pos[1] + p2[1] * dt * 0.5, pos[2] + p2[2] * dt * 0.5],
    [vel[0] + v2[0] * dt * 0.5, vel[1] + v2[1] * dt * 0.5, vel[2] + v2[2] * dt * 0.5],
    thrust,
    n,
  )
  const [p4, v4] = cwDerivative(
    [pos[0] + p3[0] * dt, pos[1] + p3[1] * dt, pos[2] + p3[2] * dt],
    [vel[0] + v3[0] * dt, vel[1] + v3[1] * dt, vel[2] + v3[2] * dt],
    thrust,
    n,
  )
  return {
    pos: [
      pos[0] + (dt / 6) * (p1[0] + 2 * p2[0] + 2 * p3[0] + p4[0]),
      pos[1] + (dt / 6) * (p1[1] + 2 * p2[1] + 2 * p3[1] + p4[1]),
      pos[2] + (dt / 6) * (p1[2] + 2 * p2[2] + 2 * p3[2] + p4[2]),
    ],
    vel: [
      vel[0] + (dt / 6) * (v1[0] + 2 * v2[0] + 2 * v3[0] + v4[0]),
      vel[1] + (dt / 6) * (v1[1] + 2 * v2[1] + 2 * v3[1] + v4[1]),
      vel[2] + (dt / 6) * (v1[2] + 2 * v2[2] + 2 * v3[2] + v4[2]),
    ],
  }
}

export function createRendezvousModels(): { chaser: SatelliteModel; target: SatelliteModel } {
  const chaser = builtinSatelliteModel('orbital-servicer.glb', {
    scale: 1.15,
    tint: '#ffffff',
    wingAngle: 12,
    cutaway: false,
    armPose: { ...DEFAULT_ARM_POSE },
    thrusters: { ...IDLE_THRUSTERS },
  })!
  const target = builtinSatelliteModel('communications.glb', {
    scale: 1.0,
    tint: '#f3f7ff',
    wingAngle: 0,
    cutaway: false,
    thrusters: { ...IDLE_THRUSTERS },
  })!
  return { chaser, target }
}

export function createInitialRendezvousState(): RendezvousState {
  return {
    orbitAngle: 0.12,
    relPos: [...NOMINAL_HOLD_LVLH],
    relVel: [0, 0, 0],
    holdPoint: [...NOMINAL_HOLD_LVLH],
    thrusters: { ...IDLE_THRUSTERS },
    manualThrusters: { ...IDLE_THRUSTERS },
    attitudeDelta: { roll: 0, pitch: 0, yaw: 0 },
    cutaway: false,
    autoCorrect: false,
    phase: 'holding',
    timeScale: 5,
    deltaVUsed: 0,
    propellantPct: 100,
    driftError: 0,
    cwAcceleration: [0, 0, 0],
    statusText: 'C-W 相对轨道稳定 · 保持标称抵近位 (450 m)',
  }
}

export function injectOrbitDrift(state: RendezvousState, preset: 'mild' | 'severe' = 'mild') {
  state.autoCorrect = false
  state.manualThrusters = { ...IDLE_THRUSTERS }
  state.thrusters = { ...IDLE_THRUSTERS }
  state.attitudeDelta = { roll: 0, pitch: 0, yaw: 0 }
  if (preset === 'severe') {
    state.relPos = [-220, -1420, -320]
    state.relVel = [-0.28, -0.52, -0.22]
    state.statusText = '大幅轨道偏移！C-W 科氏耦合漂移中，等待点火修正'
  } else {
    state.relPos = [240, -1120, 160]
    state.relVel = [0.22, -0.38, 0.16]
    state.statusText = '检测到轨道偏移！C-W 相对轨道自然漂移中'
  }
  state.phase = 'drifted'
  state.driftError = Math.hypot(
    state.relPos[0] - state.holdPoint[0],
    state.relPos[1] - state.holdPoint[1],
    state.relPos[2] - state.holdPoint[2],
  )
}

export function startAutoCorrection(state: RendezvousState) {
  state.manualThrusters = { ...IDLE_THRUSTERS }
  state.autoCorrect = true
  state.cutaway = true
  state.phase = 'correcting'
  state.statusText = 'C-W 闭环补偿导引中 · 主推+RCS 协同回归标称位'
}

export function toggleManualThruster(state: RendezvousState, key: keyof ThrusterState) {
  state.autoCorrect = false
  const next = !state.manualThrusters[key]
  state.manualThrusters = { ...state.manualThrusters, [key]: next }
  const anyActive = Object.values(state.manualThrusters).some(Boolean)
  if (anyActive) {
    state.cutaway = true
    state.phase = 'manual'
    state.statusText = '手动点火脉冲施加中（C-W 科氏耦合已生效）'
  } else {
    state.thrusters = { ...IDLE_THRUSTERS }
    state.attitudeDelta = { roll: 0, pitch: 0, yaw: 0 }
    state.phase = state.driftError > 20 ? 'drifted' : 'holding'
    state.statusText = state.driftError > 20
      ? `手动熄火 · C-W 滑行偏离标称位 ${state.driftError.toFixed(0)} m`
      : '手动熄火 · 处于标称抵近位附近'
  }
}

export function cutoffRendezvousThrusters(state: RendezvousState) {
  state.autoCorrect = false
  state.manualThrusters = { ...IDLE_THRUSTERS }
  state.thrusters = { ...IDLE_THRUSTERS }
  state.attitudeDelta = { roll: 0, pitch: 0, yaw: 0 }
  state.phase = state.driftError > 20 ? 'drifted' : 'holding'
  state.statusText = state.driftError > 20
    ? `全通道已熄火 · 偏离标称位 ${state.driftError.toFixed(0)} m（C-W 自由漂移）`
    : '全通道已熄火 · 双星保持稳定抵近'
}

export function resetRendezvousNominal(state: RendezvousState) {
  state.relPos = [...NOMINAL_HOLD_LVLH]
  state.relVel = [0, 0, 0]
  state.thrusters = { ...IDLE_THRUSTERS }
  state.manualThrusters = { ...IDLE_THRUSTERS }
  state.attitudeDelta = { roll: 0, pitch: 0, yaw: 0 }
  state.cwAcceleration = [0, 0, 0]
  state.autoCorrect = false
  state.phase = 'holding'
  state.driftError = 0
  state.statusText = '已重置到标称抵近位 (450 m)'
}

export function stepRendezvous(state: RendezvousState, dtRealRaw: number) {
  const dtReal = clamp(dtRealRaw, 0.01, 0.15)
  const n = CW_MEAN_MOTION
  // During burn correction or manual burns, run 10x orbital acceleration so C-W curvature & convergence feel crisp (~12-20 s)
  const scale = state.phase === 'holding' || state.phase === 'converged' ? 1 : state.timeScale
  const dtSim = dtReal * scale
  state.orbitAngle += n * dtReal * RENDEZVOUS_ORBIT_VISUAL_SPEED

  const err: RelativeVector = [
    state.relPos[0] - state.holdPoint[0],
    state.relPos[1] - state.holdPoint[1],
    state.relPos[2] - state.holdPoint[2],
  ]
  const distToHold = hypot3(err)
  state.driftError = distToHold

  let thrust: RelativeVector = [0, 0, 0]
  let thr: ThrusterState = { ...IDLE_THRUSTERS }
  let targetAtt = { roll: 0, pitch: 0, yaw: 0 }

  // Natural C-W gravity-gradient + Coriolis acceleration (zero thrust)
  const [, natAccel] = cwDerivative(state.relPos, state.relVel, [0, 0, 0], n)
  state.cwAcceleration = natAccel

  if (state.autoCorrect) {
    // C-W feedforward-compensated PD guidance law (calm orbital rendezvous speed ~25-30s convergence)
    const desiredVel: RelativeVector = [
      clamp(-err[0] * 0.020, -3.2, 3.2),
      clamp(-err[1] * 0.018, -5.0, 5.0),
      clamp(-err[2] * 0.020, -3.2, 3.2),
    ]
    const kpVel = 0.068
    thrust = [
      clamp((desiredVel[0] - state.relVel[0]) * kpVel - natAccel[0], -0.95, 0.95),
      clamp((desiredVel[1] - state.relVel[1]) * kpVel - natAccel[1], -1.35, 1.35),
      clamp((desiredVel[2] - state.relVel[2]) * kpVel - natAccel[2], -0.95, 0.95),
    ]
    thr = {
      main: thrust[1] > 0.05,
      pitchPos: thrust[0] > 0.04 || thrust[1] < -0.10,
      pitchNeg: thrust[0] < -0.04 || thrust[1] < -0.10,
      yawPos: thrust[2] > 0.04,
      yawNeg: thrust[2] < -0.04,
    }
    targetAtt = {
      roll: 0,
      pitch: clamp(thrust[0] * 10, -10, 10),
      yaw: clamp(thrust[2] * 12, -12, 12),
    }
    state.deltaVUsed += hypot3(thrust) * dtSim
    state.propellantPct = Math.max(0, 100 - state.deltaVUsed * 0.45)

    const integrated = rk4StepCw(state.relPos, state.relVel, thrust, dtSim, n)
    state.relPos = integrated.pos
    state.relVel = integrated.vel

    if (distToHold < 8 && hypot3(state.relVel) < 0.25) {
      state.relPos = [...state.holdPoint]
      state.relVel = [0, 0, 0]
      state.autoCorrect = false
      state.thrusters = { ...IDLE_THRUSTERS }
      state.attitudeDelta = { roll: 0, pitch: 0, yaw: 0 }
      state.driftError = 0
      state.phase = 'converged'
      state.statusText = '✅ C-W 闭环修正完成，回归标称抵近位'
      return
    }
  } else if (Object.values(state.manualThrusters).some(Boolean)) {
    const m = state.manualThrusters
    thr = { ...m }
    thrust = [
      (m.pitchPos ? 0.24 : 0) + (m.pitchNeg ? -0.24 : 0),
      m.main ? 0.45 : 0,
      (m.yawPos ? 0.24 : 0) + (m.yawNeg ? -0.24 : 0),
    ]
    targetAtt = {
      roll: 0,
      pitch: m.pitchPos ? 14 : m.pitchNeg ? -14 : 0,
      yaw: m.yawPos ? 22 : m.yawNeg ? -22 : 0,
    }
    state.deltaVUsed += hypot3(thrust) * dtSim
    state.propellantPct = Math.max(0, 100 - state.deltaVUsed * 0.45)
    const integrated = rk4StepCw(state.relPos, state.relVel, thrust, dtSim, n)
    state.relPos = integrated.pos
    state.relVel = integrated.vel
  } else if (state.phase === 'drifted') {
    // True free C-W drift with Coriolis coupling!
    const subSteps = 2
    let p: RelativeVector = [...state.relPos]
    let v: RelativeVector = [...state.relVel]
    for (let i = 0; i < subSteps; i++) {
      const next = rk4StepCw(p, v, [0, 0, 0], dtSim / subSteps, n)
      p = next.pos
      v = next.vel
    }
    state.relPos = p
    state.relVel = v
  } else {
    state.relVel = [0, 0, 0]
  }

  // Soft keep-in box so extreme free-drift stays observable on screen
  state.relPos = [
    clamp(state.relPos[0], -1000, 1000),
    clamp(state.relPos[1], -2200, -90),
    clamp(state.relPos[2], -1000, 1000),
  ]

  const attBlend = Math.min(1, dtReal * 6)
  state.attitudeDelta = {
    roll: state.attitudeDelta.roll + (targetAtt.roll - state.attitudeDelta.roll) * attBlend,
    pitch: state.attitudeDelta.pitch + (targetAtt.pitch - state.attitudeDelta.pitch) * attBlend,
    yaw: state.attitudeDelta.yaw + (targetAtt.yaw - state.attitudeDelta.yaw) * attBlend,
  }
  state.thrusters = thr
  state.driftError = Math.hypot(
    state.relPos[0] - state.holdPoint[0],
    state.relPos[1] - state.holdPoint[1],
    state.relPos[2] - state.holdPoint[2],
  )
}

export function computeRendezvousFrame(state: RendezvousState, timeMs: number): {
  targetPos: Cesium.Cartesian3
  targetVel: Cesium.Cartesian3
  chaserPos: Cesium.Cartesian3
  holdWorldPos: Cesium.Cartesian3
  reading: ProximityReading
} {
  const c = Math.cos(state.orbitAngle)
  const s = Math.sin(state.orbitAngle)
  const targetPos = new Cesium.Cartesian3(
    ORBIT_RADIUS * (orbitU.x * c + orbitV.x * s),
    ORBIT_RADIUS * (orbitU.y * c + orbitV.y * s),
    ORBIT_RADIUS * (orbitU.z * c + orbitV.z * s),
  )
  const vSpeed = CW_MEAN_MOTION * ORBIT_RADIUS // ~7641 m/s
  const targetVel = new Cesium.Cartesian3(
    vSpeed * (-orbitU.x * s + orbitV.x * c),
    vSpeed * (-orbitU.y * s + orbitV.y * c),
    vSpeed * (-orbitU.z * s + orbitV.z * c),
  )

  const R = Cesium.Cartesian3.normalize(targetPos, new Cesium.Cartesian3())
  const H = Cesium.Cartesian3.normalize(Cesium.Cartesian3.cross(targetPos, targetVel, new Cesium.Cartesian3()), new Cesium.Cartesian3())
  const V = Cesium.Cartesian3.normalize(Cesium.Cartesian3.cross(H, R, new Cesium.Cartesian3()), new Cesium.Cartesian3())

  const toWorld = (rel: RelativeVector) => {
    const p = Cesium.Cartesian3.clone(targetPos, new Cesium.Cartesian3())
    Cesium.Cartesian3.add(p, Cesium.Cartesian3.multiplyByScalar(R, rel[0], new Cesium.Cartesian3()), p)
    Cesium.Cartesian3.add(p, Cesium.Cartesian3.multiplyByScalar(V, rel[1], new Cesium.Cartesian3()), p)
    Cesium.Cartesian3.add(p, Cesium.Cartesian3.multiplyByScalar(H, rel[2], new Cesium.Cartesian3()), p)
    return p
  }

  const chaserPos = toWorld(state.relPos)
  const holdWorldPos = toWorld(state.holdPoint)
  const distance = hypot3(state.relPos)

  return {
    targetPos,
    targetVel,
    chaserPos,
    holdWorldPos,
    reading: {
      target: targetPos,
      chaser: chaserPos,
      distance,
      relative: [...state.relPos],
      time: timeMs,
    },
  }
}

export function computeRendezvousOrbitLine(segments = 240): Cesium.Cartesian3[] {
  const points: Cesium.Cartesian3[] = []
  for (let i = 0; i <= segments; i++) {
    const a = (i / segments) * Math.PI * 2
    const c = Math.cos(a)
    const s = Math.sin(a)
    points.push(new Cesium.Cartesian3(
      ORBIT_RADIUS * (orbitU.x * c + orbitV.x * s),
      ORBIT_RADIUS * (orbitU.y * c + orbitV.y * s),
      ORBIT_RADIUS * (orbitU.z * c + orbitV.z * s),
    ))
  }
  return points
}
