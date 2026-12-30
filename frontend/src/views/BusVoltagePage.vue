<template>
  <div class="page">
    <h2>母线电压实时监控</h2>

    <!-- WebSocket 状态 -->
    <div class="status-row">
      <span>WebSocket 状态：</span>
      <span :class="isConnected ? 'online' : 'offline'">
        {{ isConnected ? '已连接' : '未连接' }}
      </span>
    </div>

    <!-- 时间查询区域 -->
    <div class="query-box">
      <div class="query-item">
        <label>开始时间：</label>
        <input
            v-model="queryForm.startTime"
            type="datetime-local"
        />
      </div>

      <div class="query-item">
        <label>结束时间：</label>
        <input
            v-model="queryForm.endTime"
            type="datetime-local"
        />
      </div>

      <button @click="handleQuery">查询历史数据</button>
      <button class="gray-btn" @click="resetQuery">重置</button>
    </div>

    <!-- 实时数据展示 -->
    <div class="card">
      <h3>实时母线电压</h3>

      <div class="data-row">
        <span>APID：</span>
        <span>{{ apid }}</span>
      </div>

      <div class="data-row">
        <span>参数编码：</span>
        <span>{{ paramCode }}</span>
      </div>

      <div class="data-row">
        <span>参数名称：</span>
        <span>{{ busVoltageInfo.paramName || '-' }}</span>
      </div>

      <div class="data-row">
        <span>原始值：</span>
        <span>{{ busVoltageInfo.rawValue ?? '-' }}</span>
      </div>

      <div class="data-row">
        <span>工程值：</span>
        <span>{{ busVoltageInfo.value ?? '-' }}</span>
      </div>

      <div class="data-row">
        <span>单位：</span>
        <span>{{ busVoltageInfo.unit || '-' }}</span>
      </div>

      <div class="data-row">
        <span>最后时间：</span>
        <span>{{ lastPacketTime || '-' }}</span>
      </div>

      <div class="data-row">
        <span>累计包数：</span>
        <span>{{ totalPackets }}</span>
      </div>
    </div>

    <!-- WebSocket 操作按钮 -->
    <div class="btn-group">
      <button @click="connect">连接 WebSocket</button>
      <button class="red-btn" @click="close">断开 WebSocket</button>
      <button class="gray-btn" @click="clearData">清空实时数据</button>
    </div>

    <!-- 历史查询结果 -->
    <div class="history-box">
      <h3>历史查询结果</h3>

      <div class="query-info" v-if="lastQueryText">
        当前查询范围：{{ lastQueryText }}
      </div>

      <table v-if="historyList.length > 0">
        <thead>
        <tr>
          <th>序号</th>
          <th>时间</th>
          <th>APID</th>
          <th>参数名称</th>
          <th>参数编码</th>
          <th>原始值</th>
          <th>工程值</th>
          <th>单位</th>
        </tr>
        </thead>

        <tbody>
        <tr v-for="(item, index) in historyList" :key="index">
          <td>{{ index + 1 }}</td>
          <td>{{ item.time }}</td>
          <td>{{ item.apid }}</td>
          <td>{{ item.paramName }}</td>
          <td>{{ item.paramCode }}</td>
          <td>{{ item.rawValue }}</td>
          <td>{{ item.value }}</td>
          <td>{{ item.unit }}</td>
        </tr>
        </tbody>
      </table>

      <div v-else class="empty">
        暂无历史查询数据
      </div>
    </div>
  </div>
</template>

<script setup>
import { telemetrySocketUrl } from '../utils/platformApi'
import {
  computed,
  onMounted,
  onUnmounted,
  reactive,
  ref,
  shallowRef,
  triggerRef
} from 'vue'

/**
 * 后端地址
 * 如果你的后端不是 8080，需要改这里。
 */
const API_BASE = ''

/**
 * WebSocket 地址
 */
const WS_URL = telemetrySocketUrl()

/**
 * 当前页面要取的参数
 * 母线电压：BUS_VOLTAGE
 */
const apid = '01B0'
const paramCode = 'TMEZD01247'

const isConnected = ref(false)
const totalPackets = ref(0)
const lastPacketTime = ref('')
const latestPacket = ref(null)

const historyList = ref([])
const historyPackets = ref([])
const lastQueryText = ref('')

const queryForm = reactive({
  startTime: '',
  endTime: ''
})

/**
 * 按 APID 保存最新遥测数据
 * 例如：
 * systemStore.value["01B0"]._PARAMS.BUS_VOLTAGE
 */
const systemStore = shallowRef({})

let ws = null
let reconnectTimer = null
let manualClose = false

const busVoltageInfo = computed(() => {
  return getParam(apid, paramCode) || {}
})

onMounted(() => {
  connect()
})

onUnmounted(() => {
  close()
})

/**
 * 连接 WebSocket
 */
function connect() {
  if (ws) {
    ws.close()
    ws = null
  }

  manualClose = false

  ws = new WebSocket(WS_URL)

  ws.onopen = () => {
    isConnected.value = true
    console.log('[Telemetry WS] 已连接：', WS_URL)
  }

  ws.onmessage = (event) => {
    try {
      const raw = JSON.parse(event.data)

      const packets = Array.isArray(raw) ? raw : [raw]

      packets.forEach(packet => {
        handlePacket(packet)
      })
    } catch (error) {
      console.error('[Telemetry WS] 数据解析失败：', error)
      console.error('原始数据：', event.data)
    }
  }

  ws.onerror = (error) => {
    console.error('[Telemetry WS] 连接异常：', error)
  }

  ws.onclose = () => {
    isConnected.value = false
    console.warn('[Telemetry WS] 连接关闭')

    if (!manualClose) {
      reconnectTimer = setTimeout(() => {
        connect()
      }, 3000)
    }
  }
}

/**
 * 关闭 WebSocket
 */
function close() {
  manualClose = true

  if (reconnectTimer) {
    clearTimeout(reconnectTimer)
    reconnectTimer = null
  }

  if (ws) {
    ws.close()
    ws = null
  }

  isConnected.value = false
}

/**
 * 处理 WebSocket 推来的单个遥测包
 */
function handlePacket(packet) {
  if (!packet) return

  /**
   * 如果后端也通过 WS 推送指令类消息，这里忽略
   */
  if (packet.type === 'CMD') {
    return
  }

  const packetApid = packet._APID

  if (!packetApid) {
    return
  }

  totalPackets.value++
  latestPacket.value = packet

  if (packet._TIME) {
    lastPacketTime.value = formatTimeLabel(packet._TIME)
  } else {
    lastPacketTime.value = new Date().toLocaleTimeString()
  }

  systemStore.value[packetApid] = {
    ...packet,
    _PARAMS: packet._PARAMS ? { ...packet._PARAMS } : {}
  }

  triggerRef(systemStore)

  const busVoltage = packet._PARAMS?.[paramCode]

  if (busVoltage) {
    console.log('收到母线电压实时数据：', {
      time: packet._TIME,
      apid: packetApid,
      paramCode: busVoltage.paramCode,
      paramName: busVoltage.paramName,
      rawValue: busVoltage.rawValue,
      value: busVoltage.value,
      unit: busVoltage.unit
    })
  }
}

/**
 * 根据 APID 获取遥测包
 */
function getPacketByApid(targetApid) {
  return systemStore.value[targetApid] || null
}

/**
 * 根据 APID 和参数编码获取参数
 */
function getParam(targetApid, targetParamCode) {
  const packet = getPacketByApid(targetApid)

  if (!packet || !packet._PARAMS) {
    return null
  }

  return packet._PARAMS[targetParamCode] || null
}

/**
 * 清空实时数据
 */
function clearData() {
  systemStore.value = {}
  latestPacket.value = null
  totalPackets.value = 0
  lastPacketTime.value = ''
  triggerRef(systemStore)
}

/**
 * 历史时间查询
 * 注意：
 * 这里按照 TelemetryMonitor.vue 的方式请求：
 * GET http://localhost:8080/api/telemetry/query?startTime=xxx&endTime=xxx
 */
async function handleQuery() {
  if (!queryForm.startTime || !queryForm.endTime) {
    alert('请选择开始时间和结束时间')
    return
  }

  if (new Date(queryForm.startTime) >= new Date(queryForm.endTime)) {
    alert('开始时间必须早于结束时间')
    return
  }

  try {
    const params = new URLSearchParams({
      startTime: queryForm.startTime,
      endTime: queryForm.endTime
    })

    const url = `${API_BASE}/api/telemetry/query?${params.toString()}`

    console.log('历史查询请求地址：', url)

    const response = await fetch(url)

    if (!response.ok) {
      throw new Error(`HTTP ${response.status}`)
    }

    const result = await response.json()

    console.log('后端历史查询原始返回：', result)

    if (!Array.isArray(result)) {
      alert('后端返回格式异常，期望返回数组')
      historyList.value = []
      historyPackets.value = []
      return
    }

    historyPackets.value = result
    lastQueryText.value = `${queryForm.startTime} 至 ${queryForm.endTime}`

    /**
     * 从历史包里面提取母线电压
     * 兼容两种情况：
     * 1. 标准包结构：
     *    {
     *      _APID: "01B0",
     *      _TIME: "...",
     *      _PARAMS: {
     *        BUS_VOLTAGE: {...}
     *      }
     *    }
     *
     * 2. 如果后端直接返回参数对象，也做兼容处理
     */
    historyList.value = result
        .map(packet => normalizeHistoryItem(packet))
        .filter(Boolean)

    console.log('提取后的母线电压历史数据：', historyList.value)

    if (historyList.value.length === 0) {
      alert('查询成功，但没有找到 BUS_VOLTAGE 母线电压数据')
    }
  } catch (error) {
    console.error('查询历史数据失败：', error)
    alert('查询历史数据失败，请检查后端接口 /api/telemetry/query')
  }
}

/**
 * 兼容处理历史数据
 */
function normalizeHistoryItem(packet) {
  if (!packet) return null

  /**
   * 情况一：
   * 后端返回完整遥测包
   */
  if (packet._PARAMS) {
    const packetApid = packet._APID || ''

    /**
     * 如果你只想查 01B0，就保留这个判断。
     * 如果你不确定母线电压在哪个 APID，可以把下面这个 if 注释掉。
     */
    if (packetApid && packetApid !== apid) {
      return null
    }

    const item = packet._PARAMS?.[paramCode]

    if (!item) {
      return null
    }

    return {
      time: packet._TIME || packet.time || '',
      apid: packetApid || apid,
      paramCode: item.paramCode || paramCode,
      paramName: item.paramName || item.name || '母线电压',
      rawValue: item.rawValue ?? item.raw ?? '',
      value: item.value ?? item.engineeringValue ?? '',
      unit: item.unit || ''
    }
  }

  /**
   * 情况二：
   * 后端直接返回参数对象
   * 例如：
   * {
   *   time: "...",
   *   paramCode: "BUS_VOLTAGE",
   *   paramName: "母线电压",
   *   rawValue: 123,
   *   value: 28.5,
   *   unit: "V"
   * }
   */
  const directCode = packet.paramCode || packet.code || packet.name

  if (directCode && directCode !== paramCode) {
    return null
  }

  if (
      packet.paramCode ||
      packet.paramName ||
      packet.rawValue !== undefined ||
      packet.value !== undefined
  ) {
    return {
      time: packet._TIME || packet.time || packet.timestamp || '',
      apid: packet._APID || packet.apid || apid,
      paramCode: packet.paramCode || paramCode,
      paramName: packet.paramName || packet.name || '母线电压',
      rawValue: packet.rawValue ?? packet.raw ?? '',
      value: packet.value ?? packet.engineeringValue ?? '',
      unit: packet.unit || ''
    }
  }

  return null
}

/**
 * 重置查询
 */
function resetQuery() {
  queryForm.startTime = ''
  queryForm.endTime = ''
  historyList.value = []
  historyPackets.value = []
  lastQueryText.value = ''
}

/**
 * 格式化实时包时间
 */
function formatTimeLabel(timeStr) {
  if (!timeStr) {
    return new Date().toLocaleTimeString()
  }

  try {
    const date = new Date(timeStr)

    if (!Number.isNaN(date.getTime())) {
      const pad = n => String(n).padStart(2, '0')
      return `${pad(date.getHours())}:${pad(date.getMinutes())}:${pad(date.getSeconds())}`
    }

    return String(timeStr)
  } catch (error) {
    return String(timeStr)
  }
}
</script>

<style scoped>
.page {
  min-height: 100vh;
  padding: 20px;
  color: #ffffff;
  background: #0f172a;
  box-sizing: border-box;
}

.page * {
  color: #ffffff;
  box-sizing: border-box;
}

h2 {
  margin-bottom: 18px;
  font-size: 24px;
  font-weight: bold;
}

h3 {
  margin-bottom: 12px;
  font-size: 18px;
}

.status-row {
  margin-bottom: 16px;
  font-size: 16px;
}

.online {
  color: #22c55e !important;
  font-weight: bold;
}

.offline {
  color: #ef4444 !important;
  font-weight: bold;
}

.query-box {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 12px;
  padding: 16px;
  margin-bottom: 16px;
  border: 1px solid rgba(255, 255, 255, 0.25);
  border-radius: 8px;
  background: rgba(15, 23, 42, 0.8);
}

.query-item {
  display: flex;
  align-items: center;
  gap: 6px;
}

label {
  white-space: nowrap;
}

input {
  padding: 7px 8px;
  color: #ffffff;
  background: #1e293b;
  border: 1px solid #475569;
  border-radius: 4px;
  outline: none;
}

input:focus {
  border-color: #60a5fa;
}

input::-webkit-calendar-picker-indicator {
  filter: invert(1);
}

.card {
  width: 440px;
  max-width: 100%;
  padding: 16px;
  margin-bottom: 16px;
  border: 1px solid rgba(255, 255, 255, 0.25);
  border-radius: 8px;
  background: rgba(30, 41, 59, 0.9);
}

.data-row {
  display: flex;
  justify-content: space-between;
  line-height: 2;
  border-bottom: 1px dashed rgba(255, 255, 255, 0.12);
}

.data-row:last-child {
  border-bottom: none;
}

.btn-group {
  margin-bottom: 20px;
}

button {
  margin-right: 8px;
  padding: 7px 14px;
  color: #ffffff;
  background: #2563eb;
  border: none;
  border-radius: 4px;
  cursor: pointer;
}

button:hover {
  background: #1d4ed8;
}

.red-btn {
  background: #dc2626;
}

.red-btn:hover {
  background: #b91c1c;
}

.gray-btn {
  background: #475569;
}

.gray-btn:hover {
  background: #334155;
}

.history-box {
  padding: 16px;
  border: 1px solid rgba(255, 255, 255, 0.25);
  border-radius: 8px;
  background: rgba(30, 41, 59, 0.9);
}

.query-info {
  margin-bottom: 12px;
  color: #cbd5e1 !important;
}

table {
  width: 100%;
  border-collapse: collapse;
  margin-top: 12px;
}

th,
td {
  padding: 8px;
  text-align: center;
  border: 1px solid rgba(255, 255, 255, 0.25);
}

th {
  background: rgba(51, 65, 85, 0.9);
  font-weight: bold;
}

td {
  background: rgba(15, 23, 42, 0.35);
}

.empty {
  margin-top: 12px;
  color: #cbd5e1 !important;
}
</style>