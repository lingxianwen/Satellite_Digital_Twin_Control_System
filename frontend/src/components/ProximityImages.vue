<template>
  <section class="proximity-images">
    <div v-if="pairOptions.length" class="image-controls">
      <label class="cam-pair-label">拍摄镜头
        <select v-model="selectedCamera">
          <option v-for="p in pairOptions" :key="p.key" :value="p.key">{{ p.label }}</option>
          <option value="main">当前主视角</option>
        </select>
      </label>
      <label v-if="selectedCamera !== 'main'">焦距
        <select v-model.number="fovDeg">
          <option :value="35">广角 35°</option>
          <option :value="18">标准 18°</option>
          <option :value="8">长焦 8°</option>
          <option :value="4">超长焦 4°</option>
        </select>
      </label>
    </div>

    <div class="image-controls">
      <label>模式
        <select v-model="mode">
          <option value="realtime">实时</option>
          <option value="history">历史</option>
        </select>
      </label>
      <label>帧率
        <select v-model.number="fps">
          <option v-for="n in frameRates" :key="n" :value="n">{{ n }} FPS</option>
        </select>
      </label>
      <label class="cam-hud-toggle" title="在真实三维抓帧画面上叠加十字准星与遥测时间戳">
        <input v-model="showHud" type="checkbox">
        <span>HUD</span>
      </label>
      <span class="cam-source-pill" :class="{ sim: usingStageCapture, real: !usingStageCapture && Boolean(currentFrame) }">
        {{ sourcePillText }}
      </span>
    </div>

    <div v-if="mode === 'history'" class="image-controls">
      <label>起始 <input v-model="start" type="datetime-local" step="1"></label>
      <label>结束 <input v-model="end" type="datetime-local" step="1"></label>
    </div>

    <div class="cam-stage">
      <img
        v-if="!usingStageCapture && currentFrame && !imageFailed"
        :src="currentFrame.url"
        alt="卫星相机帧"
        @error="handleRemoteImageError"
      >
      <img
        v-else-if="usingStageCapture && mode === 'history' && recordedFrameUrl"
        :src="recordedFrameUrl"
        alt="历史录制三维帧"
      >
      <canvas
        v-show="usingStageCapture && !(mode === 'history' && recordedFrameUrl)"
        ref="captureCanvas"
        width="640"
        height="360"
        class="cam-canvas"
        aria-label="三维舞台实时抓帧画面"
      ></canvas>
      <div v-if="!hasSource" class="cam-overlay-empty">等待三维舞台就绪</div>
      <div v-else-if="usingStageCapture && mode === 'history' && !recordedFrames.length" class="cam-overlay-empty">
        暂无录制帧，请先在「实时」模式点击「开始实时」采集
      </div>
    </div>

    <div class="image-controls cam-actions">
      <button
        data-action="primary"
        type="button"
        :disabled="!hasSource || (usingStageCapture && mode === 'history' && !recordedFrames.length)"
        @click="playing || loading ? stop() : play()"
      >
        {{ playing || loading ? '停止' : mode === 'history' ? '回放录制帧' : '开始实时' }}
      </button>
      <button
        data-action="secondary"
        type="button"
        :disabled="!hasSource || (!usingStageCapture && !currentFrame)"
        @click="captureSnapshot"
      >抓拍</button>
      <span class="cam-status" role="status">{{ statusText }}</span>
    </div>
  </section>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, shallowRef, watch } from 'vue'
import { platformFetch } from '../utils/platformApi'
import { localDateTime } from '../simulation/model'
import type { ProximityReading } from '../simulation/proximityDisplay'

export interface CameraPairOption {
  key: string
  fromId: string
  toId: string
  label: string
}

const props = withDefaults(defineProps<{
  satelliteCode?: string
  satelliteName?: string
  satelliteId?: string
  reading?: ProximityReading
  firing?: boolean
  altitudeKm?: number
  pairOptions?: CameraPairOption[]
  captureSatPair?: (fromId: string, toId: string, fovDeg: number) => HTMLCanvasElement | null
  captureFrame?: () => HTMLCanvasElement | null
}>(), {
  pairOptions: () => [],
})

const MAX_RECORDED_FRAMES = 120
const frameRates = [1, 5, 10, 15, 20, 25, 30, 45, 60]
const mode = ref<'realtime' | 'history'>('realtime')
const fps = ref(15)
const showHud = ref(true)
const selectedCamera = ref(props.pairOptions[0]?.key || 'main')
const fovDeg = ref(8)
const start = ref(localDateTime(Date.now() - 300_000))
const end = ref(localDateTime(Date.now()))
const playing = ref(false)
const loading = ref(false)
const error = ref('')
const imageFailed = ref(false)
const usingStageCapture = ref(true)
const index = ref(0)
const frames = shallowRef<{ url: string }[]>([])
const recordedFrames = shallowRef<{ url: string; time: number }[]>([])
const captureCanvas = ref<HTMLCanvasElement>()
const frameSeq = ref(0)

const activePair = computed(() =>
  selectedCamera.value === 'main' ? undefined : props.pairOptions.find(p => p.key === selectedCamera.value),
)
const hasSource = computed(() => Boolean(props.captureSatPair || props.captureFrame || props.satelliteCode))
const currentFrame = computed(() => frames.value[index.value])
const recordedFrameUrl = computed(() => recordedFrames.value[index.value]?.url || '')
const displaySatLabel = computed(() => activePair.value?.label || props.satelliteName || props.satelliteCode || props.satelliteId || '3D-STAGE')
const sourcePillText = computed(() => {
  if (!usingStageCapture.value && currentFrame.value && !imageFailed.value) return '远端帧流'
  if (mode.value === 'history') return `已录 ${recordedFrames.value.length} 帧`
  if (activePair.value) return playing.value ? '星间对拍中' : '星载镜头'
  return playing.value ? '3D 实时抓帧' : '3D 舞台抓帧'
})
const statusText = computed(() => {
  if (error.value) return error.value
  if (loading.value) return '正在连接相机…'
  if (usingStageCapture.value) {
    if (mode.value === 'history') {
      return recordedFrames.value.length
        ? `${Math.min(index.value + 1, recordedFrames.value.length)} / ${recordedFrames.value.length}`
        : '尚无历史录制'
    }
    return playing.value ? `抓帧 #${frameSeq.value} · ${fps.value} FPS` : `已就绪 · 缓存 ${recordedFrames.value.length} 帧`
  }
  if (frames.value.length) return `${index.value + 1} / ${frames.value.length}`
  return '点击「开始实时」采集画面'
})

let pollTimer: number | undefined
let frameTimer: number | undefined
let captureTimer: number | undefined
let controller: AbortController | undefined
let sequenceKey = ''
let lastRecordMs = 0

function clearTimers() {
  window.clearTimeout(pollTimer)
  window.clearInterval(frameTimer)
  window.clearInterval(captureTimer)
  frameTimer = undefined
  captureTimer = undefined
}

function stop() {
  controller?.abort()
  controller = undefined
  clearTimers()
  playing.value = false
  loading.value = false
}

function handleRemoteImageError() {
  imageFailed.value = true
  if (playing.value && props.captureFrame) {
    error.value = '远端无 PNG 文件，已切三维实时抓帧'
    startStageCapture()
  }
}

function formatClockMs(tsMs: number) {
  const d = new Date(tsMs)
  const pad = (n: number, len = 2) => String(n).padStart(len, '0')
  return `${pad(d.getHours())}:${pad(d.getMinutes())}:${pad(d.getSeconds())}.${pad(d.getMilliseconds(), 3)}`
}

/** Draw real pixels straight from the live Cesium WebGL canvas (aspect-preserving cover crop). */
function grabStageCanvas(tsMs: number, seq: number, record: boolean): boolean {
  const target = captureCanvas.value
  const pair = activePair.value
  const src = pair && props.captureSatPair
    ? props.captureSatPair(pair.fromId, pair.toId, fovDeg.value)
    : props.captureFrame?.()
  if (!target || !src || src.width === 0 || src.height === 0) return false
  const ctx = target.getContext('2d')
  if (!ctx) return false

  const W = target.width
  const H = target.height
  const srcRatio = src.width / src.height
  const dstRatio = W / H
  let sx = 0, sy = 0, sw = src.width, sh = src.height
  if (srcRatio > dstRatio) {
    sw = src.height * dstRatio
    sx = (src.width - sw) / 2
  } else {
    sh = src.width / dstRatio
    sy = (src.height - sh) / 2
  }

  ctx.drawImage(src, sx, sy, sw, sh, 0, 0, W, H)

  if (showHud.value) {
    ctx.save()
    // Subtle corner brackets
    ctx.strokeStyle = 'rgba(110, 224, 255, 0.7)'
    ctx.lineWidth = 1.5
    const p = 10, cl = 16
    ctx.beginPath()
    ctx.moveTo(p, p + cl); ctx.lineTo(p, p); ctx.lineTo(p + cl, p)
    ctx.moveTo(W - p - cl, p); ctx.lineTo(W - p, p); ctx.lineTo(W - p, p + cl)
    ctx.moveTo(p, H - p - cl); ctx.lineTo(p, H - p); ctx.lineTo(p + cl, H - p)
    ctx.moveTo(W - p - cl, H - p); ctx.lineTo(W - p, H - p); ctx.lineTo(W - p, H - p - cl)
    ctx.stroke()

    // Fine center reticle
    const cx = W * 0.5, cy = H * 0.5
    ctx.strokeStyle = 'rgba(110, 224, 255, 0.52)'
    ctx.lineWidth = 1
    ctx.beginPath()
    ctx.moveTo(cx - 22, cy); ctx.lineTo(cx - 6, cy)
    ctx.moveTo(cx + 6, cy); ctx.lineTo(cx + 22, cy)
    ctx.moveTo(cx, cy - 22); ctx.lineTo(cx, cy - 6)
    ctx.moveTo(cx, cy + 6); ctx.lineTo(cx, cy + 22)
    ctx.stroke()

    // Top & bottom translucent scrim bars for crisp legibility over bright Earth
    ctx.fillStyle = 'rgba(4, 12, 24, 0.56)'
    ctx.fillRect(0, 0, W, 28)
    ctx.fillRect(0, H - 26, W, 26)

    ctx.font = 'bold 12px Consolas, "Microsoft YaHei", monospace'
    ctx.textBaseline = 'middle'
    ctx.textAlign = 'left'
    ctx.fillStyle = '#e0f5ff'
    ctx.fillText(pair ? `SAT-CAM · ${pair.label.slice(0, 14)}` : `3D-CAM · ${displaySatLabel.value.slice(0, 14)}`, 14, 14)

    ctx.textAlign = 'right'
    const dotColor = playing.value ? '#ef4444' : '#38bdf8'
    ctx.fillStyle = dotColor
    ctx.beginPath()
    ctx.arc(W - 156, 14, 3.8, 0, Math.PI * 2)
    ctx.fill()
    ctx.fillStyle = '#e0f5ff'
    ctx.fillText(`${playing.value ? 'LIVE' : 'SNAP'} ${formatClockMs(tsMs)}`, W - 14, 14)

    const r = props.reading
    const alt = props.altitudeKm && props.altitudeKm > 50 ? `${props.altitudeKm.toFixed(0)} km` : '—'
    const leftInfo = r
      ? `RNG ${r.distance < 2000 ? r.distance.toFixed(1) + ' m' : (r.distance / 1000).toFixed(2) + ' km'}  ΔR:${r.relative[0].toFixed(0)} ΔV:${r.relative[1].toFixed(0)} ΔH:${r.relative[2].toFixed(0)}m`
      : `ALT ${alt} · LIVE WEBGL`
    ctx.textAlign = 'left'
    ctx.font = '11px Consolas, monospace'
    ctx.fillStyle = '#bae6fd'
    ctx.fillText(leftInfo, 14, H - 13)

    ctx.textAlign = 'right'
    ctx.fillStyle = props.firing ? '#fb923c' : '#6ee7b7'
    ctx.fillText(`#${String(seq).padStart(5, '0')} · ${props.firing ? 'RCS/BURN' : 'TRACKING'}`, W - 14, H - 13)
    ctx.restore()
  }

  if (record && tsMs - lastRecordMs >= 220) {
    lastRecordMs = tsMs
    try {
      const dataUrl = target.toDataURL('image/jpeg', 0.72)
      const next = [...recordedFrames.value, { url: dataUrl, time: tsMs }]
      if (next.length > MAX_RECORDED_FRAMES) next.shift()
      recordedFrames.value = next
    } catch {
      // Ignore canvas taint or quota errors
    }
  }
  return true
}

function startStageCapture() {
  clearTimers()
  usingStageCapture.value = true
  loading.value = false
  playing.value = true
  error.value = ''

  if (mode.value === 'history') {
    if (!recordedFrames.value.length) {
      playing.value = false
      return
    }
    index.value = 0
    frameTimer = window.setInterval(() => {
      if (index.value + 1 < recordedFrames.value.length) index.value++
      else stop()
    }, Math.max(16, Math.round(1000 / fps.value)))
    return
  }

  const intervalMs = Math.max(16, Math.round(1000 / fps.value))
  const step = () => {
    const now = Date.now()
    const ok = grabStageCanvas(now, frameSeq.value + 1, true)
    if (ok) frameSeq.value++
  }
  step()
  captureTimer = window.setInterval(step, intervalMs)
}

function startRemoteFrames() {
  window.clearInterval(frameTimer)
  if (!playing.value || !frames.value.length || usingStageCapture.value) return
  frameTimer = window.setInterval(() => {
    if (index.value + 1 < frames.value.length) index.value++
    else if (mode.value === 'realtime') index.value = 0
    else stop()
  }, Math.max(16, Math.round(1000 / fps.value)))
}

function frameList(sequences: { recordId: number; frames?: { url?: string }[] }[]) {
  return sequences.flatMap(sequence => (sequence.frames || []).flatMap(frame => {
    if (!frame.url) return []
    const url = new URL(frame.url, window.location.origin)
    if (url.origin !== window.location.origin) return []
    url.searchParams.set('record', String(sequence.recordId))
    return [{ url: url.pathname + url.search }]
  }))
}

function apiTime(time: string) {
  const withSeconds = time.length === 16 ? time + ':00' : time
  return withSeconds.replace('T', ' ') + '.000'
}

async function loadRemoteImages(run: AbortController) {
  const source = mode.value
  const query = new URLSearchParams({ satelliteCode: props.satelliteCode || '', fps: String(fps.value) })
  if (source === 'history') {
    query.set('startTime', apiTime(start.value))
    query.set('endTime', apiTime(end.value))
  }
  try {
    const response = await platformFetch(`/api/image-info/${source}?${query}`, {
      signal: AbortSignal.any([run.signal, AbortSignal.timeout(3500)]),
    })
    if (response.status !== 204 && !response.ok) throw new Error(`HTTP ${response.status}`)
    const payload = response.status === 204 ? undefined : await response.json()
    if (controller !== run) return
    const sequences = payload ? (source === 'history' ? payload : [payload]) : []
    const next = frameList(sequences)
    if (!next.length) {
      error.value = '远端无帧数据，已切三维实时抓帧'
      startStageCapture()
      return
    }
    usingStageCapture.value = false
    error.value = ''
    const key = next.map(frame => frame.url).join('|')
    if (key !== sequenceKey) {
      sequenceKey = key
      index.value = 0
      frames.value = next
      imageFailed.value = false
      startRemoteFrames()
    }
    loading.value = false
    if (source === 'realtime') pollTimer = window.setTimeout(() => void loadRemoteImages(run), 1200)
  } catch {
    if (controller !== run) return
    error.value = '远端图像不可达，已切三维实时抓帧'
    startStageCapture()
  }
}

function play() {
  if (!hasSource.value) return
  stop()
  error.value = ''
  imageFailed.value = false
  sequenceKey = ''
  frames.value = []

  if (!props.satelliteCode || (mode.value === 'history' && recordedFrames.value.length > 0)) {
    startStageCapture()
    return
  }
  if (mode.value === 'history' && (!start.value || !end.value || new Date(start.value) >= new Date(end.value))) {
    error.value = '请选择有效的图像查询时间范围'
    return
  }
  usingStageCapture.value = false
  playing.value = true
  loading.value = true
  controller = new AbortController()
  void loadRemoteImages(controller)
}

function captureSnapshot() {
  const safeName = displaySatLabel.value.replace(/[^a-zA-Z0-9\u4e00-\u9fa5_-]/g, '_')
  if (usingStageCapture.value) {
    if (mode.value === 'history' && recordedFrameUrl.value) {
      const link = document.createElement('a')
      link.href = recordedFrameUrl.value
      link.download = `3d-rec-${safeName}-${index.value + 1}.jpg`
      link.click()
      return
    }
    grabStageCanvas(Date.now(), frameSeq.value || 1, false)
    if (captureCanvas.value) {
      const link = document.createElement('a')
      link.href = captureCanvas.value.toDataURL('image/png')
      link.download = `3d-cam-${safeName}-${frameSeq.value || 1}.png`
      link.click()
    }
  } else if (currentFrame.value) {
    const link = document.createElement('a')
    link.href = currentFrame.value.url
    link.download = `cam-${safeName}-${index.value + 1}.png`
    link.click()
  }
}

onMounted(() => {
  if (props.captureFrame && !props.satelliteCode) {
    usingStageCapture.value = true
    window.setTimeout(() => { grabStageCanvas(Date.now(), 0, false) }, 120)
  }
})

watch(() => props.pairOptions, options => {
  if (options.length && selectedCamera.value !== 'main' && !options.some(o => o.key === selectedCamera.value)) {
    selectedCamera.value = options[0]!.key
  } else if (!options.length) {
    selectedCamera.value = 'main'
  }
})
watch([selectedCamera, fovDeg], () => {
  if (usingStageCapture.value && mode.value === 'realtime') {
    grabStageCanvas(Date.now(), frameSeq.value, false)
  }
})
watch([mode, () => props.satelliteCode, () => props.satelliteId], () => {
  stop()
  error.value = ''
  imageFailed.value = false
  sequenceKey = ''
  frames.value = []
  index.value = 0
  if (props.captureFrame && !props.satelliteCode) {
    usingStageCapture.value = true
    if (mode.value === 'realtime') grabStageCanvas(Date.now(), frameSeq.value, false)
  }
})
watch(fps, () => {
  if (!playing.value) return
  if (usingStageCapture.value) startStageCapture()
  else startRemoteFrames()
})
watch(showHud, () => {
  if (usingStageCapture.value && mode.value === 'realtime' && !playing.value) {
    grabStageCanvas(Date.now(), frameSeq.value, false)
  }
})
watch(currentFrame, () => { imageFailed.value = false })
onBeforeUnmount(stop)
</script>

<style scoped>
.proximity-images { padding: 9px 10px 10px; display: grid; gap: 7px; }
.image-controls { display: flex; align-items: flex-end; flex-wrap: wrap; gap: 7px; font-size: 12px; color: #a3bacd; }
.image-controls label { display: grid; gap: 3px; }
.cam-pair-label { flex: 1; min-width: 150px; }
.cam-pair-label select { width: 100%; }
.image-controls .cam-hud-toggle { display: inline-flex; align-items: center; gap: 4px; padding-bottom: 5px; cursor: pointer; color: #bae6fd; }
.image-controls .cam-hud-toggle input { accent-color: #38bdf8; }
.image-controls :is(input, select, button) {
  border: 1px solid #315574; border-radius: 4px; padding: 4px 7px; color: #deeffb; background: #0c2136; font: inherit; font-size: 12px;
}
.image-controls button { cursor: pointer; }
.image-controls button:disabled { opacity: .5; cursor: default; }
.cam-source-pill {
  margin-left: auto; padding: 2px 7px; border-radius: 999px; font-size: 11px;
  border: 1px solid #315574; background: #0d2236; color: #9ecae6;
}
.cam-source-pill.sim { border-color: rgba(56, 189, 248, 0.55); background: rgba(14, 116, 144, 0.25); color: #7dd3fc; }
.cam-source-pill.real { border-color: rgba(52, 211, 153, 0.55); background: rgba(16, 185, 129, 0.22); color: #6ee7b7; }
.cam-stage { position: relative; border: 1px solid #264866; background: #030812; border-radius: 4px; overflow: hidden; }
img, .cam-canvas { display: block; width: 100%; height: auto; aspect-ratio: 16 / 9; object-fit: contain; background: #030812; }
.cam-overlay-empty {
  position: absolute; inset: 0; display: grid; place-items: center; padding: 12px; text-align: center;
  background: rgba(3, 8, 18, 0.86); color: #97b0c4; font-size: 12px;
}
.cam-actions { align-items: center; }
.cam-status { margin-left: auto; font-size: 11.5px; color: #9dc6e2; font-variant-numeric: tabular-nums; }
</style>
