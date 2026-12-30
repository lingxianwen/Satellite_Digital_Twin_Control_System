<template>
  <div class="fault-page">
    <header class="page-topbar">
      <div class="title-group">
        <button class="icon-button" title="返回首页" @click="router.push('/home')">&larr;</button>
        <div>
          <h1>故障注入控制台</h1>
          <p>GNC / FAULT INJECTION</p>
        </div>
      </div>
      <div class="topbar-status">
        <span class="status-dot"></span>
        <span>配置通道就绪</span>
      </div>
    </header>

    <main class="workspace">
      <aside class="gnc-panel">
        <div class="section-heading">
          <span>系统拓扑</span>
          <b>GNC</b>
        </div>

        <div class="gnc-diagram">
          <div class="system-node">GNC</div>
          <div class="bus-line"></div>

          <button
            v-for="item in faultFiles"
            :key="item.key"
            class="diagram-node"
            :class="{ active: form.fileKey === item.key }"
            @click="selectFile(item.key)"
          >
            <span class="node-light"></span>
            <strong>{{ item.label }}</strong>
            <small>code {{ item.code }}</small>
          </button>
        </div>

        <div class="system-metrics">
          <div><span>子系统</span><b>GNC</b></div>
          <div><span>可用文件</span><b>{{ faultFiles.length }}</b></div>
          <div><span>当前状态</span><b class="ready">READY</b></div>
        </div>
      </aside>

      <section class="flow-panel">
        <div class="flow-header">
          <div>
            <span class="eyebrow">INJECTION PIPELINE</span>
            <h2>故障参数配置</h2>
          </div>
          <button class="reset-button" :disabled="!form.fileKey" @click="resetForm">重置</button>
        </div>

        <div class="pipeline">
          <section class="stage stage-fixed">
            <span class="stage-index">01</span>
            <label>系统名称</label>
            <div class="fixed-value">
              <span class="fixed-mark">G</span>
              <strong>GNC</strong>
              <small>固定系统</small>
            </div>
          </section>

          <span class="flow-arrow">&rarr;</span>

          <section class="stage">
            <span class="stage-index">02</span>
            <label for="fault-file">注入文件</label>
            <select id="fault-file" v-model="form.fileKey" @change="handleFileChange">
              <option value="" disabled>请选择文件</option>
              <option v-for="item in faultFiles" :key="item.key" :value="item.key">
                {{ item.label }} ({{ item.code }})
              </option>
            </select>
            <small class="field-note">选择后解锁 case</small>
          </section>

          <template v-if="selectedFile">
            <span class="flow-arrow">&rarr;</span>

            <section class="stage stage-enter">
              <span class="stage-index">03</span>
              <label for="fault-case">故障 Case</label>
              <select id="fault-case" v-model="form.caseKey" @change="handleCaseChange">
                <option value="" disabled>请选择 case</option>
                <option v-for="item in selectedFile.cases" :key="item.key" :value="item.key">
                  {{ item.label }} ({{ item.code }})
                </option>
              </select>
              <small class="field-note">{{ selectedFile.label }}</small>
            </section>
          </template>

          <template v-if="selectedCase">
            <span class="flow-arrow">&rarr;</span>

            <section class="stage variable-stage stage-enter">
              <span class="stage-index">04</span>
              <label>注入变量</label>
              <div class="variable-list">
                <div v-for="variable in selectedCase.variables" :key="variable.name" class="variable-input">
                  <div class="variable-title">
                    <code>{{ variable.name }}</code>
                    <span>{{ rangeText(variable) }}</span>
                  </div>
                  <div class="number-control">
                    <input
                      v-model.number="form.values[variable.name]"
                      type="number"
                      :min="variable.min"
                      :max="variable.max"
                      :step="variable.step"
                      :placeholder="variable.placeholder"
                      @input="validateForm"
                    />
                    <span>{{ variable.unit || 'double' }}</span>
                  </div>
                  <p v-if="errors[variable.name]" class="field-error">{{ errors[variable.name] }}</p>
                </div>
              </div>
            </section>
          </template>
        </div>

        <div v-if="selectedCase" class="execution-area stage-enter">
          <section class="request-preview">
            <div class="preview-heading">
              <span>十六进制请求预览</span>
              <b>POST {{ FAULT_API }} · text/plain</b>
            </div>
            <pre>{{ requestPreview }}</pre>
          </section>

          <section class="action-panel">
            <div class="risk-line">
              <span class="warning-mark">!</span>
              <div>
                <strong>故障注入</strong>
                <p>{{ selectedFile?.label }} / {{ selectedCase.label }}</p>
              </div>
            </div>
            <button class="inject-button" :disabled="!canSubmit || submitting" @click="submitInjection">
              {{ submitting ? '发送中...' : '执行注入' }}
            </button>
          </section>
        </div>

        <div v-if="feedback.message" class="feedback" :class="feedback.type">
          <strong>{{ feedback.title }}</strong>
          <span>{{ feedback.message }}</span>
        </div>

        <section class="log-panel">
          <div class="log-heading">
            <span>本次会话记录</span>
            <b>{{ injectionLogs.length }}</b>
          </div>
          <div v-if="injectionLogs.length" class="log-list">
            <div v-for="log in injectionLogs" :key="log.id" class="log-row">
              <time>{{ log.time }}</time>
              <span>{{ log.file }}</span>
              <code>{{ log.caseName }}</code>
              <code class="hex-cell">{{ log.hex }}</code>
              <b :class="log.status">{{ log.status }}</b>
            </div>
          </div>
          <div v-else class="log-empty">暂无注入记录</div>
        </section>
      </section>
    </main>
  </div>
</template>

<script setup lang="ts">
import { platformFetch } from '../utils/platformApi'
import { computed, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'

type FaultVariable = {
  name: string
  min: number
  max: number
  step: number
  unit?: string
  placeholder: string
}

type FaultCase = {
  key: string
  code: number
  label: string
  variables: FaultVariable[]
}

type FaultFile = {
  key: string
  code: number
  label: string
  cases: FaultCase[]
}

const router = useRouter()
const API_BASE = ''
const FAULT_API = `${API_BASE}/api/fault-injection/execute`
const FAULT_FRAME_FORMAT = 'GNC-FAULT-HEX-V1'
const FAULT_FRAME_HEAD = 0xfa
const FAULT_FRAME_VERSION = 0x01
const GNC_SYSTEM_CODE = 0x01

const faultFiles: FaultFile[] = [
  {
    key: 'sensor_gyro',
    code: 1,
    label: 'sensor_gyro',
    cases: [
      {
        key: 'case1',
        code: 1,
        label: 'case1',
        variables: [
          { name: 'fixed_bias_degs', min: -5, max: 5, step: 0.01, unit: 'deg/s', placeholder: '例如 0.5' }
        ]
      },
      {
        key: 'case2',
        code: 2,
        label: 'case2',
        variables: [
          { name: 'fixed_gain', min: 0, max: 1, step: 0.01, placeholder: '例如 0.3' }
        ]
      }
    ]
  },
  {
    key: 'sensor_gnss',
    code: 2,
    label: 'sensor_gnss',
    cases: [
      {
        key: 'case1',
        code: 1,
        label: 'case1',
        variables: [
          { name: 'a', min: 0, max: 2, step: 0.01, placeholder: '输入 a' }
        ]
      },
      {
        key: 'case2',
        code: 2,
        label: 'case2',
        variables: [
          { name: 'b', min: 0, max: 2, step: 0.01, placeholder: '输入 b' },
          { name: 'c', min: 0, max: 2, step: 0.01, placeholder: '输入 c' }
        ]
      }
    ]
  }
]

const form = reactive({
  fileKey: '',
  caseKey: '',
  values: {} as Record<string, number | null>
})

const errors = reactive<Record<string, string>>({})
const submitting = ref(false)
const feedback = reactive({ title: '', message: '', type: '' })
const injectionLogs = ref<Array<{ id: number; time: string; file: string; caseName: string; hex: string; status: string }>>([])

const selectedFile = computed(() => faultFiles.find((item) => item.key === form.fileKey) || null)
const selectedCase = computed(() => selectedFile.value?.cases.find((item) => item.key === form.caseKey) || null)
const faultFrameBytes = computed(() => buildFaultFrameBytes())
const faultHexFrame = computed(() => (faultFrameBytes.value ? bytesToHex(faultFrameBytes.value) : ''))
const groupedFaultHexFrame = computed(() => (faultFrameBytes.value ? bytesToHex(faultFrameBytes.value, ' ') : '参数未完整，暂不生成'))
const checksumHex = computed(() => (faultFrameBytes.value ? bytesToHex(faultFrameBytes.value.slice(-2)) : '--'))
const requestPreview = computed(() => {
  const parameterOrder = selectedCase.value?.variables.map((item) => item.name).join(', ') || '-'
  const byteLength = faultFrameBytes.value?.length ?? 0

  return [
    `编码规则: ${FAULT_FRAME_FORMAT}`,
    'Byte 0      : 0xFA 帧头',
    'Byte 1      : 0x01 协议版本',
    'Byte 2      : 0x01 系统码，GNC 固定为 01',
    'Byte 3      : 注入文件码，sensor_gyro=01，sensor_gnss=02',
    'Byte 4      : 故障 case 码，case1=01，case2=02',
    'Byte 5      : 参数数量 N',
    'Byte 6..    : 参数区，按页面变量顺序写入，每个参数为 IEEE-754 Float64，大端序，8 字节',
    'Last 2 Byte : Checksum16，对前面所有字节求和后取低 16 位，大端序',
    '',
    `参数顺序: ${parameterOrder}`,
    `报文字节数: ${byteLength || '-'}`,
    `Checksum16: ${checksumHex.value}`,
    '',
    '发送 Body 为下面这一行连续 HEX 字符串，不包 JSON:',
    faultHexFrame.value || '参数未完整，暂不生成',
    '',
    '分组显示:',
    groupedFaultHexFrame.value
  ].join('\n')
})
const canSubmit = computed(() => {
  if (!selectedCase.value) return false
  return selectedCase.value.variables.every((item) => {
    const value = form.values[item.name]
    return typeof value === 'number' && Number.isFinite(value) && value > item.min && value < item.max
  })
})

function selectFile(key: string) {
  form.fileKey = key
  handleFileChange()
}

function handleFileChange() {
  form.caseKey = ''
  form.values = {}
  clearErrors()
  clearFeedback()
}

function handleCaseChange() {
  form.values = {}
  selectedCase.value?.variables.forEach((item) => {
    form.values[item.name] = null
  })
  clearErrors()
  clearFeedback()
}

function validateForm() {
  clearErrors()
  if (!selectedCase.value) return false

  selectedCase.value.variables.forEach((item) => {
    const value = form.values[item.name]
    if (typeof value !== 'number' || !Number.isFinite(value)) {
      errors[item.name] = '请输入有效数值'
    } else if (value <= item.min || value >= item.max) {
      errors[item.name] = `取值必须位于 ${rangeText(item)}`
    }
  })
  return Object.keys(errors).length === 0
}

async function submitInjection() {
  if (!validateForm() || !selectedFile.value || !selectedCase.value) return

  const hexBody = faultHexFrame.value
  if (!hexBody) {
    feedback.title = '编码失败'
    feedback.message = '参数未完整，无法生成十六进制故障注入报文。'
    feedback.type = 'pending'
    return
  }

  submitting.value = true
  clearFeedback()
  let status = 'SENT'

  try {
    const response = await platformFetch(FAULT_API, {
      method: 'POST',
      headers: {
        'Content-Type': 'text/plain;charset=UTF-8',
        'X-Fault-Frame-Format': FAULT_FRAME_FORMAT
      },
      body: hexBody
    })

    const result = await readResponse(response)
    if (!response.ok || result.success === false) {
      throw new Error(result.message || `HTTP ${response.status}`)
    }

    feedback.title = '注入请求已发送'
    feedback.message = `${selectedFile.value.label} / ${selectedCase.value.label}，HEX=${hexBody}`
    feedback.type = 'success'
  } catch (error) {
    status = 'FAILED'
    feedback.title = '发送失败'
    feedback.message = error instanceof Error ? error.message : String(error)
    feedback.type = 'pending'
  } finally {
    injectionLogs.value.unshift({
      id: Date.now(),
      time: new Date().toLocaleTimeString(),
      file: selectedFile.value.label,
      caseName: selectedCase.value.label,
      hex: hexBody,
      status
    })
    submitting.value = false
  }
}

function buildFaultFrameBytes() {
  if (!selectedFile.value || !selectedCase.value) return null

  const parameterBytes: number[] = []
  for (const variable of selectedCase.value.variables) {
    const value = form.values[variable.name]
    if (typeof value !== 'number' || !Number.isFinite(value)) return null
    parameterBytes.push(...float64ToBytes(value))
  }

  const bytes = [
    FAULT_FRAME_HEAD,
    FAULT_FRAME_VERSION,
    GNC_SYSTEM_CODE,
    selectedFile.value.code & 0xff,
    selectedCase.value.code & 0xff,
    selectedCase.value.variables.length & 0xff,
    ...parameterBytes
  ]
  const checksum = checksum16(bytes)

  return [...bytes, (checksum >> 8) & 0xff, checksum & 0xff]
}

function float64ToBytes(value: number) {
  const buffer = new ArrayBuffer(8)
  const view = new DataView(buffer)
  view.setFloat64(0, value, false)
  return Array.from(new Uint8Array(buffer))
}

function checksum16(bytes: number[]) {
  return bytes.reduce((sum, byte) => (sum + (byte & 0xff)) & 0xffff, 0)
}

function bytesToHex(bytes: number[], separator = '') {
  return bytes.map((byte) => byte.toString(16).padStart(2, '0').toUpperCase()).join(separator)
}

async function readResponse(response: Response) {
  const text = await response.text()
  if (!text) return {} as Record<string, any>

  try {
    return JSON.parse(text)
  } catch {
    return { message: text }
  }
}

function resetForm() {
  form.fileKey = ''
  form.caseKey = ''
  form.values = {}
  clearErrors()
  clearFeedback()
}

function rangeText(variable: FaultVariable) {
  return `(${variable.min}, ${variable.max})${variable.unit ? ` ${variable.unit}` : ''}`
}

function clearErrors() {
  Object.keys(errors).forEach((key) => delete errors[key])
}

function clearFeedback() {
  feedback.title = ''
  feedback.message = ''
  feedback.type = ''
}
</script>

<style scoped>
.fault-page {
  width: 100vw;
  height: 100vh;
  overflow: auto;
  color: #e5e7eb;
  background: #080d14;
}

.page-topbar {
  height: 72px;
  padding: 0 24px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  border-bottom: 1px solid #27313d;
  background: #101720;
}

.title-group,
.topbar-status,
.risk-line {
  display: flex;
  align-items: center;
}

.title-group {
  gap: 14px;
}

.title-group h1 {
  margin: 0;
  font-size: 19px;
  letter-spacing: 0;
}

.title-group p {
  margin: 3px 0 0;
  color: #778392;
  font: 11px Consolas, monospace;
}

.icon-button {
  width: 36px;
  height: 36px;
  padding: 0;
  border: 1px solid #354151;
  border-radius: 6px;
  color: #cbd5e1;
  background: #151e29;
  font-size: 20px;
  cursor: pointer;
}

.topbar-status {
  gap: 8px;
  color: #9ca8b7;
  font-size: 13px;
}

.status-dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: #45c486;
  box-shadow: 0 0 10px rgba(69, 196, 134, 0.65);
}

.workspace {
  min-height: calc(100vh - 72px);
  display: grid;
  grid-template-columns: 310px minmax(760px, 1fr);
}

.gnc-panel {
  padding: 22px;
  border-right: 1px solid #27313d;
  background: #0d141d;
}

.section-heading,
.flow-header,
.preview-heading,
.log-heading,
.variable-title {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.section-heading {
  padding-bottom: 14px;
  border-bottom: 1px solid #27313d;
  color: #8290a0;
  font-size: 13px;
}

.section-heading b {
  color: #68d7e6;
  font: 16px Consolas, monospace;
}

.gnc-diagram {
  position: relative;
  margin-top: 20px;
  padding-left: 58px;
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.system-node {
  width: 82px;
  height: 50px;
  margin: 0 auto 18px;
  display: grid;
  place-items: center;
  border: 1px solid #46b7c9;
  border-radius: 6px;
  color: #dffbff;
  background: #11303a;
  font: 700 18px Consolas, monospace;
}

.bus-line {
  position: absolute;
  left: 31px;
  top: 66px;
  bottom: 38px;
  width: 2px;
  background: #3a8490;
}

.diagram-node {
  position: relative;
  min-height: 62px;
  padding: 11px 12px 11px 28px;
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 4px;
  border: 1px solid #303c49;
  border-radius: 6px;
  color: #d6dde6;
  background: #141d27;
  cursor: pointer;
}

.diagram-node::before {
  content: '';
  position: absolute;
  left: -58px;
  top: 30px;
  width: 58px;
  height: 2px;
  background: #3a8490;
}

.diagram-node:hover,
.diagram-node.active {
  border-color: #56c7d8;
  background: #122832;
}

.diagram-node strong {
  font: 14px Consolas, monospace;
}

.diagram-node small {
  color: #7f8b99;
}

.node-light {
  position: absolute;
  left: 11px;
  top: 17px;
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: #667384;
}

.diagram-node.active .node-light {
  background: #45c486;
  box-shadow: 0 0 8px rgba(69, 196, 134, 0.8);
}

.system-metrics {
  margin-top: 28px;
  border-top: 1px solid #27313d;
}

.system-metrics div {
  padding: 10px 2px;
  display: flex;
  justify-content: space-between;
  border-bottom: 1px solid #202a35;
  color: #7f8b99;
  font-size: 12px;
}

.system-metrics b {
  color: #cbd5e1;
  font-family: Consolas, monospace;
}

.system-metrics .ready {
  color: #45c486;
}

.flow-panel {
  padding: 24px 28px 40px;
  background: #0a1018;
}

.flow-header h2 {
  margin: 5px 0 0;
  font-size: 23px;
}

.eyebrow {
  color: #d59d3a;
  font: 11px Consolas, monospace;
}

.reset-button {
  padding: 8px 14px;
  border: 1px solid #354151;
  border-radius: 6px;
  color: #cbd5e1;
  background: #151e29;
  cursor: pointer;
}

.reset-button:disabled {
  opacity: 0.35;
  cursor: not-allowed;
}

.pipeline {
  margin-top: 22px;
  display: flex;
  align-items: flex-start;
  gap: 10px;
  overflow-x: auto;
  padding-bottom: 10px;
}

.stage {
  width: 175px;
  min-width: 175px;
  min-height: 154px;
  padding: 14px;
  border: 1px solid #2e3946;
  border-radius: 6px;
  background: #121a24;
}

.stage-fixed {
  width: 150px;
  min-width: 150px;
}

.variable-stage {
  width: 240px;
  min-width: 240px;
}

.stage-index {
  display: block;
  color: #657283;
  font: 11px Consolas, monospace;
}

.stage label {
  display: block;
  margin: 12px 0 8px;
  color: #aeb8c4;
  font-size: 13px;
}

.stage select,
.number-control input {
  width: 100%;
  height: 38px;
  border: 1px solid #3a4655;
  border-radius: 5px;
  outline: none;
  color: #e5e7eb;
  background: #0b1119;
}

.stage select {
  padding: 0 9px;
}

.stage select:focus,
.number-control input:focus {
  border-color: #55bfce;
}

.fixed-value {
  padding: 10px;
  display: grid;
  grid-template-columns: 34px 1fr;
  gap: 2px 9px;
  align-items: center;
  border: 1px solid #2f6871;
  border-radius: 5px;
  background: #10262d;
}

.fixed-mark {
  grid-row: span 2;
  width: 34px;
  height: 34px;
  display: grid;
  place-items: center;
  border-radius: 4px;
  color: #071015;
  background: #62cad8;
  font-weight: 800;
}

.fixed-value small,
.field-note {
  color: #748292;
  font-size: 11px;
}

.field-note {
  display: block;
  margin-top: 8px;
}

.flow-arrow {
  margin-top: 68px;
  color: #596879;
  font-size: 21px;
}

.variable-list {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.variable-input + .variable-input {
  padding-top: 12px;
  border-top: 1px solid #2a3541;
}

.variable-title code {
  color: #6ed6e4;
  font-size: 12px;
}

.variable-title span {
  color: #d6a74e;
  font: 11px Consolas, monospace;
}

.number-control {
  margin-top: 7px;
  display: grid;
  grid-template-columns: 1fr auto;
}

.number-control input {
  padding: 0 9px;
  border-radius: 5px 0 0 5px;
}

.number-control span {
  min-width: 58px;
  padding: 0 9px;
  display: grid;
  place-items: center;
  border: 1px solid #3a4655;
  border-left: 0;
  border-radius: 0 5px 5px 0;
  color: #8895a4;
  background: #17212c;
  font: 11px Consolas, monospace;
}

.field-error {
  margin: 5px 0 0;
  color: #ff7b72;
  font-size: 11px;
}

.execution-area {
  margin-top: 14px;
  display: grid;
  grid-template-columns: minmax(420px, 1fr) 260px;
  gap: 14px;
}

.request-preview,
.action-panel,
.log-panel {
  border: 1px solid #2e3946;
  border-radius: 6px;
  background: #111923;
}

.request-preview {
  padding: 14px;
}

.preview-heading {
  color: #9ca8b7;
  font-size: 12px;
}

.preview-heading b {
  color: #56c7d8;
  font: 11px Consolas, monospace;
}

.request-preview pre {
  margin: 10px 0 0;
  max-height: 210px;
  overflow: auto;
  color: #b8c5d3;
  font: 12px/1.6 Consolas, monospace;
  white-space: pre-wrap;
  word-break: break-all;
}

.action-panel {
  padding: 16px;
  display: flex;
  flex-direction: column;
  justify-content: space-between;
}

.risk-line {
  gap: 10px;
}

.warning-mark {
  width: 30px;
  height: 30px;
  display: grid;
  place-items: center;
  border: 1px solid #d2594f;
  border-radius: 50%;
  color: #ff8b82;
  font-weight: 800;
}

.risk-line p {
  margin: 4px 0 0;
  color: #8793a1;
  font: 11px Consolas, monospace;
}

.inject-button {
  height: 42px;
  border: 1px solid #c94e46;
  border-radius: 6px;
  color: #fff;
  background: #9f3530;
  font-weight: 700;
  cursor: pointer;
}

.inject-button:hover:not(:disabled) {
  background: #b83e38;
}

.inject-button:disabled {
  opacity: 0.35;
  cursor: not-allowed;
}

.feedback {
  margin-top: 14px;
  padding: 11px 14px;
  display: flex;
  gap: 12px;
  border: 1px solid #3c4856;
  border-radius: 6px;
  color: #aeb8c4;
  background: #131c26;
  font-size: 13px;
}

.feedback.success {
  border-color: #317e5a;
  color: #a6e9c7;
}

.feedback.pending {
  border-color: #8a672c;
  color: #efd297;
}

.log-panel {
  margin-top: 14px;
  overflow: hidden;
}

.log-heading {
  padding: 12px 14px;
  border-bottom: 1px solid #2e3946;
  color: #aeb8c4;
  font-size: 13px;
}

.log-heading b {
  color: #68d7e6;
  font-family: Consolas, monospace;
}

.log-row {
  padding: 10px 14px;
  display: grid;
  grid-template-columns: 100px 1fr 1fr minmax(180px, 2fr) 70px;
  gap: 12px;
  border-bottom: 1px solid #222c37;
  color: #8f9baa;
  font-size: 12px;
}

.log-row code {
  color: #69cfdd;
}

.log-row .hex-cell {
  overflow-wrap: anywhere;
}

.log-row b {
  text-align: right;
  font-family: Consolas, monospace;
}

.log-row .SENT { color: #57cf91; }
.log-row .MOCK { color: #ddb55f; }
.log-row .FAILED { color: #ff7b72; }

.log-empty {
  padding: 22px 14px;
  color: #697585;
  text-align: center;
  font-size: 12px;
}

@keyframes stage-in {
  from { opacity: 0; transform: translateX(-6px); }
  to { opacity: 1; transform: translateX(0); }
}

.stage-enter {
  animation: stage-in 0.2s ease-out;
}

@media (max-width: 1100px) {
  .workspace {
    grid-template-columns: 260px minmax(720px, 1fr);
  }

  .gnc-panel {
    padding: 18px;
  }
}
</style>
