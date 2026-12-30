<template>
  <div class="dashboard-container">
    <header class="header">
      <div class="brand">
        <div class="logo-icon">🛰️</div>
        <div class="titles">
          <h1>SAT-O2 MISSION CONTROL</h1>
          <div class="subtitle">高轨卫星地面测控系统 · 正样机</div>
        </div>
      </div>
      <div class="status-bar">
        <div class="metric">
          <span class="label">UPLINK</span>
          <span class="value active">1.2 KB/s</span>
        </div>
        <div class="metric">
          <span class="label">DOWNLINK</span>
          <span class="value active">4.5 KB/s</span>
        </div>
        <div class="connection-status" :class="{ online: isConnected }">
          <span class="dot"></span>
          {{ isConnected ? 'SYSTEM ONLINE' : 'DISCONNECTED' }}
        </div>
      </div>
    </header>

    <div class="main-layout">
      <aside class="sidebar">
        <div class="panel-header">SUBSYSTEMS ({{ apidList.length }})</div>
        <div class="system-list">
          <div
              v-for="sys in systemMenu"
              :key="sys.apid"
              class="sys-item"
              :class="{ active: currentApid === sys.apid, hasData: hasData(sys.apid) }"
              @click="switchApid(sys.apid)"
          >
            <div class="sys-icon">{{ sys.icon }}</div>
            <div class="sys-info">
              <div class="sys-name">{{ sys.name }}</div>
              <div class="sys-id">APID: {{ sys.apid }}</div>
            </div>
            <div class="sys-light"></div>
          </div>
        </div>
      </aside>

      <main class="center-stage">
        <div class="kpi-row">
          <div class="kpi-card">
            <div class="kpi-title">BUS VOLTAGE</div>
            <div class="kpi-value text-green">28.5 <span class="unit">V</span></div>
          </div>
          <div class="kpi-card">
            <div class="kpi-title">BATTERY</div>
            <div class="kpi-value text-blue">98.2 <span class="unit">%</span></div>
          </div>
          <div class="kpi-card">
            <div class="kpi-title">TEMP (AVG)</div>
            <div class="kpi-value text-yellow">24.5 <span class="unit">°C</span></div>
          </div>
          <div class="kpi-card">
            <div class="kpi-title">PACKET COUNT</div>
            <div class="kpi-value">{{ totalPackets }}</div>
          </div>
        </div>

        <div class="monitor-grid">
          <div class="panel param-panel">
            <div class="panel-header">
              <span>TELEMETRY DATA</span>
              <span class="tag">{{ paramList.length }} params</span>
            </div>
            <div class="param-table-wrapper">
              <table class="param-table">
                <thead>
                <tr>
                  <th>PARAMETER</th>
                  <th>VALUE</th>
                  <th>UNIT</th> </tr>
                </thead>
                <tbody>
                <tr
                    v-for="item in currentDisplayParams"
                    :key="item.key"
                    :class="{ selected: selectedParam === item.key }"
                    @click="selectParam(item.key)"
                >
                  <td class="col-key">{{ item.key }}</td>
                  <td class="col-val">{{ formatVal(item.val) }}</td>
                  <td class="col-unit">-</td>
                </tr>
                <tr v-if="paramList.length === 0">
                  <td colspan="3" class="empty-text">等待数据接入...</td>
                </tr>
                </tbody>
              </table>
            </div>
          </div>

          <div class="panel chart-panel">
            <div class="panel-header">
              <span>REAL-TIME TREND</span>
              <span class="tag info">{{ selectedParam || 'Select a parameter' }}</span>
            </div>
            <div class="chart-container">
              <div ref="chartDom" style="width: 100%; height: 100%;"></div>
            </div>
          </div>
        </div>
      </main>

      <aside class="right-bar">
        <div class="panel cmd-panel">
          <div class="panel-header">COMMANDING</div>
          <div class="cmd-box">
            <div class="search-box">
              <i class="icon-search">🔍</i>
              <input v-model="cmdSearch" placeholder="Search commands..." />
            </div>
            <div class="cmd-list">
              <div v-for="cmd in filteredCommands" :key="cmd.code" class="cmd-item">
                <div class="cmd-header">
                  <span class="cmd-code">{{ cmd.code }}</span>
                  <button class="btn-send" @click="sendCommand(cmd)">SEND</button>
                </div>
                <div class="cmd-desc">{{ cmd.name }}</div>
              </div>
            </div>
          </div>
        </div>

        <div class="panel log-panel">
          <div class="panel-header">EVENT LOGS</div>
          <div class="log-list">
            <div v-for="log in logs" :key="log.id" class="log-entry" :class="log.type">
              <span class="time">{{ log.time }}</span>
              <span class="msg">{{ log.msg }}</span>
            </div>
          </div>
        </div>
      </aside>
    </div>
  </div>
</template>

<script setup>
import { ref, shallowRef, computed, onMounted, onUnmounted, triggerRef } from 'vue'
import * as echarts from 'echarts'

// --- 基础状态 ---
const isConnected = ref(false)
const logs = ref([])
const totalPackets = ref(0) // 总包数计数器

// --- 菜单配置 (模拟分系统) ---
// 你可以根据 APID 手动映射一些可读的名字和图标
const apidList = ['01A7', '01B3', '01B4', '01B1', '01B2', '01B0', '01A8']
const systemMenu = computed(() => {
  return apidList.map(apid => {
    let name = 'Unknown System'
    let icon = '📦'
    if(apid === '01B0') { name = '综合电子'; icon = '⚡'; }
    if(apid === '01B1') { name = '姿轨控(GNC)'; icon = '🧭'; }
    if(apid === '01B2') { name = '微推进'; icon = '🚀'; }
    if(apid === '01A7') { name = '星间通信'; icon = '📡'; }
    // ... 其他映射
    return { apid, name, icon }
  })
})

const systemStore = shallowRef({})
const currentApid = ref('01B0')
const selectedParam = ref('')

// 图表相关
const chartDom = ref(null)
let chartInstance = null
let ws = null
const chartBuffer = []
const chartX = []
const chartY = []
let renderLoopTimer = null

// 指令搜索
const cmdSearch = ref('')
// 模拟指令库
const commandDb = [
  { code: 'K55003', name: '平台温度阈值1(飞轮)上限置10', hex: '800A8055...' },
  { code: 'K595000', name: '卫星软件注入指令5000', hex: '8000...' },
  { code: 'K56001', name: '目标卫星轨道预报信息', hex: '11A8...' },
  { code: 'K56503', name: '微推管路温度阈值1上限置35', hex: '870A...' },
]

// --- 计算属性 ---
const currentData = computed(() => systemStore.value[currentApid.value] || {})

const currentDisplayParams = computed(() => {
  const data = currentData.value
  const arr = []
  for (const key in data) {
    if (!key.startsWith('_')) arr.push({ key: key, val: data[key] })
  }
  return arr.sort((a,b) => a.key.localeCompare(b.key)) // 按参数名排序
})

const paramList = computed(() => currentDisplayParams.value.map(i => i.key))

const filteredCommands = computed(() => {
  if (!cmdSearch.value) return commandDb
  const s = cmdSearch.value.toLowerCase()
  return commandDb.filter(c => c.code.toLowerCase().includes(s) || c.name.includes(s))
})

// --- 方法 ---
const formatVal = (v) => typeof v === 'number' ? v.toFixed(4) : v
const hasData = (apid) => !!systemStore.value[apid]

const addLog = (text, type = 'info') => {
  const time = new Date().toLocaleTimeString('en-US', { hour12: false })
  logs.value.unshift({ id: Math.random(), time, msg: text, type })
  if (logs.value.length > 100) logs.value.pop()
}

const switchApid = (apid) => {
  currentApid.value = apid
  selectedParam.value = ''
  chartX.length = 0; chartY.length = 0; chartBuffer.length = 0
  if(chartInstance) {
    chartInstance.setOption({ title: { text: 'NO PARAMETER SELECTED' }, xAxis: { data: [] }, series: [{ data: [] }] })
  }
}

const selectParam = (key) => {
  selectedParam.value = key
  chartX.length = 0; chartY.length = 0; chartBuffer.length = 0
  if(chartInstance) {
    chartInstance.setOption({ title: { text: key }, series: [{ data: [] }] })
  }
}

const sendCommand = (cmd) => {
  if (!ws || ws.readyState !== WebSocket.OPEN) {
    addLog("Failed to send: No connection", "error")
    return
  }
  const payload = { type: "CMD", code: cmd.code, name: cmd.name, hex: cmd.hex, timestamp: Date.now() }
  ws.send(JSON.stringify(payload))
  addLog(`CMD SENT: ${cmd.code}`, "cmd")
}

// --- ECharts ---
const initChart = () => {
  if (!chartDom.value) return
  chartInstance = echarts.init(chartDom.value)
  chartInstance.setOption({
    title: { text: 'NO PARAMETER SELECTED', textStyle: { color: '#6b7280', fontSize: 12 }, left: 'center', top: '40%' },
    grid: { left: 40, right: 20, top: 30, bottom: 25 },
    tooltip: { trigger: 'axis', axisPointer: { type: 'cross', label: { backgroundColor: '#6a7985' } } },
    xAxis: { type: 'category', data: [], axisLabel: { color: '#6b7280' }, axisLine: { lineStyle: { color: '#374151' } } },
    yAxis: { type: 'value', splitLine: { lineStyle: { color: '#1f2937', type: 'dashed' } }, axisLabel: { color: '#6b7280' } },
    series: [{
      type: 'line', data: [], smooth: true, showSymbol: false,
      itemStyle: { color: '#3b82f6' }, areaStyle: { color: new echarts.graphic.LinearGradient(0, 0, 0, 1, [{ offset: 0, color: 'rgba(59, 130, 246, 0.3)' }, { offset: 1, color: 'rgba(59, 130, 246, 0.01)' }]) }
    }],
    animation: false
  })
  window.addEventListener('resize', () => chartInstance?.resize())
}

// --- WebSocket ---
const connectWebSocket = () => {
  ws = new WebSocket("ws://localhost:8080/ws/telemetry")
  ws.onopen = () => { isConnected.value = true; addLog("System Connected") }
  ws.onclose = () => { isConnected.value = false; addLog("Connection Lost", "error") }
  ws.onmessage = (event) => {
    try {
      const raw = JSON.parse(event.data)
      if (raw.type === "CMD") return
      const packets = Array.isArray(raw) ? raw : [raw]

      packets.forEach(packet => {
        const apid = packet._APID
        if (!apid) return

        totalPackets.value++ // 全局包计数

        if (!systemStore.value[apid]) {
          systemStore.value[apid] = packet
          triggerRef(systemStore)
        } else {
          Object.assign(systemStore.value[apid], packet)
        }

        if (apid === currentApid.value && selectedParam.value) {
          const val = packet[selectedParam.value]
          if (val !== undefined) chartBuffer.push({ t: new Date().toLocaleTimeString(), v: val })
        }
      })
      triggerRef(systemStore)
    } catch (e) { console.error(e) }
  }
}

const startRenderLoop = () => {
  renderLoopTimer = setInterval(() => {
    if (chartBuffer.length > 0) {
      const chunk = chartBuffer.splice(0, chartBuffer.length)
      for (const item of chunk) {
        if (chartX.length > 100) { chartX.shift(); chartY.shift() }
        chartX.push(item.t); chartY.push(item.v)
      }
      if (chartInstance && selectedParam.value) {
        chartInstance.setOption({
          title: { text: selectedParam.value, textStyle: { color: '#fff' }, top: 10 },
          xAxis: { data: chartX }, series: [{ data: chartY }]
        })
      }
    }
  }, 200)
}

onMounted(() => { initChart(); connectWebSocket(); startRenderLoop(); })
onUnmounted(() => { clearInterval(renderLoopTimer); ws?.close(); chartInstance?.dispose(); })
</script>

<style scoped>
/* ========== 全局配色与布局 ========== */
.dashboard-container {
  width: 100%; height: 100%;
  background-color: #0b0e14; /* 深空黑 */
  color: #e2e8f0;
  font-family: 'Inter', 'Roboto Mono', monospace;
  display: flex; flex-direction: column;
}

/* 滚动条隐藏但可滚动 */
* { scrollbar-width: thin; scrollbar-color: #334155 transparent; }
::-webkit-scrollbar { width: 4px; }
::-webkit-scrollbar-track { background: transparent; }
::-webkit-scrollbar-thumb { background: #334155; border-radius: 2px; }

/* ========== Header ========== */
.header {
  height: 60px; background: #111827; border-bottom: 1px solid #1f2937;
  display: flex; justify-content: space-between; align-items: center; padding: 0 24px;
}
.brand { display: flex; align-items: center; gap: 12px; }
.logo-icon { font-size: 24px; }
.titles h1 { margin: 0; font-size: 16px; letter-spacing: 1px; color: #fff; font-weight: 700; }
.subtitle { font-size: 11px; color: #6b7280; text-transform: uppercase; }

.status-bar { display: flex; gap: 20px; align-items: center; font-size: 12px; }
.metric { display: flex; flex-direction: column; align-items: flex-end; line-height: 1.2; }
.metric .label { color: #6b7280; font-size: 10px; }
.metric .value { color: #3b82f6; font-family: 'Consolas', monospace; }
.connection-status {
  display: flex; align-items: center; gap: 6px; padding: 4px 10px;
  background: #1f2937; border-radius: 4px; border: 1px solid #374151; color: #9ca3af;
}
.connection-status.online { border-color: #059669; color: #10b981; background: rgba(5, 150, 105, 0.1); }
.dot { width: 6px; height: 6px; border-radius: 50%; background: currentColor; }

/* ========== Main Layout ========== */
.main-layout { display: flex; flex: 1; overflow: hidden; }

/* ========== Sidebar (Subsystems) ========== */
.sidebar {
  width: 240px; background: #0f141e; border-right: 1px solid #1f2937;
  display: flex; flex-direction: column;
}
.panel-header {
  padding: 12px 16px; font-size: 11px; font-weight: bold; color: #4b5563;
  text-transform: uppercase; letter-spacing: 0.5px; border-bottom: 1px solid #1f2937;
}
.system-list { flex: 1; overflow-y: auto; padding: 10px; }
.sys-item {
  display: flex; align-items: center; gap: 10px; padding: 10px; margin-bottom: 4px;
  border-radius: 6px; cursor: pointer; transition: all 0.2s; border: 1px solid transparent;
}
.sys-item:hover { background: #1f2937; }
.sys-item.active { background: #1e3a8a; border-color: #3b82f6; }
.sys-icon { font-size: 16px; }
.sys-info { flex: 1; overflow: hidden; }
.sys-name { font-size: 13px; font-weight: 500; color: #cbd5e1; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.sys-id { font-size: 10px; color: #64748b; font-family: 'Consolas', monospace; }
.sys-item.active .sys-name { color: #fff; }
.sys-item.active .sys-id { color: #93c5fd; }
.sys-light { width: 6px; height: 6px; border-radius: 50%; background: #374151; }
.sys-item.hasData .sys-light { background: #10b981; box-shadow: 0 0 4px #10b981; }

/* ========== Center Stage ========== */
.center-stage { flex: 1; display: flex; flex-direction: column; padding: 16px; gap: 16px; overflow: hidden; }

/* KPI Cards */
.kpi-row { display: flex; gap: 16px; }
.kpi-card {
  flex: 1; background: #111827; border: 1px solid #1f2937; border-radius: 6px; padding: 12px;
  display: flex; flex-direction: column; gap: 4px;
}
.kpi-title { font-size: 10px; color: #6b7280; font-weight: bold; }
.kpi-value { font-size: 20px; font-family: 'Consolas', monospace; font-weight: 600; }
.unit { font-size: 12px; color: #6b7280; font-weight: normal; }
.text-green { color: #10b981; }
.text-blue { color: #3b82f6; }
.text-yellow { color: #f59e0b; }

/* Grid Layout for Param & Chart */
.monitor-grid { flex: 1; display: flex; gap: 16px; min-height: 0; }
.panel {
  background: #111827; border: 1px solid #1f2937; border-radius: 6px;
  display: flex; flex-direction: column; overflow: hidden;
}
.param-panel { width: 320px; }
.chart-panel { flex: 1; }

.panel .panel-header {
  display: flex; justify-content: space-between; align-items: center;
  background: #161e2e;
}
.tag { background: #374151; color: #cbd5e1; padding: 2px 6px; border-radius: 4px; font-size: 10px; }
.tag.info { background: #1e3a8a; color: #bfdbfe; font-family: 'Consolas', monospace; }

/* Param Table */
.param-table-wrapper { flex: 1; overflow-y: auto; }
.param-table { width: 100%; border-collapse: collapse; font-size: 12px; font-family: 'Consolas', monospace; }
.param-table th {
  text-align: left; padding: 8px 12px; color: #6b7280; font-weight: normal; font-size: 10px;
  position: sticky; top: 0; background: #161e2e; border-bottom: 1px solid #374151;
}
.param-table td { padding: 8px 12px; border-bottom: 1px solid #1f2937; cursor: pointer; }
.param-table tr:hover { background: #1f2937; }
.param-table tr.selected { background: #172554; border-left: 3px solid #3b82f6; }
.col-key { color: #9ca3af; }
.col-val { color: #38bdf8; font-weight: bold; text-align: right; }
.col-unit { color: #4b5563; width: 30px; text-align: center; }
.empty-text { text-align: center; padding: 40px; color: #4b5563; }

/* Chart */
.chart-container { flex: 1; position: relative; width: 100%; }

/* ========== Right Bar (Commands & Logs) ========== */
.right-bar { width: 280px; display: flex; flex-direction: column; gap: 16px; padding: 16px 16px 16px 0; }
.cmd-panel { flex: 1; min-height: 0; }
.log-panel { height: 200px; }

.cmd-box { flex: 1; display: flex; flex-direction: column; padding: 10px; gap: 10px; overflow: hidden; }
.search-box {
  display: flex; align-items: center; background: #0b0e14; border: 1px solid #374151;
  padding: 6px 10px; border-radius: 4px; gap: 8px;
}
.search-box input {
  background: transparent; border: none; color: white; width: 100%; outline: none; font-size: 12px;
}
.cmd-list { flex: 1; overflow-y: auto; display: flex; flex-direction: column; gap: 8px; }
.cmd-item {
  background: #161e2e; border: 1px solid #1f2937; padding: 8px; border-radius: 4px;
}
.cmd-header { display: flex; justify-content: space-between; align-items: center; margin-bottom: 4px; }
.cmd-code { color: #f59e0b; font-weight: bold; font-size: 11px; font-family: 'Consolas', monospace; }
.btn-send {
  background: #1e3a8a; color: #bfdbfe; border: 1px solid #2563eb;
  font-size: 10px; padding: 2px 8px; border-radius: 2px; cursor: pointer;
}
.btn-send:hover { background: #2563eb; color: white; }
.btn-send:active { transform: translateY(1px); }
.cmd-desc { font-size: 11px; color: #9ca3af; line-height: 1.3; }

.log-list { flex: 1; overflow-y: auto; padding: 8px; font-family: 'Consolas', monospace; font-size: 11px; }
.log-entry { margin-bottom: 4px; display: flex; gap: 8px; }
.log-entry .time { color: #4b5563; }
.log-entry .msg { color: #9ca3af; }
.log-entry.cmd .msg { color: #f59e0b; }
.log-entry.error .msg { color: #ef4444; }
</style>