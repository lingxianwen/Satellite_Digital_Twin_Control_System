import * as Cesium from 'cesium'
import type { SatelliteModel } from './satelliteModels'
import { DEFAULT_ARM_POSE, IDLE_THRUSTERS } from './digitalTwinBus'
import type { RoboticArmPose, ThrusterState } from './digitalTwinBus'

export const liveModelMinimumPixels = 72

export interface ThrusterThrottles {
  main: number
  yawPos: number
  yawNeg: number
  pitchPos: number
  pitchNeg: number
}

export interface DynamicArticulationState {
  wingAngle?: number
  cutaway?: boolean
  wheelSpinRad?: number
  pulsePhase?: number
  thrusters?: ThrusterState
  throttles?: ThrusterThrottles
  armPose?: RoboticArmPose
}

const HIDDEN_SCALE = new Cesium.Cartesian3(0.0001, 0.0001, 0.0001)
const UNIT_SCALE = new Cesium.Cartesian3(1, 1, 1)

function rotAxis(axis: Cesium.Cartesian3, deg: number) {
  return Cesium.Quaternion.fromAxisAngle(axis, Cesium.Math.toRadians(deg))
}

function rcsPlumeScale(power: number, phase: number, offset: number) {
  if (power <= 0.02) return HIDDEN_SCALE
  const axial = (0.88 + 0.24 * Math.sin(phase * 26 + offset) + 0.11 * Math.cos(phase * 41 + offset * 1.7)) * (0.28 + 0.78 * power)
  const radial = (0.90 + 0.14 * Math.sin(phase * 19 + offset * 0.9)) * (0.38 + 0.65 * power)
  return new Cesium.Cartesian3(axial, radial, radial)
}

function flowWaveScale(power: number, phase: number, stageIndex: number) {
  if (power <= 0.02) return HIDDEN_SCALE
  const wave = 0.5 + 0.5 * Math.sin(phase * 10.5 - stageIndex * 1.85)
  const s = (0.86 + 0.28 * wave) * (0.55 + 0.45 * power)
  return new Cesium.Cartesian3(s, s, 0.94 + 0.12 * wave)
}

/**
 * Build glTF hierarchical nodeTransformations map driving:
 * - Solar wing articulation & outer hull cutaway
 * - Counter-rotating volumetric Mach-diamond main engine plumes (anchored at nozzle exit)
 * - 8 individually nozzle-anchored RCS attitude thruster plumes
 * - 3-stage traveling-wave internal propellant flow + pulsing combustion chamber plasma
 * - 3-axis reaction wheels & 6-DOF + 3-claw robotic arm
 */
export function buildNodeTransformations(
  model: SatelliteModel,
  dynamic?: DynamicArticulationState,
): Record<string, Cesium.NodeTransformationProperty> | undefined {
  if (!model.articulated) return undefined

  const wingDeg = dynamic?.wingAngle ?? model.appearance.wingAngle ?? 0
  const cutaway = dynamic?.cutaway ?? Boolean(model.appearance.cutaway)
  const wheelRad = dynamic?.wheelSpinRad ?? 0
  const phase = dynamic?.pulsePhase ?? 0
  const thrusters: ThrusterState = {
    ...IDLE_THRUSTERS,
    ...(model.appearance.thrusters || {}),
    ...(dynamic?.thrusters || {}),
  }
  const arm: RoboticArmPose = {
    ...DEFAULT_ARM_POSE,
    ...(model.appearance.armPose || {}),
    ...(dynamic?.armPose || {}),
  }

  const throttles: ThrusterThrottles = dynamic?.throttles ?? {
    main: thrusters.main ? 1 : 0,
    yawPos: thrusters.yawPos ? 1 : 0,
    yawNeg: thrusters.yawNeg ? 1 : 0,
    pitchPos: thrusters.pitchPos ? 1 : 0,
    pitchNeg: thrusters.pitchNeg ? 1 : 0,
  }
  const anyPower = Math.max(throttles.main, throttles.yawPos, throttles.yawNeg, throttles.pitchPos, throttles.pitchNeg)
  const wingRot = rotAxis(Cesium.Cartesian3.UNIT_X, wingDeg)
  const wheelRot = Cesium.Quaternion.fromAxisAngle(Cesium.Cartesian3.UNIT_Z, wheelRad)

  // Main engine: smooth throttle ramp + counter-rotating high-speed plasma core + outer vacuum sheath!
  const mPow = throttles.main
  const mainCoreScale = mPow > 0.02
    ? new Cesium.Cartesian3(
        (0.96 + 0.08 * Math.sin(phase * 28)) * (0.45 + 0.58 * mPow),
        (0.96 + 0.08 * Math.cos(phase * 25)) * (0.45 + 0.58 * mPow),
        (0.94 + 0.18 * Math.sin(phase * 34) + 0.08 * Math.cos(phase * 53)) * (0.25 + 0.80 * mPow),
      )
    : HIDDEN_SCALE
  const mainOuterScale = mPow > 0.02
    ? new Cesium.Cartesian3(
        (0.94 + 0.12 * Math.sin(phase * 17 + 0.7)) * (0.48 + 0.55 * mPow),
        (0.94 + 0.12 * Math.cos(phase * 19)) * (0.48 + 0.55 * mPow),
        (0.90 + 0.22 * Math.sin(phase * 22 + 1.1) + 0.09 * Math.cos(phase * 37)) * (0.22 + 0.84 * mPow),
      )
    : HIDDEN_SCALE
  const mainCoreRot = Cesium.Quaternion.fromAxisAngle(Cesium.Cartesian3.UNIT_Z, phase * 18.0)
  const mainOuterRot = Cesium.Quaternion.fromAxisAngle(Cesium.Cartesian3.UNIT_Z, -phase * 10.5)

  // Internal combustion chamber plasma core: blazing & turbulent when main burns, warm glow when RCS fires
  const chamberIntensity = mPow > 0.1 ? 1.20 : 0.82
  const chamberPulse = anyPower > 0.02
    ? chamberIntensity * (0.90 + 0.18 * Math.sin(phase * 27) + 0.08 * Math.cos(phase * 43)) * (0.35 + 0.68 * anyPower)
    : 0.0001
  const chamberScale = anyPower > 0.02
    ? new Cesium.Cartesian3(chamberPulse, chamberPulse, chamberPulse * 1.08)
    : HIDDEN_SCALE
  const chamberRot = Cesium.Quaternion.fromAxisAngle(Cesium.Cartesian3.UNIT_Z, phase * 9.0)

  const map: Record<string, Cesium.NodeTransformationProperty> = {
    SolarWingLeft: new Cesium.NodeTransformationProperty({ rotation: wingRot }),
    SolarWingRight: new Cesium.NodeTransformationProperty({ rotation: wingRot }),
    OuterShell: new Cesium.NodeTransformationProperty({ scale: cutaway ? HIDDEN_SCALE : UNIT_SCALE }),
    ReactionWheels: new Cesium.NodeTransformationProperty({ rotation: wheelRot }),

    // 4-stage animated internal propulsion ignition waves
    PropellantFlowA: new Cesium.NodeTransformationProperty({ scale: flowWaveScale(anyPower, phase, 0) }),
    PropellantFlowB: new Cesium.NodeTransformationProperty({ scale: flowWaveScale(anyPower, phase, 1) }),
    PropellantFlowC: new Cesium.NodeTransformationProperty({ scale: flowWaveScale(anyPower, phase, 2) }),
    CombustionChamberGlow: new Cesium.NodeTransformationProperty({ scale: chamberScale, rotation: chamberRot }),

    // Main engine counter-rotating volumetric plumes
    PlumeMainCore: new Cesium.NodeTransformationProperty({ scale: mainCoreScale, rotation: mainCoreRot }),
    PlumeMainOuter: new Cesium.NodeTransformationProperty({ scale: mainOuterScale, rotation: mainOuterRot }),

    // 8 individually anchored RCS attitude thruster jets
    PlumeYawPosA: new Cesium.NodeTransformationProperty({ scale: rcsPlumeScale(throttles.yawPos, phase, 0.2) }),
    PlumeYawPosB: new Cesium.NodeTransformationProperty({ scale: rcsPlumeScale(throttles.yawPos, phase, 1.8) }),
    PlumeYawNegA: new Cesium.NodeTransformationProperty({ scale: rcsPlumeScale(throttles.yawNeg, phase, 0.9) }),
    PlumeYawNegB: new Cesium.NodeTransformationProperty({ scale: rcsPlumeScale(throttles.yawNeg, phase, 2.5) }),
    PlumePitchPosA: new Cesium.NodeTransformationProperty({ scale: rcsPlumeScale(throttles.pitchPos, phase, 1.4) }),
    PlumePitchPosB: new Cesium.NodeTransformationProperty({ scale: rcsPlumeScale(throttles.pitchPos, phase, 3.1) }),
    PlumePitchNegA: new Cesium.NodeTransformationProperty({ scale: rcsPlumeScale(throttles.pitchNeg, phase, 2.1) }),
    PlumePitchNegB: new Cesium.NodeTransformationProperty({ scale: rcsPlumeScale(throttles.pitchNeg, phase, 3.9) }),
  }

  if (model.hasArm) {
    map.ArmBaseYaw = new Cesium.NodeTransformationProperty({ rotation: rotAxis(Cesium.Cartesian3.UNIT_Z, arm.baseYaw) })
    map.ArmShoulderPitch = new Cesium.NodeTransformationProperty({ rotation: rotAxis(Cesium.Cartesian3.UNIT_Y, arm.shoulderPitch) })
    map.ArmElbowPitch = new Cesium.NodeTransformationProperty({ rotation: rotAxis(Cesium.Cartesian3.UNIT_Y, arm.elbowPitch) })
    map.ArmWristPitch = new Cesium.NodeTransformationProperty({ rotation: rotAxis(Cesium.Cartesian3.UNIT_Y, arm.wristPitch) })
    map.ArmWristRoll = new Cesium.NodeTransformationProperty({ rotation: rotAxis(Cesium.Cartesian3.UNIT_Z, arm.wristRoll) })

    const openRad = Cesium.Math.toRadians(arm.gripper)
    const clawAngles = [0, (2 * Math.PI) / 3, (4 * Math.PI) / 3]
    const clawNames = ['ArmGripperA', 'ArmGripperB', 'ArmGripperC'] as const
    for (let i = 0; i < 3; i++) {
      const a = clawAngles[i]!
      const tangentAxis = new Cesium.Cartesian3(-Math.sin(a), Math.cos(a), 0)
      map[clawNames[i]!] = new Cesium.NodeTransformationProperty({
        rotation: Cesium.Quaternion.fromAxisAngle(tangentAxis, openRad),
      })
    }
  }

  return map
}

export function satelliteModelGraphics(
  model: SatelliteModel,
  minimumPixels = 0,
  dynamic?: DynamicArticulationState,
): Cesium.ModelGraphics {
  const { scale, tint } = model.appearance
  const neutralTint = tint.toLowerCase() === '#ffffff'
  return new Cesium.ModelGraphics({
    uri: model.url,
    scale,
    minimumPixelSize: Math.round(minimumPixels * Math.sqrt(scale)),
    maximumScale: 25_000_000,
    color: Cesium.Color.fromCssColorString(tint),
    colorBlendMode: Cesium.ColorBlendMode.MIX,
    colorBlendAmount: neutralTint ? 0 : 0.30,
    // Keep crisp PBR specular response (Cesium 1.95 clamps imageBasedLightingFactor to [0, 1] and forbids Color on lightColor).
    imageBasedLightingFactor: new Cesium.Cartesian2(1.0, 1.0),
    nodeTransformations: buildNodeTransformations(model, dynamic),
  })
}
