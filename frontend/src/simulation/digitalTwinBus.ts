import type { SatelliteModel } from './satelliteModels'
import { isDemoMode } from '../utils/assetUrl'

export interface RoboticArmPose {
  baseYaw: number       // -120 .. 120 deg
  shoulderPitch: number // -75 .. 75 deg
  elbowPitch: number    // -110 .. 110 deg
  wristPitch: number    // -90 .. 90 deg
  wristRoll: number     // -180 .. 180 deg
  gripper: number       // 0 (closed) .. 42 (open) deg
}

export interface ThrusterState {
  main: boolean
  yawPos: boolean
  yawNeg: boolean
  pitchPos: boolean
  pitchNeg: boolean
}

export interface LiveManeuverState {
  satelliteId: string
  cutaway: boolean
  attitudeDelta: { roll: number; pitch: number; yaw: number }
  thrusters: ThrusterState
  armPose: RoboticArmPose
  updatedAt: number
}

export const DEFAULT_ARM_POSE: RoboticArmPose = {
  baseYaw: 12,
  shoulderPitch: -26,
  elbowPitch: 48,
  wristPitch: -24,
  wristRoll: 0,
  gripper: 18,
}

export const ARM_PRESETS: Record<string, { label: string; pose: RoboticArmPose }> = {
  stowed: {
    label: '收拢待机',
    pose: { baseYaw: -20, shoulderPitch: -58, elbowPitch: 102, wristPitch: -42, wristRoll: 0, gripper: 4 },
  },
  ready: {
    label: '展开探测',
    pose: { baseYaw: 12, shoulderPitch: -26, elbowPitch: 48, wristPitch: -24, wristRoll: 0, gripper: 20 },
  },
  grapple: {
    label: '抵近捕获',
    pose: { baseYaw: -14, shoulderPitch: 16, elbowPitch: -18, wristPitch: 8, wristRoll: 35, gripper: 36 },
  },
  refuel: {
    label: '对接加注',
    pose: { baseYaw: -24, shoulderPitch: 24, elbowPitch: -34, wristPitch: 14, wristRoll: 90, gripper: 8 },
  },
}

export const IDLE_THRUSTERS: ThrusterState = {
  main: false,
  yawPos: false,
  yawNeg: false,
  pitchPos: false,
  pitchNeg: false,
}

export type TwinEvent =
  | { type: 'model:updated'; satelliteId: string; model: SatelliteModel }
  | { type: 'scene:updated'; sceneId?: string }
  | { type: 'runtime:updated'; sceneId: string; runtime?: Record<string, unknown> | null }
  | { type: 'maneuver:updated'; state: LiveManeuverState }
  | { type: 'ai:apply-scene'; payload: Record<string, unknown> }
  | { type: 'ai:apply-maneuver'; payload: Record<string, unknown> }
  | { type: 'ai:apply-command'; payload: Record<string, unknown> }

const CHANNEL_NAME = 'satellite-digital-twin-sync-v1'
const MANEUVER_STORAGE_PREFIX = 'satellite.live-maneuver.v1:'

let channel: BroadcastChannel | null = null
let eventSource: EventSource | null = null
let sseRetryTimer: number | null = null
const listeners = new Set<(event: TwinEvent) => void>()

function emitLocal(event: TwinEvent) {
  for (const fn of listeners) fn(event)
}

function connectSse() {
  if (isDemoMode) return
  if (typeof window === 'undefined' || typeof EventSource === 'undefined') return
  if (eventSource || sseRetryTimer !== null) return
  try {
    const source = new EventSource('/api/simulation/events', { withCredentials: true })
    eventSource = source
    source.addEventListener('twin', (ev: MessageEvent<string>) => {
      try {
        const envelope = JSON.parse(ev.data) as { type?: string; payload?: Record<string, unknown> }
        if (!envelope?.type) return
        if (envelope.type === 'maneuver:updated' && envelope.payload) {
          const p = envelope.payload
          const state: LiveManeuverState = {
            satelliteId: String(p.satelliteId || ''),
            cutaway: Boolean(p.cutaway),
            attitudeDelta: {
              roll: Number((p.attitudeDelta as Record<string, unknown> | undefined)?.roll) || 0,
              pitch: Number((p.attitudeDelta as Record<string, unknown> | undefined)?.pitch) || 0,
              yaw: Number((p.attitudeDelta as Record<string, unknown> | undefined)?.yaw) || 0,
            },
            thrusters: { ...IDLE_THRUSTERS, ...((p.thrusters as Partial<ThrusterState> | undefined) || {}) },
            armPose: { ...DEFAULT_ARM_POSE, ...((p.armPose as Partial<RoboticArmPose> | undefined) || {}) },
            updatedAt: Number(p.updatedAt) || Date.now(),
          }
          try {
            localStorage.setItem(MANEUVER_STORAGE_PREFIX + state.satelliteId, JSON.stringify(state))
          } catch {
            // ignore storage errors
          }
          emitLocal({ type: 'maneuver:updated', state })
        } else if (envelope.type === 'runtime:updated' && envelope.payload) {
          const sceneId = String(envelope.payload.sceneId || '')
          const runtime = (envelope.payload.runtime as Record<string, unknown> | null | undefined) ?? null
          if (sceneId) emitLocal({ type: 'runtime:updated', sceneId, runtime })
        } else if (envelope.type === 'scene:updated') {
          const sceneId = envelope.payload?.sceneId ? String(envelope.payload.sceneId) : undefined
          emitLocal({ type: 'scene:updated', sceneId })
        }
      } catch {
        // ignore malformed SSE packet
      }
    })
    source.onerror = () => {
      source.close()
      if (eventSource === source) eventSource = null
      if (listeners.size > 0 && sseRetryTimer === null) {
        sseRetryTimer = window.setTimeout(() => {
          sseRetryTimer = null
          connectSse()
        }, 6000)
      }
    }
  } catch {
    eventSource = null
  }
}

function ensureChannel() {
  if (typeof window === 'undefined') return null
  if (!channel && 'BroadcastChannel' in window) {
    channel = new BroadcastChannel(CHANNEL_NAME)
    channel.onmessage = (ev: MessageEvent<TwinEvent>) => {
      if (!ev.data || typeof ev.data !== 'object') return
      emitLocal(ev.data)
    }
  }
  return channel
}

export function publishTwinEvent(event: TwinEvent) {
  ensureChannel()?.postMessage(event)
  emitLocal(event)
}

export function subscribeTwinEvents(fn: (event: TwinEvent) => void): () => void {
  ensureChannel()
  connectSse()
  listeners.add(fn)
  return () => { listeners.delete(fn) }
}

export function saveLiveManeuver(state: LiveManeuverState) {
  try {
    localStorage.setItem(MANEUVER_STORAGE_PREFIX + state.satelliteId, JSON.stringify(state))
  } catch {
    // Ignore storage quota issues
  }
  publishTwinEvent({ type: 'maneuver:updated', state })
}

export function readLiveManeuver(satelliteId: string): LiveManeuverState {
  try {
    const raw = localStorage.getItem(MANEUVER_STORAGE_PREFIX + satelliteId)
    if (raw) {
      const parsed = JSON.parse(raw) as Partial<LiveManeuverState>
      return {
        satelliteId,
        cutaway: Boolean(parsed.cutaway),
        attitudeDelta: {
          roll: Number(parsed.attitudeDelta?.roll) || 0,
          pitch: Number(parsed.attitudeDelta?.pitch) || 0,
          yaw: Number(parsed.attitudeDelta?.yaw) || 0,
        },
        thrusters: { ...IDLE_THRUSTERS, ...(parsed.thrusters || {}) },
        armPose: { ...DEFAULT_ARM_POSE, ...(parsed.armPose || {}) },
        updatedAt: Number(parsed.updatedAt) || Date.now(),
      }
    }
  } catch {
    // Use defaults
  }
  return {
    satelliteId,
    cutaway: false,
    attitudeDelta: { roll: 0, pitch: 0, yaw: 0 },
    thrusters: { ...IDLE_THRUSTERS },
    armPose: { ...DEFAULT_ARM_POSE },
    updatedAt: 0,
  }
}
