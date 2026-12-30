<template>
  <dialog ref="dialog" class="model-dialog" aria-label="卫星模型" @close="emit('close')">
    <header class="model-dialog-header">
      <div>
        <h2>{{ title }}</h2>
        <p>{{ current.name }} · {{ cutaway ? '内部子系统透视模式' : '外部热控包覆模式' }}</p>
      </div>
      <button data-action="secondary" type="button" aria-label="关闭模型窗口" @click="dialog?.close()">关闭</button>
    </header>
    <div class="model-dialog-main" :class="{ editing: editable }">
      <div class="model-dialog-preview">
        <SatelliteModelViewport
          v-if="shown"
          :model="current"
          :attitude="effectiveAttitude"
          :cutaway-prop="cutaway"
          :thrusters-prop="thrusters"
          :arm-pose-prop="armPose"
          @update:cutaway="cutaway = $event"
        />
      </div>

      <form v-if="editable" class="model-edit-form" @submit.prevent="apply">
        <!-- 模型选择（内置 + 用户上传自定义 GLB） -->
        <section class="panel-group">
          <label class="model-choice">模型构型
            <select v-model="file">
              <option v-if="!builtinSatelliteModel(model.file) && !customModels.some(c => `custom:${c.id}` === model.file)" :value="model.file">
                {{ model.name }}
              </option>
              <optgroup label="内置高精度卫星">
                <option v-for="item in builtinSatelliteModels" :key="item.file" :value="item.file">{{ item.name }}</option>
              </optgroup>
              <optgroup v-if="customModels.length" label="自定义上传 GLB 模型">
                <option v-for="c in customModels" :key="c.id" :value="`custom:${c.id}`">{{ c.name }} ({{ c.fileName }})</option>
              </optgroup>
            </select>
          </label>

          <!-- 自定义 GLB 上传 & 图片识星 -->
          <div class="upload-row">
            <label class="upload-btn">
              <span>{{ uploadingGlb ? '上传中…' : '＋ 上传自定义 GLB' }}</span>
              <input type="file" accept=".glb" :disabled="uploadingGlb" @change="handleGlbUpload">
            </label>
            <label class="upload-btn ai-btn">
              <span>{{ recognizingImg ? '识别中…' : '📷 图片识星匹配' }}</span>
              <input type="file" accept="image/*" :disabled="recognizingImg" @change="handleImageRecognize">
            </label>
          </div>
          <p v-if="toolMessage" :class="['tool-msg', { error: toolError }]">{{ toolMessage }}</p>
        </section>

        <!-- 外观比例/色调/太阳翼 -->
        <section class="panel-group">
          <SatelliteAppearanceFields v-model="appearance" :articulated="current.articulated" />
        </section>

        <!-- 内部透视 & 转向推进系统联动点火 -->
        <section v-if="current.articulated" class="panel-group">
          <h4>内部结构与推进点火联动</h4>
          <label class="check-row">
            <input v-model="cutaway" type="checkbox">
            <span>开启外壳透视（展示贮箱、飞轮、OBC、管路点火）</span>
          </label>
          <div class="thruster-grid">
            <button type="button" :class="{ active: thrusters.yawNeg }" @click="triggerTurn('yawNeg')">↺ 左偏航点火</button>
            <button type="button" :class="{ active: thrusters.yawPos }" @click="triggerTurn('yawPos')">↻ 右偏航点火</button>
            <button type="button" :class="{ active: thrusters.pitchPos }" @click="triggerTurn('pitchPos')">↑ 抬头俯仰点火</button>
            <button type="button" :class="{ active: thrusters.pitchNeg }" @click="triggerTurn('pitchNeg')">↓ 低头俯仰点火</button>
            <button type="button" class="span-2" :class="{ active: thrusters.main }" @click="toggleMainThruster">
              🔥 {{ thrusters.main ? '关闭主发动机点火' : '主发动机变轨点火' }}
            </button>
          </div>
        </section>

        <!-- 6 自由度机械臂关节实时控制 -->
        <section v-if="current.hasArm" class="panel-group">
          <h4>6-DOF 机械臂关节动作</h4>
          <div class="arm-presets">
            <button v-for="(preset, key) in ARM_PRESETS" :key="key" type="button" @click="applyArmPreset(key)">
              {{ preset.label }}
            </button>
          </div>
          <div class="arm-sliders">
            <label><span>基座偏航 <output>{{ armPose.baseYaw }}°</output></span><input v-model.number="armPose.baseYaw" type="range" min="-120" max="120"></label>
            <label><span>肩关节俯仰 <output>{{ armPose.shoulderPitch }}°</output></span><input v-model.number="armPose.shoulderPitch" type="range" min="-75" max="75"></label>
            <label><span>肘关节折展 <output>{{ armPose.elbowPitch }}°</output></span><input v-model.number="armPose.elbowPitch" type="range" min="-110" max="110"></label>
            <label><span>腕关节俯仰 <output>{{ armPose.wristPitch }}°</output></span><input v-model.number="armPose.wristPitch" type="range" min="-90" max="90"></label>
            <label><span>腕部旋转 <output>{{ armPose.wristRoll }}°</output></span><input v-model.number="armPose.wristRoll" type="range" min="-180" max="180"></label>
            <label><span>三爪开合 <output>{{ armPose.gripper }}°</output></span><input v-model.number="armPose.gripper" type="range" min="0" max="42"></label>
          </div>
        </section>

        <div class="model-dialog-actions">
          <button data-action="secondary" v-if="baseline" type="button" @click="reset">恢复默认</button>
          <button data-action="primary" type="submit" class="primary">同步应用到视景</button>
        </div>
      </form>
    </div>
  </dialog>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import SatelliteAppearanceFields from './SatelliteAppearanceFields.vue'
import SatelliteModelViewport from './SatelliteModelViewport.vue'
import {
  builtinSatelliteModel, builtinSatelliteModels, customSatelliteModel,
  listCustomModels, modelAppearance, uploadCustomModel,
} from '../simulation/satelliteModels'
import type { CustomModelRecord, SatelliteModel } from '../simulation/satelliteModels'
import { ARM_PRESETS, DEFAULT_ARM_POSE, IDLE_THRUSTERS } from '../simulation/digitalTwinBus'
import type { RoboticArmPose, ThrusterState } from '../simulation/digitalTwinBus'
import { platformJson } from '../utils/platformApi'

const props = defineProps<{
  model: SatelliteModel
  title: string
  editable?: boolean
  baseline?: SatelliteModel
  attitude?: { roll: number; pitch: number; yaw: number }
}>()
const emit = defineEmits<{ apply: [model: SatelliteModel]; reset: []; close: [] }>()

const file = ref(props.model.file)
const appearance = ref(modelAppearance(props.model.appearance))
const cutaway = ref(Boolean(props.model.appearance.cutaway))
const thrusters = reactive<ThrusterState>({ ...IDLE_THRUSTERS, ...(props.model.appearance.thrusters || {}) })
const armPose = reactive<RoboticArmPose>({ ...DEFAULT_ARM_POSE, ...(props.model.appearance.armPose || {}) })
const turnOffset = reactive({ roll: 0, pitch: 0, yaw: 0 })

const customModels = ref<CustomModelRecord[]>([])
const uploadingGlb = ref(false)
const recognizingImg = ref(false)
const toolMessage = ref('')
const toolError = ref(false)

const dialog = ref<HTMLDialogElement>()
const shown = ref(false)

const effectiveAttitude = computed(() => ({
  roll: (props.attitude?.roll || 0) + turnOffset.roll,
  pitch: (props.attitude?.pitch || 0) + turnOffset.pitch,
  yaw: (props.attitude?.yaw || 0) + turnOffset.yaw,
}))

const current = computed<SatelliteModel>(() => {
  let selected: SatelliteModel = props.model
  if (file.value !== props.model.file) {
    if (file.value.startsWith('custom:')) {
      const id = file.value.slice('custom:'.length)
      const rec = customModels.value.find(c => c.id === id)
      if (rec) selected = customSatelliteModel(rec)
    } else {
      selected = builtinSatelliteModel(file.value) ?? props.model
    }
  }
  return {
    ...selected,
    appearance: modelAppearance({
      ...appearance.value,
      cutaway: cutaway.value,
      armPose: { ...armPose },
      thrusters: { ...thrusters },
    }),
  }
})

function triggerTurn(axis: 'yawPos' | 'yawNeg' | 'pitchPos' | 'pitchNeg') {
  const next = !thrusters[axis]
  thrusters.yawPos = false
  thrusters.yawNeg = false
  thrusters.pitchPos = false
  thrusters.pitchNeg = false
  thrusters[axis] = next
  if (next) {
    cutaway.value = true
    turnOffset.yaw = axis === 'yawPos' ? 28 : axis === 'yawNeg' ? -28 : 0
    turnOffset.pitch = axis === 'pitchPos' ? 18 : axis === 'pitchNeg' ? -18 : 0
  } else {
    turnOffset.yaw = 0
    turnOffset.pitch = 0
  }
}

function toggleMainThruster() {
  thrusters.main = !thrusters.main
  if (thrusters.main) cutaway.value = true
}

function applyArmPreset(key: string) {
  const preset = ARM_PRESETS[key]
  if (preset) Object.assign(armPose, preset.pose)
}

async function loadCustomModels() {
  try {
    customModels.value = await listCustomModels()
  } catch {
    customModels.value = []
  }
}

async function handleGlbUpload(event: Event) {
  const input = event.target as HTMLInputElement
  const picked = input.files?.[0]
  input.value = ''
  if (!picked) return
  if (!picked.name.toLowerCase().endsWith('.glb')) {
    toolMessage.value = '仅支持标准二进制 glTF (.glb) 模型文件'
    toolError.value = true
    return
  }
  uploadingGlb.value = true
  toolMessage.value = ''
  toolError.value = false
  try {
    const rec = await uploadCustomModel(picked, picked.name.replace(/\.glb$/i, ''))
    await loadCustomModels()
    file.value = `custom:${rec.id}`
    toolMessage.value = `已上传并加载自定义模型「${rec.name}」，点击下方按钮即可同步到三维视景`
  } catch (err) {
    toolMessage.value = (err as Error).message || '模型上传失败'
    toolError.value = true
  } finally {
    uploadingGlb.value = false
  }
}

/** Extract compact client-side visual features (aspect, dominant hues, gold/blue/metallic ratio) for AI satellite matching. */
async function extractImageFeatures(imgFile: File) {
  const url = URL.createObjectURL(imgFile)
  try {
    const img = await new Promise<HTMLImageElement>((resolve, reject) => {
      const el = new Image()
      el.onload = () => resolve(el)
      el.onerror = reject
      el.src = url
    })
    const canvas = document.createElement('canvas')
    canvas.width = 96
    canvas.height = 96
    const ctx = canvas.getContext('2d')!
    ctx.drawImage(img, 0, 0, 96, 96)
    const { data } = ctx.getImageData(0, 0, 96, 96)
    let rSum = 0, gSum = 0, bSum = 0, goldPx = 0, bluePx = 0, whitePx = 0, brightPx = 0
    for (let i = 0; i < data.length; i += 4) {
      const r = data[i]!, g = data[i + 1]!, b = data[i + 2]!
      rSum += r; gSum += g; bSum += b
      if (r > 130 && g > 95 && b < 90 && r > b + 45) goldPx++
      if (b > 95 && b > r + 25) bluePx++
      if (r > 180 && g > 180 && b > 180) whitePx++
      if (r + g + b > 110) brightPx++
    }
    const total = data.length / 4
    const hex = '#' + [rSum / total, gSum / total, bSum / total]
      .map(v => Math.min(255, Math.max(96, Math.round(v * 1.15))).toString(16).padStart(2, '0')).join('')
    return {
      fileName: imgFile.name,
      width: img.naturalWidth,
      height: img.naturalHeight,
      aspectRatio: Number((img.naturalWidth / Math.max(1, img.naturalHeight)).toFixed(2)),
      goldRatio: Number((goldPx / total).toFixed(3)),
      solarBlueRatio: Number((bluePx / total).toFixed(3)),
      whiteRadiatorRatio: Number((whitePx / total).toFixed(3)),
      foregroundCoverage: Number((brightPx / total).toFixed(3)),
      dominantTint: hex,
    }
  } finally {
    URL.revokeObjectURL(url)
  }
}

async function handleImageRecognize(event: Event) {
  const input = event.target as HTMLInputElement
  const picked = input.files?.[0]
  input.value = ''
  if (!picked) return
  recognizingImg.value = true
  toolMessage.value = '正在提取卫星图像构型特征并调用 AI 匹配…'
  toolError.value = false
  try {
    const features = await extractImageFeatures(picked)
    const res = await platformJson<{
      matchedFile: string
      satelliteTypeName: string
      confidence: number
      wingAngle: number
      scale: number
      tint: string
      reason: string
    }>('/api/ai/recognize-satellite', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(features),
    })
    if (builtinSatelliteModel(res.matchedFile)) {
      file.value = res.matchedFile
      appearance.value = modelAppearance({
        ...appearance.value,
        scale: res.scale || 1,
        wingAngle: res.wingAngle ?? 15,
        tint: res.tint || '#ffffff',
      })
    }
    toolMessage.value = `识别匹配：${res.satelliteTypeName}（置信度 ${Math.round((res.confidence || 0.85) * 100)}%）— ${res.reason}`
  } catch (err) {
    toolMessage.value = (err as Error).message || '图片识别失败'
    toolError.value = true
  } finally {
    recognizingImg.value = false
  }
}

function apply() {
  emit('apply', current.value)
  dialog.value?.close()
}

function reset() {
  emit('reset')
  dialog.value?.close()
}

onMounted(() => {
  dialog.value?.showModal()
  shown.value = true
  void loadCustomModels()
})
</script>

<style scoped>
.model-dialog {
  width: min(1160px, calc(100vw - 24px));
  height: min(760px, calc(100dvh - 24px));
  max-width: calc(100vw - 24px);
  max-height: calc(100dvh - 24px);
  margin: auto;
  padding: 0;
  border: 1px solid #376789;
  background: #0d192a;
  color: #e5f4ff;
  border-radius: 8px;
  box-sizing: border-box;
  overflow: hidden;
}
.model-dialog[open] { display: flex; flex-direction: column; }
.model-dialog :deep(*) { box-sizing: border-box; }
.model-dialog::backdrop { background: #020812c9; }
.model-dialog-header {
  flex: none;
  display: flex; gap: 12px; justify-content: space-between; align-items: start;
  padding: 12px 16px; background: #10283d; border-bottom: 1px solid #244b6b;
}
h2, p, h4 { margin: 0; }
h2 { font-size: 17px; }
p { margin-top: 4px; color: #a9c6db; font-size: 13px; }
.model-dialog-main {
  flex: 1;
  min-width: 0;
  min-height: 0;
  display: grid;
  overflow: hidden;
}
.model-dialog-main.editing { grid-template-columns: minmax(0, 1fr) clamp(330px, 31vw, 376px); }
.model-dialog-preview {
  min-width: 0;
  min-height: 0;
  height: 100%;
  overflow: hidden;
}
.model-edit-form {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  align-content: start;
  gap: 12px;
  padding: 14px;
  border-left: 1px solid #2a4057;
  min-width: 0;
  max-width: 100%;
  height: 100%;
  min-height: 0;
  overflow-y: auto;
  overflow-x: hidden;
  scrollbar-width: thin;
}
.panel-group {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  gap: 8px;
  min-width: 0;
  padding-bottom: 10px;
  border-bottom: 1px solid rgba(52, 92, 126, 0.35);
}
.panel-group h4 { font-size: 13px; color: #8ad8ff; }
.model-choice { display: grid; grid-template-columns: minmax(0, 1fr); gap: 6px; min-width: 0; color: #a5bdd3; font-size: 13px; }
select {
  width: 100%; min-width: 0; max-width: 100%;
  padding: 7px; color: #e5f4ff; border: 1px solid #35516d; border-radius: 4px;
  background: #0d1b2b; font: inherit; font-size: 13px;
  text-overflow: ellipsis;
}
button {
  min-width: 0; padding: 6px 9px; border: 1px solid #3a607c; border-radius: 4px;
  background: #142b43; color: #daefff; font: inherit; font-size: 12.5px; cursor: pointer;
}
button.primary { background: #56c8f5; color: #052034; font-weight: 700; border-color: #7ee1ff; }
button.active { background: rgba(234, 88, 12, 0.38); border-color: #fb923c; color: #ffedd5; }
.upload-row { display: grid; grid-template-columns: minmax(0, 1fr) minmax(0, 1fr); gap: 6px; min-width: 0; }
.upload-btn {
  min-width: 0; display: inline-flex; align-items: center; justify-content: center; padding: 6px 8px;
  border: 1px dashed #4a8bb5; border-radius: 5px; background: rgba(16, 42, 68, 0.72);
  color: #bde6ff; font-size: 12px; cursor: pointer; text-align: center;
  white-space: nowrap; overflow: hidden; text-overflow: ellipsis;
}
.upload-btn.ai-btn { border-color: #38bdf8; background: rgba(14, 58, 92, 0.75); color: #e0f5ff; }
.upload-btn input { display: none; }
.tool-msg { margin: 0; padding: 6px 8px; border-radius: 4px; font-size: 12px; line-height: 1.45; word-break: break-word; background: rgba(16, 185, 129, 0.16); border: 1px solid rgba(52, 211, 153, 0.35); color: #a7f3d0; }
.tool-msg.error { background: rgba(185, 28, 28, 0.25); border-color: rgba(248, 113, 113, 0.4); color: #fecaca; }
.check-row { display: flex; align-items: flex-start; gap: 7px; min-width: 0; font-size: 12.5px; line-height: 1.4; color: #cde6fa; cursor: pointer; }
.check-row input { flex: none; margin-top: 2px; width: 15px; height: 15px; accent-color: #56c8f5; }
.thruster-grid { display: grid; grid-template-columns: minmax(0, 1fr) minmax(0, 1fr); gap: 6px; min-width: 0; }
.thruster-grid .span-2 { grid-column: 1 / -1; }
.arm-presets { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 5px; min-width: 0; }
.arm-sliders { display: grid; grid-template-columns: minmax(0, 1fr); gap: 6px; min-width: 0; }
.arm-sliders label { display: grid; gap: 2px; min-width: 0; font-size: 12px; color: #a5c6de; }
.arm-sliders label span { display: flex; justify-content: space-between; gap: 8px; }
.arm-sliders output { color: #7ee1ff; font-variant-numeric: tabular-nums; }
.arm-sliders input { width: 100%; min-width: 0; accent-color: #56c8f5; }
.model-dialog-actions { display: flex; flex-wrap: wrap; justify-content: end; gap: 7px; padding-top: 4px; }
@media (max-width: 820px) {
  .model-dialog { height: calc(100dvh - 16px); width: calc(100vw - 16px); }
  .model-dialog-main.editing { grid-template-columns: minmax(0, 1fr); grid-template-rows: minmax(260px, 42dvh) minmax(0, 1fr); }
  .model-edit-form { border-top: 1px solid #2a4057; border-left: 0; }
}
</style>
