<template>
  <header class="page-header">
    <div class="left">
      <button @click="router.push('/home')">← 返回首页</button>
      <span>{{ title }}</span>
    </div>
    <div class="right">
      <span>👨‍✈️ {{ user }}</span>
      <button @click="logout">退出</button>
    </div>
  </header>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { useRouter } from 'vue-router'
import { logout as endSession } from '../utils/platformApi'

defineProps<{ title: string }>()

const router = useRouter()
const user = computed(() => localStorage.getItem('satellite_username') || '用户')

const logout = async () => {
  try {
    await endSession()
    router.push('/login')
  } catch (error) {
    window.alert((error as Error).message)
  }
}
</script>

<style scoped>
.page-header {
  height: 60px;
  padding: 0 22px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  background: rgba(17, 24, 39, 0.96);
  border-bottom: 1px solid #374151;
  color: #fff;
  z-index: 9999;
}

.left,
.right {
  display: flex;
  align-items: center;
  gap: 14px;
}

.left span {
  font-size: 17px;
  font-weight: 700;
}

button {
  border: 1px solid #374151;
  border-radius: 6px;
  background: transparent;
  color: #d1d5db;
  padding: 7px 14px;
  cursor: pointer;
}

button:hover {
  background: #1f2937;
  color: #fff;
}
</style>
