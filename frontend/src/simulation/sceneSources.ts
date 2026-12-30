import type { Scene } from './model'
import { platformJson } from '../utils/platformApi'
import { sceneSatelliteModel } from './satelliteModels'

export type SatelliteSource = {
  satelliteCode: string
  satelliteName: string
}

export const listScenes = () => platformJson<Scene[]>('/api/simulation/scenes', {
  signal: AbortSignal.timeout(6000),
})

export const getCurrentScene = () => platformJson<Scene | undefined>('/api/simulation/scenes/current', {
  signal: AbortSignal.timeout(6000),
})

export async function sceneSources<T extends SatelliteSource>(sources: T[]): Promise<T[]> {
  const scene = await getCurrentScene()
  if (!scene) return sources
  return scene.satellites.flatMap(satellite => {
    const matching = satellite.sourceCode && sources.find(item => item.satelliteCode === satellite.sourceCode)
    return matching ? [{ ...matching, satelliteName: satellite.name }] : []
  })
}

export async function sceneVisionSatellites(sources: Array<SatelliteSource & { id?: string; bucket?: string }>) {
  const scene = await getCurrentScene()
  if (!scene) return sources
  return scene.satellites.map((satellite, index) => {
    const matching = sources.find(item => satellite.sourceCode && item.satelliteCode === satellite.sourceCode)
    return {
      ...matching,
      id: matching?.id || satellite.id,
      satelliteCode: matching?.satelliteCode || '',
      satelliteName: satellite.name,
      displayCode: satellite.code,
      description: satellite.description,
      satelliteType: satellite.type,
      satelliteModel: sceneSatelliteModel(satellite, index),
      iconUrl: satellite.assetRefs?.icon ? `/api/simulation/scenes/assets/${satellite.assetRefs.icon}` : '',
    }
  })
}
