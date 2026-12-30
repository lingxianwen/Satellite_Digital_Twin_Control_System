<template>
  <div class="sim-content">
    <div class="sim-section-head">
      <div><h3>卫星配置</h3><p>从卫星列表选择一颗卫星，并保存其显示与功能参数。</p></div>
      <span class="sim-subtle">{{ scene.satellites.length }} 颗卫星</span>
    </div>
    <div v-if="draft" class="sim-editor-layout">
      <aside class="sim-rail" aria-label="卫星列表">
        <button
          v-for="satellite in scene.satellites" :key="satellite.id" type="button"
          :class="['sim-rail-item', { selected: satellite.id === draft.id }]" :aria-pressed="satellite.id === draft.id"
          @click="choose(satellite)"
        >
          <strong>{{ satellite.name }}</strong>
          <small><span>{{ satellite.code }}</span><span>{{ satellite.configured ? '已配置' : '待配置' }}</span></small>
        </button>
      </aside>

      <form class="sim-editor-form" @submit.prevent="save">
        <div v-if="importCandidates.length" class="sim-import">
          <label class="sim-field">从已有卫星导入
            <select v-model="importId">
              <option value="">选择源卫星</option>
              <option v-for="satellite in importCandidates" :key="satellite.id" :value="satellite.id">
                {{ satellite.name }} · {{ satelliteTypes[satellite.type] }} · {{ satellite.code }}
              </option>
            </select>
          </label>
          <button data-action="secondary" type="button" class="sim-button" :disabled="!importId" @click="importSatellite">导入参数</button>
          <small v-if="importSource" class="sim-subtle sim-span">{{ importSource.description }}</small>
        </div>

        <section class="sim-form-section">
          <h4>显示信息</h4>
          <div class="sim-grid">
            <label class="sim-field">卫星名称 <input v-model.trim="draft.name" required maxlength="120"></label>
            <label class="sim-field">卫星代号 <input v-model.trim="draft.code" maxlength="4" pattern="[0-9a-fA-F]{4}" title="输入 0000 至 FFFF 的四位十六进制值" required></label>
            <label class="sim-field sim-span">遥控与遥测数据源
              <select v-model="draft.sourceCode">
                <option value="">未绑定</option>
                <option v-for="source in sources" :key="source.satelliteCode" :value="source.satelliteCode">
                  {{ source.satelliteName }} · {{ source.satelliteCode }}
                </option>
              </select>
              <small v-if="sourceError">无法读取可绑定的卫星。</small>
            </label>
            <label class="sim-field">卫星初始时间 <input v-model="draft.start" type="datetime-local" step="1" required></label>
            <label class="sim-field">卫星结束时间 <input v-model="draft.end" type="datetime-local" step="1" :required="!scene.unlimited"><small v-if="scene.unlimited">留空表示随场景无限运行</small></label>
            <label class="sim-field">卫星概览图标
              <select v-if="!customIcon" v-model="draft.assets.icon">
                <option>默认卫星标记</option><option>圆点标记</option><option>菱形标记</option>
              </select>
              <span v-else class="sim-subtle sim-break">{{ draft.assets.icon }} <button data-action="quiet" data-size="compact" class="sim-inline" type="button" @click="resetAsset('icon', '默认卫星标记')">恢复默认</button></span>
              <input type="file" accept="image/*" @change="setAsset($event, 'icon')">
            </label>
            <label class="sim-field sim-span">3D 模型
              <select v-model="modelFile" :disabled="!editable">
                <option value="auto">自动分配卫星构型</option>
                <option v-if="customModel && !customModels.some(m => 'custom:' + m.id === modelFile)" :value="modelFile">{{ draft.assets.model }}（自定义）</option>
                <optgroup label="内置精细模型（含内部透视/推进点火/机械臂）">
                  <option v-for="item in builtinSatelliteModels" :key="item.file" :value="item.file">{{ item.name }}</option>
                </optgroup>
                <optgroup v-if="customModels.length" label="全局自定义 GLB 模型库">
                  <option v-for="item in customModels" :key="item.id" :value="'custom:' + item.id">{{ item.name }}（自定义 GLB）</option>
                </optgroup>
              </select>
              <input type="file" accept=".glb,.gltf" :disabled="!editable" aria-label="上传自定义 3D 模型" @change="setAsset($event, 'model')">
            </label>
            <fieldset class="scene-model-appearance sim-span" :disabled="!editable">
              <legend>模型外观</legend>
              <SatelliteAppearanceFields v-model="draftAppearance" :articulated="Boolean(draftModel?.articulated)" />
            </fieldset>
            <details class="scene-model-details sim-span" @toggle="previewOpen = ($event.target as HTMLDetailsElement).open">
              <summary>三维模型预览</summary>
              <div v-if="previewOpen && draftModel" class="scene-model-preview">
                <SatelliteModelViewport :model="draftModel" />
              </div>
            </details>
            <label class="sim-field sim-span">卫星描述
              <textarea v-model="draft.description" rows="2" maxlength="200"></textarea>
              <small class="sim-align-end">{{ draft.description.length }} / 200</small>
            </label>
          </div>
          <div v-if="draft.assetRefs && Object.keys(draft.assetRefs).length" class="sim-actions">
            <a data-action="quiet" data-size="compact" v-for="(assetId, key) in draft.assetRefs" :key="key" class="sim-button sim-inline"
              :href="'/api/simulation/scenes/assets/' + assetId" download>{{ draft.assets[key] }}</a>
          </div>
        </section>

        <section class="sim-form-section">
          <h4>功能信息</h4>
          <div class="sim-grid">
            <label class="sim-field">卫星类型
              <select v-model="draft.type" @change="syncDescription">
                <option v-for="(label, type) in satelliteTypes" :key="type" :value="type">{{ label }}</option>
              </select>
            </label>
            <template v-if="draft.type !== 'external'">
              <label class="sim-field">轨道类型
                <select v-model="draft.orbitType"><option value="elements">轨道根数</option><option value="state">瞬时轨道</option></select>
              </label>
              <label v-if="draft.orbitType === 'state'" class="sim-field sim-span">轨道历元 <input v-model="draft.epoch" type="datetime-local" step="1" required></label>
              <label v-for="[key, label, unit] in orbitFields[draft.orbitType]" :key="key" class="sim-field">
                {{ label }}{{ unit ? `（${unit}）` : '' }}
                <input v-model.number="draft.orbit[key]" type="number" step="any" required>
              </label>
            </template>
            <label v-else class="sim-field">TLE 轨道文件
              <input type="file" accept=".tle,.txt,.2le,.3le" @change="setAsset($event, 'tle')">
              <small class="sim-break">{{ draft.assets.tle || '请选择 TLE 文件' }}</small>
            </label>

            <template v-if="draft.type === 'mission'">
              <div class="sim-subtle sim-span">遥测数据使用默认遥测表。</div>
              <label class="sim-field">综电遥测 APID <input v-model.trim="draft.powerApid" maxlength="4" pattern="[0-9a-fA-F]{4}" required></label>
              <label class="sim-field">GNC 遥测 APID <input v-model.trim="draft.gncApid" maxlength="4" pattern="[0-9a-fA-F]{4}" required></label>
              <label class="sim-check sim-span"><input v-model="draft.detect" type="checkbox" @change="syncDescription"> 光电探测</label>
            </template>

            <template v-if="draft.type === 'engineering'">
              <label class="sim-field">遥控指令文件
                <input type="file" @change="setAsset($event, 'command')"><small class="sim-break">{{ draft.assets.command }}</small>
              </label>
              <label class="sim-field">遥测数据文件
                <input type="file" @change="setAsset($event, 'telemetry')"><small class="sim-break">{{ draft.assets.telemetry }}</small>
              </label>
              <label class="sim-field">平台构成
                <select v-model="draft.platform"><option value="integrated">集成卫星</option><option value="sensors">自定义传感器</option></select>
              </label>
              <label class="sim-field">载荷构成
                <select v-model="draft.payload" @change="syncDescription">
                  <option value="">无载荷</option>
                  <option v-for="(payload, key) in payloads" :key="key" :value="key">{{ payload.label }}</option>
                </select>
              </label>
              <div v-if="draft.platform === 'sensors'" class="sim-field sim-span">
                <span>传感器配置</span>
                <small>传感器类别和参数名称待定，可先填写自定义名称。</small>
                <div class="sim-sensors">
                  <button data-action="secondary" v-for="slot in sensorSlots" :key="slot" type="button" class="sim-button" @click="editSensor(slot)">
                    {{ draft.sensors[slot]?.name || slot }}{{ draft.sensors[slot] ? ` × ${draft.sensors[slot].count}` : '' }}
                  </button>
                </div>
              </div>
            </template>
          </div>
        </section>

        <p v-if="error" class="sim-notice error sim-inline-notice" role="alert">{{ error }}</p>
        <div class="sim-footer">
          <button data-action="danger" type="button" class="sim-button danger" :disabled="!editable || scene.satellites.length <= 1" @click="remove">删除卫星</button>
          <button data-action="primary" type="submit" class="sim-button primary" :disabled="!editable">保存卫星</button>
        </div>
      </form>
    </div>

    <dialog ref="sensorDialog" class="sim-dialog">
      <form @submit.prevent="saveSensor">
        <div class="sim-section-head"><h3>{{ sensorSlot }}配置</h3></div>
        <div class="sim-grid">
          <label class="sim-field">配置名称 <input v-model.trim="sensorDraft.name" maxlength="60" required></label>
          <label class="sim-field">数量 <input v-model.number="sensorDraft.count" type="number" min="1" step="1" required></label>
        </div>
        <div v-for="(parameter, index) in sensorDraft.parameters" :key="index" class="sim-parameter-row">
          <label class="sim-field">参数名称 <input v-model.trim="parameter.name" required></label>
          <label class="sim-field">数值 <input v-model.number="parameter.value" type="number" step="any" required></label>
          <button data-action="secondary" type="button" class="sim-button" @click="sensorDraft.parameters.splice(index, 1)">移除</button>
        </div>
        <button data-action="secondary" type="button" class="sim-button" @click="sensorDraft.parameters.push({ name: '', value: '' })">＋ 添加参数</button>
        <div class="sim-footer">
          <button data-action="danger" v-if="draft?.sensors[sensorSlot]" type="button" class="sim-button danger" @click="clearSensor">移除此传感器</button>
          <div class="sim-actions sim-align-end">
            <button data-action="secondary" type="button" class="sim-button" @click="sensorDialog?.close()">取消</button>
            <button data-action="primary" type="submit" class="sim-button primary">应用配置</button>
          </div>
        </div>
      </form>
    </dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import SatelliteAppearanceFields from '../components/SatelliteAppearanceFields.vue'
import SatelliteModelViewport from '../components/SatelliteModelViewport.vue'
import { copy, orbitFields, payloads, satelliteTypes, sensorSlots } from './model'
import type { AssetKey, Satellite, Scene, Sensor } from './model'
import type { SatelliteSource } from './sceneSources'
import { builtinSatelliteModels, configuredModelFile, listCustomModels, modelAppearance, sceneSatelliteModel } from './satelliteModels'
import type { CustomModelRecord } from './satelliteModels'
import { platformJson } from '../utils/platformApi'

const props = defineProps<{ scene: Scene; editable: boolean }>()
const emit = defineEmits<{ save: [satellite: Satellite, attachments: Partial<Record<AssetKey, File>>]; remove: [id: string] }>()
const draft = ref<Satellite | undefined>(props.scene.satellites[0] && copy(props.scene.satellites[0]))
const attachments = ref<Partial<Record<AssetKey, File>>>({})
const sources = ref<SatelliteSource[]>([])
const customModels = ref<CustomModelRecord[]>([])
const sourceError = ref(false)
onMounted(async () => {
  try { sources.value = await platformJson<SatelliteSource[]>('/api/telemetry/meta/satellites') }
  catch { sourceError.value = true }
  listCustomModels().then(items => { customModels.value = items }).catch(() => {})
})
const error = ref('')
const importId = ref('')
const importCandidates = computed(() => props.scene.satellites.filter((item) => item.id !== draft.value?.id))
const importSource = computed(() => importCandidates.value.find((item) => item.id === importId.value))
const customIcon = computed(() => draft.value && !['默认卫星标记', '圆点标记', '菱形标记'].includes(draft.value.assets.icon))
const uploadedModelChoice = 'uploaded'
const modelFile = computed({
  get: () => {
    if (!draft.value) return 'auto'
    if (attachments.value.model || draft.value.assetRefs?.model) return uploadedModelChoice
    return configuredModelFile(draft.value)
  },
  set: file => {
    if (file === uploadedModelChoice) return
    resetAsset('model', file)
    if (draft.value) draft.value.modelAppearance = modelAppearance(draft.value.modelAppearance)
  },
})
const customModel = computed(() => modelFile.value !== 'auto' && !builtinSatelliteModels.some(item => item.file === modelFile.value))
const draftAppearance = computed({
  get: () => modelAppearance(draft.value?.modelAppearance),
  set: value => {
    if (!draft.value) return
    if (modelFile.value === 'auto') draft.value.assets.model = 'auto'
    draft.value.modelAppearance = modelAppearance(value)
  },
})
const previewOpen = ref(false)
const pendingModelUrl = ref('')
watch(() => attachments.value.model, (file, _, onCleanup) => {
  const url = file ? URL.createObjectURL(file) : ''
  pendingModelUrl.value = url
  if (url) onCleanup(() => URL.revokeObjectURL(url))
})
const draftModel = computed(() => {
  const satellite = draft.value
  if (!satellite) return undefined
  const index = props.scene.satellites.findIndex(item => item.id === satellite.id)
  const model = sceneSatelliteModel(satellite, index)
  if (!pendingModelUrl.value) return model
  return { ...model, file: satellite.assets.model, name: satellite.assets.model, url: pendingModelUrl.value, articulated: false }
})
const sensorDialog = ref<HTMLDialogElement>()
const sensorSlot = ref('')
const sensorDraft = ref<Sensor>({ name: '', count: 1, parameters: [] })

function choose(satellite: Satellite) {
  draft.value = { ...copy(satellite), sourceCode: satellite.sourceCode ?? '' }
  attachments.value = {}
  importId.value = ''
  error.value = ''
}

watch(() => props.scene.revision, () => {
  const next = props.scene.satellites.find(item => item.id === draft.value?.id) ?? props.scene.satellites[0]
  if (next) choose(next)
})

function importSatellite() {
  if (!draft.value || !importSource.value) return
  const { id, name, code, sourceCode } = draft.value
  draft.value = { ...copy(importSource.value), id, name, code, sourceCode }
  attachments.value = {}
  error.value = ''
}

function setAsset(event: Event, key: AssetKey) {
  const input = event.target as HTMLInputElement
  if (input.files?.[0] && draft.value) {
    attachments.value[key] = input.files[0]
    draft.value.assets[key] = input.files[0].name
    if (key === 'model') draft.value.modelAppearance = modelAppearance(draft.value.modelAppearance)
  }
}

function resetAsset(key: AssetKey, name: string) {
  if (!draft.value) return
  draft.value.assets[key] = name
  delete attachments.value[key]
  if (draft.value.assetRefs) delete draft.value.assetRefs[key]
}

function syncDescription() {
  const satellite = draft.value
  if (!satellite || (satellite.description && !/^(工程级卫星|任务级卫星|外部卫星)，[^，]+，(具备|不具备)探测功能。$/.test(satellite.description))) return
  const payload = satellite.type === 'engineering' ? satellite.payload : ''
  const detection = payload === 'optical' || (satellite.type === 'mission' && satellite.detect)
  satellite.description = `${satelliteTypes[satellite.type]}，${payload ? '载荷为' + payloads[payload].label : '无载荷'}，${detection ? '具备' : '不具备'}探测功能。`
}

function editSensor(slot: string) {
  sensorSlot.value = slot
  const existing = draft.value?.sensors[slot]
  sensorDraft.value = existing ? copy(existing) : { name: slot, count: 1, parameters: [] }
  sensorDialog.value?.showModal()
}

function saveSensor() {
  if (!draft.value || !sensorDraft.value.name) return
  draft.value.sensors[sensorSlot.value] = copy(sensorDraft.value)
  sensorDialog.value?.close()
}

function clearSensor() {
  if (draft.value) delete draft.value.sensors[sensorSlot.value]
  sensorDialog.value?.close()
}

function save() {
  const satellite = draft.value
  if (!satellite || !props.editable) return
  if (!satellite.name) { error.value = '请输入卫星名称。'; return }
  satellite.code = satellite.code.toUpperCase()
  if (props.scene.satellites.some((item) => item.id !== satellite.id && (item.code === satellite.code || item.name === satellite.name))) {
    error.value = '同一场景中的卫星名称和代号必须唯一。'
    return
  }
  if (satellite.end && new Date(satellite.end) <= new Date(satellite.start)) {
    error.value = '卫星结束时间必须晚于初始时间。'
    return
  }
  if (satellite.type === 'external' && !satellite.assets.tle) {
    error.value = '请为外部卫星选择 TLE 文件。'
    return
  }
  satellite.powerApid = satellite.powerApid.toUpperCase()
  satellite.gncApid = satellite.gncApid.toUpperCase()
  satellite.configured = true
  error.value = ''
  emit('save', copy(satellite), { ...attachments.value })
}

function remove() {
  if (!props.editable || !draft.value || !window.confirm(`删除「${draft.value.name}」？`)) return
  const id = draft.value.id
  const next = props.scene.satellites.find((item) => item.id !== id)
  if (!next) return
  emit('remove', id)
}
</script>

<style scoped>
.scene-model-appearance { margin: 0; border: 1px solid #32465f; border-radius: 6px; padding: 8px 10px 10px; }
.scene-model-appearance legend { padding-inline: 5px; color: #bbd0e7; }
.scene-model-details summary { cursor: pointer; color: #a6dcf8; }
.scene-model-preview { height: 260px; margin-top: 8px; border: 1px solid #32465f; }
</style>
