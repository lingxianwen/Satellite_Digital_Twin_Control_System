<template>
  <div class="appearance-fields">
    <label>
      模型比例
      <input type="number" min="0.5" max="3" step="0.1" :value="appearance.scale"
        @input="update('scale', Number(($event.target as HTMLInputElement).value))" required>
    </label>
    <label>
      模型色调
      <input type="color" :value="appearance.tint" @input="update('tint', ($event.target as HTMLInputElement).value)">
    </label>
    <label v-if="articulated" class="wing-control">
      <span>太阳翼角度 <output>{{ appearance.wingAngle }}°</output></span>
      <input type="range" min="-75" max="75" step="1" :value="appearance.wingAngle"
        @input="update('wingAngle', Number(($event.target as HTMLInputElement).value))">
    </label>
  </div>
</template>

<script setup lang="ts">
import type { ModelAppearance } from '../simulation/satelliteModels'

defineProps<{ articulated: boolean }>()
const appearance = defineModel<ModelAppearance>({ required: true })

function update<K extends keyof ModelAppearance>(key: K, value: ModelAppearance[K]) {
  appearance.value = { ...appearance.value, [key]: value }
}
</script>

<style scoped>
.appearance-fields { display: grid; grid-template-columns: minmax(0, 1fr) minmax(0, 1fr); gap: 10px; min-width: 0; }
label { display: grid; gap: 5px; min-width: 0; color: #a5bdd3; font-size: 13px; }
input { min-width: 0; width: 100%; box-sizing: border-box; accent-color: #71cef5; }
input[type="number"], input[type="color"] {
  min-height: 32px; border: 1px solid #35516d; border-radius: 4px; background: #0d1b2b; color: #e8f4ff;
}
input[type="number"] { padding-inline: 7px; }
.wing-control { grid-column: 1 / -1; }
.wing-control span { display: flex; justify-content: space-between; }
output { color: #9edfff; font-variant-numeric: tabular-nums; }
</style>
