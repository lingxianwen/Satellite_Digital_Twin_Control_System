import type { Satellite } from './model'
import { platformJson } from '../utils/platformApi'
import { assetUrl } from '../utils/assetUrl'
import { DEFAULT_ARM_POSE, IDLE_THRUSTERS, publishTwinEvent } from './digitalTwinBus'
import type { RoboticArmPose, ThrusterState } from './digitalTwinBus'

export interface ModelAppearance {
  scale: number
  tint: string
  wingAngle: number
  cutaway?: boolean
  armPose?: RoboticArmPose
  thrusters?: ThrusterState
}

export interface SatelliteModel {
  file: string
  url: string
  name: string
  articulated: boolean
  hasArm?: boolean
  custom?: boolean
  appearance: ModelAppearance
}

export interface CustomModelRecord {
  id: string
  name: string
  fileName: string
  sizeBytes: number
  uploadedBy: string
  uploadedAt: number
  url: string
}

export const satellitePresets = [
  { file: 'earth-observation.glb', name: '光学对地观测卫星', hasArm: false },
  { file: 'communications.glb', name: '双天线通信卫星', hasArm: false },
  { file: 'cubesat.glb', name: '立方星', hasArm: false },
  { file: 'orbital-servicer.glb', name: '在轨服务卫星（6自由度机械臂）', hasArm: true },
]

export const builtinSatelliteModels = [
  ...satellitePresets,
  { file: 'satellite.glb', name: '经典卫星', hasArm: false },
  { file: 'aircraft.glb', name: '飞行器', hasArm: false },
]

function clamp(value: unknown, min: number, max: number, fallback: number) {
  return typeof value === 'number' && Number.isFinite(value) ? Math.max(min, Math.min(max, value)) : fallback
}

export function normalizeArmPose(value?: Partial<RoboticArmPose>): RoboticArmPose {
  return {
    baseYaw: clamp(value?.baseYaw, -120, 120, DEFAULT_ARM_POSE.baseYaw),
    shoulderPitch: clamp(value?.shoulderPitch, -75, 75, DEFAULT_ARM_POSE.shoulderPitch),
    elbowPitch: clamp(value?.elbowPitch, -110, 110, DEFAULT_ARM_POSE.elbowPitch),
    wristPitch: clamp(value?.wristPitch, -90, 90, DEFAULT_ARM_POSE.wristPitch),
    wristRoll: clamp(value?.wristRoll, -180, 180, DEFAULT_ARM_POSE.wristRoll),
    gripper: clamp(value?.gripper, 0, 42, DEFAULT_ARM_POSE.gripper),
  }
}

export function normalizeThrusters(value?: Partial<ThrusterState>): ThrusterState {
  return {
    main: Boolean(value?.main),
    yawPos: Boolean(value?.yawPos),
    yawNeg: Boolean(value?.yawNeg),
    pitchPos: Boolean(value?.pitchPos),
    pitchNeg: Boolean(value?.pitchNeg),
  }
}

export function modelAppearance(value?: Partial<ModelAppearance>): ModelAppearance {
  return {
    scale: clamp(value?.scale, 0.5, 3, 1),
    tint: /^#[0-9a-f]{6}$/i.test(value?.tint ?? '') ? value!.tint! : '#ffffff',
    wingAngle: clamp(value?.wingAngle, -75, 75, 0),
    cutaway: Boolean(value?.cutaway),
    armPose: normalizeArmPose(value?.armPose),
    thrusters: value?.thrusters ? normalizeThrusters(value.thrusters) : { ...IDLE_THRUSTERS },
  }
}

export function presetSatelliteModel(index: number, appearance?: Partial<ModelAppearance>): SatelliteModel {
  return builtinSatelliteModel(satellitePresets[Math.max(0, index) % satellitePresets.length]!.file, appearance)!
}

export function builtinSatelliteModel(file: string, appearance?: Partial<ModelAppearance>): SatelliteModel | undefined {
  const preset = builtinSatelliteModels.find(item => item.file === file)
  if (!preset) return undefined
  const articulated = satellitePresets.some(item => item.file === file)
  return {
    ...preset,
    url: assetUrl(`/models/${file}?v=5`),
    appearance: modelAppearance(appearance),
    articulated,
    hasArm: preset.hasArm,
  }
}

export function customSatelliteModel(record: CustomModelRecord, appearance?: Partial<ModelAppearance>): SatelliteModel {
  return {
    file: `custom:${record.id}`,
    url: record.url,
    name: `${record.name}（自定义 GLB）`,
    articulated: false,
    hasArm: false,
    custom: true,
    appearance: modelAppearance(appearance),
  }
}

export const listCustomModels = () => platformJson<CustomModelRecord[]>('/api/simulation/models', { cache: 'no-store' })

export async function uploadCustomModel(file: File, name: string): Promise<CustomModelRecord> {
  const form = new FormData()
  form.append('name', name.trim() || file.name.replace(/\.glb$/i, ''))
  form.append('file', file)
  return platformJson<CustomModelRecord>('/api/simulation/models', { method: 'POST', body: form })
}

export const deleteCustomModel = (id: string) =>
  platformJson<void>(`/api/simulation/models/${encodeURIComponent(id)}`, { method: 'DELETE' })

export function configuredModelFile(satellite: Satellite) {
  const file = satellite.assets?.model
  return !file || file === 'satellite.glb' && !satellite.modelAppearance && !satellite.assetRefs?.model ? 'auto' : file
}

export function sceneSatelliteModel(satellite: Satellite, index: number): SatelliteModel {
  const file = configuredModelFile(satellite)
  if (satellite.assetRefs?.model) {
    return {
      file: `upload:${satellite.assetRefs.model}`,
      url: `/api/simulation/scenes/assets/${encodeURIComponent(satellite.assetRefs.model)}`,
      name: file,
      articulated: false,
      hasArm: false,
      custom: true,
      appearance: modelAppearance(satellite.modelAppearance),
    }
  }
  if (file.startsWith('custom:')) {
    const id = file.slice('custom:'.length)
    return {
      file,
      url: `/api/simulation/models/${encodeURIComponent(id)}/file`,
      name: `自定义模型 (${id.slice(0, 6)})`,
      articulated: false,
      hasArm: false,
      custom: true,
      appearance: modelAppearance(satellite.modelAppearance),
    }
  }
  return builtinSatelliteModel(file, satellite.modelAppearance) ?? presetSatelliteModel(index, satellite.modelAppearance)
}

const displayModelKey = (id: string) => `satellite.display-model.v1:${id}`

export function readDisplayModel(id: string, baseline: SatelliteModel): SatelliteModel {
  try {
    const raw = localStorage.getItem(displayModelKey(id))
    if (!raw) return baseline
    const saved = JSON.parse(raw)
    if (saved?.file === baseline.file) return { ...baseline, appearance: modelAppearance(saved.appearance) }
    if (typeof saved?.file === 'string' && saved.file.startsWith('custom:') && typeof saved?.url === 'string') {
      return {
        file: saved.file,
        url: saved.url,
        name: saved.name || '自定义模型',
        articulated: false,
        hasArm: false,
        custom: true,
        appearance: modelAppearance(saved.appearance),
      }
    }
    return builtinSatelliteModel(saved?.file, saved?.appearance) ?? baseline
  } catch {
    return baseline
  }
}

export function saveDisplayModel(id: string, model?: SatelliteModel) {
  try {
    if (model) {
      localStorage.setItem(displayModelKey(id), JSON.stringify({
        file: model.file,
        url: model.url,
        name: model.name,
        appearance: model.appearance,
      }))
      publishTwinEvent({ type: 'model:updated', satelliteId: id, model })
    } else {
      localStorage.removeItem(displayModelKey(id))
      publishTwinEvent({ type: 'scene:updated' })
    }
  } catch {
    // The current view can still apply the selected model.
  }
}
