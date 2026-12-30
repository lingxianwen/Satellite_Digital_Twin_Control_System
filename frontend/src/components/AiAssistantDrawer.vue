<template>
  <div class="ai-assistant-root">
    <button
      v-if="!open"
      type="button"
      class="ai-fab"
      :title="configured ? '打开 AI助手小星（自动填表 / 姿态点火 / 遥测判读）' : '打开 AI助手小星'"
      @click="openDrawer"
    >
      <span class="ai-fab-dot" :class="{ online: configured }"></span>
      <span>AI助手小星</span>
    </button>

    <aside v-if="open" class="ai-drawer" aria-label="AI助手小星">
      <header class="ai-head">
        <div>
          <h3>AI助手小星</h3>
          <p>
            <span class="ai-status-pill" :class="{ online: configured }">
              {{ configured ? '● AI助手小星 在线' : '○ 本地规则回退' }}
            </span>
            <span>自动填表 · 推进点火 · 机械臂 · 遥测判读</span>
          </p>
        </div>
        <button type="button" class="ai-close" aria-label="关闭 AI 助手" @click="open = false">×</button>
      </header>

      <div class="ai-toolbar">
        <label class="ai-sat-select">
          <span>目标卫星</span>
          <select v-model="satelliteId">
            <option value="LOCAL-01">LOCAL-01</option>
            <option value="LOCAL-02">LOCAL-02</option>
            <option value="LOCAL-03">LOCAL-03</option>
            <option value="LOCAL-04">LOCAL-04</option>
          </select>
        </label>
        <label class="ai-upload-btn" :class="{ disabled: recognizing }">
          <input type="file" accept="image/*" hidden :disabled="recognizing" @change="handleRecognizeImage" />
          {{ recognizing ? '识星中…' : '📷 图片识星匹配' }}
        </label>
      </div>

      <nav class="ai-tabs" role="tablist">
        <button
          v-for="item in modes"
          :key="item.key"
          type="button"
          role="tab"
          :aria-selected="mode === item.key"
          :class="{ active: mode === item.key }"
          @click="mode = item.key"
        >
          {{ item.label }}
        </button>
      </nav>

      <div class="ai-body">
        <div class="ai-chips">
          <button
            v-for="example in currentExamples"
            :key="example"
            type="button"
            class="ai-chip"
            @click="prompt = example"
          >
            {{ example }}
          </button>
        </div>

        <form class="ai-form" @submit.prevent="runTask">
          <textarea
            v-model.trim="prompt"
            rows="3"
            :placeholder="currentPlaceholder"
            @keydown.ctrl.enter.prevent="runTask"
          ></textarea>
          <div class="ai-form-actions">
            <span class="ai-hint">Ctrl+Enter 快速发送</span>
            <button type="submit" class="ai-submit" :disabled="loading || !prompt">
              {{ loading ? 'AI助手小星 思考中…' : currentActionText }}
            </button>
          </div>
        </form>

        <p v-if="feedback" class="ai-feedback" :class="{ error: feedbackError }">{{ feedback }}</p>

        <!-- Image recognition result -->
        <section v-if="recognizeResult" class="ai-card">
          <div class="ai-card-head">
            <strong>图片识星结果：{{ recognizeResult.satelliteTypeName }}</strong>
            <span class="ai-badge">置信度 {{ Math.round((recognizeResult.confidence || 0.85) * 100) }}%</span>
          </div>
          <p class="ai-card-desc">{{ recognizeResult.reason }}</p>
          <div class="ai-kv">
            <span>匹配模型：<code>{{ recognizeResult.matchedFile }}</code></span>
            <span>太阳翼角：{{ recognizeResult.wingAngle }}°</span>
          </div>
          <button type="button" class="ai-apply-btn" @click="applyRecognizedModel">
            一键应用至 {{ satelliteId }} 三维模型
          </button>
        </section>

        <!-- Scene auto-fill result -->
        <section v-if="mode === 'scene' && generatedScene" class="ai-card">
          <div class="ai-card-head">
            <strong>{{ generatedScene.name || 'AI 生成仿真场景' }}</strong>
            <span class="ai-badge">{{ providerTag }}</span>
          </div>
          <p class="ai-card-desc">{{ generatedScene.summary || generatedScene.description }}</p>
          <div class="ai-kv">
            <span>模式：{{ generatedScene.mode }}</span>
            <span>域 ID：{{ generatedScene.domainId }}</span>
            <span>卫星数：{{ Array.isArray(generatedScene.satellites) ? generatedScene.satellites.length : 1 }} 颗</span>
          </div>
          <ul v-if="Array.isArray(generatedScene.satellites)" class="ai-list">
            <li v-for="(s, idx) in generatedScene.satellites" :key="idx">
              <strong>{{ s.name }}</strong>（{{ s.code }} · {{ s.modelFile || '默认' }}）
              <small v-if="s.orbit">a={{ s.orbit.a }}km, i={{ s.orbit.i }}°, ν={{ s.orbit.trueAnomaly ?? 0 }}°</small>
            </li>
          </ul>
          <button type="button" class="ai-apply-btn" @click="applyGeneratedScene">
            ✦ 一键自动填表并创建激活场景
          </button>
        </section>

        <!-- Maneuver / Propulsion Ignition / Robotic Arm result -->
        <section v-if="mode === 'maneuver' && generatedManeuver" class="ai-card">
          <div class="ai-card-head">
            <strong>姿态推进与机械臂联动方案</strong>
            <span class="ai-badge">{{ providerTag }}</span>
          </div>
          <p class="ai-card-desc">{{ generatedManeuver.summary }}</p>
          <div class="ai-kv">
            <span>内部透视：{{ generatedManeuver.cutaway ? '开启（展示内部点火）' : '关闭' }}</span>
            <span v-if="generatedManeuver.attitudeDelta">
              转向 Δ：Yaw {{ generatedManeuver.attitudeDelta.yaw ?? 0 }}° / Pitch {{ generatedManeuver.attitudeDelta.pitch ?? 0 }}°
            </span>
          </div>
          <div v-if="generatedManeuver.thrusters" class="ai-tags">
            <span v-if="generatedManeuver.thrusters.main" class="ai-tag fire">🔥 主发动机点火</span>
            <span v-if="generatedManeuver.thrusters.yawPos" class="ai-tag fire">🔥 右偏航 RCS</span>
            <span v-if="generatedManeuver.thrusters.yawNeg" class="ai-tag fire">🔥 左偏航 RCS</span>
            <span v-if="generatedManeuver.thrusters.pitchPos" class="ai-tag fire">🔥 抬头 RCS</span>
            <span v-if="generatedManeuver.thrusters.pitchNeg" class="ai-tag fire">🔥 低头 RCS</span>
          </div>
          <div v-if="generatedManeuver.armPose" class="ai-arm-summary">
            6-DOF 机械臂：底座 {{ generatedManeuver.armPose.baseYaw }}° · 肩 {{ generatedManeuver.armPose.shoulderPitch }}° · 肘 {{ generatedManeuver.armPose.elbowPitch }}° · 腕俯仰 {{ generatedManeuver.armPose.wristPitch }}° · 夹爪 {{ generatedManeuver.armPose.gripper }}°
          </div>
          <button type="button" class="ai-apply-btn" @click="applyGeneratedManeuver">
            ✦ 一键同步至三维视景立即执行
          </button>
        </section>

        <!-- Telemetry diagnosis result -->
        <section v-if="mode === 'telemetry_diagnosis' && generatedDiagnosis" class="ai-card">
          <div class="ai-card-head">
            <strong>{{ satelliteId }} 遥测自动判读报告</strong>
            <span class="ai-badge" :class="generatedDiagnosis.status === '正常' ? 'ok' : 'warn'">
              {{ generatedDiagnosis.status || '已完成' }} · {{ generatedDiagnosis.healthScore ?? 92 }}分
            </span>
          </div>
          <p class="ai-card-desc">{{ generatedDiagnosis.summary }}</p>
          <div v-if="Array.isArray(generatedDiagnosis.keyFindings)" class="ai-subblock">
            <small>关键发现</small>
            <ul class="ai-list"><li v-for="(item, i) in generatedDiagnosis.keyFindings" :key="i">{{ item }}</li></ul>
          </div>
          <div v-if="Array.isArray(generatedDiagnosis.dependencies)" class="ai-subblock">
            <small>上下游依赖关联</small>
            <ul class="ai-list"><li v-for="(item, i) in generatedDiagnosis.dependencies" :key="i">{{ item }}</li></ul>
          </div>
          <div v-if="Array.isArray(generatedDiagnosis.recommendations)" class="ai-subblock">
            <small>处置建议</small>
            <ul class="ai-list"><li v-for="(item, i) in generatedDiagnosis.recommendations" :key="i">{{ item }}</li></ul>
          </div>
        </section>

        <!-- Free Q&A chat history -->
        <section v-if="mode === 'chat' && chatMessages.length" class="ai-chat-log">
          <div v-for="(msg, idx) in chatMessages" :key="idx" class="ai-msg" :class="msg.role">
            <span class="ai-msg-role">{{ msg.role === 'user' ? '操作员' : 'AI助手小星' }}</span>
            <pre>{{ msg.text }}</pre>
          </div>
        </section>
      </div>
    </aside>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { platformJson } from '../utils/platformApi'
import {
  DEFAULT_ARM_POSE,
  IDLE_THRUSTERS,
  publishTwinEvent,
  saveLiveManeuver,
} from '../simulation/digitalTwinBus'
import { builtinSatelliteModel, saveDisplayModel } from '../simulation/satelliteModels'

type Mode = 'scene' | 'maneuver' | 'telemetry_diagnosis' | 'chat'

const route = useRoute()
const router = useRouter()

const open = ref(false)
const configured = ref(false)
const mode = ref<Mode>('scene')
const satelliteId = ref('LOCAL-01')
const prompt = ref('')
const loading = ref(false)
const recognizing = ref(false)
const feedback = ref('')
const feedbackError = ref(false)
const providerTag = ref('AI助手小星')

const generatedScene = ref<Record<string, any> | null>(null)
const generatedManeuver = ref<Record<string, any> | null>(null)
const generatedDiagnosis = ref<Record<string, any> | null>(null)
const recognizeResult = ref<Record<string, any> | null>(null)
const chatMessages = ref<{ role: 'user' | 'assistant'; text: string }[]>([])

const modes: { key: Mode; label: string }[] = [
  { key: 'scene', label: '智能填场景' },
  { key: 'maneuver', label: '点火/机械臂' },
  { key: 'telemetry_diagnosis', label: '遥测判读' },
  { key: 'chat', label: '测控问答' },
]

const examplesByMode: Record<Mode, string[]> = {
  scene: [
    '创建双星抵近维护场景：580km 太阳同步轨道，1颗6自由度机械臂服务星逼近光学观测目标星',
    '新建3星编队对地观测与通信中继协同场景，轨道倾角 97.6°，半长轴 6928 km',
  ],
  maneuver: [
    '开启卫星内部透视，右偏航 30° 并触发推进系统内部管路与主发动机点火',
    '切换在轨服务星构型，展开 6 自由度机械臂至抵近捕获姿态并开启内部透视',
  ],
  telemetry_diagnosis: [
    '结合姿态角、推进压力与电源母线，自动判读当前卫星健康状态与依赖风险',
    '排查载荷温度与处理器负载、星间信号之间的关联异常',
  ],
  chat: [
    '帮我解释当前卫星的姿态与能源遥测是否正常，以及 Grafana 自动化判读怎么看？',
    '在轨服务卫星进行抵近捕获前，应该依次检查哪些遥测参数？',
  ],
}

const currentExamples = computed(() => examplesByMode[mode.value])
const currentPlaceholder = computed(() => ({
  scene: '描述你想要的仿真场景（轨道高度/倾角/卫星数量/协同任务），AI助手小星 自动生成全部表单并一键创建…',
  maneuver: '描述转向方向、内部透视点火或机械臂动作，AI助手小星 生成参数并实时同步至三维视景…',
  telemetry_diagnosis: '输入关注的遥测分系统或异常现象，AI助手小星 结合实时遥测库给出判读结论…',
  chat: '向 AI助手小星 提问（自动带入当前选中卫星实时遥测快照）…',
}[mode.value]))

const currentActionText = computed(() => ({
  scene: '生成场景配置',
  maneuver: '生成联动动作',
  telemetry_diagnosis: '开始自动判读',
  chat: '发送提问',
}[mode.value]))

function setFeedback(text: string, error = false) {
  feedback.value = text
  feedbackError.value = error
}

async function checkStatus() {
  try {
    const res = await platformJson<{ configured: boolean }>('/api/ai/status')
    configured.value = Boolean(res.configured)
  } catch {
    configured.value = false
  }
}

function openDrawer() {
  open.value = true
  void checkStatus()
}

async function runTask() {
  if (!prompt.value || loading.value) return
  loading.value = true
  setFeedback('')
  try {
    if (mode.value === 'chat') {
      const q = prompt.value
      chatMessages.value.push({ role: 'user', text: q })
      prompt.value = ''
      const res = await platformJson<{ reply: string; provider: string }>('/api/ai/chat', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ prompt: q, satellite: satelliteId.value, context: `当前路由: ${route.fullPath}` }),
      })
      providerTag.value = res.provider === 'local-fallback' ? '本地规则引擎' : 'AI助手小星'
      chatMessages.value.push({ role: 'assistant', text: res.reply })
    } else {
      const res = await platformJson<{ config: Record<string, any>; provider: string }>('/api/ai/fill-config', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ target: mode.value, prompt: prompt.value, satellite: satelliteId.value }),
      })
      providerTag.value = res.provider === 'local-fallback' ? '本地规则引擎' : 'AI助手小星'
      if (mode.value === 'scene') generatedScene.value = res.config
      else if (mode.value === 'maneuver') generatedManeuver.value = res.config
      else generatedDiagnosis.value = res.config
      setFeedback(`已由 ${providerTag.value} 生成结构化配置，确认后可一键应用。`)
    }
  } catch (err) {
    setFeedback(`请求失败：${(err as Error).message}`, true)
  } finally {
    loading.value = false
  }
}

async function applyGeneratedScene() {
  if (!generatedScene.value) return
  if (route.path === '/simulation') {
    publishTwinEvent({ type: 'ai:apply-scene', payload: generatedScene.value })
    setFeedback('已推送至仿真场景配置页并自动保存激活。')
  } else {
    sessionStorage.setItem('satellite.ai.pending-scene', JSON.stringify(generatedScene.value))
    await router.push('/simulation')
    setFeedback('已跳转仿真场景配置页并自动填入保存。')
  }
}

async function applyGeneratedManeuver() {
  if (!generatedManeuver.value) return
  const cfg = generatedManeuver.value
  const targetSat = String(cfg.satelliteId || satelliteId.value || 'LOCAL-01')
  if (typeof cfg.modelFile === 'string' && cfg.modelFile.endsWith('.glb')) {
    const base = builtinSatelliteModel(cfg.modelFile, {
      wingAngle: Number(cfg.wingAngle) || 16,
      cutaway: Boolean(cfg.cutaway),
      thrusters: { ...IDLE_THRUSTERS, ...(cfg.thrusters || {}) },
      armPose: { ...DEFAULT_ARM_POSE, ...(cfg.armPose || {}) },
    })
    if (base) saveDisplayModel(targetSat, base)
  }
  saveLiveManeuver({
    satelliteId: targetSat,
    cutaway: Boolean(cfg.cutaway),
    attitudeDelta: {
      roll: Number(cfg.attitudeDelta?.roll) || 0,
      pitch: Number(cfg.attitudeDelta?.pitch) || 0,
      yaw: Number(cfg.attitudeDelta?.yaw) || 0,
    },
    thrusters: { ...IDLE_THRUSTERS, ...(cfg.thrusters || {}) },
    armPose: { ...DEFAULT_ARM_POSE, ...(cfg.armPose || {}) },
    updatedAt: Date.now(),
  })
  publishTwinEvent({ type: 'ai:apply-maneuver', payload: { ...cfg, satelliteId: targetSat } })
  if (route.path !== '/mission') {
    await router.push('/mission')
  }
  setFeedback(`已将姿态转向/推进点火/机械臂动作实时同步至 ${targetSat} 三维视景！`)
}

async function handleRecognizeImage(event: Event) {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  input.value = ''
  if (!file) return
  recognizing.value = true
  setFeedback('')
  try {
    const features = await extractImageFeatures(file)
    const res = await platformJson<Record<string, any>>('/api/ai/recognize-satellite', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ ...features, hint: prompt.value }),
    })
    recognizeResult.value = res
    setFeedback(`已识别为「${res.satelliteTypeName}」，点击下方按钮可立即应用。`)
  } catch (err) {
    setFeedback(`图片识星失败：${(err as Error).message}`, true)
  } finally {
    recognizing.value = false
  }
}

function applyRecognizedModel() {
  if (!recognizeResult.value) return
  const r = recognizeResult.value
  const model = builtinSatelliteModel(String(r.matchedFile || 'earth-observation.glb'), {
    wingAngle: Number(r.wingAngle) || 16,
    scale: Number(r.scale) || 1,
    tint: typeof r.tint === 'string' ? r.tint : '#ffffff',
  })
  if (!model) return
  saveDisplayModel(satelliteId.value, model)
  setFeedback(`已将 ${satelliteId.value} 的三维构型更新为「${model.name}」并同步视景。`)
}

function extractImageFeatures(file: File): Promise<Record<string, unknown>> {
  return new Promise((resolve, reject) => {
    const img = new Image()
    const url = URL.createObjectURL(file)
    img.onload = () => {
      try {
        const w = Math.min(96, img.naturalWidth || 96)
        const h = Math.min(96, img.naturalHeight || 96)
        const canvas = document.createElement('canvas')
        canvas.width = w
        canvas.height = h
        const ctx = canvas.getContext('2d')
        if (!ctx) throw new Error('Canvas 不可用')
        ctx.drawImage(img, 0, 0, w, h)
        const data = ctx.getImageData(0, 0, w, h).data
        let gold = 0, blue = 0, white = 0, fg = 0
        const total = w * h
        for (let i = 0; i < data.length; i += 4) {
          const r = data[i], g = data[i + 1], b = data[i + 2]
          if (r + g + b > 60) fg++
          if (r > 130 && g > 95 && b < 90) gold++
          if (b > 95 && b > r + 15) blue++
          if (r > 190 && g > 190 && b > 190) white++
        }
        resolve({
          fileName: file.name,
          width: img.naturalWidth,
          height: img.naturalHeight,
          aspectRatio: Number(((img.naturalWidth || 1) / Math.max(1, img.naturalHeight || 1)).toFixed(2)),
          goldRatio: Number((gold / total).toFixed(3)),
          solarBlueRatio: Number((blue / total).toFixed(3)),
          whiteRadiatorRatio: Number((white / total).toFixed(3)),
          foregroundCoverage: Number((fg / total).toFixed(3)),
          dominantTint: '#ffffff',
        })
      } catch (e) {
        reject(e)
      } finally {
        URL.revokeObjectURL(url)
      }
    }
    img.onerror = () => { URL.revokeObjectURL(url); reject(new Error('无法读取所选图片')) }
    img.src = url
  })
}

onMounted(() => { void checkStatus() })
</script>

<style scoped>
.ai-assistant-root {
  position: fixed;
  right: 22px;
  bottom: 22px;
  z-index: 2500;
  font-family: "Microsoft YaHei", system-ui, sans-serif;
}
.ai-fab {
  display: inline-flex;
  align-items: center;
  gap: 9px;
  padding: 11px 18px;
  border-radius: 999px;
  border: 1px solid rgba(56, 189, 248, 0.55);
  background: linear-gradient(135deg, rgba(12, 34, 58, 0.96), rgba(14, 116, 144, 0.92));
  color: #f0f9ff;
  font-size: 14px;
  font-weight: 600;
  cursor: pointer;
  box-shadow: 0 10px 30px rgba(2, 132, 199, 0.35);
  transition: transform 0.16s ease, box-shadow 0.16s ease;
}
.ai-fab:hover { transform: translateY(-2px); box-shadow: 0 14px 34px rgba(56, 189, 248, 0.45); }
.ai-fab-dot { width: 9px; height: 9px; border-radius: 50%; background: #94a3b8; }
.ai-fab-dot.online { background: #34d399; box-shadow: 0 0 10px #34d399; }

.ai-drawer {
  width: min(460px, calc(100vw - 28px));
  height: min(760px, calc(100vh - 44px));
  background: rgba(8, 18, 32, 0.97);
  border: 1px solid rgba(56, 189, 248, 0.42);
  border-radius: 14px;
  box-shadow: 0 22px 54px rgba(0, 0, 0, 0.65);
  display: flex;
  flex-direction: column;
  overflow: hidden;
  color: #e2f1fc;
  backdrop-filter: blur(14px);
}
.ai-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  padding: 14px 16px;
  background: linear-gradient(135deg, rgba(14, 165, 233, 0.18), rgba(15, 23, 42, 0.9));
  border-bottom: 1px solid rgba(56, 189, 248, 0.24);
}
.ai-head h3 { margin: 0; font-size: 16px; color: #f0f9ff; }
.ai-head p { margin: 5px 0 0; font-size: 12px; color: #94b8d3; display: flex; flex-wrap: wrap; gap: 8px; align-items: center; }
.ai-status-pill { color: #cbd5e1; font-weight: 600; }
.ai-status-pill.online { color: #34d399; }
.ai-close {
  border: 1px solid rgba(148, 163, 184, 0.35);
  background: rgba(15, 23, 42, 0.7);
  color: #e2e8f0;
  width: 30px;
  height: 30px;
  border-radius: 8px;
  font-size: 18px;
  cursor: pointer;
}
.ai-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding: 10px 14px;
  border-bottom: 1px solid rgba(51, 65, 85, 0.7);
  background: rgba(11, 24, 41, 0.9);
}
.ai-sat-select { display: flex; align-items: center; gap: 8px; font-size: 13px; color: #bae6fd; }
.ai-sat-select select {
  background: #0f2238; border: 1px solid #335c81; color: #f0f9ff;
  border-radius: 6px; padding: 4px 8px; font-size: 13px;
}
.ai-upload-btn {
  padding: 6px 11px; border-radius: 8px; cursor: pointer; font-size: 12.5px;
  background: rgba(56, 189, 248, 0.16); border: 1px solid rgba(56, 189, 248, 0.42); color: #bae6fd;
}
.ai-upload-btn.disabled { opacity: 0.55; pointer-events: none; }

.ai-tabs {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 4px;
  padding: 8px 12px;
  background: #0b1626;
  border-bottom: 1px solid rgba(51, 65, 85, 0.7);
}
.ai-tabs button {
  border: 1px solid transparent;
  background: transparent;
  color: #94a3b8;
  padding: 7px 4px;
  border-radius: 7px;
  font-size: 12.5px;
  cursor: pointer;
}
.ai-tabs button.active {
  background: rgba(14, 165, 233, 0.22);
  border-color: rgba(56, 189, 248, 0.5);
  color: #f0f9ff;
  font-weight: 600;
}

.ai-body {
  flex: 1;
  overflow: auto;
  padding: 12px 14px 16px;
  display: flex;
  flex-direction: column;
  gap: 11px;
}
.ai-chips { display: flex; flex-direction: column; gap: 6px; }
.ai-chip {
  text-align: left;
  padding: 7px 10px;
  border-radius: 8px;
  border: 1px solid rgba(56, 189, 248, 0.24);
  background: rgba(15, 34, 56, 0.75);
  color: #bae6fd;
  font-size: 12px;
  line-height: 1.4;
  cursor: pointer;
}
.ai-chip:hover { border-color: rgba(56, 189, 248, 0.6); background: rgba(14, 116, 144, 0.25); }

.ai-form textarea {
  width: 100%;
  resize: vertical;
  border-radius: 9px;
  border: 1px solid #2c4a6b;
  background: #0d1d31;
  color: #f0f9ff;
  padding: 9px 11px;
  font-size: 13px;
  line-height: 1.5;
  outline: none;
}
.ai-form textarea:focus { border-color: #38bdf8; }
.ai-form-actions { display: flex; align-items: center; justify-content: space-between; margin-top: 8px; }
.ai-hint { font-size: 11.5px; color: #7c98b3; }
.ai-submit {
  padding: 8px 16px; border-radius: 8px; border: 0;
  background: linear-gradient(135deg, #0284c7, #0ea5e9);
  color: #fff; font-weight: 600; font-size: 13px; cursor: pointer;
}
.ai-submit:disabled { opacity: 0.5; cursor: not-allowed; }

.ai-feedback {
  margin: 0; padding: 8px 10px; border-radius: 8px; font-size: 12.5px;
  background: rgba(16, 185, 129, 0.14); border: 1px solid rgba(52, 211, 153, 0.4); color: #a7f3d0;
}
.ai-feedback.error {
  background: rgba(239, 68, 68, 0.14); border-color: rgba(248, 113, 113, 0.45); color: #fecaca;
}

.ai-card {
  padding: 12px;
  border-radius: 10px;
  background: rgba(15, 31, 50, 0.92);
  border: 1px solid rgba(56, 189, 248, 0.34);
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.ai-card-head { display: flex; justify-content: space-between; align-items: center; gap: 8px; }
.ai-card-head strong { color: #f0f9ff; font-size: 14px; }
.ai-badge {
  font-size: 11.5px; padding: 2px 8px; border-radius: 999px;
  background: rgba(56, 189, 248, 0.18); color: #7dd3fc; white-space: nowrap;
}
.ai-badge.ok { background: rgba(16, 185, 129, 0.22); color: #6ee7b7; }
.ai-badge.warn { background: rgba(245, 158, 11, 0.24); color: #fcd34d; }
.ai-card-desc { margin: 0; font-size: 12.5px; color: #cbd5e1; line-height: 1.5; }
.ai-kv { display: flex; flex-wrap: wrap; gap: 10px; font-size: 12px; color: #93c5fd; }
.ai-list { margin: 0; padding-left: 18px; font-size: 12.5px; color: #dbeafe; line-height: 1.55; }
.ai-list small { display: block; color: #94a3b8; font-family: Consolas, monospace; }
.ai-tags { display: flex; flex-wrap: wrap; gap: 6px; }
.ai-tag.fire {
  padding: 3px 8px; border-radius: 999px; font-size: 12px;
  background: rgba(249, 115, 22, 0.2); border: 1px solid rgba(251, 146, 60, 0.5); color: #fed7aa;
}
.ai-arm-summary { font-size: 12px; color: #bae6fd; background: rgba(8, 18, 32, 0.7); padding: 7px 9px; border-radius: 6px; }
.ai-subblock small { display: block; color: #7dd3fc; font-weight: 600; margin-bottom: 3px; }
.ai-apply-btn {
  margin-top: 4px; width: 100%; padding: 9px 12px; border-radius: 8px; border: 0;
  background: linear-gradient(135deg, #059669, #0ea5e9);
  color: #fff; font-weight: 600; font-size: 13px; cursor: pointer;
}
.ai-apply-btn:hover { filter: brightness(1.08); }

.ai-chat-log { display: flex; flex-direction: column; gap: 8px; }
.ai-msg { padding: 9px 11px; border-radius: 9px; font-size: 12.5px; line-height: 1.55; }
.ai-msg.user { background: rgba(14, 116, 144, 0.25); border: 1px solid rgba(56, 189, 248, 0.35); }
.ai-msg.assistant { background: rgba(15, 28, 46, 0.95); border: 1px solid rgba(71, 85, 105, 0.55); }
.ai-msg-role { display: block; font-size: 11px; color: #7dd3fc; margin-bottom: 4px; font-weight: 600; }
.ai-msg pre { margin: 0; white-space: pre-wrap; word-break: break-word; font-family: inherit; }
</style>
