<template>
  <div class="sim-content">
    <div class="sim-section-head">
      <div>
        <h3>{{ isPlan ? '场景工作控制' : '故障注入' }}</h3>
        <p>{{ isPlan ? '选择卫星，填写约束与规划参数，生成本地轨迹规划预览。' : '选择卫星、功能组件和故障模式，记录本地预览操作。' }}</p>
      </div>
    </div>
    <p v-if="!editable" class="sim-notice" role="status">当前角色为只读模式，仅管理员与场景操作人员可提交{{ isPlan ? '轨迹规划' : '故障注入' }}。</p>
    <form @submit.prevent="submit">
      <div class="sim-grid">
        <label class="sim-field" :class="{ 'sim-span': isPlan }">目标卫星
          <select v-model="satelliteId" :disabled="!editable" required @change="component = ''">
            <option v-for="item in scene.satellites" :key="item.id" :value="item.id">{{ item.name }} · {{ item.code }}</option>
          </select>
        </label>
        <template v-if="!isPlan">
          <label class="sim-field">功能组件
            <select v-model="component" :disabled="!editable" required>
              <option value="" disabled>{{ components.length ? '请选择组件' : '该卫星没有可配置组件' }}</option>
              <option v-for="item in components" :key="item.id" :value="item.id">{{ item.name }}</option>
            </select>
          </label>
          <label class="sim-field">故障模式
            <select v-model="faultMode" :disabled="!editable" required>
              <option value="" disabled>请选择故障模式</option>
              <option>失效</option><option>输出异常</option><option>间歇异常</option>
            </select>
          </label>
        </template>
      </div>
      <template v-if="isPlan">
        <p class="sim-subtle sim-planning-hint">正式字段待定，预览中使用临时参数名称。</p>
        <section v-for="(group, groupIndex) in groups" :key="group" class="sim-form-section">
          <h4>{{ group }}</h4>
          <div class="sim-grid">
            <label v-for="n in 5" :key="n" class="sim-field">{{ groupIndex === 0 ? '约束参数' : '规划参数' }} {{ n }}
              <input v-model.trim="parameters[groupIndex * 5 + n - 1]" :disabled="!editable" maxlength="80" placeholder="输入参数值">
            </label>
          </div>
        </section>
      </template>
      <div class="sim-footer">
        <button data-action="primary" type="submit" class="sim-button primary sim-align-end" :disabled="!editable || !canSubmit">{{ isPlan ? '轨迹规划' : '注入预览' }}</button>
      </div>
    </form>
    <section class="sim-form-section">
      <h4>{{ isPlan ? '轨迹规划记录' : '故障注入记录' }}</h4>
      <div class="sim-table-wrap">
        <table class="sim-table">
          <thead><tr><th>指令预览</th><th>卫星名称</th><th>记录时间</th><th>操作人</th></tr></thead>
          <tbody>
            <tr v-for="record in visibleRecords" :key="record.id">
              <td class="sim-break">{{ record.command }}</td><td>{{ record.satelliteName }}</td>
              <td class="sim-mono">{{ localDateTime(record.time).replace('T', ' ') }}</td><td>{{ record.operator }}</td>
            </tr>
            <tr v-if="!visibleRecords.length"><td colspan="4" class="sim-empty">暂无本地记录</td></tr>
          </tbody>
        </table>
      </div>
    </section>
  </div>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import { localDateTime, newId, userName } from './model'
import type { Scene, WorkRecord } from './model'

const props = withDefaults(defineProps<{ scene: Scene; kind: WorkRecord['kind']; records: WorkRecord[]; editable?: boolean }>(), {
  editable: false,
})
const emit = defineEmits<{ record: [record: WorkRecord] }>()
const isPlan = computed(() => props.kind === 'plan')
const groups = ['卫星机动约束', '轨迹规划参数']
const parameters = ref(Array<string>(10).fill(''))
const satelliteId = ref(props.scene.satellites[0]?.id ?? '')
const component = ref('')
const faultMode = ref('')
const satellite = computed(() => props.scene.satellites.find((item) => item.id === satelliteId.value))
const components = computed(() => {
  const item = satellite.value
  if (!item || item.type === 'external') return []
  if (item.type === 'mission') return [{ id: 'communication', name: '通信' }]
  const sensors = item.platform === 'sensors' ? Object.entries(item.sensors).map(([id, sensor]) => ({ id, name: sensor.name })) : []
  return [{ id: 'power', name: '电源' }, { id: 'communication', name: '通信' }, ...sensors]
})
const chosenComponent = computed(() => components.value.find((item) => item.id === component.value))
const canSubmit = computed(() => satellite.value && (isPlan.value ? parameters.value.some(Boolean) : chosenComponent.value && faultMode.value))
const visibleRecords = computed(() => props.records.filter((record) => record.kind === props.kind))

function submit() {
  if (!props.editable || !canSubmit.value || !satellite.value) return
  const command = isPlan.value
    ? '轨迹规划 · ' + parameters.value.flatMap((value, index) => {
      if (!value) return []
      return [`${index < 5 ? '约束' : '规划'} ${index % 5 + 1} = ${value}`]
    }).join('，')
    : `故障注入 · ${chosenComponent.value?.name} · ${faultMode.value}`
  emit('record', {
    id: newId(), sceneId: props.scene.id, kind: props.kind, satelliteName: satellite.value.name,
    command, time: Date.now(), operator: userName(),
  })
}
</script>
