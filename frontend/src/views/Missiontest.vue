<template>
  <div class="mission-dashboard">
    <header class="mission-masthead">
      <div class="masthead-context">
        <RouterLink data-action="quiet" to="/home" class="masthead-home">← 首页</RouterLink>
        <div class="masthead-satellite" :title="(resolvedSceneName ? `场景 ${resolvedSceneName}（${allSatellitesList.length}星） · ` : '') + `当前卫星 ${selectedSatelliteName || '未选择'}`">
          <span v-if="resolvedScenes.length > 1">并行场景 <strong>{{ resolvedScenes.length }} 个</strong>（{{ allSatellitesList.length }}星）</span>
          <span v-else-if="resolvedSceneName">场景 <strong>{{ resolvedSceneName }}</strong>（{{ allSatellitesList.length }}星）</span>
          <span>当前卫星 <strong>{{ selectedSatelliteName || '未选择' }}</strong></span>
        </div>
      </div>
      <div class="masthead-title">
        <h1>卫星数字孪生测控系统</h1>
        <p>视景展示</p>
      </div>
      <div class="masthead-link" :class="{ connected: localSelected ? localDatabase : wsConnected, failed: localSelected ? localError : bucketSyncError }" :title="wsConnectionStatus">
        <span class="link-light" aria-hidden="true"></span>
        <span>{{ localSelected ? '本地数据库' : '遥测链路' }}</span>
        <strong>{{ localSelected ? (localError ? '读取失败' : localDatabase ? '已连接' : '等待数据') : wsConnected ? '已连接' : bucketSyncing ? '连接中' : bucketSyncError ? '连接失败' : '未连接' }}</strong>
      </div>
    </header>

    <div v-if="modelLoadNotice" class="model-load-notice" role="status">{{ modelLoadNotice }}</div>
    <main class="mission-deck">
      <aside class="mission-rail mission-left" :class="{ 'hidden-ui': !ui1Visible }" aria-label="卫星管理与数据监测">
        <!-- 左侧信息框 - UI1 -->
        <section class="mission-panel info-panel">
          <div class="mission-panel-title">
            <h3>卫星管理</h3>
            <span class="mission-badge">{{ allSatellitesList.length }} 颗</span>
          </div>
          <div class="info-content">
            <!-- 动态从API获取的卫星列表 -->
            <div
              v-for="satellite in allSatellitesList"
              :key="satellite.id"
              class="satellite-row"
              :class="{ 'selected': selectedSatellite === satellite.id }"
              @click="selectSatellite(satellite.id)"
            >
              <input
                type="checkbox"
                v-model="satellite.visible"
                :aria-label="'显示 ' + satellite.satelliteName"
                :title="getBucketBySatelliteId(satellite.id) ? '显示模型并订阅遥测' : '显示模型'"
                @change="toggleSatellite(satellite)"
                class="satellite-toggle"
                @click.stop
              >
              <button class="satellite-pick" type="button" :aria-pressed="selectedSatellite === satellite.id"
                @click.stop="selectSatellite(satellite.id)">
                <span class="satellite-time">{{ satellite.satelliteName }}</span>
                <span class="satellite-id">
                  <em v-if="resolvedScenes.length > 1 && satellite.sceneName" class="sat-scene-tag" :title="'所属场景：' + satellite.sceneName" style="font-style:normal;color:#67e8f9;margin-right:5px;font-size:11px">[{{ satellite.sceneName }}]</em>{{ satellite.displayCode || satellite.id }}
                </span>
              </button>
            </div>
            <p v-if="!allSatellitesList.length" class="mission-empty">暂无卫星数据</p>
          </div>
        </section>

        <!-- UI1左下角折线图 -->
        <section class="mission-panel ui1-chart-panel">
          <div class="mission-panel-title">
            <h3>数据吞吐量监测</h3>
            <div class="header-info">
              <span class="mission-badge">{{ localThroughput ? '条/s' : ui1ChartUnit }}</span>
              <span v-if="isReplaying" class="replay-badge">历史回放中</span>
            </div>
          </div>
          <div v-if="localDatabase" class="database-metrics">
            <div><span>瞬时写入速率</span><strong>{{ localBatchRateText }}</strong></div>
            <div><span>本批写入</span><strong>{{ localDatabase.batch.batchSamples }} 条 · {{ localDatabase.batch.durationMs.toFixed(2) }} ms</strong></div>
            <div><span>本次启动累计写入</span><strong>{{ localDatabase.batch.samples.toLocaleString() }} 条</strong></div>
            <div><span>单星索引读取</span><strong>{{ localDatabase.queryMs.toFixed(2) }} ms</strong></div>
            <div v-if="localDbStats"><span>库内总样本 / 体积</span><strong>{{ localDbStats.totalRows.toLocaleString() }} 条 · {{ (localDbStats.fileBytes / (1024 * 1024)).toFixed(1) }} MB</strong></div>
            <div class="bench-row">
              <button
                data-action="secondary"
                data-size="compact"
                type="button"
                class="bench-btn"
                :disabled="benchmarkRunning || !canRunBenchmark"
                :title="canRunBenchmark ? '写入 10,000 条遥测包并验证吞吐性能' : '观察人员为只读角色，无压测写入权限'"
                @click="runDbBenchmark"
              >
                {{ benchmarkRunning ? '压测写入中…' : canRunBenchmark ? '吞吐量压测 (10,000 条)' : '吞吐量压测（只读禁用）' }}
              </button>
              <button data-action="quiet" data-size="compact" type="button" class="bench-btn" @click="loadLocalDbStats">刷新统计</button>
            </div>
            <div v-if="benchmarkResult" class="bench-result">
              <div><span>压测批量写入</span><strong>{{ Math.round(benchmarkResult.writeRatePerSec).toLocaleString() }} 条/s · {{ benchmarkResult.throughputMBps.toFixed(1) }} MB/s</strong></div>
              <div><span>写入总耗时</span><strong>{{ benchmarkResult.writeSamples.toLocaleString() }} 条 / {{ benchmarkResult.writeMs.toFixed(0) }} ms（批 {{ benchmarkResult.batchSize }}）</strong></div>
              <div><span>索引读取解析</span><strong>{{ benchmarkResult.readSamples }} 条 / {{ benchmarkResult.readMs.toFixed(1) }} ms</strong></div>
            </div>
            <p v-if="benchmarkError" class="bench-error">{{ benchmarkError }}</p>
            <p>嵌入时序库 (JDBC Batch) → Spring Boot 增量接口 → Vue / ECharts</p>
          </div>
          <div class="ui1-chart-wrapper">
            <div class="ui1-satellite-chart">
              <div ref="ui1Chart" class="ui1-chart-canvas"></div>
            </div>
            <span v-if="!ui1ChartDataPoints.some(Number.isFinite)" class="mission-chart-empty">等待遥测数据</span>
          </div>
          <div class="replay-controls" v-if="isReplaying || replayDataList.length > 0">
            <div class="replay-toolbar">
              <button data-action="primary" type="button" @click="toggleReplayPlayback" class="replay-play-btn" :disabled="replayDataList.length === 0">
                {{ replayPaused ? '▶ 继续播放' : '⏸ 暂停' }}
              </button>
              <button data-action="danger" type="button" @click="stopReplay" class="replay-stop-btn">退出回放</button>
              <label class="replay-speed-label">
                倍速
                <select v-model.number="replaySpeed" @change="handleReplaySpeedChange" class="replay-speed-select">
                  <option :value="0.25">0.25×</option>
                  <option :value="0.5">0.5×</option>
                  <option :value="1">1×</option>
                  <option :value="2">2×</option>
                  <option :value="4">4×</option>
                  <option :value="8">8×</option>
                  <option :value="16">16×</option>
                  <option :value="32">32×</option>
                  <option :value="50">50×</option>
                  <option :value="64">64×</option>
                  <option :value="100">100×</option>
                  <option :value="150">150×</option>
                  <option :value="200">200×</option>
                  <option :value="250">250×</option>
                </select>
              </label>
              <label class="replay-speed-label">
                跳点
                <select v-model.number="skipModeMultiplier" @change="handleSkipMultiplierChange" class="replay-speed-select" style="width:60px">
                  <option :value="1">×1</option>
                  <option :value="2">×2</option>
                  <option :value="3">×3</option>
                  <option :value="5">×5</option>
                  <option :value="10">×10</option>
                  <option :value="20">×20</option>
                  <option :value="50">×50</option>
                  <option :value="100">×100</option>
                </select>
              </label>
              <span class="replay-info">{{ replayDataList.length ? replayIndex + 1 : 0 }} / {{ replayDataList.length }}</span>
              <button data-action="secondary" type="button" @click="toggleReplayPerf" class="replay-perf-btn"
                :class="{ active: replayPerfEnabled }"
                :title="replayPerfEnabled ? '性能测试已开启，退出回放时将输出报告' : '开启性能测试（记录每帧耗时）'">
                {{ replayPerfEnabled ? '性能测试已开' : '性能测试' }}
              </button>
            </div>
            <div class="replay-timeline-row">
              <input
                class="replay-timeline-slider"
                type="range"
                :min="0"
                :max="Math.max(replayDataList.length - 1, 0)"
                :value="replayIndex"
                :disabled="replayDataList.length === 0"
                @input="handleReplaySliderInput"
              />
              <div class="replay-timeline-times">
                <span>{{ replayStartTime }}</span>
                <span class="replay-time-current">{{ currentReplayTime || '-' }}</span>
                <span>{{ replayEndTime }}</span>
              </div>
            </div>
          </div>
        </section>
      </aside>

      <aside class="mission-rail mission-right" :class="{ 'hidden-ui': !ui1Visible }" aria-label="卫星详情与定轨状态">
        <!-- 右上角卫星信息框 - UI1 -->
        <section class="mission-panel top-right-panel">
          <div class="mission-panel-title"><h3>卫星概览</h3></div>
          <div class="panel-content">
            <div class="image-container overview-3d-stage">
              <SatelliteModelViewport
                v-if="overviewSatelliteModel && !modelDialogOpen"
                :key="overviewSatelliteModel.file"
                :model="overviewSatelliteModel"
                :attitude="overviewAttitude"
                :cutaway-prop="overviewCutaway"
                :thrusters-prop="overviewThrusters"
                :arm-pose-prop="overviewArmPose"
                compact
                auto-rotate-default
              />
              <img
                v-else
                :src="selectedSatelliteImage"
                :alt="selectedSatelliteName ? selectedSatelliteName + '示意图' : '卫星示意图'"
                class="satellite-image"
              />
            </div>
            <div class="satellite-name">
              <strong>{{ selectedSatelliteName || '未选择卫星' }}</strong>
              <span v-if="selectedSatellite" class="satellite-id">{{ selectedSatellite }}</span>
              <small v-if="selectedSceneSatellite?.satelliteModel">{{ selectedSceneSatellite.satelliteModel.name }}</small>
          <small v-if="selectedSceneSatellite?.satelliteType">{{ satelliteTypes[selectedSceneSatellite.satelliteType] }}</small>
          <p v-if="selectedSceneSatellite?.description" class="satellite-description">{{ selectedSceneSatellite.description }}</p>
            </div>
          </div>
        </section>

        <!-- 右侧详细信息框 - UI1 -->
        <section class="mission-panel detail-panel">
          <div class="mission-panel-title">
            <h3>卫星详情</h3>
          </div>
          <div class="detail-content">
            <div
              v-for="paramCode in dynamicParamCodes"
              :key="paramCode"
              class="detail-row"
            >
              <span class="detail-label">{{ getParamDisplayName(paramCode) }}</span>
              <span class="detail-value">{{ getValueWithUnit(paramCode) }}</span>
            </div>
          </div>
        </section>

        <!-- GNSS定轨状态 - UI1 -->
        <section class="mission-panel position-panel">
          <div class="mission-panel-title">
            <h3>GNSS定轨状态</h3>
          </div>
          <div class="detail-content">
            <div
              v-for="paramCode in gnssOrbitParamCodes"
              :key="paramCode"
              class="detail-row"
            >
              <span class="detail-label">{{ getParamDisplayName(paramCode) }}</span>
              <span class="detail-value">{{ getValueWithUnit(paramCode) }}</span>
            </div>
            <div v-for="[label, value] in [['经度', positionInfo.lonStr], ['纬度', positionInfo.latStr], ['离地高度', positionInfo.heightStr]]"
              :key="label" class="detail-row">
              <span class="detail-label">{{ label }}</span><span class="detail-value">{{ value }}</span>
            </div>
            <div class="detail-row motion-status-row">
              <span class="detail-label">运动状态</span>
              <span class="detail-value" :class="getMotionStatusClass(selectedSatellite)">
                {{ getMovementStatusText(selectedSatellite) }}
              </span>
            </div>
          </div>
        </section>
      </aside>

      <!-- UI2 - 包含折线图、温度表盘、遥测数据、推进系统和姿态信息 -->
      <div class="ui2-container" :class="{ 'hidden-ui': !ui2Visible }">
        <!-- 左侧图表面板和温度表盘容器 -->
        <aside class="left-container mission-rail mission-left" aria-label="遥测图表">
          <!-- 左上角折线图 -->
          <div class="chart-panel mission-panel">
            <div class="chart-header mission-panel-title">
              <h3>数据库参数实时监测</h3>
              <div class="chart-controls">
                <div class="data-source-info">
                  {{ getSatelliteNameForView(currentViewSatellite) }}
                </div>
              </div>
            </div>

            <div class="chart-wrapper">
              <div id="satellite-chart" class="satellite-chart"></div>
            </div>

            <div class="chart-footer">
              <div class="chart-stats">
                <div class="stat-item">
                  <div class="stat-label">
                    <span class="stat-dot param1-dot"></span>
                    {{ getParamDisplayName(paramConfig?.lineChart?.param1) }}
                  </div>
                  <div class="stat-value">{{ getDisplayTelemetryValue(paramConfig?.lineChart?.param1) }}</div>
                </div>
                <div class="stat-item">
                  <div class="stat-label">
                    <span class="stat-dot param2-dot"></span>
                    {{ getParamDisplayName(paramConfig?.lineChart?.param2) }}
                  </div>
                  <div class="stat-value">{{ getDisplayTelemetryValue(paramConfig?.lineChart?.param2) }}</div>
                </div>
              </div>
            </div>
          </div>

          <!-- 温度表盘 -->
          <div class="temperature-gauges mission-panel">
            <div class="mission-panel-title">
              <h3>实时温度监测</h3>
            </div>
            <div class="gauges-container">
              <!-- 温度表盘1 -->
              <div class="gauge-item">
                <div class="gauge-label">{{ getParamDisplayName(paramConfig?.temperatureGauges?.gauge1) }}</div>
                <div class="gauge-value">{{ getValueWithUnit(paramConfig?.temperatureGauges?.gauge1) }}</div>
                <div class="gauge-circle">
                  <svg viewBox="0 0 36 36" class="gauge-svg">
                    <path
                      d="M18 2.0845 a 15.9155 15.9155 0 0 1 0 31.831 a 15.9155 15.9155 0 0 1 0 -31.831"
                      fill="none"
                      stroke="rgba(255,255,255,0.1)"
                      stroke-width="3"
                    />
                    <path
                      d="M18 2.0845 a 15.9155 15.9155 0 0 1 0 31.831 a 15.9155 15.9155 0 0 1 0 -31.831"
                      fill="none"
                      :stroke="getParamColor(paramConfig?.temperatureGauges?.gauge1)"
                      stroke-width="3"
                      :stroke-dasharray="getParamDasharray(paramConfig?.temperatureGauges?.gauge1)"
                      stroke-linecap="round"
                    />
                  </svg>
                  <div class="gauge-range">
                    <span>0</span>
                    <span>100</span>
                  </div>
                </div>
              </div>

              <!-- 温度表盘2 -->
              <div class="gauge-item">
                <div class="gauge-label">{{ getParamDisplayName(paramConfig?.temperatureGauges?.gauge2) }}</div>
                <div class="gauge-value">{{ getValueWithUnit(paramConfig?.temperatureGauges?.gauge2) }}</div>
                <div class="gauge-circle">
                  <svg viewBox="0 0 36 36" class="gauge-svg">
                    <path
                      d="M18 2.0845 a 15.9155 15.9155 0 0 1 0 31.831 a 15.9155 15.9155 0 0 1 0 -31.831"
                      fill="none"
                      stroke="rgba(255,255,255,0.1)"
                      stroke-width="3"
                    />
                    <path
                      d="M18 2.0845 a 15.9155 15.9155 0 0 1 0 31.831 a 15.9155 15.9155 0 0 1 0 -31.831"
                      fill="none"
                      :stroke="getParamColor(paramConfig?.temperatureGauges?.gauge2)"
                      stroke-width="3"
                      :stroke-dasharray="getParamDasharray(paramConfig?.temperatureGauges?.gauge2)"
                      stroke-linecap="round"
                    />
                  </svg>
                  <div class="gauge-range">
                    <span>0</span>
                    <span>100</span>
                  </div>
                </div>
              </div>

              <!-- 温度表盘3 -->
              <div class="gauge-item">
                <div class="gauge-label">{{ getParamDisplayName(paramConfig?.temperatureGauges?.gauge3) }}</div>
                <div class="gauge-value">{{ getValueWithUnit(paramConfig?.temperatureGauges?.gauge3) }}</div>
                <div class="gauge-circle">
                  <svg viewBox="0 0 36 36" class="gauge-svg">
                    <path
                      d="M18 2.0845 a 15.9155 15.9155 0 0 1 0 31.831 a 15.9155 15.9155 0 0 1 0 -31.831"
                      fill="none"
                      stroke="rgba(255,255,255,0.1)"
                      stroke-width="3"
                    />
                    <path
                      d="M18 2.0845 a 15.9155 15.9155 0 0 1 0 31.831 a 15.9155 15.9155 0 0 1 0 -31.831"
                      fill="none"
                      :stroke="getParamColor(paramConfig?.temperatureGauges?.gauge3)"
                      stroke-width="3"
                      :stroke-dasharray="getParamDasharray(paramConfig?.temperatureGauges?.gauge3)"
                      stroke-linecap="round"
                    />
                  </svg>
                  <div class="gauge-range">
                    <span>0</span>
                    <span>100</span>
                  </div>
                </div>
              </div>
            </div>
          </div>
          <section class="mission-panel thermal-alerts" aria-label="温度报警">
            <div class="mission-panel-title">
              <h3>温度报警</h3>
              <span class="mission-badge" :class="{ 'thermal-limit': thermalAlerts.length }">{{ thermalAlerts.length ? thermalAlerts.length + ' 项越限' : thermalReadings.length === temperatureCodes.length ? '正常' : '等待温度数据' }}</span>
            </div>
            <div class="thermal-alert-list">
              <div v-for="sensor in thermalAlerts" :key="sensor.code">
                <span>{{ getParamDisplayName(sensor.code) }} · {{ sensor.value > sensor.max ? '高温' : '低温' }}</span>
                <strong>{{ sensor.value.toFixed(1) }} °C</strong>
              </div>
              <p v-if="!thermalAlerts.length">{{ thermalReadings.length ? '已收到测点均在阈值内' : '收到温度工程值后自动监测' }}</p>
              <small>报警阈值 {{ thermalBounds.min }}～{{ thermalBounds.max }} °C</small>
            </div>
          </section>
        </aside>

        <!-- 右侧容器 -->
        <aside class="right-container mission-rail mission-right" aria-label="遥测与姿态参数">
          <!-- 卫星视角选择面板 -->
          <div class="satellite-view-panel compact mission-panel">
            <div class="panel-header compact mission-panel-title">
              <h3>卫星视角</h3>
              <span class="view-badge">实时跟踪</span>
            </div>

            <div class="dropdown-container compact">
              <div class="dropdown-wrapper compact" :class="{ 'is-open': isDropdownOpen }">
                <div class="dropdown-selected compact" @click="toggleDropdown">
                  <span class="selected-text">{{ getSelectedSatelliteViewName() }}</span>
                  <span class="dropdown-arrow">▼</span>
                </div>
                <div class="dropdown-list" v-show="isDropdownOpen">
                  <div
                    v-for="satellite in availableSatellitesForView"
                    :key="satellite.id"
                    class="dropdown-item compact"
                    :class="{ 'selected': currentViewSatellite === satellite.id }"
                    @click="selectViewSatellite(satellite.id)"
                  >
                    <span class="satellite-name-text">{{ satellite.name }}</span>
                    <span class="satellite-id-text">{{ satellite.id }}</span>
                  </div>
                </div>
              </div>
            </div>

            <div class="params-info compact">
              <div
                v-for="paramCode in paramConfig?.satelliteViewPanel?.params"
                :key="paramCode"
                class="param-card compact"
                :class="{ 'loading': isParamLoading(paramCode) }"
              >
                <div class="param-row">
                  <span class="param-label-compact">{{ getParamDisplayName(paramCode) }}</span>
                  <span class="param-value-compact">{{ getDisplayTelemetryValue(paramCode) }}</span>
                </div>
                <div class="param-progress compact">
                  <div class="progress-bar-fill" :style="{ width: getParamPercentage(paramCode) + '%' }"></div>
                </div>
              </div>
            </div>

            <div class="panel-footer compact">
              <span class="update-badge">{{ isReplaying ? '历史回放' : '实时' }}</span>
              <span class="param-status" :class="{ 'updated': paramUpdateStatus }">
                {{ paramUpdateStatus ? '● 同步中' : '○ 等待' }}
              </span>
            </div>
          </div>

          <!-- 推进系统面板 -->
          <div class="propulsion-panel mission-panel">
            <div class="propulsion-header mission-panel-title">
              <h3>推进系统</h3>
            </div>

            <div class="propulsion-content">
              <div class="propellant-item">
                <div class="propellant-label">{{ getParamDisplayName(paramConfig?.propulsionSystem?.propellantCapacity) }}</div>
                <div class="propellant-value-wrapper">
                  <span class="propellant-value">{{ getValueWithUnit(paramConfig?.propulsionSystem?.propellantCapacity) }}</span>
                </div>
                <div class="propellant-progress">
                  <div class="progress-fill" :style="{ width: getParamPercentage(paramConfig?.propulsionSystem?.propellantCapacity) + '%' }"></div>
                </div>
              </div>

              <div class="pressure-group">
                <div class="pressure-title">推进剂压力</div>
                <div class="pressure-items">
                  <div
                    v-for="paramCode in paramConfig?.propulsionSystem?.pressure"
                    :key="paramCode"
                    class="pressure-item"
                  >
                    <span class="pressure-label">{{ getParamDisplayName(paramCode) }}</span>
                    <span class="pressure-value">{{ getValueWithUnit(paramCode) }}</span>
                  </div>
                </div>
              </div>

              <div class="propellant-item">
                <div class="propellant-label">{{ getParamDisplayName(paramConfig?.propulsionSystem?.propellantTemperature) }}</div>
                <div class="propellant-value-wrapper">
                  <span class="propellant-value">{{ getValueWithUnit(paramConfig?.propulsionSystem?.propellantTemperature) }}</span>
                </div>
                <div class="propellant-progress">
                  <div class="progress-fill" :style="{ width: getParamPercentage(paramConfig?.propulsionSystem?.propellantTemperature) + '%' }"></div>
                </div>
              </div>
            </div>
          </div>

          <!-- 姿态参数面板 -->
          <div class="attitude-panel mission-panel">
            <div class="attitude-header mission-panel-title">
              <h3>姿态参数</h3>
            </div>
            <div class="attitude-content">
              <div class="attitude-row">
                <span class="attitude-label">滚转角 (Roll)</span>
                <span class="attitude-value">{{ attitudeEulerAngles.roll }}</span>
              </div>
              <div class="attitude-row">
                <span class="attitude-label">俯仰角 (Pitch)</span>
                <span class="attitude-value">{{ attitudeEulerAngles.pitch }}</span>
              </div>
              <div class="attitude-row">
                <span class="attitude-label">偏航角 (Yaw)</span>
                <span class="attitude-value">{{ attitudeEulerAngles.yaw }}</span>
              </div>
            </div>
          </div>

          <!-- 轨道参数面板 -->
          <div class="orbit-params-panel mission-panel">
            <div class="orbit-params-header mission-panel-title">
              <h3>姿态角速度</h3>
              <span class="update-badge">{{ isReplaying ? '历史回放' : '实时更新' }}</span>
            </div>
            <div class="orbit-params-content">
              <div
                v-for="paramCode in paramConfig?.orbitParams?.params"
                :key="paramCode"
                class="orbit-param-card"
                :class="{ 'loading': isParamLoading(paramCode) }"
              >
                <div class="orbit-param-row">
                  <span class="orbit-param-label">{{ getParamDisplayName(paramCode) }}</span>
                  <span class="orbit-param-value">{{ getValueWithUnit(paramCode) }}</span>
                </div>
                <div class="orbit-param-progress">
                  <div class="orbit-progress-fill" :style="{ width: getParamPercentageForAngle(paramCode) + '%' }"></div>
                </div>
                <div class="orbit-param-range">
                  <span>0°</span>
                  <span>360°</span>
                </div>
              </div>
            </div>
            <div class="orbit-params-footer">
              <span class="param-status" :class="{ 'updated': paramUpdateStatus }">
                {{ paramUpdateStatus ? '● 数据同步中' : '○ 等待更新' }}
              </span>
            </div>
          </div>
        </aside>
      </div>

      <section class="cesium-main-view" aria-label="三维空间态势">
        <div class="mission-stage-label">
          <h2>空间态势</h2>
          <span>{{ ui1Visible ? '全局视图' : '卫星跟踪' }}</span>
        </div>
        <div id="cesium-viewer1" ref="cesiumViewer" class="cesium-viewer"></div>
      </section>

      <section class="mission-panel control-panel">
        <div class="mission-panel-title">
          <h3>视景控制</h3>
          <span class="mission-badge" :class="{ 'replay-badge': isReplaying }">{{ isReplaying ? '历史回放' : '实时模式' }}</span>
        </div>
        <div class="mission-actions">
          <button data-action="primary" type="button" @click="toggleUIAndView()" class="control-btn integrated-btn">{{ getIntegratedButtonText() }}</button>
          <button data-action="secondary" v-if="selectedSceneSatellite" type="button" class="control-btn" title="编辑 3D 模型、机械臂、内部透视与推进点火" @click="modelDialogOpen = true">{{ canEditModel ? '3D模型/操控' : '3D模型' }}</button>
          <button data-action="danger" v-if="overviewAnyThrusterFiring && canEditModel" type="button" class="control-btn" title="推进全通道熄火关机" @click="cutoffSelectedThrusters()">⏹ 熄火</button>
          <button data-action="secondary" type="button" class="control-btn" title="切换星间协同链路显示" @click="toggleCoopLinks()">{{ showCoopLinks ? '隐藏链路' : '显示链路' }}</button>
          <template v-if="ui1Visible">
            <button data-action="secondary" type="button" @click="toggleAllSatellites()" class="control-btn" :disabled="!allSatellitesList.length">{{ allVisible ? '隐藏所有' : '显示所有' }}</button>
            <button data-action="secondary" type="button" title="打开当前场景的独立三维视景窗口（支持星间互拍相机）" @click="openFloatView()" class="control-btn">独立视景</button>
            <button data-action="secondary" type="button" @click="openRendezvousDemo()" class="control-btn" title="打开独立的固定双星（追赶星·目标星）C-W 轨道偏移与点火修正演练">双星演练</button>
            <button data-action="secondary" type="button" @click="showHistoryDialog = true" class="control-btn">历史回放</button>
          </template>
        </div>
        <div class="mission-status-strip">
          <div>
            <span>运动状态</span>
            <strong :class="selectedSatellite ? getMotionStatusClass(selectedSatellite) : ''">
              {{ selectedSatellite ? getMovementStatusText(selectedSatellite) : '未选择卫星' }}
            </strong>
          </div>
          <div :title="subscribedBuckets.join(', ')">
            <span>遥测订阅</span>
            <strong>{{ subscribedBuckets.length }} 路</strong>
          </div>
          <div>
            <span>{{ movementNotices.length ? '最新动态' : '运动数据来源' }}</span>
            <strong v-if="movementNotices.length" :title="movementNotices[0].text">
              <time>{{ movementNotices[0].time }}</time> {{ movementNotices[0].text }}
            </strong>
            <strong v-else>{{ isReplaying ? '历史遥测' : localSelected ? '本地数据库 · 仿真遥测' : '实时遥测' }}</strong>
          </div>
        </div>
      </section>
    </main>

    <SatelliteModelDialog
      v-if="modelDialogOpen && selectedSceneSatellite"
      :key="selectedSceneSatellite.id" :title="selectedSatelliteName" :model="selectedSceneSatellite.satelliteModel"
      :baseline="selectedSceneSatellite.defaultSatelliteModel" :editable="canEditModel"
      @apply="applyDisplayModel" @reset="applyDisplayModel()" @close="modelDialogOpen = false"
    />

    <!-- 历史查询弹窗 -->
    <div class="history-dialog" v-if="showHistoryDialog" @click.self="closeHistoryDialog">
      <div class="history-dialog-content">
        <div class="history-dialog-header">
          <h3>历史数据回放</h3>
          <button data-action="quiet" data-size="icon" type="button" class="close-btn" aria-label="关闭历史回放" @click="closeHistoryDialog">×</button>
        </div>

        <div class="history-dialog-body">
          <!-- 快捷时间选择 -->
          <div class="quick-time-section">
            <label>快捷选择：</label>
            <div class="quick-time-buttons">
              <button data-action="secondary" data-size="compact" type="button" @click="setQuickTime(1)" class="quick-time-btn">最近1小时</button>
              <button data-action="secondary" data-size="compact" type="button" @click="setQuickTime(6)" class="quick-time-btn">最近6小时</button>
              <button data-action="secondary" data-size="compact" type="button" @click="setQuickTime(12)" class="quick-time-btn">最近12小时</button>
              <button data-action="secondary" data-size="compact" type="button" @click="setQuickTime(24)" class="quick-time-btn">最近24小时</button>
              <button data-action="secondary" data-size="compact" type="button" @click="setQuickTime(72)" class="quick-time-btn">最近3天</button>
              <button data-action="secondary" data-size="compact" type="button" @click="setQuickTime(168)" class="quick-time-btn">最近7天</button>
            </div>
          </div>

          <!-- 时间范围选择 -->
          <div class="query-time-range">
            <div class="time-input-group">
              <label>开始时间：</label>
              <div class="datetime-inputs">
                <input type="date" v-model="historyQueryForm.startDate" class="date-input" />
                <input type="time" v-model="historyQueryForm.startTime" class="time-input" step="1" />
              </div>
            </div>
            <div class="time-input-group">
              <label>结束时间：</label>
              <div class="datetime-inputs">
                <input type="date" v-model="historyQueryForm.endDate" class="date-input" />
                <input type="time" v-model="historyQueryForm.endTime" class="time-input" step="1" />
              </div>
            </div>
          </div>

          <!-- 查询范围 -->
          <div class="history-query-scope">
            <label class="scope-checkbox">
              <input type="checkbox" v-model="historyQueryAllVisibleSatellites" />
              <span>回放全部已勾选卫星</span>
            </label>
            <span class="scope-tip">
              {{ historyQueryAllVisibleSatellites
                ? '将查询页面中已勾选且配置了 bucket 的全部卫星'
                : `当前仅查询：${selectedSatellite || '请先选择卫星'}` }}
            </span>
          </div>

          <!-- 查询按钮 -->
          <div class="query-buttons">
            <button data-action="primary" type="button" @click="executeHistoryQuery" :disabled="historyQueryLoading" class="query-btn">
              {{ historyQueryLoading ? '查询中...' : '查询并开始回放' }}
            </button>
            <button data-action="secondary" type="button" @click="resetHistoryQuery" class="reset-btn">重置</button>
          </div>

          <!-- 查询结果预览 -->
          <div class="query-result" v-if="historyQueryResult.length > 0">
            <div class="result-header">
              <h4>查询结果 (共 {{ historyQueryResult.length }} 个数据包)</h4>
              <span class="result-note">查询完成后可使用时间滑动条定位，并支持倍速播放</span>
            </div>
            <div class="result-preview">
              <div class="preview-stats">
                <span>时间范围: {{ formatShortTime(historyQueryResult[0]?._TIME || historyQueryResult[0]?.time) }} ~ {{ formatShortTime(historyQueryResult[historyQueryResult.length-1]?._TIME || historyQueryResult[historyQueryResult.length-1]?.time) }}</span>
                <span class="apid-summary">APID: {{ formatHistoryApidStats() }}</span>
              </div>
              <div class="preview-table-wrapper">
                <table class="preview-table">
                  <thead>
                    <tr>
                      <th>序号</th>
                      <th>时间</th>
                      <th>卫星 Bucket</th>
                      <th>APID</th>
                      <th>参数数量</th>
                    </tr>
                  </thead>
                  <tbody>
                    <tr v-for="(item, index) in historyQueryResult.slice(0, 30)" :key="`${item.Satellite || 'sat'}-${item._TIME || item.time}-${index}`">
                      <td>{{ index + 1 }}</td>
                      <td>{{ formatShortTime(item._TIME || item.time) }}</td>
                      <td>{{ item.Satellite || '-' }}</td>
                      <td>{{ item._APID || '-' }}</td>
                      <td>{{ Object.keys(item._PARAMS || {}).length }}个</td>
                    </tr>
                    <tr v-if="historyQueryResult.length > 30">
                      <td colspan="5" class="more-row">... 共 {{ historyQueryResult.length }} 个数据包，将在回放中依次处理</td>
                    </tr>
                  </tbody>
                </table>
              </div>
            </div>
          </div>
          <div class="query-result-empty" v-else-if="historyQueryExecuted && !historyQueryLoading">
            <p>暂无查询结果，请选择时间范围后查询</p>
          </div>
        </div>
      </div>
    </div>
  </div>
</template>

<script>
import { platformFetch, platformJson, telemetrySocketUrl } from '../utils/platformApi'
import { getCurrentScene, sceneVisionSatellites } from '../simulation/sceneSources'
import { orbitPreviewSpeed, previewOrbits, previewOrbitLine, previewPosition } from '../simulation/scenePreview'
import { sceneClock } from '../simulation/runtime'
import { isLocalSatellite, localTelemetryStream, readLocalSatellites, readLocalHistory } from '../utils/localTelemetry'
import { assetUrl } from '../utils/assetUrl'
import { canOperateSceneRole, canWriteTelemetryRole, getStoredRole } from '../utils/roles'
import { createLocalEarthViewer } from '../utils/localEarth'
import { markRaw } from 'vue'
import { satelliteTypes } from '../simulation/model'
import { presetSatelliteModel, readDisplayModel, saveDisplayModel, sceneSatelliteModel } from '../simulation/satelliteModels'
import { buildNodeTransformations, liveModelMinimumPixels, satelliteModelGraphics } from '../simulation/satelliteModelGraphics'
import { DEFAULT_ARM_POSE, IDLE_THRUSTERS, readLiveManeuver, saveLiveManeuver, subscribeTwinEvents } from '../simulation/digitalTwinBus'
import SatelliteModelDialog from '../components/SatelliteModelDialog.vue'
import SatelliteModelViewport from '../components/SatelliteModelViewport.vue'
import * as Cesium from 'cesium'
import * as echarts from 'echarts'
import {
  batchLoadModelsFromList,
  clearAllLoadedModels,
  getModelById,
  updateRealtimeModelPosition,
  updateModelOrientation,
  setAllTrajectoriesVisible,
  setAllModelsVisibility,
  setModelVisibility,
  animatedModels
} from '../assets/cesiumJS/loadModel.js'

import paramConfigManager from '../utils/paramConfigManager.js'
import { j2000ToEcef, parseTimeToJulian, extractPacketTime } from '../utils/coordinateTransform.js'
import { useTelemetryWs } from '../hooks/useTelemetryWs.js'

import satellite001Img from '../assets/images/01.png'

const API_BASE = ''
const WS_URL = telemetrySocketUrl()
const HISTORY_QUERY_ENDPOINT = `${API_BASE}/api/telemetry/query`
const SATELLITES_META_ENDPOINT = `${API_BASE}/api/telemetry/meta/satellites`

export default {
  name: 'MainViewerApp',
  components: { SatelliteModelDialog, SatelliteModelViewport },
  props: {
    useSceneSatellites: { type: Boolean, default: true },
    showScenePreview: { type: Boolean, default: false },
    activeScene: { type: Object, default: null },
    activeRuntime: { type: Object, default: null },
    activeOrbits: { type: Array, default: null },
    activeScenes: { type: Array, default: () => [] },
  },
  data() {
    return {
      // Cesium 相关
      viewer: null,
      loadedModelsMap: null,
      modelDialogOpen: false,
      showCoopLinks: true,
      coopEntities: [],
      coopUpdateInterval: null,
      sceneOrbitEntities: [],
      sceneOrbitInterval: null,
      sceneOrbitStartMs: Date.now(),
      resolvedScene: null,
      resolvedScenes: [],
      resolvedOrbits: [],
      resolvedSceneName: '',
      thrusterAnimInterval: null,
      thrusterAnimPhase: 0,
      stopTwinSync: null,
      stopLocalTelemetry: null,
      viewInactive: false,
      localDatabase: null,
      localDbStats: null,
      benchmarkRunning: false,
      benchmarkResult: null,
      benchmarkError: '',
      localError: '',
      modelLoadNotice: '',
      modelNoticeTimer: null,
      localPositionFocused: false,
      floatSatelliteId: '',
      initialDestination: null,
      initialOrientation: null,
      
      // 卫星可见性 - 完全基于API动态获取
      selectedSatellite: '',
      satelliteTypes,
      currentViewSatellite: '',
      
      // 所有卫星列表（从API获取）
      allSatellitesList: [],
      
      dynamicParamCodes: [],
      gnssOrbitParamCodes: [],
      
      // UI 可见性
      ui1Visible: true,
      ui2Visible: false,
      
      // 下拉菜单
      isDropdownOpen: false,
      paramUpdateStatus: false,
      
      availableSatellitesForView: [],
      
      // API 配置
      apiConfig: {
        baseUrl: API_BASE,
        endpoints: {
          orbitalData: '/api/orbital-data',
          telemetryParams: '/telemetry-params',
          telemetryQuery: '/api/telemetry/query'
        },
        timeout: 10000
      },
      
      // 服务实例
      telemetryService: null,
      telemetryWs: null,
      
      // 存储参数名称映射（参数代号 -> 参数名称）
      paramNameMap: {},
      
      // 存储最新的 WebSocket 数据包
      latestTelemetryPacket: null,

      // 卫星 bucket 映射（从API动态填充）
      satelliteBuckets: {},
      
      // 每个 bucket 的合并遥测快照
      latestTelemetryPacketsByBucket: {},

      // 后端每次按 APID 推一包；必须按 bucket + APID 分别保存
      latestTelemetryPacketsByBucketAndApid: {},
      receivedApidsByBucket: {},

      // 卫星运动状态机
      motionStates: { realtime: {}, history: {} },
      movementNotices: [],
      replayParamCacheByBucket: {},
      historyQueryAllVisibleSatellites: false,
      historyQueryApidStats: {},
      historyQueryBuckets: [],

      
      paramsLoading: true,
      paramsLoaded: false,
      
      wsConnected: false,
      bucketSyncing: false,
      bucketSyncError: '',
      subscribedBuckets: [],
      
      positionParamDefs: { x: null, y: null, z: null },
      
      apiResponseMapping: {
        power: { voltage: 'power.voltage', current: 'power.current', batteryLevel: 'power.battery', solarPanelStatus: 'power.solar' },
        temperature: { structure: 'temp.structure', equipment: 'temp.equipment', fluid: 'temp.fluid' },
        payload: { mode: 'payload.mode', status: 'payload.status' },
        propulsion: { propellantMass: 'prop.mass', pressure: 'prop.pressure', temperature: 'prop.temperature' },
        attitude: { roll: 'att.roll', pitch: 'att.pitch', yaw: 'att.yaw' },
        j2000Position: { x: 'pos.x', y: 'pos.y', z: 'pos.z' }
      },
      
      satelliteTelemetryData: {
        default: {
          power: {}, temperature: {}, payload: {}, propulsion: {},
          attitude: {}, j2000Position: {}, lastUpdated: null
        }
      },

      orbitalDataLoading: false,
      orbitalDataError: null,
      orbitalDataUpdateInterval: null,
      
      currentTelemetryTab: 'power',
      telemetryTabs: [
        { id: 'power', name: '电源' },
        { id: 'payload', name: '载荷' },
        { id: 'position', name: 'J2000' }
      ],
      
      // 图表数据
      chartDataPoints: { param1: [], param2: [] },
      timePoints: [],
      chartDataUpdateInterval: null,
      maxDataPoints: 7,
      
      ui1ChartDataPoints: [],
      ui1TimePoints: [],
      ui1ChartDataUpdateInterval: null,
      ui1MaxDataPoints: 18,
      ui1SmoothedThroughput: null,
      ui1ChartUnit: '工程值',
      ui1ChartParamCode: 'TMEZD01140',
      ui1ChartMaxValue: null,
      ui1ChartMinValue: 0,
      ui1ChartInited: false,       // 首帧完整 init，后续增量更新
      
      chartInstance: null,
      ui1ChartInstance: null,
      ui1ChartResizeObserver: null,
      
      // 历史查询与回放相关
      showHistoryDialog: false,
      historyQueryLoading: false,
      historyQueryExecuted: false,
      historyQueryForm: {
        startDate: '',
        startTime: '',
        endDate: '',
        endTime: ''
      },
      historyQueryResult: [],
      
      // 回放相关
      isReplaying: false,
      replayPaused: false,
      replayReachedEnd: false,
      replaySpeed: 1,
      replayBaseIntervalMs: 1000,
      replayPerfEnabled: false,
      replayPerfSamples: [],
      replayPerfDetailed: [],
      replayPerfStartTime: 0,
      skipModeMultiplier: 1,
      replayDataList: [],
      replayIndex: 0,
      replayTimer: null,
      replayParamCache: {},
      currentReplayTime: '',

      // FloatView 回放同步
      floatWindow: null,
      
      // 卫星图片（动态生成）
      satelliteImages: {},
      
      satelliteNames: {},
      
      satelliteTypes: {},
      
      satelliteStatuses: {},
      
      // 每颗卫星的轨道派生结果
      orbitInfos: {},

      positionInfo: { lonStr: '--', latStr: '--', heightStr: '--' },
      positionInfoBySatellite: {},
      
      positionUpdateInterval: null,
      positionParamUpdateInterval: null,
      
      satelliteLaunchTimes: {},
      
      pendingParamQueries: [],
      paramUpdateInterval: null,
      
      paramConfig: null,
      
      cacheRefreshInterval: null
    }
  },
  computed: {
    allVisible() {
      return this.allSatellitesList.every(satellite => satellite.visible)
    },
    
    selectedSatelliteImage() {
      return this.selectedSceneSatellite?.iconUrl || this.satelliteImages[this.selectedSatellite] || satellite001Img
    },

    selectedSceneSatellite() {
      return this.allSatellitesList.find(satellite => satellite.id === this.selectedSatellite)
    },

    overviewSatelliteModel() {
      if (this.selectedSceneSatellite?.satelliteModel) return this.selectedSceneSatellite.satelliteModel
      if (!this.selectedSatellite) return null
      const idx = Math.max(0, this.allSatellitesList.findIndex(s => s.id === this.selectedSatellite))
      return readDisplayModel(this.selectedSatellite, presetSatelliteModel(idx))
    },

    overviewAttitude() {
      const a = this.attitudeEulerAngles
      const parse = s => {
        const n = parseFloat(s)
        return Number.isFinite(n) ? n : 0
      }
      const delta = this.selectedSceneSatellite?.attitudeDelta
      return {
        roll: parse(a?.roll) + (Number(delta?.roll) || 0),
        pitch: parse(a?.pitch) + (Number(delta?.pitch) || 0),
        yaw: parse(a?.yaw) + (Number(delta?.yaw) || 0),
      }
    },

    overviewCutaway() {
      return Boolean(this.overviewSatelliteModel?.appearance?.cutaway)
    },

    overviewThrusters() {
      return { ...IDLE_THRUSTERS, ...(this.overviewSatelliteModel?.appearance?.thrusters || {}) }
    },

    overviewArmPose() {
      return { ...DEFAULT_ARM_POSE, ...(this.overviewSatelliteModel?.appearance?.armPose || {}) }
    },

    overviewAnyThrusterFiring() {
      const t = this.overviewThrusters
      return Boolean(t.main || t.yawPos || t.yawNeg || t.pitchPos || t.pitchNeg)
    },

    localBatchRateText() {
      const b = this.localDatabase?.batch
      if (!b || !(b.durationMs > 0)) return '—'
      return `${Math.round(b.batchSamples * 1000 / b.durationMs).toLocaleString()} 条/s`
    },
    
    selectedSatelliteName() {
      return this.satelliteNames[this.selectedSatellite] || this.selectedSatellite
    },
    
    orbitInfo() {
      const state = this.getMotionStateBySatelliteId(this.selectedSatellite)
      return state?.derivedOrbitInfo || this.orbitInfos[this.selectedSatellite] || {
        orbitType: '等待位置/速度遥测',
        inclination: '--',
        orbitPeriod: '--',
        lastUpdated: null,
        rawInclination: null
      }
    },
    
    currentSatelliteTelemetry() {
      return this.satelliteTelemetryData[this.selectedSatellite] || this.satelliteTelemetryData.default;
    },
    
    powerStatus() { return this.currentSatelliteTelemetry.power },
    temperatureData() { return this.currentSatelliteTelemetry.temperature },
    payloadData() { return this.currentSatelliteTelemetry.payload },
    propulsionData() { return this.currentSatelliteTelemetry.propulsion },
    attitudeData() { return this.currentSatelliteTelemetry.attitude },
    j2000PositionData() { return this.currentSatelliteTelemetry.j2000Position },
    
    currentUI1ChartValue() {
      if (!this.localThroughput) return this.getEngineeringValueRaw(this.ui1ChartParamCode)
      const batch = this.localDatabase?.batch
      return batch?.durationMs > 0 ? Math.round(batch.batchSamples * 1000 / batch.durationMs) : null
    },

    activeDataSatelliteId() {
      return this.getActiveDataSatellite()
    },

    localSelected() {
      const id = this.activeDataSatelliteId
      if (isLocalSatellite(id)) return true
      const sat = this.allSatellitesList.find(item => item.id === id)
      return Boolean(sat && (sat.local || isLocalSatellite(sat.bucket)))
    },

    localThroughput() {
      return this.localSelected && !this.isReplaying
    },

    canEditModel() {
      return canOperateSceneRole(getStoredRole())
    },

    canRunBenchmark() {
      return canWriteTelemetryRole(getStoredRole())
    },

    thermalBounds() {
      return this.paramConfig?.temperatureAlarms || { min: 0, max: 40 }
    },

    thermalReadings() {
      return this.temperatureCodes.flatMap(code => {
        const value = this.getEngineeringValueRaw(code)
        return value === null ? [] : [{ code, value, ...this.thermalBounds }]
      })
    },

    thermalAlerts() {
      return this.thermalReadings.filter(sensor => sensor.value < sensor.min || sensor.value > sensor.max)
    },

    temperatureCodes() {
      const { gauge1, gauge2, gauge3 } = this.paramConfig?.temperatureGauges || {}
      return [gauge1, gauge2, gauge3]
    },

    propulsionCodes() {
      const config = this.paramConfig?.propulsionSystem
      return [config?.propellantCapacity, config?.propellantTemperature, ...(config?.pressure || [])]
    },
    
    cacheStats() {
      if (this.telemetryService) {
        const stats = this.telemetryService.getCacheStats?.() || { size: 0 }
        return `${stats.size}个参数`
      }
      return '加载中...'
    },
    
    wsConnectionStatus() {
      if (this.localSelected) return this.localError || '读取本地时序库持久化的仿真遥测'
      if (this.getActiveBuckets().length === 0) return '○ 未选择卫星'
      if (this.bucketSyncing) return '◌ 正在发送 bucket 并连接'
      if (this.wsConnected) return '● 已连接'
      if (this.bucketSyncError) return `× 连接失败：${this.bucketSyncError}`
      return '○ bucket 已选择，WebSocket 未连接'
    },
    
    replayStartTime() {
      return this.getReplayPacketTime(0)
    },

    replayEndTime() {
      return this.getReplayPacketTime(this.replayDataList.length - 1)
    },

    allParamCodes() {
      if (!this.paramConfig) return ['TMEZD01140']
      const codes = new Set()
      this.paramConfig.detailPanel?.params?.forEach(c => codes.add(c))
      this.paramConfig.satelliteViewPanel?.params?.forEach(c => codes.add(c))
      if (this.paramConfig.ui1LineChart?.param) codes.add(this.paramConfig.ui1LineChart.param)
      if (this.paramConfig.lineChart?.param1) codes.add(this.paramConfig.lineChart.param1)
      if (this.paramConfig.lineChart?.param2) codes.add(this.paramConfig.lineChart.param2)
      Object.values(this.paramConfig.temperatureGauges || {}).forEach(c => codes.add(c))
      this.paramConfig.orbitParams?.params?.forEach(c => codes.add(c))
      const quatConfig = this.paramConfig.attitudeParams?.quaternion
      if (quatConfig) Object.values(quatConfig).forEach(c => codes.add(c))
      return Array.from(codes)
    },

    attitudeEulerAngles() {
      const quatConfig = this.paramConfig?.attitudeParams?.quaternion
      if (!quatConfig) return { roll: '--', pitch: '--', yaw: '--' }

      const q0 = this.getEngineeringValueRaw(quatConfig.q0)
      const q1 = this.getEngineeringValueRaw(quatConfig.q1)
      const q2 = this.getEngineeringValueRaw(quatConfig.q2)
      const q3 = this.getEngineeringValueRaw(quatConfig.q3)

      if (q0 === null || q1 === null || q2 === null || q3 === null) {
        return { roll: '等待数据...', pitch: '等待数据...', yaw: '等待数据...' }
      }

      try {
        const quat = new Cesium.Quaternion(q1, q2, q3, q0)
        const hpr = Cesium.HeadingPitchRoll.fromQuaternion(quat)
        return {
          roll: `${Cesium.Math.toDegrees(hpr.roll).toFixed(4)}°`,
          pitch: `${Cesium.Math.toDegrees(hpr.pitch).toFixed(4)}°`,
          yaw: `${Cesium.Math.toDegrees(hpr.heading).toFixed(4)}°`
        }
      } catch (_e) {
        return { roll: '转换失败', pitch: '转换失败', yaw: '转换失败' }
      }
    }
  },
  watch: {
    ui1Visible(visible) {
      setAllTrajectoriesVisible(visible)
      if (visible) this.$nextTick(() => {
        this.handleUI1ChartResize()
        this.updateUI1ChartData()
      })
    },
    activeDataSatelliteId() {
      if (this.isReplaying) return
      this.ui1ChartDataPoints = []
      this.ui1TimePoints = []
      this.ui1SmoothedThroughput = null
      this.chartDataPoints = { param1: [], param2: [] }
      this.timePoints = []
      if (this.ui1ChartInited) this.updateUI1ChartDataPoints()
      if (this.chartInstance) this.updateChartDataPoints()
    },
    currentUI1ChartValue(value) {
      if (Number.isFinite(value) && this.ui1ChartInited && !this.ui1ChartDataPoints.some(Number.isFinite)) {
        this.updateUI1ChartDataPoints()
      }
    },
  },
  async mounted() {
    this.ui1ChartResizeObserver = new ResizeObserver(this.handleUI1ChartResize)
    this.ui1ChartResizeObserver.observe(this.$refs.ui1Chart)
    window.addEventListener('message', this.handleFloatReady)
    // 1. 创建空白Cesium地球（不需要等API）
    this.initCesiumViewer()

    // 2. 调用卫星元数据接口，获取所有卫星及其关联 APID
    await this.fetchSatellitesFromApi()
    if (!this.viewer) return

    // 3. 根据API卫星列表动态加载3D模型
    await this.loadModelsFromApiList()
    if (!this.viewer) return

    // 4. 加载参数配置
    await this.loadParamConfig()
    await this.preloadAllParams()
    await this.initTelemetryService()
    if (!this.viewer) return

    // 5. 初始化WebSocket（暂不连接，等用户勾选卫星后触发）
    this.initWebSocket()
    await this.syncSelectedBucketsToBackend()
    if (!this.viewer) return
    this.connectLocalTelemetry()

    this.startPositionUpdates()
    this.startOrbitalDataUpdates()
    this.startParamUpdates()
    this.startUI1ChartDataUpdates()
    this.startCacheRefreshTimer()
    this.startCooperationSync()
    setTimeout(() => { if (this.viewer) this.logPerformanceStats() }, 5000)
    
    this.$nextTick(() => {
      setTimeout(() => {
        if (!this.viewer) return
        window.dispatchEvent(new Event('resize'))
        this.viewer.scene.requestRender()
      }, 50)
    })
  },
  activated() {
    this.viewInactive = false
    this.connectLocalTelemetry()
    if (!this.viewer) return
    this.viewer.useDefaultRenderLoop = true
    this.$nextTick(() => {
      this.viewer?.resize()
      this.viewer?.scene.requestRender()
      this.handleChartResize()
      this.handleUI1ChartResize()
      this.updateUI1ChartData()
    })
  },
  deactivated() {
    this.viewInactive = true
    this.stopLocalTelemetry?.()
    this.stopLocalTelemetry = null
    if (this.viewer) this.viewer.useDefaultRenderLoop = false
  },
  beforeUnmount() {
    this.stopLocalTelemetry?.()
    clearTimeout(this.modelNoticeTimer)
    window.removeEventListener('message', this.handleFloatReady)
    if (this.telemetryWs) {
      this.telemetryWs.close()
    }
    this.wsConnected = false
    
    if (this.replayTimer) clearInterval(this.replayTimer)
    if (this.positionUpdateInterval) clearInterval(this.positionUpdateInterval)
    if (this.orbitalDataUpdateInterval) clearInterval(this.orbitalDataUpdateInterval)
    if (this.chartDataUpdateInterval) clearInterval(this.chartDataUpdateInterval)
    if (this.ui1ChartDataUpdateInterval) clearInterval(this.ui1ChartDataUpdateInterval)
    if (this.paramUpdateInterval) clearInterval(this.paramUpdateInterval)
    if (this.cacheRefreshInterval) clearInterval(this.cacheRefreshInterval)
    if (this.coopUpdateInterval) clearInterval(this.coopUpdateInterval)
    if (this.sceneOrbitInterval) clearInterval(this.sceneOrbitInterval)
    if (this.thrusterAnimInterval) clearInterval(this.thrusterAnimInterval)
    this.stopTwinSync?.()
    this.clearCoopEntities()
    this.clearSceneOrbitEntities()
    
    const viewer = this.viewer
    this.viewer = null
    clearAllLoadedModels(viewer)
    viewer?.destroy()
    
    this.destroyChart()
    this.destroyUI1Chart()
    if (this.historyChartInstance) this.historyChartInstance?.dispose()
    
    paramConfigManager.removeListener(this.onConfigChange)
    
    window.removeEventListener('resize', this.handleChartResize)
  },
  methods: {
    // ============ 获取卫星元数据 ============
    
    async fetchSatellitesFromApi() {
      try {
        const [local, remote, sceneRes] = await Promise.allSettled([
          readLocalSatellites(AbortSignal.timeout(4000)),
          platformFetch(SATELLITES_META_ENDPOINT, { signal: AbortSignal.timeout(4000) }).then(response => {
            if (!response.ok) throw new Error('HTTP ' + response.status)
            return response.json()
          }),
          (this.activeScenes && this.activeScenes.length > 0) || this.activeScene
            ? Promise.resolve(this.activeScene)
            : getCurrentScene(),
        ])
        const localList = local.status === 'fulfilled' && Array.isArray(local.value) ? local.value : []
        const remoteList = remote.status === 'fulfilled' && Array.isArray(remote.value) ? remote.value : []
        const sceneEntries = this.useSceneSatellites
          ? (this.activeScenes && this.activeScenes.length > 0
              ? this.activeScenes
              : (sceneRes.status === 'fulfilled' && sceneRes.value
                  ? [{ scene: sceneRes.value, runtime: this.activeRuntime, orbits: this.activeOrbits || previewOrbits(sceneRes.value) || [] }]
                  : []))
          : []
        this.resolvedScenes = sceneEntries
        const primaryEntry = sceneEntries[0] || null
        this.resolvedScene = primaryEntry?.scene || null
        this.resolvedSceneName = sceneEntries.length > 1
          ? sceneEntries.map(e => e.scene.name).join(' / ')
          : (primaryEntry?.scene?.name || '')
        this.resolvedOrbits = sceneEntries.flatMap(e => e.orbits || [])

        const scenePalette = ['#38bdf8', '#34d399', '#fbbf24', '#c084fc', '#fb7185', '#22d3ee']
        let satellites
        if (sceneEntries.length > 0) {
          const usedIds = new Set()
          satellites = []
          sceneEntries.forEach((entry, sIdx) => {
            const scene = entry.scene
            const orbits = entry.orbits || previewOrbits(scene) || []
            const sceneStartMs = new Date(scene.start).getTime()
            const sceneAccent = scenePalette[sIdx % scenePalette.length]
            ;(scene.satellites || []).forEach((sat, index) => {
              const remoteMatch = sat.sourceCode && remoteList.find(item => item.satelliteCode === sat.sourceCode)
              const localMatch = sat.sourceCode && localList.find(item => item.id === sat.sourceCode || item.satelliteCode === sat.sourceCode)
              const orbitMatch = orbits.find(o => o.satellite?.id === sat.id) || null
              const fallbackLocal = localList[(sIdx + index) % Math.max(1, localList.length)]
              const boundLocal = !remoteMatch && (localMatch || fallbackLocal)
              const baseSource = remoteMatch || boundLocal || {}
              const hasSceneOrbit = Boolean(orbitMatch && (sceneEntries.length > 1 || (!remoteMatch && !localMatch)))
              const preferredId = sceneEntries.length > 1 ? sat.id : (remoteMatch?.id || localMatch?.id || sat.id)
              const finalId = usedIds.has(preferredId) ? `${scene.id}:${sat.id}` : preferredId
              usedIds.add(finalId)
              satellites.push({
                ...baseSource,
                id: finalId,
                satelliteCode: remoteMatch?.satelliteCode || localMatch?.satelliteCode || sat.code || '',
                satelliteName: sat.name,
                displayCode: sat.code,
                bucket: remoteMatch?.bucket || remoteMatch?.satelliteCode || localMatch?.bucket || localMatch?.id || boundLocal?.id || '',
                apids: remoteMatch?.apids || localMatch?.apids || boundLocal?.apids || [],
                description: sat.description,
                satelliteType: sat.type,
                satelliteModel: sceneSatelliteModel(sat, index),
                iconUrl: sat.assetRefs?.icon ? `/api/simulation/scenes/assets/${sat.assetRefs.icon}` : '',
                local: Boolean(!remoteMatch && (localMatch || boundLocal)),
                hasSceneOrbit,
                sceneOrbit: orbitMatch,
                sceneId: scene.id,
                sceneName: scene.name,
                sceneMode: scene.mode,
                sceneRuntime: entry.runtime || null,
                sceneStartMs,
                sceneIndex: index,
                sceneColor: sceneAccent,
                visible: true,
              })
            })
          })
        } else {
          const configured = this.useSceneSatellites ? await sceneVisionSatellites(remoteList).catch(() => remoteList) : remoteList
          satellites = [...localList, ...configured].map(sat => ({
            ...sat,
            hasSceneOrbit: false,
            sceneOrbit: null,
            visible: sat.local === true,
          }))
        }

        this.allSatellitesList = satellites.map((sat, index) => {
          const id = sat.id || sat.satelliteCode
          const defaultSatelliteModel = sat.satelliteModel || presetSatelliteModel(index)
          const savedModel = readDisplayModel(id, defaultSatelliteModel)
          const localManeuver = readLiveManeuver(id)
          const mergedModel = localManeuver.updatedAt > 0
            ? {
                ...savedModel,
                appearance: {
                  ...savedModel.appearance,
                  cutaway: localManeuver.cutaway,
                  thrusters: { ...IDLE_THRUSTERS, ...localManeuver.thrusters },
                  armPose: { ...DEFAULT_ARM_POSE, ...localManeuver.armPose },
                },
              }
            : savedModel
          return {
            ...sat,
            id,
            satelliteName: sat.satelliteName || id,
            bucket: sat.bucket || sat.satelliteCode,
            apids: sat.apids || [],
            defaultSatelliteModel,
            satelliteModel: mergedModel,
            attitudeDelta: localManeuver.updatedAt > 0 ? localManeuver.attitudeDelta : { roll: 0, pitch: 0, yaw: 0 },
            visible: sat.visible !== undefined ? sat.visible : sat.local === true,
          }
        })
        
        // 构建 satelliteBuckets 映射
        this.satelliteBuckets = {}
        this.allSatellitesList.forEach(sat => {
          if (sat.id && sat.bucket) {
            this.satelliteBuckets[sat.id] = sat.bucket
          }
        })
        
        // 更新卫星名称映射
        this.satelliteNames = {}
        this.allSatellitesList.forEach(sat => {
          this.satelliteNames[sat.id] = sat.satelliteName
        })
        
        // 构建卫星视角下拉列表
        this.availableSatellitesForView = this.allSatellitesList.map(sat => ({
          id: sat.id,
          name: sat.satelliteName
        }))
        
        // 初始化默认选中的卫星（如果有卫星列表）
        if (this.allSatellitesList.length > 0) {
          this.selectedSatellite = this.allSatellitesList[0].id
          this.currentViewSatellite = this.allSatellitesList[0].id
        }
        
        // 打印每个卫星的 APID 配置信息
        console.log(`📋 当前加载卫星数: ${this.allSatellitesList.length}（场景: ${this.resolvedSceneName || '默认全量'}）`)
        this.allSatellitesList.forEach(sat => {
          const apidCount = sat.apids?.length || 0
          const apidList = sat.apids?.map(a => a.apid).join(', ') || '无'
          console.log(`  ${sat.id} (${sat.satelliteName}): ${apidCount} 个 APID [${apidList}], sceneOrbit=${Boolean(sat.hasSceneOrbit)}`)
        })
        
      } catch (error) {
        console.error('❌ 获取卫星列表失败:', error)
        this.allSatellitesList = []
      }
    },

    getBucketBySatelliteId(satelliteId) {
      return this.satelliteBuckets[satelliteId] || ''
    },

    applyDisplayModel(model) {
      const satellite = this.selectedSceneSatellite
      if (!satellite) return
      const active = model || satellite.defaultSatelliteModel
      satellite.satelliteModel = active
      saveDisplayModel(satellite.id, model)
      const entity = getModelById(satellite.id)
      if (entity) entity.model = satelliteModelGraphics(active, liveModelMinimumPixels)
      this.viewer?.scene.requestRender()
    },

    applyManeuverToSatellite(targetId, payload, allowFallback = false) {
      if (!payload || typeof payload !== 'object') return
      const normalizedId = targetId ? String(targetId).trim() : ''
      const matched = normalizedId
        ? this.allSatellitesList.find(s =>
            s.id === normalizedId || s.satelliteCode === normalizedId || s.displayCode === normalizedId || s.bucket === normalizedId
          )
        : null
      const sat = matched || (allowFallback ? this.selectedSceneSatellite : null)
      if (!sat || !sat.satelliteModel) return
      const thrusters = payload.thrusters && typeof payload.thrusters === 'object'
        ? { ...IDLE_THRUSTERS, ...payload.thrusters }
        : sat.satelliteModel.appearance.thrusters || { ...IDLE_THRUSTERS }
      const armPose = payload.armPose && typeof payload.armPose === 'object'
        ? { ...DEFAULT_ARM_POSE, ...payload.armPose }
        : sat.satelliteModel.appearance.armPose || { ...DEFAULT_ARM_POSE }
      const updated = {
        ...sat.satelliteModel,
        appearance: {
          ...sat.satelliteModel.appearance,
          cutaway: payload.cutaway !== undefined ? Boolean(payload.cutaway) : sat.satelliteModel.appearance.cutaway,
          thrusters,
          armPose,
        },
      }
      sat.satelliteModel = updated
      if (payload.attitudeDelta && typeof payload.attitudeDelta === 'object') {
        sat.attitudeDelta = {
          roll: Number(payload.attitudeDelta.roll) || 0,
          pitch: Number(payload.attitudeDelta.pitch) || 0,
          yaw: Number(payload.attitudeDelta.yaw) || 0,
        }
        const entityPos = getModelById(sat.id)?.position?.getValue?.(Cesium.JulianDate.now())
        if (sat.sceneOrbit && entityPos) {
          this.updateSceneSatelliteOrientation(sat, entityPos)
        } else {
          const d = sat.attitudeDelta
          const hpr = new Cesium.HeadingPitchRoll(
            Cesium.Math.toRadians(d.yaw),
            Cesium.Math.toRadians(d.pitch),
            Cesium.Math.toRadians(d.roll)
          )
          updateModelOrientation(sat.id, Cesium.Quaternion.fromHeadingPitchRoll(hpr))
        }
      }
      const entity = getModelById(sat.id)
      if (entity) entity.model = satelliteModelGraphics(updated, liveModelMinimumPixels)
      const label = payload.label || (thrusters.main ? '主发动机点火' : (thrusters.yawPos || thrusters.yawNeg || thrusters.pitchPos || thrusters.pitchNeg) ? 'RCS 转向点火' : updated.appearance.cutaway ? '内部透视开' : '推进熄火')
      this.addMovementNotice(`${sat.satelliteName} 联动状态更新：${label}`)
      this.viewer?.scene.requestRender()
    },

    cutoffSelectedThrusters() {
      const sat = this.selectedSceneSatellite
      if (!sat) return
      const state = {
        satelliteId: sat.id,
        cutaway: false,
        attitudeDelta: { roll: 0, pitch: 0, yaw: 0 },
        thrusters: { ...IDLE_THRUSTERS },
        armPose: { ...DEFAULT_ARM_POSE, ...(sat.satelliteModel?.appearance?.armPose || {}) },
        updatedAt: Date.now(),
      }
      saveLiveManeuver(state)
      void platformJson('/api/simulation/maneuvers', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ ...state, cmdCode: 'MANUAL_STOP', cmdName: '手动熄火', label: '推进全通道熄火' }),
      }).catch(() => {})
      this.applyManeuverToSatellite(sat.id, { ...state, label: '推进全通道熄火' })
    },

    updateSceneSatelliteOrientation(sat, pos, targetPos = null) {
      if (!sat?.sceneOrbit || !pos) return
      const radial = Cesium.Cartesian3.normalize(pos, new Cesium.Cartesian3())
      const normal = Cesium.Cartesian3.normalize(Cesium.Cartesian3.cross(sat.sceneOrbit.u, sat.sceneOrbit.v, new Cesium.Cartesian3()), new Cesium.Cartesian3())
      const along = Cesium.Cartesian3.normalize(Cesium.Cartesian3.cross(normal, radial, new Cesium.Cartesian3()), new Cesium.Cartesian3())
      const toTarget = targetPos
        ? Cesium.Cartesian3.subtract(targetPos, pos, new Cesium.Cartesian3())
        : null
      const pursuingForward = toTarget
        && Cesium.Cartesian3.magnitudeSquared(toTarget) > 1e-4
        && Cesium.Cartesian3.dot(toTarget, along) >= 0
      const xAxis = pursuingForward
        ? Cesium.Cartesian3.normalize(toTarget, new Cesium.Cartesian3())
        : along
      const dot = Cesium.Cartesian3.dot(radial, xAxis)
      let upOrtho = Cesium.Cartesian3.subtract(radial, Cesium.Cartesian3.multiplyByScalar(xAxis, dot, new Cesium.Cartesian3()), new Cesium.Cartesian3())
      if (Cesium.Cartesian3.magnitudeSquared(upOrtho) < 1e-6) {
        upOrtho = Cesium.Cartesian3.cross(normal, xAxis, new Cesium.Cartesian3())
      }
      const zAxis = Cesium.Cartesian3.normalize(upOrtho, new Cesium.Cartesian3())
      const yAxis = Cesium.Cartesian3.normalize(Cesium.Cartesian3.cross(zAxis, xAxis, new Cesium.Cartesian3()), new Cesium.Cartesian3())
      let orient = Cesium.Quaternion.fromRotationMatrix(new Cesium.Matrix3(
        xAxis.x, yAxis.x, zAxis.x,
        xAxis.y, yAxis.y, zAxis.y,
        xAxis.z, yAxis.z, zAxis.z
      ))
      const delta = sat.attitudeDelta || { roll: 0, pitch: 0, yaw: 0 }
      if (delta.roll || delta.pitch || delta.yaw) {
        const localDelta = Cesium.Quaternion.fromHeadingPitchRoll(new Cesium.HeadingPitchRoll(
          Cesium.Math.toRadians(delta.yaw || 0),
          Cesium.Math.toRadians(delta.pitch || 0),
          Cesium.Math.toRadians(delta.roll || 0)
        ))
        orient = Cesium.Quaternion.multiply(orient, localDelta, new Cesium.Quaternion())
      }
      const prevQ = getModelById(sat.id)?.orientation?.getValue?.(Cesium.JulianDate.now())
      if (prevQ && Cesium.Quaternion.dot(prevQ, orient) < 0) {
        Cesium.Quaternion.negate(orient, orient)
      }
      updateModelOrientation(sat.id, orient)
    },

    clearSceneOrbitEntities() {
      if (!this.viewer || !this.sceneOrbitEntities.length) {
        this.sceneOrbitEntities = []
        return
      }
      for (const e of this.sceneOrbitEntities) {
        try { this.viewer.entities.remove(e) } catch { /* ignore */ }
      }
      this.sceneOrbitEntities = []
    },

    startSceneOrbitSimulation() {
      this.clearSceneOrbitEntities()
      if (this.sceneOrbitInterval) {
        clearInterval(this.sceneOrbitInterval)
        this.sceneOrbitInterval = null
      }
      const orbitSats = this.allSatellitesList.filter(s => s.hasSceneOrbit && s.sceneOrbit)
      if (!orbitSats.length || !this.viewer) return

      this.sceneOrbitStartMs = this.resolvedScene ? new Date(this.resolvedScene.start).getTime() : Date.now()
      const seenKeys = new Set()
      for (const sat of orbitSats) {
        const orbit = sat.sceneOrbit
        const uniqueKey = `${sat.sceneId || 'default'}:${orbit.key}`
        if (!seenKeys.has(uniqueKey)) {
          seenKeys.add(uniqueKey)
          const ringColor = this.resolvedScenes.length > 1 ? (sat.sceneColor || orbit.color || '#38bdf8') : (orbit.color || '#38bdf8')
          const ring = this.viewer.entities.add({
            polyline: {
              positions: previewOrbitLine(orbit),
              width: 1.4,
              arcType: Cesium.ArcType.NONE,
              material: new Cesium.ColorMaterialProperty(
                Cesium.Color.fromCssColorString(ringColor).withAlpha(0.52)
              ),
            },
          })
          this.sceneOrbitEntities.push(ring)
        }
      }

      const tick = () => {
        if (!this.viewer || this.viewInactive) return
        const now = Cesium.JulianDate.now()
        const nowWall = Date.now()
        orbitSats.forEach((sat) => {
          const satScene = this.resolvedScenes.find(e => e.scene.id === sat.sceneId)?.scene || this.resolvedScene
          const satRuntime = sat.sceneRuntime || this.activeRuntime
          const clockMs = satScene && satRuntime
            ? sceneClock(satScene, satRuntime, nowWall)
            : nowWall
          const startMs = Number.isFinite(sat.sceneStartMs) ? sat.sceneStartMs : this.sceneOrbitStartMs
          const elapsed = Math.max(0, clockMs - startMs) / 1000
          const proximity = sat.sceneMode === 'proximity'
          const pos = previewPosition(sat.sceneOrbit, elapsed, proximity && sat.sceneIndex === 0)
          updateRealtimeModelPosition(sat.id, pos, now, sat.sceneName ? `${sat.sceneName} · 轨道仿真` : '场景轨道仿真', { animate: false, appendTrail: false })
          setModelVisibility(sat.id, sat.visible)
          const carto = Cesium.Cartographic.fromCartesian(pos)
          if (carto) {
            this.positionInfoBySatellite[sat.id] = {
              lonStr: `${Cesium.Math.toDegrees(carto.longitude).toFixed(4)}°`,
              latStr: `${Cesium.Math.toDegrees(carto.latitude).toFixed(4)}°`,
              heightStr: `${(carto.height / 1000).toFixed(1)} km`,
            }
          }
          let targetPos = null
          if (proximity && sat.sceneIndex === 0) {
            const partner = orbitSats.find(o => o.sceneId === sat.sceneId && o.sceneIndex === 1)
            if (partner?.sceneOrbit) targetPos = previewPosition(partner.sceneOrbit, elapsed, false)
          }
          this.updateSceneSatelliteOrientation(sat, pos, targetPos)
        })
      }
      tick()
      this.sceneOrbitInterval = setInterval(tick, 120)

      // Focus camera cleanly onto the first satellite of the newly activated scene
      const firstPos = getModelById(orbitSats[0].id)?.position?.getValue?.(Cesium.JulianDate.now())
      if (firstPos) {
        const carto = Cesium.Cartographic.fromCartesian(firstPos)
        if (carto) {
          this.initialDestination = Cesium.Cartesian3.fromRadians(carto.longitude, carto.latitude, Math.max(17_000_000, orbitSats[0].sceneOrbit.radius * 2.4))
          this.viewer.camera.setView({ destination: this.initialDestination, orientation: this.initialOrientation })
        }
      }
    },

    startCooperationSync() {
      this.stopTwinSync?.()
      this.startSceneOrbitSimulation()
      // Hydrate latest ignition/maneuver states persisted on backend (strictly matched by satelliteId — never hijack another satellite!)
      void platformJson('/api/simulation/maneuvers').then(states => {
        if (!states || typeof states !== 'object') return
        Object.entries(states).forEach(([satId, state]) => {
          this.applyManeuverToSatellite(satId, state, false)
        })
      }).catch(() => {})

      this.stopTwinSync = subscribeTwinEvents((event) => {
        if (event.type === 'model:updated') {
          const sat = this.allSatellitesList.find(s => s.id === event.satelliteId)
          if (sat) {
            sat.satelliteModel = event.model
            const entity = getModelById(sat.id)
            if (entity) entity.model = satelliteModelGraphics(event.model, liveModelMinimumPixels)
            this.viewer?.scene.requestRender()
          }
        } else if (event.type === 'maneuver:updated') {
          const payload = event.state
          if (payload?.satelliteId) this.applyManeuverToSatellite(String(payload.satelliteId), payload, false)
        } else if (event.type === 'ai:apply-maneuver') {
          const payload = event.payload
          const hasExplicitId = Boolean(payload?.satelliteId)
          const targetId = String(payload?.satelliteId || this.selectedSatellite || this.allSatellitesList[0]?.id || '')
          this.applyManeuverToSatellite(targetId, payload, !hasExplicitId)
        }
      })
      if (this.coopUpdateInterval) clearInterval(this.coopUpdateInterval)
      this.coopUpdateInterval = setInterval(() => this.updateCooperationVisuals(), 1200)
      if (this.thrusterAnimInterval) clearInterval(this.thrusterAnimInterval)
      this.thrusterAnimInterval = setInterval(() => this.tickOrbitalThrusters(), 50)
      this.updateCooperationVisuals()
    },

    tickOrbitalThrusters() {
      if (!this.viewer || this.viewInactive) return
      let animated = false
      this.thrusterAnimPhase += 0.05
      for (const sat of this.allSatellitesList) {
        if (!sat.visible || !sat.satelliteModel?.articulated) continue
        const t = sat.satelliteModel.appearance?.thrusters
        const firing = Boolean(t && (t.main || t.yawPos || t.yawNeg || t.pitchPos || t.pitchNeg))
        if (!firing && !sat.satelliteModel.appearance?.cutaway) continue
        const entity = getModelById(sat.id)
        if (!entity?.model) continue
        const transforms = buildNodeTransformations(sat.satelliteModel, {
          pulsePhase: this.thrusterAnimPhase,
          wheelSpinRad: this.thrusterAnimPhase * (firing ? 10.5 : 1.8),
        })
        if (transforms) {
          entity.model.nodeTransformations = new Cesium.PropertyBag(transforms)
          animated = true
        }
      }
      if (animated) this.viewer.scene.requestRender()
    },

    toggleCoopLinks() {
      this.showCoopLinks = !this.showCoopLinks
      if (!this.showCoopLinks) {
        this.clearCoopEntities()
      } else {
        this.updateCooperationVisuals()
      }
      this.viewer?.scene.requestRender()
    },

    clearCoopEntities() {
      if (this.viewer) {
        for (const entity of this.coopEntities) {
          try { this.viewer.entities.remove(entity) } catch { /* ignore */ }
        }
        if (this._coopEntityMap) {
          for (const rec of this._coopEntityMap.values()) {
            try { this.viewer.entities.remove(rec.entity) } catch { /* ignore */ }
          }
        }
      }
      this.coopEntities = []
      if (this._coopEntityMap) this._coopEntityMap.clear()
    },

    syncLineVisibilityForMode() {
      const showLines = !this.ui2Visible
      for (const e of this.sceneOrbitEntities) {
        if (e) e.show = showLines
      }
      if (this._coopEntityMap) {
        for (const rec of this._coopEntityMap.values()) {
          if (rec?.entity) rec.entity.show = showLines && this.showCoopLinks
        }
      }
      this.viewer?.scene.requestRender()
    },

    updateCooperationVisuals() {
      if (!this.viewer || !this.showCoopLinks) return
      if (!this._coopEntityMap) this._coopEntityMap = new Map()
      const coopMap = this._coopEntityMap
      if (this.ui2Visible) {
        for (const rec of coopMap.values()) rec.entity.show = false
        for (const e of this.sceneOrbitEntities) e.show = false
        return
      }
      for (const e of this.sceneOrbitEntities) e.show = true
      const now = Cesium.JulianDate.now()
      const visiblePositioned = []
      for (const sat of this.allSatellitesList) {
        if (!sat.visible) continue
        const entity = getModelById(sat.id)
        const pos = entity?.position?.getValue?.(now)
        if (pos && Cesium.Cartesian3.magnitude(pos) > 6_400_000) {
          visiblePositioned.push({ sat, pos })
        }
      }
      if (!visiblePositioned.length) {
        for (const rec of coopMap.values()) rec.entity.show = false
        return
      }

      const activeKeys = new Set()
      const getLivePos = (satId) => getModelById(satId)?.position?.getValue?.(Cesium.JulianDate.now())

      // 1. Persistent inter-satellite cooperative links pixel-locked to moving entities (zero flicker!)
      const groups = new Map()
      for (const item of visiblePositioned) {
        const key = item.sat.sceneId || 'default'
        if (!groups.has(key)) groups.set(key, [])
        groups.get(key).push(item)
      }
      for (const groupItems of groups.values()) {
        for (let i = 0; i < groupItems.length - 1; i++) {
          const a = groupItems[i]
          const b = groupItems[i + 1]
          const distKm = Cesium.Cartesian3.distance(a.pos, b.pos) / 1000
          if (distKm < 1 || distKm > 25000) continue
          const linkColor = a.sat.sceneColor || '#38bdf8'
          const linkKey = `link:${a.sat.id}:${b.sat.id}`
          const badgeKey = `badge:${a.sat.id}:${b.sat.id}`
          activeKeys.add(linkKey)
          activeKeys.add(badgeKey)

          let linkRec = coopMap.get(linkKey)
          if (!linkRec) {
            const linkBuf = [new Cesium.Cartesian3(), new Cesium.Cartesian3()]
            const entity = this.viewer.entities.add({
              polyline: {
                arcType: Cesium.ArcType.NONE,
                positions: new Cesium.CallbackProperty(() => {
                  const pa = getLivePos(a.sat.id)
                  const pb = getLivePos(b.sat.id)
                  if (!pa || !pb) return []
                  Cesium.Cartesian3.clone(pa, linkBuf[0])
                  Cesium.Cartesian3.clone(pb, linkBuf[1])
                  return linkBuf
                }, false),
                width: 1.6,
                material: new Cesium.ColorMaterialProperty(
                  Cesium.Color.fromCssColorString(linkColor).withAlpha(0.72)
                ),
              },
            })
            linkRec = { entity }
            coopMap.set(linkKey, linkRec)
          } else {
            linkRec.entity.show = !this.ui2Visible
          }

          let badgeRec = coopMap.get(badgeKey)
          if (!badgeRec) {
            const posProp = new Cesium.CallbackProperty(() => {
              const pa = getLivePos(a.sat.id)
              const pb = getLivePos(b.sat.id)
              return pa && pb ? Cesium.Cartesian3.midpoint(pa, pb, new Cesium.Cartesian3()) : undefined
            }, false)
            const textProp = new Cesium.CallbackProperty(() => {
              const pa = getLivePos(a.sat.id)
              const pb = getLivePos(b.sat.id)
              if (!pa || !pb) return ''
              const d = Cesium.Cartesian3.distance(pa, pb) / 1000
              return `星间协同 · ${d.toFixed(0)} km · 125 Mbps`
            }, false)
            const entity = this.viewer.entities.add({
              position: posProp,
              label: {
                text: textProp,
                font: '600 12px "Microsoft YaHei", sans-serif',
                fillColor: Cesium.Color.fromCssColorString('#e0f2fe'),
                style: Cesium.LabelStyle.FILL_AND_OUTLINE,
                outlineColor: Cesium.Color.BLACK,
                outlineWidth: 3,
                showBackground: false,
                disableDepthTestDistance: Number.POSITIVE_INFINITY,
                scaleByDistance: new Cesium.NearFarScalar(1e6, 1.0, 3.5e7, 0.55),
              },
            })
            badgeRec = { entity }
            coopMap.set(badgeKey, badgeRec)
          } else {
            badgeRec.entity.show = !this.ui2Visible
          }
        }
      }

      // 2. Persistent nadir payload coverage beam & Earth footprint (smooth glow, zero dash shimmer / recreation blink)
      const focused = visiblePositioned.find(item => item.sat.id === this.selectedSatellite) || visiblePositioned[0]
      if (focused) {
        const carto = Cesium.Cartographic.fromCartesian(focused.pos)
        if (carto && carto.height > 100_000) {
          const focusedId = focused.sat.id
          const beamKey = `beam:${focusedId}`
          const footKey = `foot:${focusedId}`
          activeKeys.add(beamKey)
          activeKeys.add(footKey)

          let beamRec = coopMap.get(beamKey)
          if (!beamRec) {
            const beamBuf = [new Cesium.Cartesian3(), new Cesium.Cartesian3()]
            const entity = this.viewer.entities.add({
              polyline: {
                arcType: Cesium.ArcType.NONE,
                positions: new Cesium.CallbackProperty(() => {
                  const p = getLivePos(focusedId)
                  if (!p) return []
                  const c = Cesium.Cartographic.fromCartesian(p)
                  if (!c) return []
                  Cesium.Cartesian3.clone(p, beamBuf[0])
                  Cesium.Cartesian3.fromRadians(c.longitude, c.latitude, 0, Cesium.Ellipsoid.WGS84, beamBuf[1])
                  return beamBuf
                }, false),
                width: 1.4,
                material: new Cesium.ColorMaterialProperty(
                  Cesium.Color.fromCssColorString('#22d3ee').withAlpha(0.58)
                ),
              },
            })
            beamRec = { entity }
            coopMap.set(beamKey, beamRec)
          } else {
            beamRec.entity.show = !this.ui2Visible
          }

          let footRec = coopMap.get(footKey)
          const ground = Cesium.Cartesian3.fromRadians(carto.longitude, carto.latitude, 0)
          const radius = Math.min(950_000, Math.max(260_000, carto.height * 0.45))
          if (!footRec) {
            const posProp = new Cesium.ConstantPositionProperty(ground)
            const entity = this.viewer.entities.add({
              position: posProp,
              ellipse: {
                semiMajorAxis: radius,
                semiMinorAxis: radius,
                height: 500,
                material: Cesium.Color.fromCssColorString('#06b6d4').withAlpha(0.14),
                outline: true,
                outlineColor: Cesium.Color.fromCssColorString('#38bdf8').withAlpha(0.78),
                outlineWidth: 2,
              },
            })
            footRec = { entity, posProp }
            coopMap.set(footKey, footRec)
          } else {
            footRec.posProp.setValue(ground)
            footRec.entity.show = true
          }
        }
      }

      // Remove only obsolete keys (e.g. switched focus satellite or hidden link)
      for (const [key, rec] of coopMap) {
        if (!activeKeys.has(key)) {
          try { this.viewer.entities.remove(rec.entity) } catch { /* ignore */ }
          coopMap.delete(key)
        }
      }
    },

    // ============ APID 动态归属方法 ============

    /**
     * 获取指定卫星运动就绪所需的 APID 列表（仅 B0/B1/B2 后缀）
     * 运动无需等待所有数据包，只要有 B0、B1、B2 三个 APID 到齐即可
     * @param {string} satelliteId - 卫星 ID
     * @returns {string[]} 如 ['01B0', '01B1', '01B2']
     */
    getRequiredApidsForSatellite(satelliteId) {
      const sat = this.allSatellitesList.find(s => s.id === satelliteId)
      if (sat && sat.apids && sat.apids.length > 0) {
        const allApids = sat.apids.map(a => a.apid)
        // 只取 B0 / B1 / B2 后缀的 APID 作为运动必要条件
        const requiredSuffixes = ['B0', 'B1', 'B2']
        return allApids.filter(apid => {
          const suffix = apid.length >= 2 ? apid.substring(apid.length - 2) : ''
          return requiredSuffixes.includes(suffix)
        }).sort()
      }
      return []
    },

    /**
     * 获取指定卫星的 APID 前缀（从第一个 APID 中提取）
     * 例如：'01B0' → '01', '02B2' → '02'
     * @param {string} satelliteId - 卫星 ID
     * @returns {string} APID 前缀，找不到时返回空字符串
     */
    getApidPrefixForSatellite(satelliteId) {
      const apids = this.getRequiredApidsForSatellite(satelliteId)
      if (apids.length === 0) return ''
      // APID 格式如 '01B0'，取前两个字符作为前缀
      const firstApid = apids[0]
      return firstApid.length >= 2 ? firstApid.substring(0, 2) : ''
    },

    /**
     * 动态生成指定卫星的 APID 分组映射表
     * 根据 APID 后缀（B0/B1/B2）自动归类，参数代号通过 paramConfig 匹配
     * @param {string} satelliteId - 卫星 ID
     * @returns {Object} 如 { '01B0': { name: '卫星-综电遥测', params: [...] }, ... }
     */
    getDisplayApidGroups(satelliteId) {
      const sat = this.allSatellitesList.find(s => s.id === satelliteId)
      if (!sat || !sat.apids || sat.apids.length === 0) return {}

      const prefix = this.getApidPrefixForSatellite(satelliteId)
      if (!prefix) return {}

      // APID 后缀 → 分组名称 + 参数代号前缀匹配规则
      const apidGroupDefs = {
        'B0': { name: '卫星-综电遥测', paramPrefix: 'TMEZD' },
        'B1': { name: '卫星-GNC/轨道与位置遥测', paramPrefix: 'TMEGNC1' },
        'B2': { name: '卫星-姿态遥测', paramPrefix: 'TMEGNC2' }
      }

      const groups = {}
      sat.apids.forEach(apidObj => {
        const apid = apidObj.apid
        // 提取 APID 后缀（最后两个字符），如 '01B0' → 'B0'
        const suffix = apid.length >= 2 ? apid.substring(apid.length - 2) : ''
        const def = apidGroupDefs[suffix]
        if (!def) return

        // 从 paramConfig 中收集属于该分组的参数代号
        const allCodes = this.collectAllParamCodes()
        const matchedParams = allCodes.filter(code =>
          code.startsWith(def.paramPrefix)
        )

        groups[apid] = {
          name: `${sat.satelliteName || satelliteId}-${def.name}`,
          params: matchedParams
        }
      })

      return groups
    },

    getActiveSatelliteIds() {
      return this.allSatellitesList
        .filter(satellite => satellite.visible)
        .map(satellite => satellite.id)
        .filter(id => Boolean(this.getBucketBySatelliteId(id)))
    },

    getActiveBuckets() {
      return [...new Set(this.getActiveSatelliteIds().map(id => this.getBucketBySatelliteId(id)))]
    },

    // ============ WebSocket 服务 ============
    
    initWebSocket() {
      this.telemetryWs = useTelemetryWs({
        wsUrl: WS_URL,
        buckets: () => this.subscribedBuckets,
        autoReconnect: true,
        reconnectInterval: 3000,
        onConnected: () => {
          console.log('✅ WebSocket 已连接:', WS_URL)
          this.wsConnected = true
          this.bucketSyncing = false
          this.bucketSyncError = ''
        },
        onDisconnected: () => {
          console.log('⚠️ WebSocket 连接断开:', WS_URL)
          this.wsConnected = false
          this.bucketSyncing = false
        },
        onError: (err) => {
          console.error('❌ WebSocket 连接错误:', WS_URL, err)
          this.wsConnected = false
          this.bucketSyncing = false
          this.bucketSyncError = 'WebSocket 无法连接'
        },
        onPacket: (packet) => this.handleMissionTelemetryPacket(packet)
      })
    },

    async syncSelectedBucketsToBackend() {
      const buckets = this.getActiveBuckets().filter(bucket => !isLocalSatellite(bucket))
      const floatBucket = this.getBucketBySatelliteId(this.floatSatelliteId)
      if (floatBucket && !isLocalSatellite(floatBucket) && !buckets.includes(floatBucket)) buckets.push(floatBucket)
      this.bucketSyncError = ''

      if ((this.wsConnected || this.bucketSyncing) && buckets.length === this.subscribedBuckets.length
        && buckets.every(bucket => this.subscribedBuckets.includes(bucket))) return

      if (buckets.length === 0) {
        this.subscribedBuckets = []
        this.bucketSyncing = false
        this.telemetryWs?.close()
        this.wsConnected = false
        console.log('ℹ️ 当前未勾选任何已配置 bucket 的卫星，不发起实时订阅')
        return
      }

      this.bucketSyncing = true
      this.wsConnected = false
      this.subscribedBuckets = buckets
      this.telemetryWs?.connect()

    },

    connectLocalTelemetry() {
      if (this.viewInactive || this.stopLocalTelemetry || !this.allSatellitesList.some(item => item.local)) return
      this.stopLocalTelemetry = localTelemetryStream(snapshots => {
        this.localError = ''
        const activeBucket = this.getBucketBySatelliteId(this.activeDataSatelliteId)
        const current = snapshots[this.activeDataSatelliteId] || (activeBucket && snapshots[activeBucket]) || Object.values(snapshots)[0]
        if (current) this.localDatabase = { batch: current.database, queryMs: current.queryMs }
        for (const item of Object.values(snapshots)) {
          const time = item.packets.at(-1)?._TIME
          for (let index = item.packets.findLastIndex(packet => packet._TIME !== time) + 1; index < item.packets.length; index++) {
            this.handleMissionTelemetryPacket(item.packets[index])
          }
        }
      }, error => {
        this.localError = error.message
      })
    },

    resolvePacketBucket(packet) {
      return String(packet?.Satellite || packet?.bucket || packet?.satellite || '').trim()
    },

    resolveSatelliteIdByBucket(bucket) {
      return Object.keys(this.satelliteBuckets).find((id) => this.satelliteBuckets[id] === bucket) || ''
    },

    normalizeTelemetryApid(apid) {
      const normalized = String(apid ?? '')
        .trim()
        .replace(/^0x/i, '')
        .toUpperCase()
      return normalized ? normalized.padStart(4, '0') : ''
    },

    getMotionModeKey() {
      return this.isReplaying ? 'history' : 'realtime'
    },

    createMotionState(bucket) {
      return {
        bucket,
        packetsByApid: {},
        mergedParams: {},
        receivedApids: [],
        ready: false,
        started: false,
        position: null,
        positionSource: '',
        positionSignature: '',
        displayPositionInfo: null,
        derivedOrbitInfo: null,
        lastPacketTime: ''
      }
    },

    ensureMotionState(bucket, mode = 'realtime') {
      if (!this.motionStates[mode]) this.motionStates[mode] = {}
      if (!this.motionStates[mode][bucket]) {
        this.motionStates[mode][bucket] = this.createMotionState(bucket)
      }
      return this.motionStates[mode][bucket]
    },

    resetMotionStates(mode) {
      this.motionStates[mode] = {}
      if (mode === 'history') {
        this.replayParamCacheByBucket = {}
        this.replayParamCache = {}
      }
    },

    addMovementNotice(message) {
      this.movementNotices.unshift({ text: message, time: new Date().toLocaleTimeString() })
      this.movementNotices = this.movementNotices.slice(0, 30)
      console.info(`[卫星运动] ${message}`)
    },

    getMotionStateBySatelliteId(satelliteId, mode = this.getMotionModeKey()) {
      const bucket = this.getBucketBySatelliteId(satelliteId)
      return bucket ? this.motionStates[mode]?.[bucket] : null
    },

    getMovementStatusText(satelliteId) {
      if (!satelliteId) return '未选择卫星'
      const requiredApids = this.getRequiredApidsForSatellite(satelliteId)
      const state = this.getMotionStateBySatelliteId(satelliteId)
      if (!state) return `等待 ${requiredApids.join(' / ')} 数据包`
      if (state.started) return `${this.isReplaying ? '历史' : '实时'}运动已开始（${state.positionSource}）`
      const missing = requiredApids.filter((apid) => !state.receivedApids.includes(apid))
      if (missing.length) return `等待数据包：${missing.join('、')}`
      return '数据包已到齐，等待完整位置向量'
    },

    getMotionStatusClass(satelliteId) {
      return this.getMotionStateBySatelliteId(satelliteId)?.started ? 'motion-running' : 'motion-waiting'
    },

    extractPositionVector(params, satelliteId = '') {
      const prefix = satelliteId ? this.getApidPrefixForSatellite(satelliteId) : ''
      const p = (suffix) => prefix ? `${prefix}${suffix}` : suffix
      const sources = [
        { source: p('B1-GNSS定轨位置'), codes: ['TMEGNC1003', 'TMEGNC1004', 'TMEGNC1005'] },
        { source: p('B2-J2000位置'), codes: ['TMEGNC2075', 'TMEGNC2076', 'TMEGNC2077'] },
        { source: p('B1-目标星轨道预报位置'), codes: ['TMEGNC1009', 'TMEGNC1010', 'TMEGNC1011'] }
      ]
      for (const candidate of sources) {
        const values = candidate.codes.map((code) => {
          const item = params?.[code]
          const raw = item?.value ?? item?.engineeringValue ?? item?.rawValue
          const value = typeof raw === 'string' ? parseFloat(raw) : Number(raw)
          return Number.isFinite(value) ? value : null
        })
        if (values.every((value) => value !== null)) {
          return { source: candidate.source, x: values[0], y: values[1], z: values[2] }
        }
      }
      return null
    },

    getParamEngineeringNumber(params, paramCode) {
      const item = params?.[paramCode]
      const raw = item?.value ?? item?.engineeringValue ?? item?.rawValue
      if (raw === undefined || raw === null || raw === '') return null
      const value = typeof raw === 'string' ? Number.parseFloat(raw) : Number(raw)
      return Number.isFinite(value) ? value : null
    },

    getValidParamEntries(params = {}) {
      return Object.entries(params).filter(([, item]) => {
        if (!item || typeof item !== 'object') return false
        const value = item.value ?? item.engineeringValue ?? item.rawValue
        return value !== undefined && value !== null && value !== ''
      })
    },

    extractOrbitStateVector(params, satelliteId = '') {
      const prefix = satelliteId ? this.getApidPrefixForSatellite(satelliteId) : ''
      const p = (suffix) => prefix ? `${prefix}${suffix}` : suffix
      const definitions = [
        {
          source: p('B2-J2000状态'),
          position: ['TMEGNC2075', 'TMEGNC2076', 'TMEGNC2077'],
          velocity: ['TMEGNC2078', 'TMEGNC2079', 'TMEGNC2080']
        },
        {
          source: p('B1-GNSS定轨状态'),
          position: ['TMEGNC1003', 'TMEGNC1004', 'TMEGNC1005'],
          velocity: ['TMEGNC1006', 'TMEGNC1007', 'TMEGNC1008']
        },
        {
          source: p('B1-轨道预报接收状态'),
          position: ['TMEGNC1113', 'TMEGNC1114', 'TMEGNC1115'],
          velocity: ['TMEGNC1116', 'TMEGNC1117', 'TMEGNC1118']
        }
      ]

      for (const definition of definitions) {
        const r = definition.position.map((code) => this.getParamEngineeringNumber(params, code))
        const velocity = definition.velocity.map((code) => this.getParamEngineeringNumber(params, code))
        if (r.every((value) => value !== null) && velocity.every((value) => value !== null)) {
          return { source: definition.source, r, velocity }
        }
      }
      return null
    },

    deriveOrbitInformation(params, packetTime = '', satelliteId = '') {
      const vector = this.extractOrbitStateVector(params, satelliteId)
      if (!vector) return null

      const [x, y, z] = vector.r
      const [vx, vy, vz] = vector.velocity
      const hx = y * vz - z * vy
      const hy = z * vx - x * vz
      const hz = x * vy - y * vx
      const h = Math.sqrt(hx * hx + hy * hy + hz * hz)
      if (!Number.isFinite(h) || h === 0) return null

      const inclinationDeg = Cesium.Math.toDegrees(Math.acos(Math.min(1, Math.max(-1, hz / h))))
      let periodText = '--'

      const rMagnitude = Math.sqrt(x * x + y * y + z * z)
      const vSquared = vx * vx + vy * vy + vz * vz
      const mu = 3.986004418e14
      const inverseA = 2 / rMagnitude - vSquared / mu
      if (Number.isFinite(inverseA) && inverseA > 0) {
        const semiMajorAxis = 1 / inverseA
        const periodSeconds = 2 * Math.PI * Math.sqrt(Math.pow(semiMajorAxis, 3) / mu)
        if (Number.isFinite(periodSeconds) && periodSeconds >= 600 && periodSeconds <= 172800) {
          periodText = periodSeconds >= 7200
            ? `${(periodSeconds / 3600).toFixed(2)}小时`
            : `${(periodSeconds / 60).toFixed(2)}分钟`
        }
      }

      return {
        orbitType: `${vector.source}派生`,
        inclination: `${inclinationDeg.toFixed(4)}°`,
        orbitPeriod: periodText,
        lastUpdated: packetTime || null,
        rawInclination: inclinationDeg
      }
    },

    mergePacketByApid(bucket, packet, mode = 'realtime') {
      const apid = this.normalizeTelemetryApid(packet?._APID)
      if (!apid) {
        console.warn('遥测包缺少 _APID，无法按参数定义表归并:', packet)
        return null
      }

      const satelliteId = this.resolveSatelliteIdByBucket(bucket)
      const requiredApids = satelliteId ? this.getRequiredApidsForSatellite(satelliteId) : []

      const state = this.ensureMotionState(bucket, mode)
      state.packetsByApid[apid] = packet
      state.lastPacketTime = packet?._TIME || packet?.time || state.lastPacketTime

      this.getValidParamEntries(packet?._PARAMS || {}).forEach(([paramCode, paramData]) => {
        state.mergedParams[paramCode] = paramData
      })
      state.receivedApids = Object.keys(state.packetsByApid).sort()

      const derivedOrbitInfo = this.deriveOrbitInformation(state.mergedParams, state.lastPacketTime, satelliteId)
      if (derivedOrbitInfo) {
        state.derivedOrbitInfo = derivedOrbitInfo
        if (satelliteId) this.orbitInfos[satelliteId] = { ...derivedOrbitInfo }
      }

      const vector = this.extractPositionVector(packet?._PARAMS || {}, satelliteId) || this.extractPositionVector(state.mergedParams, satelliteId)
      const hasRequiredApids = requiredApids.length > 0 && requiredApids.every((required) => state.receivedApids.includes(required))
      state.ready = hasRequiredApids && Boolean(vector)
      if (vector) {
        state.position = vector
        state.positionSource = vector.source
      }

      if (mode === 'realtime') {
        if (!this.latestTelemetryPacketsByBucketAndApid[bucket]) this.latestTelemetryPacketsByBucketAndApid[bucket] = {}
        this.latestTelemetryPacketsByBucketAndApid[bucket][apid] = packet
        this.receivedApidsByBucket[bucket] = [...state.receivedApids]
      }

      return {
        ...packet,
        Satellite: bucket,
        _APID: apid,
        _APIDS: [...state.receivedApids],
        _PARAMS: { ...state.mergedParams },
        _PACKETS_BY_APID: { ...state.packetsByApid },
        _MOTION_READY: state.ready,
        _MOTION_MODE: mode,
        _MOTION_SOURCE: state.positionSource
      }
    },
    
    handleMissionTelemetryPacket(packet) {
      if (!packet || packet.type === 'CMD') return
      const bucket = this.resolvePacketBucket(packet)
      if (!bucket) {
        console.warn('收到无 Satellite/bucket 标识的遥测包:', packet)
        return
      }
      const mergedPacket = this.mergePacketByApid(bucket, packet, 'realtime')
      if (!mergedPacket) return
      this.latestTelemetryPacketsByBucket[bucket] = mergedPacket

      const satelliteId = this.resolveSatelliteIdByBucket(bucket)
      if (satelliteId && !this.isReplaying) this.applyMotionPacketToModel(mergedPacket, satelliteId, 'realtime')

      if (this.getBucketBySatelliteId(this.selectedSatellite) === bucket && !this.isReplaying) {
        this.latestTelemetryPacket = mergedPacket
        this.collectParamNamesFromPacket(mergedPacket)
      }

      const state = this.motionStates.realtime?.[bucket]
      if (satelliteId && state && !this.isReplaying) this.sendRealtimePositionToFloat(satelliteId, bucket, state)
    },

    collectParamNamesFromPacket(packet) {
      if (!packet?._PARAMS) return
      Object.entries(packet._PARAMS).forEach(([paramCode, paramData]) => {
        if (paramData?.paramName) this.paramNameMap[paramCode] = paramData.paramName
      })
    },

    getPacketParamNumber(packet, paramCode) {
      const item = packet?._PARAMS?.[paramCode]
      const raw = item?.value ?? item?.engineeringValue ?? item?.rawValue
      const value = typeof raw === 'string' ? parseFloat(raw) : Number(raw)
      return Number.isFinite(value) ? value : null
    },

    applyQuaternionToModel(satelliteId, params) {
      const quatConfig = this.paramConfig?.attitudeParams?.quaternion
      if (!quatConfig) return

      const q0 = this.getParamEngineeringNumber(params, quatConfig.q0)
      const q1 = this.getParamEngineeringNumber(params, quatConfig.q1)
      const q2 = this.getParamEngineeringNumber(params, quatConfig.q2)
      const q3 = this.getParamEngineeringNumber(params, quatConfig.q3)

      if (q0 === null || q1 === null || q2 === null || q3 === null) return

      const quat = new Cesium.Quaternion(q1, q2, q3, q0)
      updateModelOrientation(satelliteId, quat)
    },

    applyMotionPacketToModel(packet, satelliteId, mode, force = false, silent = false, options = {}) {
      if (mode === 'realtime' && this.allSatellitesList.find(item => item.id === satelliteId)?.hasSceneOrbit) {
        return
      }
      const bucket = this.resolvePacketBucket(packet)
      const state = this.ensureMotionState(bucket, mode)
      const requiredApids = satelliteId ? this.getRequiredApidsForSatellite(satelliteId) : []

      const currentVector = this.extractPositionVector(packet?._PARAMS || {}, satelliteId)
      if (currentVector) {
        state.position = currentVector
        state.positionSource = currentVector.source
        state.ready = requiredApids.length > 0 && requiredApids.every((required) => state.receivedApids.includes(required))
      }

      if (!state.ready || !state.position) return

      const meter = (value) => !isLocalSatellite(bucket) && Math.abs(value) < 100000 ? value * 1000 : value
      const signature = `${state.position.x}|${state.position.y}|${state.position.z}`

      if (!force && state.started && signature === state.positionSignature) return

      // 本星位置 (J2000 ECI, 单位米)
      const j2000Position = new Cesium.Cartesian3(
        meter(state.position.x),
        meter(state.position.y),
        meter(state.position.z)
      )

      // ============ J2000(ICRF) → ECEF 坐标转换 ============
      // 卫星遥测数据是 J2000 地心惯性系坐标，Cesium 使用 ECEF 地心地固系。
      // 通过数据包的 _TIME 观测时刻计算地球自转旋转矩阵进行转换。
      const packetTime = packet?._TIME || packet?.time || state.lastPacketTime
      const observationTime = parseTimeToJulian(packetTime)
      const cesiumTime = observationTime || Cesium.JulianDate.now()

      const { position: ecefPosition } = j2000ToEcef(
        j2000Position,
        null,
        cesiumTime
      )

      const isSeeking = Boolean(options.isSeeking)
      const durationMs = mode === 'history'
        ? Math.max(30, Math.round(this.getReplayIntervalMs() * 0.9))
        : 850

      updateRealtimeModelPosition(
        satelliteId,
        ecefPosition,
        cesiumTime,
        mode === 'history'
          ? `历史回放-${state.positionSource}`
          : isLocalSatellite(bucket) ? '本地数据库轨道遥测' : `实时遥测-${state.positionSource}`,
        {
          animate: !isSeeking,
          durationMs,
          appendTrail: options.appendTrail !== false
        }
      )

      this.applyQuaternionToModel(satelliteId, state.mergedParams)
      if (isLocalSatellite(bucket) && this.allSatellitesList.find(item => item.id === satelliteId)?.visible) {
        setModelVisibility(satelliteId, true)
      }

      state.positionSignature = signature
      const cartographic = Cesium.Cartographic.fromCartesian(ecefPosition)

      state.displayPositionInfo = {
        lonStr: `${Cesium.Math.toDegrees(cartographic.longitude).toFixed(6)}°`,
        latStr: `${Cesium.Math.toDegrees(cartographic.latitude).toFixed(6)}°`,
        heightStr: `${cartographic.height.toFixed(2)}m`
      }
      if (mode === 'realtime' && isLocalSatellite(bucket) && !this.localPositionFocused
        && satelliteId === this.selectedSatellite && this.viewer.scene.mode === Cesium.SceneMode.SCENE3D) {
        this.localPositionFocused = true
        this.initialDestination = Cesium.Cartesian3.fromRadians(cartographic.longitude, cartographic.latitude, 18_000_000)
        this.viewer.camera.setView({ destination: this.initialDestination, orientation: this.initialOrientation })
      }

      if (!state.started) {
        state.started = true
        if (!silent) {
          this.addMovementNotice(
            `${satelliteId} ${mode === 'history' ? '历史运动回放' : '实时运动'}开始；` +
            `已收到 ${state.receivedApids.join(' / ')}，坐标源：${state.positionSource}`
          )
        }
      }

      this.positionInfoBySatellite[satelliteId] = { ...state.displayPositionInfo }

      if (this.selectedSatellite === satelliteId) {
        this.positionInfo = { ...state.displayPositionInfo }
      }

    },

    sendRealtimePositionToFloat(satelliteId, bucket, state) {
      if (!this.floatWindow || this.floatWindow.closed) return
      // 将 mergedParams 序列化为可跨窗口传递的纯数据
      const params = {}
      Object.entries(state.mergedParams || {}).forEach(([code, data]) => {
        params[code] = {
          value: data?.value ?? data?.engineeringValue ?? data?.rawValue,
          engineeringValue: data?.engineeringValue ?? data?.value,
          paramName: data?.paramName || ''
        }
      })
      this.floatWindow.postMessage({
        type: 'realtime:sync',
        bucket,
        satelliteId,
        params,
        source: state.positionSource,
        position: state.position
          ? { x: state.position.x, y: state.position.y, z: state.position.z }
          : null,
        time: state.lastPacketTime || new Date().toISOString()
      }, window.location.origin)
    },
    
    async loadLocalDbStats() {
      try {
        const res = await platformFetch('/api/telemetry/local/stats')
        if (res.ok) this.localDbStats = await res.json()
      } catch {
        // Non-blocking optional metric read
      }
    },

    async runDbBenchmark() {
      if (this.benchmarkRunning) return
      this.benchmarkRunning = true
      this.benchmarkError = ''
      try {
        const res = await platformFetch('/api/telemetry/local/benchmark?samples=10000&batchSize=500', { method: 'POST' })
        if (!res.ok) {
          const text = await res.text().catch(() => '')
          throw new Error(text || `HTTP ${res.status}`)
        }
        this.benchmarkResult = await res.json()
        void this.loadLocalDbStats()
      } catch (err) {
        this.benchmarkError = `压测失败：${err.message || err}`
      } finally {
        this.benchmarkRunning = false
      }
    },

    getActiveDataSatellite() {
      // UI2 模式下使用下拉条选中的卫星，UI1 模式下使用左侧列表选中的卫星
      return this.ui2Visible ? this.currentViewSatellite : this.selectedSatellite
    },

    getValueByCode(paramCode) {
      const satelliteId = this.getActiveDataSatellite()
      const bucket = this.getBucketBySatelliteId(satelliteId)
      if (!bucket) return null

      const state = this.motionStates.realtime?.[bucket]
      const paramData = state?.mergedParams?.[paramCode]
      if (!paramData) return null

      const value = paramData.value ?? paramData.engineeringValue ?? paramData.rawValue
      return value !== undefined && value !== null && value !== '' ? value : null
    },

    getConfiguredUnit(paramCode) {
      if (!paramCode) return ''
      return paramConfigManager.getParamUnit(paramCode) || ''
    },

    getCurrentReceivedApids() {
      const bucket = this.getBucketBySatelliteId(this.selectedSatellite)
      return bucket ? (this.receivedApidsByBucket[bucket] || []) : []
    },

    getPacketByApid(apid) {
      const bucket = this.getBucketBySatelliteId(this.selectedSatellite)
      const key = this.normalizeTelemetryApid(apid)
      return bucket && key ? (this.latestTelemetryPacketsByBucketAndApid[bucket]?.[key] || null) : null
    },

    // ============ 遥测服务相关方法 ============
    
    async initTelemetryService() {
      this.telemetryService = {
        cache: new Map(),
        getSync: (paramCode) => {
          if (this.paramNameMap[paramCode]) {
            return { param_name: this.paramNameMap[paramCode] }
          }
          return null
        },
        getParamNameByCode: (paramCode) => {
          return this.paramNameMap[paramCode] || paramCode
        },
        isCached: (paramCode) => {
          return !!this.paramNameMap[paramCode]
        },
        getByteOffsetSync: () => null,
        clearCache: () => {
          Object.keys(this.paramNameMap).forEach(key => {
            delete this.paramNameMap[key]
          })
        },
        getCacheStats: () => ({ size: Object.keys(this.paramNameMap).length, isInitialized: true })
      }
      console.log('✅ 遥测服务初始化完成')
    },
    
    async preloadAllParams() {
      console.log(`📦 参数将通过 WebSocket 动态获取`)
      this.paramsLoaded = true
      this.paramsLoading = false
    },
    
    collectAllParamCodes() {
      const codes = new Set()
      const config = this.paramConfig
      if (config) {
        config.detailPanel?.params?.forEach(c => codes.add(c))
        Object.values(config.temperatureGauges || {}).forEach(c => codes.add(c))
        config.propulsionSystem?.pressure?.forEach(c => codes.add(c))
        if (config.propulsionSystem?.propellantCapacity) codes.add(config.propulsionSystem.propellantCapacity)
        if (config.propulsionSystem?.propellantTemperature) codes.add(config.propulsionSystem.propellantTemperature)
        const quatConfig = config.attitudeParams?.quaternion
        if (quatConfig) Object.values(quatConfig).forEach(c => codes.add(c))
        config.orbitParams?.params?.forEach(c => codes.add(c))
        if (config.lineChart?.param1) codes.add(config.lineChart.param1)
        if (config.lineChart?.param2) codes.add(config.lineChart.param2)
        if (config.positionParams?.x) codes.add(config.positionParams.x)
        if (config.positionParams?.y) codes.add(config.positionParams.y)
        if (config.positionParams?.z) codes.add(config.positionParams.z)
        config.satelliteViewPanel?.params?.forEach(c => codes.add(c))
      }
      if (this.ui1ChartParamCode) codes.add(this.ui1ChartParamCode)
      return Array.from(codes).filter(code => code)
    },

    startCacheRefreshTimer() {
      // 简化版，不需要定时刷新
    },
    
    logPerformanceStats() {
      console.log('📊 参数名称缓存统计:', Object.keys(this.paramNameMap).length, '个参数')
    },
    
    // ============ 核心方法：获取参数显示名称 ============
    
    getParamDisplayName(paramCode) {
      if (!paramCode) return '未知参数'

      let paramName = null
      if (this.paramNameMap[paramCode]) {
        paramName = this.paramNameMap[paramCode]
      } else if (this.latestTelemetryPacket &&
          this.latestTelemetryPacket._PARAMS &&
          this.latestTelemetryPacket._PARAMS[paramCode] &&
          this.latestTelemetryPacket._PARAMS[paramCode].paramName) {
        paramName = this.latestTelemetryPacket._PARAMS[paramCode].paramName
        this.paramNameMap[paramCode] = paramName
      } else {
        paramName = paramCode
      }

      return paramName
    },
    
    getActualTelemetryValue(paramCode) {
      if (!paramCode) return null
      const value = this.isReplaying && this.replayParamCache[paramCode] !== undefined
        ? this.replayParamCache[paramCode]
        : this.getValueByCode(paramCode)
      return typeof value === 'number' && !Number.isFinite(value) ? null : value
    },

    getDisplayTelemetryValue(paramCode) {
      if (!paramCode) return '加载中...'
      const value = this.getActualTelemetryValue(paramCode)
      if (typeof value === 'number') return value.toFixed(2)
      return value ?? '等待数据...'
    },
    
    getEngineeringValue(paramCode) {
      return this.getDisplayTelemetryValue(paramCode)
    },

    getValueWithUnit(paramCode) {
      const value = this.getDisplayTelemetryValue(paramCode)
      if (value === '加载中...' || value === '等待数据...') return value
      const unit = this.latestTelemetryPacket?._PARAMS?.[paramCode]?.unit || this.getConfiguredUnit(paramCode)
      return unit ? `${value} ${unit}` : value
    },
    
    getEngineeringValueRaw(paramCode) {
      const numberValue = Number.parseFloat(this.getActualTelemetryValue(paramCode))
      return Number.isFinite(numberValue) ? numberValue : null
    },

    getByteOffsetSync(_paramCode) {
      return 0
    },
    
    getParamPercentage(paramCode) {
      const value = this.getDisplayTelemetryValue(paramCode)
      if (value === '加载中...' || value === '等待数据...') return 0
      const numValue = parseFloat(value)
      if (isNaN(numValue)) return 0
      const range = paramConfigManager.getParamRange(paramCode)
      const percentage = ((numValue - range.min) / (range.max - range.min)) * 100
      return Math.min(100, Math.max(0, percentage))
    },
    
    getParamPercentageForAngle(paramCode) {
      const value = this.getDisplayTelemetryValue(paramCode)
      if (value === '加载中...' || value === '等待数据...') return 0
      const numValue = parseFloat(value)
      if (isNaN(numValue)) return 0
      const fraction = Math.abs(numValue) / 360
      return Math.min(100, Math.max(0, fraction * 100))
    },
    
    getParamColor(paramCode) {
      const percentage = this.getParamPercentage(paramCode)
      if (percentage < 30) return '#2196F3'
      if (percentage < 60) return '#4CAF50'
      if (percentage < 85) return '#FF9800'
      return '#F44336'
    },
    
    getParamDasharray(paramCode) {
      const percentage = this.getParamPercentage(paramCode)
      const circumference = 2 * Math.PI * 15.9155
      const dashLength = (percentage / 100) * circumference
      const gapLength = circumference - dashLength
      return `${dashLength} ${gapLength}`
    },
    
    isParamLoading(paramCode) {
      const value = this.getDisplayTelemetryValue(paramCode)
      return value === '加载中...' || value === '等待数据...'
    },
    
    getParamName(paramCode) { return this.getParamDisplayName(paramCode) },
    
    // ============ 历史查询与回放方法 ============
    
    setQuickTime(hours) {
      const now = new Date()
      const start = new Date(now.getTime() - hours * 60 * 60 * 1000)
      this.historyQueryForm.endDate = this.formatDate(now)
      this.historyQueryForm.endTime = this.formatTime(now)
      this.historyQueryForm.startDate = this.formatDate(start)
      this.historyQueryForm.startTime = this.formatTime(start)
    },
    
    formatDate(date) {
      const year = date.getFullYear()
      const month = String(date.getMonth() + 1).padStart(2, '0')
      const day = String(date.getDate()).padStart(2, '0')
      return `${year}-${month}-${day}`
    },
    
    formatTime(date) {
      const hours = String(date.getHours()).padStart(2, '0')
      const minutes = String(date.getMinutes()).padStart(2, '0')
      const seconds = String(date.getSeconds()).padStart(2, '0')
      return `${hours}:${minutes}:${seconds}`
    },
    
    formatShortTime(timeStr) {
      if (!timeStr) return ''
      try {
        const date = new Date(timeStr)
        if (!isNaN(date.getTime())) {
          return `${date.getMonth()+1}/${date.getDate()} ${date.getHours().toString().padStart(2,'0')}:${date.getMinutes().toString().padStart(2,'0')}:${date.getSeconds().toString().padStart(2,'0')}`
        }
        return timeStr
      } catch { return timeStr }
    },

    formatHistoryApidStats() {
      const entries = Object.entries(this.historyQueryApidStats || {})
      if (entries.length === 0) return '无'
      return entries
        .sort(([a], [b]) => a.localeCompare(b))
        .map(([apid, count]) => `${apid}(${count})`)
        .join('、')
    },

    getReplayPacketTime(index) {
      const packet = this.replayDataList[index]
      return packet ? this.formatShortTime(packet._TIME || packet.time) : ''
    },

    getReplayIntervalMs() {
      // 浏览器 setInterval 最小分辨率约 4ms（前台标签页），地板由此决定
      // 最大有效倍速 = replayBaseIntervalMs / 4 = 1000/4 = 250×
      const speed = Number(this.replaySpeed) > 0 ? Number(this.replaySpeed) : 1
      return Math.max(4, Math.round(this.replayBaseIntervalMs / speed))
    },

    sendReplayMessage(msg) {
      if (this.floatWindow && !this.floatWindow.closed) {
        try {
          this.floatWindow.postMessage(msg, window.location.origin)
        } catch (e) {
          console.error('[postMessage 失败] type:', msg.type, '错误:', e.message)
          // 逐个属性测试，定位不可克隆的值
          for (const key of Object.keys(msg)) {
            try {
              this.floatWindow.postMessage({ [key]: msg[key] }, window.location.origin)
            } catch (inner) {
              const raw = msg[key]
              const sample = raw !== null && typeof raw === 'object'
                ? (Array.isArray(raw) ? `Array(${raw.length})` : `Object(${Object.keys(raw).length})`)
                : typeof raw
              console.error(`  └─ 问题属性 "${key}" [${sample}] 无法克隆:`, raw)
              // 尝试用 JSON 深拷贝替换该属性
              try {
                msg[key] = JSON.parse(JSON.stringify(raw))
                console.log(`  └─ 已用 JSON 序列化修复属性 "${key}"`)
              } catch (jsonErr) {
                console.error(`  └─ JSON 修复也失败: ${jsonErr.message}，已置空`)
                msg[key] = null
              }
            }
          }
          // 重试修复后的消息
          try {
            this.floatWindow.postMessage(msg, window.location.origin)
            if (this.replayPerfEnabled) {
              this.addMovementNotice('⚠ postMessage 数据中包含不可克隆值，已自动修复')
            }
          } catch (retryErr) {
            console.error('[postMessage] 修复后仍失败:', retryErr.message)
          }
        }
      }
    },

    sendReplayCurrentState() {
      const historyStates = this.motionStates?.history || {}
      Object.keys(this.replayParamCacheByBucket).forEach((bucket) => {
        const state = historyStates[bucket]
        this.sendReplayMessage({
          type: 'replay:frame',
          bucket,
          params: JSON.parse(JSON.stringify(this.replayParamCacheByBucket[bucket] || {})),
          apids: state?.receivedApids || [],
          time: this.currentReplayTime,
          index: this.replayIndex + 1,
          total: this.replayDataList.length
        })
      })
    },

    async executeHistoryQuery() {
      const startDateTime = this.historyQueryForm.startDate && this.historyQueryForm.startTime
        ? `${this.historyQueryForm.startDate}T${this.historyQueryForm.startTime}` : ''
      const endDateTime = this.historyQueryForm.endDate && this.historyQueryForm.endTime
        ? `${this.historyQueryForm.endDate}T${this.historyQueryForm.endTime}` : ''

      if (!startDateTime || !endDateTime) {
        alert('请选择开始时间和结束时间')
        return
      }
      if (new Date(startDateTime) >= new Date(endDateTime)) {
        alert('开始时间必须早于结束时间')
        return
      }

      const selectedBucket = this.getBucketBySatelliteId(this.getActiveDataSatellite())
      let buckets = []

      if (this.historyQueryAllVisibleSatellites) {
        buckets = this.getActiveBuckets()
        if (buckets.length === 0 && selectedBucket) buckets = [selectedBucket]
      } else if (selectedBucket) {
        buckets = [selectedBucket]
      }

      if (buckets.length === 0) {
        alert('请先选择一颗已配置 bucket 的卫星')
        return
      }

      this.historyQueryLoading = true
      this.historyQueryExecuted = true
      this.historyQueryBuckets = [...buckets]
      this.historyQueryApidStats = {}

      console.log('[历史查询] 当前选中卫星:', this.selectedSatellite)
      console.log('[历史查询] 实际查询 buckets:', buckets)
      console.log('[历史查询] 时间范围:', startDateTime, '~', endDateTime)

      try {
        const local = buckets.filter(isLocalSatellite)
        const remote = buckets.filter(bucket => !isLocalSatellite(bucket))
        const end = Date.parse(endDateTime)
        const start = Date.parse(startDateTime)
        if (local.length && end - start > 3_600_000) {
          throw new Error('本地数据库每次最多回放 1 小时，请缩短查询范围。')
        }
        const reads = local.map(bucket => readLocalHistory(bucket, start, end).then(item => item.packets))
        if (remote.length) {
          const params = new URLSearchParams({ startTime: startDateTime, endTime: endDateTime, buckets: remote.join(',') })
          reads.push(platformFetch(HISTORY_QUERY_ENDPOINT + '?' + params).then(response => {
            if (!response.ok) throw new Error('HTTP ' + response.status)
            return response.json()
          }))
        }
        const result = (await Promise.all(reads)).flat()

        if (!Array.isArray(result)) {
          alert('后端返回格式异常，期望返回数组')
          this.historyQueryResult = []
          return
        }

        this.historyQueryResult = result
          .filter((packet) => packet && packet._PARAMS && Object.keys(packet._PARAMS).length > 0)
          .map((packet) => ({
            ...packet,
            _APID: this.normalizeTelemetryApid(packet._APID)
          }))
          .sort((a, b) => new Date(a._TIME || a.time || 0).getTime() - new Date(b._TIME || b.time || 0).getTime())

        this.historyQueryApidStats = this.historyQueryResult.reduce((stats, packet) => {
          const apid = packet._APID || 'UNKNOWN'
          stats[apid] = (stats[apid] || 0) + 1
          return stats
        }, {})

        console.log('[历史查询] 后端原始返回数量:', result.length)
        console.log('[历史查询] 有效数据包数量:', this.historyQueryResult.length)
        console.log('[历史查询] APID 统计:', this.historyQueryApidStats)

        if (this.historyQueryResult.length > 0) {
          const summary = this.formatHistoryApidStats()
          this.addMovementNotice(`历史查询完成；bucket=${buckets.join(', ')}；APID=${summary}`)
          this.startFullReplay()
          this.closeHistoryDialog()
        } else {
          alert('未查询到数据，请调整时间范围')
        }
      } catch (error) {
        console.error('历史查询失败：', error)
        alert('历史查询失败：' + error.message)
        this.historyQueryResult = []
      } finally {
        this.historyQueryLoading = false
      }
    },
    
    startFullReplay() {
      this.clearReplayTimer()
      if (this.historyQueryResult.length === 0) return

      this.replayDataList = this.applySkipModeFilter()
      this.replayIndex = 0
      this.replayPerfSamples = []
      this.replayPerfDetailed = []
      this.isReplaying = true
      this.replayPaused = false
      this.replayReachedEnd = false
      const requiredApids = this.getRequiredApidsForSatellite(this.selectedSatellite)
      const apidHint = requiredApids.length > 0 ? requiredApids.join(' / ') : '等待APID数据'
      this.addMovementNotice(`进入历史运动回放模式：${this.historyQueryBuckets.join(', ')}；运动需 ${apidHint} 到齐；查询结果 ${this.formatHistoryApidStats()}`)

      this.sendReplayMessage({
        type: 'replay:start',
        speed: this.replaySpeed,
        totalFrames: this.replayDataList.length,
        buckets: this.historyQueryBuckets,
        timeRange: {
          start: this.formatShortTime(this.historyQueryResult[0]?._TIME || this.historyQueryResult[0]?.time),
          end: this.formatShortTime(this.historyQueryResult[this.historyQueryResult.length - 1]?._TIME || this.historyQueryResult[this.historyQueryResult.length - 1]?.time)
        }
      })

      this.rebuildReplayToIndex(0)
      this.sendReplayCurrentState()
      this.startReplayTimer()
    },

    clearReplayTimer() {
      if (this.replayTimer) {
        clearInterval(this.replayTimer)
        this.replayTimer = null
      }
    },

    startReplayTimer() {
      this.clearReplayTimer()
      if (!this.isReplaying || this.replayPaused || this.replayDataList.length === 0) return

      this.replayTimer = setInterval(() => {
        if (this.replayIndex < this.replayDataList.length - 1) {
          this.replayIndex++
          this.updateReplayData(this.replayIndex)
        } else {
          this.pauseReplay(true)
        }
      }, this.getReplayIntervalMs())
    },

    pauseReplay(reachedEnd = false) {
      this.clearReplayTimer()
      this.replayPaused = true
      this.replayReachedEnd = reachedEnd
      if (reachedEnd) {
        this.addMovementNotice('历史运动回放已到达末尾，可拖动时间滑动条回看，或点击继续播放从头开始')
      }
    },

    toggleReplayPlayback() {
      if (this.replayDataList.length === 0) return

      if (!this.replayPaused) {
        this.pauseReplay(false)
        return
      }

      if (this.replayIndex >= this.replayDataList.length - 1) {
        this.seekReplayIndex(0)
      }
      this.replayPaused = false
      this.replayReachedEnd = false
      this.startReplayTimer()
    },

    handleReplaySpeedChange() {
      if (this.isReplaying && !this.replayPaused) {
        this.startReplayTimer()
      }
      this.reportReplayPerf()
      this.addMovementNotice(`历史回放速度已调整为 ${this.replaySpeed}×（${this.getReplayIntervalMs()} ms/包）`)
    },

    handleSkipMultiplierChange() {
      // 跳点 ×1 = 关闭；其他值自动开启
      if (this.isReplaying && this.historyQueryResult.length > 0) {
        this.addMovementNotice(`跳点模式 ${this.skipModeMultiplier > 1 ? '已开启' : '已关闭'}：×${this.skipModeMultiplier}（每组含 B0/B1/B2 三元组）`)
        this.stopReplay()
        this.startFullReplay()
      }
    },

    applySkipModeFilter() {
      const multiplier = this.skipModeMultiplier
      const source = [...this.historyQueryResult]

      if (multiplier <= 1) return source

      const requiredApids = this.getRequiredApidsForSatellite(this.selectedSatellite)
      if (requiredApids.length === 0) return source

      // 1. 只保留 B0/B1/B2 包
      const bPackets = source.filter(p => {
        const apid = this.normalizeTelemetryApid(p._APID)
        return requiredApids.includes(apid)
      })

      if (bPackets.length === 0) {
        this.addMovementNotice('跳点模式：未找到 B0/B1/B2 数据包，回退到原始数据')
        return source
      }

      // 2. 时间排序
      bPackets.sort((a, b) =>
        new Date(a._TIME || a.time || 0).getTime() - new Date(b._TIME || b.time || 0).getTime()
      )

      // 3. 按 APID 后缀分 3 队
      const queues = { B0: [], B1: [], B2: [] }
      bPackets.forEach(p => {
        const apid = this.normalizeTelemetryApid(p._APID)
        const suffix = apid.length >= 2 ? apid.substring(apid.length - 2) : ''
        if (queues[suffix]) queues[suffix].push(p)
      })
      const qB0 = queues.B0.sort((a, b) => new Date(a._TIME || a.time || 0) - new Date(b._TIME || b.time || 0))
      const qB1 = queues.B1.sort((a, b) => new Date(a._TIME || a.time || 0) - new Date(b._TIME || b.time || 0))
      const qB2 = queues.B2.sort((a, b) => new Date(a._TIME || a.time || 0) - new Date(b._TIME || b.time || 0))

      // 4. Zip 配对成三元组
      const minLen = Math.min(qB0.length, qB1.length, qB2.length)
      if (minLen === 0) {
        this.addMovementNotice(`跳点模式：B0(${qB0.length})/B1(${qB1.length})/B2(${qB2.length}) 缺数据，回退到原始数据`)
        return source
      }

      const groups = []
      for (let i = 0; i < minLen; i++) {
        groups.push([
          qB0[i], qB1[i], qB2[i]
        ].sort((a, b) =>
          new Date(a._TIME || a.time || 0).getTime() - new Date(b._TIME || b.time || 0).getTime()
        ))
      }

      // 5. 按倍数跳组
      const selectedGroups = groups.filter((_, idx) => idx % multiplier === 0)

      // 6. 展平
      const result = selectedGroups.flat()

      this.addMovementNotice(
        `跳点模式 ×${multiplier}：B0(${qB0.length})/B1(${qB1.length})/B2(${qB2.length}) → ${groups.length}组 → ${selectedGroups.length}组(${result.length}包)`
      )

      return result
    },

    reportReplayPerf() {
      const samples = this.replayPerfSamples
      if (samples.length === 0) return
      const len = samples.length
      const sum = samples.reduce((a, b) => a + b, 0)
      const avg = sum / len
      const max = Math.max(...samples)
      const min = Math.min(...samples)
      const sorted = [...samples].sort((a, b) => a - b)
      const p50 = sorted[Math.floor(len * 0.5)]
      const p95 = sorted[Math.floor(len * 0.95)]
      const p99 = sorted[Math.floor(len * 0.99)]
      // 超过 4ms（当前间隔地板）的帧占比
      const over4ms = samples.filter(s => s > 4).length
      const over4msPct = ((over4ms / len) * 100).toFixed(1)
      const intervalMs = this.getReplayIntervalMs()

      console.log(`[回放性能] ${len}帧 @ ${this.replaySpeed}×（间隔 ${intervalMs}ms）| avg:${avg.toFixed(2)}ms p50:${p50.toFixed(2)}ms p95:${p95.toFixed(2)}ms p99:${p99.toFixed(2)}ms max:${max.toFixed(2)}ms | 超4ms: ${over4ms}/${len} (${over4msPct}%) ${intervalMs < avg ? '⚠帧耗时>间隔，可能掉帧' : '✓'}`)

      // 如果开启了性能测试模式，生成详细报告并下载
      if (this.replayPerfEnabled && this.replayPerfDetailed.length > 0) {
        this.downloadPerfReport(sorted, { avg, min, max, p50, p95, p99, len, over4msPct, intervalMs })
      }

      this.replayPerfSamples = []
      this.replayPerfDetailed = []
    },

    toggleReplayPerf() {
      this.replayPerfEnabled = !this.replayPerfEnabled
      if (this.replayPerfEnabled) {
        this.replayPerfDetailed = []
        this.addMovementNotice('🧪 性能测试模式已开启，将记录每帧详细耗时')
      } else {
        this.addMovementNotice('🧪 性能测试模式已关闭')
      }
    },

    downloadPerfReport(sortedDurations, stats) {
      const detailed = this.replayPerfDetailed
      const now = new Date()
      const dateStr = now.toISOString().replace('T', ' ').substring(0, 19)

      // 构建报告内容
      let report = ''
      report += '='.repeat(70) + '\n'
      report += '          历史回放性能测试报告\n'
      report += '='.repeat(70) + '\n'
      report += `\n`
      report += `  测试时间：       ${dateStr}\n`
      report += `  倍速：           ${this.replaySpeed}×\n`
      report += `  回放间隔：       ${stats.intervalMs} ms/包\n`
      report += `  总数据包数：     ${detailed.length}\n`
      report += `  采集帧数：       ${stats.len}\n`
      report += `\n`
      report += '-'.repeat(70) + '\n'
      report += '  汇总统计\n'
      report += '-'.repeat(70) + '\n'
      report += `\n`
      report += `  平均耗时 (avg):   ${stats.avg.toFixed(4)} ms\n`
      report += `  最小耗时 (min):   ${stats.min.toFixed(4)} ms\n`
      report += `  最大耗时 (max):   ${stats.max.toFixed(4)} ms\n`
      report += `  中位数 (p50):     ${stats.p50.toFixed(4)} ms\n`
      report += `  第95百分位 (p95): ${stats.p95.toFixed(4)} ms\n`
      report += `  第99百分位 (p99): ${stats.p99.toFixed(4)} ms\n`
      report += `  超4ms占比：       ${stats.over4msPct}%\n`
      report += `  是否可能掉帧：    ${stats.intervalMs < stats.avg ? '⚠ 是（帧耗时 > 回放间隔）' : '✓ 否'}\n`
      report += `\n`

      // 耗时分布
      report += '-'.repeat(70) + '\n'
      report += '  耗时分布\n'
      report += '-'.repeat(70) + '\n'
      const buckets = [
        { label: '  < 1ms',   max: 1 },
        { label: '  1 ~ 2ms', max: 2 },
        { label: '  2 ~ 4ms', max: 4 },
        { label: '  4 ~ 8ms', max: 8 },
        { label: '  8 ~ 16ms',max: 16 },
        { label: '  ≥ 16ms',  max: Infinity },
      ]
      sortedDurations.forEach(d => {
        for (let b = 0; b < buckets.length; b++) {
          if (d < buckets[b].max || (buckets[b].max === Infinity && d >= buckets[buckets.length - 2].max)) {
            buckets[b].count = (buckets[b].count || 0) + 1
            break
          }
        }
      })
      // 修正：≥16ms 的归属
      buckets[buckets.length - 1].count = sortedDurations.filter(d => d >= buckets[buckets.length - 2].max).length
      // 重算前几个桶
      let acc = 0
      for (let b = 0; b < buckets.length - 1; b++) {
        const prevMax = b === 0 ? 0 : buckets[b - 1].max
        buckets[b].count = sortedDurations.filter(d => d >= prevMax && d < buckets[b].max).length
        acc += buckets[b].count
      }
      buckets[buckets.length - 1].count = sortedDurations.length - acc

      for (const bucket of buckets) {
        const pct = stats.len > 0 ? ((bucket.count / stats.len) * 100).toFixed(1) : '0.0'
        const bar = '█'.repeat(Math.round(bucket.count / stats.len * 60))
        report += `  ${bucket.label.padEnd(10)} │ ${String(bucket.count).padStart(6)} 帧  ${pct.padStart(5)}%  ${bar}\n`
      }
      report += `\n`

      // 详细记录表（取前 100、末尾 50，中间跳过的标记）
      report += '-'.repeat(70) + '\n'
      report += '  逐帧耗时明细\n'
      report += '-'.repeat(70) + '\n'
      report += `\n`
      report += `  编号      数据包时刻        耗时(ms)    累计耗时(ms)\n`
      report += `  ${'-'.repeat(56)}\n`

      const totalFrames = detailed.length
      let cumulative = 0
      const writeFrame = (d) => {
        cumulative += d.durationMs
        report += `  ${String(d.index + 1).padStart(5)}/${String(totalFrames).padStart(5)}  ${(d.packetTime || '?').padEnd(18)} ${d.durationMs.toFixed(4).padStart(8)}    ${cumulative.toFixed(2).padStart(8)}\n`
      }

      // 全部逐帧输出，不做截断
      for (let i = 0; i < totalFrames; i++) {
        writeFrame(detailed[i])
      }

      report += `\n`

      // ===== 逐帧步骤耗时分解（前 15 帧） =====
      report += '-'.repeat(70) + '\n'
      report += '  逐帧步骤耗时分解（前 15 帧）\n'
      report += '-'.repeat(70) + '\n'
      report += `\n`

      const stepLabels = [
        '1-格式/解析', '2-APID归并', '3-Cesium模型', '4-PARAMS缓存',
        '5-选中bucket', '6-UI1图表', '7-UI2折线图', '8-forceUpdate', '9-postMessage'
      ]

      const stepCount = 9  // step1 ~ step9
      const displayCount = Math.min(15, totalFrames)

      // 表头
      report += `  ${'#'.padStart(5)}  ${'数据包时刻'.padEnd(16)}`
      for (let s = 0; s < stepCount; s++) {
        report += ` ${stepLabels[s].padStart(11)}`
      }
      report += `  ${'总计(ms)'.padStart(9)}\n`
      report += `  ${'-'.repeat(6)}`
      for (let s = 0; s < stepCount; s++) {
        report += ` ${'-'.repeat(11)}`
      }
      report += `  ${'-'.repeat(9)}\n`

      for (let i = 0; i < displayCount; i++) {
        const d = detailed[i]
        report += `  ${String(d.index + 1).padStart(4)}.  ${(d.packetTime || '?').padEnd(16)}`
        if (d.steps) {
          for (let s = 1; s <= stepCount; s++) {
            const val = d.steps[`step${s}`]
            report += (val !== undefined ? ` ${val.toFixed(4).padStart(11)}` : ` ${'N/A'.padStart(11)}`)
          }
        } else {
          for (let s = 0; s < stepCount; s++) {
            report += ` ${'N/A'.padStart(11)}`
          }
        }
        report += `  ${d.durationMs.toFixed(4).padStart(9)}\n`
      }

      report += `\n`
      report += '='.repeat(70) + '\n'
      report += '  报告结束\n'
      report += '='.repeat(70) + '\n'

      // 触发文件下载
      const blob = new Blob([report], { type: 'text/plain;charset=utf-8' })
      const url = URL.createObjectURL(blob)
      const link = document.createElement('a')
      link.href = url
      link.download = `回放性能报告_${this.replaySpeed}x_${now.getFullYear()}${String(now.getMonth() + 1).padStart(2, '0')}${String(now.getDate()).padStart(2, '0')}_${String(now.getHours()).padStart(2, '0')}${String(now.getMinutes()).padStart(2, '0')}${String(now.getSeconds()).padStart(2, '0')}.txt`
      document.body.appendChild(link)
      link.click()
      document.body.removeChild(link)
      URL.revokeObjectURL(url)

      this.addMovementNotice(`📊 性能测试报告已下载: ${link.download}`)
      console.log(`[回放性能] 详细报告已下载: ${link.download}`)
    },

    handleReplaySliderInput(event) {
      if (this.replayDataList.length === 0) return
      this.pauseReplay(false)
      const targetIndex = Number(event.target.value)
      this.seekReplayIndex(targetIndex)
    },

    seekReplayIndex(index) {
      if (this.replayDataList.length === 0) return
      const boundedIndex = Math.max(0, Math.min(Number(index) || 0, this.replayDataList.length - 1))
      this.replayIndex = boundedIndex
      this.replayReachedEnd = boundedIndex >= this.replayDataList.length - 1
      this.rebuildReplayToIndex(boundedIndex)
      this.sendReplayCurrentState()
    },

    rebuildReplayToIndex(targetIndex) {
      this.resetMotionStates('history')
      this.replayParamCacheByBucket = {}
      this.replayParamCache = {}
      this.ui1ChartDataPoints = []
      this.ui1TimePoints = []
      this.ui1SmoothedThroughput = null
      this.chartDataPoints = { param1: [], param2: [] }
      this.timePoints = []

      for (let index = 0; index <= targetIndex; index++) {
        this.updateReplayData(index, { quiet: true, deferMotion: true })
      }

      Object.keys(this.motionStates.history || {}).forEach((bucket) => {
        const satelliteId = this.resolveSatelliteIdByBucket(bucket)
        if (satelliteId) {
          this.applyMotionPacketToModel(
            {
              Satellite: bucket,
              _TIME: this.replayDataList[targetIndex]?._TIME || this.replayDataList[targetIndex]?.time
            },
            satelliteId,
            'history',
            true,
            true,
            {
              isSeeking: true,
              appendTrail: true
            }
          )
        }
      })

      this.currentReplayTime = this.getReplayPacketTime(targetIndex)
      if (this.ui1ChartInstance && this.ui1Visible) this.updateUI1ChartData()
      if (this.chartInstance && this.ui2Visible) this.updateChartData()
      this.$forceUpdate()
    },

    updateReplayData(index, options = {}) {
      const packet = this.replayDataList[index]
      if (!packet) return
      const quiet = Boolean(options.quiet)
      const deferMotion = Boolean(options.deferMotion)

      // ===== 步骤计时埋点 =====
      const t0 = performance.now()
      const perfOn = !quiet && this.replayPerfEnabled
      /** @type {number[]|null} 存储每个步骤结束后的绝对时间戳 */
      let marks = null
      if (perfOn) marks = [t0]

      // step1: 时间格式化 + bucket/satellite 解析
      this.currentReplayTime = this.formatShortTime(packet._TIME || packet.time)
      const bucket = this.resolvePacketBucket(packet)
      const satelliteId = this.resolveSatelliteIdByBucket(bucket)
      if (perfOn) marks.push(performance.now())

      // step2: mergePacketByApid — APID 归并、运动状态维护
      const mergedHistoryPacket = bucket ? this.mergePacketByApid(bucket, packet, 'history') : null
      if (perfOn) marks.push(performance.now())

      // step3: applyMotionPacketToModel — Cesium 模型位置/姿态更新
      if (mergedHistoryPacket && satelliteId && !deferMotion) {
        this.applyMotionPacketToModel(mergedHistoryPacket, satelliteId, 'history')
      }
      if (perfOn) marks.push(performance.now())

      // step4: _PARAMS 缓存填充
      if (!this.replayParamCacheByBucket[bucket]) this.replayParamCacheByBucket[bucket] = {}
      const packetCache = this.replayParamCacheByBucket[bucket]
      if (packet._PARAMS) {
        Object.entries(packet._PARAMS).forEach(([paramCode, paramData]) => {
          const engineeringValue = paramData.value ?? paramData.engineeringValue ?? paramData.rawValue
          if (engineeringValue !== undefined && engineeringValue !== null) {
            packetCache[paramCode] = engineeringValue
          }
          if (paramData.paramName && !this.paramNameMap[paramCode]) {
            this.paramNameMap[paramCode] = paramData.paramName
          }
        })
      }
      if (perfOn) marks.push(performance.now())

      // step5: 选中 bucket 的 param 缓存拷贝 + latestTelemetryPacket
      const selectedBucket = this.getBucketBySatelliteId(this.getActiveDataSatellite())
      this.replayParamCache = { ...(this.replayParamCacheByBucket[selectedBucket] || {}) }
      if (mergedHistoryPacket && selectedBucket === bucket) this.latestTelemetryPacket = mergedHistoryPacket
      if (perfOn) marks.push(performance.now())

      // step6: UI1 图表数据处理（优化：使用 push + 缓存）
      const ui1ParamValue = this.replayParamCache[this.ui1ChartParamCode]
      if (ui1ParamValue !== undefined) {
        const parsedUI1Value = Number.parseFloat(ui1ParamValue)
        const numValue = Number.isFinite(parsedUI1Value) ? parsedUI1Value : null
        const timeStr = this.formatShortTime(packet._TIME || packet.time)
        if (this.ui1ChartDataPoints.length >= this.ui1MaxDataPoints) {
          this.ui1ChartDataPoints.shift()
          this.ui1TimePoints.shift()
        }
        this.ui1ChartDataPoints.push(numValue)
        this.ui1TimePoints.push(timeStr)
        // 仅在 UI1 可见且图表已初始化时更新
        if (!quiet && this.ui1ChartInstance && this.ui1Visible && this.ui1ChartInited) {
          this.updateUI1ChartData()
        }
      }
      if (perfOn) marks.push(performance.now())

      // step7: UI2 折线图数据处理
      const param1Value = this.replayParamCache[this.paramConfig?.lineChart?.param1]
      const param2Value = this.replayParamCache[this.paramConfig?.lineChart?.param2]
      const currentTime = this.formatShortTime(packet._TIME || packet.time)
      if (param1Value !== undefined || param2Value !== undefined) {
        if (this.chartDataPoints.param1.length >= this.maxDataPoints) {
          this.chartDataPoints.param1.shift()
          this.chartDataPoints.param2.shift()
          this.timePoints.shift()
        }
        const parsedParam1 = Number.parseFloat(param1Value)
        const parsedParam2 = Number.parseFloat(param2Value)
        this.chartDataPoints.param1.push(Number.isFinite(parsedParam1) ? parsedParam1 : null)
        this.chartDataPoints.param2.push(Number.isFinite(parsedParam2) ? parsedParam2 : null)
        this.timePoints.push(currentTime)
        if (!quiet && this.chartInstance && this.ui2Visible) this.updateChartData()
      }
      if (perfOn) marks.push(performance.now())

      // step8: $forceUpdate + console.log
      if (!quiet) {
        this.$forceUpdate()
        if (this.replaySpeed <= 16) {
          console.log(`回放第 ${index + 1}/${this.replayDataList.length} 个数据包，时间: ${this.currentReplayTime}, 参数数量: ${Object.keys(this.replayParamCache).length}`)
        }
      }
      if (perfOn) marks.push(performance.now())

      // step9: sendReplayMessage (postMessage 到 FloatView)
      if (!quiet && !deferMotion && bucket) {
        this.sendReplayMessage({
          type: 'replay:frame',
          bucket,
          params: JSON.parse(JSON.stringify(this.replayParamCacheByBucket[bucket] || {})),
          apids: mergedHistoryPacket?._APIDS || [],
          time: this.currentReplayTime,
          index: index + 1,
          total: this.replayDataList.length
        })
      }
      if (perfOn) marks.push(performance.now())

      // 性能采样：记录每帧耗时
      if (!quiet) {
        const tickDuration = performance.now() - t0
        this.replayPerfSamples.push(tickDuration)
        // 性能测试模式：记录详细逐帧数据 + 步骤分解
        if (this.replayPerfEnabled) {
          const steps = {}
          for (let i = 1; i < marks.length; i++) {
            steps[`step${i}`] = marks[i] - marks[i - 1]
          }
          this.replayPerfDetailed.push({
            index,
            durationMs: tickDuration,
            packetTime: this.currentReplayTime,
            steps,
          })
        }
      }
    },

    stopReplay() {
      this.reportReplayPerf()
      this.replayPerfSamples = []
      this.replayPerfDetailed = []
      this.clearReplayTimer()
      this.isReplaying = false
      this.replayPaused = false
      this.replayReachedEnd = false
      this.replayDataList = []
      this.replayIndex = 0
      this.replayParamCache = {}
      this.replayParamCacheByBucket = {}
      this.currentReplayTime = ''
      const selectedBucket = this.getBucketBySatelliteId(this.getActiveDataSatellite())
      const selectedRealtimePacket = selectedBucket ? this.latestTelemetryPacketsByBucket[selectedBucket] : null
      const selectedRealtimeState = this.getMotionStateBySatelliteId(this.selectedSatellite, 'realtime')
      if (selectedRealtimePacket) this.latestTelemetryPacket = selectedRealtimePacket
      if (selectedRealtimePacket && selectedRealtimeState?.ready) {
        this.applyMotionPacketToModel(selectedRealtimePacket, this.selectedSatellite, 'realtime', true)
      } else if (selectedRealtimeState?.displayPositionInfo) {
        this.positionInfo = { ...selectedRealtimeState.displayPositionInfo }
      }
      this.addMovementNotice('已退出历史回放，返回实时运动模式')

      this.sendReplayMessage({ type: 'replay:stop' })

      this.ui1ChartDataPoints = []
      this.ui1TimePoints = []
      if (this.ui1ChartInstance && this.ui1Visible) this.updateUI1ChartDataPoints()
      this.chartDataPoints = { param1: [], param2: [] }
      this.timePoints = []
      if (this.chartInstance && this.ui2Visible) this.updateChartDataPoints()
      this.$forceUpdate()
    },

    resetHistoryQuery() {
      this.historyQueryForm.startDate = ''
      this.historyQueryForm.startTime = ''
      this.historyQueryForm.endDate = ''
      this.historyQueryForm.endTime = ''
      this.historyQueryResult = []
      this.historyQueryApidStats = {}
      this.historyQueryBuckets = []
      this.historyQueryAllVisibleSatellites = false
      this.historyQueryExecuted = false
      this.stopReplay()
    },
    
    closeHistoryDialog() {
      this.showHistoryDialog = false
    },

    // ============ 配置相关方法 ============

    async loadParamConfig() {
      try {
        await paramConfigManager.loadConfig()
        this.paramConfig = paramConfigManager.getConfig()
        this.dynamicParamCodes = this.paramConfig?.detailPanel?.params || ['TMEZD01002', 'TMEZD01003', 'TMEZD01004', 'TMEZD01005']
        this.gnssOrbitParamCodes = this.paramConfig?.gnssOrbitPanel?.params || [
          'TMEGNC1003', 'TMEGNC1004', 'TMEGNC1005',
          'TMEGNC1006', 'TMEGNC1007', 'TMEGNC1008'
        ]
        const ui1Config = paramConfigManager.getUI1LineChartConfig()
        if (ui1Config) {
          this.ui1ChartParamCode = ui1Config.param || 'TMEZD01140'
          this.ui1ChartUnit = ui1Config.unit || '工程值'
          this.ui1ChartMaxValue = Number.isFinite(ui1Config.maxValue) && ui1Config.maxValue > 0 ? ui1Config.maxValue : null
          this.ui1ChartMinValue = ui1Config.minValue || 0
        }
        console.log('✅ 参数配置加载完成')
      } catch (error) {
        console.error('❌ 加载参数配置失败:', error)
        this.dynamicParamCodes = ['TMEZD01002', 'TMEZD01003', 'TMEZD01004', 'TMEZD01005']
        this.gnssOrbitParamCodes = [
          'TMEGNC1003', 'TMEGNC1004', 'TMEGNC1005',
          'TMEGNC1006', 'TMEGNC1007', 'TMEGNC1008'
        ]
      }
    },
    
    onConfigChange(_config) {
      const ui1Config = paramConfigManager.getUI1LineChartConfig()
      if (ui1Config.param !== this.ui1ChartParamCode) {
        this.ui1ChartParamCode = ui1Config.param
        this.ui1ChartUnit = ui1Config.unit || '工程值'
        this.ui1ChartMaxValue = Number.isFinite(ui1Config.maxValue) && ui1Config.maxValue > 0 ? ui1Config.maxValue : null
        this.ui1ChartMinValue = ui1Config.minValue || 0
        this.ui1ChartDataPoints = []
        this.ui1TimePoints = []
        this.ui1SmoothedThroughput = null
        this.updateUI1ChartData()
      }
    },
    
    async fetchPositionParams() {},
    
    getSatellitePositionFromDB() {
      return null
    },
    
    // ============ Cesium 相关方法 ============
    
    initCesiumViewer() {
      const container = this.$refs.cesiumViewer || document.getElementById('cesium-viewer1')
      if (!container) return
      this.viewer = markRaw(createLocalEarthViewer(container, {
        animation: true,
        timeline: true,
        homeButton: true,
        geocoder: false,
        baseLayerPicker: false,
        sceneModePicker: true,
        navigationHelpButton: false,
        fullscreenButton: true,
        selectionIndicator: false,
        infoBox: false,
        contextOptions: { webgl: { alpha: false } }
      }))
      this.viewer.cesiumWidget.creditContainer.style.display = 'none'

      this.setInitialView()
      this.setupHomeButtonListener()
    },


    setupHomeButtonListener() {
      this.viewer.homeButton.viewModel.command.beforeExecute.addEventListener((event) => {
        if (this.viewer.scene.mode !== Cesium.SceneMode.SCENE3D) return
        event.cancel = true
        this.showUI1()
      })
    },

    setInitialView() {
      const chinaCenter = Cesium.Cartesian3.fromDegrees(116.0, 39.0, 18_000_000)
      const orientation = { heading: 0, pitch: -Math.PI/2, roll: 0 }
      this.initialDestination = chinaCenter
      this.initialOrientation = orientation
      this.viewer.camera.setView({ destination: chinaCenter, orientation: orientation })
    },

    async loadModelsFromApiList() {
      if (!this.allSatellitesList || this.allSatellitesList.length === 0) {
        console.warn('卫星列表为空，跳过模型加载')
        return
      }

      const firstLoad = !sessionStorage.getItem('mission-models-ready')
      if (firstLoad) this.modelLoadNotice = '正在加载卫星模型…'
      try {
        const results = await batchLoadModelsFromList(this.viewer, this.allSatellitesList)
        if (!this.viewer) return
        this.loadedModelsMap = results.models
        setAllModelsVisibility(false)
        setAllTrajectoriesVisible(this.ui1Visible)
        for (const satellite of this.allSatellitesList) {
          if (satellite.visible && !satellite.local) setModelVisibility(satellite.id, true)
        }
        if (firstLoad) {
          sessionStorage.setItem('mission-models-ready', '1')
          this.modelLoadNotice = '卫星模型加载完成'
          this.modelNoticeTimer = setTimeout(() => { this.modelLoadNotice = '' }, 1600)
        }
      } catch (error) {
        console.error('加载卫星模型失败', error)
        this.modelLoadNotice = '卫星模型加载失败'
      }
    },

    startPositionUpdates() { this.positionUpdateInterval = setInterval(() => this.updatePositionInfo(), 1000) },
    
    updatePositionInfo() {
      const state = this.getMotionStateBySatelliteId(this.selectedSatellite)
      if (state?.displayPositionInfo) {
        this.positionInfoBySatellite[this.selectedSatellite] = { ...state.displayPositionInfo }
        this.positionInfo = { ...state.displayPositionInfo }
        return
      }

      const retained = this.positionInfoBySatellite[this.selectedSatellite]
      if (retained) {
        this.positionInfo = { ...retained }
        return
      }

      this.positionInfo = { lonStr: '--', latStr: '--', heightStr: '--' }
    },

    // ============ UI1 卫星选择 ============

    selectSatellite(satelliteId) {
      this.selectedSatellite = satelliteId
      const bucket = this.getBucketBySatelliteId(satelliteId)
      this.latestTelemetryPacket = bucket ? (this.latestTelemetryPacketsByBucket[bucket] || null) : null
      // 清空旧卫星的参数名缓存，避免新卫星未收到的参数残留旧名称
      this.paramNameMap = {}
      if (this.latestTelemetryPacket) this.collectParamNamesFromPacket(this.latestTelemetryPacket)
      const motionState = this.getMotionStateBySatelliteId(satelliteId)
      const retainedPosition = motionState?.displayPositionInfo || this.positionInfoBySatellite[satelliteId]
      this.positionInfo = retainedPosition
        ? { ...retainedPosition }
        : { lonStr: '--', latStr: '--', heightStr: '--' }
      this.updateSatelliteTelemetry(satelliteId)
      // 刷新信息栏以显示新选中卫星的数据
      this.$forceUpdate()
    },
    
    async toggleSatellite(satellite) {
      const visible = satellite.visible
      setModelVisibility(satellite.id, visible)

      if (visible) {
        this.selectSatellite(satellite.id)
      } else if (this.selectedSatellite === satellite.id) {
        const visibleSatellites = this.allSatellitesList.filter(s => s.visible)
        this.selectedSatellite = visibleSatellites.length > 0 ? visibleSatellites[0].id : ''
        this.latestTelemetryPacket = this.selectedSatellite
          ? (this.latestTelemetryPacketsByBucket[this.getBucketBySatelliteId(this.selectedSatellite)] || null)
          : null
      }

      await this.syncSelectedBucketsToBackend()
    },
    
    async toggleAllSatellites() {
      const visible = !this.allVisible

      this.allSatellitesList.forEach((satellite) => {
        satellite.visible = visible
        setModelVisibility(satellite.id, visible)
      })

      if (visible) {
        const firstVisible = this.allSatellitesList.find(s => s.visible)
        if (firstVisible) {
          this.selectSatellite(firstVisible.id)
        }
      } else {
        this.selectedSatellite = ''
        this.latestTelemetryPacket = null
      }

      await this.syncSelectedBucketsToBackend()
    },
    
    // ============ UI切换相关 ============
    
    toggleUIAndView() {
      if (this.ui2Visible) return this.showUI1()
      this.ui1Visible = false
      this.ui2Visible = true
      this.syncLineVisibilityForMode()
      this.currentViewSatellite = this.selectedSatellite
      this.initChart()
      this.startChartDataUpdates()
      this.$nextTick(() => this.zoomToEntity(this.currentViewSatellite))
    },
    getIntegratedButtonText() { return this.ui1Visible ? '查看遥测数据' : '返回全局视图' },
    showUI1() {
      this.ui1Visible = true
      this.ui2Visible = false
      this.syncLineVisibilityForMode()
      this.destroyChart()
      if (this.chartDataUpdateInterval) {
        clearInterval(this.chartDataUpdateInterval)
        this.chartDataUpdateInterval = null
      }
      if (this.viewer) {
        this.stopTrackingSatellite()
        this.viewer.camera.flyTo({ destination: this.initialDestination, orientation: this.initialOrientation, duration: 1.5 })
      }
    },
    
    // ============ UI2 卫星视角切换 ============
    
    selectViewSatellite(satelliteId) {
      this.isDropdownOpen = false
      document.removeEventListener('click', this.closeDropdownOutside)
      // 同步改变 UI1 列表选中卫星，selectSatellite 内部处理所有数据刷新
      if (this.selectedSatellite !== satelliteId) {
        this.selectSatellite(satelliteId)
      }
      this.currentViewSatellite = satelliteId
      this.zoomToEntity(satelliteId)
    },
    getSatelliteNameForView(satelliteId) { return this.satelliteNames[satelliteId] || satelliteId },
    getSelectedSatelliteViewName() { const satellite = this.availableSatellitesForView.find(s => s.id === this.currentViewSatellite); return satellite ? `${satellite.name} (${satellite.id})` : '选择卫星视角' },
    
    // ============ 相机控制方法 ============
    
    getEntityBySatelliteId(satelliteId) {
      const animatedModel = animatedModels.get(satelliteId); if (animatedModel) return animatedModel
      const model = getModelById(satelliteId); if (model) return model
      if (this.viewer && this.viewer.entities) {
        for (const entity of this.viewer.entities.values) { if (entity.id === satelliteId || entity.name === satelliteId) return entity }
      }
      return null
    },
    
    zoomToEntity(satelliteId) {
      if (!this.ui2Visible || !satelliteId || !this.viewer) return
      const entity = this.getEntityBySatelliteId(satelliteId)
      if (!entity) { console.warn(`找不到卫星实体: ${satelliteId}`); return }
      if (this.viewer.trackedEntity && this.viewer.trackedEntity !== entity) this.stopTrackingSatellite()
      entity.show = true
      // Assign viewFrom directly so trackedEntity doesn't fight an overlapping zoomTo animation
      entity.viewFrom = new Cesium.ConstantProperty(new Cesium.Cartesian3(0, -866, 500))
      this.viewer.trackedEntity = entity
    },

    stopTrackingSatellite() {
      const tracked = this.viewer.trackedEntity
      if (!tracked) return
      this.viewer.trackedEntity = undefined
      tracked.show = Boolean(this.allSatellitesList.find(satellite => satellite.id === tracked.id)?.visible)
    },
    
    // ============ 图表相关方法 ============
    
    initChart() {
      this.$nextTick(() => {
        const chartDom = document.getElementById('satellite-chart')
        if (!chartDom) return
        if (this.chartInstance) this.chartInstance.dispose()
        this.chartInstance = echarts.init(chartDom)
        this.updateChartData()
        window.addEventListener('resize', this.handleChartResize)
      })
    },
    
    startChartDataUpdates() { 
      if (!this.isReplaying) {
        this.updateChartDataPoints(); 
        this.chartDataUpdateInterval = setInterval(() => this.updateChartDataPoints(), 3000)
      }
    },
    
    updateChartDataPoints() {
      if (this.isReplaying) return
      const param1Value = this.getEngineeringValueRaw(this.paramConfig?.lineChart?.param1)
      const param2Value = this.getEngineeringValueRaw(this.paramConfig?.lineChart?.param2)
      const currentTime = this.getFormattedTime()
      
      if (this.chartDataPoints.param1.length >= this.maxDataPoints) {
        this.chartDataPoints.param1.shift()
        this.chartDataPoints.param2.shift()
        this.timePoints.shift()
      }
      
      this.chartDataPoints.param1.push(param1Value)
      this.chartDataPoints.param2.push(param2Value)
      this.timePoints.push(currentTime)
      
      if (this.chartInstance && this.ui2Visible) this.updateChartData()
    },
    
    updateChartData() {
      if (!this.chartInstance) return
      const { param1, param2 } = this.paramConfig?.lineChart || {}
      const timeData = this.timePoints
      const param1Data = this.chartDataPoints.param1
      const param2Data = this.chartDataPoints.param2
      const param1Name = this.getParamDisplayName(param1)
      const param2Name = this.getParamDisplayName(param2)

      const ui2Config = paramConfigManager.getUI2LineChartConfig()
      let yAxisMin = ui2Config.yAxisMin !== undefined ? ui2Config.yAxisMin : 0
      let yAxisMax = ui2Config.yAxisMax !== undefined ? ui2Config.yAxisMax : 1
      let yAxisName = ui2Config.yAxisName || '工程值'
      
      if (yAxisMin === undefined || yAxisMax === undefined) {
        const param1Range = paramConfigManager.getParamRange(this.paramConfig?.lineChart?.param1)
        const param2Range = paramConfigManager.getParamRange(this.paramConfig?.lineChart?.param2)
        yAxisMin = Math.min(param1Range.min, param2Range.min)
        yAxisMax = Math.max(param1Range.max, param2Range.max)
      }
      
      const option = {
        backgroundColor: 'transparent',
        legend: {
          show: true,
          data: [param1Name, param2Name],
          left: 'left',
          top: 4,
          textStyle: { color: 'rgba(255,255,255,0.8)', fontSize: 11 },
          itemWidth: 12,
          itemHeight: 8,
          itemGap: 9
        },
        tooltip: { 
          trigger: 'axis', 
          backgroundColor: 'rgba(0,0,0,0.85)', 
          borderColor: '#667eea', 
          borderWidth: 1, 
          textStyle: { color: '#fff', fontSize: 12 },
          formatter: function(params) {
            let result = (params[0]?.axisValue || '') + '<br/>'
            params.filter(param => Number.isFinite(param.value)).forEach(param => {
              result += `${param.marker} ${param.seriesName}: ${param.value.toFixed(2)}<br/>`
            })
            return result
          }
        },
        grid: { left: '8%', right: '8%', bottom: '8%', top: 54, containLabel: true },
        xAxis: { 
          type: 'category', 
          boundaryGap: false, 
          data: timeData, 
          axisLine: { lineStyle: { color: 'rgba(255,255,255,0.3)' } }, 
          axisLabel: { color: 'rgba(255,255,255,0.7)', fontSize: 10, rotate: timeData.length > 5 ? 30 : 0, interval: 0 }, 
          splitLine: { show: true, lineStyle: { color: 'rgba(255,255,255,0.1)', type: 'dashed' } } 
        },
        yAxis: { 
          type: 'value', 
          name: yAxisName, 
          nameGap: 9,
          nameTextStyle: { color: 'rgba(255,255,255,0.7)', fontSize: 10 }, 
          axisLine: { lineStyle: { color: 'rgba(255,255,255,0.3)' } }, 
          axisLabel: { color: 'rgba(255,255,255,0.7)', fontSize: 9 }, 
          splitLine: { lineStyle: { color: 'rgba(255,255,255,0.1)' } }, 
          min: yAxisMin,
          max: yAxisMax
        },
        series: [
          { 
            name: param1Name, 
            type: 'line', 
            data: param1Data, 
            symbol: 'circle', 
            symbolSize: 6, 
            lineStyle: { width: 2, color: '#4caf50' }, 
            itemStyle: { color: '#4caf50', borderColor: '#fff', borderWidth: 1 }, 
            areaStyle: { opacity: 0.1, color: '#4caf50' } 
          },
          { 
            name: param2Name, 
            type: 'line', 
            data: param2Data, 
            symbol: 'diamond', 
            symbolSize: 6, 
            lineStyle: { width: 2, color: '#ff9800' }, 
            itemStyle: { color: '#ff9800', borderColor: '#fff', borderWidth: 1 }, 
            areaStyle: { opacity: 0.1, color: '#ff9800' } 
          }
        ]
      }
      this.chartInstance.setOption(option, true)
    },
    handleChartResize() { if (this.chartInstance) this.chartInstance.resize() },
    destroyChart() { if (this.chartInstance) { this.chartInstance.dispose(); this.chartInstance = null } window.removeEventListener('resize', this.handleChartResize) },

    // ============ UI1图表相关方法（性能优化版）============
    
    startUI1ChartDataUpdates() {
      this.updateUI1ChartDataPoints()
      this.ui1ChartDataUpdateInterval = setInterval(() => this.updateUI1ChartDataPoints(), 2000)
    },

    updateUI1ChartDataPoints() {
      if (this.isReplaying || this.viewInactive) return

      const rawValue = this.currentUI1ChartValue
      let plottedValue = rawValue
      if (this.localThroughput && Number.isFinite(rawValue)) {
        const alpha = 0.34
        plottedValue = this.ui1SmoothedThroughput === null
          ? rawValue
          : Math.round(this.ui1SmoothedThroughput * (1 - alpha) + rawValue * alpha)
        this.ui1SmoothedThroughput = plottedValue
      }
      const currentTime = this.getFormattedTime()

      // 使用 shift + push 维护固定长度的队列
      if (this.ui1ChartDataPoints.length >= this.ui1MaxDataPoints) {
        this.ui1ChartDataPoints.shift()
        this.ui1TimePoints.shift()
      }

      this.ui1ChartDataPoints.push(plottedValue)
      this.ui1TimePoints.push(currentTime)

      // 仅在 UI1 可见且图表已初始化时更新
      if (this.ui1ChartInstance && this.ui1Visible && this.ui1ChartInited) {
        this.updateUI1ChartData()
      }
    },

    initUI1Chart(chartDom) {
      this.ui1ChartInstance = markRaw(echarts.init(chartDom))
      const paramName = this.getParamDisplayName(this.ui1ChartParamCode)
      this.ui1ChartInstance.setOption({
        backgroundColor: 'transparent',
        animation: true,
        animationDuration: 520,
        animationDurationUpdate: 480,
        animationEasing: 'cubicOut',
        animationEasingUpdate: 'cubicOut',
        legend: {
          show: true,
          data: [paramName],
          left: 'center',
          top: 0,
          textStyle: { color: '#fff', fontSize: 12, fontWeight: 'normal' },
          itemWidth: 0, itemHeight: 0, symbolWidth: 0, symbolHeight: 0
        },
        tooltip: {
          trigger: 'axis', confine: true,
          backgroundColor: 'rgba(6, 18, 32, 0.92)',
          borderColor: '#38bdf8', borderWidth: 1,
          textStyle: { color: '#e6f7ff', fontSize: 12 },
          axisPointer: {
            type: 'line',
            lineStyle: { color: 'rgba(92, 225, 255, 0.45)', width: 1, type: 'dashed' }
          }
        },
        grid: {
          left: '8%', right: '6%', bottom: '8%', top: '16%',
          containLabel: true, backgroundColor: 'rgba(0,0,0,0.16)'
        },
        xAxis: {
          type: 'category', boundaryGap: false,
          axisLine: { lineStyle: { color: 'rgba(255,255,255,0.28)' } },
          axisLabel: { color: 'rgba(255,255,255,0.72)', fontSize: 10, hideOverlap: true },
          splitLine: { show: true, lineStyle: { color: 'rgba(255,255,255,0.06)', type: 'dashed' } }
        },
        yAxis: {
          type: 'value', name: `${this.ui1ChartUnit}`,
          nameTextStyle: { color: 'rgba(255,255,255,0.72)', fontSize: 11 },
          axisLine: { lineStyle: { color: 'rgba(255,255,255,0.28)' } },
          axisLabel: { color: 'rgba(255,255,255,0.72)', fontSize: 10 },
          splitLine: { lineStyle: { color: 'rgba(255,255,255,0.07)' } },
          min: ({ min }) => (Number.isFinite(min) && min < 0 ? Math.floor(min * 1.15) : 0),
          max: ({ max }) => this.computeNiceAxisMax(max)
        },
        series: [{
          id: 'throughput', name: paramName, type: 'line',
          smooth: 0.48, smoothMonotone: 'x',
          showSymbol: false, symbol: 'circle', symbolSize: 6,
          lineStyle: {
            width: 2.5,
            color: '#5ce1ff',
            shadowBlur: 10,
            shadowColor: 'rgba(92, 225, 255, 0.42)'
          },
          itemStyle: { color: '#7be8ff', borderColor: '#ffffff', borderWidth: 1.5 },
          emphasis: { scale: true },
          areaStyle: {
            color: new echarts.graphic.LinearGradient(0, 0, 0, 1, [
              { offset: 0, color: 'rgba(86, 216, 255, 0.36)' },
              { offset: 0.72, color: 'rgba(43, 156, 224, 0.10)' },
              { offset: 1, color: 'rgba(43, 156, 224, 0.0)' }
            ])
          }
        }]
      }, true)
      this._cachedUI1ParamName = paramName
      this.ui1ChartInited = true
      this.updateUI1ChartData()
    },

    computeNiceAxisMax(maxVal) {
      if (!Number.isFinite(maxVal) || maxVal <= 0) return 10
      const padded = maxVal * 1.25
      const mag = Math.pow(10, Math.floor(Math.log10(padded)))
      const norm = padded / mag
      const step = norm <= 1 ? 1 : norm <= 2 ? 2 : norm <= 2.5 ? 2.5 : norm <= 5 ? 5 : 10
      return Math.ceil(step * mag)
    },

    updateUI1ChartData() {
      // 如果图表未初始化或不在UI1可见状态，不执行更新
      if (!this.ui1ChartInstance || !this.ui1ChartInited || !this.ui1Visible || this.viewInactive) return

      const timeData = this.ui1TimePoints
      const storageData = this.ui1ChartDataPoints
      const labelRotate = timeData.length > 6 ? 30 : 0
      const newParamName = this.localThroughput ? '吞吐写入趋势' : this.getParamDisplayName(this.ui1ChartParamCode)

      // 检测参数名是否变化（用缓存避免昂贵的 getOption() 调用）
      const nameChanged = (this._cachedUI1ParamName !== newParamName)

      // 构建增量更新 option（使用 merge 模式，仅更新变化部分；
      // lazyUpdate=true 延迟布局计算，适合高频回放场景）
      const updateOption = {
        series: [{ id: 'throughput', data: storageData }],
        xAxis: {
          data: timeData,
          axisLabel: { rotate: labelRotate, hideOverlap: true }
        },
        yAxis: {
          min: this.localThroughput ? 0 : ({ min }) => (Number.isFinite(min) && min < 0 ? Math.floor(min * 1.15) : 0),
          max: ({ max }) => this.computeNiceAxisMax(max),
          name: this.localThroughput ? '条/s' : this.ui1ChartUnit,
        }
      }

      // 仅在参数名变化时才更新图例和系列名（用缓存避免昂贵的 getOption()）
      if (nameChanged) {
        this._cachedUI1ParamName = newParamName
        updateOption.legend = { data: [newParamName] }
        updateOption.series[0].name = newParamName
      }

      // notMerge=false（merge 模式）确保 series 的 type/lineStyle/symbol 等
      // 初始化配置被保留；lazyUpdate=true 延迟布局以提升高频更新性能
      this.ui1ChartInstance.setOption(updateOption, false, true)
    },
    
    handleUI1ChartResize() {
      const chartDom = this.$refs.ui1Chart
      if (this.viewInactive || !this.ui1Visible || !chartDom?.isConnected) return
      const { clientWidth, clientHeight } = chartDom
      if (!clientWidth || !clientHeight) return

      if (!this.ui1ChartInstance) {
        this.initUI1Chart(chartDom)
      } else if (this.ui1ChartInstance.getWidth() !== clientWidth || this.ui1ChartInstance.getHeight() !== clientHeight) {
        this.ui1ChartInstance.resize({ width: clientWidth, height: clientHeight })
      }
    },
    
    destroyUI1Chart() {
      this.ui1ChartResizeObserver?.disconnect()
      this.ui1ChartResizeObserver = null
      if (this.ui1ChartInstance) {
        this.ui1ChartInstance.dispose();
        this.ui1ChartInstance = null;
      }
      this.ui1ChartInited = false
      this._cachedUI1ParamName = undefined
    },
    
    getFormattedTime(timestamp = Date.now()) {
      const now = new Date(timestamp)
      return `${now.getHours().toString().padStart(2, '0')}:${now.getMinutes().toString().padStart(2, '0')}:${now.getSeconds().toString().padStart(2, '0')}` 
    },
    
    // ============ 下拉菜单相关方法 ============
    
    toggleDropdown() { this.isDropdownOpen = !this.isDropdownOpen; if (this.isDropdownOpen) { setTimeout(() => document.addEventListener('click', this.closeDropdownOutside), 0) } else { document.removeEventListener('click', this.closeDropdownOutside) } },
    closeDropdownOutside(event) { const dropdown = document.querySelector('.dropdown-wrapper'); if (dropdown && !dropdown.contains(event.target)) { this.isDropdownOpen = false; document.removeEventListener('click', this.closeDropdownOutside) } },
    
    // ============ 遥测数据相关方法 ============
    
    startParamUpdates() {
      this.paramUpdateInterval = setInterval(() => {
        if (this.floatSatelliteId && this.floatWindow?.closed) {
          this.floatSatelliteId = ''
          void this.syncSelectedBucketsToBackend()
        }
        if (this.latestTelemetryPacket && !this.isReplaying) {
          this.paramUpdateStatus = true
          setTimeout(() => { this.paramUpdateStatus = false }, 500)
        }
      }, 3000)
    },
    
    async getSatelliteTelemetry(satelliteId, _time) {
      return this.getDefaultTelemetry(satelliteId)
    },
    getNestedValue(obj, path, defaultValue) { try { return path.split('.').reduce((current, key) => current[key], obj) ?? defaultValue } catch { return defaultValue } },
    getDefaultTelemetry(satelliteId) {
      const state = this.getMotionStateBySatelliteId(satelliteId)
      return {
        inclination: {
          formatted: state?.derivedOrbitInfo?.inclination || '--',
          raw: state?.derivedOrbitInfo?.rawInclination ?? null
        },
        power: {},
        temperature: {},
        payload: {},
        propulsion: {},
        attitude: {},
        j2000Position: {},
        timestamp: state?.lastPacketTime || null
      }
    },
    async updateSatelliteTelemetry(satelliteId, _time = null) {
      const state = this.getMotionStateBySatelliteId(satelliteId)
      if (!state) return

      if (state.displayPositionInfo) {
        this.positionInfoBySatellite[satelliteId] = { ...state.displayPositionInfo }
      }
      this.$forceUpdate()
    },
    getCurrentTime() { return new Date().toISOString() },
    startOrbitalDataUpdates() {
      this.orbitalDataLoading = false
      this.orbitalDataError = null
    },
    async updateAllOrbitalInclinations() {
      this.orbitalDataLoading = false
      this.orbitalDataError = null
    },

    
    // ============ 辅助方法 ============
    
    getSatelliteType(satelliteId) { return this.satelliteTypes[satelliteId] || '未知类型' },
    getSatelliteStatus(satelliteId) { return this.satelliteStatuses[satelliteId] || '状态未知' },
    openFloatView() {
      const url = new URL(assetUrl('/float.html'), window.location.origin)
      const sat = this.selectedSceneSatellite
      if (sat?.sceneId || sat?.hasSceneOrbit) {
        url.searchParams.set('source', 'scene')
        if (sat.sceneId) url.searchParams.set('scene', sat.sceneId)
        url.searchParams.set('view', sat.sceneMode || 'proximity')
        url.searchParams.set('satellite', sat.id)
      } else {
        const satelliteId = this.getActiveDataSatellite()
        if (satelliteId) url.searchParams.set('satellite', satelliteId)
      }
      if (this.floatWindow && !this.floatWindow.closed) {
        if (this.floatWindow.location.href !== url.toString()) {
          this.floatWindow.location.href = url.toString()
        }
        this.floatWindow.focus()
        return
      }
      this.floatWindow = window.open(url, '_blank')
    },

    openRendezvousDemo() {
      const url = new URL(assetUrl('/float.html'), window.location.origin)
      url.searchParams.set('source', 'rendezvous')
      url.searchParams.set('view', 'proximity')
      window.open(url, '_blank', 'noopener')
    },
    handleFloatReady(event) {
      if (!this.floatWindow || event.source !== this.floatWindow || event.origin !== window.location.origin
        || event.data?.type !== 'float:ready') return
      if (this.isReplaying) {
        this.sendReplayMessage({ type: 'replay:start' })
        this.sendReplayCurrentState()
        return
      }
      const satelliteId = event.data.satelliteId || this.getActiveDataSatellite()
      const bucket = this.getBucketBySatelliteId(satelliteId)
      if (bucket && this.floatSatelliteId !== satelliteId) {
        this.floatSatelliteId = satelliteId
        void this.syncSelectedBucketsToBackend()
      }
      const state = this.motionStates.realtime?.[bucket]
      if (state) this.sendRealtimePositionToFloat(satelliteId, bucket, state)
    },
    getVoltageStatus(voltage) { if (voltage >= 27 && voltage <= 29) return 'normal'; if (voltage >= 25 && voltage < 27) return 'warning'; return 'error' },
    getCurrentStatus(current) { if (current >= 12 && current <= 16) return 'normal'; if (current >= 10 && current < 12) return 'warning'; return 'error' },
    getSolarStatus(status) { return status === '正常' ? 'normal' : 'warning' },
    getPressureColor(pressure) { if (pressure >= 2.5 && pressure <= 3.5) return '#4CAF50'; if (pressure >= 2.0 && pressure < 2.5) return '#FF9800'; return '#F44336' },
    getPressureDasharray(pressure) { const min = 2.0, max = 3.5; const percentage = ((pressure - min) / (max - min)) * 100; const clampedPercentage = Math.min(100, Math.max(0, percentage)); const circumference = 2 * Math.PI * 15.9155; const dashLength = (clampedPercentage / 100) * circumference; return `${dashLength} ${circumference - dashLength}` },
    getPropellantTemperatureColor(temp) { if (temp >= 15 && temp <= 25) return '#4CAF50'; if (temp >= 10 && temp < 15) return '#FF9800'; if (temp > 25 && temp <= 30) return '#FF9800'; return '#F44336' },
    getPropellantTemperatureDasharray(temp) { const min = -50, max = 50; const percentage = ((temp - min) / (max - min)) * 100; const clampedPercentage = Math.min(100, Math.max(0, percentage)); const circumference = 2 * Math.PI * 15.9155; const dashLength = (clampedPercentage / 100) * circumference; return `${dashLength} ${circumference - dashLength}` },
    getPayloadStatusClass(status) { const statusMap = { '工作中': 'normal', '待命': 'warning', '故障': 'error' }; return statusMap[status] || 'normal' },
    formatJ2000(value) { return value.toFixed(2) },
    formatLastUpdateTime(timestamp) { if (!timestamp) return '暂无数据'; return new Date(timestamp).toLocaleTimeString() }
  }
}
</script>

<style scoped>
.model-load-notice { position: absolute; z-index: 10; top: 70px; left: 50%; transform: translateX(-50%); padding: 8px 16px; border: 1px solid #3d7394; background: #0b2237; color: #dbf3ff; border-radius: 5px; }
.database-metrics { padding: 8px 10px; border-bottom: 1px solid #2b4960; color: #b5d7ec; font-size: 12px; }
.database-metrics div { display: flex; justify-content: space-between; gap: 6px; padding: 3px 0; }
.database-metrics strong { color: #e2f6ff; font-variant-numeric: tabular-nums; }
.database-metrics p { margin: 5px 0 0; line-height: 1.45; color: #90b4cc; font-size: 11.5px; }
.bench-row { display: flex; gap: 6px; margin-top: 6px; padding: 4px 0 !important; }
.bench-btn { flex: 1; padding: 4px 8px; border: 1px solid #356789; border-radius: 3px; background: #102a42; color: #cfeefe; font: inherit; font-size: 12px; cursor: pointer; }
.bench-btn:hover:not(:disabled) { border-color: #69ccf0; background: #183d5d; }
.bench-btn:disabled { opacity: 0.6; cursor: wait; }
.bench-result { margin-top: 5px; padding: 6px 8px; border: 1px solid #2f6c5f; background: rgba(14, 52, 46, 0.55); border-radius: 3px; }
.bench-result strong { color: #7ef7cc; }
.bench-error { color: #ffbbb8 !important; }
.overview-3d-stage { position: relative; }
.thermal-alerts { flex: none; }
.thermal-alert-list { padding: 8px 10px; color: #afcfe3; font-size: 12px; }
.thermal-alert-list p { margin: 0 0 5px; }
.thermal-alert-list div { display: flex; justify-content: space-between; gap: 8px; margin-bottom: 6px; }
.thermal-alert-list div strong, .thermal-limit { color: #ffba8c; }
.mission-demo-link { display: inline-flex; align-items: center; justify-content: center; text-decoration: none; }
.replay-controls {
  display: flex;
  flex-direction: column;
  gap: 8px;
  margin-top: 8px;
  padding-top: 8px;
  border-top: 1px solid rgba(255, 255, 255, 0.1);
}

.replay-toolbar {
  display: flex;
  align-items: center;
  gap: 8px;
}

.replay-play-btn,
.replay-stop-btn {
  padding: 4px 10px;
  font-size: 12px;
  margin: 0;
  border-radius: 4px;
  color: #fff;
  border: 1px solid rgba(255, 255, 255, 0.18);
  cursor: pointer;
}

.replay-play-btn {
  background: #0284c7;
}

.replay-play-btn:hover:not(:disabled) {
  background: #0369a1;
}

.replay-stop-btn {
  background: #dc2626;
}

.replay-stop-btn:hover {
  background: #b91c1c;
}

.replay-speed-label {
  display: flex;
  align-items: center;
  gap: 4px;
  font-size: 11px;
  color: #cbd5e1;
}

.replay-speed-select {
  height: 24px;
  padding: 0 4px;
  border-radius: 4px;
  border: 1px solid rgba(56, 189, 248, 0.35);
  background: rgba(15, 23, 42, 0.95);
  color: #e2e8f0;
}

.replay-perf-btn {
  padding: 4px 8px;
  font-size: 11px;
  border-radius: 4px;
  border: 1px solid rgba(255, 255, 255, 0.15);
  background: rgba(100, 116, 139, 0.3);
  color: #94a3b8;
  cursor: pointer;
  white-space: nowrap;
  transition: all 0.2s;
}

.replay-perf-btn:hover {
  background: rgba(168, 85, 247, 0.25);
  border-color: rgba(168, 85, 247, 0.4);
  color: #c4b5fd;
}

.replay-perf-btn.active {
  background: rgba(168, 85, 247, 0.35);
  border-color: #a855f7;
  color: #d8b4fe;
}

.replay-info {
  margin-left: auto;
  font-size: 12px;
  color: #22c55e;
}

.replay-timeline-row {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.replay-timeline-slider {
  width: 100%;
  accent-color: #38bdf8;
  cursor: pointer;
}

.replay-timeline-times {
  display: flex;
  justify-content: space-between;
  font-size: 10px;
  color: #94a3b8;
}

.replay-time-current {
  color: #38bdf8;
  font-weight: 600;
}

.chart-panel {
  width: 450px;
  height: 380px;
  background: rgba(29, 28, 28, 0.95);
  border-radius: 12px;
  padding: 15px;
  border: 1px solid rgba(255, 255, 255, 0.15);
  backdrop-filter: blur(10px);
  box-shadow: 0 8px 32px rgba(0, 0, 0, 0.3);
  display: flex;
  flex-direction: column;
}

.chart-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 10px;
  flex-shrink: 0;
}

.chart-header h3 {
  margin: 0;
  font-size: 18px;
  font-weight: 600;
  color: #fff;
}

.chart-controls {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 4px;
}

.data-source-info {
  font-size: 12px;
  color: rgba(255, 255, 255, 0.7);
  background: rgba(0, 0, 0, 0.3);
  padding: 4px 8px;
  border-radius: 4px;
  border: 1px solid rgba(255, 255, 255, 0.1);
}

.chart-wrapper {
  flex: 1;
  position: relative;
  min-height: 200px;
}

.satellite-chart {
  width: 100%;
  height: 100%;
}

/* 修改图表底部样式 */
.chart-footer {
  display: flex;
  justify-content: center;
  align-items: center;
  margin-top: 10px;
  padding-top: 10px;
  border-top: 1px solid rgba(255, 255, 255, 0.1);
  flex-shrink: 0;
}

.chart-stats {
  display: flex;
  gap: 40px;
  justify-content: center;
  width: 100%;
}

.stat-item {
  display: flex;
  flex-direction: column;
  align-items: center;
  min-width: 100px;
}

.stat-label {
  font-size: 11px;
  color: rgba(255, 255, 255, 0.6);
  margin-bottom: 4px;
  display: flex;
  align-items: center;
  gap: 6px;
}

.stat-dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  display: inline-block;
}

.param1-dot {
  background-color: #4caf50;
}

.param2-dot {
  background-color: #ff9800;
}

/* 修改：图表底部数值字体颜色改为白色 */
.stat-value {
  font-size: 16px;
  font-weight: 600;
  padding: 4px 12px;
  border-radius: 6px;
  background: rgba(0, 0, 0, 0.3);
  border: 1px solid rgba(255, 255, 255, 0.1);
  font-family: 'Courier New', monospace;
  color: #ffffff !important;
}


.temperature-gauges {
  width: 450px;
  height: 220px;
  background: rgba(29, 28, 28, 0.95);
  border-radius: 12px;
  padding: 15px;
  border: 1px solid rgba(255, 255, 255, 0.15);
  backdrop-filter: blur(10px);
  box-shadow: 0 8px 32px rgba(0, 0, 0, 0.3);
}

.gauge-title {
  font-size: 16px;
  font-weight: 600;
  color: #fff;
  margin-bottom: 15px;
  padding-bottom: 8px;
  border-bottom: 1px solid rgba(255, 255, 255, 0.1);
}

.gauges-container {
  display: flex;
  justify-content: space-around;
  gap: 15px;
}

.gauge-item {
  flex: 1;
  display: flex;
  flex-direction: column;
  align-items: center;
  text-align: center;
}

.gauge-label {
  font-size: 12px;
  color: rgba(255, 255, 255, 0.7);
  margin-bottom: 5px;
}

/* 修改：温度表盘数值颜色改为白色 */
.gauge-value {
  font-size: 16px;
  font-weight: 600;
  color: #ffffff;
  margin-bottom: 10px;
}

.gauge-circle {
  position: relative;
  width: 80px;
  height: 80px;
}

.gauge-svg {
  width: 100%;
  height: 100%;
  transform: rotate(-90deg);
}

.gauge-range {
  position: absolute;
  bottom: -20px;
  left: 0;
  right: 0;
  display: flex;
  justify-content: space-between;
  font-size: 8px;
  color: rgba(255, 255, 255, 0.5);
  padding: 0 5px;
}

/* 紧凑面板样式 */
.satellite-view-panel.compact,
.propulsion-panel,
.attitude-panel,
.orbit-params-panel {
  background: rgba(29, 28, 28, 0.95);
  border-radius: 12px;
  padding: 12px;
  border: 1px solid rgba(255, 255, 255, 0.15);
  backdrop-filter: blur(10px);
  box-shadow: 0 8px 32px rgba(0, 0, 0, 0.3);
}

.panel-header.compact {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 8px;
  padding-bottom: 6px;
  border-bottom: 1px solid rgba(255, 255, 255, 0.1);
}

.panel-header.compact h3 {
  margin: 0;
  font-size: 14px;
  font-weight: 600;
  color: #fff;
}

.view-badge {
  font-size: 9px;
  padding: 2px 6px;
  background: rgba(102, 126, 234, 0.3);
  border-radius: 10px;
  color: #a0a0ff;
}

.dropdown-container.compact {
  margin-bottom: 10px;
}

.dropdown-wrapper.compact {
  position: relative;
  width: 100%;
  user-select: none;
}

.dropdown-selected.compact {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 6px 10px;
  background: rgba(0, 0, 0, 0.4);
  border: 1px solid rgba(255, 255, 255, 0.2);
  border-radius: 6px;
  cursor: pointer;
  transition: all 0.3s ease;
}

.dropdown-selected.compact:hover {
  background: rgba(0, 0, 0, 0.5);
  border-color: rgba(102, 126, 234, 0.6);
}

/* 修改：下拉菜单选中文字颜色改为白色 */
.selected-text {
  font-size: 12px;
  color: #ffffff;
  font-weight: 500;
}

.dropdown-arrow {
  font-size: 10px;
  color: rgba(255, 255, 255, 0.7);
  transition: transform 0.3s ease;
}

.dropdown-wrapper.is-open .dropdown-arrow {
  transform: rotate(180deg);
}

.dropdown-list {
  position: absolute;
  top: 100%;
  left: 0;
  right: 0;
  margin-top: 4px;
  background: rgba(20, 20, 30, 0.98);
  border: 1px solid rgba(255, 255, 255, 0.2);
  border-radius: 8px;
  backdrop-filter: blur(10px);
  z-index: 100;
  max-height: 150px;
  overflow-y: auto;
  box-shadow: 0 8px 20px rgba(0, 0, 0, 0.4);
}

/* 修改：下拉菜单选项文字颜色改为白色 */
.dropdown-item.compact {
  padding: 6px 10px;
  cursor: pointer;
  transition: all 0.2s ease;
  display: flex;
  justify-content: space-between;
  align-items: center;
  border-bottom: 1px solid rgba(255, 255, 255, 0.05);
  color: #ffffff;
}

.dropdown-item.compact:hover {
  background: rgba(102, 126, 234, 0.3);
}

.dropdown-item.compact.selected {
  background: rgba(102, 126, 234, 0.4);
  border-left: 3px solid #667eea;
}

.satellite-name-text {
  color: #ffffff;
}

.satellite-id-text {
  color: rgba(255, 255, 255, 0.6);
  font-size: 10px;
}

.params-info.compact {
  display: flex;
  flex-direction: column;
  gap: 8px;
  margin-bottom: 8px;
}

.param-card.compact {
  background: rgba(0, 0, 0, 0.3);
  border-radius: 6px;
  padding: 6px 10px;
  border: 1px solid rgba(255, 255, 255, 0.1);
  transition: all 0.3s ease;
}

.param-card.compact:hover {
  background: rgba(0, 0, 0, 0.4);
  border-color: rgba(102, 126, 234, 0.4);
  transform: translateX(3px);
}

.param-row {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 4px;
}

.param-label-compact {
  font-size: 10px;
  color: rgba(255, 255, 255, 0.7);
  font-weight: 500;
}

/* 修改：参数卡片数值颜色改为白色 */
.param-value-compact {
  font-size: 14px;
  font-weight: 700;
  color: #ffffff;
  font-family: 'Courier New', monospace;
}

.param-progress.compact {
  width: 100%;
  height: 2px;
  background: rgba(255, 255, 255, 0.1);
  border-radius: 2px;
  overflow: hidden;
}

.progress-bar-fill {
  height: 100%;
  background: linear-gradient(90deg, #4CAF50, #8BC34A);
  border-radius: 2px;
  transition: width 0.3s ease;
}

.panel-footer.compact {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-top: 6px;
  padding-top: 6px;
  border-top: 1px solid rgba(255, 255, 255, 0.1);
}

.update-badge {
  font-size: 9px;
  padding: 2px 6px;
  background: rgba(76, 175, 80, 0.2);
  color: #4CAF50;
  border-radius: 10px;
}

.param-status {
  font-size: 9px;
  color: rgba(255, 255, 255, 0.5);
  transition: color 0.3s ease;
}

.param-status.updated {
  color: #4CAF50;
}

/* 推进系统样式 */
.propulsion-header,
.attitude-header,
.orbit-params-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 12px;
  border-bottom: 1px solid rgba(255, 255, 255, 0.1);
  padding-bottom: 8px;
}

.propulsion-header h3,
.attitude-header h3,
.orbit-params-header h3 {
  margin: 0;
  font-size: 16px;
  font-weight: 600;
  color: #fff;
}

.propulsion-content {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.propellant-item {
  background: rgba(0, 0, 0, 0.3);
  border-radius: 8px;
  padding: 8px 12px;
  border: 1px solid rgba(255, 255, 255, 0.1);
  transition: all 0.3s ease;
}

.propellant-item:hover {
  background: rgba(0, 0, 0, 0.4);
  border-color: rgba(102, 126, 234, 0.4);
}

.propellant-label {
  font-size: 11px;
  color: rgba(255, 255, 255, 0.7);
  margin-bottom: 6px;
}

.propellant-value-wrapper {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  margin-bottom: 6px;
}

/* 修改：推进剂数值颜色改为白色 */
.propellant-value {
  font-size: 20px;
  font-weight: 700;
  color: #ffffff;
  font-family: 'Courier New', monospace;
}

.propellant-unit {
  font-size: 10px;
  color: rgba(255, 255, 255, 0.5);
}

.propellant-progress {
  width: 100%;
  height: 3px;
  background: rgba(255, 255, 255, 0.1);
  border-radius: 3px;
  overflow: hidden;
}

.propellant-progress .progress-fill {
  height: 100%;
  background: linear-gradient(90deg, #4CAF50, #8BC34A);
  border-radius: 3px;
  transition: width 0.3s ease;
}

.pressure-group {
  background: rgba(0, 0, 0, 0.3);
  border-radius: 8px;
  padding: 8px 12px;
  border: 1px solid rgba(255, 255, 255, 0.1);
}

.pressure-title {
  font-size: 11px;
  color: rgba(255, 255, 255, 0.7);
  margin-bottom: 8px;
  padding-bottom: 4px;
  border-bottom: 1px solid rgba(255, 255, 255, 0.1);
}

.pressure-items {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.pressure-item {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 4px 0;
  border-bottom: 1px dashed rgba(255, 255, 255, 0.05);
}

.pressure-label {
  font-size: 10px;
  color: rgba(255, 255, 255, 0.6);
}

/* 修改：压力数值颜色改为白色 */
.pressure-value {
  font-size: 13px;
  font-weight: 600;
  color: #ffffff;
  font-family: 'Courier New', monospace;
}

/* 姿态参数样式 */
.attitude-content {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.attitude-row {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 8px 12px;
  background: rgba(0, 0, 0, 0.3);
  border-radius: 8px;
  border: 1px solid rgba(255, 255, 255, 0.1);
  transition: all 0.3s ease;
}

.attitude-row:hover {
  background: rgba(0, 0, 0, 0.4);
  border-color: rgba(102, 126, 234, 0.4);
  transform: translateX(3px);
}

.attitude-label {
  font-size: 12px;
  color: rgba(255, 255, 255, 0.8);
  font-weight: 500;
}

/* 修改：姿态角数值颜色改为白色 */
.attitude-value {
  font-size: 16px;
  font-weight: 600;
  color: #ffffff;
  font-family: 'Courier New', monospace;
}

.attitude-divider {
  height: 1px;
  background: rgba(255, 255, 255, 0.15);
  margin: 2px 0;
}

/* 轨道参数样式 */
.orbit-params-content {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.orbit-param-card {
  background: rgba(0, 0, 0, 0.3);
  border-radius: 8px;
  padding: 10px 12px;
  border: 1px solid rgba(255, 255, 255, 0.1);
  transition: all 0.3s ease;
  position: relative;
  overflow: hidden;
}

.orbit-param-card:hover {
  background: rgba(0, 0, 0, 0.4);
  border-color: rgba(33, 150, 243, 0.4);
  transform: translateX(3px);
}

.orbit-param-row {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 8px;
}

.orbit-param-label {
  font-size: 12px;
  color: rgba(255, 255, 255, 0.8);
  font-weight: 500;
}

/* 修改：轨道参数数值颜色改为白色 */
.orbit-param-value {
  font-size: 18px;
  font-weight: 700;
  color: #ffffff;
  font-family: 'Courier New', monospace;
}

.orbit-param-progress {
  width: 100%;
  height: 4px;
  background: rgba(255, 255, 255, 0.1);
  border-radius: 4px;
  overflow: hidden;
  margin-bottom: 6px;
}

.orbit-progress-fill {
  height: 100%;
  background: linear-gradient(90deg, #2196F3, #64B5F6);
  border-radius: 4px;
  transition: width 0.3s ease;
}

.orbit-param-range {
  display: flex;
  justify-content: space-between;
  font-size: 8px;
  color: rgba(255, 255, 255, 0.4);
}

.orbit-params-footer {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-top: 10px;
  padding-top: 8px;
  border-top: 1px solid rgba(255, 255, 255, 0.1);
}

/* 历史查询弹窗样式 */
.history-dialog {
  position: fixed;
  top: 0;
  left: 0;
  width: 100%;
  height: 100%;
  background: rgba(0, 0, 0, 0.7);
  z-index: 2000;
  display: flex;
  align-items: center;
  justify-content: center;
  backdrop-filter: blur(5px);
}

.history-dialog-content {
  width: 900px;
  max-width: 90vw;
  max-height: 85vh;
  background: rgba(29, 28, 28, 0.98);
  border-radius: 16px;
  border: 1px solid rgba(255, 255, 255, 0.2);
  backdrop-filter: blur(10px);
  display: flex;
  flex-direction: column;
  overflow: hidden;
  box-shadow: 0 20px 60px rgba(0, 0, 0, 0.5);
}

.history-dialog-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 16px 20px;
  border-bottom: 1px solid rgba(255, 255, 255, 0.1);
}

.history-dialog-header h3 {
  margin: 0;
  font-size: 20px;
  color: #fff;
}

.close-btn {
  background: none;
  border: none;
  color: #fff;
  font-size: 28px;
  cursor: pointer;
  padding: 0;
  width: 32px;
  height: 32px;
  display: flex;
  align-items: center;
  justify-content: center;
  border-radius: 50%;
  transition: all 0.3s ease;
}

.close-btn:hover {
  background: rgba(255, 255, 255, 0.2);
}

.history-dialog-body {
  padding: 20px;
  overflow-y: auto;
  flex: 1;
}

.quick-time-section {
  margin-bottom: 20px;
}

.quick-time-section label {
  display: block;
  margin-bottom: 8px;
  color: rgba(255, 255, 255, 0.8);
  font-weight: 500;
}

.quick-time-buttons {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.quick-time-btn {
  padding: 6px 14px;
  font-size: 12px;
  background: #334155;
  border-radius: 6px;
  margin: 0;
}

.quick-time-btn:hover {
  background: #475569;
}

.query-time-range {
  display: flex;
  gap: 20px;
  margin-bottom: 20px;
  flex-wrap: wrap;
}

.time-input-group {
  flex: 1;
}

.time-input-group label {
  display: block;
  margin-bottom: 8px;
  color: rgba(255, 255, 255, 0.8);
  font-weight: 500;
}

.datetime-inputs {
  display: flex;
  gap: 8px;
}

.date-input, .time-input {
  padding: 8px 12px;
  background: #1e293b;
  border: 1px solid #475569;
  border-radius: 6px;
  color: #fff;
}

.date-input {
  flex: 2;
}

.time-input {
  flex: 1;
}

.history-query-scope {
  display: flex;
  align-items: center;
  gap: 18px;
  margin: 14px 0 4px;
  padding: 10px 12px;
  border-radius: 6px;
  background: rgba(25, 75, 120, 0.18);
  border: 1px solid rgba(66, 175, 255, 0.2);
}

.scope-checkbox {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  color: #d7edff;
  white-space: nowrap;
}

.scope-tip {
  color: #8cc9f5;
  font-size: 12px;
}

.apid-summary {
  margin-left: 18px;
  color: #41d6ff;
  font-weight: 600;
}

.query-buttons {
  display: flex;
  gap: 12px;
  margin-bottom: 20px;
}

.query-btn, .reset-btn {
  padding: 10px 24px;
  border: none;
  border-radius: 8px;
  cursor: pointer;
  font-size: 14px;
  font-weight: 500;
  transition: all 0.3s ease;
}

.query-btn {
  background: linear-gradient(135deg, #2196F3, #1976D2);
  color: white;
}

.query-btn:disabled {
  opacity: 0.6;
  cursor: not-allowed;
}

.reset-btn {
  background: rgba(255, 255, 255, 0.2);
  color: white;
}

.reset-btn:hover {
  background: rgba(255, 255, 255, 0.3);
}

.query-result {
  margin-top: 20px;
  border-top: 1px solid rgba(255, 255, 255, 0.1);
  padding-top: 15px;
}

.result-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 15px;
}

.result-header h4 {
  margin: 0;
  color: #fff;
}

.result-note {
  font-size: 12px;
  color: #ff9800;
}

.result-preview {
  margin-top: 10px;
}

.preview-stats {
  display: flex;
  gap: 20px;
  margin-bottom: 15px;
  padding: 10px;
  background: rgba(0, 0, 0, 0.3);
  border-radius: 8px;
}

.preview-stats span {
  color: #22c55e;
  font-weight: bold;
}

.preview-table-wrapper {
  max-height: 200px;
  overflow-y: auto;
}

.preview-table {
  width: 100%;
  border-collapse: collapse;
  font-size: 12px;
}

.preview-table th,
.preview-table td {
  padding: 6px 10px;
  text-align: center;
  border: 1px solid rgba(255, 255, 255, 0.1);
}

.preview-table th {
  background: rgba(33, 150, 243, 0.3);
}

.more-row {
  text-align: center;
  color: #ff9800;
}

.query-result-empty {
  text-align: center;
  padding: 40px;
  color: rgba(255, 255, 255, 0.5);
}

.loading-text {
  color: #FF9800;
  font-style: italic;
  animation: pulse 1.5s infinite;
}

.error-text {
  color: #F44336;
  font-style: italic;
}

@keyframes pulse {
  0% { opacity: 0.6; }
  50% { opacity: 1; }
  100% { opacity: 0.6; }
}

.motion-running { color: #22c55e !important; font-weight: 600; }
.motion-waiting { color: #f59e0b !important; font-weight: 600; }
</style>

<style scoped src="../assets/mission-dashboard.css"></style>
