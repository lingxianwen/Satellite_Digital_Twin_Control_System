<template>
  <router-view v-slot="{ Component, route }">
    <KeepAlive v-if="route.name !== 'login'" include="MissionSceneView">
      <component :is="Component" />
    </KeepAlive>
    <component :is="Component" v-else />
  </router-view>
  <AiAssistantDrawer v-if="showAiAssistant" />
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { useRoute } from 'vue-router'
import AiAssistantDrawer from './components/AiAssistantDrawer.vue'

const route = useRoute()
const showAiAssistant = computed(() => Boolean(route.name) && route.name !== 'login' && route.path !== '/login' && route.path !== '/')
</script>

<style>
html, body, #app {
  width: 100%;
  height: 100%;
  margin: 0;
  padding: 0;
  background: #020617;
  overflow: hidden;
  font-family: "Microsoft YaHei", Arial, sans-serif;
}

* {
  box-sizing: border-box;
}
</style>
