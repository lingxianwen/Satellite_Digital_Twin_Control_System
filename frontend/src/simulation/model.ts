import type { ModelAppearance } from './satelliteModels'

export const sceneModes = {
  ordinary: { label: '普通场景', count: 1 },
  proximity: { label: '抵近场景', count: 2 },
  formation: { label: '多星编队', count: 4 },
  custom: { label: '自定义场景', count: null },
} as const

export const satelliteTypes = {
  mission: '任务级卫星',
  engineering: '工程级卫星',
  external: '外部卫星',
} as const

export const orbitFields = {
  elements: [
    ['a', '半长轴', 'km'], ['e', '偏心率', ''],
    ['i', '轨道倾角', '°'], ['w', '近地点幅角', '°'],
    ['raan', '升交点赤经', '°'], ['trueAnomaly', '真近点角', '°'],
  ],
  state: [
    ['x', '位置 X', 'km'], ['y', '位置 Y', 'km'], ['z', '位置 Z', 'km'],
    ['vx', '速度 X', 'km/s'], ['vy', '速度 Y', 'km/s'], ['vz', '速度 Z', 'km/s'],
  ],
} as const

export const payloads = {
  arm: { label: '机械臂', model: '机械臂专用模型' },
  optical: { label: '光电探测', model: '光电探测专用模型' },
  capture: { label: '吸附载荷', model: '吸附载荷专用模型' },
} as const

export const sensorSlots = Array.from({ length: 10 }, (_, index) => `传感器 ${index + 1}`)

type NumericValue = number | ''
export type SceneMode = keyof typeof sceneModes
export type SatelliteType = keyof typeof satelliteTypes
export type Payload = '' | keyof typeof payloads
export type OrbitField = typeof orbitFields[keyof typeof orbitFields][number][0]
export type AssetKey = 'icon' | 'model' | 'command' | 'telemetry' | 'tle'

export interface Sensor {
  name: string
  count: NumericValue
  parameters: { name: string; value: NumericValue }[]
}

export interface Satellite {
  id: string
  configured: boolean
  name: string
  code: string
  description: string
  start: string
  end: string
  distance: NumericValue
  type: SatelliteType
  orbitType: keyof typeof orbitFields
  epoch: string
  orbit: Partial<Record<OrbitField, NumericValue>>
  platform: 'integrated' | 'sensors'
  sensors: Record<string, Sensor>
  payload: Payload
  detect: boolean
  powerApid: string
  gncApid: string
  assets: Record<AssetKey, string>
  modelAppearance?: ModelAppearance
  assetRefs?: Partial<Record<AssetKey, string>>
  sourceCode?: string
}

export interface SceneFields {
  name: string
  domainId: NumericValue
  mode: SceneMode
  count: NumericValue
  start: string
  end: string
  unlimited: boolean
  description: string
}

export interface Scene extends SceneFields {
  id: string
  revision?: number
  createdAt: number
  createdBy: string
  updatedAt: number
  updatedBy: string
  satellites: Satellite[]
}

export interface WorkRecord {
  id: string
  sceneId: string
  kind: 'plan' | 'fault'
  satelliteName: string
  command: string
  time: number
  operator: string
}

export const newId = () => globalThis.crypto?.randomUUID?.() ?? `${Date.now()}-${Math.random().toString(36).slice(2)}`
export const copy = <T>(value: T): T => JSON.parse(JSON.stringify(value))
export const userName = () => localStorage.getItem('satellite_username') || '本地用户'
export const sceneKey = 'satellite.simulation.scenes.v1'

export function localDateTime(time: number) {
  const date = new Date(time)
  return new Date(time - date.getTimezoneOffset() * 60_000).toISOString().slice(0, 19)
}

export function blankScene(): SceneFields {
  const start = Math.floor(Date.now() / 1000) * 1000
  return {
    name: '', domainId: '', mode: 'ordinary', count: 1,
    start: localDateTime(start), end: localDateTime(start + 3_600_000),
    unlimited: false, description: '',
  }
}

export function newSatellite(scene: SceneFields, index: number, satellites: Satellite[]): Satellite {
  let number = index
  while (satellites.some((satellite) => satellite.name === `${scene.name}-卫星${number}`
    || satellite.code === number.toString(16).toUpperCase().padStart(4, '0'))) number++
  const type = scene.mode === 'proximity' && number === 1 ? 'engineering' : 'mission'
  return {
    id: newId(), configured: false,
    name: `${scene.name}-卫星${number}`, code: number.toString(16).toUpperCase().padStart(4, '0'),
    description: `${satelliteTypes[type]}，无载荷，不具备探测功能。`,
    start: scene.start, end: scene.unlimited ? '' : scene.end, distance: 100,
    type, orbitType: 'elements', epoch: scene.start,
    orbit: { a: 7000, e: 0.001, i: 45, w: 0, raan: 0, trueAnomaly: scene.mode === 'formation' ? (number - 1) * 5 : 0 },
    platform: 'integrated', sensors: {}, payload: '', detect: false, powerApid: '0001', gncApid: '0002',
    assets: { icon: '默认卫星标记', model: 'auto', command: '', telemetry: '', tle: '' },
  }
}

function exampleScene(name: string, mode: SceneMode, domainId: number, count: number, description: string, offset: number): Scene {
  const time = Date.now() - offset
  const scene: Scene = {
    ...blankScene(), id: newId(), name, mode, domainId, count, description,
    createdAt: time, updatedAt: time, createdBy: '示例', updatedBy: '示例', satellites: [],
  }
  scene.satellites = Array.from({ length: count }, (_, index) => ({
    ...newSatellite(scene, index + 1, []), configured: true,
  }))
  return scene
}

export function examples() {
  return [
    exampleScene('多星编队演示', 'formation', 300, 4, '四颗任务级卫星组成编队，用于预览场景配置、协同状态及倍速运行操作。', 0),
    exampleScene('双星抵近演示', 'proximity', 200, 2, '两颗卫星的场景配置示例。', 60_000),
    exampleScene('单星运行演示', 'ordinary', 100, 1, '一颗任务级卫星的最小场景。', 120_000),
  ]
}

export function loadLocal<T>(key: string, fallback: () => T): T {
  try {
    const data = localStorage.getItem(key)
    if (data !== null) return JSON.parse(data) as T
  } catch {
    // A blocked or invalid browser store still allows an in-memory preview.
  }
  return fallback()
}

export const loadScenes = () => loadLocal<Scene[]>(sceneKey, examples)

