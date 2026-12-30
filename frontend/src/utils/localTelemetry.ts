import { platformJson } from './platformApi'

export type LocalSatellite = {
  id: string
  satelliteCode: string
  satelliteName: string
  bucket: string
  local: true
  apids: { apid: string; sourcePacketName: string }[]
}

export type LocalPacket = {
  Satellite: string
  _APID: string
  _TIME: string
  _PARAMS: Record<string, { value: number; paramName: string; unit: string }>
}

type DatabaseBatch = { samples: number; batchSamples: number; durationMs: number; lastSampleMs: number }
export type LocalSnapshot = {
  cursor: number
  packets: LocalPacket[]
  database: DatabaseBatch
  queryMs: number
  sampleCount: number
}

const root = '/api/telemetry/local'
export const isLocalSatellite = (value: string) => /^LOCAL-0[1-4]$/.test(value)
export const readLocalSatellites = (signal?: AbortSignal) => platformJson<LocalSatellite[]>(root + '/satellites', { signal })

export function readLocalSnapshots(after = 0, satellite = '', limit = 60, signal?: AbortSignal) {
  const query = new URLSearchParams({ after: String(after), limit: String(limit) })
  if (satellite) query.set('satellite', satellite)
  return platformJson<Record<string, LocalSnapshot>>(root + '/snapshot?' + query, { signal })
}

export function readLocalHistory(satellite: string, start: string | number, end: string | number, signal?: AbortSignal) {
  const query = new URLSearchParams({
    satellite, start: String(new Date(start).getTime()), end: String(new Date(end).getTime()),
  })
  return platformJson<LocalSnapshot>(root + '/history?' + query, { signal })
}

export function localTelemetryStream(onData: (data: Record<string, LocalSnapshot>) => void,
  onError: (error: Error) => void, options: { satellite?: string; fromNow?: boolean } = {}) {
  const lifecycle = new AbortController()
  let cursor = options.fromNow ? Date.now() : 0
  let next: ReturnType<typeof setTimeout>
  async function poll() {
    try {
      const signal = AbortSignal.any([lifecycle.signal, AbortSignal.timeout(4000)])
      const snapshot = await readLocalSnapshots(cursor, options.satellite, cursor ? 120 : 60, signal)
      if (lifecycle.signal.aborted) return
      cursor = Math.max(cursor, ...Object.values(snapshot).map(item => item.cursor))
      onData(snapshot)
    } catch (error) {
      if (!lifecycle.signal.aborted) onError(error as Error)
    } finally {
      if (!lifecycle.signal.aborted) next = setTimeout(poll, 1000)
    }
  }
  void poll()
  return () => {
    lifecycle.abort()
    clearTimeout(next)
  }
}

