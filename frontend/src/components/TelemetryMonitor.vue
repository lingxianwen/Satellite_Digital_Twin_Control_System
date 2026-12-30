<template>
  <div class="dashboard-container">
    <header class="header">
      <div class="brand">
        <RouterLink data-action="quiet" to="/home" class="telemetry-home-link">← 首页</RouterLink>
        <div class="titles">
          <h1>遥测数据显示</h1>
          <div class="subtitle">实时遥测、历史查询与工程值趋势分析</div>
        </div>
      </div>

      <div class="status-bar">
        <div class="metric">
          <span class="label">显示模式</span>
          <span class="value active">
            {{ displayMode === 'history' ? '历史查询' : '实时显示' }}
          </span>
        </div>

        <div class="metric">
          <span class="label">数据包数</span>
          <span class="value active">{{ totalPackets }}</span>
        </div>

        <button data-action="secondary" type="button" class="btn-log-toggle" @click="showEventLogs = true">
          事件日志
          <span>{{ logs.length }}</span>
        </button>

        <div class="connection-status" :class="{ online: isConnected, error: connectionError }">
          <span class="dot"></span>
          {{ connectionText }}
        </div>
      </div>
    </header>

    <div class="query-panel">
      <div class="query-form query-data" aria-label="卫星与遥测查询">
        <label class="satellite-select-label">
          选择卫星
          <select v-model="selectedSatelliteId" class="satellite-select" @change="handleSatelliteChange">
            <option value="">请选择卫星</option>
            <option
                v-for="satellite in satelliteOptions"
                :key="satellite.id"
                :value="satellite.id"
            >
              {{ satellite.name }}（{{ satellite.bucket }}）
            </option>
          </select>
        </label>

        <label>
          开始时间
          <input type="datetime-local" v-model="queryStartTime" />
        </label>

        <label>
          结束时间
          <input type="datetime-local" v-model="queryEndTime" />
        </label>

        <button data-action="primary" type="button" class="btn-query" :disabled="queryLoading || !selectedSatelliteId" @click="queryHistoryData">
          {{ queryLoading ? '查询中...' : '查询历史数据' }}
        </button>

        <button data-action="primary" type="button" class="btn-realtime" :disabled="!selectedSatelliteId" title="从启动后收到的遥测开始显示" @click="showRealtimeFromNow">
          开始实时显示
        </button>
      </div>
      <div class="query-form query-display" aria-label="遥测显示设置">
        <div class="telemetry-view-switch" role="group" aria-label="显示内容">
          <button data-action="tab" v-for="option in viewOptions" :key="option.value" type="button" :aria-pressed="displayView === option.value"
            @click="displayView = option.value; updateDisplayView(true)">{{ option.label }}</button>
        </div>
        <button data-action="tab" type="button" :aria-pressed="displayView === 'analysis'" :disabled="!localSelected"
          @click="openAnalysisView">依赖查询与自动判读</button>
        <button data-action="tab" type="button" :aria-pressed="displayView === 'grafana'" :disabled="!localSelected"
          @click="displayView = 'grafana'; updateDisplayView(true)">Grafana 看板</button>
        <button data-action="secondary" type="button" class="btn-clear" @click="clearDashboardData">
          清空显示
        </button>
        <a data-action="quiet" class="telemetry-home-link" :href="standaloneLink" target="_blank" rel="noopener">在新窗口打开</a>
      </div>
    </div>

    <section v-if="displayView === 'grafana' && localSelected" class="grafana-panel" aria-label="Grafana 遥测看板">
      <iframe :src="grafanaUrl" title="Grafana 卫星姿态遥测与自动判读看板"></iframe>
    </section>
    <section v-else-if="displayView === 'analysis' && localSelected" class="analysis-panel" aria-label="遥测依赖查询与自动化判读">
      <div class="analysis-toolbar">
        <div class="analysis-chips">
          <span class="analysis-label">判读目标：</span>
          <button
            v-for="item in analysisParamOptions"
            :key="item.code"
            data-action="tab"
            data-size="compact"
            type="button"
            :title="`${item.name}（${item.subsystem}）`"
            :aria-pressed="analysisTargetParam === item.code"
            @click="analysisTargetParam = item.code; loadTelemetryAnalysis()"
          >
            {{ item.name }}
          </button>
        </div>
        <div class="analysis-actions">
          <button data-action="secondary" data-size="compact" type="button" :disabled="analysisLoading" @click="loadTelemetryAnalysis">
            {{ analysisLoading ? '计算中…' : '重新判读' }}
          </button>
          <button data-action="secondary" data-size="compact" type="button" title="在 Grafana 看板中查看当前依赖链" @click="displayView = 'grafana'; updateDisplayView(true)">
            Grafana 依赖链
          </button>
          <button data-action="primary" data-size="compact" type="button" title="调用 AI助手小星 执行深度根因判读" :disabled="aiDiagLoading || !analysisData" @click="runAiDeepDiagnosis">
            {{ aiDiagLoading ? 'AI 分析中…' : 'AI 根因判读' }}
          </button>
        </div>
      </div>

      <p v-if="analysisError" class="analysis-error">{{ analysisError }}</p>
      <div v-if="analysisData?.summary" class="analysis-summary-bar">
        <div class="summary-score" :class="analysisData.summary.overallStatus">
          <span>综合健康分</span>
          <strong>{{ analysisData.summary.overallScore }}</strong>
          <em>{{ analysisData.summary.overallStatus }}</em>
        </div>
        <div class="summary-text">
          <h4>{{ analysisData.satellite }} · {{ analysisData.targetName }}（{{ analysisData.targetParam }}）自动化判读结论</h4>
          <p>{{ analysisData.summary.conclusion }}</p>
        </div>
      </div>

      <div v-if="aiDiagResult" class="ai-diag-card">
        <div class="ai-diag-head">
          <strong>AI助手小星 深度判读建议（健康分：{{ aiDiagResult.healthScore ?? '—' }} · {{ aiDiagResult.status || '已完成' }}）</strong>
          <button data-action="quiet" data-size="compact" type="button" @click="aiDiagResult = null">收起</button>
        </div>
        <p>{{ aiDiagResult.summary }}</p>
        <ul v-if="Array.isArray(aiDiagResult.keyFindings) && aiDiagResult.keyFindings.length">
          <li v-for="(item, idx) in aiDiagResult.keyFindings" :key="'kf-' + idx"><strong>发现：</strong>{{ item }}</li>
        </ul>
        <ul v-if="Array.isArray(aiDiagResult.dependencies) && aiDiagResult.dependencies.length">
          <li v-for="(item, idx) in aiDiagResult.dependencies" :key="'dp-' + idx"><strong>依赖关联：</strong>{{ item }}</li>
        </ul>
        <ul v-if="Array.isArray(aiDiagResult.recommendations) && aiDiagResult.recommendations.length">
          <li v-for="(item, idx) in aiDiagResult.recommendations" :key="'rc-' + idx"><em>建议：{{ item }}</em></li>
        </ul>
      </div>

      <div v-if="analysisData?.items?.length" class="analysis-table-wrap">
        <table class="param-table analysis-table">
          <thead>
            <tr>
              <th>依赖角色</th>
              <th>参数代号</th>
              <th>参数名称</th>
              <th>最新工程值</th>
              <th>窗口范围（最小 / 最大）</th>
              <th>标称包络</th>
              <th>判读状态</th>
              <th>自动化判读说明与处置建议</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="row in analysisData.items" :key="row.paramCode">
              <td><span class="dep-role-tag" :class="row.relation === '核心判读目标' ? 'is-main' : ''">{{ row.relation }}</span></td>
              <td class="col-key">{{ row.paramCode }}</td>
              <td>{{ row.paramName }}</td>
              <td class="col-val">{{ row.latestValue ?? '—' }} {{ row.unit }}</td>
              <td>{{ row.minValue ?? '—' }} / {{ row.maxValue ?? '—' }} {{ row.unit }}</td>
              <td>{{ row.nominalRange }}</td>
              <td><span class="judge-pill" :class="row.status">{{ row.status }} · {{ row.score }}</span></td>
              <td class="judge-detail">
                <div>{{ row.diagnosis }}</div>
                <small>建议：{{ row.suggestion }}</small>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
    </section>
    <div v-show="(displayView !== 'grafana' && displayView !== 'analysis') || !localSelected" class="main-layout">
      <aside class="sidebar">
        <section v-if="localSelected" class="telemetry-model">
          <div class="telemetry-model-heading">
            <strong>{{ localModel.name }}</strong>
            <button data-action="quiet" data-size="compact" class="telemetry-home-link" type="button" @click="localModelOpen = true">编辑 3D</button>
          </div>
          <div class="telemetry-model-stage">
            <SatelliteModelViewport v-if="!localModelOpen" :model="localModel" :attitude="localAttitude" compact auto-rotate-default />
          </div>
        </section>
        <div class="panel-header">子系统列表（{{ systemMenu.length }}）</div>

        <div class="system-list">
          <button
              v-for="sys in systemMenu"
              :key="sys.apid"
              type="button"
              class="sys-item"
              :class="{ active: currentApid === sys.apid, hasData: hasData(sys.apid) }"
              :aria-pressed="currentApid === sys.apid"
              @click="switchApid(sys.apid)"
          >
            <span class="sys-icon">{{ sys.icon }}</span>
            <span class="sys-info">
              <span class="sys-name">{{ sys.name }}</span>
              <span class="sys-id">APID: {{ sys.apid }}</span>
              <span v-if="sys.sourcePacketName !== sys.name" class="sys-source" :title="sys.sourcePacketName">{{ sys.sourcePacketName || '' }}</span>
            </span>
            <span class="sys-light"></span>
          </button>
        </div>
      </aside>

      <main class="center-stage">
        <div class="kpi-row">
          <div class="kpi-card">
            <div class="kpi-title">当前 APID</div>
            <div class="kpi-value text-blue">{{ currentApid }}</div>
          </div>

          <div class="kpi-card">
            <div class="kpi-title">参数数量</div>
            <div class="kpi-value text-green">{{ paramList.length }}</div>
          </div>

          <div class="kpi-card">
            <div class="kpi-title">最新时间</div>
            <div class="kpi-value small">{{ lastPacketTime || '-' }}</div>
          </div>

          <div class="kpi-card">
            <div class="kpi-title">当前勾选</div>
            <div class="kpi-value small">{{ selectedParam || '-' }}</div>
          </div>
        </div>

        <div class="monitor-grid" :class="{ 'single-panel': displayView !== 'both' }">
          <div v-show="displayView !== 'chart'" class="panel param-panel">
            <div class="panel-header">
              <span>遥测参数数据</span>
              <div class="header-actions">
                <button data-action="secondary" type="button"
                    class="btn-clear-selection"
                    :disabled="selectedSeriesKeys.length === 0"
                    @click="clearSelectedSeries"
                >
                  清空勾选
                </button>
                <button data-action="primary" type="button"
                    class="btn-export"
                    :disabled="!selectedSatelliteId"
                    @click="openExportDialog"
                >
                  导出Excel
                </button>
                <span class="tag">{{ paramList.length }} 个参数 · 已勾选 {{ selectedSeriesKeys.length }} 个</span>
              </div>
            </div>

            <div v-if="isCustomModule" class="custom-config">
              <div class="custom-config-head">
                <strong>自定义工程数据</strong>
                <span>{{ selectedCustomSeriesKeys.length }} / {{ customParamOptions.length }}</span>
              </div>
              <div class="custom-group-toolbar">
                <input
                    v-model="telemetryCustomGroupName"
                    placeholder="自定义组名称"
                />
                <select v-model="selectedTelemetryCustomGroupId">
                  <option value="">已保存自定义组</option>
                  <option
                      v-for="group in savedTelemetryCustomGroups"
                      :key="group.id"
                      :value="group.id"
                  >
                    {{ group.groupName }}
                  </option>
                </select>
                <button data-action="primary" type="button"
                    :disabled="!canEditGroups || selectedCustomSeriesKeys.length === 0"
                    @click="saveTelemetryCustomGroup"
                >
                  保存
                </button>
                <button data-action="secondary" type="button"
                    :disabled="!selectedTelemetryCustomGroupId"
                    @click="loadSelectedTelemetryCustomGroup"
                >
                  载入
                </button>
                <button data-action="danger" type="button"
                    :disabled="!canEditGroups || !selectedTelemetryCustomGroupId"
                    @click="deleteSelectedTelemetryCustomGroup"
                >
                  删除
                </button>
              </div>
              <input
                  v-model="customParamSearch"
                  class="custom-search"
                  placeholder="搜索 APID / 参数代号 / 参数名称"
              />
              <div class="custom-options">
                <div
                    v-for="option in filteredCustomParamOptions"
                    :key="option.seriesKey"
                    class="custom-option"
                >
                  <input
                      type="checkbox"
                      :checked="selectedCustomSeriesKeys.includes(option.seriesKey)"
                      @change="toggleCustomParam(option.seriesKey)"
                  />
                  <span class="custom-option-main">
                    {{ option.apid }} · {{ option.paramCode }}
                    <em>{{ option.paramName || option.sourcePacketName || '-' }}</em>
                  </span>
                  <small>{{ option.unit || '-' }}</small>
                </div>
              </div>
            </div>

            <div class="param-table-wrapper">
              <table class="param-table">
                <thead>
                <tr>
                  <th class="col-check"></th>
                  <th>参数代号</th>
                  <th>参数名称</th>
                  <th>原始值</th>
                  <th>工程值</th>
                  <th>单位</th>
                </tr>
                </thead>

                <tbody>
                <tr
                    v-for="item in currentDisplayParams"
                    :key="item.key"
                    :class="{ selected: isParamChecked(item.key), focused: selectedParam === item.key }"
                >
                  <td class="col-check">
                    <input
                        type="checkbox"
                        :checked="isParamChecked(item.key)"
                        @click.stop
                        @change="toggleParamSelection(item.key)"
                    />
                  </td>
                  <td class="col-key">{{ item.displayKey || item.key }}</td>
                  <td class="col-name" :title="item.paramName">{{ item.paramName }}</td>
                  <td class="col-raw">{{ formatVal(item.rawVal) }}</td>
                  <td class="col-val">{{ formatVal(item.val) }}</td>
                  <td class="col-unit">{{ item.unit || '-' }}</td>
                </tr>

                <tr v-if="paramList.length === 0">
                  <td colspan="6" class="empty-text">
                    {{ selectedSatelliteId ? '等待所选卫星数据接入...' : '请先选择卫星...' }}
                  </td>
                </tr>
                </tbody>
              </table>
            </div>
          </div>

          <div v-show="displayView !== 'table'" class="panel chart-panel">
            <div class="panel-header">
              <span>工程值时间趋势</span>
              <div class="chart-header-actions">
                <label v-if="selectedSeriesKeys.length > 1" class="chart-focus-control">
                  纵轴缩放基准
                  <select v-model="zoomFocusSeriesKey" @change="handleZoomFocusChange(); activateChartBoxZoom()">
                    <option value="">全部曲线</option>
                    <option
                        v-for="seriesKey in selectedSeriesKeys"
                        :key="seriesKey"
                        :value="seriesKey"
                    >
                      {{ getSeriesOptionLabel(seriesKey) }}
                    </option>
                  </select>
                </label>
                <span class="tag info">{{ selectedSeriesTitle }}</span>
              </div>
            </div>

            <div class="chart-container">
              <div ref="chartDom" style="width: 100%; height: 100%;"></div>
            </div>

            <div v-if="displayMode === 'history' && historyPackets.length > 0" class="history-slider-panel">
              <div class="history-slider-header">
                <span>历史时间轴 · 可通过图表下方缩放条拖动/放大</span>
                <span class="history-slider-time">
                  {{ historyCursor + 1 }} / {{ historyPackets.length }}
                  · {{ historyCursorTime || '-' }}
                </span>
              </div>

              <div class="history-slider-controls">
                <input
                    class="history-slider"
                    type="range"
                    :min="0"
                    :max="historyMaxIndex"
                    v-model.number="historyCursor"
                    @input="scheduleApplyHistoryCursor"
                />
                <button data-action="secondary" data-size="compact" type="button" class="btn-latest" @click="jumpHistoryToLatest">跳到最新</button>
              </div>
            </div>
          </div>
        </div>
      </main>
    </div>

    <SatelliteModelDialog
      v-if="localSelected && localModelOpen" :title="selectedSatellite?.name" :model="localModel" :attitude="localAttitude"
      :baseline="localBaseModel" editable @apply="applyLocalModel" @reset="applyLocalModel()"
      @close="localModelOpen = false"
    />

    <div v-if="showEventLogs" class="log-modal-mask" @click.self="showEventLogs = false">
      <section class="panel log-modal">
        <div class="panel-header">
          <span>事件日志</span>
          <div class="header-actions">
            <button data-action="secondary" type="button" class="btn-clear" @click="logs = []">清空日志</button>
            <button data-action="secondary" type="button" class="btn-close-log" @click="showEventLogs = false">关闭</button>
          </div>
        </div>

        <div class="log-list">
          <div v-for="log in logs" :key="log.id" class="log-entry" :class="log.type">
            <span class="time">{{ log.time }}</span>
            <span class="msg">{{ log.msg }}</span>
          </div>
          <div v-if="logs.length === 0" class="empty-log">暂无事件日志</div>
        </div>
      </section>
    </div>

    <div v-if="showExportDialog" class="export-modal-mask" @click.self="closeExportDialog">
      <section class="export-modal" role="dialog" aria-modal="true" aria-label="导出遥测数据">
        <header class="export-modal-header">
          <div>
            <h2>导出遥测数据</h2>
            <p>卫星：{{ selectedSatellite?.name || selectedSatelliteId }} / {{ selectedBucket || '-' }}</p>
          </div>
          <button data-action="quiet" data-size="icon" type="button" class="export-close-button" title="关闭" @click="closeExportDialog">×</button>
        </header>

        <div class="export-time-range">
          <label>
            开始时间
            <input v-model="exportStartTime" type="datetime-local" :disabled="exportLoading" />
          </label>
          <span class="export-time-separator">至</span>
          <label>
            结束时间
            <input v-model="exportEndTime" type="datetime-local" :disabled="exportLoading" />
          </label>
          <span class="export-selection-summary">已选择 {{ exportSelectedKeys.length }} 个元素</span>
        </div>

        <div class="export-selector">
          <aside class="export-system-list">
            <div class="export-pane-title">子系统</div>
            <button
                v-for="system in exportSystems"
                :key="system.apid"
                class="export-system-item"
                :class="{ active: exportActiveApid === system.apid, selected: isExportSystemFullySelected(system.apid) }"
                :disabled="system.paramCount === 0 || exportLoading"
                @click="toggleExportSystem(system.apid)"
            >
              <span class="export-system-main">
                <span class="export-system-icon">{{ system.icon }}</span>
                <span>{{ system.name }}</span>
              </span>
              <span class="export-system-count">{{ selectedExportCountByApid(system.apid) }}/{{ system.paramCount }}</span>
            </button>
          </aside>

          <section class="export-param-list">
            <div class="export-pane-title export-param-title">
              <span>{{ activeExportSystem?.name || '请选择子系统' }}</span>
              <span v-if="activeExportSystem">{{ activeExportSystem.paramCount }} 个元素</span>
            </div>
            <div v-if="exportVisibleParams.length" class="export-param-options">
              <label v-for="item in exportVisibleParams" :key="item.seriesKey" class="export-param-option">
                <input
                    type="checkbox"
                    :checked="exportSelectedKeys.includes(item.seriesKey)"
                    :disabled="exportLoading"
                    @change="toggleExportParam(item.seriesKey)"
                />
                <span class="export-param-code">{{ item.paramCode }}</span>
                <span class="export-param-name">{{ item.paramName || item.sourcePacketName || '未命名参数' }}</span>
                <span class="export-param-unit">{{ item.unit || '-' }}</span>
              </label>
            </div>
            <div v-else class="export-empty">该子系统暂无可导出的遥测元素</div>
          </section>
        </div>

        <footer class="export-modal-footer">
          <button data-action="secondary" type="button" class="btn-clear" :disabled="exportLoading || exportSelectedKeys.length === 0" @click="exportSelectedKeys = []">清空选择</button>
          <div class="export-footer-actions">
            <button data-action="secondary" type="button" class="btn-clear" :disabled="exportLoading" @click="closeExportDialog">取消</button>
            <button data-action="primary" type="button" class="btn-export export-confirm-button" :disabled="!canSubmitExport" @click="submitExcelExport">
              {{ exportLoading ? '正在生成...' : '导出 Excel' }}
            </button>
          </div>
        </footer>
      </section>
    </div>
  </div>
</template>

<script setup>
import { platformFetch, telemetrySocketUrl } from '../utils/platformApi'
import { localTelemetryStream, readLocalHistory, readLocalSatellites, readLocalSnapshots } from '../utils/localTelemetry'
import { presetSatelliteModel, readDisplayModel, saveDisplayModel } from '../simulation/satelliteModels'
import SatelliteModelDialog from './SatelliteModelDialog.vue'
import SatelliteModelViewport from './SatelliteModelViewport.vue'
import { sceneSources } from '../simulation/sceneSources'
import { ref, shallowRef, computed, nextTick, onMounted, onUnmounted, triggerRef } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import * as echarts from 'echarts'

const realtimeChartTitle = '实时曲线'

// 与 MissionPage/App.vue 已连通的后端地址保持一致。
const API_BASE = ''
const WS_URL = telemetrySocketUrl()
const TELEMETRY_META_ENDPOINT = `${API_BASE}/api/telemetry/meta/satellites`
const TELEMETRY_CUSTOM_GROUP_ENDPOINT = `${API_BASE}/api/telemetry/meta/custom-groups`
const TELEMETRY_EXPORT_ENDPOINT = `${API_BASE}/api/telemetry/export/excel`
const CUSTOM_APID = 'CUSTOM'
const username = localStorage.getItem('satellite_username') || 'unknown'
const canEditGroups = localStorage.getItem('satellite_role') !== 'viewer'

const satelliteOptions = ref([])
const selectedSatelliteId = ref('')
const selectedSatellite = computed(() => {
  return satelliteOptions.value.find(item => item.id === selectedSatelliteId.value) || null
})
const localSelected = computed(() => selectedSatellite.value?.local === true)
const selectedBucket = computed(() => selectedSatellite.value?.bucket || '')
const selectedSatelliteApids = computed(() => selectedSatellite.value?.apids || [])
const isConnected = ref(false)
const isSubscribing = ref(false)
const connectionError = ref('')
const subscribedBucket = ref('')
const logs = ref([])
const showEventLogs = ref(false)
const totalPackets = ref(0)

const connectionText = computed(() => {
  if (!selectedSatelliteId.value) return '未选择卫星'
  if (isSubscribing.value) return `连接中 · ${selectedBucket.value}`
  if (isConnected.value && localSelected.value) return '本地数据库在线 · ' + selectedBucket.value
  if (isConnected.value) return `在线 · ${subscribedBucket.value}`
  if (connectionError.value) return `异常 · ${connectionError.value}`
  return `离线 · ${selectedBucket.value}`
})

const queryStartTime = ref('')
const queryEndTime = ref('')
const queryLoading = ref(false)
const showExportDialog = ref(false)
const exportStartTime = ref('')
const exportEndTime = ref('')
const exportActiveApid = ref('')
const exportSelectedKeys = ref([])
const exportLoading = ref(false)

const displayMode = ref('realtime')
const route = useRoute()
const router = useRouter()
const viewOptions = [
  { value: 'table', label: '参数表格' },
  { value: 'chart', label: '趋势曲线' },
  { value: 'both', label: '表格与曲线' },
]
const validView = value => value === 'grafana' || value === 'analysis' || viewOptions.some(option => option.value === value) ? value : 'table'
const displayView = ref(validView(route.query.view ?? 'both'))
const analysisTargetParam = ref('ATT_YAW')
const analysisParamOptions = [
  { code: 'ATT_YAW', name: '偏航姿态角', subsystem: '姿控+推进+能源' },
  { code: 'TMEZD01002', name: '母线电压', subsystem: '供配电链' },
  { code: 'TMEZD01085', name: '载荷温度', subsystem: '热控+算力链' },
  { code: 'TMEGNC1076', name: '推进压力 1', subsystem: '推进+姿态链' },
  { code: 'LINK_RSSI', name: '信号强度', subsystem: '通信+指向链' },
]
const analysisData = ref(null)
const analysisLoading = ref(false)
const analysisError = ref('')
const aiDiagLoading = ref(false)
const aiDiagResult = ref(null)

async function loadTelemetryAnalysis() {
  if (!localSelected.value || !selectedSatelliteId.value) return
  analysisLoading.value = true
  analysisError.value = ''
  try {
    const res = await platformFetch(`/api/telemetry/local/analysis?satellite=${encodeURIComponent(selectedSatelliteId.value)}&param=${encodeURIComponent(analysisTargetParam.value)}&minutes=15`)
    if (!res.ok) throw new Error(`HTTP ${res.status}`)
    analysisData.value = await res.json()
  } catch (err) {
    analysisError.value = `依赖查询与判读加载失败：${err.message || err}`
  } finally {
    analysisLoading.value = false
  }
}

function openAnalysisView() {
  displayView.value = 'analysis'
  void updateDisplayView(true)
  void loadTelemetryAnalysis()
}

async function runAiDeepDiagnosis() {
  if (!analysisData.value || aiDiagLoading.value) return
  aiDiagLoading.value = true
  try {
    const res = await platformFetch('/api/ai/fill-config', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        target: 'telemetry_diagnosis',
        satellite: analysisData.value.satellite,
        prompt: `请对卫星 ${analysisData.value.satellite} 的 ${analysisData.value.targetName}(${analysisData.value.targetParam}) 依赖链进行深度异常判读与运维建议。规则摘要：${analysisData.value.summary?.conclusion || ''}`,
      }),
    })
    if (!res.ok) throw new Error(`HTTP ${res.status}`)
    const body = await res.json()
    aiDiagResult.value = body.config || { summary: body.raw || '分析完成' }
  } catch (err) {
    analysisError.value = `AI 深度判读失败：${err.message || err}`
  } finally {
    aiDiagLoading.value = false
  }
}

const grafanaUrl = computed(() => '/grafana/d/satellite-telemetry/satellite-telemetry?' + new URLSearchParams({
  kiosk: '', theme: 'dark', 'var-satellite': selectedSatelliteId.value, 'var-param': analysisTargetParam.value,
  ...(displayMode.value === 'history' && queryStartTime.value && queryEndTime.value
    ? { from: String(Date.parse(queryStartTime.value)), to: String(Date.parse(queryEndTime.value)) }
    : { from: 'now-15m', to: 'now' }),
}))
const sourceSatellite = computed(() => selectedSatelliteId.value || undefined)
const standaloneLink = computed(() => router.resolve({
  name: 'telemetry',
  query: { view: displayView.value, satellite: sourceSatellite.value },
}).href)

async function updateDisplayView(updateUrl) {
  if (updateUrl) await router.replace({ query: { ...route.query, view: displayView.value } })
  await nextTick()
  if (displayView.value === 'table' || displayView.value === 'grafana' || displayView.value === 'analysis') return
  if (!chartInstance) {
    initChart()
    if (displayMode.value === 'history') renderSelectedChart(historyPackets.value, '历史曲线', historyCursor.value)
    else renderSelectedChart(realtimePackets.value, realtimeChartTitle)
  } else {
    chartInstance.resize()
  }
}
const historyPackets = ref([])
const realtimePackets = ref([])

// 历史查询一次返回后存入本地，滑动条仅在浏览器本地切换时间快照。
const DEFAULT_VISIBLE_POINTS = 120
const REALTIME_MAX_POINTS = 5000
const historyCursor = ref(0)
const historyIndexesByApid = shallowRef({})
let historySliderFrame = null

const historyMaxIndex = computed(() => Math.max(0, historyPackets.value.length - 1))
const historyCursorTime = computed(() => {
  const packet = historyPackets.value[historyCursor.value]
  return packet?._TIME ? formatTimeLabel(packet._TIME) : ''
})

const systemStore = shallowRef({})
const localBaseModel = computed(() => presetSatelliteModel(Math.max(0, satelliteOptions.value.findIndex(item => item.id === selectedSatelliteId.value))))
const modelOverride = shallowRef(null)
const localModel = computed(() => modelOverride.value || readDisplayModel(selectedSatelliteId.value, localBaseModel.value))
const localModelOpen = ref(false)
const localAttitude = computed(() => {
  const params = systemStore.value['01B2']?._PARAMS
  const roll = Number(params?.ATT_ROLL?.value)
  const pitch = Number(params?.ATT_PITCH?.value)
  const yawDirect = Number(params?.ATT_YAW?.value)
  const w = params?.TMEGNC2049?.value
  const z = params?.TMEGNC2052?.value
  const yaw = Number.isFinite(yawDirect) ? yawDirect : (Number.isFinite(w) && Number.isFinite(z) ? 2 * Math.atan2(z, w) * 180 / Math.PI : 0)
  return { roll: Number.isFinite(roll) ? roll : 0, pitch: Number.isFinite(pitch) ? pitch : 0, yaw }
})

function applyLocalModel(model) {
  modelOverride.value = model || localBaseModel.value
  saveDisplayModel(selectedSatelliteId.value, model)
}
const currentApid = ref('')
const selectedParam = ref('')
const selectedSeriesKeys = ref([])
const selectedCustomSeriesKeys = ref([])
const customParamOptions = ref([])
const customParamSearch = ref('')
const savedTelemetryCustomGroups = ref([])
const selectedTelemetryCustomGroupId = ref('')
const telemetryCustomGroupName = ref('')
const zoomFocusSeriesKey = ref('')
const lastPacketTime = ref('')

const chartDom = ref(null)
let chartInstance = null
let ws = null
let disposed = false
let stopLocalStream = null
let satelliteLoadId = 0
let renderLoopTimer = null
let groupSyncTimer = null
let loadedGroup = null
let resizeHandler = null
let chartRenderDirty = false
let dataZoomState = null
let currentChartTimes = []
let currentChartSeriesValues = new Map()

const normalizeApid = (apid) => String(apid || '').trim().toUpperCase()
const makeSeriesKey = (apid, paramKey) => `${normalizeApid(apid)}::${paramKey}`
const parseSeriesKey = (seriesKey) => {
  const [apid, ...rest] = String(seriesKey || '').split('::')
  return { apid: normalizeApid(apid), paramKey: rest.join('::') }
}
const isCustomModule = computed(() => currentApid.value === CUSTOM_APID)
const apidList = computed(() => selectedSatelliteApids.value.map(item => item.apid).filter(Boolean))
const selectedApidSet = computed(() => new Set(apidList.value.map(normalizeApid)))
const filteredCustomParamOptions = computed(() => {
  const keyword = customParamSearch.value.trim().toLowerCase()
  if (!keyword) return customParamOptions.value

  return customParamOptions.value.filter(item => {
    return [item.apid, item.paramCode, item.paramName, item.sourcePacketName, item.unit]
      .filter(Boolean)
      .some(value => String(value).toLowerCase().includes(keyword))
  })
})

const systemMenu = computed(() => {
  const sourceMap = new Map(selectedSatelliteApids.value.map(item => [normalizeApid(item.apid), item]))

  const menus = apidList.value.map(apid => {
    const normalizedApid = normalizeApid(apid)
    const meta = sourceMap.get(normalizedApid) || {}
    let name = meta.sourcePacketName || meta.sourcePacketNames?.[0] || '未知子系统'
    let icon = '📦'

    if (normalizedApid === '01B0') {
      name = meta.sourcePacketName || meta.sourcePacketNames?.[0] || '综合电子'
      icon = '⚡'
    } else if (normalizedApid === '01B1') {
      name = meta.sourcePacketName || meta.sourcePacketNames?.[0] || '姿轨控(GNC)'
      icon = '🛰️'
    } else if (normalizedApid === '01B2') {
      name = meta.sourcePacketName || meta.sourcePacketNames?.[0] || '微推进'
      icon = '🚀'
    } else if (normalizedApid === '01A7') {
      name = meta.sourcePacketName || meta.sourcePacketNames?.[0] || '星间通信'
      icon = '📡'
    } else if (normalizedApid === '01B3') {
      name = meta.sourcePacketName || meta.sourcePacketNames?.[0] || '热控系统'
      icon = '🌡️'
    } else if (normalizedApid === '01B4') {
      name = meta.sourcePacketName || meta.sourcePacketNames?.[0] || '电源系统'
      icon = '🔋'
    } else if (normalizedApid === '01A8') {
      name = meta.sourcePacketName || meta.sourcePacketNames?.[0] || '载荷系统'
      icon = '📷'
    }

    return {
      apid: normalizedApid,
      name,
      icon,
      sourcePacketName: meta.sourcePacketNames?.join(' / ') || meta.sourcePacketName || ''
    }
  })

  menus.push({
    apid: CUSTOM_APID,
    name: '自定义',
    icon: '*',
    sourcePacketName: '跨子系统选择工程数据'
  })

  return menus
})

const currentData = computed(() => systemStore.value[normalizeApid(currentApid.value)] || {})

const currentDisplayParams = computed(() => {
  if (isCustomModule.value) {
    return selectedCustomSeriesKeys.value.map(seriesKey => {
      const { apid, paramKey } = parseSeriesKey(seriesKey)
      const packet = systemStore.value[apid] || {}
      const item = packet?._PARAMS?.[paramKey] || Object.values(packet?._PARAMS || {}).find(param => {
        return param?.paramCode === paramKey
      }) || {}
      const meta = customParamOptions.value.find(option => option.seriesKey === seriesKey) || {}

      return {
        key: seriesKey,
        displayKey: `${apid}.${paramKey}`,
        paramName: item.paramName || meta.paramName || meta.sourcePacketName || '',
        rawVal: item.rawValue ?? '',
        val: item.value ?? packet[paramKey],
        unit: item.unit || meta.unit || ''
      }
    }).sort((a, b) => a.displayKey.localeCompare(b.displayKey))
  }

  const data = currentData.value
  const arr = []

  if (data._PARAMS && typeof data._PARAMS === 'object') {
    Object.keys(data._PARAMS).forEach(code => {
      const item = data._PARAMS[code]

      arr.push({
        key: item.paramCode || code,
        paramName: item.paramName || '',
        rawVal: item.rawValue,
        val: item.value,
        unit: item.unit || ''
      })
    })

    return arr.sort((a, b) => a.key.localeCompare(b.key))
  }

  for (const key in data) {
    if (!key.startsWith('_')) {
      arr.push({
        key,
        paramName: '',
        rawVal: '',
        val: data[key],
        unit: ''
      })
    }
  }

  return arr.sort((a, b) => a.key.localeCompare(b.key))
})

const paramList = computed(() => currentDisplayParams.value.map(i => i.key))
const selectedSeriesTitle = computed(() => {
  if (selectedSeriesKeys.value.length === 0) return '请勾选参数'
  if (selectedSeriesKeys.value.length === 1) return parseSeriesKey(selectedSeriesKeys.value[0]).paramKey
  return `已勾选 ${selectedSeriesKeys.value.length} 个参数`
})
const exportParamsByApid = computed(() => {
  const groups = new Map()
  customParamOptions.value.forEach(item => {
    if (!item.apid || !item.paramCode) return
    const apid = normalizeApid(item.apid)
    if (!groups.has(apid)) groups.set(apid, [])
    groups.get(apid).push(item)
  })
  return groups
})

const exportSystems = computed(() => {
  return systemMenu.value
    .filter(system => system.apid !== CUSTOM_APID)
    .map(system => ({
      ...system,
      paramCount: exportParamsByApid.value.get(system.apid)?.length || 0
    }))
})

const activeExportSystem = computed(() => {
  return exportSystems.value.find(system => system.apid === exportActiveApid.value) || null
})

const exportVisibleParams = computed(() => {
  return exportParamsByApid.value.get(exportActiveApid.value) || []
})

const canSubmitExport = computed(() => (
  !!selectedBucket.value &&
  !!exportStartTime.value &&
  !!exportEndTime.value &&
  new Date(exportStartTime.value) < new Date(exportEndTime.value) &&
  exportSelectedKeys.value.length > 0 &&
  !exportLoading.value
))

const formatVal = (v) => {
  if (v === undefined || v === null || v === '') {
    return '-'
  }

  if (typeof v === 'number') {
    return Number.isInteger(v) ? String(v) : v.toFixed(6)
  }

  return v
}

const hasData = (apid) => {
  if (apid === CUSTOM_APID) {
    return selectedCustomSeriesKeys.value.some(seriesKey => {
      const { apid: sourceApid, paramKey } = parseSeriesKey(seriesKey)
      return getEngineeringValue(systemStore.value[sourceApid], paramKey) !== undefined
    })
  }

  return !!systemStore.value[normalizeApid(apid)]
}

const packetBelongsToSelectedSatellite = (packet) => {
  if (!packet || !selectedBucket.value) return false

  if (packet.Satellite && packet.Satellite !== selectedBucket.value) {
    return false
  }

  const apid = normalizeApid(packet._APID)
  return apid && selectedApidSet.value.has(apid)
}

const addLog = (text, type = 'info') => {
  logs.value.unshift({
    id: `${Date.now()}-${Math.random()}`,
    time: new Date().toLocaleTimeString('en-US', { hour12: false }),
    msg: text,
    type
  })

  if (logs.value.length > 100) {
    logs.value.pop()
  }
}

const formatDateTimeLocal = (date) => {
  const pad = (n) => String(n).padStart(2, '0')

  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}T${pad(date.getHours())}:${pad(date.getMinutes())}`
}

const initDefaultQueryTime = () => {
  const now = new Date()
  const start = new Date(now.getTime() - (localSelected.value ? 30 : 1440) * 60 * 1000)
  const end = localSelected.value ? new Date(now.getTime() + 60_000) : now

  queryStartTime.value = formatDateTimeLocal(start)
  queryEndTime.value = formatDateTimeLocal(end)
}

const loadTelemetryMeta = async () => {
  try {
    const [local, upstream] = await Promise.allSettled([
      readLocalSatellites(AbortSignal.timeout(4000)),
      platformFetch(TELEMETRY_META_ENDPOINT, { signal: AbortSignal.timeout(4000) })
        .then(response => {
          if (!response.ok) throw new Error('HTTP ' + response.status)
          return response.json()
        }).then(result => Array.isArray(result) ? sceneSources(result).catch(() => result) : [])
    ])
    if (disposed) return
    const catalog = [
      ...(local.status === 'fulfilled' ? local.value : []),
      ...(upstream.status === 'fulfilled' ? upstream.value : [])
    ]
    satelliteOptions.value = catalog.map(item => ({
      ...item,
      id: item.id || item.satelliteCode,
      name: item.satelliteName || item.satelliteCode,
      bucket: item.bucket || item.satelliteCode,
      apids: Array.isArray(item.apids)
        ? item.apids.map(apidItem => ({
            ...apidItem,
            apid: normalizeApid(apidItem.apid),
            sourcePacketNames: Array.isArray(apidItem.sourcePacketNames) ? apidItem.sourcePacketNames : []
          })).filter(apidItem => apidItem.apid)
        : []
    }))

    if (!selectedSatelliteId.value && satelliteOptions.value.length > 0) {
      const choice = satelliteOptions.value.find(item => item.id === route.query.satellite) || satelliteOptions.value[0]
      selectedSatelliteId.value = choice.id
      currentApid.value = choice.apids?.[0]?.apid || ''
    }

    await loadCustomParamOptions()
    await loadTelemetryCustomGroups()
    addLog(`已加载卫星元数据: ${satelliteOptions.value.length} 颗卫星`, 'info')
  } catch (e) {
    satelliteOptions.value = []
    addLog(`加载卫星元数据失败: ${e?.message || '未知错误'}`, 'error')
  }
}

const loadCustomParamOptions = async () => {
  if (disposed) return
  const satelliteCode = selectedSatellite.value?.satelliteCode || selectedSatelliteId.value
  if (!satelliteCode) {
    customParamOptions.value = []
    selectedCustomSeriesKeys.value = []
    return
  }

  try {
    let result
    if (localSelected.value) {
      const data = await readLocalSnapshots(0, satelliteCode, 1, AbortSignal.timeout(4000))
      result = (data[satelliteCode]?.packets || []).flatMap(packet =>
        Object.values(packet._PARAMS).map(param => ({ ...param, apid: packet._APID })))
    } else {
      const response = await platformFetch(TELEMETRY_META_ENDPOINT + '/' + encodeURIComponent(satelliteCode) + '/params')
      if (!response.ok) throw new Error('HTTP ' + response.status)
      result = await response.json()
    }
    if (disposed || (selectedSatellite.value?.satelliteCode || selectedSatelliteId.value) !== satelliteCode) return
    customParamOptions.value = Array.isArray(result)
      ? result.map(item => {
          const apid = normalizeApid(item.apid)
          const paramCode = item.paramCode || ''
          return {
            ...item,
            apid,
            paramCode,
            seriesKey: makeSeriesKey(apid, paramCode)
          }
        }).filter(item => item.apid && item.paramCode)
      : []

    const validKeys = new Set(customParamOptions.value.map(item => item.seriesKey))
    selectedCustomSeriesKeys.value = selectedCustomSeriesKeys.value.filter(key => validKeys.has(key))
  } catch (e) {
    customParamOptions.value = []
    selectedCustomSeriesKeys.value = []
    addLog(`加载自定义工程参数失败: ${e?.message || '未知错误'}`, 'error')
  }
}

const loadTelemetryCustomGroups = async () => {
  if (disposed) return
  const satelliteCode = selectedSatellite.value?.satelliteCode || selectedSatelliteId.value
  if (!satelliteCode) {
    savedTelemetryCustomGroups.value = []
    selectedTelemetryCustomGroupId.value = ''
    return
  }

  try {
    const params = new URLSearchParams({ satelliteCode })
    const resp = await platformFetch(`${TELEMETRY_CUSTOM_GROUP_ENDPOINT}?${params.toString()}`)
    const result = await resp.json()

    if (!resp.ok) {
      throw new Error(result.message || `HTTP ${resp.status}`)
    }

    if ((selectedSatellite.value?.satelliteCode || selectedSatelliteId.value) !== satelliteCode) return
    savedTelemetryCustomGroups.value = Array.isArray(result) ? result : []
    if (loadedGroup && String(selectedTelemetryCustomGroupId.value) === loadedGroup.id
        && loadedGroup.satelliteCode === satelliteCode && loadedGroup.fingerprint === groupFingerprint()) {
      const newer = savedTelemetryCustomGroups.value.find(group => String(group.id) === loadedGroup.id)
      if (newer && newer.updateTime !== loadedGroup.updateTime) applyTelemetryCustomGroup(newer)
    }
    if (
      selectedTelemetryCustomGroupId.value &&
      !savedTelemetryCustomGroups.value.some(group => String(group.id) === String(selectedTelemetryCustomGroupId.value))
    ) {
      selectedTelemetryCustomGroupId.value = ''
    }
  } catch (e) {
    savedTelemetryCustomGroups.value = []
    selectedTelemetryCustomGroupId.value = ''
    addLog(`加载自定义遥测组失败: ${e?.message || '未知错误'}`, 'error')
  }
}

const buildTelemetryCustomGroupPayload = () => {
  const satelliteCode = selectedSatellite.value?.satelliteCode || selectedSatelliteId.value

  return {
    groupName: telemetryCustomGroupName.value.trim(),
    satelliteCode,
    view: displayView.value,
    createdBy: username,
    items: selectedCustomSeriesKeys.value.map(seriesKey => {
      const { apid, paramKey } = parseSeriesKey(seriesKey)
      return {
        apid,
        paramCode: paramKey
      }
    })
  }
}

const groupFingerprint = () => JSON.stringify([
  telemetryCustomGroupName.value, displayView.value, selectedCustomSeriesKeys.value,
])

const saveTelemetryCustomGroup = async () => {
  if (!telemetryCustomGroupName.value.trim()) {
    addLog('请先填写自定义遥测组名称', 'error')
    return
  }

  if (selectedCustomSeriesKeys.value.length === 0) {
    addLog('请先选择需要保存的工程参数', 'error')
    return
  }

  try {
    const payload = buildTelemetryCustomGroupPayload()
    const isUpdate = !!selectedTelemetryCustomGroupId.value
    const url = isUpdate
      ? `${TELEMETRY_CUSTOM_GROUP_ENDPOINT}/${selectedTelemetryCustomGroupId.value}`
      : TELEMETRY_CUSTOM_GROUP_ENDPOINT

    const resp = await platformFetch(url, {
      method: isUpdate ? 'PUT' : 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(payload)
    })
    const result = await resp.json()

    if (!resp.ok || result.success === false) {
      throw new Error(result.message || '保存自定义遥测组失败')
    }

    selectedTelemetryCustomGroupId.value = result.id
    await loadTelemetryCustomGroups()
    addLog(`自定义遥测组已保存: ${payload.groupName}`, 'success')
  } catch (e) {
    addLog(`保存自定义遥测组失败: ${e?.message || '未知错误'}`, 'error')
  }
}

const applyTelemetryCustomGroup = (group) => {
  telemetryCustomGroupName.value = group.groupName || ''
  displayView.value = validView(group.view)
  void updateDisplayView(false)
  const validKeys = new Set(customParamOptions.value.map(item => item.seriesKey))
  selectedCustomSeriesKeys.value = Array.isArray(group.items)
    ? group.items
        .map(item => makeSeriesKey(normalizeApid(item.apid), item.paramCode))
        .filter(key => validKeys.has(key))
    : []

  const allCustomKeys = new Set(customParamOptions.value.map(item => item.seriesKey))
  selectedSeriesKeys.value = [
    ...selectedSeriesKeys.value.filter(key => !allCustomKeys.has(key)),
    ...selectedCustomSeriesKeys.value
  ].filter((key, index, arr) => arr.indexOf(key) === index)
  loadedGroup = {
    id: String(group.id), satelliteCode: group.satelliteCode, updateTime: group.updateTime,
    fingerprint: groupFingerprint(),
  }

  if (zoomFocusSeriesKey.value && !selectedSeriesKeys.value.includes(zoomFocusSeriesKey.value)) {
    zoomFocusSeriesKey.value = ''
  }

  if (displayMode.value === 'history') {
    renderSelectedChart(historyPackets.value, '历史曲线', historyCursor.value)
  } else {
    renderSelectedChart(realtimePackets.value, realtimeChartTitle)
  }
}

const loadSelectedTelemetryCustomGroup = async () => {
  if (!selectedTelemetryCustomGroupId.value) return

  try {
    const resp = await platformFetch(`${TELEMETRY_CUSTOM_GROUP_ENDPOINT}/${selectedTelemetryCustomGroupId.value}`)
    const result = await resp.json()

    if (!resp.ok) {
      throw new Error(result.message || `HTTP ${resp.status}`)
    }

    applyTelemetryCustomGroup(result)
    addLog(`已载入自定义遥测组: ${result.groupName || selectedTelemetryCustomGroupId.value}`, 'success')
  } catch (e) {
    addLog(`载入自定义遥测组失败: ${e?.message || '未知错误'}`, 'error')
  }
}

const deleteSelectedTelemetryCustomGroup = async () => {
  if (!selectedTelemetryCustomGroupId.value) return

  const group = savedTelemetryCustomGroups.value.find(item => String(item.id) === String(selectedTelemetryCustomGroupId.value))
  const ok = window.confirm(`确认删除自定义遥测组：${group?.groupName || selectedTelemetryCustomGroupId.value}？`)
  if (!ok) return

  try {
    const resp = await platformFetch(`${TELEMETRY_CUSTOM_GROUP_ENDPOINT}/${selectedTelemetryCustomGroupId.value}`, {
      method: 'DELETE'
    })
    const result = await resp.json()

    if (!resp.ok || result.success === false) {
      throw new Error(result.message || '删除自定义遥测组失败')
    }

    selectedTelemetryCustomGroupId.value = ''
    telemetryCustomGroupName.value = ''
    await loadTelemetryCustomGroups()
    addLog('自定义遥测组已删除', 'success')
  } catch (e) {
    addLog(`删除自定义遥测组失败: ${e?.message || '未知错误'}`, 'error')
  }
}
const resetDisplayedTelemetry = (options = {}) => {
  const keepSelections = options.keepSelections === true

  systemStore.value = {}
  historyPackets.value = []
  realtimePackets.value = []
  historyIndexesByApid.value = {}
  historyCursor.value = 0
  totalPackets.value = 0
  if (!keepSelections) {
    selectedParam.value = ''
    selectedSeriesKeys.value = []
    selectedCustomSeriesKeys.value = []
    selectedTelemetryCustomGroupId.value = ''
    telemetryCustomGroupName.value = ''
    zoomFocusSeriesKey.value = ''
  }
  lastPacketTime.value = ''
  chartRenderDirty = false
  dataZoomState = null
  currentChartTimes = []
  currentChartSeriesValues = new Map()

  if (historySliderFrame !== null) {
    cancelAnimationFrame(historySliderFrame)
    historySliderFrame = null
  }

  if (chartInstance) {
    chartInstance.setOption({
      title: { text: selectedBucket.value ? '实时模式：等待数据' : '请选择卫星' },
      xAxis: { data: [] },
      dataZoom: [],
      series: []
    })
  }

  triggerRef(systemStore)
}

const buildHistoryIndexes = (packets) => {
  const indexes = {}

  packets.forEach((packet, index) => {
    const apid = normalizeApid(packet?._APID)
    if (!apid || !selectedApidSet.value.has(apid)) return
    if (!indexes[apid]) indexes[apid] = []
    indexes[apid].push(index)
  })

  historyIndexesByApid.value = indexes
}

const findLatestIndexBefore = (indexes, cursor) => {
  if (!indexes || indexes.length === 0) return -1

  let low = 0
  let high = indexes.length - 1
  let result = -1

  while (low <= high) {
    const middle = Math.floor((low + high) / 2)
    if (indexes[middle] <= cursor) {
      result = indexes[middle]
      low = middle + 1
    } else {
      high = middle - 1
    }
  }

  return result
}

const applyHistoryCursor = () => {
  if (displayMode.value !== 'history' || historyPackets.value.length === 0) return

  const cursor = Math.min(Math.max(historyCursor.value, 0), historyPackets.value.length - 1)
  historyCursor.value = cursor

  const snapshot = {}
  Object.entries(historyIndexesByApid.value).forEach(([apid, indexes]) => {
    const packetIndex = findLatestIndexBefore(indexes, cursor)
    if (packetIndex < 0) return

    const packet = historyPackets.value[packetIndex]
    snapshot[apid] = {
      ...packet,
      _PARAMS: packet._PARAMS ? { ...packet._PARAMS } : {}
    }
  })

  systemStore.value = snapshot
  const currentPacket = historyPackets.value[cursor]
  lastPacketTime.value = currentPacket?._TIME ? formatTimeLabel(currentPacket._TIME) : ''

  if (!snapshot[normalizeApid(currentApid.value)] && currentPacket?._APID) {
    currentApid.value = normalizeApid(currentPacket._APID)
  }

  triggerRef(systemStore)

  if (selectedSeriesKeys.value.length > 0) {
    renderSelectedChart(historyPackets.value, '历史曲线', cursor)
  }
}

const scheduleApplyHistoryCursor = () => {
  if (historySliderFrame !== null) {
    cancelAnimationFrame(historySliderFrame)
  }

  historySliderFrame = requestAnimationFrame(() => {
    applyHistoryCursor()
    historySliderFrame = null
  })
}

const jumpHistoryToLatest = () => {
  historyCursor.value = historyMaxIndex.value
  applyHistoryCursor()
}

const closeWebSocket = () => {
  if (ws) {
    ws.close()
    ws = null
  }
  isConnected.value = false
}

const subscribeSelectedSatellite = async (fromNow = false) => {
  if (disposed) return false
  stopLocalStream?.()
  stopLocalStream = null
  connectionError.value = ''

  if (!selectedBucket.value) {
    subscribedBucket.value = ''
    isSubscribing.value = false
    closeWebSocket()
    return false
  }

  isSubscribing.value = true
  subscribedBucket.value = selectedBucket.value
  if (localSelected.value) {
    closeWebSocket()
    const satellite = selectedBucket.value
    let initial = !fromNow
    stopLocalStream = localTelemetryStream(snapshots => {
      isConnected.value = true
      isSubscribing.value = false
      connectionError.value = ''
      const packets = snapshots[satellite]?.packets || []
      if (displayMode.value === 'realtime' && packets.length) {
        applyDecodedPackets(packets)
        if (initial && !selectedSeriesKeys.value.length) {
          const key = Object.keys(packets.find(packet => packet._APID === currentApid.value)?._PARAMS || {})[0]
          if (key) toggleParamSelection(key)
        }
        initial = false
      }
    }, error => {
      isConnected.value = false
      isSubscribing.value = false
      connectionError.value = error.message
    }, { satellite, fromNow })
  } else connectWebSocket()
  return true
}

const handleSatelliteChange = async () => {
  const request = ++satelliteLoadId
  stopLocalStream?.()
  stopLocalStream = null
  closeWebSocket()
  localModelOpen.value = false
  modelOverride.value = null
  resetDisplayedTelemetry()
  initDefaultQueryTime()
  if (!localSelected.value && displayView.value === 'grafana') {
    displayView.value = 'both'
    void updateDisplayView(true)
  }
  displayMode.value = 'realtime'

  if (!selectedSatelliteId.value) {
    subscribedBucket.value = ''
    closeWebSocket()
    addLog('已取消卫星选择，停止实时显示', 'info')
    return
  }

  currentApid.value = selectedSatelliteApids.value[0]?.apid || ''
  await loadCustomParamOptions()
  if (request !== satelliteLoadId || disposed) return
  await loadTelemetryCustomGroups()
  if (request !== satelliteLoadId || disposed) return
  await subscribeSelectedSatellite()
}

const formatTimeLabel = (timeStr) => {
  if (!timeStr) {
    return new Date().toLocaleTimeString()
  }

  try {
    const d = new Date(timeStr)

    if (!Number.isNaN(d.getTime())) {
      const pad = (n) => String(n).padStart(2, '0')
      return `${pad(d.getHours())}:${pad(d.getMinutes())}:${pad(d.getSeconds())}`
    }

    return String(timeStr).substring(11, 19)
  } catch (e) {
    return String(timeStr).substring(11, 19)
  }
}

const getEngineeringValue = (packet, paramKey) => {
  if (!packet || !paramKey) {
    return undefined
  }

  if (
      packet._PARAMS &&
      packet._PARAMS[paramKey] &&
      packet._PARAMS[paramKey].value !== undefined
  ) {
    return packet._PARAMS[paramKey].value
  }

  return packet[paramKey]
}

const switchApid = (apid) => {
  currentApid.value = apid
  selectedParam.value = ''
}

const clearSelectedSeries = () => {
  selectedParam.value = ''
  selectedSeriesKeys.value = []
  selectedCustomSeriesKeys.value = []
  zoomFocusSeriesKey.value = ''
  dataZoomState = null

  renderSelectedChart([], displayMode.value === 'history' ? '历史曲线' : realtimeChartTitle)
}

const resolveSeriesKeyForCurrentParam = (paramKey) => {
  if (isCustomModule.value && String(paramKey || '').includes('::')) {
    return paramKey
  }

  return makeSeriesKey(currentApid.value, paramKey)
}

const toggleCustomParam = (seriesKey) => {
  selectedCustomSeriesKeys.value = selectedCustomSeriesKeys.value.includes(seriesKey)
    ? selectedCustomSeriesKeys.value.filter(item => item !== seriesKey)
    : [...selectedCustomSeriesKeys.value, seriesKey]

  if (selectedCustomSeriesKeys.value.includes(seriesKey) && !selectedSeriesKeys.value.includes(seriesKey)) {
    selectedSeriesKeys.value = [...selectedSeriesKeys.value, seriesKey]
  }

  if (!selectedCustomSeriesKeys.value.includes(seriesKey)) {
    selectedSeriesKeys.value = selectedSeriesKeys.value.filter(item => item !== seriesKey)
  }

  if (zoomFocusSeriesKey.value && !selectedSeriesKeys.value.includes(zoomFocusSeriesKey.value)) {
    zoomFocusSeriesKey.value = ''
  }

  if (displayMode.value === 'history') {
    renderSelectedChart(historyPackets.value, '历史曲线', historyCursor.value)
  } else {
    renderSelectedChart(realtimePackets.value, realtimeChartTitle)
  }
}

const getParamDisplayName = (apid, paramKey) => {
  const packet = systemStore.value[normalizeApid(apid)]
  const item = packet?._PARAMS?.[paramKey] || Object.values(packet?._PARAMS || {}).find(param => {
    return param?.paramCode === paramKey
  })
  const name = item?.paramName ? `${item.paramName}` : paramKey
  return `${normalizeApid(apid)} · ${name}`
}

const getSeriesOptionLabel = (seriesKey) => {
  const { apid, paramKey } = parseSeriesKey(seriesKey)
  return getParamDisplayName(apid, paramKey)
}

const isParamChecked = (paramKey) => {
  return selectedSeriesKeys.value.includes(resolveSeriesKeyForCurrentParam(paramKey))
}

const getChartZoomRange = (times) => {
  const pointCount = times.length
  if (pointCount === 0) {
    return { startValue: 0, endValue: 0, startIndex: 0, endIndex: 0 }
  }

  let startIndex = Math.max(0, pointCount - DEFAULT_VISIBLE_POINTS)
  let endIndex = pointCount - 1

  if (dataZoomState) {
    if (displayMode.value === 'realtime' && dataZoomState.followLatest) {
      const visibleCount = Math.max(1, dataZoomState.visibleCount || DEFAULT_VISIBLE_POINTS)
      startIndex = Math.max(0, pointCount - visibleCount)
      endIndex = pointCount - 1
    } else {
      const savedStartIndex = times.indexOf(dataZoomState.startCategory)
      const savedEndIndex = times.indexOf(dataZoomState.endCategory)
      startIndex = savedStartIndex >= 0
        ? savedStartIndex
        : Math.min(dataZoomState.startIndex || 0, pointCount - 1)
      endIndex = savedEndIndex >= 0
        ? savedEndIndex
        : Math.min(dataZoomState.endIndex ?? pointCount - 1, pointCount - 1)

      if (endIndex < startIndex) endIndex = startIndex
    }
  }

  return { startValue: startIndex, endValue: endIndex, startIndex, endIndex }
}

const getFocusedYAxisRange = (startIndex = 0, endIndex = currentChartTimes.length - 1) => {
  if (!zoomFocusSeriesKey.value) return {}

  const values = currentChartSeriesValues.get(zoomFocusSeriesKey.value) || []
  const visibleValues = values
    .slice(Math.max(0, startIndex), Math.max(0, endIndex) + 1)
    .filter(value => typeof value === 'number' && Number.isFinite(value))

  if (visibleValues.length === 0) return {}

  const min = Math.min(...visibleValues)
  const max = Math.max(...visibleValues)
  const span = max - min
  const padding = span > 0 ? span * 0.08 : Math.max(Math.abs(max) * 0.05, 1)

  return {
    min: min - padding,
    max: max + padding
  }
}

const renderSelectedChart = (packets, titlePrefix = '曲线', endIndex = null) => {
  if (!chartInstance) return

  if (selectedSeriesKeys.value.length === 0) {
    dataZoomState = null
    currentChartTimes = []
    currentChartSeriesValues = new Map()
    zoomFocusSeriesKey.value = ''

    chartInstance.setOption({
      title: {
        text: '请勾选需要显示的参数',
        textStyle: { color: '#6b7280', fontSize: 12 },
        left: 'center',
        top: '40%'
      },
      legend: { data: [] },
      tooltip: { trigger: 'axis' },
      xAxis: {
        type: 'category',
        data: [],
        axisLabel: { color: '#6b7280' },
        axisLine: { lineStyle: { color: '#374151' } }
      },
      yAxis: {
        type: 'value',
        splitLine: { lineStyle: { color: '#1f2937', type: 'dashed' } },
        axisLabel: { color: '#6b7280' }
      },
      dataZoom: [],
      toolbox: {
        show: false,
        feature: {
          dataZoom: {
            xAxisIndex: [0],
            yAxisIndex: [0]
          }
        }
      },
      series: []
    }, { notMerge: true, lazyUpdate: false })
    return
  }

  const cursor = endIndex === null
    ? packets.length - 1
    : Math.min(Math.max(endIndex, 0), packets.length - 1)

  const timeSet = new Set()
  const seriesMaps = new Map()

  packets.slice(0, cursor + 1).forEach(packet => {
    if (!packet) return

    const apid = normalizeApid(packet._APID)
    const time = packet._TIME ? String(packet._TIME) : ''
    if (!apid || !time) return

    const matchedKeys = selectedSeriesKeys.value.filter(key => {
      const parsed = parseSeriesKey(key)
      return parsed.apid === apid && getEngineeringValue(packet, parsed.paramKey) !== undefined
    })

    matchedKeys.forEach(seriesKey => {
      const { paramKey } = parseSeriesKey(seriesKey)
      const val = getEngineeringValue(packet, paramKey)
      if (val === undefined || val === null || typeof val !== 'number') return

      timeSet.add(time)
      if (!seriesMaps.has(seriesKey)) seriesMaps.set(seriesKey, new Map())
      seriesMaps.get(seriesKey).set(time, val)
    })
  })

  const times = Array.from(timeSet)
  const legendData = selectedSeriesKeys.value.map(key => {
    const { apid, paramKey } = parseSeriesKey(key)
    return getParamDisplayName(apid, paramKey)
  })
  const series = selectedSeriesKeys.value.map((key, index) => {
    const { apid, paramKey } = parseSeriesKey(key)
    const name = getParamDisplayName(apid, paramKey)
    const pointMap = seriesMaps.get(key) || new Map()

    return {
      id: key,
      name,
      type: 'line',
      data: times.map(time => pointMap.has(time) ? pointMap.get(time) : null),
      smooth: false,
      showSymbol: false,
      connectNulls: true,
      lineStyle: { width: 2 },
      emphasis: { focus: 'series' },
      selectedMode: false,
      z: 10 + index
    }
  })

  currentChartTimes = times
  currentChartSeriesValues = new Map(
    selectedSeriesKeys.value.map(key => [
      key,
      times.map(time => seriesMaps.get(key)?.get(time) ?? null)
    ])
  )

  const zoomRange = getChartZoomRange(times)
  const focusedYAxisRange = getFocusedYAxisRange(zoomRange.startIndex, zoomRange.endIndex)

  chartInstance.setOption({
    title: {
      text: `${titlePrefix}: ${selectedSeriesKeys.value.length} 条曲线 · ${times.length} 个时间点`,
      textStyle: { color: '#fff', fontSize: 12 },
      top: 10
    },
    tooltip: {
      trigger: 'axis'
    },
    legend: {
      data: legendData,
      top: 32,
      type: 'scroll',
      selectedMode: false,
      textStyle: { color: '#cbd5e1' }
    },
    grid: {
      left: 48,
      right: 68,
      top: 74,
      bottom: 62
    },
    xAxis: {
      type: 'category',
      data: times,
      axisLabel: {
        color: '#6b7280',
        formatter: value => formatTimeLabel(value)
      },
      axisLine: { lineStyle: { color: '#374151' } }
    },
    yAxis: {
      type: 'value',
      splitLine: { lineStyle: { color: '#1f2937', type: 'dashed' } },
      axisLabel: { color: '#6b7280' },
      scale: true,
      min: focusedYAxisRange.min ?? null,
      max: focusedYAxisRange.max ?? null
    },
    dataZoom: [
      {
        id: 'x-inside',
        type: 'inside',
        xAxisIndex: 0,
        filterMode: 'none',
        throttle: 50,
        zoomOnMouseWheel: false,
        moveOnMouseWheel: true,
        moveOnMouseMove: true,
        startValue: zoomRange.startValue,
        endValue: zoomRange.endValue
      },
      {
        id: 'y-inside',
        type: 'inside',
        yAxisIndex: 0,
        filterMode: 'none',
        throttle: 50,
        zoomOnMouseWheel: false,
        moveOnMouseWheel: true,
        moveOnMouseMove: true
      }
    ],
    toolbox: {
      show: false,
      feature: {
        dataZoom: {
          xAxisIndex: [0],
          yAxisIndex: [0]
        }
      }
    },
    color: ['#38bdf8', '#f59e0b', '#22c55e', '#f472b6', '#a78bfa', '#ef4444', '#14b8a6', '#eab308'],
    animation: false,
    animationDuration: 0,
    animationDurationUpdate: 0,
    series
  }, { notMerge: true, lazyUpdate: false })
}

const toggleParamSelection = (key) => {
  selectedParam.value = key
  const seriesKey = resolveSeriesKeyForCurrentParam(key)
  selectedSeriesKeys.value = selectedSeriesKeys.value.includes(seriesKey)
    ? selectedSeriesKeys.value.filter(item => item !== seriesKey)
    : [...selectedSeriesKeys.value, seriesKey]

  if (zoomFocusSeriesKey.value && !selectedSeriesKeys.value.includes(zoomFocusSeriesKey.value)) {
    zoomFocusSeriesKey.value = ''
  }

  if (displayMode.value === 'history') {
    renderSelectedChart(historyPackets.value, '历史曲线', historyCursor.value)
  } else {
    renderSelectedChart(realtimePackets.value, realtimeChartTitle)
  }
}

const handleZoomFocusChange = () => {
  if (displayMode.value === 'history') {
    renderSelectedChart(historyPackets.value, '历史曲线', historyCursor.value)
  } else {
    renderSelectedChart(realtimePackets.value, realtimeChartTitle)
  }
}

const activateChartBoxZoom = () => {
  if (!chartInstance) return

  chartInstance.dispatchAction({
    type: 'takeGlobalCursor',
    key: 'dataZoomSelect',
    dataZoomSelectActive: true
  })

  const dom = chartInstance.getDom?.()
  if (dom) {
    dom.style.cursor = 'crosshair'
  }
}

const focusChartSeries = (seriesKey) => {
  if (!seriesKey || !selectedSeriesKeys.value.includes(seriesKey)) return

  zoomFocusSeriesKey.value = seriesKey
  const startIndex = dataZoomState?.startIndex ?? Math.max(0, currentChartTimes.length - DEFAULT_VISIBLE_POINTS)
  const endIndex = dataZoomState?.endIndex ?? Math.max(0, currentChartTimes.length - 1)
  const focusedRange = getFocusedYAxisRange(startIndex, endIndex)

  chartInstance?.setOption({
    yAxis: {
      min: focusedRange.min ?? null,
      max: focusedRange.max ?? null
    }
  })

  activateChartBoxZoom()
}

const selectedExportCountByApid = (apid) => {
  const options = exportParamsByApid.value.get(normalizeApid(apid)) || []
  const selected = new Set(exportSelectedKeys.value)
  return options.filter(item => selected.has(item.seriesKey)).length
}

const isExportSystemFullySelected = (apid) => {
  const options = exportParamsByApid.value.get(normalizeApid(apid)) || []
  return options.length > 0 && options.every(item => exportSelectedKeys.value.includes(item.seriesKey))
}

const openExportDialog = () => {
  if (!selectedSatelliteId.value || !selectedBucket.value) {
    addLog('请先选择需要导出数据的卫星', 'error')
    return
  }

  exportStartTime.value = queryStartTime.value || formatDateTimeLocal(new Date(Date.now() - 24 * 60 * 60 * 1000))
  exportEndTime.value = queryEndTime.value || formatDateTimeLocal(new Date())
  exportSelectedKeys.value = selectedSeriesKeys.value.filter(seriesKey => {
    const { apid, paramKey } = parseSeriesKey(seriesKey)
    return (exportParamsByApid.value.get(apid) || []).some(item => item.paramCode === paramKey)
  })
  exportActiveApid.value = exportSystems.value.find(system => system.paramCount > 0)?.apid || ''
  showExportDialog.value = true
}

const closeExportDialog = () => {
  if (!exportLoading.value) showExportDialog.value = false
}

const toggleExportSystem = (apid) => {
  const options = exportParamsByApid.value.get(normalizeApid(apid)) || []
  if (options.length === 0) return

  exportActiveApid.value = normalizeApid(apid)
  const optionKeys = options.map(item => item.seriesKey)
  const allSelected = optionKeys.every(key => exportSelectedKeys.value.includes(key))
  const selected = new Set(exportSelectedKeys.value)

  optionKeys.forEach(key => {
    if (allSelected) selected.delete(key)
    else selected.add(key)
  })
  exportSelectedKeys.value = [...selected]
}

const toggleExportParam = (seriesKey) => {
  exportSelectedKeys.value = exportSelectedKeys.value.includes(seriesKey)
    ? exportSelectedKeys.value.filter(key => key !== seriesKey)
    : [...exportSelectedKeys.value, seriesKey]
}

const fileNameFromDisposition = (value) => {
  const match = String(value || '').match(/filename\*=UTF-8''([^;]+)/i)
  if (!match) return ''
  try {
    return decodeURIComponent(match[1])
  } catch {
    return ''
  }
}

const submitExcelExport = async () => {
  if (!canSubmitExport.value) {
    addLog('请完成导出时间范围和遥测元素选择', 'error')
    return
  }

  const selected = new Set(exportSelectedKeys.value)
  const items = customParamOptions.value
    .filter(item => selected.has(item.seriesKey))
    .map(item => ({
      apid: item.apid,
      paramCode: item.paramCode,
      paramName: item.paramName || '',
      unit: item.unit || ''
    }))

  exportLoading.value = true
  try {
    const local = localSelected.value
    const resp = await platformFetch(local ? '/api/telemetry/local/excel' : TELEMETRY_EXPORT_ENDPOINT, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(local ? {
        satellite: selectedBucket.value,
        start: Date.parse(exportStartTime.value),
        end: Date.parse(exportEndTime.value),
        items
      } : {
        startTime: exportStartTime.value,
        endTime: exportEndTime.value,
        buckets: [selectedBucket.value],
        items
      })
    })
    if (!resp.ok) {
      const message = await resp.text()
      throw new Error(message || `HTTP ${resp.status}`)
    }

    const blob = await resp.blob()
    const url = URL.createObjectURL(blob)
    const link = document.createElement('a')
    link.href = url
    link.download = fileNameFromDisposition(resp.headers.get('content-disposition')) || 'telemetry-history.xlsx'
    document.body.appendChild(link)
    link.click()
    document.body.removeChild(link)
    URL.revokeObjectURL(url)

    addLog(`已导出遥测 Excel：${items.length} 个元素 / ${selectedBucket.value}`, 'info')
    showExportDialog.value = false
  } catch (e) {
    console.error(e)
    addLog(`导出遥测 Excel 失败：${e?.message || '未知错误'}`, 'error')
  } finally {
    exportLoading.value = false
  }
}

const applyDecodedPackets = (packets, source = 'realtime') => {
  const arr = Array.isArray(packets) ? packets : [packets]
  const filtered = arr
    .filter(packetBelongsToSelectedSatellite)
    .map(packet => ({
      ...packet,
      _APID: normalizeApid(packet._APID)
    }))

  if (source === 'history') {
    displayMode.value = 'history'
    historyPackets.value = filtered
  }

  filtered.forEach(packet => {
    const apid = packet._APID
    totalPackets.value++

    if (!currentApid.value) {
      currentApid.value = apid
    }

    if (packet._TIME) {
      lastPacketTime.value = formatTimeLabel(packet._TIME)
    }

    if (source === 'realtime' && displayMode.value === 'realtime') {
      realtimePackets.value.push(packet)

      if (realtimePackets.value.length > REALTIME_MAX_POINTS) {
        realtimePackets.value.shift()
      }
    }

    systemStore.value[apid] = {
      ...packet,
      _PARAMS: packet._PARAMS ? { ...packet._PARAMS } : {}
    }

    if (source === 'realtime' && displayMode.value === 'realtime' && selectedSeriesKeys.value.length > 0) {
      chartRenderDirty = true
    }
  })

  triggerRef(systemStore)

  if (source === 'history') {
    addLog(`历史数据加载完成: ${historyPackets.value.length} 条，请点击参数查看历史曲线`, 'info')

    if (selectedSeriesKeys.value.length > 0) {
      renderSelectedChart(historyPackets.value, '历史曲线')
    }
  }
}

const queryHistoryData = async () => {
  if (!selectedBucket.value) {
    addLog('请先选择需要查询的卫星', 'error')
    return
  }

  if (!queryStartTime.value || !queryEndTime.value) {
    addLog('请选择开始时间和结束时间', 'error')
    return
  }

  if (new Date(queryStartTime.value) >= new Date(queryEndTime.value)) {
    addLog('开始时间必须早于结束时间', 'error')
    return
  }

  queryLoading.value = true
  resetDisplayedTelemetry({ keepSelections: true })
  displayMode.value = 'history'

  try {
    const params = new URLSearchParams({
      startTime: queryStartTime.value,
      endTime: queryEndTime.value,
      buckets: selectedBucket.value
    })

    addLog(`查询历史数据: ${selectedSatelliteId.value} / ${selectedBucket.value}`, 'info')

    const bucket = selectedBucket.value
    let result
    if (localSelected.value) {
      if (Date.parse(queryEndTime.value) - Date.parse(queryStartTime.value) > 3_600_000) {
        throw new Error('本地数据库每次最多查询 1 小时，请缩短时间范围。')
      }
      result = (await readLocalHistory(bucket, queryStartTime.value, queryEndTime.value, AbortSignal.timeout(10000))).packets
    } else {
      const response = await platformFetch(API_BASE + '/api/telemetry/query?' + params.toString())
      if (!response.ok) throw new Error('HTTP ' + response.status)
      result = await response.json()
    }
    if (selectedBucket.value !== bucket || displayMode.value !== 'history') return
    if (!Array.isArray(result)) {
      throw new Error('后端返回格式异常，不是数组')
    }

    historyPackets.value = result
      .filter(packetBelongsToSelectedSatellite)
      .map(packet => ({ ...packet, _APID: normalizeApid(packet._APID) }))
      .sort((a, b) => new Date(a._TIME || 0).getTime() - new Date(b._TIME || 0).getTime())

    totalPackets.value = historyPackets.value.length
    buildHistoryIndexes(historyPackets.value)

    if (historyPackets.value.length === 0) {
      addLog('当前时间范围没有查询到历史数据', 'error')
      return
    }

    historyCursor.value = historyPackets.value.length - 1
    applyHistoryCursor()

    addLog(`历史数据加载完成: ${historyPackets.value.length} 条，请拖动曲线图下方时间轴查看`, 'info')
  } catch (e) {
    console.error(e)
    addLog(`历史查询失败: ${e?.message || '未知错误'}`, 'error')
  } finally {
    queryLoading.value = false
  }
}

const showRealtimeFromNow = async () => {
  if (!selectedBucket.value) {
    addLog('请先选择需要实时监控的卫星', 'error')
    return
  }

  displayMode.value = 'realtime'
  resetDisplayedTelemetry()

  // 后端 updateRealtimeBuckets 会同步清理推送缓存，重新订阅后只显示当前卫星的数据。
  const success = await subscribeSelectedSatellite(true)

  if (success) {
    addLog(`已切换到实时模式：${selectedSatelliteId.value} / ${selectedBucket.value}`, 'info')
  }
}

const clearDashboardData = () => {
  displayMode.value = 'realtime'
  resetDisplayedTelemetry()
  addLog('显示数据已清空', 'info')
}

const initChart = () => {
  if (!chartDom.value) return

  chartInstance = echarts.init(chartDom.value)

  chartInstance.setOption({
    title: {
      text: '请勾选需要显示的参数',
      textStyle: { color: '#6b7280', fontSize: 12 },
      left: 'center',
      top: '40%'
    },
    grid: {
      left: 48,
      right: 28,
      top: 74,
      bottom: 62
    },
    legend: {
      data: [],
      top: 32,
      type: 'scroll',
      textStyle: { color: '#cbd5e1' }
    },
    tooltip: {
      trigger: 'axis'
    },
    xAxis: {
      type: 'category',
      data: [],
      axisLabel: { color: '#6b7280' },
      axisLine: { lineStyle: { color: '#374151' } }
    },
    yAxis: {
      type: 'value',
      splitLine: {
        lineStyle: {
          color: '#1f2937',
          type: 'dashed'
        }
      },
      axisLabel: { color: '#6b7280' }
    },
    dataZoom: [],
    toolbox: {
      show: false,
      feature: {
        dataZoom: {
          xAxisIndex: [0],
          yAxisIndex: [0]
        }
      }
    },
    color: ['#38bdf8', '#f59e0b', '#22c55e', '#f472b6', '#a78bfa', '#ef4444', '#14b8a6', '#eab308'],
    series: [],
    animation: false,
    animationDuration: 0,
    animationDurationUpdate: 0,
    animationEasing: 'linear',
    animationEasingUpdate: 'linear'
  })

  chartInstance.on('dataZoom', (event) => {
    const option = chartInstance?.getOption()
    const payloads = Array.isArray(event?.batch) ? event.batch : [event]
    const payload = payloads.find(item => {
      const zoomId = String(item?.dataZoomId || '')
      return !zoomId.startsWith('y-') && Number(item?.dataZoomIndex || 0) === 0
    }) || payloads[0]
    const zoomOption = option?.dataZoom?.find(item => String(item?.id || '').startsWith('x-')) || {}
    const times = option?.xAxis?.[0]?.data || currentChartTimes

    if (!times.length) return

    const lastIndex = times.length - 1
    const valueToIndex = (value, fallbackIndex) => {
      if (typeof value === 'number') {
        return Math.max(0, Math.min(lastIndex, Math.round(value)))
      }

      if (value !== undefined && value !== null) {
        const found = times.indexOf(value)
        if (found >= 0) return found
      }

      return Math.max(0, Math.min(lastIndex, fallbackIndex))
    }

    let startIndex
    let endIndex
    const startValue = payload?.startValue ?? zoomOption.startValue
    const endValue = payload?.endValue ?? zoomOption.endValue

    if (startValue !== undefined || endValue !== undefined) {
      startIndex = valueToIndex(startValue, 0)
      endIndex = valueToIndex(endValue, lastIndex)
    } else {
      const startPercent = typeof payload?.start === 'number' ? payload.start : zoomOption.start
      const endPercent = typeof payload?.end === 'number' ? payload.end : zoomOption.end

      if (typeof startPercent !== 'number' || typeof endPercent !== 'number') return

      startIndex = Math.max(0, Math.min(lastIndex, Math.round(startPercent / 100 * lastIndex)))
      endIndex = Math.max(startIndex, Math.min(lastIndex, Math.round(endPercent / 100 * lastIndex)))
    }

    if (endIndex < startIndex) {
      const tmp = startIndex
      startIndex = endIndex
      endIndex = tmp
    }

    dataZoomState = {
      startCategory: times[startIndex],
      endCategory: times[endIndex],
      startIndex,
      endIndex,
      visibleCount: endIndex - startIndex + 1,
      followLatest: displayMode.value === 'realtime' && endIndex >= lastIndex
    }

    if (zoomFocusSeriesKey.value) {
      const focusedRange = getFocusedYAxisRange(startIndex, endIndex)
      chartInstance.setOption({
        yAxis: {
          min: focusedRange.min ?? null,
          max: focusedRange.max ?? null
        }
      })
    }
  })

  chartInstance.on('click', (params) => {
    if (params?.componentType !== 'series') return

    const seriesKey = params.seriesId || selectedSeriesKeys.value.find(key => {
      const { apid, paramKey } = parseSeriesKey(key)
      return getParamDisplayName(apid, paramKey) === params.seriesName
    })

    focusChartSeries(seriesKey)
  })

  resizeHandler = () => chartInstance?.resize()
  window.addEventListener('resize', resizeHandler)
}

const connectWebSocket = () => {
  if (!selectedBucket.value) {
    addLog('未选择卫星，不创建 WebSocket 连接', 'error')
    return
  }

  closeWebSocket()
  const socket = new WebSocket(WS_URL)
  ws = socket

  socket.onopen = () => {
    if (ws !== socket) return
    socket.send(JSON.stringify({ type: 'subscribe', buckets: [subscribedBucket.value] }))
    isConnected.value = true
    isSubscribing.value = false
    connectionError.value = ''
    addLog(`WebSocket connected · ${subscribedBucket.value}`)
  }

  socket.onclose = () => {
    if (ws !== socket) return
    isConnected.value = false
    isSubscribing.value = false
    addLog('WebSocket disconnected', 'error')
  }

  socket.onerror = () => {
    if (ws !== socket) return
    isConnected.value = false
    isSubscribing.value = false
    connectionError.value = 'WebSocket连接失败'
    addLog(`WebSocket error: ${WS_URL}`, 'error')
  }

  socket.onmessage = (event) => {
    if (ws !== socket) return
    try {
      const raw = JSON.parse(event.data)

      if (raw && raw.type === 'CMD') {
        return
      }

      applyDecodedPackets(raw, 'realtime')
    } catch (e) {
      console.error(e)
      addLog('WebSocket message parse error', 'error')
    }
  }
}

const startRenderLoop = () => {
  renderLoopTimer = setInterval(() => {
    if (!chartRenderDirty || displayMode.value !== 'realtime') return

    chartRenderDirty = false
    renderSelectedChart(realtimePackets.value, realtimeChartTitle)
  }, 500)
}

onMounted(async () => {
  await loadTelemetryMeta()
  if (disposed) return
  initDefaultQueryTime()
  if (displayView.value !== 'table' && displayView.value !== 'grafana') initChart()
  startRenderLoop()
  if (localSelected.value) await subscribeSelectedSatellite()
  groupSyncTimer = setInterval(loadTelemetryCustomGroups, 10_000)
})

onUnmounted(() => {
  disposed = true
  stopLocalStream?.()
  if (historySliderFrame !== null) cancelAnimationFrame(historySliderFrame)
  if (groupSyncTimer) clearInterval(groupSyncTimer)
  if (renderLoopTimer) {
    clearInterval(renderLoopTimer)
    renderLoopTimer = null
  }

  if (ws) {
    ws.close()
    ws = null
  }

  if (resizeHandler) {
    window.removeEventListener('resize', resizeHandler)
    resizeHandler = null
  }

  chartInstance?.dispose()
  chartInstance = null
})
</script>

<style scoped>
.grafana-panel { flex: 1; min-height: 480px; padding: 12px 16px; }
.grafana-panel iframe { display: block; width: 100%; height: 100%; min-height: 465px; border: 1px solid #304960; border-radius: 6px; }
.dashboard-container {
  width: 100%;
  height: 100%;
  background-color: #0b0e14;
  color: #e2e8f0;
  font-family: 'Inter', 'Roboto Mono', 'Microsoft YaHei', monospace;
  display: flex;
  flex-direction: column;
}

* {
  scrollbar-width: thin;
  scrollbar-color: #334155 transparent;
}

::-webkit-scrollbar {
  width: 4px;
  height: 4px;
}

::-webkit-scrollbar-track {
  background: transparent;
}

::-webkit-scrollbar-thumb {
  background: #334155;
  border-radius: 2px;
}

.header {
  height: 60px;
  background: #111827;
  border-bottom: 1px solid #1f2937;
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 0 24px;
  flex-shrink: 0;
}

.brand {
  display: flex;
  align-items: center;
  gap: 12px;
}

.telemetry-home-link {
  display: grid;
  place-items: center;
  height: 32px;
  padding-inline: 7px;
  border: 1px solid #2563eb;
  border-radius: 6px;
  color: #bfdbfe;
  background: #1e3a8a;
  font-size: 12px;
  white-space: nowrap;
  text-decoration: none;
}

.telemetry-home-link:hover { background: #1e40af; }

.titles h1 {
  margin: 0;
  font-size: 16px;
  letter-spacing: 0;
  color: #fff;
  font-weight: 700;
}

.subtitle {
  font-size: 12px;
  color: #8b9bb0;
}

.status-bar {
  display: flex;
  gap: 20px;
  align-items: center;
  font-size: 13px;
}

.metric {
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  line-height: 1.25;
}

.metric .label {
  color: #8b9bb0;
  font-size: 11px;
}

.metric .value {
  color: #3b82f6;
  font-family: 'Consolas', monospace;
}

.connection-status {
  display: flex;
  align-items: center;
  gap: 6px;
  padding: 4px 10px;
  background: #1f2937;
  border-radius: 4px;
  border: 1px solid #374151;
  color: #9ca3af;
}

.btn-log-toggle {
  height: 32px;
  display: inline-flex;
  align-items: center;
  gap: 7px;
  padding: 0 11px;
  border: 1px solid #334155;
  border-radius: 6px;
  color: #dbeafe;
  background: #1e293b;
  cursor: pointer;
}

.btn-log-toggle span {
  min-width: 20px;
  height: 18px;
  display: grid;
  place-items: center;
  border-radius: 999px;
  color: #0b1220;
  background: #38bdf8;
  font-size: 11px;
  font-weight: 700;
}

.connection-status.online {
  border-color: #059669;
  color: #10b981;
  background: rgba(5, 150, 105, 0.1);
}

.dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: currentColor;
}

.main-layout {
  display: flex;
  flex: 1;
  overflow: hidden;
  min-height: 0;
}

.sidebar {
  width: 268px;
  background: #0f141e;
  border-right: 1px solid #1f2937;
  display: flex;
  flex-direction: column;
  flex-shrink: 0;
}

.telemetry-model { flex: none; padding: 10px; border-bottom: 1px solid #29415a; }
.telemetry-model-heading { display: flex; align-items: center; justify-content: space-between; gap: 6px; padding-bottom: 7px; color: #d8eeff; font-size: 13px; }
.telemetry-model-heading button { padding: 4px 8px; font-size: 12px; cursor: pointer; }
.telemetry-model-stage { height: 210px; border: 1px solid #29415a; border-radius: 4px; overflow: hidden; }

.panel-header {
  padding: 12px 16px;
  font-size: 13px;
  font-weight: bold;
  color: #93a7be;
  letter-spacing: 0;
  border-bottom: 1px solid #1f2937;
}

.system-list {
  flex: 1;
  overflow-y: auto;
  padding: 10px;
}

.sys-item {
  display: flex;
  width: 100%;
  align-items: center;
  gap: 10px;
  padding: 10px;
  margin-bottom: 4px;
  border-radius: 6px;
  cursor: pointer;
  transition: all 0.2s;
  border: 1px solid transparent;
  background: transparent;
  font: inherit;
  text-align: left;
}

.sys-item:hover {
  background: #1f2937;
}

.sys-item.active {
  background: #1e3a8a;
  border-color: #3b82f6;
}

.sys-item:focus-visible,
.export-system-item:focus-visible {
  outline: 2px solid #9ce8fa;
  outline-offset: -2px;
}

.sys-icon {
  font-size: 16px;
}

.sys-info {
  flex: 1;
  overflow: hidden;
}

.sys-name {
  display: block;
  font-size: 14px;
  font-weight: 500;
  color: #cbd5e1;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.sys-id {
  display: block;
  font-size: 12px;
  color: #7c8ea4;
  font-family: 'Consolas', monospace;
}

.sys-source {
  display: block;
  margin-top: 2px;
  font-size: 11px;
  color: #38bdf8;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.sys-item.active .sys-name {
  color: #fff;
}

.sys-light {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: #374151;
}

.sys-item.hasData .sys-light {
  background: #10b981;
  box-shadow: 0 0 4px #10b981;
}

.center-stage {
  flex: 1;
  display: flex;
  flex-direction: column;
  padding: 16px;
  gap: 16px;
  overflow: hidden;
  min-width: 0;
}

.query-panel {
  margin: 16px 16px 0;
  background: #111827;
  border: 1px solid #1f2937;
  border-radius: 6px;
  padding: 12px;
  display: flex;
  flex-direction: column;
  gap: 10px;
  flex-shrink: 0;
}

.query-form {
  display: flex;
  align-items: end;
  gap: 8px;
  flex-wrap: wrap;
}

.query-data + .query-display {
  border-top: 1px solid #273c50;
  padding-top: 10px;
}

.telemetry-view-switch {
  display: flex;
  flex-wrap: wrap;
  gap: 5px;
  align-items: center;
  margin-right: 4px;
}

.query-form label {
  display: flex;
  flex-direction: column;
  gap: 4px;
  font-size: 12.5px;
  color: #aeb8c6;
}

.query-form input {
  height: 36px;
  background: #0b0e14;
  border: 1px solid #374151;
  color: #e5e7eb;
  padding: 6px 9px;
  border-radius: 4px;
  outline: none;
  font-size: 13px;
}

.satellite-select {
  min-width: 190px;
  height: 36px;
  background: #0b0e14;
  border: 1px solid #2563eb;
  color: #e5e7eb;
  padding: 6px 9px;
  border-radius: 4px;
  outline: none;
  font-size: 13px;
}

.satellite-select:focus {
  border-color: #38bdf8;
}

.connection-status.error {
  border-color: #dc2626;
  color: #f87171;
  background: rgba(220, 38, 38, 0.12);
}

.btn-query,
.btn-clear,
.btn-realtime,
.btn-export,
.btn-clear-selection,
.btn-close-log {
  height: 31px;
  padding: 0 12px;
  border-radius: 4px;
  font-size: 12px;
  cursor: pointer;
}

.btn-query {
  background: #1e3a8a;
  color: #bfdbfe;
  border: 1px solid #2563eb;
}

.btn-query:disabled {
  opacity: 0.6;
  cursor: not-allowed;
}

.btn-realtime {
  background: #065f46;
  color: #d1fae5;
  border: 1px solid #10b981;
}

.btn-clear {
  background: #374151;
  color: #d1d5db;
  border: 1px solid #4b5563;
}

.btn-clear-selection {
  height: 24px;
  color: #fde68a;
  background: rgba(146, 64, 14, 0.2);
  border: 1px solid #92400e;
}

.btn-export {
  height: 24px;
  color: #dcfce7;
  background: rgba(22, 163, 74, 0.16);
  border: 1px solid #16a34a;
}

.btn-export:disabled,
.btn-clear-selection:disabled {
  opacity: 0.45;
  cursor: not-allowed;
}

.kpi-row {
  display: flex;
  gap: 16px;
  flex-shrink: 0;
}

.kpi-card {
  flex: 1;
  background: #111827;
  border: 1px solid #1f2937;
  border-radius: 6px;
  padding: 12px;
  display: flex;
  flex-direction: column;
  gap: 4px;
  min-width: 0;
}

.kpi-title {
  font-size: 12px;
  color: #8b9bb0;
  font-weight: bold;
}

.kpi-value {
  font-size: 20px;
  font-family: 'Consolas', monospace;
  font-weight: 600;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.kpi-value.small {
  font-size: 15px;
}

.text-green {
  color: #10b981;
}

.text-blue {
  color: #3b82f6;
}

.monitor-grid {
  flex: 1;
  display: flex;
  gap: 16px;
  min-height: 0;
}

.monitor-grid.single-panel > .panel {
  flex: 1;
  width: 100%;
}

.panel {
  background: #111827;
  border: 1px solid #1f2937;
  border-radius: 6px;
  display: flex;
  flex-direction: column;
  overflow: hidden;
}

.param-panel {
  width: 560px;
  flex-shrink: 0;
}

.chart-panel {
  flex: 1;
  min-width: 0;
}

.panel .panel-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  background: #161e2e;
  gap: 12px;
}

.header-actions {
  display: flex;
  align-items: center;
  gap: 8px;
}

.chart-header-actions {
  min-width: 0;
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: 8px;
}

.chart-focus-control {
  display: flex;
  align-items: center;
  gap: 6px;
  color: #94a3b8;
  font-size: 10px;
  white-space: nowrap;
}

.chart-focus-control select {
  width: min(220px, 24vw);
  height: 25px;
  padding: 2px 6px;
  border: 1px solid #2563eb;
  border-radius: 4px;
  color: #dbeafe;
  background: #0b1220;
  outline: none;
  text-overflow: ellipsis;
}

.tag {
  background: #374151;
  color: #cbd5e1;
  padding: 2px 6px;
  border-radius: 4px;
  font-size: 10px;
}

.tag.info {
  background: #1e3a8a;
  color: #bfdbfe;
  font-family: 'Consolas', monospace;
}

.param-table-wrapper {
  flex: 1;
  overflow-y: auto;
}

.param-table {
  width: 100%;
  border-collapse: collapse;
  font-size: 13px;
  font-family: 'Consolas', monospace;
}

.param-table th {
  text-align: left;
  padding: 9px 10px;
  color: #8b9bb0;
  font-weight: 600;
  font-size: 12px;
  position: sticky;
  top: 0;
  background: #161e2e;
  border-bottom: 1px solid #374151;
  z-index: 1;
}

.param-table td {
  padding: 8px 10px;
  border-bottom: 1px solid #1f2937;
}

.param-table tr:hover {
  background: #1f2937;
}

.param-table tr.selected {
  background: rgba(23, 37, 84, 0.72);
}

.param-table tr.focused {
  border-left: 3px solid #3b82f6;
}

.col-check {
  width: 34px;
  text-align: center;
}

.col-check input {
  width: 14px;
  height: 14px;
  accent-color: #38bdf8;
  cursor: pointer;
}

.col-key {
  color: #9ca3af;
  white-space: nowrap;
}

.col-name {
  color: #cbd5e1;
  max-width: 180px;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.col-raw {
  color: #fbbf24;
  font-weight: bold;
  text-align: right;
}

.col-val {
  color: #38bdf8;
  font-weight: bold;
  text-align: right;
}

.col-unit {
  color: #9ca3af;
  width: 50px;
  text-align: center;
}

.empty-text {
  text-align: center;
  padding: 40px;
  color: #4b5563;
}

.chart-container {
  flex: 1;
  position: relative;
  width: 100%;
  min-height: 0;
}

.log-list {
  flex: 1;
  overflow-y: auto;
  padding: 8px;
  font-family: 'Consolas', monospace;
  font-size: 11px;
}

.log-entry {
  margin-bottom: 4px;
  display: flex;
  gap: 8px;
}

.log-entry .time {
  color: #4b5563;
  flex-shrink: 0;
}

.log-entry .msg {
  color: #9ca3af;
}

.log-entry.error .msg {
  color: #ef4444;
}

.log-entry.info .msg {
  color: #9ca3af;
}

.log-modal-mask {
  position: fixed;
  inset: 0;
  z-index: 50;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 28px;
  background: rgba(2, 6, 23, 0.62);
}

.log-modal {
  width: min(720px, 92vw);
  height: min(560px, 82vh);
  box-shadow: 0 24px 70px rgba(0, 0, 0, 0.45);
}

.btn-close-log {
  color: #dbeafe;
  background: #1e3a8a;
  border: 1px solid #2563eb;
}

.empty-log {
  padding: 46px 12px;
  color: #64748b;
  text-align: center;
}

.export-modal-mask {
  position: fixed;
  inset: 0;
  z-index: 60;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 24px;
  background: rgba(2, 6, 23, 0.72);
}

.export-modal {
  width: min(1040px, 94vw);
  height: min(690px, 86vh);
  display: flex;
  flex-direction: column;
  overflow: hidden;
  background: #111827;
  border: 1px solid #334155;
  border-radius: 6px;
  box-shadow: 0 28px 80px rgba(0, 0, 0, 0.5);
}

.export-modal-header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  padding: 16px 18px 13px;
  border-bottom: 1px solid #263244;
  background: #161e2e;
}

.export-modal-header h2 {
  margin: 0;
  color: #e2e8f0;
  font-size: 16px;
}

.export-modal-header p {
  margin: 6px 0 0;
  color: #94a3b8;
  font: 12px 'Consolas', monospace;
}

.export-close-button {
  width: 28px;
  height: 28px;
  border: 1px solid #475569;
  border-radius: 4px;
  color: #cbd5e1;
  background: #1e293b;
  font-size: 20px;
  line-height: 22px;
  cursor: pointer;
}

.export-time-range {
  display: flex;
  align-items: end;
  gap: 12px;
  padding: 13px 18px;
  border-bottom: 1px solid #263244;
  background: #0f1724;
}

.export-time-range label {
  display: flex;
  flex-direction: column;
  gap: 5px;
  color: #94a3b8;
  font-size: 11px;
}

.export-time-range input {
  height: 32px;
  padding: 0 8px;
  border: 1px solid #475569;
  border-radius: 4px;
  color: #e2e8f0;
  background: #0b0e14;
  outline: none;
}

.export-time-range input:focus {
  border-color: #38bdf8;
}

.export-time-separator {
  height: 32px;
  display: flex;
  align-items: center;
  color: #64748b;
  font-size: 12px;
}

.export-selection-summary {
  margin-left: auto;
  height: 32px;
  display: flex;
  align-items: center;
  color: #7dd3fc;
  font: 12px 'Consolas', monospace;
}

.export-selector {
  flex: 1;
  min-height: 0;
  display: grid;
  grid-template-columns: 285px minmax(0, 1fr);
}

.export-system-list {
  overflow-y: auto;
  padding: 10px;
  border-right: 1px solid #263244;
  background: #0f1724;
}

.export-pane-title {
  display: flex;
  align-items: center;
  justify-content: space-between;
  min-height: 26px;
  margin-bottom: 7px;
  color: #94a3b8;
  font-size: 11px;
  font-weight: bold;
}

.export-system-item {
  width: 100%;
  min-height: 42px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin-bottom: 5px;
  padding: 8px 10px;
  border: 1px solid transparent;
  border-radius: 4px;
  color: #cbd5e1;
  background: transparent;
  text-align: left;
  cursor: pointer;
}

.export-system-item:hover,
.export-system-item.active {
  border-color: #334155;
  background: #1e293b;
}

.export-system-item.selected {
  border-color: #2563eb;
  background: rgba(30, 64, 175, 0.25);
}

.export-system-item:disabled {
  opacity: 0.45;
  cursor: not-allowed;
}

.export-system-main {
  min-width: 0;
  display: flex;
  align-items: center;
  gap: 9px;
  overflow: hidden;
  white-space: nowrap;
  text-overflow: ellipsis;
}

.export-system-icon {
  font-size: 15px;
}

.export-system-count {
  flex-shrink: 0;
  color: #7dd3fc;
  font: 11px 'Consolas', monospace;
}

.export-param-list {
  min-width: 0;
  display: flex;
  flex-direction: column;
  padding: 10px 14px 14px;
}

.export-param-title {
  padding: 0 4px;
  border-bottom: 1px solid #263244;
}

.export-param-title span:last-child {
  color: #64748b;
  font-weight: normal;
}

.export-param-options {
  flex: 1;
  overflow-y: auto;
}

.export-param-option {
  min-height: 43px;
  display: grid;
  grid-template-columns: 24px 130px minmax(120px, 1fr) 80px;
  align-items: center;
  gap: 8px;
  padding: 0 7px;
  border-bottom: 1px solid #1f2937;
  color: #cbd5e1;
  cursor: pointer;
}

.export-param-option:hover {
  background: #172033;
}

.export-param-option input {
  width: 14px;
  height: 14px;
  accent-color: #38bdf8;
}

.export-param-code {
  color: #93c5fd;
  font: 12px 'Consolas', monospace;
}

.export-param-name {
  min-width: 0;
  overflow: hidden;
  white-space: nowrap;
  text-overflow: ellipsis;
  color: #e2e8f0;
  font-size: 12px;
}

.export-param-unit {
  color: #94a3b8;
  font: 11px 'Consolas', monospace;
  text-align: right;
}

.export-empty {
  flex: 1;
  display: flex;
  align-items: center;
  justify-content: center;
  color: #64748b;
  font-size: 12px;
}

.export-modal-footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 12px 18px;
  border-top: 1px solid #263244;
  background: #161e2e;
}

.export-footer-actions {
  display: flex;
  gap: 8px;
}

.export-confirm-button {
  height: 31px;
}

@media (max-width: 1200px) {
  .param-panel {
    width: 520px;
  }
}

@media (max-width: 980px) {
  .dashboard-container {
    overflow: auto;
  }

  .header,
  .status-bar {
    flex-wrap: wrap;
  }

  .main-layout {
    flex: 0 0 auto;
    flex-direction: column;
    overflow: visible;
  }

  .sidebar {
    width: 100%;
    border-right: 0;
  }

  .system-list {
    display: flex;
    gap: 6px;
    overflow-x: auto;
  }

  .sys-item {
    width: auto;
    min-width: 132px;
    flex: none;
  }

  .telemetry-model {
    width: min(100%, 330px);
  }

  .monitor-grid {
    flex-direction: column;
  }

  .param-panel {
    width: 100%;
    height: 345px;
    flex: none;
  }

  .chart-panel {
    min-height: 360px;
  }

  .export-selector {
    grid-template-columns: 225px minmax(0, 1fr);
  }
}

@media (max-width: 680px) {
  .kpi-row {
    display: grid;
    grid-template-columns: repeat(2, minmax(0, 1fr));
    gap: 8px;
  }

  .export-modal-mask {
    padding: 10px;
  }

  .export-modal {
    width: 100%;
    height: 92vh;
  }

  .export-time-range {
    align-items: stretch;
    flex-wrap: wrap;
  }

  .export-time-range label {
    flex: 1 1 190px;
  }

  .export-selection-summary {
    width: 100%;
    margin-left: 0;
  }

  .export-selector {
    grid-template-columns: 145px minmax(0, 1fr);
  }

  .export-system-list {
    padding: 7px;
  }

  .export-system-item {
    padding: 7px;
  }

  .export-system-main {
    gap: 5px;
  }

  .export-param-list {
    padding: 8px;
  }

  .export-param-option {
    grid-template-columns: 22px minmax(0, 1fr) 42px;
  }

  .export-param-code {
    display: none;
  }
}

.history-slider-panel {
  flex-shrink: 0;
  padding: 10px 12px 12px;
  border-top: 1px solid #1f2937;
  background: #0f1724;
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.history-slider-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  color: #9ca3af;
  font-size: 11px;
}

.history-slider-time {
  color: #38bdf8;
  font-family: 'Consolas', monospace;
}

.history-slider-controls {
  display: flex;
  align-items: center;
  gap: 12px;
}

.history-slider {
  flex: 1;
  accent-color: #2563eb;
}

.btn-latest {
  height: 28px;
  padding: 0 12px;
  border: 1px solid #2563eb;
  border-radius: 4px;
  color: #bfdbfe;
  background: rgba(37, 99, 235, 0.18);
  cursor: pointer;
}

.btn-latest:hover {
  background: rgba(37, 99, 235, 0.3);
}

.custom-config {
  flex-shrink: 0;
  padding: 10px 12px;
  border-bottom: 1px solid #1f2937;
  background: #0b1220;
}

.custom-config-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 8px;
  font-size: 12px;
  color: #cbd5e1;
}

.custom-config-head span {
  color: #38bdf8;
  font-family: 'Consolas', monospace;
}

.custom-group-toolbar {
  display: grid;
  grid-template-columns: minmax(160px, 1fr) minmax(170px, 1fr) auto auto auto;
  gap: 8px;
  margin-bottom: 8px;
}

.custom-group-toolbar input,
.custom-group-toolbar select {
  min-width: 0;
  height: 30px;
  padding: 0 9px;
  border: 1px solid #334155;
  border-radius: 4px;
  background: #020617;
  color: #e5e7eb;
  outline: none;
}

.custom-group-toolbar button {
  height: 30px;
  padding: 0 10px;
  border: 1px solid #2563eb;
  border-radius: 4px;
  background: rgba(37, 99, 235, 0.18);
  color: #bfdbfe;
  cursor: pointer;
}

.custom-group-toolbar button:disabled {
  opacity: 0.45;
  cursor: not-allowed;
}

.custom-search {
  width: 100%;
  height: 30px;
  padding: 0 10px;
  margin-bottom: 8px;
  border: 1px solid #334155;
  border-radius: 4px;
  background: #020617;
  color: #e5e7eb;
  outline: none;
}

.custom-options {
  max-height: 150px;
  overflow: auto;
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(230px, 1fr));
  gap: 6px;
}

.custom-option {
  min-width: 0;
  padding: 7px 8px;
  border: 1px solid #1f2937;
  border-radius: 4px;
  background: #111827;
  display: flex;
  align-items: center;
  gap: 8px;
}

.custom-option input {
  cursor: pointer;
}

.custom-option-main {
  min-width: 0;
  flex: 1;
  display: flex;
  flex-direction: column;
  gap: 2px;
  font-size: 12px;
  color: #e5e7eb;
}

.custom-option-main em {
  overflow: hidden;
  white-space: nowrap;
  text-overflow: ellipsis;
  font-style: normal;
  color: #94a3b8;
}

.custom-option small {
  color: #38bdf8;
  font-family: 'Consolas', monospace;
}

@media (max-width: 980px) {
  .custom-group-toolbar {
    grid-template-columns: 1fr 1fr;
  }
}

.analysis-panel {
  flex: 1;
  min-height: 0;
  overflow: auto;
  padding: 16px 20px 24px;
  display: flex;
  flex-direction: column;
  gap: 14px;
  background: #081322;
}
.analysis-toolbar {
  display: flex;
  flex-wrap: nowrap;
  justify-content: space-between;
  align-items: center;
  gap: 10px;
  padding: 9px 12px;
  border-radius: 10px;
  background: rgba(15, 31, 50, 0.9);
  border: 1px solid rgba(56, 189, 248, 0.25);
  overflow-x: auto;
  scrollbar-width: thin;
}
.analysis-chips {
  display: flex;
  flex-wrap: nowrap;
  align-items: center;
  gap: 6px;
  flex: none;
  color: #bae6fd;
  font-size: 13px;
  white-space: nowrap;
}
.analysis-label { flex: none; }
.analysis-chips button,
.analysis-actions button {
  white-space: nowrap;
  flex: none;
  padding: 5px 10px;
  font-size: 12.5px;
}
.analysis-actions {
  display: flex;
  flex-wrap: nowrap;
  align-items: center;
  gap: 6px;
  flex: none;
}
.analysis-error {
  margin: 0;
  padding: 10px 14px;
  border-radius: 8px;
  background: rgba(239, 68, 68, 0.16);
  border: 1px solid rgba(248, 113, 113, 0.45);
  color: #fecaca;
}
.analysis-summary-bar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 16px;
  padding: 14px 18px;
  border-radius: 10px;
  background: linear-gradient(135deg, rgba(14, 116, 144, 0.22), rgba(15, 28, 46, 0.94));
  border: 1px solid rgba(56, 189, 248, 0.35);
}
.summary-score {
  min-width: 118px;
  padding: 10px 14px;
  border-radius: 10px;
  text-align: center;
  background: rgba(16, 185, 129, 0.18);
  border: 1px solid rgba(52, 211, 153, 0.5);
  color: #6ee7b7;
}
.summary-score.注意 {
  background: rgba(245, 158, 11, 0.2);
  border-color: rgba(251, 191, 36, 0.55);
  color: #fcd34d;
}
.summary-score.告警 {
  background: rgba(239, 68, 68, 0.2);
  border-color: rgba(248, 113, 113, 0.6);
  color: #fca5a5;
}
.summary-score span { display: block; font-size: 12px; opacity: 0.9; }
.summary-score strong { display: block; font-size: 28px; line-height: 1.15; margin: 2px 0; }
.summary-score em { font-style: normal; font-size: 12.5px; font-weight: 600; }
.summary-text { flex: 1; min-width: 240px; }
.summary-text h4 { margin: 0 0 6px; font-size: 16px; color: #f0f9ff; }
.summary-text p { margin: 0; font-size: 14px; color: #cbd5e1; line-height: 1.55; }
.ai-diag-card {
  padding: 14px 16px;
  border-radius: 10px;
  background: rgba(14, 42, 68, 0.72);
  border: 1px solid rgba(56, 189, 248, 0.48);
  color: #e2f1fc;
}
.ai-diag-head { display: flex; justify-content: space-between; align-items: center; margin-bottom: 8px; }
.ai-diag-card p { margin: 0 0 8px; font-size: 14px; color: #bae6fd; }
.ai-diag-card ul { margin: 4px 0; padding-left: 20px; font-size: 13.5px; line-height: 1.6; }
.analysis-table-wrap {
  overflow: auto;
  border-radius: 10px;
  border: 1px solid rgba(51, 65, 85, 0.75);
  background: rgba(12, 24, 40, 0.94);
}
.dep-role-tag {
  display: inline-block;
  padding: 2px 8px;
  border-radius: 999px;
  font-size: 12px;
  background: rgba(56, 189, 248, 0.16);
  color: #bae6fd;
  white-space: nowrap;
}
.dep-role-tag.is-main {
  background: rgba(14, 165, 233, 0.34);
  border: 1px solid rgba(56, 189, 248, 0.6);
  color: #f0f9ff;
  font-weight: 600;
}
.judge-pill {
  display: inline-block;
  padding: 3px 9px;
  border-radius: 999px;
  font-size: 12px;
  font-weight: 600;
  white-space: nowrap;
}
.judge-pill.正常 { background: rgba(16, 185, 129, 0.2); color: #6ee7b7; }
.judge-pill.注意 { background: rgba(245, 158, 11, 0.22); color: #fcd34d; }
.judge-pill.告警 { background: rgba(239, 68, 68, 0.24); color: #fca5a5; }
.judge-detail { font-size: 13px; line-height: 1.5; color: #dbeafe; }
.judge-detail small { display: block; margin-top: 3px; color: #93c5fd; }

</style>
