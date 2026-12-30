<template>
  <div class="simulation-page sim-control-page">
    <header class="sim-top">
      <div class="sim-brand">
        <RouterLink data-action="quiet" to="/home" class="sim-back">← 首页</RouterLink>
        <span>卫星数字孪生测控系统</span>
      </div>
      <span class="sim-preview"><i></i> 运行预览</span>
    </header>

    <main class="sim-shell">
      <section class="sim-intro">
        <div>
          <h1>仿真控制</h1>
          <p>配置场景与卫星，查看仿真运行状态并预览控制操作。</p>
        </div>
        <p class="sim-intro-note">
          当前角色：{{ roleLabel }} · 运行中 {{ runningSceneCount }} 个场景 · {{ canEdit ? '支持多场景并行启停与编辑' : '只读查看模式（仅管理员与场景操作人员可编辑/启停）' }}
        </p>
      </section>

      <div class="sim-workspace">
        <aside class="sim-sidebar">
          <div class="sim-side-head">
            <div class="sim-heading-row"><h2>场景列表</h2><span class="sim-count">{{ scenes.length }}</span></div>
            <label class="sim-search">
              <span aria-hidden="true">⌕</span>
              <input v-model="query" aria-label="搜索场景" placeholder="搜索场景名称或域 ID">
            </label>
          </div>
          <div class="sim-scene-list">
            <button
              v-for="scene in visibleScenes" :key="scene.id" type="button"
              :class="['sim-scene-card', { selected: !creating && selectedId === scene.id }]"
              :aria-pressed="!creating && selectedId === scene.id" @click="selectScene(scene)"
            >
              <span class="sim-scene-name">
                <strong>{{ scene.name }}</strong>
                <span v-if="activeId === scene.id" class="sim-current">默认</span>
              </span>
              <span class="sim-scene-meta">{{ sceneModes[scene.mode].label }} · {{ scene.satellites.length }} 星</span>
              <span class="sim-scene-meta"><span class="sim-mono">域 {{ scene.domainId }}</span>
                <span :class="['sim-status', stateOf(scene.id)]">{{ stateText[stateOf(scene.id)] }}</span>
              </span>
            </button>
            <p v-if="!visibleScenes.length" class="sim-empty">{{ query ? '没有匹配的场景' : '暂无场景' }}</p>
          </div>
          <div class="sim-side-foot">
            <button data-action="primary" data-size="large" class="sim-button primary sim-full" type="button" :disabled="!canEdit || saving" @click="openNew">＋ 创建新场景</button>
            <button data-action="secondary" v-if="canEdit && localScenes.length" class="sim-button sim-full" type="button" :disabled="saving" @click="importLocal">导入浏览器中的场景（{{ localScenes.length }}）</button>
            <a data-action="quiet" :href="assetUrl('/float.html?source=rendezvous&view=proximity')" target="_blank" rel="noopener" class="sim-button sim-full" style="justify-content:center">固定双星演练（独立演示）</a>
          </div>
        </aside>

        <section class="sim-panel" aria-label="场景工作区">
          <div v-if="selected || creating" class="sim-panel-heading">
            <div>
              <div class="sim-heading-row">
                <h2>{{ creating ? (copySource ? '复制已有场景' : '创建新场景') : selected?.name }}</h2>
                <span v-if="!creating && selected" :class="['sim-status', stateOf(selected.id)]">{{ stateText[stateOf(selected.id)] }}</span>
              </div>
              <p v-if="!creating && selected">{{ sceneModes[selected.mode].label }} <span>·</span> 域 ID {{ selected.domainId }} <span>·</span> {{ configuredCount }}/{{ selected.satellites.length }} 颗卫星已配置</p>
              <p v-else-if="copySource">源场景：{{ copySource.name }}，请填写新名称和域 ID。</p>
              <p v-else>保存场景后，可逐颗配置卫星。</p>
            </div>
            <div v-if="!creating && selected" class="sim-actions">
              <button data-action="secondary" class="sim-button" type="button" :disabled="!canEdit || saving || activeId === selected.id" @click="activateScene">切换场景</button>
              <button data-action="primary" class="sim-button primary" type="button" :disabled="!canEdit || saving || stateOf(selected.id) !== 'idle'" @click="startScene(false)">启动场景</button>
              <button data-action="secondary" class="sim-button" type="button" :disabled="!canEdit || saving || stateOf(selected.id) === 'idle'" @click="startScene(true)">重启场景</button>
              <button data-action="danger" class="sim-button" type="button" :disabled="!canEdit || saving || stateOf(selected.id) === 'idle'" @click="stopScene">停止场景</button>
              <RouterLink data-action="secondary" v-if="stateOf(selected.id) !== 'idle' || activeId === selected.id" :to="{ name: 'mission' }" class="sim-button">查看视景 →</RouterLink>
              <a
                v-if="stateOf(selected.id) !== 'idle' || activeId === selected.id"
                data-action="secondary"
                :href="assetUrl(`/float.html?source=scene&scene=${encodeURIComponent(selected.id)}&view=${selected.mode}`)"
                target="_blank"
                rel="noopener"
                class="sim-button"
              >{{ selected.mode === 'formation' ? '编队独立视景 ↗' : selected.mode === 'proximity' ? '抵近独立视景 ↗' : '独立视景 ↗' }}</a>
            </div>
          </div>

          <nav v-if="!creating && selected" class="sim-tabs" aria-label="仿真控制功能">
            <button data-action="secondary"
              v-for="item in tabs" :key="item.key" type="button" :aria-pressed="tab === item.key"
              :class="{ active: tab === item.key }" @click="changeTab(item.key)"
            >{{ item.label }}</button>
          </nav>

          <p v-if="notice" :class="['sim-notice', { error: notice.error }]" role="status">{{ notice.text }}</p>

          <form v-if="(selected || creating) && tab === 'scene'" class="sim-content" @submit.prevent="saveScene">
            <div class="sim-section-head">
              <div><h3>基本信息</h3><p>设置场景的标识、运行时段和初始卫星数量。</p></div>
              <span v-if="!creating" class="sim-subtle">名称、域 ID 和模式已锁定</span>
            </div>
            <div class="sim-grid">
              <label class="sim-field">场景名称 <input v-model.trim="draft.name" :readonly="!creating" required maxlength="80" placeholder="输入场景名称"></label>
              <label class="sim-field">场景域 ID <input v-model.number="draft.domainId" :readonly="!creating" type="number" min="0" :max="maxDomainId" step="100" required placeholder="例如 400"><small>4 字节无符号整数，须为 100 的整数倍</small></label>
              <label class="sim-field">场景模式
                <select v-model="draft.mode" :disabled="!creating" @change="setModeCount">
                  <option v-for="(mode, key) in sceneModes" :key="key" :value="key">{{ mode.label }}</option>
                </select>
              </label>
              <label class="sim-field">卫星数量
                <input v-model.number="draft.count" :readonly="!canEdit || (creating && !copySource && draft.mode !== 'formation' && sceneModes[draft.mode].count !== null)" :min="draft.mode === 'formation' ? 2 : 1" max="89" type="number" step="1" required>
              </label>
              <label class="sim-field">起始运行时间 <input v-model="draft.start" :disabled="!canEdit" type="datetime-local" step="1" required></label>
              <div class="sim-field">
                <label for="sim-end-time">结束运行时间</label>
                <input id="sim-end-time" v-model="draft.end" type="datetime-local" step="1" :disabled="!canEdit || draft.unlimited" :required="!draft.unlimited">
                <label class="sim-check"><input v-model="draft.unlimited" :disabled="!canEdit" type="checkbox"> 无限运行</label>
              </div>
              <label class="sim-field sim-span">场景描述
                <textarea v-model="draft.description" :readonly="!canEdit" rows="3" maxlength="200" placeholder="描述场景的用途或运行条件"></textarea>
                <small class="sim-align-end">{{ draft.description.length }} / 200</small>
              </label>
            </div>
            <div class="sim-footer">
              <div v-if="!creating" class="sim-actions">
                <button data-action="secondary" class="sim-button" type="button" :disabled="!canEdit || saving" @click="openCopy">复制已有场景</button>
                <button data-action="danger" class="sim-button danger" type="button" :disabled="!canEdit || saving" @click="deleteScene">删除场景</button>
              </div>
              <div class="sim-actions sim-align-end">
                <button data-action="secondary" v-if="creating" class="sim-button" type="button" @click="cancelCreate">取消</button>
                <button data-action="primary" class="sim-button primary" type="submit" :disabled="!canEdit || saving">{{ creating ? '保存并配置卫星' : '保存场景' }}</button>
              </div>
            </div>
          </form>

          <template v-else-if="selected">
            <SatelliteEditor v-if="tab === 'satellite'" :key="selected.id" :scene="selected" :editable="canEdit && !saving" @save="saveSatellite" @remove="removeSatellite" />
            <template v-if="tab === 'runtime'">
              <div class="sim-actions" style="padding: 12px 16px 0">
                <RouterLink data-action="secondary" :to="{ path: '/containers', query: { tab: 'runtime', scene: selected.id } }">查看场景容器</RouterLink>
              </div>
              <RuntimePanel :key="selected.id" :scene="selected" :runtime="runtimes[selected.id]" :editable="canEdit && !saving" @control="controlRuntime" />
            </template>
            <WorkPanel v-if="tab === 'work' || tab === 'fault'" :key="selected.id + tab" :scene="selected" :kind="tab === 'work' ? 'plan' : 'fault'" :records="records.filter((record) => record.sceneId === selected?.id)" :editable="canEdit && !saving" @record="saveRecord" />
          </template>
          <div v-else class="sim-empty sim-empty-panel">
            <h2>暂无场景</h2>
            <p>创建场景后，可以配置卫星并预览运行状态。</p>
          </div>
        </section>
      </div>
    </main>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from 'vue'
import SatelliteEditor from '../simulation/SatelliteEditor.vue'
import RuntimePanel from '../simulation/RuntimePanel.vue'
import WorkPanel from '../simulation/WorkPanel.vue'
import { blankScene, copy, loadLocal, newId, newSatellite, sceneKey, sceneModes, userName } from '../simulation/model'
import type { AssetKey, Satellite, Scene, SceneFields, WorkRecord } from '../simulation/model'
import { platformJson } from '../utils/platformApi'
import { canOperateSceneRole, getRoleLabel, getStoredRole } from '../utils/roles'
import { getCurrentScene } from '../simulation/sceneSources'
import { cacheSceneRuntime, hydrateSceneRuntimes, readSceneRuntime, removeSceneRuntime, saveSceneRuntime, sceneClock, sceneEndTime, sceneRuntimeKey, stateText } from '../simulation/runtime'
import type { Runtime, RuntimeControl } from '../simulation/runtime'
import { publishTwinEvent, subscribeTwinEvents } from '../simulation/digitalTwinBus'
import { assetUrl } from '../utils/assetUrl'

const tabs = [
  { key: 'scene', label: '场景配置' },
  { key: 'satellite', label: '卫星配置' },
  { key: 'runtime', label: '运行状态' },
  { key: 'work', label: '工作控制' },
  { key: 'fault', label: '故障注入' },
] as const
type Tab = typeof tabs[number]['key']
const maxDomainId = 4_294_967_200
const recordsKey = 'satellite.simulation.records.v1'
const sceneApi = '/api/simulation/scenes'
const scenes = ref<Scene[]>([])
const role = getStoredRole()
const roleLabel = getRoleLabel(role)
const canEdit = canOperateSceneRole(role)
const saving = ref(true)
const localScenes = ref(loadLocal<Scene[]>(sceneKey, () => []).filter(scene => scene.createdBy !== '示例'))
const records = ref(loadLocal<WorkRecord[]>(recordsKey, () => []))
const selectedId = ref(scenes.value[0]?.id ?? '')
const activeId = ref('')
const creating = ref(false)
const copySource = ref<Scene>()
const tab = ref<Tab>('scene')
const query = ref('')
const selected = computed(() => scenes.value.find((scene) => scene.id === selectedId.value))
const draft = ref<SceneFields>(selected.value ? sceneFields(selected.value) : blankScene())
const notice = ref<{ text: string; error: boolean }>()
const runtimes = ref<Record<string, Runtime>>({})
const runningSceneCount = computed(() => scenes.value.filter(s => {
  const st = stateOf(s.id)
  return st === 'running' || st === 'paused'
}).length)
const configuredCount = computed(() => selected.value?.satellites.filter((satellite) => satellite.configured).length ?? 0)
const visibleScenes = computed(() => {
  const term = query.value.trim().toLowerCase()
  return scenes.value
    .filter((scene) => scene.name.toLowerCase().includes(term) || String(scene.domainId).includes(term))
    .sort((first, second) => second.createdAt - first.createdAt)
})

function sceneFields({ name, domainId, mode, count, start, end, unlimited, description }: Scene): SceneFields {
  return { name, domainId, mode, count, start, end, unlimited, description }
}

function message(text: string, error = false) { notice.value = { text, error } }

function persist<T>(key: string, value: T) {
  try {
    localStorage.setItem(key, JSON.stringify(value))
    return true
  } catch {
    message('浏览器无法保存配置，当前修改仅保留在本次页面会话。', true)
    return false
  }
}

function selectScene(scene: Scene) {
  if (saving.value) return
  showScene(scene)
}

function showScene(scene: Scene) {
  creating.value = false
  copySource.value = undefined
  selectedId.value = scene.id
  draft.value = sceneFields(scene)
  notice.value = undefined
}

async function storeScene(scene: Scene, satelliteId?: string, assets?: Partial<Record<AssetKey, File>>) {
  let options: RequestInit = { method: 'PUT', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(scene) }
  if (satelliteId && assets && Object.keys(assets).length) {
    const form = new FormData()
    form.set('scene', new Blob([JSON.stringify(scene)], { type: 'application/json' }))
    form.set('satelliteId', satelliteId)
    for (const [kind, file] of Object.entries(assets)) if (file) form.set(kind, file)
    options = { method: 'PUT', body: form }
  }
  const saved = await platformJson<Scene>(`${sceneApi}/${scene.id}`, options)
  scenes.value = [saved, ...scenes.value.filter(item => item.id !== saved.id)]
  publishTwinEvent({ type: 'scene:updated', sceneId: saved.id })
  return saved
}

async function applyAiScenePayload(payload: Record<string, unknown>) {
  if (!canEdit) {
    message('当前角色无权创建或修改仿真场景。', true)
    return
  }
  const baseName = String(payload.name || 'AI 协同仿真场景').trim().slice(0, 60)
  let finalName = baseName
  let suffix = 2
  while (scenes.value.some(s => s.name === finalName)) {
    finalName = `${baseName.slice(0, 54)}-${suffix++}`
  }
  let domainId = Math.max(100, Math.round(Number(payload.domainId || 1200) / 100) * 100)
  while (scenes.value.some(s => s.domainId === domainId)) {
    domainId += 100
  }
  const modeRaw = String(payload.mode || 'formation')
  const mode = (modeRaw in sceneModes ? modeRaw : 'formation') as SceneFields['mode']
  const aiSats = Array.isArray(payload.satellites) ? payload.satellites as Record<string, unknown>[] : []
  const count = Math.max(1, Math.min(89, aiSats.length || Number(payload.count) || 2))
  const defaults = blankScene()
  const now = Date.now()
  const scene: Scene = {
    id: newId(),
    revision: 0,
    name: finalName,
    domainId,
    mode,
    count,
    start: defaults.start,
    end: defaults.end,
    unlimited: payload.unlimited !== undefined ? Boolean(payload.unlimited) : true,
    description: String(payload.description || `${finalName}（AI助手小星 自动配置生成）`).slice(0, 200),
    createdAt: now,
    createdBy: userName(),
    updatedAt: now,
    updatedBy: userName(),
    satellites: [],
  }
  for (let i = 0; i < count; i++) {
    const spec = aiSats[i] || {}
    const sat = newSatellite(scene, i + 1, scene.satellites)
    if (typeof spec.name === 'string' && spec.name.trim()) sat.name = spec.name.trim().slice(0, 80)
    if (typeof spec.code === 'string' && /^[0-9a-fA-F]{4}$/.test(spec.code.trim())) {
      const candidate = spec.code.trim().toUpperCase()
      if (!scene.satellites.some(existing => existing.code === candidate)) sat.code = candidate
    }
    if (spec.type === 'engineering' || spec.type === 'mission') sat.type = spec.type
    if (typeof spec.description === 'string' && spec.description.trim()) sat.description = spec.description.trim().slice(0, 200)
    if (typeof spec.modelFile === 'string' && spec.modelFile.endsWith('.glb')) sat.assets.model = spec.modelFile
    if (spec.orbit && typeof spec.orbit === 'object') {
      const o = spec.orbit as Record<string, unknown>
      if (Number.isFinite(Number(o.a))) sat.orbit.a = Number(o.a)
      if (Number.isFinite(Number(o.e))) sat.orbit.e = Number(o.e)
      if (Number.isFinite(Number(o.i))) sat.orbit.i = Number(o.i)
      const wVal = o.w ?? o.omega
      if (wVal !== undefined && Number.isFinite(Number(wVal))) sat.orbit.w = Number(wVal)
      if (Number.isFinite(Number(o.raan))) sat.orbit.raan = Number(o.raan)
      const taVal = o.trueAnomaly ?? o.m
      if (taVal !== undefined && Number.isFinite(Number(taVal))) sat.orbit.trueAnomaly = Number(taVal)
    }
    sat.configured = true
    scene.satellites.push(sat)
  }
  saving.value = true
  try {
    const saved = await storeScene(scene)
    await selectCurrentScene(saved)
    showScene(saved)
    tab.value = 'satellite'
    message(`AI 已自动生成并激活「${saved.name}」（共 ${saved.satellites.length} 颗卫星），参数已同步至三维视景。`)
  } catch (error) {
    message(`AI 自动填表保存失败：${(error as Error).message}`, true)
  } finally {
    saving.value = false
  }
}

let stopTwinSync: (() => void) | null = null

onMounted(async () => {
  try {
    const [items, current] = await Promise.all([platformJson<Scene[]>(sceneApi), getCurrentScene(), hydrateSceneRuntimes()])
    scenes.value = items
    activeId.value = current?.id ?? ''
    for (const scene of items) restoreRuntime(scene)
    localScenes.value = localScenes.value.filter(scene => !scenes.value.some(item => item.id === scene.id))
    const initial = items.find(item => item.id === current?.id) ?? items[0]
    if (initial) showScene(initial)
  } catch (error) {
    message((error as Error).message, true)
  } finally {
    saving.value = false
  }
  const pending = sessionStorage.getItem('satellite.ai.pending-scene')
  if (pending) {
    sessionStorage.removeItem('satellite.ai.pending-scene')
    try {
      const parsed = JSON.parse(pending) as Record<string, unknown>
      await applyAiScenePayload(parsed)
    } catch {
      // ignore invalid pending payload
    }
  }
  stopTwinSync = subscribeTwinEvents((event) => {
    if (event.type === 'ai:apply-scene') {
      void applyAiScenePayload(event.payload)
    } else if (event.type === 'runtime:updated') {
      if (event.runtime) {
        const rt = event.runtime as unknown as Runtime
        if (rt && Object.hasOwn(stateText, rt.state) && Number.isFinite(rt.clock)) {
          cacheSceneRuntime(event.sceneId, rt)
        }
      } else {
        removeSceneRuntime(event.sceneId, false)
      }
      const target = scenes.value.find(item => item.id === event.sceneId)
      if (target) restoreRuntime(target)
    }
  })
})

async function importLocal() {
  if (!canEdit || saving.value) return
  saving.value = true
  try {
    for (const scene of localScenes.value.slice()) {
      const saved = await storeScene({ ...scene, revision: 0 })
      localScenes.value = localScenes.value.filter(item => item.id !== scene.id)
      showScene(saved)
    }
    message('本地场景已导入服务器。')
  } catch (error) {
    message((error as Error).message, true)
  } finally {
    saving.value = false
  }
}

function changeTab(next: Tab) {
  tab.value = next
  notice.value = undefined
}

function openNew() {
  draft.value = blankScene()
  copySource.value = undefined
  creating.value = true
  changeTab('scene')
}

function openCopy() {
  if (!selected.value) return
  copySource.value = selected.value
  draft.value = { ...sceneFields(selected.value), name: `${selected.value.name.slice(0, 77)} 副本`, domainId: '' }
  creating.value = true
  changeTab('scene')
}

function cancelCreate() {
  if (selected.value) selectScene(selected.value)
  else { creating.value = false; notice.value = undefined }
}

function setModeCount() {
  draft.value.count = sceneModes[draft.value.mode].count ?? draft.value.count
}

async function saveScene() {
  if (!canEdit || saving.value) return
  const values = draft.value
  const { name, domainId, count, start, end, unlimited } = values
  if (!name || name.length > 80) return message('场景名称应为 1 至 80 个字符。', true)
  if (typeof domainId !== 'number' || !Number.isInteger(domainId) || domainId < 0 || domainId > maxDomainId || domainId % 100 !== 0) {
    return message('场景域 ID 必须为 4 字节范围内的 100 的整数倍。', true)
  }
  if (typeof count !== 'number' || !Number.isInteger(count) || count < 1 || count > 89) {
    return message('卫星数量必须是 1 至 89 的整数。', true)
  }
  if (!start || (!unlimited && (!end || new Date(end) <= new Date(start)))) {
    return message('结束运行时间必须晚于起始运行时间，或请选择无限运行。', true)
  }
  const current = creating.value ? undefined : selected.value
  if (scenes.value.some((scene) => scene.id !== current?.id && scene.name === name)) return message('该场景名称已存在。', true)
  if (scenes.value.some((scene) => scene.id !== current?.id && scene.domainId === domainId)) return message('该场景域 ID 已存在。', true)
  if (current && count < current.satellites.length) return message('请到卫星配置页面删除卫星。', true)

  const now = Date.now()
  const source = current ?? copySource.value
  const satellites = source?.satellites.slice(0, count).map((item) => {
    const defaultName = item.name.startsWith(`${source.name}-卫星`)
    return {
      ...copy(item), id: current ? item.id : newId(),
      name: defaultName ? name + item.name.slice(source.name.length) : item.name,
      start: item.start === source.start ? start : item.start,
      end: item.end === (source.unlimited ? '' : source.end) ? (unlimited ? '' : end) : item.end,
    }
  }) ?? []
  const scene: Scene = {
    ...values, description: values.description || name, id: current?.id ?? newId(),
    revision: current?.revision ?? 0,
    createdAt: current?.createdAt ?? now, createdBy: current?.createdBy ?? userName(),
    updatedAt: now, updatedBy: userName(), satellites,
  }
  while (satellites.length < count) satellites.push(newSatellite(scene, satellites.length + 1, satellites))
  saving.value = true
  try {
    showScene(await storeScene(scene))
    if (!current) tab.value = 'satellite'
    message(current ? '场景配置已保存。' : '场景已保存，可继续配置卫星。')
  } catch (error) {
    message((error as Error).message, true)
  } finally {
    saving.value = false
  }
}

async function deleteScene() {
  const scene = selected.value
  if (!canEdit || saving.value || !scene || !window.confirm(`删除「${scene.name}」及其卫星配置？`)) return
  saving.value = true
  try {
    await platformJson(`${sceneApi}/${scene.id}?revision=${scene.revision}`, { method: 'DELETE' })
  } catch (error) {
    message((error as Error).message, true)
    return
  } finally {
    saving.value = false
  }
  scenes.value = scenes.value.filter((item) => item.id !== scene.id)
  records.value = records.value.filter((record) => record.sceneId !== scene.id)
  delete runtimes.value[scene.id]
  removeSceneRuntime(scene.id)
  if (activeId.value === scene.id) activeId.value = ''
  if (scenes.value[0]) selectScene(scenes.value[0])
  else selectedId.value = ''
  message('场景已删除。')
  persist(recordsKey, records.value)
}

async function saveSatellite(satellite: Satellite, assets: Partial<Record<AssetKey, File>>) {
  const scene = selected.value
  if (!canEdit || saving.value || !scene) return
  saving.value = true
  try {
    await storeScene({ ...scene, satellites: scene.satellites.map(item => item.id === satellite.id ? satellite : item) }, satellite.id, assets)
    message(`「${satellite.name}」配置已保存。`)
  } catch (error) {
    message((error as Error).message, true)
  } finally {
    saving.value = false
  }
}

async function removeSatellite(id: string) {
  const scene = selected.value
  if (!canEdit || saving.value || !scene || scene.satellites.length <= 1) return
  const satellites = scene.satellites.filter(item => item.id !== id)
  saving.value = true
  try {
    await storeScene({ ...scene, satellites, count: satellites.length })
    draft.value.count = satellites.length
    message('卫星已删除，场景卫星数量已更新。')
  } catch (error) {
    message((error as Error).message, true)
  } finally {
    saving.value = false
  }
}

function stateOf(id: string) { return runtimes.value[id]?.state ?? 'idle' }

function restoreRuntime(scene: Scene) {
  const runtime = readSceneRuntime(scene.id)
  if (!runtime) {
    delete runtimes.value[scene.id]
    return
  }
  const now = Date.now()
  runtime.clock = sceneClock(scene, runtime, now)
  runtime.lastTick = now
  if (runtime.clock >= sceneEndTime(scene)) runtime.state = 'idle'
  runtimes.value[scene.id] = runtime
}

function syncRuntime(event: StorageEvent) {
  const scene = scenes.value.find(item => sceneRuntimeKey(item.id) === event.key)
  if (scene) restoreRuntime(scene)
}

async function selectCurrentScene(scene: Scene) {
  await platformJson(`${sceneApi}/${scene.id}/select`, { method: 'PUT' })
  activeId.value = scene.id
  publishTwinEvent({ type: 'scene:updated', sceneId: scene.id })
}

async function activateScene() {
  const scene = selected.value
  if (!canEdit || saving.value || !scene) return
  saving.value = true
  try {
    await selectCurrentScene(scene)
    message(`已切换到「${scene.name}」。重新打开视景、遥控或遥测模块可查看该场景的卫星。`)
  } catch (error) {
    message((error as Error).message, true)
  } finally {
    saving.value = false
  }
}

async function startScene(restart: boolean) {
  const scene = selected.value
  if (!canEdit || saving.value || !scene) return
  if (scene.satellites.some((satellite) => !satellite.configured)) return message('请先在卫星配置中保存所有卫星。', true)
  saving.value = true
  try {
    if (!activeId.value) await selectCurrentScene(scene)
    const clock = new Date(scene.start).getTime()
    const runtime: Runtime = { state: 'running', speed: 1, clock, lastTick: Date.now(), steps: 0, samples: [{ clock, speed: 1 }] }
    runtimes.value[scene.id] = runtime
    saveSceneRuntime(scene.id, runtime)
    publishTwinEvent({ type: 'scene:updated', sceneId: scene.id })
    tab.value = 'runtime'
    const count = runningSceneCount.value
    message(`已${restart ? '重新启动' : '启动'}「${scene.name}」（当前并行运行 ${count} 个场景），可打开视景展示同时查看。`)
  } catch (error) {
    message((error as Error).message, true)
  } finally {
    saving.value = false
  }
}

function stopScene() {
  const scene = selected.value
  if (!canEdit || !scene) return
  const runtime = runtimes.value[scene.id]
  if (!runtime || runtime.state === 'idle') return
  runtime.clock = sceneClock(scene, runtime)
  runtime.state = 'idle'
  saveSceneRuntime(scene.id, runtime)
  publishTwinEvent({ type: 'scene:updated', sceneId: scene.id })
  message(`已停止「${scene.name}」。`)
}

function controlRuntime(action: RuntimeControl) {
  const scene = selected.value
  if (!canEdit || !scene) return
  const runtime = runtimes.value[scene.id]
  if (!runtime || runtime.state === 'idle') return
  const now = Date.now()
  runtime.clock = sceneClock(scene, runtime, now)
  runtime.lastTick = now
  if (action === 'toggle') {
    runtime.state = runtime.state === 'running' ? 'paused' : 'running'
  }
  if (action === 'slower') runtime.speed = Math.max(0.25, runtime.speed / 2)
  if (action === 'faster') runtime.speed = Math.min(16, runtime.speed * 2)
  if (action === 'min') runtime.speed = 0.25
  if (action === 'max') runtime.speed = 16
  if (action === 'reset') runtime.speed = 1
  saveSceneRuntime(scene.id, runtime)
  publishTwinEvent({ type: 'scene:updated', sceneId: scene.id })
}

const ticker = window.setInterval(() => {
  const now = Date.now()
  for (const scene of scenes.value) {
    const runtime = runtimes.value[scene.id]
    if (runtime?.state !== 'running') continue
    runtime.clock = sceneClock(scene, runtime, now)
    runtime.lastTick = now
    runtime.steps++
    runtime.samples.push({ clock: runtime.clock, speed: runtime.speed })
    if (runtime.samples.length > 120) runtime.samples.shift()
    if (runtime.clock >= sceneEndTime(scene)) {
      runtime.state = 'idle'
      saveSceneRuntime(scene.id, runtime)
    }
  }
}, 1000)
window.addEventListener('storage', syncRuntime)
onUnmounted(() => {
  window.clearInterval(ticker)
  window.removeEventListener('storage', syncRuntime)
  stopTwinSync?.()
})

function saveRecord(record: WorkRecord) {
  records.value.unshift(record)
  if (persist(recordsKey, records.value)) message('操作预览已记录。')
}
</script>

<style src="../simulation/simulation.css"></style>
