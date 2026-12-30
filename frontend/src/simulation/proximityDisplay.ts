import { Cartesian3 } from 'cesium'
import { previewPosition } from './scenePreview'
import type { PreviewOrbit } from './scenePreview'

export type RelativeVector = [number, number, number]

export interface ProximityReading {
  time: number
  target: Cartesian3
  chaser: Cartesian3
  relative: RelativeVector
  distance: number
}

export function orbitProximityReading(orbits: [PreviewOrbit, PreviewOrbit], elapsed: number, time: number): ProximityReading {
  const chaser = previewPosition(orbits[0], elapsed, true)
  const target = previewPosition(orbits[1], elapsed, false)
  const difference = Cartesian3.subtract(chaser, target, new Cartesian3())
  const radial = Cartesian3.normalize(target, new Cartesian3())
  const normal = Cartesian3.cross(orbits[1].u, orbits[1].v, new Cartesian3())
  const alongTrack = Cartesian3.cross(normal, radial, new Cartesian3())
  return {
    time, target, chaser, distance: Cartesian3.magnitude(difference),
    relative: [Cartesian3.dot(difference, radial), Cartesian3.dot(difference, alongTrack), Cartesian3.dot(difference, normal)],
  }
}

const referenceTarget = Cartesian3.fromDegrees(110, 0, 400_000)
const referenceRadial = Cartesian3.normalize(referenceTarget, new Cartesian3())
const referenceAlong = Cartesian3.cross(Cartesian3.UNIT_Z, referenceRadial, new Cartesian3())

export function telemetryProximityReading(relative: RelativeVector, time: number): ProximityReading {
  const [x, y, z] = relative
  const chaser = Cartesian3.add(
    Cartesian3.multiplyByScalar(referenceRadial, x, new Cartesian3()),
    Cartesian3.multiplyByScalar(referenceAlong, y, new Cartesian3()), new Cartesian3(),
  )
  chaser.z += z
  Cartesian3.add(referenceTarget, chaser, chaser)
  return { time, target: referenceTarget, chaser, relative, distance: Math.hypot(...relative) }
}

export function relativePosition(params: Record<string, unknown>): RelativeVector | undefined {
  const codes = ['TMEGNC1013', 'TMEGNC1014', 'TMEGNC1015']
  const values = codes.map(code => {
    const item = params[code]
    const raw = item && typeof item === 'object'
      ? (Reflect.get(item, 'value') ?? Reflect.get(item, 'engineeringValue') ?? Reflect.get(item, 'rawValue'))
      : item
    if (typeof raw === 'number') return raw
    return typeof raw === 'string' && raw.trim() ? Number(raw) : NaN
  })
  return values.every(Number.isFinite) ? values as RelativeVector : undefined
}
