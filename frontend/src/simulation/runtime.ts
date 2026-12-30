import type { Scene } from './model'
import { platformJson } from '../utils/platformApi'

export const stateText = { idle: '未运行', running: '运行中', paused: '已暂停' } as const
export type RuntimeControl = 'toggle' | 'slower' | 'faster' | 'min' | 'max' | 'reset'

export interface Sample { clock: number; speed: number }
export interface Runtime {
  state: keyof typeof stateText
  speed: number
  clock: number
  lastTick: number
  steps: number
  samples: Sample[]
}

const fallbackRuntimes = new Map<string, Runtime>()

export const sceneRuntimeKey = (sceneId: string) => `satellite.simulation.runtime.v1:${sceneId}`

export function readSceneRuntime(sceneId: string): Runtime | undefined {
  if (fallbackRuntimes.has(sceneId)) return fallbackRuntimes.get(sceneId)
  try {
    const raw = localStorage.getItem(sceneRuntimeKey(sceneId))
    if (!raw) return undefined
    const runtime: Runtime = JSON.parse(raw)
    if (runtime && Object.hasOwn(stateText, runtime.state)
      && [runtime.clock, runtime.lastTick, runtime.steps, runtime.speed].every(Number.isFinite)
      && runtime.speed > 0 && Array.isArray(runtime.samples)) return runtime
  } catch {
    // A blocked or invalid browser store has no saved clock.
  }
}

export function cacheSceneRuntime(sceneId: string, runtime: Runtime) {
  try {
    localStorage.setItem(sceneRuntimeKey(sceneId), JSON.stringify(runtime))
    fallbackRuntimes.delete(sceneId)
  } catch {
    fallbackRuntimes.set(sceneId, { ...runtime })
  }
}

export function saveSceneRuntime(sceneId: string, runtime: Runtime, syncRemote = true) {
  cacheSceneRuntime(sceneId, runtime)
  if (syncRemote && typeof window !== 'undefined') {
    void platformJson<Runtime>(`/api/simulation/scenes/${encodeURIComponent(sceneId)}/runtime`, {
      method: 'PUT',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(runtime),
    }).catch(() => {
      // Offline or read-only user keeps local preview cache
    })
  }
}

export function removeSceneRuntime(sceneId: string, syncRemote = true) {
  fallbackRuntimes.delete(sceneId)
  try { localStorage.removeItem(sceneRuntimeKey(sceneId)) } catch { /* storage is unavailable */ }
  if (syncRemote && typeof window !== 'undefined') {
    void platformJson<void>(`/api/simulation/scenes/${encodeURIComponent(sceneId)}/runtime`, {
      method: 'DELETE',
    }).catch(() => {
      // Ignore remote cleanup error
    })
  }
}

export async function hydrateSceneRuntimes(): Promise<Record<string, Runtime>> {
  try {
    const remote = await platformJson<Record<string, Runtime>>('/api/simulation/scenes/runtimes', {
      signal: AbortSignal.timeout(5000),
    })
    if (remote && typeof remote === 'object') {
      for (const [sceneId, runtime] of Object.entries(remote)) {
        if (runtime && Object.hasOwn(stateText, runtime.state)
          && [runtime.clock, runtime.lastTick, runtime.steps, runtime.speed].every(Number.isFinite)
          && runtime.speed > 0 && Array.isArray(runtime.samples)) {
          cacheSceneRuntime(sceneId, runtime)
        }
      }
      return remote
    }
  } catch {
    // Fall back to localStorage cache when unauthenticated or offline
  }
  return {}
}

export function sceneEndTime(scene: Scene) {
  return scene.unlimited ? Infinity : new Date(scene.end).getTime()
}

export function sceneClock(scene: Scene, runtime: Runtime, now = Date.now()) {
  const elapsed = runtime.state === 'running' ? Math.max(0, now - runtime.lastTick) * runtime.speed : 0
  return Math.min(sceneEndTime(scene), runtime.clock + elapsed)
}

export function exportSpreadsheet(fileName: string, rows: (string | number)[][]) {
  const escape = (value: string) => value.replace(/[&<>"']/g, (character) => ({
    '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&apos;',
  })[character]!)
  const sheet = rows.map((row) => '<Row>' + row.map((value) => {
    const type = typeof value === 'number' ? 'Number' : 'String'
    return `<Cell><Data ss:Type="${type}">${escape(String(value))}</Data></Cell>`
  }).join('') + '</Row>').join('')
  const content = `<?xml version="1.0" encoding="UTF-8"?><?mso-application progid="Excel.Sheet"?>
    <Workbook xmlns="urn:schemas-microsoft-com:office:spreadsheet" xmlns:ss="urn:schemas-microsoft-com:office:spreadsheet">
    <Worksheet ss:Name="仿真数据"><Table>${sheet}</Table></Worksheet></Workbook>`
  const url = URL.createObjectURL(new Blob([content], { type: 'application/xml' }))
  const link = document.createElement('a')
  link.href = url
  link.download = fileName.replace(/[<>:"/\\|?*\u0000-\u001F]/g, '_') + '.xml'
  document.body.append(link)
  link.click()
  link.remove()
  window.setTimeout(() => URL.revokeObjectURL(url), 1000)
}
