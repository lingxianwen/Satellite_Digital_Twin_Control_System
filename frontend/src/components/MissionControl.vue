<template>
  <div class="mission-control-container" :class="{ fullscreen: isCesiumFullscreen }">
    <header class="header-bar" v-show="!isCesiumFullscreen">
      <div>
        <h2>综合测控指挥平台</h2>
        <p>TT&amp;C Command Center</p>
      </div>
      <div class="user-status">
        <span>当前角色：{{ roleLabel }}</span>
        <span class="secure-badge">SECURE</span>
      </div>
    </header>

    <aside class="side-panel left-panel" v-show="!isCesiumFullscreen">
      <section class="panel-box">
        <div class="box-title">任务序列</div>
        <div v-for="task in tasks" :key="task.id" class="task-row" :class="task.status">
          <span>{{ task.time }}</span>
          <strong>{{ task.name }}</strong>
          <em>{{ task.status }}</em>
        </div>
      </section>

      <section class="panel-box">
        <div class="box-title">平台子系统</div>
        <div v-for="item in subsystems" :key="item.name" class="health-row">
          <span>{{ item.name }}</span>
          <div class="bar"><i :style="{ width: item.value + '%' }"></i></div>
          <b>{{ item.value }}%</b>
        </div>
      </section>
    </aside>

    <main class="center-stage">
      <CesiumMap />
      <button class="fullscreen-btn" @click="toggleFullscreen">
        {{ isCesiumFullscreen ? '退出全屏' : '全屏显示' }}
      </button>
    </main>

    <aside class="side-panel right-panel" v-show="!isCesiumFullscreen">
      <section class="panel-box">
        <div class="box-title">轨道与环境</div>
        <div class="data-row"><span>轨道高度</span><b>600 ~ 1800 km</b></div>
        <div class="data-row"><span>轨道倾角</span><b>42° ~ 60°</b></div>
        <div class="data-row"><span>显示模式</span><b>Cesium Entity</b></div>
        <div class="data-row"><span>地形来源</span><b>本地椭球</b></div>
      </section>

      <section class="panel-box">
        <div class="box-title">通信链路</div>
        <div class="link-card"><span class="dot"></span> 上行链路锁定</div>
        <div class="link-card"><span class="dot"></span> 下行链路锁定</div>
        <div class="rate-box">45.6 <small>Mbps</small></div>
      </section>
    </aside>

    <footer class="bottom-panel" v-show="!isCesiumFullscreen">
      <section class="panel-box log-box">
        <div class="box-title">事件审计追踪</div>
        <table>
          <thead>
            <tr><th>时间</th><th>级别</th><th>来源</th><th>消息</th></tr>
          </thead>
          <tbody>
            <tr v-for="log in logs" :key="log.id">
              <td>{{ log.time }}</td>
              <td :class="log.level">{{ log.level }}</td>
              <td>{{ log.source }}</td>
              <td>{{ log.message }}</td>
            </tr>
          </tbody>
        </table>
      </section>
    </footer>
  </div>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import CesiumMap from './CesiumMap.vue'
import { getRoleLabel, getStoredRole } from '../utils/roles'

const isCesiumFullscreen = ref(false)
const role = getStoredRole()

const roleLabel = computed(() => getRoleLabel(role))

const tasks = [
  { id: 1, time: '10:00:00', name: '姿态机动', status: 'COMPLETED' },
  { id: 2, time: '10:15:00', name: '载荷开机', status: 'EXECUTING' },
  { id: 3, time: '10:30:00', name: '数据下传', status: 'PENDING' }
]

const subsystems = [
  { name: '能源', value: 92 },
  { name: '热控', value: 86 },
  { name: '姿控', value: 95 },
  { name: '数管', value: 89 },
  { name: '通信', value: 91 }
]

const logs = [
  { id: 1, time: '10:15:02', level: 'INFO', source: 'OBC', message: '载荷加电成功' },
  { id: 2, time: '10:14:55', level: 'WARN', source: 'EPS', message: '母线电流瞬变检测' },
  { id: 3, time: '10:12:00', level: 'INFO', source: 'GND', message: '遥测数据刷新完成' }
]

function toggleFullscreen() {
  isCesiumFullscreen.value = !isCesiumFullscreen.value
  window.setTimeout(() => window.dispatchEvent(new Event('resize')), 120)
}
</script>

<style scoped>
.mission-control-container {
  width: 100%;
  height: 100%;
  min-height: 0;
  background: #020617;
  color: #cbd5e1;
  display: grid;
  grid-template-rows: 60px minmax(0, 1fr) 210px;
  grid-template-columns: 300px minmax(0, 1fr) 300px;
  grid-template-areas:
    "header header header"
    "left center right"
    "bottom bottom bottom";
  gap: 8px;
  padding: 8px;
  box-sizing: border-box;
  overflow: hidden;
}

.mission-control-container.fullscreen {
  grid-template-rows: minmax(0, 1fr);
  grid-template-columns: minmax(0, 1fr);
  grid-template-areas: "center";
  padding: 0;
  gap: 0;
}

.header-bar {
  grid-area: header;
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 0 18px;
  border: 1px solid rgba(56, 189, 248, 0.25);
  background: rgba(15, 23, 42, 0.85);
}

.header-bar h2 {
  margin: 0;
  font-size: 18px;
  color: #f8fafc;
}

.header-bar p {
  margin: 2px 0 0;
  font-size: 12px;
  color: #64748b;
}

.user-status {
  display: flex;
  gap: 12px;
  align-items: center;
  font-size: 13px;
}

.secure-badge {
  color: #67e8f9;
  border: 1px solid rgba(103, 232, 249, 0.35);
  padding: 4px 8px;
  border-radius: 999px;
}

.left-panel { grid-area: left; }
.right-panel { grid-area: right; }
.bottom-panel { grid-area: bottom; }
.center-stage {
  grid-area: center;
  position: relative;
  min-width: 0;
  min-height: 0;
  border: 1px solid rgba(56, 189, 248, 0.35);
  overflow: hidden;
  background: #000;
}

.side-panel,
.bottom-panel {
  min-height: 0;
  display: flex;
  flex-direction: column;
  gap: 8px;
  overflow: hidden;
}

.panel-box {
  min-height: 0;
  flex: 1;
  padding: 12px;
  border: 1px solid rgba(148, 163, 184, 0.18);
  border-radius: 10px;
  background: rgba(15, 23, 42, 0.86);
  overflow: hidden;
}

.box-title {
  color: #38bdf8;
  font-weight: 700;
  margin-bottom: 12px;
  font-size: 14px;
}

.task-row,
.health-row,
.data-row,
.link-card {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding: 9px 0;
  border-bottom: 1px solid rgba(148, 163, 184, 0.12);
  font-size: 13px;
}

.task-row strong {
  flex: 1;
  color: #e2e8f0;
}

.task-row em {
  font-style: normal;
  font-size: 11px;
  color: #94a3b8;
}

.task-row.EXECUTING em { color: #22d3ee; }
.task-row.COMPLETED em { color: #22c55e; }

.bar {
  flex: 1;
  height: 7px;
  background: rgba(51, 65, 85, 0.9);
  border-radius: 999px;
  overflow: hidden;
}

.bar i {
  display: block;
  height: 100%;
  background: linear-gradient(90deg, #0ea5e9, #22d3ee);
}

.data-row b,
.health-row b {
  color: #e0f2fe;
  font-family: Consolas, monospace;
}

.dot {
  width: 9px;
  height: 9px;
  border-radius: 999px;
  background: #22c55e;
  box-shadow: 0 0 12px #22c55e;
}

.rate-box {
  margin-top: 18px;
  text-align: center;
  color: #67e8f9;
  font-size: 34px;
  font-family: Consolas, monospace;
}

.rate-box small {
  font-size: 14px;
  color: #94a3b8;
}

.log-box {
  overflow: auto;
}

table {
  width: 100%;
  border-collapse: collapse;
  font-size: 12px;
}

th,
td {
  padding: 7px 8px;
  border-bottom: 1px solid rgba(148, 163, 184, 0.12);
  text-align: left;
}

th {
  color: #94a3b8;
}

td.INFO { color: #38bdf8; }
td.WARN { color: #fbbf24; }

.fullscreen-btn {
  position: absolute;
  z-index: 30;
  top: 12px;
  left: 50%;
  transform: translateX(-50%);
  border: 1px solid rgba(56, 189, 248, 0.45);
  background: rgba(2, 6, 23, 0.72);
  color: #e0f2fe;
  border-radius: 999px;
  padding: 8px 14px;
  cursor: pointer;
  backdrop-filter: blur(10px);
}

@media (max-width: 1100px) {
  .mission-control-container {
    grid-template-columns: 240px minmax(0, 1fr);
    grid-template-rows: 60px minmax(0, 1fr) 190px;
    grid-template-areas:
      "header header"
      "left center"
      "bottom bottom";
  }
  .right-panel { display: none; }
}
</style>
