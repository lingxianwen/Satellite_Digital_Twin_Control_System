<template>
  <div v-if="loading" class="mission-loading" role="status">正在读取当前场景…</div>
  <ScenePreview
    v-else-if="sceneView && scene && runtime && orbits"
    :key="`preview:${sceneKey}`" :scene="scene" :runtime="runtime" :orbits="orbits"
  />
  <Missiontest
    v-else
    :key="sceneKey"
    :use-scene-satellites="true"
    :active-scene="scene"
    :active-runtime="runtime"
    :active-orbits="orbits"
    :active-scenes="activeEntries"
    :show-scene-preview="Boolean(orbits && runtime)"
  />
</template>

<script setup lang="ts">
import { computed, onActivated, onDeactivated, onMounted, onUnmounted, ref, shallowRef } from 'vue'
import Missiontest from './Missiontest.vue'
import ScenePreview from './ScenePreview.vue'
import { getCurrentScene, listScenes } from '../simulation/sceneSources'
import { previewOrbits } from '../simulation/scenePreview'
import type { PreviewOrbit } from '../simulation/scenePreview'
import { cacheSceneRuntime, hydrateSceneRuntimes, readSceneRuntime, removeSceneRuntime, sceneRuntimeKey, stateText } from '../simulation/runtime'
import { subscribeTwinEvents } from '../simulation/digitalTwinBus'
import type { Runtime } from '../simulation/runtime'
import type { Scene } from '../simulation/model'

type ActiveSceneEntry = { scene: Scene; runtime?: Runtime; orbits: PreviewOrbit[] }

defineProps<{ sceneView?: boolean }>()
const loading = ref(true)
const activeEntries = shallowRef<ActiveSceneEntry[]>([])
const scene = computed(() => activeEntries.value[0]?.scene)
const runtime = computed(() => activeEntries.value[0]?.runtime)
const orbits = computed(() => activeEntries.value[0]?.orbits)
const sceneKey = computed(() => {
  if (!activeEntries.value.length) return 'catalog'
  return activeEntries.value.map(entry => {
    const satSig = entry.scene.satellites.map(s => `${s.id}:${s.sourceCode || ''}:${s.assets?.model || ''}`).join(',')
    return `${entry.scene.id}:${entry.scene.revision ?? 0}:${entry.runtime?.state ?? 'none'}:${satSig}`
  }).join('||')
})

let active = false
let latestRequest = 0
let stopTwinSub: (() => void) | undefined

async function loadScene() {
  const request = ++latestRequest
  try {
    const [allRes, currentRes] = await Promise.allSettled([listScenes(), getCurrentScene(), hydrateSceneRuntimes()])
    if (request !== latestRequest || (!active && !loading.value)) return
    const all = allRes.status === 'fulfilled' && Array.isArray(allRes.value) ? allRes.value : []
    const current = currentRes.status === 'fulfilled' ? currentRes.value : undefined

    const running = all.filter(item => {
      const rt = readSceneRuntime(item.id)
      return rt?.state === 'running' || rt?.state === 'paused'
    })
    let picked: Scene[]
    if (running.length > 0) {
      picked = running.slice().sort((a, b) => {
        if (current && a.id === current.id) return -1
        if (current && b.id === current.id) return 1
        return (b.createdAt || 0) - (a.createdAt || 0)
      })
    } else if (current) {
      picked = [current]
    } else {
      picked = []
    }
    activeEntries.value = picked.map(item => ({
      scene: item,
      runtime: readSceneRuntime(item.id),
      orbits: previewOrbits(item),
    }))
  } catch (error) {
    if (request === latestRequest) console.error('读取当前视景场景失败', error)
  } finally {
    if (request === latestRequest) loading.value = false
  }
}

function syncRuntime(event: StorageEvent) {
  if (!active || !event.key?.startsWith(sceneRuntimeKey(''))) return
  void loadScene()
}

onMounted(() => {
  window.addEventListener('storage', syncRuntime)
  stopTwinSub = subscribeTwinEvents(ev => {
    if (ev.type === 'runtime:updated') {
      if (ev.runtime) {
        const rt = ev.runtime as unknown as Runtime
        if (rt && Object.hasOwn(stateText, rt.state) && Number.isFinite(rt.clock)) {
          cacheSceneRuntime(ev.sceneId, rt)
        }
      } else {
        removeSceneRuntime(ev.sceneId, false)
      }
      // Never remount Cesium inside a deactivated (detached) KeepAlive DOM tree.
      if (active) void loadScene()
    } else if (ev.type === 'scene:updated') {
      if (active) void loadScene()
    }
  })
  void loadScene()
})
onActivated(() => {
  active = true
  void loadScene()
})
onDeactivated(() => { active = false; latestRequest++ })
onUnmounted(() => {
  latestRequest++
  stopTwinSub?.()
  window.removeEventListener('storage', syncRuntime)
})
</script>

<style scoped>
.mission-loading { display: grid; height: 100dvh; place-items: center; color: #b3def3; }
</style>
