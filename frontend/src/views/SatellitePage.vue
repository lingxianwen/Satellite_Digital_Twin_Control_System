<template>
  <div class="page-shell">
    <PageHeader title="单星姿态控制演示" />
    <div class="page-body">
      <CesiumSatellite />
    </div>
  </div>
</template>

<script setup lang="ts">
import PageHeader from '../components/PageHeader.vue'
import CesiumSatellite from '../components/CesiumSatellite.vue'
</script>

<style scoped>
.page-shell {
  width: 100vw;
  height: 100vh;
  overflow: hidden;
  background: #000;
}

.page-body {
  position: relative;
  width: 100%;
  height: calc(100vh - 60px);
}
</style>
