<template>
  <div class="simulation-page container-page">
    <header class="sim-top">
      <div class="sim-brand">
        <RouterLink data-action="quiet" to="/home" class="sim-back">← 首页</RouterLink>
        <span>卫星数字孪生测控系统 · 星载容器化载荷平台</span>
      </div>
    </header>
    <main class="sim-shell">
      <div class="sim-intro">
        <div>
          <h1>星载容器与在轨算力管理</h1>
          <p>面向抗辐射受限星载计算节点的专用镜像登记、卫星分系统容器编排、APID 绑定与 FDIR 只读安全调试</p>
        </div>
        <p class="sim-intro-note">当前角色：{{ roleLabel }} · {{ admin ? '可执行星载镜像上注登记、在轨载荷启停与星务终端自检' : '只读查看模式（仅管理员可执行星载容器调度与星务调试）' }}</p>
      </div>
      <section class="sim-panel">
        <nav class="sim-tabs" aria-label="星载容器管理功能">
          <button v-for="item in tabs" :key="item.key" data-action="tab" type="button"
            :aria-pressed="tab === item.key" @click="changeTab(item.key)">{{ item.label }}</button>
        </nav>

        <div v-if="tab === 'images'" class="sim-content">
          <div class="sim-section-head">
            <div>
              <h3>星载专用载荷镜像库 <span class="sim-count">{{ images.length }}</span></h3>
              <p>所有星载镜像均按星上分系统（星务/AI载荷/星间链路/FDIR）分类管理，并校核上注包体积与星务配置清单。</p>
            </div>
            <div class="sim-actions">
              <button data-action="secondary" type="button" :disabled="loading" @click="loadImages">刷新</button>
              <button v-if="admin" data-action="primary" type="button" @click="openEditor()">＋ 登记星载镜像</button>
            </div>
          </div>
          <div class="image-filters">
            <label class="sim-field">搜索星载镜像 <input v-model.trim="query" type="search" placeholder="镜像名、分系统或载荷用途"></label>
            <label class="sim-field">星载分系统域
              <select v-model="categoryFilter" @change="typeFilter = ''">
                <option value="">全部星载域</option>
                <option v-for="(category, key) in imageCategories" :key="key" :value="key">{{ category.label }}</option>
              </select>
            </label>
            <label v-if="filterTypes.length" class="sim-field">载荷 / 算法子类
              <select v-model="typeFilter">
                <option value="">全部子类</option>
                <option v-for="type in filterTypes" :key="type">{{ type }}</option>
              </select>
            </label>
          </div>
          <p v-if="notice" :class="['sim-notice', { error: noticeError }]" role="status">{{ notice }}</p>
          <div class="sim-table-wrap">
            <table class="sim-table">
              <thead><tr><th>星载镜像标识</th><th>所属星载域 / 子类</th><th>在轨任务描述</th><th>上注包体积 / 附件</th><th v-if="admin">操作</th></tr></thead>
              <tbody>
                <tr v-for="image in visibleImages" :key="image.name">
                  <td><strong class="sim-mono">{{ image.name }}</strong></td>
                  <td>{{ categoryLabel(image.category) }}<small v-if="image.subtype" class="container-secondary">{{ image.subtype }}</small></td>
                  <td>{{ image.description || '—' }}</td>
                  <td>
                    <span class="uplink-badge">{{ formatSize(image.fileSize) }}</span>
                    <a :href="fileLink(image.name)" download>{{ image.fileName }}</a>
                    <a v-if="image.configName" class="container-secondary" :href="fileLink(image.name, true)" download>配置清单: {{ image.configName }}</a>
                  </td>
                  <td v-if="admin"><div class="sim-actions">
                    <button data-action="secondary" type="button" @click="openEditor(image)">更新</button>
                    <button data-action="danger" type="button" @click="remove(image)">删除</button>
                  </div></td>
                </tr>
                <tr v-if="!visibleImages.length"><td :colspan="admin ? 5 : 4" class="sim-empty">{{ loading ? '正在读取星载镜像库…' : '暂无已登记星载镜像，可点击上方「登记星载镜像」或切至「在轨容器调度」部署星载载荷。' }}</td></tr>
              </tbody>
            </table>
          </div>
        </div>

        <ContainerRuntime v-else :tab="tab" :admin="admin" @shell="changeTab('shell')" />
      </section>
    </main>

    <dialog ref="imageDialog" class="sim-dialog" aria-labelledby="image-dialog-title">
      <form @submit.prevent="save">
        <div class="sim-section-head"><div><h3 id="image-dialog-title">{{ editing ? '更新星载镜像' : '登记星载载荷镜像' }}</h3>
          <p>{{ editing ? '可修改任务说明或替换上注镜像与星务配置清单。' : '登记面向星载计算节点的 OCI/Tar 镜像及 APID/资源配置文件。' }}</p>
        </div></div>
        <div class="sim-grid">
          <label class="sim-field sim-span">星载镜像名称
            <input v-model.trim="draft.name" :readonly="!!editing" required maxlength="180" placeholder="例如 onboard/fdir-guard:1.2 或 onboard/optical-ai:2.0">
          </label>
          <label class="sim-field">星载分系统域
            <select v-model="draft.category" :disabled="!!editing" @change="draft.subtype = draftTypes[0] || ''">
              <option v-for="(category, key) in imageCategories" :key="key" :value="key">{{ category.label }}</option>
            </select>
          </label>
          <label class="sim-field">载荷 / 算法子类
            <select v-model="draft.subtype" :disabled="!!editing || !draftTypes.length" :required="!!draftTypes.length">
              <option value="" :disabled="!!draftTypes.length">{{ draftTypes.length ? '请选择子类' : '无子类' }}</option>
              <option v-for="type in draftTypes" :key="type">{{ type }}</option>
            </select>
          </label>
          <label class="sim-field sim-span">星载容器镜像包（.tar/.tgz/.oci）
            <input :key="editorNonce + 'image'" type="file" accept=".tar,.gz,.tgz,.oci" :required="!editing" @change="pickFile('image', $event)">
          </label>
          <label class="sim-field sim-span">星务资源与 APID 配置清单（.json/.yaml）
            <input :key="editorNonce + 'config'" type="file" accept=".json,.yaml,.yml,.toml,.ini,.conf,.env,.txt,.xml,.cfg,.properties"
              :required="!editing" @change="pickFile('config', $event)">
          </label>
          <label class="sim-field sim-span">在轨任务与算力说明 <textarea v-model.trim="draft.description" rows="3" maxlength="200" placeholder="例如：负责 01B2 姿态遥测实时异常判读与星上 FDIR 自愈，限制 0.25 vCPU / 64 MiB"></textarea></label>
        </div>
        <p v-if="formError" class="sim-notice error" role="alert">{{ formError }}</p>
        <div class="sim-footer"><div class="sim-actions sim-align-end">
          <button data-action="secondary" type="button" :disabled="saving" @click="imageDialog?.close()">取消</button>
          <button data-action="primary" type="submit" :disabled="saving">{{ saving ? '保存中…' : editing ? '保存更新' : '完成登记' }}</button>
        </div></div>
      </form>
    </dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref, shallowRef, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import ContainerRuntime from '../containers/ContainerRuntime.vue'
import { categoryLabel, imageCategories } from '../containers/model'
import type { Category, ImageRecord } from '../containers/model'
import { platformJson } from '../utils/platformApi'
import { getRoleLabel, getStoredRole, isAdminRole } from '../utils/roles'

const route = useRoute()
const router = useRouter()
const role = getStoredRole()
const roleLabel = getRoleLabel(role)
const admin = isAdminRole(role)
const tabs = [
  { key: 'runtime', label: '在轨容器调度与状态' },
  { key: 'shell', label: '星务与载荷调试台' },
  { key: 'images', label: '星载载荷镜像库' },
] as const
type Tab = typeof tabs[number]['key']
function currentTab(value: unknown): Tab {
  if (value === 'images' || value === 'shell' || value === 'runtime') return value
  return 'runtime'
}

const tab = ref<Tab>(currentTab(route.query.tab))
watch(() => route.query.tab, value => { tab.value = currentTab(value) })
function changeTab(next: Tab) {
  tab.value = next
  void router.replace({ query: { ...route.query, tab: next === 'runtime' ? undefined : next } })
}

const api = '/api/containers/images'
const images = ref<ImageRecord[]>([])
const loading = ref(false)
const query = ref('')
const categoryFilter = ref<Category | ''>('')
const typeFilter = ref('')
const filterTypes = computed(() => categoryFilter.value ? imageCategories[categoryFilter.value].types : [])
const visibleImages = computed(() => images.value.filter(item =>
  (!categoryFilter.value || item.category === categoryFilter.value) &&
  (!typeFilter.value || item.subtype === typeFilter.value) &&
  (!query.value || (item.name + ' ' + item.description + ' ' + item.subtype).toLowerCase().includes(query.value.toLowerCase()))))
const notice = ref('')
const noticeError = ref(false)
const imageDialog = ref<HTMLDialogElement>()
const editing = shallowRef<ImageRecord>()
const draft = ref({ name: '', category: 'obc' as Category, subtype: 'CCSDS 遥测解包', description: '' })
const draftTypes = computed(() => imageCategories[draft.value.category]?.types ?? [])
const editorNonce = ref(0)
const imageFile = shallowRef<File>()
const configFile = shallowRef<File>()
const formError = ref('')
const saving = ref(false)

function formatSize(bytes: number) {
  if (!Number.isFinite(bytes) || bytes <= 0) return '—'
  if (bytes >= 1024 * 1024) return `${(bytes / (1024 * 1024)).toFixed(1)} MB`
  return `${Math.max(1, Math.round(bytes / 1024))} KB`
}

function fileLink(name: string, config = false) {
  return api + '/file?' + new URLSearchParams({ name, config: String(config) })
}

async function loadImages() {
  loading.value = true
  try {
    images.value = await platformJson<ImageRecord[]>(api, { signal: AbortSignal.timeout(8000) })
  } catch (error) {
    noticeError.value = true
    notice.value = (error as Error).message
  } finally { loading.value = false }
}

function openEditor(image?: ImageRecord) {
  editing.value = image
  const cat = (image && image.category in imageCategories ? image.category : 'obc') as Category
  draft.value = image
    ? { name: image.name, category: cat, subtype: image.subtype, description: image.description }
    : { name: '', category: 'obc', subtype: imageCategories.obc.types[0], description: '' }
  imageFile.value = undefined
  configFile.value = undefined
  formError.value = ''
  editorNonce.value++
  imageDialog.value?.showModal()
}

function pickFile(type: 'image' | 'config', event: Event) {
  const file = (event.target as HTMLInputElement).files?.[0]
  if (type === 'image') imageFile.value = file
  else configFile.value = file
}

async function save() {
  saving.value = true
  formError.value = ''
  const version = editing.value
  const data = new FormData()
  Object.entries(draft.value).forEach(([key, value]) => data.append(key, value))
  if (version) {
    data.append('replace', 'true')
    data.append('expectedRevision', String(version.updatedAt))
  }
  if (imageFile.value) data.append('file', imageFile.value)
  if (configFile.value) data.append('config', configFile.value)
  try {
    await platformJson<ImageRecord>(api, { method: 'POST', body: data })
    noticeError.value = false
    notice.value = version ? '星载镜像已更新。' : '星载镜像已登记。'
    imageDialog.value?.close()
    await loadImages()
  } catch (error) { formError.value = (error as Error).message }
  finally { saving.value = false }
}

async function remove(image: ImageRecord) {
  if (!window.confirm('删除星载镜像库中的 ' + image.name + ' 及其星务配置清单？')) return
  try {
    await platformJson(api + '?' + new URLSearchParams({ name: image.name, expectedRevision: String(image.updatedAt) }), { method: 'DELETE' })
    noticeError.value = false
    notice.value = '星载镜像记录与附件已删除。'
    await loadImages()
  } catch (error) {
    noticeError.value = true
    notice.value = (error as Error).message
  }
}

onMounted(loadImages)
</script>

<style scoped src="../simulation/simulation.css"></style>
<style scoped>
.image-filters { display: flex; flex-wrap: wrap; gap: 12px; margin: 14px 0; }
.image-filters label { min-width: 180px; }
.container-secondary { display: block; margin-top: 4px; color: #8cb2cc; }
.sim-table a { color: #99d9f2; }
.uplink-badge {
  display: inline-block; margin-right: 8px; padding: 2px 7px; border-radius: 999px;
  background: rgba(14, 165, 233, 0.18); border: 1px solid rgba(56, 189, 248, 0.4);
  color: #bae6fd; font-size: 12px;
}
</style>
