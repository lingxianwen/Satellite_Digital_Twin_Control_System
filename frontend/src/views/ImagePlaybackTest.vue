<template>
  <div class="image-monitor">
    <header class="topbar">
      <div>
        <h1>卫星图像序列测试</h1>
        <p>{{ selectedSatelliteName }} · {{ mode === 'realtime' ? '实时轮询' : '历史回放' }}</p>
      </div>
      <div class="connection" :class="statusClass">
        <span class="status-dot"></span>
        {{ statusText }}
      </div>
    </header>

    <section class="toolbar">
      <label>
        <span>卫星</span>
        <select v-model="satelliteCode" @change="handleSatelliteChange">
          <option value="">请选择卫星</option>
          <option
            v-for="satellite in satellites"
            :key="satellite.satelliteCode"
            :value="satellite.satelliteCode"
          >
            {{ satellite.satelliteName || satellite.satelliteCode }}
          </option>
        </select>
      </label>

      <div class="mode-switch" role="tablist" aria-label="播放模式">
        <button
          :class="{ active: mode === 'realtime' }"
          type="button"
          @click="switchMode('realtime')"
        >
          实时
        </button>
        <button
          :class="{ active: mode === 'history' }"
          type="button"
          @click="switchMode('history')"
        >
          历史
        </button>
      </div>

      <label>
        <span>帧率</span>
        <select v-model.number="fps" @change="restartFrameTimer">
          <option v-for="value in fpsOptions" :key="value" :value="value">
            {{ value }} FPS
          </option>
        </select>
      </label>

      <template v-if="mode === 'history'">
        <label>
          <span>开始时间</span>
          <input v-model="startTime" type="datetime-local" step="0.001" />
        </label>
        <label>
          <span>结束时间</span>
          <input v-model="endTime" type="datetime-local" step="0.001" />
        </label>
      </template>

      <button
        class="primary-action"
        type="button"
        :disabled="!satelliteCode || loading"
        @click="togglePlayback"
      >
        {{ actionText }}
      </button>
    </section>

    <main class="workspace">
      <section class="viewer">
        <div v-if="currentFrame" class="image-stage">
          <img
            :key="currentFrameKey"
            :src="currentImageUrl"
            alt="卫星 PNG 帧"
            @load="imageLoading = false"
            @error="handleImageError"
          />
          <div v-if="imageLoading" class="stage-message">载入帧...</div>
        </div>
        <div v-else class="empty-stage">
          <strong>暂无图像</strong>
          <span>{{ errorMessage || '等待图像帧数据' }}</span>
        </div>

        <footer class="timeline">
          <div>
            <span class="metric-label">采集时间</span>
            <strong>{{ currentFrame?.captureTime || '-' }}</strong>
          </div>
          <div>
            <span class="metric-label">记录 ID</span>
            <strong>{{ currentFrame?.recordId || '-' }}</strong>
          </div>
          <div>
            <span class="metric-label">当前帧</span>
            <strong>{{ currentPosition }}</strong>
          </div>
          <div>
            <span class="metric-label">播放帧率</span>
            <strong>{{ fps }} FPS</strong>
          </div>
        </footer>
      </section>

      <aside class="sequence-panel">
        <div class="panel-title">
          <span>帧序列</span>
          <strong>{{ playbackFrames.length }}</strong>
        </div>
        <div class="sequence-list">
          <button
            v-for="(frame, index) in playbackFrames"
            :key="`${frame.recordId}-${frame.frameNumber}`"
            type="button"
            :class="{ active: index === frameIndex }"
            @click="jumpToFrame(index)"
          >
            <span>{{ frame.captureTime }}</span>
            <strong>FRAME {{ String(frame.frameNumber).padStart(2, '0') }}</strong>
          </button>
          <div v-if="playbackFrames.length === 0" class="empty-list">没有可播放帧</div>
        </div>
      </aside>
    </main>
  </div>
</template>

<script setup>
import { computed, onMounted, onUnmounted, ref } from 'vue'
const API_BASE = ''
const META_API = `${API_BASE}/api/telemetry/meta/satellites`
const IMAGE_API = `${API_BASE}/api/image-info`

const satellites = ref([])
const satelliteCode = ref('')
const mode = ref('realtime')
const fps = ref(30)
const fpsOptions = [1, 5, 10, 15, 20, 25, 30, 45, 60]
const startTime = ref('')
const endTime = ref('')
const playbackFrames = ref([])
const frameIndex = ref(0)
const playing = ref(false)
const loading = ref(false)
const imageLoading = ref(false)
const errorMessage = ref('')
const lastRealtimeRecordId = ref(null)

let pollTimer = null
let frameTimer = null

const selectedSatelliteName = computed(() => {
  const item = satellites.value.find(satellite => satellite.satelliteCode === satelliteCode.value)
  return item?.satelliteName || satelliteCode.value || '未选择卫星'
})

const currentFrame = computed(() => playbackFrames.value[frameIndex.value] || null)
const currentImageUrl = computed(() => {
  if (!currentFrame.value) return ''
  return `${API_BASE}${currentFrame.value.url}?record=${currentFrame.value.recordId}`
})
const currentFrameKey = computed(() => {
  if (!currentFrame.value) return 'empty'
  return `${currentFrame.value.recordId}-${currentFrame.value.frameNumber}`
})
const currentPosition = computed(() => {
  if (playbackFrames.value.length === 0) return '-'
  return `${frameIndex.value + 1} / ${playbackFrames.value.length}`
})
const actionText = computed(() => {
  if (loading.value) return '加载中...'
  return playing.value ? '停止' : mode.value === 'realtime' ? '开始实时' : '查询并播放'
})
const statusText = computed(() => {
  if (errorMessage.value) return errorMessage.value
  if (loading.value) return 'LOADING'
  if (playing.value) return mode.value === 'realtime' ? 'POLLING' : 'PLAYING'
  return 'IDLE'
})
const statusClass = computed(() => ({
  online: playing.value && !errorMessage.value,
  error: Boolean(errorMessage.value)
}))

function formatLocalInput(date) {
  const pad = (value, width = 2) => String(value).padStart(width, '0')
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}`
    + `T${pad(date.getHours())}:${pad(date.getMinutes())}:${pad(date.getSeconds())}`
    + `.${pad(date.getMilliseconds(), 3)}`
}

function toApiTime(value) {
  let normalized = value.replace('T', ' ')
  if (/^\d{4}-\d{2}-\d{2} \d{2}:\d{2}$/.test(normalized)) {
    normalized += ':00.000'
  } else if (/^\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2}$/.test(normalized)) {
    normalized += '.000'
  } else if (/\.\d{1,2}$/.test(normalized)) {
    normalized = normalized.replace(/\.(\d{1,2})$/, (_, value) => `.${value.padEnd(3, '0')}`)
  }
  return normalized
}

async function loadSatellites() {
  try {
    const [metaResponse, imageResponse] = await Promise.all([
      fetch(META_API),
      fetch(`${IMAGE_API}?limit=200`)
    ])
    if (!metaResponse.ok) throw new Error(`卫星接口 HTTP ${metaResponse.status}`)
    satellites.value = await metaResponse.json()

    let recentImageRecords = []
    if (imageResponse.ok) {
      recentImageRecords = await imageResponse.json()
    }
    const availableCodes = new Set(satellites.value.map(item => item.satelliteCode))
    const recentCode = recentImageRecords.find(record => availableCodes.has(record.satelliteCode))
      ?.satelliteCode

    if (recentCode) {
      satelliteCode.value = recentCode
    } else if (satellites.value.length > 0) {
      satelliteCode.value = satellites.value[0].satelliteCode
    }
  } catch (error) {
    errorMessage.value = error.message || '卫星列表加载失败'
  }
}

function flattenSequences(sequences) {
  return sequences.flatMap(sequence => sequence.frames.map(frame => ({
    ...frame,
    recordId: sequence.recordId,
    satelliteCode: sequence.satelliteCode,
    captureTime: sequence.captureTime
  })))
}

async function pollRealtime() {
  if (!satelliteCode.value || mode.value !== 'realtime') return
  try {
    const params = new URLSearchParams({
      satelliteCode: satelliteCode.value,
      fps: String(fps.value)
    })
    const response = await fetch(`${IMAGE_API}/realtime?${params}`)
    if (response.status === 204) {
      errorMessage.value = `${satelliteCode.value} 暂无实时图像数据库记录`
      return
    }
    if (!response.ok) throw new Error(await readError(response))

    const sequence = await response.json()
    const frames = flattenSequences([sequence])
    if (
      sequence.recordId !== lastRealtimeRecordId.value
      || frames.length !== playbackFrames.value.length
    ) {
      playbackFrames.value = frames
      frameIndex.value = Math.min(frameIndex.value, Math.max(0, frames.length - 1))
      lastRealtimeRecordId.value = sequence.recordId
      errorMessage.value = frames.length
        ? ''
        : sequence.message || '数据库记录存在，但 PNG 文件不可读取'
      imageLoading.value = frames.length > 0
    }
  } catch (error) {
    errorMessage.value = error.message || '实时轮询失败'
  }
}

async function loadHistory() {
  loading.value = true
  errorMessage.value = ''
  try {
    const params = new URLSearchParams({
      satelliteCode: satelliteCode.value,
      startTime: toApiTime(startTime.value),
      endTime: toApiTime(endTime.value),
      fps: String(fps.value)
    })
    const response = await fetch(`${IMAGE_API}/history?${params}`)
    if (!response.ok) throw new Error(await readError(response))

    const sequences = await response.json()
    playbackFrames.value = flattenSequences(sequences)
    frameIndex.value = 0
    imageLoading.value = playbackFrames.value.length > 0
    if (playbackFrames.value.length > 0) {
      errorMessage.value = ''
    } else if (sequences.length === 0) {
      errorMessage.value = `时间范围内没有 ${satelliteCode.value} 的数据库记录`
    } else {
      errorMessage.value = sequences.find(sequence => sequence.message)?.message
        || `查询到 ${sequences.length} 条记录，但 PNG 文件不可读取`
    }
    playing.value = playbackFrames.value.length > 0
    restartFrameTimer()
  } catch (error) {
    playing.value = false
    errorMessage.value = error.message || '历史图像查询失败'
  } finally {
    loading.value = false
  }
}

async function readError(response) {
  try {
    const body = await response.json()
    return body.message || `HTTP ${response.status}`
  } catch {
    return `HTTP ${response.status}`
  }
}

function startRealtime() {
  stopTimers()
  playing.value = true
  errorMessage.value = ''
  lastRealtimeRecordId.value = null
  pollRealtime()
  pollTimer = window.setInterval(pollRealtime, 1000)
  restartFrameTimer()
}

function restartFrameTimer() {
  if (frameTimer) window.clearInterval(frameTimer)
  frameTimer = null
  if (!playing.value) return

  frameTimer = window.setInterval(() => {
    if (playbackFrames.value.length === 0) return
    const next = frameIndex.value + 1
    if (next < playbackFrames.value.length) {
      frameIndex.value = next
    } else if (mode.value === 'realtime') {
      frameIndex.value = 0
    } else {
      playing.value = false
      if (frameTimer) window.clearInterval(frameTimer)
      frameTimer = null
    }
    imageLoading.value = Boolean(currentFrame.value)
  }, Math.max(16, Math.round(1000 / fps.value)))
}

function togglePlayback() {
  if (playing.value) {
    stopPlayback()
  } else if (mode.value === 'realtime') {
    startRealtime()
  } else {
    loadHistory()
  }
}

function stopPlayback() {
  playing.value = false
  stopTimers()
}

function stopTimers() {
  if (pollTimer) window.clearInterval(pollTimer)
  if (frameTimer) window.clearInterval(frameTimer)
  pollTimer = null
  frameTimer = null
}

function switchMode(nextMode) {
  if (mode.value === nextMode) return
  stopPlayback()
  mode.value = nextMode
  playbackFrames.value = []
  frameIndex.value = 0
  errorMessage.value = ''
}

function handleSatelliteChange() {
  stopPlayback()
  playbackFrames.value = []
  frameIndex.value = 0
  lastRealtimeRecordId.value = null
  errorMessage.value = ''
}

function jumpToFrame(index) {
  frameIndex.value = index
  imageLoading.value = true
}

function handleImageError() {
  imageLoading.value = false
  errorMessage.value = 'PNG 帧加载失败'
}

onMounted(async () => {
  const end = new Date()
  const start = new Date(end.getTime() - 5 * 60 * 1000)
  startTime.value = formatLocalInput(start)
  endTime.value = formatLocalInput(end)
  await loadSatellites()
})

onUnmounted(stopTimers)
</script>

<style scoped>
.image-monitor {
  height: 100%;
  min-height: 0;
  display: flex;
  flex-direction: column;
  color: #e5e7eb;
  background: #090d12;
  font-family: "Microsoft YaHei", Arial, sans-serif;
}

.topbar {
  min-height: 64px;
  padding: 10px 20px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  border-bottom: 1px solid #26303b;
  background: #11171e;
}

.topbar h1 {
  margin: 0;
  font-size: 18px;
  letter-spacing: 0;
}

.topbar p {
  margin: 4px 0 0;
  color: #8b98a7;
  font-size: 12px;
}

.connection {
  max-width: 360px;
  display: flex;
  align-items: center;
  gap: 8px;
  color: #9ca3af;
  font-size: 12px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.status-dot {
  width: 8px;
  height: 8px;
  flex: 0 0 auto;
  border-radius: 50%;
  background: #64748b;
}

.connection.online { color: #34d399; }
.connection.online .status-dot { background: #34d399; }
.connection.error { color: #fb7185; }
.connection.error .status-dot { background: #fb7185; }

.toolbar {
  padding: 12px 20px;
  display: flex;
  align-items: end;
  gap: 12px;
  flex-wrap: wrap;
  border-bottom: 1px solid #26303b;
  background: #0d1319;
}

.toolbar label {
  display: grid;
  gap: 5px;
  color: #8b98a7;
  font-size: 11px;
}

.toolbar select,
.toolbar input {
  height: 34px;
  min-width: 150px;
  padding: 0 10px;
  border: 1px solid #344150;
  border-radius: 4px;
  outline: none;
  color: #e5e7eb;
  background: #151d26;
}

.toolbar input { min-width: 215px; }

.mode-switch {
  height: 34px;
  display: flex;
  border: 1px solid #344150;
  border-radius: 4px;
  overflow: hidden;
}

.mode-switch button {
  width: 64px;
  border: 0;
  color: #9ca3af;
  background: #151d26;
  cursor: pointer;
}

.mode-switch button.active {
  color: #ffffff;
  background: #2563eb;
}

.primary-action {
  height: 34px;
  min-width: 112px;
  padding: 0 16px;
  border: 0;
  border-radius: 4px;
  color: #ffffff;
  background: #2563eb;
  cursor: pointer;
}

.primary-action:disabled {
  color: #64748b;
  background: #26303b;
  cursor: not-allowed;
}

.workspace {
  min-height: 0;
  flex: 1;
  display: grid;
  grid-template-columns: minmax(0, 1fr) 260px;
}

.viewer {
  min-width: 0;
  min-height: 0;
  display: flex;
  flex-direction: column;
}

.image-stage,
.empty-stage {
  min-height: 0;
  flex: 1;
  position: relative;
  display: grid;
  place-items: center;
  overflow: hidden;
  background: #05080c;
}

.image-stage img {
  width: 100%;
  height: 100%;
  object-fit: contain;
}

.stage-message {
  position: absolute;
  padding: 7px 10px;
  border-radius: 4px;
  color: #cbd5e1;
  background: rgba(17, 24, 39, 0.9);
  font-size: 12px;
}

.empty-stage {
  gap: 8px;
  align-content: center;
  color: #64748b;
}

.empty-stage strong {
  color: #94a3b8;
  font-size: 18px;
}

.timeline {
  min-height: 70px;
  padding: 10px 18px;
  display: grid;
  grid-template-columns: 2fr 1fr 1fr 1fr;
  align-items: center;
  gap: 16px;
  border-top: 1px solid #26303b;
  background: #11171e;
}

.timeline div {
  min-width: 0;
  display: grid;
  gap: 4px;
}

.timeline strong {
  overflow: hidden;
  color: #f3f4f6;
  font-size: 13px;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.metric-label {
  color: #718096;
  font-size: 10px;
  text-transform: uppercase;
}

.sequence-panel {
  min-width: 0;
  min-height: 0;
  display: flex;
  flex-direction: column;
  border-left: 1px solid #26303b;
  background: #0d1319;
}

.panel-title {
  height: 44px;
  padding: 0 14px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  border-bottom: 1px solid #26303b;
  color: #94a3b8;
  font-size: 12px;
}

.panel-title strong { color: #38bdf8; }

.sequence-list {
  min-height: 0;
  flex: 1;
  padding: 8px;
  overflow-y: auto;
}

.sequence-list button {
  width: 100%;
  min-height: 48px;
  margin-bottom: 4px;
  padding: 7px 9px;
  display: grid;
  gap: 3px;
  border: 1px solid transparent;
  border-radius: 4px;
  text-align: left;
  color: #8290a0;
  background: transparent;
  cursor: pointer;
}

.sequence-list button:hover { background: #151d26; }
.sequence-list button.active {
  border-color: #2563eb;
  color: #dbeafe;
  background: #172554;
}

.sequence-list button span { font-size: 10px; }
.sequence-list button strong { font-size: 12px; }
.empty-list {
  padding: 24px 8px;
  color: #64748b;
  text-align: center;
  font-size: 12px;
}

@media (max-width: 900px) {
  .workspace { grid-template-columns: 1fr; }
  .sequence-panel { display: none; }
  .timeline { grid-template-columns: 1fr 1fr; }
  .toolbar input { min-width: 180px; }
}
</style>
