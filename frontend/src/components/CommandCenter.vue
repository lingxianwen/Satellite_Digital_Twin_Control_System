<template>
  <div class="command-page">
    <header class="command-header">
      <div class="header-title">
        <RouterLink data-action="quiet" to="/home" class="command-home-link">← 首页</RouterLink>
        <div><h1>遥控指令发送</h1></div>
      </div>

      <div class="global-target-card">
        <div class="target-label">
          <span>全局目标卫星</span>
          <strong>{{ selectedRoute.satelliteDisplayName || selectedRoute.satelliteName || '未选择' }}</strong>
        </div>

        <select v-model="selectedSatellite" aria-label="全局目标卫星"
          :disabled="sending || groupSending || !satelliteRoutes.length">
          <option v-if="!satelliteRoutes.length" value="">暂无目标卫星</option>
          <option
              v-for="route in satelliteRoutes"
              :key="route.satelliteName"
              :value="route.satelliteName"
          >
            {{ route.satelliteDisplayName }}（{{ route.satelliteName }}）
          </option>
        </select>

        <div class="target-route">
          <span>MQ</span>
          <code>{{ selectedRoute.exchangeName }} / {{ selectedRoute.routingKey }} / {{ selectedRoute.queueName }}</code>
        </div>
      </div>

      <span class="role-badge" :class="role">{{ username }} / {{ roleLabel }}</span>
    </header>

    <section class="toolbar" aria-label="指令查询与管理">
      <div class="command-query">
        <input
            v-model="query.keyword"
            aria-label="搜索指令"
            placeholder="搜索指令代号 / K号 / 指令名称 / 目标设备"
            @keyup.enter="loadCommands"
        />

        <select v-model="query.cmdType" aria-label="指令类型" @change="loadCommands">
          <option value="">全部类型</option>
          <option value="ZOO">ZOO</option>
          <option value="TOO">TOO</option>
          <option value="DOO">DOO</option>
          <option value="ROO">ROO</option>
        </select>

        <select v-model="query.sourceSheet" aria-label="指令分表" @change="loadCommands">
          <option value="">全部分表</option>
          <option value="综合电子遥控指令汇总表">综合电子</option>
          <option value="GNC遥控指令汇总表">GNC</option>
          <option value="微推进遥控指令汇总表">微推进</option>
          <option value="跟瞄导航指令汇总表">跟瞄导航</option>
          <option value="星间通信机">星间通信机</option>
          <option value="软件注入">软件注入</option>
          <option value="载荷遥控指令汇总表">载荷遥控</option>
          <option value="推进点火遥控指令">推进点火</option>
          <option value="手动新增">手动新增</option>
        </select>

        <input
            v-model="query.packetApid"
            class="small-input"
            placeholder="APID"
            aria-label="遥控包 APID"
            @keyup.enter="loadCommands"
        />

        <button data-action="primary" type="button" class="btn primary" :disabled="loading" @click="loadCommands">{{ loading ? '查询中…' : '查询' }}</button>
        <button data-action="secondary" type="button" class="btn secondary" @click="resetQuery">重置</button>
      </div>

      <div class="header-actions">
        <div class="command-import">
          <select v-model="importSatellite" class="import-satellite-select" aria-label="导入指令的卫星"
            :disabled="importing || sending || groupSending || !satelliteRoutes.length">
            <option v-if="!satelliteRoutes.length" value="">暂无导入目标</option>
            <option v-for="route in satelliteRoutes" :key="route.satelliteName" :value="route.satelliteName">
              导入到 {{ route.satelliteDisplayName }}（{{ route.satelliteName }}）
            </option>
          </select>
          <label data-action="secondary" class="btn import-button">
            {{ importing ? '导入中…' : '导入 Excel' }}
            <input type="file" accept=".xlsx,.xls" :disabled="importing || sending || groupSending || !importSatellite" @change="importCommandExcel" />
          </label>
        </div>
        <button data-action="primary" type="button" class="btn primary" @click="openAddModal">新增指令</button>
        <button data-action="secondary" type="button" class="btn group-button" @click="openGroupModal">指令组（{{ commandGroup.length }}）</button>
        <button data-action="secondary" type="button" class="btn secondary" @click="showLogModal = true">操作日志</button>
      </div>
    </section>

    <section class="ignition-quick-bar" aria-label="推进点火遥控指令快捷下发">
      <div class="ignition-bar-head">
        <strong>🔥 推进点火遥控指令联动</strong>
        <span>点击后经真实遥控接口编码（EB90/CCSDS）下发并同步驱动三维视景尾焰与内部推进波</span>
        <RouterLink data-action="quiet" data-size="compact" to="/mission" class="ignition-view-link">前往视景查看 →</RouterLink>
      </div>
      <div class="ignition-quick-btns">
        <button
          v-for="item in ignitionQuickButtons"
          :key="item.code"
          type="button"
          class="ign-btn"
          :class="[item.kind, { active: activeIgnitionCode === item.code }]"
          :disabled="sending || !canSend || !selectedSatellite || !ignitionCmdByCode[item.code]"
          @click="sendQuickIgnition(item.code)"
        >
          {{ item.label }}
        </button>
      </div>
      <p v-if="ignitionFeedback" class="ignition-feedback" :class="{ error: ignitionFeedbackError }" role="status">
        {{ ignitionFeedback }}
      </p>
    </section>

    <main class="content">
      <section class="list-panel">
        <div class="panel-title">
          <span>指令列表</span>
          <em>{{ commands.length }} / {{ total }}</em>
        </div>

        <div v-if="loading" class="loading">正在加载指令库...</div>

        <div v-else class="command-list">
            <button
              type="button"
              v-for="cmd in commands"
              :key="cmd.id"
              class="command-item"
              :class="{
              active: selected?.id === cmd.id,
              grouped: isCommandGrouped(cmd.id),
              danger: cmd.riskLevel === 'DANGER',
              warn: cmd.riskLevel === 'WARN'
            }"
              :aria-pressed="selected?.id === cmd.id"
              @click="selectCommand(cmd)"
          >
            <span class="item-top">
              <span class="command-select">
                <strong>{{ cmd.cmdCode }}</strong>
              </span>
              <span>{{ cmd.cmdType || '-' }}</span>
            </span>

            <span class="item-name">{{ cmd.cmdName }}</span>

            <span class="item-meta">
              <span>{{ cmd.targetDevice || '未知设备' }}</span>
              <span>APID: {{ cmd.packetApid || '-' }}</span>
              <span v-if="cmd.paramRequired === 1" class="param-tag">需设定值</span>
              <span v-if="cmd.riskLevel" :class="['risk-tag', cmd.riskLevel]">
                {{ cmd.riskLevel }}
              </span>
            </span>
          </button>

          <div v-if="commands.length === 0" class="empty-list">
            未查询到指令
          </div>
        </div>

        <div class="pager">
          <button data-action="secondary" type="button" class="btn secondary" :disabled="query.pageNo <= 1" @click="prevPage">
            上一页
          </button>

          <span>第 {{ query.pageNo }} 页</span>

          <button data-action="secondary" type="button" class="btn secondary" :disabled="commands.length < query.pageSize" @click="nextPage">
            下一页
          </button>
        </div>
      </section>

      <section class="detail-panel">
        <template v-if="selected">
          <div class="panel-title">
            <span>指令详情</span>

            <div class="detail-actions">
              <em :class="selected.riskLevel">
                {{ selected.riskLevel || 'NORMAL' }}
              </em>

              <button data-action="secondary" data-size="compact" type="button" class="mini-btn" @click="openEditModal">编辑</button>
              <button data-action="caution" data-size="compact" type="button" class="mini-btn warn" @click="disableCommand">停用</button>
              <button data-action="danger" data-size="compact" type="button" class="mini-btn danger" @click="deleteCommand">删除</button>
            </div>
          </div>

          <div class="detail-grid">
            <label>
              指令代号
              <input :value="selected.cmdCode" readonly />
            </label>

            <label>
              K号
              <input :value="selected.kCode || '-'" readonly />
            </label>

            <label class="full">
              指令名称
              <input :value="selected.cmdName" readonly />
            </label>

            <label>
              指令类型
              <input :value="selected.cmdType || '-'" readonly />
            </label>

            <label>
              来源分表
              <input :value="selected.sourceSheet || '-'" readonly />
            </label>

            <label>
              目标分系统
              <input :value="selected.targetSubsystem || '-'" readonly />
            </label>

            <label>
              目标设备
              <input :value="selected.targetDevice || '-'" readonly />
            </label>

            <label>
              遥控包 APID
              <input :value="selected.packetApid || '-'" readonly />
            </label>

            <label>
              包序列标志
              <input :value="selected.packetSeqFlag || '-'" readonly />
            </label>

            <label>
              包名称或序列计数
              <input :value="selected.packetNameOrCount || '-'" readonly />
            </label>

            <label class="full">
              用途功能
              <textarea :value="selected.purpose || '无'" readonly></textarea>
            </label>

            <label class="full">
              发送条件
              <textarea :value="selected.sendCondition || '无'" readonly></textarea>
            </label>

            <label class="full">
              执行条件
              <textarea :value="selected.executeCondition || '无'" readonly></textarea>
            </label>

            <label class="full">
              指令单元数据 Payload Hex
              <textarea class="hex-box" :value="selected.payloadHex" readonly></textarea>
            </label>

            <label class="full">
              备注
              <textarea :value="selected.remark || '无'" readonly></textarea>
            </label>
          </div>

          <div v-if="paramFields.length > 0" class="param-panel">
            <h3>参数设定</h3>

            <div class="param-grid">
              <label v-for="p in paramFields" :key="p.name">
                {{ p.label || p.name }}
                <input
                    v-model="sendParams[p.name]"
                    :placeholder="buildParamPlaceholder(p)"
                />
              </label>
            </div>
          </div>

          <div class="send-area">
            <div class="send-target-summary">
              <span>将发送至</span>
              <strong>{{ selectedRoute.satelliteDisplayName || selectedRoute.satelliteName || '未选择卫星' }}</strong>
              <code>{{ selectedRoute.exchangeName }} / {{ selectedRoute.routingKey }} / {{ selectedRoute.queueName }}</code>
            </div>

            <button data-action="caution" type="button"
                class="btn danger"
                :disabled="sending || !canSend || !selectedSatellite"
                @click="sendCommand"
            >
              {{ sending ? '发送中...' : '发送指令' }}
            </button>

            <span v-if="!canSend" class="no-auth">
              当前用户无遥控指令发送权限
            </span>
          </div>
        </template>

        <div v-else class="empty">
          请选择左侧指令
        </div>
      </section>

      <section class="history-panel">
        <div class="panel-title">
          <span>历史发送指令</span>
          <button data-action="secondary" data-size="compact" type="button" class="mini-btn" @click="loadSendHistory">刷新</button>
        </div>

        <div class="history-toolbar">
          <input v-model="historyQuery.keyword" placeholder="指令/操作人/HEX" @keyup.enter="loadSendHistory" />
          <select v-model="historyQuery.sendStatus" @change="loadSendHistory">
            <option value="">全部状态</option>
            <option value="SUCCESS">成功</option>
            <option value="FAILED">失败</option>
          </select>
          <button data-action="secondary" data-size="compact" type="button" class="mini-btn" @click="resetHistoryQuery">重置</button>
        </div>

        <div v-if="historyLoading" class="loading">正在加载发送历史...</div>
        <div v-else class="history-list">
          <div v-for="item in sendHistory" :key="item.id" class="history-item" :class="item.sendStatus?.toLowerCase()">
            <div class="history-top">
              <strong>{{ item.cmdCode }}</strong>
              <span>{{ item.sendStatus || '-' }}</span>
            </div>
            <div class="history-name">{{ item.cmdName || '-' }}</div>
            <div class="history-meta">
              <span>来源 {{ item.sourceName || '—' }} · 目的 {{ item.destinationName || '—' }}</span>
              <span>{{ item.operatorName || '-' }} / {{ item.operatorRole || '-' }}</span>
              <time>{{ formatDateTime(item.createTime) }}</time>
            </div>
            <code>{{ item.finalHex || item.payloadHex || '-' }}</code>
          </div>
          <div v-if="sendHistory.length === 0" class="empty-list">暂无发送历史</div>
        </div>

        <div class="pager">
          <button data-action="secondary" type="button" class="btn secondary" :disabled="historyQuery.pageNo <= 1" @click="prevHistoryPage">上一页</button>
          <span>第 {{ historyQuery.pageNo }} 页 / {{ historyTotal }} 条</span>
          <button data-action="secondary" type="button" class="btn secondary" :disabled="sendHistory.length < historyQuery.pageSize" @click="nextHistoryPage">下一页</button>
        </div>
      </section>
    </main>

    <div v-if="showLogModal" class="modal-mask" @click.self="showLogModal = false">
      <div class="modal log-modal">
        <div class="modal-title">
          <span>操作日志</span>
          <button data-action="quiet" data-size="icon" type="button" aria-label="关闭操作日志" @click="showLogModal = false">×</button>
        </div>

        <div class="modal-log-toolbar">
          <button data-action="secondary" data-size="compact" type="button" class="mini-btn" @click="logs = []">清空日志</button>
        </div>

        <div class="logs">
          <div v-for="log in logs" :key="log.id" class="log" :class="log.type">
            <span>{{ log.time }}</span>
            <p>{{ log.msg }}</p>
          </div>
          <div v-if="logs.length === 0" class="empty-list">暂无操作日志</div>
        </div>
      </div>
    </div>

    <div v-if="showModal" class="modal-mask">
      <div class="modal">
        <div class="modal-title">
          <span>{{ modalMode === 'add' ? '新增遥控指令' : '编辑遥控指令' }}</span>
          <button data-action="quiet" data-size="icon" type="button" aria-label="关闭指令编辑" @click="closeModal">×</button>
        </div>

        <div class="add-form">
          <label>
            指令代号 *
            <input v-model="form.cmdCode" placeholder="例如 K55003" />
          </label>

          <label>
            K号
            <input v-model="form.kCode" placeholder="例如 K55003" />
          </label>

          <label class="full">
            指令名称 *
            <input v-model="form.cmdName" placeholder="请输入指令名称" />
          </label>

          <label>
            来源分表
            <input v-model="form.sourceSheet" placeholder="例如 手动新增" />
          </label>

          <label>
            指令类型
            <select v-model="form.cmdType">
              <option value="ZOO">ZOO</option>
              <option value="TOO">TOO</option>
              <option value="DOO">DOO</option>
              <option value="ROO">ROO</option>
            </select>
          </label>

          <label>
            发送方分系统
            <input v-model="form.senderSubsystem" />
          </label>

          <label>
            发送方设备
            <input v-model="form.senderDevice" />
          </label>

          <label>
            目标分系统
            <input v-model="form.targetSubsystem" />
          </label>

          <label>
            目标设备
            <input v-model="form.targetDevice" />
          </label>

          <label>
            遥控包 APID
            <input v-model="form.packetApid" placeholder="例如 011A" />
          </label>

          <label>
            包序列标志
            <input v-model="form.packetSeqFlag" placeholder="默认 11" />
          </label>

          <label>
            包名称或序列计数
            <input v-model="form.packetNameOrCount" placeholder="默认 00000000000000" />
          </label>

          <label>
            属性
            <input v-model="form.cmdAttr" />
          </label>

          <label>
            通道号
            <input v-model="form.channelNo" />
          </label>

          <label>
            风险级别
            <select v-model="form.riskLevel">
              <option value="NORMAL">NORMAL</option>
              <option value="WARN">WARN</option>
              <option value="DANGER">DANGER</option>
            </select>
          </label>

          <label class="full">
            指令单元数据 Payload Hex *
            <textarea v-model="form.payloadHex" placeholder="例如 800A80551C001C00000A"></textarea>
          </label>

          <label class="full">
            用途功能
            <textarea v-model="form.purpose"></textarea>
          </label>

          <label class="full">
            发送条件
            <textarea v-model="form.sendCondition"></textarea>
          </label>

          <label class="full">
            执行条件
            <textarea v-model="form.executeCondition"></textarea>
          </label>

          <label class="check-line full">
            <input type="checkbox" v-model="formParamRequired" />
            该指令需要设定值
          </label>

          <template v-if="formParamRequired">
            <label>
              参数名称
              <input v-model="paramConfig.name" placeholder="默认 value" />
            </label>

            <label>
              参数显示名
              <input v-model="paramConfig.label" placeholder="例如 设定值" />
            </label>

            <label>
              参数类型
              <select v-model="paramConfig.type">
                <option value="uint8">uint8</option>
                <option value="uint16">uint16</option>
                <option value="int16">int16</option>
                <option value="uint32">uint32</option>
                <option value="float">float</option>
              </select>
            </label>

            <label>
              参数起始字节
              <input v-model.number="form.paramStartByte" placeholder="0基，不填则默认替换末尾" />
            </label>

            <label>
              最小值
              <input v-model.number="paramConfig.min" />
            </label>

            <label>
              最大值
              <input v-model.number="paramConfig.max" />
            </label>
          </template>

          <label class="full">
            备注
            <textarea v-model="form.remark"></textarea>
          </label>
        </div>

        <div class="modal-actions">
          <button data-action="secondary" type="button" class="btn secondary" @click="closeModal">取消</button>
          <button data-action="primary" type="button" class="btn primary" @click="submitForm">
            {{ modalMode === 'add' ? '保存新增' : '保存修改' }}
          </button>
        </div>
      </div>
    </div>

    <div v-if="showGroupModal" class="modal-mask">
      <div class="modal command-group-modal">
        <div class="modal-title">
          <div>
            <strong>指令组发送</strong>
            <span class="group-count">{{ commandGroup.length }} 条指令</span>
          </div>
          <button data-action="quiet" data-size="icon" type="button" aria-label="关闭指令组" :disabled="groupSending" @click="showGroupModal = false">×</button>
        </div>

        <div class="group-toolbar">
          <label>
            保存组名称
            <input
                v-model="commandGroupName"
                :disabled="groupSending"
                placeholder="请输入指令组名称"
            />
          </label>

          <label>
            已保存指令组
            <select v-model="selectedSavedGroupId" :disabled="groupSending">
              <option value="">请选择</option>
              <option
                  v-for="group in savedCommandGroups"
                  :key="group.id"
                  :value="group.id"
              >
                {{ group.groupName }}
              </option>
            </select>
          </label>

          <button data-action="primary" data-size="compact" type="button"
              class="mini-btn"
              :disabled="groupSending || commandGroup.length === 0"
              @click="saveCurrentCommandGroup"
          >
            保存组
          </button>

          <button data-action="secondary" data-size="compact" type="button"
              class="mini-btn"
              :disabled="groupSending || !selectedSavedGroupId"
              @click="loadSelectedCommandGroup"
          >
            载入组
          </button>

          <button data-action="danger" data-size="compact" type="button"
              class="mini-btn danger"
              :disabled="groupSending || !selectedSavedGroupId"
              @click="deleteSelectedCommandGroup"
          >
            删除组
          </button>

          <label>
            发送时间
            <select v-model="groupTimingMode" :disabled="groupSending">
              <option value="relative">相对间隔</option>
              <option value="absolute">绝对时间</option>
            </select>
          </label>

          <label v-if="groupTimingMode === 'relative'">
            指令间隔（秒）
            <input
                v-model.number="groupIntervalSeconds"
                type="number"
                min="0"
                max="3600"
                step="0.1"
                :disabled="groupSending"
            />
          </label>
          <label data-action="secondary" data-size="compact" class="mini-btn" title="Excel 首列标题为指令代号，之后按发送顺序填写">
            导入指令组 Excel
            <input type="file" accept=".xlsx,.xls" :disabled="groupSending" @change="importGroupExcel">
          </label>

          <div class="group-target-summary">
            <span>全局目标</span>
            <strong>{{ selectedRoute.satelliteDisplayName || selectedRoute.satelliteName || '未选择' }}</strong>
            <code>{{ selectedRoute.exchangeName }} / {{ selectedRoute.routingKey }} / {{ selectedRoute.queueName }}</code>
          </div>

          <button data-action="danger" data-size="compact" type="button"
              class="mini-btn danger"
              :disabled="groupSending || commandGroup.length === 0"
              @click="clearCommandGroup"
          >
            清空
          </button>
        </div>

        <section class="group-add-panel">
          <div class="group-add-toolbar">
            <input
                v-model="groupCommandQuery.keyword"
                placeholder="搜索指令代号 / K号 / 名称 / 目标设备"
                :disabled="groupSending"
                @keyup.enter="loadGroupCandidateCommands"
            />
            <select v-model="groupCommandQuery.cmdType" :disabled="groupSending" @change="loadGroupCandidateCommands">
              <option value="">全部类型</option>
              <option value="ZOO">ZOO</option>
              <option value="TOO">TOO</option>
              <option value="DOO">DOO</option>
              <option value="ROO">ROO</option>
            </select>
            <button data-action="secondary" data-size="compact" type="button" class="mini-btn" :disabled="groupCandidateLoading || groupSending" @click="loadGroupCandidateCommands">
              {{ groupCandidateLoading ? '查询中...' : '查询可添加指令' }}
            </button>
          </div>

          <div class="group-candidate-list">
            <div v-for="cmd in groupCandidateCommands" :key="cmd.id" class="group-candidate">
              <div>
                <strong>{{ cmd.cmdCode }}</strong>
                <span>{{ cmd.cmdName }}</span>
                <em>{{ cmd.cmdType || '-' }} / APID {{ cmd.packetApid || '-' }}</em>
              </div>
              <button data-action="secondary" data-size="compact" type="button"
                  class="mini-btn"
                  :disabled="groupSending || isCommandGrouped(cmd.id)"
                  @click="addGroupCommand(cmd)"
              >
                {{ isCommandGrouped(cmd.id) ? '已添加' : '添加' }}
              </button>
            </div>
            <div v-if="!groupCandidateLoading && groupCandidateCommands.length === 0" class="group-candidate-empty">
              未查询到可添加指令
            </div>
          </div>
        </section>

        <div v-if="commandGroup.length === 0" class="group-empty">
          请在上方搜索并添加需要发送的指令
        </div>

        <div v-else class="group-list">
          <div
              v-for="(item, index) in commandGroup"
              :key="item.uid"
              class="group-item"
              :class="[item.command.riskLevel?.toLowerCase(), item.status]"
          >
            <div class="group-order">{{ index + 1 }}</div>

            <div class="group-main">
              <div class="group-command-title">
                <strong>{{ item.command.cmdCode }}</strong>
                <span>{{ item.command.cmdName }}</span>
                <em :class="item.command.riskLevel">{{ item.command.riskLevel || 'NORMAL' }}</em>
              </div>

              <div
                  v-if="getCommandParamFields(item.command).length > 0"
                  class="group-param-grid"
              >
                <label
                    v-for="p in getCommandParamFields(item.command)"
                    :key="p.name"
                >
                  {{ p.label || p.name }}
                  <input
                      v-model="item.params[p.name || 'value']"
                      :disabled="groupSending"
                      :placeholder="buildParamPlaceholder(p)"
                  />
                </label>
              </div>

              <label v-if="groupTimingMode === 'absolute'" class="group-send-time">本地发送时间
                <input v-model="item.sendAt" type="datetime-local" step="1" :disabled="groupSending">
              </label>
              <div v-if="item.message" class="group-message">{{ item.message }}</div>
            </div>

            <span class="group-status" :class="item.status">
              {{ groupStatusText[item.status] || item.status }}
            </span>

            <div class="group-order-actions">
              <button data-action="secondary" data-size="icon" type="button"
                  title="上移"
                  :disabled="groupSending || index === 0"
                  @click="moveGroupCommand(index, -1)"
              >↑</button>
              <button data-action="secondary" data-size="icon" type="button"
                  title="下移"
                  :disabled="groupSending || index === commandGroup.length - 1"
                  @click="moveGroupCommand(index, 1)"
              >↓</button>
              <button data-action="danger" data-size="icon" type="button"
                  class="remove"
                  title="移除"
                  :disabled="groupSending"
                  @click="removeGroupCommand(item.command.id)"
              >×</button>
            </div>
          </div>
        </div>

        <div class="group-footer">
          <div class="group-progress">
            <span>进度 {{ completedGroupCount }} / {{ commandGroup.length }}</span>
            <div class="progress-track">
              <div class="progress-value" :style="{ width: `${groupProgress}%` }"></div>
            </div>
          </div>

          <button data-action="danger" type="button" v-if="groupSending" class="btn danger" @click="stopCommandGroup">
            停止后续发送
          </button>
          <button data-action="secondary" type="button" v-else class="btn secondary" @click="showGroupModal = false">关闭</button>
          <button data-action="caution" type="button"
              v-if="!groupSending"
              class="btn primary"
              :disabled="!canSend || !selectedSatellite || commandGroup.length === 0"
              @click="sendCommandGroup"
          >
            发送指令组
          </button>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup>
import { platformFetch } from '../utils/platformApi'
import { canCommandRole, getRoleLabel, getStoredRole } from '../utils/roles'
import { getCurrentScene } from '../simulation/sceneSources'
import { DEFAULT_ARM_POSE, IDLE_THRUSTERS, saveLiveManeuver } from '../simulation/digitalTwinBus'
import { computed, onMounted, onUnmounted, reactive, ref, watch } from 'vue'

const API_BASE = ''
const username = localStorage.getItem('satellite_username') || 'unknown'
const role = getStoredRole()

const roleLabel = computed(() => getRoleLabel(role))
const canSend = computed(() => canCommandRole(role))

const satelliteRoutes = ref([])

const selectedSatellite = ref('')
const importSatellite = ref('')

const selectedRoute = computed(() => {
  return satelliteRoutes.value.find(i => i.satelliteName === selectedSatellite.value) || {
    satelliteName: selectedSatellite.value,
    satelliteDisplayName: selectedSatellite.value,
    exchangeName: 'xw',
    routingKey: selectedSatellite.value || '-',
    queueName: selectedSatellite.value || '-'
  }
})

const commands = ref([])
const total = ref(0)
const selected = ref(null)
const logs = ref([])
const loading = ref(false)
const sending = ref(false)
const showGroupModal = ref(false)
const showLogModal = ref(false)
const importing = ref(false)
const commandGroup = ref([])
const savedCommandGroups = ref([])
const selectedSavedGroupId = ref('')
const commandGroupName = ref('')
const groupIntervalSeconds = ref(1)
const groupTimingMode = ref('relative')
const groupSending = ref(false)
const groupStopRequested = ref(false)
const groupCandidateCommands = ref([])
const groupCandidateLoading = ref(false)
const sendHistory = ref([])
const historyTotal = ref(0)
const historyLoading = ref(false)
const ignitionCmdByCode = ref({})
const activeIgnitionCode = ref('')
const ignitionFeedback = ref('')
const ignitionFeedbackError = ref(false)

const ignitionQuickButtons = [
  { code: 'K99001', label: '🔥 主发动机点火 (K99001)', kind: 'fire' },
  { code: 'K99002', label: '↻ 右偏航点火 (K99002)', kind: 'rcs' },
  { code: 'K99003', label: '↺ 左偏航点火 (K99003)', kind: 'rcs' },
  { code: 'K99004', label: '↑ 抬头点火 (K99004)', kind: 'rcs' },
  { code: 'K99005', label: '↓ 低头点火 (K99005)', kind: 'rcs' },
  { code: 'K99006', label: '⚡ 联合点火 (K99006)', kind: 'fire' },
  { code: 'K99007', label: '⏹ 全通道熄火 (K99007)', kind: 'stop' },
  { code: 'K99008', label: '👁 内部透视 (K99008)', kind: 'info' },
]

const groupStatusText = {
  pending: '等待发送',
  sending: '发送中',
  success: '发送成功',
  error: '发送失败',
  stopped: '已停止'
}

const completedGroupCount = computed(() => {
  return commandGroup.value.filter(item => ['success', 'error', 'stopped'].includes(item.status)).length
})

const groupProgress = computed(() => {
  if (commandGroup.value.length === 0) return 0
  return Math.round(completedGroupCount.value / commandGroup.value.length * 100)
})

const showModal = ref(false)
const modalMode = ref('add')
const formParamRequired = ref(false)

const query = reactive({
  keyword: '',
  cmdType: '',
  sourceSheet: '',
  packetApid: '',
  pageNo: 1,
  pageSize: 500
})

const historyQuery = reactive({
  keyword: '',
  sendStatus: '',
  pageNo: 1,
  pageSize: 20
})

const groupCommandQuery = reactive({
  keyword: '',
  cmdType: '',
  pageNo: 1,
  pageSize: 50
})

const sendParams = reactive({})

const defaultForm = () => ({
  id: null,
  sourceSheet: '手动新增',
  serialNo: '',
  senderSubsystem: '综合电子分系统',
  senderDevice: '中心计算机',
  targetSubsystem: '',
  targetDevice: '',
  cmdCode: '',
  kCode: '',
  cmdName: '',
  cmdType: 'TOO',
  cmdAttr: '',
  channelNo: '',
  purpose: '',
  sendCondition: '无',
  executeCondition: '无',
  packetSeqFlag: '11',
  packetNameOrCount: '00000000000000',
  packetApid: '',
  payloadHex: '',
  remark: '',
  paramRequired: 0,
  paramSchema: '[]',
  paramStartByte: null,
  riskLevel: 'NORMAL',
  enabled: 1
})

const form = reactive(defaultForm())

const paramConfig = reactive({
  name: 'value',
  label: '设定值',
  type: 'uint16',
  min: 0,
  max: 65535
})

function getCommandParamFields(command) {
  if (!command || Number(command.paramRequired) !== 1) {
    return []
  }

  try {
    if (!command.paramSchema) {
      return []
    }

    const arr = JSON.parse(command.paramSchema)
    return Array.isArray(arr) ? arr : []
  } catch (e) {
    return []
  }
}

const paramFields = computed(() => getCommandParamFields(selected.value))

function addLog(msg, type = 'info') {
  logs.value.unshift({
    id: `${Date.now()}-${Math.random()}`,
    time: new Date().toLocaleTimeString(),
    msg,
    type
  })

  if (logs.value.length > 120) {
    logs.value.pop()
  }
}

function buildParamPlaceholder(p) {
  const type = p.type || 'uint16'
  const min = p.min ?? '-'
  const max = p.max ?? '-'
  return `${type}，范围 ${min} ~ ${max}`
}

async function loadCommandSatellites() {
  try {
    const [resp, scene] = await Promise.all([
      platformFetch(`${API_BASE}/api/commands/satellites`),
      getCurrentScene().catch(() => null),
    ])
    const data = await resp.json()
    if (!resp.ok) throw new Error(data.message || `HTTP ${resp.status}`)
    const remoteList = Array.isArray(data) ? data : []

    let routes = []
    if (scene && Array.isArray(scene.satellites) && scene.satellites.length > 0) {
      routes = scene.satellites.map(sat => {
        const matched = sat.sourceCode && remoteList.find(item => item.satelliteCode === sat.sourceCode)
        if (matched) {
          const satelliteCode = String(matched.satelliteCode).trim()
          return {
            satelliteName: satelliteCode,
            satelliteDisplayName: String(sat.name || matched.satelliteName || satelliteCode).trim(),
            exchangeName: 'xw',
            routingKey: satelliteCode,
            queueName: satelliteCode,
            isSimulation: false,
          }
        }
        return {
          satelliteName: String(sat.id),
          satelliteDisplayName: String(sat.name || sat.code || sat.id).trim(),
          exchangeName: 'digital-twin',
          routingKey: String(sat.code || sat.id),
          queueName: 'local-sim',
          isSimulation: true,
        }
      })
    } else {
      const localRoutes = ['LOCAL-01', 'LOCAL-02', 'LOCAL-03', 'LOCAL-04'].map((code, idx) => ({
        satelliteName: code,
        satelliteDisplayName: `本地仿真星 ${idx + 1}`,
        exchangeName: 'digital-twin',
        routingKey: code,
        queueName: 'local-sim',
        isSimulation: true,
      }))
      const remoteRoutes = remoteList
        .filter(item => item?.satelliteCode)
        .map(item => {
          const satelliteCode = String(item.satelliteCode).trim()
          return {
            satelliteName: satelliteCode,
            satelliteDisplayName: String(item.satelliteName || satelliteCode).trim(),
            exchangeName: 'xw',
            routingKey: satelliteCode,
            queueName: satelliteCode,
            isSimulation: false,
          }
        })
      routes = [...localRoutes, ...remoteRoutes]
    }

    if (routes.length > 0) {
      satelliteRoutes.value = routes
      if (!routes.some(i => i.satelliteName === selectedSatellite.value)) {
        selectedSatellite.value = routes[0].satelliteName
      }
      if (!routes.some(i => i.satelliteName === importSatellite.value)) {
        importSatellite.value = selectedSatellite.value || routes[0].satelliteName
      }
    } else {
      satelliteRoutes.value = []
      selectedSatellite.value = ''
      importSatellite.value = ''
      addLog('未找到可用于发送指令的目标卫星', 'error')
    }
  } catch (e) {
    satelliteRoutes.value = []
    selectedSatellite.value = ''
    importSatellite.value = ''
    addLog(`加载目标卫星失败：${e.message}`, 'error')
  }
}

async function loadIgnitionCommands() {
  try {
    const resp = await platformFetch(`${API_BASE}/api/commands?sourceSheet=${encodeURIComponent('推进点火遥控指令')}&pageNo=1&pageSize=20`)
    if (!resp.ok) return
    const data = await resp.json()
    const list = Array.isArray(data) ? data : (data.records || [])
    const map = {}
    for (const cmd of list) {
      if (cmd?.cmdCode) map[String(cmd.cmdCode).toUpperCase()] = cmd
    }
    ignitionCmdByCode.value = map
  } catch {
    // Non-blocking quick bar fetch
  }
}

function applyIgnitionEffectToTwin(effect, targetSat) {
  if (!effect || !targetSat) return
  saveLiveManeuver({
    satelliteId: targetSat,
    cutaway: Boolean(effect.cutaway),
    attitudeDelta: {
      roll: Number(effect.attitudeDelta?.roll) || 0,
      pitch: Number(effect.attitudeDelta?.pitch) || 0,
      yaw: Number(effect.attitudeDelta?.yaw) || 0,
    },
    thrusters: { ...IDLE_THRUSTERS, ...(effect.thrusters || {}) },
    armPose: { ...DEFAULT_ARM_POSE },
    updatedAt: Date.now(),
  })
}

async function sendQuickIgnition(code) {
  const cmd = ignitionCmdByCode.value[code]
  if (!cmd || !canSend.value || !selectedSatellite.value || sending.value) return
  selected.value = cmd
  sending.value = true
  ignitionFeedback.value = ''
  ignitionFeedbackError.value = false
  try {
    const result = await requestCommandSend(cmd, {})
    activeIgnitionCode.value = code
    const label = result.ignitionEffect?.label || cmd.cmdName
    const targetName = selectedRoute.value.satelliteDisplayName || selectedSatellite.value
    ignitionFeedback.value = `已下发 ${cmd.cmdCode}「${label}」→ ${targetName}（FinalHex=${result.finalHex}），已同步三维视景！`
    addLog(`快捷推进指令成功：${cmd.cmdCode} ${label} -> ${targetName}，FinalHex=${result.finalHex}`, 'success')
  } catch (e) {
    ignitionFeedbackError.value = true
    ignitionFeedback.value = `下发失败：${e.message}`
    addLog(`快捷推进指令失败：${e.message}`, 'error')
  } finally {
    sending.value = false
    loadSendHistory()
  }
}

async function loadCommands() {
  loading.value = true

  try {
    const params = new URLSearchParams()

    if (query.keyword) params.set('keyword', query.keyword)
    if (query.cmdType) params.set('cmdType', query.cmdType)
    if (query.sourceSheet) params.set('sourceSheet', query.sourceSheet)
    if (query.packetApid) params.set('packetApid', query.packetApid)
    if (selectedSatellite.value && !selectedRoute.value.isSimulation) {
      params.set('satelliteName', selectedSatellite.value)
    }

    params.set('pageNo', String(query.pageNo))
    params.set('pageSize', String(query.pageSize))

    const resp = await platformFetch(`${API_BASE}/api/commands?${params.toString()}`)
    const data = await resp.json()

    if (!resp.ok) {
      throw new Error(data.message || `HTTP ${resp.status}`)
    }

    if (Array.isArray(data)) {
      commands.value = data
      total.value = data.length
    } else {
      commands.value = data.records || []
      total.value = data.total || commands.value.length
    }

    if (selected.value) {
      const current = commands.value.find(i => i.id === selected.value.id)
      if (current) {
        selected.value = current
      } else {
        selected.value = null
      }
    }

    addLog(`已加载 ${commands.value.length} 条指令`)
  } catch (e) {
    console.error(e)
    addLog(`加载指令失败：${e.message}`, 'error')
  } finally {
    loading.value = false
  }
}

async function importCommandExcel(event) {
  const file = event.target.files?.[0]
  if (!file) return

  if (!importSatellite.value) {
    addLog('导入失败：请选择导入指令归属的卫星', 'error')
    event.target.value = ''
    return
  }

  importing.value = true

  try {
    const formData = new FormData()
    formData.append('file', file)
    formData.append('satelliteName', importSatellite.value)

    const resp = await platformFetch(`${API_BASE}/api/commands/import/excel`, {
      method: 'POST',
      body: formData
    })

    const result = await resp.json().catch(() => ({}))
    const errors = Array.isArray(result.errors) && result.errors.length > 0
      ? `，前几条错误：${result.errors.slice(0, 3).join('；')}`
      : ''

    if (!resp.ok || result.success === false) {
      throw new Error((result.message || `HTTP ${resp.status}`) + errors)
    }

    addLog(
      `导入成功：${result.satelliteName || importSatellite.value} 新增 ${result.inserted || 0} 条，覆盖 ${result.updated || 0} 条，跳过 ${result.skipped || 0} 行`,
      'success'
    )
    query.pageNo = 1
    await loadCommands()
  } catch (e) {
    addLog(`导入失败：${e.message}`, 'error')
  } finally {
    importing.value = false
    event.target.value = ''
  }
}

async function loadSendHistory() {
  historyLoading.value = true

  try {
    const params = new URLSearchParams()

    if (historyQuery.keyword) params.set('keyword', historyQuery.keyword)
    if (historyQuery.sendStatus) params.set('sendStatus', historyQuery.sendStatus)

    params.set('pageNo', String(historyQuery.pageNo))
    params.set('pageSize', String(historyQuery.pageSize))

    const resp = await platformFetch(`${API_BASE}/api/commands/send/history?${params.toString()}`)
    const data = await resp.json()

    if (!resp.ok) {
      throw new Error(data.message || `HTTP ${resp.status}`)
    }

    if (Array.isArray(data)) {
      sendHistory.value = data
      historyTotal.value = data.length
    } else {
      sendHistory.value = data.records || []
      historyTotal.value = Number(data.total || sendHistory.value.length)
    }
  } catch (e) {
    addLog(`加载历史指令失败：${e.message}`, 'error')
  } finally {
    historyLoading.value = false
  }
}

function resetHistoryQuery() {
  historyQuery.keyword = ''
  historyQuery.sendStatus = ''
  historyQuery.pageNo = 1
  loadSendHistory()
}

function prevHistoryPage() {
  if (historyQuery.pageNo <= 1) return
  historyQuery.pageNo--
  loadSendHistory()
}

function nextHistoryPage() {
  historyQuery.pageNo++
  loadSendHistory()
}

function formatDateTime(value) {
  if (!value) return '-'
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return value
  return date.toLocaleString()
}

async function loadGroupCandidateCommands() {
  groupCandidateLoading.value = true

  try {
    const params = new URLSearchParams()

    if (groupCommandQuery.keyword) params.set('keyword', groupCommandQuery.keyword)
    if (groupCommandQuery.cmdType) params.set('cmdType', groupCommandQuery.cmdType)
    if (selectedSatellite.value && !selectedRoute.value.isSimulation) params.set('satelliteName', selectedSatellite.value)

    params.set('pageNo', String(groupCommandQuery.pageNo))
    params.set('pageSize', String(groupCommandQuery.pageSize))

    const resp = await platformFetch(`${API_BASE}/api/commands?${params.toString()}`)
    const data = await resp.json()

    if (!resp.ok) {
      throw new Error(data.message || `HTTP ${resp.status}`)
    }

    groupCandidateCommands.value = Array.isArray(data) ? data : (data.records || [])
  } catch (e) {
    addLog(`查询可添加指令失败：${e.message}`, 'error')
  } finally {
    groupCandidateLoading.value = false
  }
}

function resetQuery() {
  query.keyword = ''
  query.cmdType = ''
  query.sourceSheet = ''
  query.packetApid = ''
  query.pageNo = 1
  loadCommands()
}

function prevPage() {
  if (query.pageNo <= 1) return
  query.pageNo--
  loadCommands()
}

function nextPage() {
  query.pageNo++
  loadCommands()
}

function selectCommand(cmd) {
  selected.value = cmd

  Object.keys(sendParams).forEach(k => delete sendParams[k])

  paramFields.value.forEach(p => {
    sendParams[p.name || 'value'] = ''
  })
}

function createGroupParams(command) {
  const params = {}

  getCommandParamFields(command).forEach(p => {
    const name = p.name || 'value'
    params[name] = selected.value?.id === command.id && sendParams[name] !== undefined
      ? sendParams[name]
      : ''
  })

  return params
}

function isCommandGrouped(commandId) {
  return commandGroup.value.some(item => item.command.id === commandId)
}

function openGroupModal() {
  showGroupModal.value = true
  void loadSavedCommandGroups()
  if (groupCandidateCommands.value.length === 0) {
    loadGroupCandidateCommands()
  }
}

function addGroupCommand(command) {
  if (groupSending.value || isCommandGrouped(command.id)) return

  commandGroup.value.push({
    uid: `${command.id}-${Date.now()}-${Math.random()}`,
    command: { ...command },
    params: createGroupParams(command),
    status: 'pending',
    message: ''
  })
}

function toggleGroupCommand(command) {
  if (groupSending.value) return

  if (isCommandGrouped(command.id)) {
    removeGroupCommand(command.id)
    return
  }

  commandGroup.value.push({
    uid: `${command.id}-${Date.now()}-${Math.random()}`,
    command: { ...command },
    params: createGroupParams(command),
    status: 'pending',
    message: ''
  })
}

function removeGroupCommand(commandId) {
  if (groupSending.value) return
  commandGroup.value = commandGroup.value.filter(item => item.command.id !== commandId)
}

function moveGroupCommand(index, direction) {
  if (groupSending.value) return

  const targetIndex = index + direction
  if (targetIndex < 0 || targetIndex >= commandGroup.value.length) return

  const next = [...commandGroup.value]
  const [item] = next.splice(index, 1)
  next.splice(targetIndex, 0, item)
  commandGroup.value = next
}

function clearCommandGroup() {
  if (groupSending.value) return
  commandGroup.value = []
}

async function loadSavedCommandGroups() {
  try {
    const resp = await platformFetch(`${API_BASE}/api/commands/groups`)
    const data = await resp.json()

    if (!resp.ok) {
      throw new Error(data.message || `HTTP ${resp.status}`)
    }

    savedCommandGroups.value = Array.isArray(data) ? data : []
  } catch (e) {
    addLog(`加载保存指令组失败：${e.message}`, 'error')
  }
}

function buildCommandGroupPayload() {
  return {
    groupName: commandGroupName.value.trim(),
    satelliteName: selectedSatellite.value,
    intervalSeconds: Number(groupIntervalSeconds.value) || 0,
    createdBy: username,
    items: commandGroup.value.map(item => ({
      commandId: item.command.id,
      params: { ...item.params },
      sendAt: groupTimingMode.value === 'absolute' ? new Date(item.sendAt).toISOString() : null
    }))
  }
}

async function saveCurrentCommandGroup() {
  if (groupSending.value) return

  if (!commandGroupName.value.trim()) {
    addLog('请先填写保存组名称', 'error')
    return
  }

  if (commandGroup.value.length === 0) {
    addLog('指令组为空，无法保存', 'error')
    return
  }
  const scheduleError = validateSchedule(false)
  if (scheduleError) {
    addLog(scheduleError, 'error')
    return
  }

  try {
    const payload = buildCommandGroupPayload()
    const isUpdate = !!selectedSavedGroupId.value
    const url = isUpdate
      ? `${API_BASE}/api/commands/groups/${selectedSavedGroupId.value}`
      : `${API_BASE}/api/commands/groups`

    const resp = await platformFetch(url, {
      method: isUpdate ? 'PUT' : 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(payload)
    })
    const result = await resp.json()

    if (!resp.ok || result.success === false) {
      throw new Error(result.message || '保存指令组失败')
    }

    selectedSavedGroupId.value = result.id
    await loadSavedCommandGroups()
    addLog(`指令组已保存：${payload.groupName}`, 'success')
  } catch (e) {
    addLog(`保存指令组失败：${e.message}`, 'error')
  }
}

async function loadSelectedCommandGroup() {
  if (!selectedSavedGroupId.value || groupSending.value) return

  try {
    const resp = await platformFetch(`${API_BASE}/api/commands/groups/${selectedSavedGroupId.value}`)
    const group = await resp.json()

    if (!resp.ok) {
      throw new Error(group.message || `HTTP ${resp.status}`)
    }

    if (group.satelliteName !== selectedSatellite.value) {
      throw new Error('请选择该指令组对应的目标卫星。')
    }
    commandGroupName.value = group.groupName || ''
    groupIntervalSeconds.value = Number(group.intervalSeconds ?? 1)
    groupTimingMode.value = group.items?.some(item => item.sendAt) ? 'absolute' : 'relative'
    commandGroup.value = Array.isArray(group.items)
      ? group.items
          .filter(item => item.command)
          .map(item => ({
            uid: `${item.commandId}-${Date.now()}-${Math.random()}`,
            command: { ...item.command },
            params: { ...(item.params || {}) },
            sendAt: item.sendAt ? localScheduleTime(item.sendAt) : '',
            status: 'pending',
            message: ''
          }))
      : []

    addLog(`已载入指令组：${commandGroupName.value}（${commandGroup.value.length} 条）`, 'success')
  } catch (e) {
    addLog(`载入指令组失败：${e.message}`, 'error')
  }
}

function localScheduleTime(value) {
  const time = new Date(value)
  if (!Number.isFinite(time.getTime())) return ''
  return new Date(time.getTime() - time.getTimezoneOffset() * 60000).toISOString().slice(0, 19)
}

async function importGroupExcel(event) {
  const file = event.target.files?.[0]
  event.target.value = ''
  const satellite = selectedSatellite.value
  if (!file || !satellite || groupSending.value) return
  if (commandGroup.value.length && !window.confirm('用 Excel 中的指令替换当前未保存的指令组？')) return
  const form = new FormData()
  form.set('file', file)
  form.set('satelliteName', satellite)
  try {
    const response = await platformFetch('/api/commands/groups/import/excel', { method: 'POST', body: form })
    const items = await response.json()
    if (!response.ok) throw new Error(items.message || '无法导入指令组')
    if (selectedSatellite.value !== satellite || groupSending.value) return
    commandGroup.value = items.map((command, index) => ({
      uid: `import-${index}`, command, params: createGroupParams(command), status: 'pending', message: '', sendAt: '',
    }))
    selectedSavedGroupId.value = ''
    commandGroupName.value = file.name.replace(/\.[^.]+$/, '')
    addLog(`已导入 ${items.length} 条指令，可检查后保存指令组。`, 'success')
  } catch (error) {
    addLog(error.message, 'error')
  }
}

async function deleteSelectedCommandGroup() {
  if (!selectedSavedGroupId.value || groupSending.value) return

  const group = savedCommandGroups.value.find(item => String(item.id) === String(selectedSavedGroupId.value))
  const ok = window.confirm(`确认删除保存的指令组：${group?.groupName || selectedSavedGroupId.value}？`)
  if (!ok) return

  try {
    const resp = await platformFetch(`${API_BASE}/api/commands/groups/${selectedSavedGroupId.value}`, {
      method: 'DELETE'
    })
    const result = await resp.json()

    if (!resp.ok || result.success === false) {
      throw new Error(result.message || '删除指令组失败')
    }

    selectedSavedGroupId.value = ''
    commandGroupName.value = ''
    await loadSavedCommandGroups()
    addLog('保存的指令组已删除', 'success')
  } catch (e) {
    addLog(`删除指令组失败：${e.message}`, 'error')
  }
}

function cleanHex(hex) {
  if (!hex) return ''
  return String(hex).replace(/\s+/g, '').toUpperCase()
}

function getByteLengthByType(type) {
  const map = {
    uint8: 1,
    uint16: 2,
    int16: 2,
    uint32: 4,
    float: 4
  }

  return map[type] || 2
}

function resetForm() {
  const fresh = defaultForm()
  Object.keys(fresh).forEach(k => {
    form[k] = fresh[k]
  })

  formParamRequired.value = false
  paramConfig.name = 'value'
  paramConfig.label = '设定值'
  paramConfig.type = 'uint16'
  paramConfig.min = 0
  paramConfig.max = 65535
}

function openAddModal() {
  resetForm()
  modalMode.value = 'add'
  showModal.value = true
}

function openEditModal() {
  if (!selected.value) return

  resetForm()

  Object.keys(form).forEach(k => {
    if (selected.value[k] !== undefined && selected.value[k] !== null) {
      form[k] = selected.value[k]
    }
  })

  formParamRequired.value = Number(selected.value.paramRequired) === 1

  if (formParamRequired.value && selected.value.paramSchema) {
    try {
      const arr = JSON.parse(selected.value.paramSchema)
      if (Array.isArray(arr) && arr.length > 0) {
        const p = arr[0]
        paramConfig.name = p.name || 'value'
        paramConfig.label = p.label || '设定值'
        paramConfig.type = p.type || 'uint16'
        paramConfig.min = p.min ?? 0
        paramConfig.max = p.max ?? 65535
      }
    } catch (e) {
      console.warn(e)
    }
  }

  modalMode.value = 'edit'
  showModal.value = true
}

function closeModal() {
  showModal.value = false
}

function buildParamSchema() {
  if (!formParamRequired.value) {
    return '[]'
  }

  const byteLength = getByteLengthByType(paramConfig.type)

  const schema = [
    {
      name: paramConfig.name || 'value',
      label: paramConfig.label || '设定值',
      type: paramConfig.type,
      min: Number(paramConfig.min),
      max: Number(paramConfig.max),
      byteLength,
      endian: 'BE',
      offsetFromEnd: byteLength
    }
  ]

  return JSON.stringify(schema)
}

function buildSubmitPayload() {
  return {
    ...form,
    satelliteName: selectedSatellite.value,
    payloadHex: cleanHex(form.payloadHex),
    paramRequired: formParamRequired.value ? 1 : 0,
    paramSchema: buildParamSchema(),
    paramStartByte:
        formParamRequired.value && form.paramStartByte !== '' && form.paramStartByte !== null
            ? Number(form.paramStartByte)
            : null,
    riskLevel: form.riskLevel || 'NORMAL',
    packetSeqFlag: form.packetSeqFlag || '11',
    packetNameOrCount: form.packetNameOrCount || '00000000000000'
  }
}

async function submitForm() {
  if (!form.cmdCode || !form.cmdName || !form.payloadHex) {
    addLog('保存失败：指令代号、指令名称、Payload Hex 不能为空', 'error')
    return
  }

  const payload = buildSubmitPayload()

  if (payload.payloadHex.length % 2 !== 0) {
    addLog('保存失败：Payload Hex 长度必须为偶数', 'error')
    return
  }

  if (!/^[0-9A-F]+$/.test(payload.payloadHex)) {
    addLog('保存失败：Payload Hex 只能包含 0-9 和 A-F', 'error')
    return
  }

  try {
    const isEdit = modalMode.value === 'edit'
    const url = isEdit
        ? `${API_BASE}/api/commands/${form.id}`
        : `${API_BASE}/api/commands`

    const method = isEdit ? 'PUT' : 'POST'

    const resp = await platformFetch(url, {
      method,
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(payload)
    })

    const result = await resp.json()

    if (!resp.ok || result.success === false) {
      throw new Error(result.message || '保存失败')
    }

    addLog(isEdit ? `修改成功：${form.cmdCode}` : `新增成功：${form.cmdCode}`, 'success')
    showModal.value = false
    await loadCommands()
  } catch (e) {
    console.error(e)
    addLog(`保存失败：${e.message}`, 'error')
  }
}

async function deleteCommand() {
  if (!selected.value) return

  const ok = window.confirm(`确认物理删除指令：${selected.value.cmdName}？`)
  if (!ok) return

  try {
    const resp = await platformFetch(`${API_BASE}/api/commands/${selected.value.id}`, {
      method: 'DELETE'
    })

    const result = await resp.json()

    if (!resp.ok || result.success === false) {
      throw new Error(result.message || '删除失败')
    }

    addLog(`删除成功：${selected.value.cmdCode}`, 'success')
    selected.value = null
    await loadCommands()
  } catch (e) {
    addLog(`删除失败：${e.message}`, 'error')
  }
}

async function disableCommand() {
  if (!selected.value) return

  const ok = window.confirm(`确认停用指令：${selected.value.cmdName}？`)
  if (!ok) return

  try {
    const resp = await platformFetch(`${API_BASE}/api/commands/${selected.value.id}/disable`, {
      method: 'PUT'
    })

    const result = await resp.json()

    if (!resp.ok || result.success === false) {
      throw new Error(result.message || '停用失败')
    }

    addLog(`停用成功：${selected.value.cmdCode}`, 'success')
    selected.value = null
    await loadCommands()
  } catch (e) {
    addLog(`停用失败：${e.message}`, 'error')
  }
}

async function requestCommandSend(command, params = {}) {
  const resp = await platformFetch(`${API_BASE}/api/commands/send`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({
      commandId: command.id,
      satelliteName: selectedSatellite.value,
      operatorName: username,
      operatorRole: role,
      params: { ...params }
    })
  })

  const result = await resp.json()

  if (!resp.ok || result.success === false) {
    throw new Error(result.message || '发送失败')
  }

  if (result.ignitionEffect) {
    const targetId = result.satelliteName || selectedSatellite.value
    applyIgnitionEffectToTwin(result.ignitionEffect, targetId)
    activeIgnitionCode.value = command.cmdCode || ''
    ignitionFeedbackError.value = false
    ignitionFeedback.value = `已触发三维联动：${command.cmdCode}「${result.ignitionEffect.label || command.cmdName}」→ ${selectedRoute.value.satelliteDisplayName || targetId}`
  }

  return result
}

async function sendCommand() {
  if (!selected.value) {
    addLog('请选择指令', 'error')
    return
  }

  if (!canSend.value) {
    addLog('当前用户无发送权限', 'error')
    return
  }

  if (!selectedSatellite.value) {
    addLog('请选择有效的目标卫星', 'error')
    return
  }

  if (Number(selected.value.paramRequired) === 1) {
    for (const p of paramFields.value) {
      const name = p.name || 'value'
      if (sendParams[name] === undefined || sendParams[name] === '') {
        addLog(`请填写参数：${p.label || name}`, 'error')
        return
      }
    }
  }

  const route = selectedRoute.value
  const targetInfo = `${route.satelliteName}（exchange=${route.exchangeName}，routingKey=${route.routingKey}，queue=${route.queueName}）`

  if (selected.value.riskLevel === 'DANGER') {
    const ok = window.confirm(
        `【危险指令】${selected.value.cmdName}\n目标卫星：${targetInfo}\n该操作可能影响系统状态，确认发送？`
    )
    if (!ok) return
  } else {
    const ok = window.confirm(`确认向 ${targetInfo} 发送指令：${selected.value.cmdName}？`)
    if (!ok) return
  }

  sending.value = true

  try {
    const result = await requestCommandSend(selected.value, sendParams)

    addLog(
        `发送成功：${selected.value.cmdCode} -> ${result.satelliteName || selectedSatellite.value}` +
        `（${result.exchange || route.exchangeName}/${result.routingKey || route.routingKey}/${result.queueName || route.queueName}），FinalHex=${result.finalHex}`,
        'success'
    )
  } catch (e) {
    console.error(e)
    addLog(`发送失败：${e.message}`, 'error')
  } finally {
    sending.value = false
    loadSendHistory()
  }
}

function validateGroupItems() {
  for (const item of commandGroup.value) {
    for (const p of getCommandParamFields(item.command)) {
      const name = p.name || 'value'
      if (item.params[name] === undefined || item.params[name] === '') {
        return `${item.command.cmdCode} 缺少参数：${p.label || name}`
      }
    }
  }

  return ''
}

async function waitForGroupInterval(milliseconds) {
  const deadline = Date.now() + milliseconds

  while (!groupStopRequested.value && Date.now() < deadline) {
    await new Promise(resolve => setTimeout(resolve, Math.min(100, deadline - Date.now())))
  }
}

function validateSchedule(requireFuture) {
  if (groupTimingMode.value !== 'absolute') return ''
  let previous = requireFuture ? Date.now() : -Infinity
  for (const item of commandGroup.value) {
    const time = new Date(item.sendAt).getTime()
    if (!Number.isFinite(time) || time <= previous) return requireFuture
      ? '请填写未来的发送时间并按顺序递增。'
      : '请填写每条指令的发送时间并按顺序递增。'
    previous = time
  }
  return ''
}

function stopCommandGroup() {
  groupStopRequested.value = true
  addLog('已请求停止指令组，将不再发送后续指令', 'info')
}

async function sendCommandGroup() {
  if (!canSend.value) {
    addLog('当前用户无发送权限', 'error')
    return
  }

  if (!selectedSatellite.value || commandGroup.value.length === 0) {
    addLog('请选择目标卫星并添加指令', 'error')
    return
  }

  const scheduled = groupTimingMode.value === 'absolute'
  const scheduleError = validateSchedule(true)
  if (scheduleError) {
    addLog(scheduleError, 'error')
    return
  }
  const interval = scheduled ? 0 : Number(groupIntervalSeconds.value)
  if (!Number.isFinite(interval) || interval < 0 || interval > 3600) {
    addLog('指令间隔必须在 0 到 3600 秒之间', 'error')
    return
  }

  const validationError = validateGroupItems()
  if (validationError) {
    addLog(validationError, 'error')
    return
  }

  const dangerCount = commandGroup.value.filter(item => item.command.riskLevel === 'DANGER').length
  const route = selectedRoute.value
  const warning = dangerCount > 0
    ? `\n其中包含 ${dangerCount} 条危险指令，请确认操作风险。`
    : ''
  const ok = window.confirm(
      `确认向 ${route.satelliteName} 按当前顺序发送 ${commandGroup.value.length} 条指令？` +
      (scheduled ? '\n按填写的时间发送。请保持页面打开，错过时间的指令将跳过。' : `\n发送间隔：${interval} 秒`) + warning
  )
  if (!ok) return

  groupSending.value = true
  groupStopRequested.value = false
  commandGroup.value.forEach(item => {
    item.status = 'pending'
    item.message = ''
  })

  addLog(`指令组开始发送：${commandGroup.value.length} 条，间隔 ${interval} 秒`, 'info')

  try {
    for (let index = 0; index < commandGroup.value.length; index++) {
      const item = commandGroup.value[index]

      if (scheduled && !groupStopRequested.value) {
        const sendAt = new Date(item.sendAt).getTime()
        await waitForGroupInterval(sendAt - Date.now())
        if (!groupStopRequested.value && Date.now() > sendAt + 3000) {
          item.status = 'error'
          item.message = '已错过发送时间，未发送'
          continue
        }
      }

      if (groupStopRequested.value) {
        item.status = 'stopped'
        item.message = '未发送'
        continue
      }

      item.status = 'sending'

      try {
        const result = await requestCommandSend(item.command, item.params)
        item.status = 'success'
        item.message = `FinalHex=${result.finalHex || '-'}，routingKey=${result.routingKey || route.routingKey}`
        addLog(`组发送成功 [${index + 1}/${commandGroup.value.length}]：${item.command.cmdCode}`, 'success')
      } catch (e) {
        item.status = 'error'
        item.message = e.message
        addLog(`组发送失败 [${index + 1}/${commandGroup.value.length}]：${item.command.cmdCode}，${e.message}`, 'error')
      }

      if (index < commandGroup.value.length - 1 && !groupStopRequested.value && interval > 0) {
        await waitForGroupInterval(interval * 1000)
      }
    }

    if (groupStopRequested.value) {
      commandGroup.value.forEach(item => {
        if (item.status === 'pending') {
          item.status = 'stopped'
          item.message = '未发送'
        }
      })
      addLog('指令组发送已停止', 'info')
    } else {
      const successCount = commandGroup.value.filter(item => item.status === 'success').length
      const errorCount = commandGroup.value.filter(item => item.status === 'error').length
      addLog(`指令组发送完成：成功 ${successCount} 条，失败 ${errorCount} 条`, errorCount ? 'error' : 'success')
    }
  } finally {
    groupSending.value = false
    loadSendHistory()
  }
}

onMounted(async () => {
  await loadCommandSatellites()
  await loadIgnitionCommands()
  await loadSavedCommandGroups()
  await loadCommands()
  await loadSendHistory()
})

onUnmounted(() => { groupStopRequested.value = true })

watch(selectedSatellite, () => {
  query.pageNo = 1
  groupCommandQuery.pageNo = 1
  loadCommands()
  if (showGroupModal.value) {
    loadGroupCandidateCommands()
  }
})
</script>

<style scoped>
.command-page {
  width: 100%;
  height: 100%;
  background: #020617;
  color: #e5e7eb;
  display: flex;
  flex-direction: column;
  overflow: hidden;
}

.command-header {
  min-height: 88px;
  padding: 0 24px;
  background:
    linear-gradient(135deg, rgba(15, 23, 42, 0.98), rgba(8, 13, 23, 0.98)),
    #0f172a;
  border-bottom: 1px solid #1e293b;
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 18px;
  flex-shrink: 0;
}

.header-title {
  display: flex;
  align-items: center;
  gap: 12px;
}

.command-home-link {
  display: inline-block;
  color: #8dd8ff;
  font-size: 13px;
  text-decoration: none;
}

.command-home-link:hover { text-decoration: underline; }

.command-header h1 {
  margin: 0;
  font-size: 22px;
  letter-spacing: 0;
}

.global-target-card {
  flex: 1;
  max-width: 630px;
  min-width: 340px;
  height: 58px;
  padding: 8px 10px 8px 14px;
  display: grid;
  grid-template-columns: minmax(82px, auto) minmax(120px, 145px) minmax(92px, 1fr);
  align-items: center;
  gap: 10px;
  border: 1px solid rgba(45, 212, 191, 0.3);
  border-radius: 10px;
  background: rgba(2, 6, 23, 0.72);
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.04);
}

.target-label,
.target-route {
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.target-label span,
.target-route span {
  color: #7dd3fc;
  font-size: 11px;
}

.target-label strong {
  color: #f8fafc;
  font-size: 18px;
  line-height: 1;
}

.global-target-card select {
  width: 100%;
  height: 38px;
  border: 1px solid #334155;
  border-radius: 8px;
  outline: none;
  color: #e5e7eb;
  background: #0f172a;
  padding: 0 10px;
}

.global-target-card select:focus {
  border-color: #22d3ee;
}

.global-target-card select:disabled {
  opacity: 0.55;
  cursor: not-allowed;
}

.target-route code {
  overflow: hidden;
  color: #99f6e4;
  font: 12px Consolas, monospace;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.header-actions {
  display: flex;
  gap: 7px;
  align-items: center;
  flex-wrap: wrap;
  justify-content: flex-end;
}

.command-query, .command-import {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 7px;
}

.role-badge {
  padding: 6px 10px;
  border-radius: 999px;
  background: rgba(37, 99, 235, 0.16);
  color: #bfdbfe;
  font-size: 12px;
}

.role-badge.viewer {
  background: rgba(100, 116, 139, 0.18);
  color: #cbd5e1;
}

.role-badge.commander,
.role-badge.admin {
  background: rgba(5, 150, 105, 0.18);
  color: #bbf7d0;
}

.toolbar {
  padding: 9px 18px;
  display: flex;
  flex-wrap: wrap;
  gap: 9px 14px;
  justify-content: space-between;
  border-bottom: 1px solid #1e293b;
  background: #07111f;
  flex-shrink: 0;
  align-items: center;
}

.toolbar input,
.toolbar select,
.detail-grid input,
.detail-grid textarea,
.add-form input,
.add-form select,
.add-form textarea,
.param-grid input {
  background: #0f172a;
  border: 1px solid #334155;
  color: #e5e7eb;
  border-radius: 8px;
  padding: 8px 10px;
  outline: none;
}

.command-query {
  flex: 1 1 460px;
}

.command-query > input:first-child {
  flex: 1 1 185px;
  min-width: 165px;
}

.toolbar .small-input {
  width: 78px;
}

.btn {
  border: none;
  border-radius: 8px;
  padding: 8px 14px;
  cursor: pointer;
  white-space: nowrap;
  transition: transform 0.12s ease, background 0.12s ease, border-color 0.12s ease;
}

.btn:hover:not(:disabled),
.mini-btn:hover:not(:disabled) {
  transform: translateY(-1px);
}

.btn:disabled {
  opacity: 0.5;
  cursor: not-allowed;
}

.btn.primary {
  background: #2563eb;
  color: white;
  border: 1px solid #3b82f6;
}

.btn.secondary {
  background: #334155;
  color: #e5e7eb;
  border: 1px solid #475569;
}

.btn.group-button {
  color: #ccfbf1;
  background: #115e59;
  border: 1px solid #14b8a6;
}

.btn.danger {
  background: #dc2626;
  color: white;
  border: 1px solid #ef4444;
}

.import-button {
  display: inline-flex;
  align-items: center;
  justify-content: center;
}

.import-button input,
.group-toolbar label.mini-btn input[type='file'] {
  display: block;
  position: absolute;
  width: 1px;
  height: 1px;
  padding: 0;
  overflow: hidden;
  clip-path: inset(50%);
}

.import-satellite-select {
  height: 36px;
  min-width: 128px;
  background: #0f172a;
  border: 1px solid #334155;
  color: #e5e7eb;
  border-radius: 8px;
  padding: 0 10px;
  outline: none;
}

.import-satellite-select:disabled {
  opacity: 0.55;
  cursor: not-allowed;
}

.content {
  flex: 1;
  min-height: 0;
  display: grid;
  grid-template-columns: 420px 1fr 320px;
  gap: 14px;
  padding: 14px;
  overflow: hidden;
}

.list-panel,
.detail-panel,
.history-panel {
  background: #0f172a;
  border: 1px solid #1e293b;
  border-radius: 14px;
  overflow: hidden;
  display: flex;
  flex-direction: column;
}

.panel-title {
  height: 44px;
  border-bottom: 1px solid #1e293b;
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 0 14px;
  font-weight: 700;
  flex-shrink: 0;
}

.panel-title em {
  font-style: normal;
  color: #94a3b8;
  font-size: 12px;
}

.panel-title em.DANGER {
  color: #fca5a5;
}

.panel-title em.WARN {
  color: #fde68a;
}

.detail-actions {
  display: flex;
  align-items: center;
  gap: 8px;
}

.mini-btn {
  border: none;
  border-radius: 6px;
  padding: 4px 8px;
  background: #334155;
  color: #e5e7eb;
  font-size: 12px;
  cursor: pointer;
}

.mini-btn.warn {
  background: #92400e;
}

.mini-btn.danger {
  background: #991b1b;
}

.loading,
.empty-list {
  padding: 30px;
  color: #64748b;
  text-align: center;
}

.command-list {
  flex: 1;
  overflow-y: auto;
  padding: 10px;
}

.command-item {
  display: block;
  width: 100%;
  color: inherit;
  font: inherit;
  text-align: left;
  padding: 12px;
  border-radius: 10px;
  background: #111827;
  border: 1px solid transparent;
  margin-bottom: 8px;
  cursor: pointer;
}

.command-item:hover,
.command-item.active {
  border-color: #38bdf8;
  background: #172554;
}

.command-item.grouped {
  border-color: #14b8a6;
  box-shadow: inset 3px 0 0 #14b8a6;
}

.command-item.danger {
  border-color: rgba(239, 68, 68, 0.35);
}

.command-item.warn {
  border-color: rgba(245, 158, 11, 0.28);
}

.item-top {
  display: flex;
  justify-content: space-between;
  color: #bfdbfe;
}

.command-select {
  display: flex;
  align-items: center;
  gap: 9px;
}

.command-select input {
  width: 15px;
  height: 15px;
  accent-color: #14b8a6;
  cursor: pointer;
}

.item-name {
  display: block;
  margin-top: 8px;
  color: #e5e7eb;
  font-size: 13px;
  line-height: 1.5;
}

.item-meta {
  margin-top: 8px;
  display: flex;
  gap: 8px;
  flex-wrap: wrap;
  color: #94a3b8;
  font-size: 11px;
}

.param-tag {
  color: #facc15;
}

.risk-tag {
  padding: 1px 5px;
  border-radius: 5px;
}

.risk-tag.NORMAL {
  background: rgba(34, 197, 94, 0.14);
  color: #86efac;
}

.risk-tag.WARN {
  background: rgba(245, 158, 11, 0.14);
  color: #fcd34d;
}

.risk-tag.DANGER {
  background: rgba(239, 68, 68, 0.14);
  color: #fca5a5;
}

.pager {
  height: 48px;
  border-top: 1px solid #1e293b;
  display: flex;
  justify-content: center;
  align-items: center;
  gap: 12px;
}

.pager span {
  color: #94a3b8;
  font-size: 13px;
}

.detail-panel {
  padding-bottom: 12px;
}

.detail-grid {
  padding: 14px;
  display: grid;
  grid-template-columns: repeat(2, 1fr);
  gap: 12px;
  overflow-y: auto;
}

.detail-grid label,
.add-form label,
.param-grid label {
  display: flex;
  flex-direction: column;
  gap: 6px;
  color: #94a3b8;
  font-size: 12px;
}

.detail-grid .full,
.add-form .full {
  grid-column: 1 / -1;
}

.detail-grid textarea {
  height: 70px;
  resize: vertical;
}

.hex-box {
  font-family: Consolas, monospace;
  min-height: 90px;
}

.param-panel {
  margin: 0 14px 12px;
  padding: 14px;
  border: 1px solid #334155;
  border-radius: 10px;
  background: #020617;
}

.param-panel h3 {
  margin: 0 0 12px;
  font-size: 14px;
}

.param-grid {
  display: grid;
  grid-template-columns: repeat(2, 1fr);
  gap: 12px;
}

.send-area {
  margin: 0 14px;
  padding: 12px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
  border: 1px solid #334155;
  border-radius: 10px;
  background: #020617;
}

.send-target-summary {
  min-width: 0;
  display: grid;
  grid-template-columns: auto auto minmax(180px, 1fr);
  align-items: center;
  gap: 10px;
}

.send-target-summary span,
.group-target-summary span {
  color: #94a3b8;
  font-size: 12px;
}

.send-target-summary strong,
.group-target-summary strong {
  color: #f8fafc;
  font-size: 14px;
}

.send-target-summary code,
.group-target-summary code {
  overflow: hidden;
  color: #67e8f9;
  font: 12px Consolas, monospace;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.no-auth {
  color: #f87171;
  font-size: 13px;
}

.empty {
  flex: 1;
  display: flex;
  justify-content: center;
  align-items: center;
  color: #64748b;
}

.logs {
  flex: 1;
  overflow-y: auto;
  padding: 10px;
}

.log {
  font-size: 12px;
  margin-bottom: 8px;
  border-bottom: 1px solid #1e293b;
  padding-bottom: 8px;
}

.log span {
  color: #64748b;
}

.log p {
  margin: 4px 0 0;
  color: #cbd5e1;
  word-break: break-all;
}

.log.error p {
  color: #f87171;
}

.log.success p {
  color: #86efac;
}

.history-toolbar {
  padding: 10px;
  display: grid;
  grid-template-columns: minmax(0, 1fr) 92px auto;
  gap: 8px;
  border-bottom: 1px solid #1e293b;
}

.history-toolbar input,
.history-toolbar select {
  min-width: 0;
  background: #020617;
  border: 1px solid #334155;
  color: #e5e7eb;
  border-radius: 7px;
  padding: 7px 9px;
  outline: none;
}

.history-list {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding: 10px;
}

.history-item {
  margin-bottom: 9px;
  padding: 10px;
  border: 1px solid #334155;
  border-radius: 8px;
  background: #111827;
}

.history-item.success {
  border-color: rgba(34, 197, 94, 0.45);
}

.history-item.failed,
.history-item.error {
  border-color: rgba(239, 68, 68, 0.58);
}

.history-top,
.history-meta {
  display: flex;
  justify-content: space-between;
  gap: 10px;
}

.history-top strong {
  color: #7dd3fc;
}

.history-top span {
  color: #cbd5e1;
  font-size: 12px;
}

.history-name {
  margin-top: 6px;
  color: #e5e7eb;
  font-size: 13px;
  line-height: 1.45;
}

.history-meta {
  margin-top: 7px;
  color: #94a3b8;
  font-size: 11px;
}

.history-item code {
  display: block;
  margin-top: 8px;
  padding: 7px;
  color: #99f6e4;
  background: #020617;
  border-radius: 6px;
  font: 11px Consolas, monospace;
  word-break: break-all;
}

.modal-mask {
  position: fixed;
  inset: 0;
  background: rgba(2, 6, 23, 0.72);
  display: flex;
  align-items: center;
  justify-content: center;
  z-index: 999;
}

.modal {
  width: 820px;
  max-height: 86vh;
  overflow: auto;
  background: #0f172a;
  border: 1px solid #334155;
  border-radius: 16px;
}

.log-modal {
  width: min(620px, 92vw);
  height: min(620px, 82vh);
  display: flex;
  flex-direction: column;
  overflow: hidden;
}

.modal-log-toolbar {
  padding: 10px 14px;
  border-bottom: 1px solid #1e293b;
  display: flex;
  justify-content: flex-end;
}

.modal-title {
  height: 52px;
  padding: 0 18px;
  border-bottom: 1px solid #1e293b;
  display: flex;
  justify-content: space-between;
  align-items: center;
}

.modal-title button {
  background: transparent;
  color: #e5e7eb;
  border: none;
  font-size: 22px;
  cursor: pointer;
}

.add-form {
  padding: 18px;
  display: grid;
  grid-template-columns: repeat(2, 1fr);
  gap: 12px;
}

.add-form textarea {
  height: 72px;
  resize: vertical;
}

.check-line {
  flex-direction: row !important;
  align-items: center;
}

.check-line input {
  width: auto;
}

.modal-actions {
  padding: 14px 18px;
  border-top: 1px solid #1e293b;
  display: flex;
  justify-content: flex-end;
  gap: 10px;
}

.command-group-modal {
  width: min(1080px, 94vw);
  height: min(780px, 90vh);
  overflow: hidden;
  display: flex;
  flex-direction: column;
}

.modal-title > div {
  display: flex;
  align-items: center;
  gap: 12px;
}

.modal-title button:disabled {
  opacity: 0.45;
  cursor: not-allowed;
}

.group-count {
  color: #5eead4;
  font-size: 12px;
}

.group-toolbar {
  padding: 12px 16px;
  border-bottom: 1px solid #1e293b;
  display: grid;
  grid-template-columns: minmax(180px, 220px) minmax(180px, 220px) auto auto auto minmax(110px, 140px) minmax(260px, 1fr) auto;
  align-items: flex-end;
  gap: 14px;
}

.group-toolbar label {
  display: flex;
  flex-direction: column;
  gap: 6px;
  color: #94a3b8;
  font-size: 12px;
}

.group-toolbar select,
.group-toolbar input,
.group-param-grid input {
  background: #020617;
  border: 1px solid #334155;
  color: #e5e7eb;
  border-radius: 6px;
  padding: 7px 9px;
  outline: none;
}

.group-toolbar select {
  min-width: 170px;
}

.group-toolbar input {
  width: 120px;
}

.group-toolbar label:first-child input {
  width: 190px;
}

.group-toolbar label:nth-child(2) select {
  min-width: 190px;
}

.group-target-summary {
  min-width: 0;
  padding: 8px 10px;
  display: grid;
  grid-template-columns: auto auto minmax(120px, 1fr);
  align-items: center;
  gap: 8px;
  border: 1px solid #334155;
  border-radius: 8px;
  background: #020617;
}

.group-add-panel {
  padding: 12px 16px;
  border-bottom: 1px solid #1e293b;
  background: #08111f;
}

.group-add-toolbar {
  display: grid;
  grid-template-columns: minmax(260px, 1fr) 120px auto;
  gap: 10px;
}

.group-add-toolbar input,
.group-add-toolbar select {
  min-width: 0;
  background: #020617;
  border: 1px solid #334155;
  color: #e5e7eb;
  border-radius: 6px;
  padding: 7px 9px;
  outline: none;
}

.group-candidate-list {
  max-height: 168px;
  margin-top: 10px;
  overflow-y: auto;
  display: grid;
  gap: 8px;
}

.group-candidate {
  min-height: 52px;
  padding: 8px 10px;
  display: grid;
  grid-template-columns: minmax(0, 1fr) auto;
  align-items: center;
  gap: 12px;
  border: 1px solid #334155;
  border-radius: 8px;
  background: #111827;
}

.group-candidate div {
  min-width: 0;
  display: grid;
  gap: 3px;
}

.group-candidate strong {
  color: #7dd3fc;
}

.group-candidate span {
  overflow: hidden;
  color: #e5e7eb;
  font-size: 13px;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.group-candidate em {
  color: #94a3b8;
  font-size: 11px;
  font-style: normal;
}

.group-candidate-empty {
  padding: 18px;
  color: #64748b;
  text-align: center;
}

.group-empty {
  flex: 1;
  display: flex;
  align-items: center;
  justify-content: center;
  color: #64748b;
}

.group-list {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding: 12px 16px;
}

.group-item {
  min-height: 72px;
  margin-bottom: 8px;
  padding: 10px;
  border: 1px solid #334155;
  border-radius: 8px;
  background: #111827;
  display: grid;
  grid-template-columns: 36px minmax(0, 1fr) 90px 104px;
  align-items: center;
  gap: 10px;
}

.group-item.danger {
  border-color: rgba(239, 68, 68, 0.5);
}

.group-item.sending {
  border-color: #38bdf8;
  background: #0c2441;
}

.group-item.success {
  border-color: rgba(34, 197, 94, 0.55);
}

.group-item.error {
  border-color: rgba(239, 68, 68, 0.7);
}

.group-order {
  width: 28px;
  height: 28px;
  border-radius: 50%;
  background: #1e293b;
  color: #cbd5e1;
  display: flex;
  align-items: center;
  justify-content: center;
  font-weight: 700;
}

.group-main {
  min-width: 0;
}

.group-command-title {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
}

.group-command-title strong {
  color: #7dd3fc;
  flex-shrink: 0;
}

.group-command-title span {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.group-command-title em {
  font-size: 10px;
  font-style: normal;
  color: #86efac;
}

.group-command-title em.WARN {
  color: #fcd34d;
}

.group-command-title em.DANGER {
  color: #fca5a5;
}

.group-param-grid {
  margin-top: 9px;
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 8px;
}

.group-param-grid label {
  display: flex;
  flex-direction: column;
  gap: 4px;
  color: #94a3b8;
  font-size: 11px;
}

.group-message {
  margin-top: 7px;
  color: #94a3b8;
  font-family: Consolas, monospace;
  font-size: 11px;
  word-break: break-all;
}

.group-status {
  color: #94a3b8;
  font-size: 12px;
  text-align: center;
}

.group-status.sending {
  color: #7dd3fc;
}

.group-status.success {
  color: #86efac;
}

.group-status.error {
  color: #fca5a5;
}

.group-order-actions {
  display: flex;
  justify-content: flex-end;
  gap: 5px;
}

.group-order-actions button {
  width: 29px;
  height: 29px;
  border: 1px solid #475569;
  border-radius: 5px;
  color: #e2e8f0;
  background: #1e293b;
  cursor: pointer;
}

.group-order-actions button.remove {
  color: #fca5a5;
  border-color: #7f1d1d;
  background: #450a0a;
}

.group-order-actions button:disabled {
  opacity: 0.35;
  cursor: not-allowed;
}

.group-footer {
  min-height: 64px;
  padding: 10px 16px;
  border-top: 1px solid #1e293b;
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: 10px;
}

.group-progress {
  flex: 1;
  display: flex;
  align-items: center;
  gap: 12px;
  color: #94a3b8;
  font-size: 12px;
}

.progress-track {
  width: min(320px, 40vw);
  height: 7px;
  border-radius: 4px;
  overflow: hidden;
  background: #1e293b;
}

.progress-value {
  height: 100%;
  background: #14b8a6;
  transition: width 0.2s ease;
}

@media (max-width: 1160px) {
  .command-page { overflow: auto; }
  .command-header {
    min-height: auto;
    flex-wrap: wrap;
    padding: 10px 14px;
  }

  .global-target-card {
    order: 3;
    max-width: none;
    min-width: 100%;
  }

  .content {
    flex: 0 0 auto;
    grid-template-columns: minmax(220px, 34%) minmax(0, 1fr);
    grid-template-rows: minmax(470px, auto) minmax(300px, 420px);
  }

  .history-panel {
    grid-column: 1 / -1;
  }
  .toolbar { padding-inline: 14px; }
  .header-actions { justify-content: flex-start; }
  .list-panel, .detail-panel { max-height: 650px; }
}

@media (max-width: 980px) {
  .command-header {
    min-height: auto;
  }

  .header-title,
  .global-target-card,
  .header-actions {
    width: 100%;
  }

  .global-target-card {
    height: auto;
    grid-template-columns: 1fr;
  }

  .target-route code,
  .send-target-summary code,
  .group-target-summary code {
    white-space: normal;
  }

  .content {
    grid-template-columns: 1fr;
    grid-template-rows: 380px minmax(340px, auto) 380px;
  }

  .list-panel {
    min-height: 300px;
  }

  .toolbar {
    height: auto;
    flex-wrap: wrap;
  }

  .send-target-summary,
  .group-target-summary {
    width: 100%;
    grid-template-columns: 1fr;
  }

  .group-toolbar {
    grid-template-columns: 1fr;
  }

  .group-add-toolbar {
    grid-template-columns: 1fr;
  }
}

@media (max-width: 680px) {
  .command-header h1 { font-size: 18px; }
  .command-header .header-title { width: auto; min-width: 0; }
  .command-header .global-target-card { grid-template-columns: minmax(84px, .6fr) minmax(0, 1fr); }
  .target-route { grid-column: 1 / -1; }
  .toolbar .command-query > input:first-child { flex-basis: 100%; }
  .import-satellite-select { max-width: 185px; }
  .group-footer, .group-order-actions, .pager, .detail-actions { flex-wrap: wrap; }
  .group-progress { flex-basis: 100%; }
}

.ignition-quick-bar {
  margin: 0 18px 10px;
  padding: 10px 14px;
  border-radius: 10px;
  background: linear-gradient(135deg, rgba(19, 34, 54, 0.96), rgba(30, 22, 18, 0.92));
  border: 1px solid rgba(251, 146, 60, 0.36);
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.ignition-bar-head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px;
  font-size: 13px;
}
.ignition-bar-head strong { color: #fed7aa; font-size: 14px; }
.ignition-bar-head span { color: #9db6ce; flex: 1; min-width: 220px; }
.ignition-view-link {
  color: #7dd3fc;
  text-decoration: none;
  padding: 4px 10px;
  border-radius: 6px;
  border: 1px solid rgba(56, 189, 248, 0.42);
  background: rgba(14, 116, 144, 0.22);
  font-size: 12.5px;
}
.ignition-quick-btns {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}
.ign-btn {
  padding: 6px 12px;
  border-radius: 7px;
  border: 1px solid rgba(100, 140, 178, 0.45);
  background: rgba(15, 29, 46, 0.92);
  color: #e2f1fc;
  font-size: 12.5px;
  cursor: pointer;
  transition: transform 0.12s ease, border-color 0.15s ease, background 0.15s ease;
}
.ign-btn:hover:not(:disabled) { transform: translateY(-1px); border-color: #7dd3fc; }
.ign-btn:disabled { opacity: 0.45; cursor: not-allowed; }
.ign-btn.fire { border-color: rgba(251, 146, 60, 0.55); background: rgba(124, 45, 18, 0.42); color: #ffedd5; }
.ign-btn.rcs { border-color: rgba(56, 189, 248, 0.48); background: rgba(12, 74, 110, 0.36); color: #e0f2fe; }
.ign-btn.stop { border-color: rgba(248, 113, 113, 0.48); background: rgba(127, 29, 29, 0.36); color: #fee2e2; }
.ign-btn.active { box-shadow: 0 0 0 2px rgba(251, 146, 60, 0.8), 0 0 14px rgba(249, 115, 22, 0.45); }
.ignition-feedback {
  margin: 0;
  padding: 6px 10px;
  border-radius: 6px;
  font-size: 12.5px;
  background: rgba(16, 185, 129, 0.16);
  border: 1px solid rgba(52, 211, 153, 0.42);
  color: #a7f3d0;
}
.ignition-feedback.error {
  background: rgba(239, 68, 68, 0.16);
  border-color: rgba(248, 113, 113, 0.45);
  color: #fecaca;
}
</style>
