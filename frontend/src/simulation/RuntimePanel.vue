<template>
  <div class="sim-content">
    <div class="sim-section-head">
      <div><h3>运行状态</h3><p>查看场景运行状态和本地数据库中的遥测记录。</p></div>
    </div>
    <div class="sim-metrics">
      <div><small>仿真时钟</small><strong class="sim-mono">{{ runtime ? formatTime(runtime.clock) : '—' }}</strong></div>
      <div><small>运行速度</small><strong class="sim-mono">{{ runtime ? runtime.speed + '×' : '—' }}</strong></div>
      <div><small>协同卫星</small><strong class="sim-mono">{{ synchronizedCount }} / {{ scene.satellites.length }}</strong></div>
    </div>
    <div class="sim-actions sim-controls">
      <button data-action="secondary" v-for="[action, label] in controls" :key="action" class="sim-button" type="button"
        :disabled="!editable || !runtime || runtime.state === 'idle'" @click="emit('control', action)">
        {{ action === 'toggle' && runtime?.state === 'paused' ? '继续' : label }}
      </button>
    </div>

    <section class="sim-form-section">
      <h4>卫星协同状态</h4>
      <div class="sim-table-wrap">
        <table class="sim-table">
          <thead><tr><th>卫星</th><th>代号</th><th>类型</th><th>协同状态</th><th>配置</th><th>仿真步数</th><th>运行倍速</th><th>仿真时刻</th></tr></thead>
          <tbody>
            <tr v-for="satellite in scene.satellites" :key="satellite.id">
              <td>{{ satellite.name }}</td><td class="sim-mono">{{ satellite.code }}</td><td>{{ satelliteTypes[satellite.type] }}</td>
              <td><span :class="['sim-status', satelliteState(satellite).style]">{{ satelliteState(satellite).label }}</span></td>
              <td>{{ satellite.configured ? '已保存' : '未保存' }}</td>
              <td class="sim-mono">{{ satellite.configured && runtime ? runtime.steps : '—' }}</td>
              <td class="sim-mono">{{ satelliteReady(satellite) ? runtime?.speed + '×' : '—' }}</td>
              <td class="sim-mono">{{ runtime ? formatTime(runtime.clock) : '—' }}</td>
            </tr>
          </tbody>
        </table>
      </div>
    </section>

    <section class="sim-form-section">
      <div class="sim-section-head">
        <div><h4>时序数据</h4><p>{{ category ? '本地数据库 · 最近 120 条采样' : '当前场景 · 本地仿真时钟' }}</p></div>
        <button data-action="secondary" type="button" class="sim-button" :disabled="!rows.length" @click="download">导出 Excel</button>
      </div>
      <div class="sim-actions sim-categories" aria-label="时序数据分类">
        <button data-action="tab" v-for="(item, index) in categories" :key="item.name" type="button" :class="['sim-button', { active: category === index }]" :aria-pressed="category === index" @click="category = index">{{ item.name }}</button>
      </div>
      <label v-if="category" class="sim-field sim-data-satellite">本地遥测卫星
        <select v-model="satelliteId" :disabled="!localSatellites.length">
          <option v-if="!localSatellites.length" value="">暂无本地遥测卫星</option>
          <option v-for="satellite in localSatellites" :key="satellite.id" :value="satellite.id">{{ satellite.satelliteName }}</option>
        </select>
      </label>
      <div class="sim-table-wrap">
        <table class="sim-table">
          <thead><tr><th>{{ category ? '采样时刻' : '仿真时刻' }}</th><th v-for="parameter in parameters" :key="parameter">{{ parameter }}</th></tr></thead>
          <tbody>
            <tr v-for="(row, index) in rows.slice(0, 12)" :key="index"><td v-for="(value, column) in row" :key="column" class="sim-mono">{{ value }}</td></tr>
            <tr v-if="!rows.length"><td :colspan="parameters.length + 1" class="sim-empty">{{ category ? (localError || '等待本地数据库采样。') : '启动场景后生成运行记录。' }}</td></tr>
          </tbody>
        </table>
      </div>
    </section>
  </div>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, shallowRef, watch } from 'vue'
import { localDateTime, satelliteTypes } from './model'
import type { Satellite, Scene } from './model'
import { exportSpreadsheet } from './runtime'
import type { Runtime, RuntimeControl } from './runtime'
import { localTelemetryStream, readLocalSatellites } from '../utils/localTelemetry'
import type { LocalPacket, LocalSatellite } from '../utils/localTelemetry'

const props = defineProps<{ scene: Scene; runtime?: Runtime; editable: boolean }>()
const emit = defineEmits<{ control: [action: RuntimeControl] }>()
const controls: [RuntimeControl, string][] = [['toggle', '暂停'], ['slower', '减速'], ['faster', '加速'], ['min', '最小速度'], ['max', '最大速度'], ['reset', '恢复常速']]
const categories = [
  { name: '运行步进', parameters: ['仿真倍速', '相邻采样步长（s）'], codes: [] },
  { name: '轨道位置', parameters: ['位置 X（m）', '位置 Y（m）', '位置 Z（m）'], codes: ['TMEGNC1003', 'TMEGNC1004', 'TMEGNC1005'] },
  { name: '轨道速度', parameters: ['速度 X（m/s）', '速度 Y（m/s）', '速度 Z（m/s）'], codes: ['TMEGNC1006', 'TMEGNC1007', 'TMEGNC1008'] },
  { name: '姿态', parameters: ['滚转角速度（°/s）', '俯仰角速度（°/s）', '偏航角速度（°/s）'], codes: ['TMEGNC2053', 'TMEGNC2054', 'TMEGNC2055'] },
  { name: '能源', parameters: ['母线电压（V）', '电池电量（%）'], codes: ['TMEZD01002', 'TMEZD01004'] },
  { name: '热控', parameters: ['综合电子温度（°C）', '蓄电池温度（°C）'], codes: ['TMEZD01088', 'TMEZD01071'] },
  { name: '通信', parameters: ['链路利用率'], codes: ['TMEZD01247'] },
  { name: '载荷', parameters: ['载荷温度（°C）', '相机增益（%）'], codes: ['TMEZD01085', 'TMEZD01102'] },
]
const category = ref(0)
const parameters = computed(() => categories[category.value]!.parameters)
const satelliteId = ref('')
const localSatellites = shallowRef<LocalSatellite[]>([])
const packets = shallowRef<LocalPacket[]>([])
const localError = ref('')
const catalogRequest = new AbortController()
let stopLocal: (() => void) | undefined

const rows = computed(() => {
  const item = categories[category.value]!
  if (!category.value) {
    const samples = props.runtime?.samples ?? []
    return samples.map((sample, index) => {
      const previous = samples[index - 1]
      return [formatTime(sample.clock), sample.speed, previous ? (sample.clock - previous.clock) / 1000 : '—']
    }).reverse()
  }
  const byTime = new Map<string, Record<string, number>>()
  for (const packet of packets.value) {
    let values = byTime.get(packet._TIME)
    if (!values) byTime.set(packet._TIME, values = {})
    for (const code of item.codes) {
      const value = packet._PARAMS[code]?.value
      if (value !== undefined) values[code] = value
    }
  }
  return [...byTime].reverse().map(([time, values]) => [
    formatTime(Date.parse(time)), ...item.codes.map(code => values[code] === undefined ? '—' : Number(values[code].toFixed(4))),
  ])
})
const synchronizedCount = computed(() => props.scene.satellites.filter(satelliteReady).length)

watch([satelliteId, () => category.value > 0], ([id, enabled]) => {
  stopLocal?.()
  packets.value = []
  localError.value = ''
  if (!id || !enabled) return
  stopLocal = localTelemetryStream(snapshots => {
    localError.value = ''
    const entries = snapshots[id]?.packets || []
    const packetsPerSample = localSatellites.value.find(satellite => satellite.id === id)?.apids.length || 1
    if (entries.length) packets.value = [...packets.value, ...entries].slice(-120 * packetsPerSample)
  }, error => { localError.value = error.message }, { satellite: id })
})

onMounted(async () => {
  try {
    localSatellites.value = await readLocalSatellites(AbortSignal.any([catalogRequest.signal, AbortSignal.timeout(4000)]))
    satelliteId.value = localSatellites.value[0]?.id || ''
  } catch (error) {
    if (!catalogRequest.signal.aborted) localError.value = (error as Error).message
  }
})

onBeforeUnmount(() => {
  catalogRequest.abort()
  stopLocal?.()
})

function formatTime(clock: number) { return localDateTime(clock).replace('T', ' ') }

function satelliteReady(satellite: Satellite) {
  return satellite.configured && props.runtime?.state === 'running'
}

function satelliteState(satellite: Satellite) {
  if (!satellite.configured) return { style: 'error', label: '异常 · 待配置' }
  if (props.runtime?.state === 'paused') return { style: 'paused', label: '已暂停' }
  return satelliteReady(satellite) ? { style: 'running', label: '正常' } : { style: 'idle', label: '待运行' }
}

function download() {
  const name = category.value ? satelliteId.value : props.scene.name
  exportSpreadsheet(`${name}-${categories[category.value]!.name}`, [[category.value ? '采样时刻' : '仿真时刻', ...parameters.value], ...rows.value])
}
</script>
