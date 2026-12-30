import { Cartesian3, Math as CesiumMath } from 'cesium'
import type { Satellite, Scene } from './model'

const earthRadius = 6_378_137
const earthGravity = 3.986004418e14
export const orbitPreviewSpeed = 30
const colors = ['#65dcff', '#ffc775', '#a09dff', '#63f2bb']

export interface PreviewOrbit {
  satellite: Satellite
  radius: number
  eccentricity: number
  inclination: number
  color: string
  key: string
  u: Cartesian3
  v: Cartesian3
  meanAnomaly: number
  meanMotion: number
}

function orbitFromSatellite(satellite: Satellite, index: number): PreviewOrbit | undefined {
  const { a, e, i, w, raan, trueAnomaly } = satellite.orbit
  if (typeof a !== 'number' || typeof e !== 'number' || typeof i !== 'number'
    || typeof w !== 'number' || typeof raan !== 'number' || typeof trueAnomaly !== 'number'
    || ![a, e, i, w, raan, trueAnomaly].every(Number.isFinite)
    || e < 0 || e >= 1 || a * 1000 * (1 - e) <= earthRadius) return undefined

  const radius = a * 1000
  const inclination = CesiumMath.toRadians(i)
  const node = CesiumMath.toRadians(raan)
  const argument = CesiumMath.toRadians(w)
  const anomaly = CesiumMath.toRadians(trueAnomaly)
  const cosNode = Math.cos(node), sinNode = Math.sin(node)
  const cosI = Math.cos(inclination), sinI = Math.sin(inclination)
  const cosW = Math.cos(argument), sinW = Math.sin(argument)
  const initialE = 2 * Math.atan2(Math.sqrt(1 - e) * Math.sin(anomaly / 2), Math.sqrt(1 + e) * Math.cos(anomaly / 2))

  return {
    satellite, radius, eccentricity: e, inclination: i, color: colors[index % colors.length]!,
    key: [a, e, i, w, raan].join('/'),
    u: new Cartesian3(cosNode * cosW - sinNode * sinW * cosI,
      sinNode * cosW + cosNode * sinW * cosI, sinW * sinI),
    v: new Cartesian3(-cosNode * sinW - sinNode * cosW * cosI,
      -sinNode * sinW + cosNode * cosW * cosI, cosW * sinI),
    meanAnomaly: initialE - e * Math.sin(initialE),
    meanMotion: Math.sqrt(earthGravity / radius ** 3),
  }
}

export function previewOrbits(scene: Scene): PreviewOrbit[] | undefined {
  if (!scene.satellites.length) return undefined
  if (scene.mode === 'ordinary' && scene.satellites.length !== 1) return undefined
  if (scene.mode === 'proximity' && scene.satellites.length !== 2) return undefined
  if (scene.mode === 'formation' && scene.satellites.length < 2) return undefined
  const orbits: PreviewOrbit[] = []
  for (const satellite of scene.satellites) {
    if (!satellite.configured || satellite.sourceCode || satellite.type === 'external'
      || satellite.orbitType !== 'elements') return undefined
    const orbit = orbitFromSatellite(satellite, orbits.length)
    if (!orbit) return undefined
    orbits.push(orbit)
  }
  return orbits
}

function positionAt(orbit: PreviewOrbit, eccentricAnomaly: number, result = new Cartesian3()) {
  const x = orbit.radius * (Math.cos(eccentricAnomaly) - orbit.eccentricity)
  const y = orbit.radius * Math.sqrt(1 - orbit.eccentricity ** 2) * Math.sin(eccentricAnomaly)
  result.x = orbit.u.x * x + orbit.v.x * y
  result.y = orbit.u.y * x + orbit.v.y * y
  result.z = orbit.u.z * x + orbit.v.z * y
  return result
}

export function previewPosition(orbit: PreviewOrbit, elapsedSeconds: number, chaser: boolean, result?: Cartesian3) {
  // Keep the chaser trailing behind the target along -V so both spacecraft fly & thrust consistently (+V nose, -V exhaust).
  const approach = chaser ? -CesiumMath.toRadians(0.4 + 4 * (1 + Math.cos(elapsedSeconds * Math.PI / 40))) : 0
  const mean = CesiumMath.negativePiToPi(orbit.meanAnomaly + orbit.meanMotion * elapsedSeconds * orbitPreviewSpeed + approach)
  let eccentric = mean
  for (let step = 0; step < 8; step++) {
    const correction = (eccentric - orbit.eccentricity * Math.sin(eccentric) - mean)
      / (1 - orbit.eccentricity * Math.cos(eccentric))
    eccentric -= correction
    if (Math.abs(correction) < 1e-9) break
  }
  return positionAt(orbit, eccentric, result)
}

export function previewVelocity(orbit: PreviewOrbit, elapsedSeconds: number, chaser: boolean, result = new Cartesian3()) {
  const dt = 0.05
  const prev = previewPosition(orbit, Math.max(0, elapsedSeconds - dt), chaser, new Cartesian3())
  const next = previewPosition(orbit, elapsedSeconds + dt, chaser, new Cartesian3())
  const span = Math.max(dt, elapsedSeconds + dt - Math.max(0, elapsedSeconds - dt))
  Cartesian3.subtract(next, prev, result)
  Cartesian3.divideByScalar(result, span, result)
  if (Cartesian3.magnitudeSquared(result) < 1e-3) {
    // Fallback to pure orbital plane tangent normal × radial
    const pos = previewPosition(orbit, elapsedSeconds, chaser, new Cartesian3())
    const normal = Cartesian3.cross(orbit.u, orbit.v, new Cartesian3())
    Cartesian3.cross(normal, pos, result)
  }
  return result
}

export function previewOrbitLine(orbit: PreviewOrbit) {
  return Array.from({ length: 181 }, (_, index) => positionAt(orbit, index * Math.PI / 90))
}
