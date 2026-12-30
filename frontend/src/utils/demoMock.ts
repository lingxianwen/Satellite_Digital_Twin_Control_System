/**
 * Client-side static demo adapter activated strictly when VITE_DEMO_MODE === 'true'
 * (e.g., GitHub Pages showcase). Local dev and backend-connected production builds never invoke this file.
 */
import type { PlatformRole } from './platformApi'

const DEMO_SESSION_KEY = 'satellite.demo.session.v1'
const DEMO_SCENES_KEY = 'satellite.demo.scenes.v1'
const DEMO_CURRENT_SCENE_KEY = 'satellite.demo.current-scene.v1'
const DEMO_RUNTIMES_KEY = 'satellite.demo.runtimes.v1'
const DEMO_MANEUVERS_KEY = 'satellite.demo.maneuvers.v1'
const DEMO_HISTORY_KEY = 'satellite.demo.cmd-history.v1'

const ORBIT_RADIUS = 7_000_000
const ANGULAR_RATE = Math.sqrt(3.986004418e14 / (ORBIT_RADIUS ** 3))
const INCLINATION = (43 * Math.PI) / 180

const LOCAL_GROUPS = [
  { apid: '01B0', sourcePacketName: '综合电子' },
  { apid: '01B1', sourcePacketName: 'GNSS 定轨' },
  { apid: '01B2', sourcePacketName: '姿态控制' },
  { apid: '01B3', sourcePacketName: '热控系统' },
  { apid: '01B4', sourcePacketName: '电源系统' },
  { apid: '01A7', sourcePacketName: '星间通信' },
]

const LOCAL_SATS = [0, 1, 2, 3].map(i => ({
  id: `LOCAL-0${i + 1}`,
  satelliteCode: `LOCAL-0${i + 1}`,
  satelliteName: `本地仿真星 ${i + 1}`,
  bucket: `LOCAL-0${i + 1}`,
  local: true,
  apids: LOCAL_GROUPS,
}))

const SEED_COMMANDS = [
  { code: 'K99001', name: '主发动机变轨点火（持续推进）', subsystem: '推进系统', device: '主发动机', apid: '01B1', payloadHex: 'A1010001FF01', risk: 'DANGER', purpose: '开启推进总阀与燃烧室点火器，触发主发动机持续推力燃烧及内部四级推进流发光' },
  { code: 'K99002', name: '右偏航 RCS 姿态转向点火', subsystem: 'GNC姿控', device: 'RCS偏航喷管组', apid: '01B2', payloadHex: 'A102001E0001', risk: 'WARN', purpose: '启动右偏航反向对偶 RCS 微推力器脉冲，执行 +30° 偏航机动' },
  { code: 'K99003', name: '左偏航 RCS 姿态转向点火', subsystem: 'GNC姿控', device: 'RCS偏航喷管组', apid: '01B2', payloadHex: 'A102FFE20001', risk: 'WARN', purpose: '启动左偏航反向对偶 RCS 微推力器脉冲，执行 -30° 偏航机动' },
  { code: 'K99004', name: '抬头俯仰 RCS 点火', subsystem: 'GNC姿控', device: 'RCS俯仰喷管组', apid: '01B2', payloadHex: 'A10300120001', risk: 'WARN', purpose: '启动俯仰正向 RCS 微推力器，执行 +18° 抬头姿态机动' },
  { code: 'K99005', name: '低头俯仰 RCS 点火', subsystem: 'GNC姿控', device: 'RCS俯仰喷管组', apid: '01B2', payloadHex: 'A103FFEE0001', risk: 'WARN', purpose: '启动俯仰负向 RCS 微推力器，执行 -18° 低头姿态机动' },
  { code: 'K99006', name: '推进系统联合点火（主推+偏航转向）', subsystem: '推进系统', device: '主推与RCS联控', apid: '01B1', payloadHex: 'A10401180001', risk: 'DANGER', purpose: '同步点燃主发动机与右偏航 RCS 喷管，执行复合轨道机动' },
  { code: 'K99007', name: '推进系统全通道熄火关机', subsystem: '推进系统', device: '推进总阀', apid: '01B1', payloadHex: 'A10000000000', risk: 'NORMAL', purpose: '关闭主推与全部 RCS 推进阀门，停止燃烧室点火并恢复姿态归零' },
  { code: 'K99008', name: '开启外壳透视（内部推进检测）', subsystem: '综合电子', device: '星体热控外壳', apid: '01B0', payloadHex: 'A10500010000', risk: 'NORMAL', purpose: '切换卫星数字孪生外壳为内部透视状态，用于观测贮箱、飞轮与管路状态' },
].map((c, idx) => ({
  id: 9001 + idx,
  sourceSheet: '推进点火遥控指令',
  serialNo: String(9001 + idx),
  senderSubsystem: '地面测控中心',
  senderDevice: '遥控发令终端',
  targetSubsystem: c.subsystem,
  targetDevice: c.device,
  cmdCode: c.code,
  kCode: c.code,
  cmdName: c.name,
  cmdType: 'ZOO',
  cmdAttr: '推进联动',
  channelNo: `CH-${idx + 1}`,
  purpose: c.purpose,
  sendCondition: '在线演示模式就绪',
  executeCondition: '推进剂余量 > 5%，母线电压正常',
  packetSeqFlag: '11',
  packetNameOrCount: '00000000000000',
  packetApid: c.apid,
  payloadHex: c.payloadHex,
  remark: 'GitHub Pages 在线演示预置指令',
  paramRequired: 0,
  paramSchema: '[]',
  riskLevel: c.risk,
  enabled: 1,
}))

function parseIgnition(code: string) {
  switch (code.toUpperCase()) {
    case 'K99001': return { cutaway: true, thrusters: { main: true, yawPos: false, yawNeg: false, pitchPos: false, pitchNeg: false }, attitudeDelta: { roll: 0, pitch: 0, yaw: 0 }, label: '主发动机变轨点火' }
    case 'K99002': return { cutaway: true, thrusters: { main: false, yawPos: true, yawNeg: false, pitchPos: false, pitchNeg: false }, attitudeDelta: { roll: 0, pitch: 0, yaw: 30 }, label: '右偏航 RCS 点火' }
    case 'K99003': return { cutaway: true, thrusters: { main: false, yawPos: false, yawNeg: true, pitchPos: false, pitchNeg: false }, attitudeDelta: { roll: 0, pitch: 0, yaw: -30 }, label: '左偏航 RCS 点火' }
    case 'K99004': return { cutaway: true, thrusters: { main: false, yawPos: false, yawNeg: false, pitchPos: true, pitchNeg: false }, attitudeDelta: { roll: 0, pitch: 18, yaw: 0 }, label: '抬头俯仰 RCS 点火' }
    case 'K99005': return { cutaway: true, thrusters: { main: false, yawPos: false, yawNeg: false, pitchPos: false, pitchNeg: true }, attitudeDelta: { roll: 0, pitch: -18, yaw: 0 }, label: '低头俯仰 RCS 点火' }
    case 'K99006': return { cutaway: true, thrusters: { main: true, yawPos: true, yawNeg: false, pitchPos: false, pitchNeg: false }, attitudeDelta: { roll: 0, pitch: 8, yaw: 24 }, label: '主推+偏航联合点火' }
    case 'K99007': return { cutaway: false, thrusters: { main: false, yawPos: false, yawNeg: false, pitchPos: false, pitchNeg: false }, attitudeDelta: { roll: 0, pitch: 0, yaw: 0 }, label: '推进全通道熄火' }
    case 'K99008': return { cutaway: true, thrusters: { main: false, yawPos: false, yawNeg: false, pitchPos: false, pitchNeg: false }, attitudeDelta: { roll: 0, pitch: 0, yaw: 0 }, label: '内部透视检测' }
    default: return null
  }
}

function defaultScenes() {
  const startIso = '2026-12-30T00:00'
  const endIso = '2027-01-30T00:00'
  const makeSat = (id: string, name: string, code: string, model: string, anomaly: number, aKm = 6828) => ({
    id, configured: true, name, code,
    description: 'GitHub Pages 静态演示预置卫星',
    start: startIso, end: endIso, distance: 450,
    type: 'mission', orbitType: 'elements', epoch: startIso,
    orbit: { a: aKm, e: 0.0005, i: 42.8, w: 12, raan: 108, trueAnomaly: anomaly },
    platform: 'integrated', sensors: {}, payload: model === 'orbital-servicer.glb' ? 'arm' : 'optical',
    detect: true, powerApid: '01B4', gncApid: '01B2',
    assets: { icon: '', model, command: '', telemetry: '', tle: '' },
    modelAppearance: { scale: 1.0, tint: '#ffffff', wingAngle: 12, cutaway: false },
    sourceCode: '',
  })
  return [
    {
      id: 'demo-formation-3sat', revision: 1,
      name: '3星编队观测中继协同', domainId: 101, mode: 'formation', count: 3,
      start: startIso, end: endIso, unlimited: true,
      description: '光学对地观测、双天线中继通信与在轨服务三星协同演示',
      createdAt: Date.now() - 86400_000, createdBy: 'demo', updatedAt: Date.now(), updatedBy: 'demo',
      satellites: [
        makeSat('demo-sat-eo1', '天眸一号 · 光学观测', 'EO-01', 'earth-observation.glb', 18),
        makeSat('demo-sat-cm1', '天枢一号 · 通信中继', 'CM-01', 'communications.glb', 21),
        makeSat('demo-sat-sv1', '灵眸一号 · 在轨服务', 'SV-01', 'orbital-servicer.glb', 15),
      ],
    },
    {
      id: 'demo-proximity-2sat', revision: 1,
      name: '双星抵近演示', domainId: 102, mode: 'proximity', count: 2,
      start: startIso, end: endIso, unlimited: true,
      description: '追赶星（灵眸服务星）与目标参考星（天枢参考星）同轨抵近演示',
      createdAt: Date.now() - 43200_000, createdBy: 'demo', updatedAt: Date.now(), updatedBy: 'demo',
      satellites: [
        makeSat('demo-px-chaser', '灵眸服务星', 'PX-01', 'orbital-servicer.glb', 8),
        makeSat('demo-px-target', '天枢参考星', 'PX-02', 'communications.glb', 12),
      ],
    },
  ]
}

function defaultRuntimes() {
  const now = Date.now()
  const base = Date.parse('2026-12-30T00:00:00Z')
  const mk = () => ({ state: 'running', speed: 1, clock: base, lastTick: now, steps: 0, samples: [{ clock: base, speed: 1 }] })
  return { 'demo-formation-3sat': mk(), 'demo-proximity-2sat': mk() }
}

function readStore<T>(key: string, fallback: () => T): T {
  try {
    const raw = localStorage.getItem(key)
    if (raw) return JSON.parse(raw) as T
  } catch { /* ignore */ }
  const val = fallback()
  try { localStorage.setItem(key, JSON.stringify(val)) } catch { /* ignore */ }
  return val
}

function writeStore(key: string, value: unknown) {
  try { localStorage.setItem(key, JSON.stringify(value)) } catch { /* ignore */ }
}

function param(code: string, name: string, unit: string, value: number) {
  return { paramCode: code, paramName: name, unit, value }
}

function generatePackets(index: number, timeMs: number) {
  const seconds = timeMs / 1000
  const phase = seconds * ANGULAR_RATE + index * 0.035
  const radial = ORBIT_RADIUS + index * 2800
  const sat = `LOCAL-0${index + 1}`
  const iso = new Date(timeMs).toISOString()
  return [
    { Satellite: sat, _TIME: iso, _APID: '01B0', _PARAMS: {
      TMEZD01002: param('TMEZD01002', '母线电压', 'V', 28.0 + 0.7 * Math.sin(seconds / 17)),
      TMEZD01003: param('TMEZD01003', '母线电流', 'A', 13.5 + Math.sin(seconds / 12)),
      TMEZD01004: param('TMEZD01004', '电池电量', '%', 74 + 5 * Math.sin(seconds / 1000)),
      TMEZD01005: param('TMEZD01005', '处理器负载', '%', 36 + 8 * Math.cos(seconds / 14)),
      TMEZD01140: param('TMEZD01140', '数据吞吐量', 'kb/s', 384 + 63 * Math.sin(seconds / 15 + index)),
      TMEZD01247: param('TMEZD01247', '链路利用率', '', 0.56 + 0.19 * Math.sin(seconds / 13)),
      TMEZD01093: param('TMEZD01093', '存储利用率', '', 0.42 + 0.17 * Math.cos(seconds / 16)),
      TMEZD01102: param('TMEZD01102', '相机增益', '%', 48 + 7 * Math.sin(seconds / 21)),
      TMEZD01103: param('TMEZD01103', '相机曝光', '%', 65 + 9 * Math.cos(seconds / 23)),
      TMEZD01077: param('TMEZD01077', '推进剂余量', '%', 74 + 2 * Math.cos(seconds / 64)),
    } },
    { Satellite: sat, _TIME: iso, _APID: '01B1', _PARAMS: {
      TMEGNC1003: param('TMEGNC1003', 'J2000 位置 X', 'm', radial * Math.cos(phase)),
      TMEGNC1004: param('TMEGNC1004', 'J2000 位置 Y', 'm', radial * Math.sin(phase) * Math.cos(INCLINATION)),
      TMEGNC1005: param('TMEGNC1005', 'J2000 位置 Z', 'm', radial * Math.sin(phase) * Math.sin(INCLINATION)),
      TMEGNC1006: param('TMEGNC1006', 'J2000 速度 X', 'm/s', -radial * ANGULAR_RATE * Math.sin(phase)),
      TMEGNC1007: param('TMEGNC1007', 'J2000 速度 Y', 'm/s', radial * ANGULAR_RATE * Math.cos(phase) * Math.cos(INCLINATION)),
      TMEGNC1008: param('TMEGNC1008', 'J2000 速度 Z', 'm/s', radial * ANGULAR_RATE * Math.cos(phase) * Math.sin(INCLINATION)),
      ORBIT_ALTITUDE: param('ORBIT_ALTITUDE', '轨道高度', 'km', (radial - 6_378_137) / 1000),
      TMEGNC1076: param('TMEGNC1076', '压力 1', 'MPa', 2.8 + 0.11 * Math.cos(phase)),
      TMEGNC1077: param('TMEGNC1077', '压力 2', 'MPa', 2.7 + 0.1 * Math.sin(phase)),
      TMEGNC1078: param('TMEGNC1078', '压力 3', 'MPa', 2.6 + 0.09 * Math.cos(phase)),
    } },
    { Satellite: sat, _TIME: iso, _APID: '01B2', _PARAMS: {
      TMEGNC2049: param('TMEGNC2049', '姿态四元数 W', '', Math.cos(phase / 2)),
      TMEGNC2050: param('TMEGNC2050', '姿态四元数 X', '', 0),
      TMEGNC2051: param('TMEGNC2051', '姿态四元数 Y', '', 0),
      TMEGNC2052: param('TMEGNC2052', '姿态四元数 Z', '', Math.sin(phase / 2)),
      TMEGNC2053: param('TMEGNC2053', '滚转角速度', '°/s', 0),
      TMEGNC2054: param('TMEGNC2054', '俯仰角速度', '°/s', 0),
      TMEGNC2055: param('TMEGNC2055', '偏航角速度', '°/s', (ANGULAR_RATE * 180) / Math.PI),
      ATT_ROLL: param('ATT_ROLL', '滚转角', '°', 1.1 * Math.sin(seconds / 14 + index)),
      ATT_PITCH: param('ATT_PITCH', '俯仰角', '°', 0.65 * Math.cos(seconds / 27 + index)),
      ATT_YAW: param('ATT_YAW', '偏航角', '°', (((phase * 180) / Math.PI + 180) % 360) - 180),
    } },
    { Satellite: sat, _TIME: iso, _APID: '01B3', _PARAMS: {
      TMEZD01088: param('TMEZD01088', '综合电子温度', '°C', 27 + 5 * Math.sin(seconds / 15 + index)),
      TMEZD01071: param('TMEZD01071', '蓄电池温度', '°C', 26 + 5 * Math.sin(seconds / 22 + index)),
      TMEZD01085: param('TMEZD01085', '载荷温度', '°C', 33 + 12 * Math.cos(seconds / 25 + index)),
      TMEZD01076: param('TMEZD01076', '推进剂温度', '°C', 21 + 1.2 * Math.sin(seconds / 25 + index)),
    } },
    { Satellite: sat, _TIME: iso, _APID: '01B4', _PARAMS: {
      POWER_BATTERY_SOC: param('POWER_BATTERY_SOC', '蓄电池荷电状态', '%', 83.5 + 2.8 * Math.sin(seconds / 70 + index)),
      POWER_BUS_CURRENT: param('POWER_BUS_CURRENT', '母线电流', 'A', 2.4 + 0.35 * Math.sin(seconds / 14 + index)),
      POWER_SOLAR_OUTPUT: param('POWER_SOLAR_OUTPUT', '太阳电池阵输出功率', 'W', 87 + 12 * Math.cos(seconds / 37 + index)),
    } },
    { Satellite: sat, _TIME: iso, _APID: '01A7', _PARAMS: {
      LINK_RSSI: param('LINK_RSSI', '接收信号强度', 'dBm', -66 + 3.6 * Math.sin(seconds / 14 + index)),
      LINK_DELAY: param('LINK_DELAY', '链路时延', 'ms', 18 + 2.4 * Math.cos(seconds / 19 + index)),
    } },
  ]
}

function jsonResp(data: unknown, status = 200): Response {
  return new Response(data === undefined ? null : JSON.stringify(data), {
    status,
    headers: { 'Content-Type': 'application/json; charset=utf-8' },
  })
}

async function readBody(options?: RequestInit): Promise<Record<string, unknown>> {
  if (!options?.body || typeof options.body !== 'string') return {}
  try { return JSON.parse(options.body) as Record<string, unknown> } catch { return {} }
}

const DEMO_CONTAINERS = [
  { id: 'demo-fdir-01', name: 'fdir-guard', image: 'onboard/fdir-guard:1.2', status: 'running', cpu: '4.2%', mem: '68 MiB / 256 MiB', subsystem: 'FDIR 故障检测隔离', apid: '01B0' },
  { id: 'demo-ai-02', name: 'optical-ai-edge', image: 'onboard/optical-ai:2.0', status: 'running', cpu: '18.6%', mem: '312 MiB / 512 MiB', subsystem: '星载智能载荷容器', apid: '01B1' },
  { id: 'demo-isl-03', name: 'isl-router', image: 'onboard/isl-router:1.4', status: 'running', cpu: '6.1%', mem: '94 MiB / 192 MiB', subsystem: '星间链路路由', apid: '01A7' },
]

function buildAnalysis(satellite: string, target: string) {
  const specs: Record<string, { name: string; value: number; unit: string; min: number; max: number; subsystem: string; deps: Array<[string, string, string, number, string]> }> = {
    ATT_YAW: { name: '偏航姿态角', value: 1.84, unit: '°', min: -180, max: 180, subsystem: 'GNC姿控', deps: [
      ['ATT_ROLL', '同源耦合', '三轴姿态耦合通道，交叉检验定姿一致性', 0.42, '°'],
      ['ATT_PITCH', '同源耦合', '俯仰扰动会直接引起载荷指向偏移', -0.26, '°'],
      ['TMEGNC1076', '上游驱动', '推进系统喷气点火产生偏航控制力矩', 2.82, 'MPa'],
      ['POWER_SOLAR_OUTPUT', '下游影响', '偏航姿态角决定太阳翼受照面积与发电功率', 89.4, 'W'],
      ['LINK_RSSI', '下游影响', '偏航指向偏差会导致星间/星地信号衰减', -65.2, 'dBm'],
    ] },
    TMEZD01002: { name: '母线电压', value: 28.18, unit: 'V', min: 27.0, max: 29.2, subsystem: '供配电', deps: [
      ['POWER_SOLAR_OUTPUT', '上游驱动', '太阳电池阵输入功率决定母线供电裕度', 90.2, 'W'],
      ['POWER_BATTERY_SOC', '上游驱动', '蓄电池电量决定地影期母线稳压能力', 84.1, '%'],
      ['POWER_BUS_CURRENT', '同源耦合', '载荷电流突增会拉低母线电压', 2.48, 'A'],
      ['TMEZD01071', '下游影响', '大电流充放电引起蓄电池温升', 26.8, '°C'],
    ] },
    TMEZD01085: { name: '载荷温度', value: 36.2, unit: '°C', min: 12, max: 40, subsystem: '热控系统', deps: [
      ['TMEZD01005', '上游驱动', '星载处理器高负载增加载荷发热量', 38.4, '%'],
      ['TMEZD01140', '上游驱动', '高速数传拉升功耗与温度', 402, 'kb/s'],
      ['TMEZD01088', '同源耦合', '综合电子机箱共平台热传导', 28.1, '°C'],
      ['TMEZD01071', '下游影响', '热平衡偏移波及邻近蓄电池舱', 26.3, '°C'],
    ] },
    TMEGNC1076: { name: '推进压力 1', value: 2.81, unit: 'MPa', min: 2.55, max: 3.05, subsystem: '推进系统', deps: [
      ['TMEGNC1077', '同源耦合', '双路压力传感器冗余比对', 2.71, 'MPa'],
      ['TMEGNC1078', '同源耦合', '下游管路压力反映阀门开度', 2.62, 'MPa'],
      ['TMEZD01077', '上游驱动', '推进剂余量决定气枕空间', 74.3, '%'],
      ['TMEZD01076', '上游驱动', '推进剂温度影响饱和蒸气压', 21.4, '°C'],
      ['ATT_YAW', '下游影响', '推力器点火响应体现为偏航机动', 1.84, '°'],
    ] },
    LINK_RSSI: { name: '信号强度', value: -65.4, unit: 'dBm', min: -72, max: -58, subsystem: '通信链路', deps: [
      ['ATT_YAW', '上游驱动', '偏航指向精度影响天线对准', 1.84, '°'],
      ['ATT_PITCH', '上游驱动', '俯仰偏移导致链路增益下降', -0.26, '°'],
      ['LINK_DELAY', '下游影响', '信号质量变化影响重传与时延', 18.2, 'ms'],
      ['TMEZD01247', '下游影响', '弱信号链路推高利用率', 0.54, ''],
    ] },
  }
  const s = specs[target] || specs.ATT_YAW!
  return {
    satellite, target, name: s.name, subsystem: s.subsystem,
    value: s.value, unit: s.unit, status: 'NORMAL', statusLabel: '正常',
    nominalRange: [s.min, s.max],
    summary: `【在线演示】${satellite} 的 ${s.name} 当前 ${s.value} ${s.unit}，处于标称区间 [${s.min}, ${s.max}]，上下游依赖链状态一致。`,
    dependencies: s.deps.map(([code, relation, reason, val, unit]) => ({
      code, relation, reason, value: val, unit, status: 'NORMAL', name: code,
    })),
    grafanaPath: `#/telemetry`,
    timestamp: new Date().toISOString(),
  }
}

export async function demoFetch(rawUrl: string, options: RequestInit = {}): Promise<Response> {
  const url = new URL(rawUrl, window.location.origin)
  const path = url.pathname
  const method = (options.method || 'GET').toUpperCase()
  const body = method === 'GET' || method === 'HEAD' ? {} : await readBody(options)

  // Auth & Accounts
  if (path === '/api/auth/session') {
    const saved = readStore<{ username: string; role: PlatformRole } | null>(DEMO_SESSION_KEY, () => null)
    return saved ? jsonResp(saved) : jsonResp({ message: '登录未通过或已过期。' }, 401)
  }
  if (path === '/api/auth/login' && method === 'POST') {
    const name = String(body.username || '').trim()
    const pwd = String(body.password || '')
    if (name !== 'root' || pwd !== 'root123456') {
      return jsonResp({ message: '登录未通过或已过期。' }, 401)
    }
    const session: { username: string; role: PlatformRole } = { username: 'root', role: 'admin' }
    writeStore(DEMO_SESSION_KEY, session)
    return jsonResp(session)
  }
  if (path === '/api/auth/logout' && method === 'POST') {
    try { localStorage.removeItem(DEMO_SESSION_KEY) } catch { /* ignore */ }
    return jsonResp({ ok: true })
  }
  if (path === '/api/auth/accounts') {
    if (method === 'GET') {
      return jsonResp([
        { username: 'root', role: 'admin', createdAt: '2026-12-01 09:00:00' },
        { username: 'scene_operator', role: 'scene_operator', createdAt: '2026-12-01 09:00:00' },
        { username: 'commander', role: 'commander', createdAt: '2026-12-01 09:00:00' },
        { username: 'viewer', role: 'viewer', createdAt: '2026-12-01 09:00:00' },
      ])
    }
    return jsonResp({ message: '当前静态部署模式不支持修改账号，请在本地后端版管理账号。' }, 403)
  }

  // Telemetry meta & local simulation
  if (path === '/api/telemetry/meta/satellites') return jsonResp([])
  if (path === '/api/telemetry/meta/custom-groups') return jsonResp([])
  if (path === '/api/telemetry/realtime/buckets') return jsonResp([])
  if (path === '/api/telemetry/local/satellites') return jsonResp(LOCAL_SATS)
  if (path === '/api/telemetry/local/snapshot') {
    const satFilter = url.searchParams.get('satellite') || ''
    const now = Math.floor(Date.now() / 1000) * 1000
    const out: Record<string, unknown> = {}
    const batch = { samples: 1200, batchSamples: 4, durationMs: 0.42, lastSampleMs: now }
    LOCAL_SATS.forEach((s, idx) => {
      if (satFilter && satFilter !== s.id) return
      out[s.id] = { cursor: now, packets: generatePackets(idx, now), database: batch, queryMs: 0.35, sampleCount: 1 }
    })
    return jsonResp(out)
  }
  if (path === '/api/telemetry/local/history') {
    const satId = url.searchParams.get('satellite') || 'LOCAL-01'
    const idx = Math.max(0, LOCAL_SATS.findIndex(s => s.id === satId))
    const end = Number(url.searchParams.get('end')) || Date.now()
    const start = Number(url.searchParams.get('start')) || (end - 60_000)
    const step = Math.max(1000, Math.floor((end - start) / 40))
    const packets: unknown[] = []
    for (let t = start; t <= end; t += step) packets.push(...generatePackets(idx, t))
    return jsonResp({ cursor: end, packets, database: { samples: 1200, batchSamples: 4, durationMs: 0.42, lastSampleMs: end }, queryMs: 1.2, sampleCount: Math.ceil((end - start) / step) })
  }
  if (path === '/api/telemetry/local/stats') {
    return jsonResp({ totalRows: 4800, fileBytes: 2_380_000, retentionHours: 2, engine: 'Browser Demo Simulation (GitHub Pages)', lastBatch: { samples: 4800, batchSamples: 4, durationMs: 0.42, lastSampleMs: Date.now() } })
  }
  if (path === '/api/telemetry/local/benchmark' && method === 'POST') {
    const samples = Math.min(20000, Math.max(500, Number(url.searchParams.get('samples')) || 5000))
    const t0 = performance.now()
    const dummy: string[] = []
    for (let i = 0; i < samples; i++) dummy.push(`{"i":${i},"v":28.1}`)
    const writeMs = Math.max(0.5, performance.now() - t0)
    const payloadMB = (dummy.length * 20) / (1024 * 1024)
    return jsonResp({
      writeSamples: samples, batchSize: Number(url.searchParams.get('batchSize')) || 500,
      writeMs, writeRatePerSec: (samples * 1000) / writeMs,
      payloadMB, throughputMBps: (payloadMB * 1000) / writeMs,
      readSamples: 240, readMs: 1.1, readRatePerSec: 218000,
      avgRowBytes: 4676, engine: 'Browser Demo Memory Simulation (GitHub Pages)',
    })
  }
  if (path === '/api/telemetry/local/analysis' || path.startsWith('/api/telemetry/grafana/')) {
    const sat = url.searchParams.get('satellite') || 'LOCAL-01'
    const target = url.searchParams.get('target') || url.searchParams.get('param') || 'ATT_YAW'
    return jsonResp(buildAnalysis(sat, target))
  }

  // Scenes & runtimes
  if (path === '/api/simulation/scenes/runtimes') {
    return jsonResp(readStore(DEMO_RUNTIMES_KEY, defaultRuntimes))
  }
  const rtMatch = path.match(/^\/api\/simulation\/scenes\/([^/]+)\/runtime$/)
  if (rtMatch) {
    const id = decodeURIComponent(rtMatch[1]!)
    const runtimes = readStore<Record<string, unknown>>(DEMO_RUNTIMES_KEY, defaultRuntimes)
    if (method === 'PUT') {
      runtimes[id] = body
      writeStore(DEMO_RUNTIMES_KEY, runtimes)
      return jsonResp(body)
    }
    if (method === 'DELETE') {
      delete runtimes[id]
      writeStore(DEMO_RUNTIMES_KEY, runtimes)
      return jsonResp(undefined, 204)
    }
  }
  if (path === '/api/simulation/scenes/current') {
    const scenes = readStore(DEMO_SCENES_KEY, defaultScenes)
    const curId = readStore<string>(DEMO_CURRENT_SCENE_KEY, () => scenes[0]?.id || '')
    if (method === 'GET') return jsonResp(scenes.find(s => s.id === curId) || scenes[0])
    if (method === 'PUT' || method === 'POST') {
      const nextId = String(body.id || body.sceneId || curId)
      writeStore(DEMO_CURRENT_SCENE_KEY, nextId)
      return jsonResp(scenes.find(s => s.id === nextId) || scenes[0])
    }
  }
  if (path === '/api/simulation/scenes') {
    const scenes = readStore(DEMO_SCENES_KEY, defaultScenes)
    if (method === 'GET') return jsonResp(scenes)
    if (method === 'POST') {
      const next = { ...body, id: String(body.id || `demo-${Date.now()}`), createdAt: Date.now(), updatedAt: Date.now(), createdBy: 'demo', updatedBy: 'demo' }
      scenes.unshift(next as never)
      writeStore(DEMO_SCENES_KEY, scenes)
      return jsonResp(next, 201)
    }
  }
  const sceneMatch = path.match(/^\/api\/simulation\/scenes\/([^/]+)$/)
  if (sceneMatch) {
    const id = decodeURIComponent(sceneMatch[1]!)
    const scenes = readStore(DEMO_SCENES_KEY, defaultScenes)
    if (method === 'GET') return jsonResp(scenes.find(s => s.id === id))
    if (method === 'PUT') {
      const idx = scenes.findIndex(s => s.id === id)
      const updated = { ...(idx >= 0 ? scenes[idx] : {}), ...body, id, updatedAt: Date.now() }
      if (idx >= 0) scenes[idx] = updated as never
      else scenes.push(updated as never)
      writeStore(DEMO_SCENES_KEY, scenes)
      return jsonResp(updated)
    }
    if (method === 'DELETE') {
      writeStore(DEMO_SCENES_KEY, scenes.filter(s => s.id !== id))
      return jsonResp(undefined, 204)
    }
  }

  // Maneuvers
  if (path === '/api/simulation/maneuvers') {
    const map = readStore<Record<string, unknown>>(DEMO_MANEUVERS_KEY, () => ({}))
    if (method === 'GET') return jsonResp(map)
    if (method === 'POST') {
      const satId = String(body.satelliteId || 'LOCAL-01')
      const saved = { ...body, satelliteId: satId, updatedAt: Date.now() }
      map[satId] = saved
      writeStore(DEMO_MANEUVERS_KEY, map)
      return jsonResp(saved)
    }
  }
  if (path === '/api/simulation/models') {
    if (method === 'GET') return jsonResp([])
    return jsonResp({ message: '在线演示版不支持上传自定义 GLB 到服务器，请在本地后端版使用。' }, 403)
  }

  // Commands
  if (path === '/api/commands/satellites') {
    return jsonResp([
      { satelliteName: 'CHASER-01', displayName: '追赶星 · 灵眸服务星' },
      { satelliteName: 'LOCAL-01', displayName: '本地仿真星 1' },
      { satelliteName: 'demo-sat-sv1', displayName: '灵眸一号 · 在轨服务' },
      { satelliteName: 'demo-px-chaser', displayName: '灵眸服务星（抵近）' },
    ])
  }
  if (path === '/api/commands/groups') return jsonResp([])
  if (path === '/api/commands/send/history') return jsonResp({ records: readStore(DEMO_HISTORY_KEY, () => []), total: 0 })
  if (path === '/api/commands/send' && method === 'POST') {
    const cmdId = Number(body.commandId)
    const cmd = SEED_COMMANDS.find(c => c.id === cmdId) || SEED_COMMANDS[0]!
    const effect = parseIgnition(cmd.cmdCode)
    const finalHex = `EB901E000F11B1C00000075001${cmd.payloadHex}00AA`
    const history = readStore<unknown[]>(DEMO_HISTORY_KEY, () => [])
    history.unshift({ id: Date.now(), cmdCode: cmd.cmdCode, cmdName: cmd.cmdName, satelliteName: body.satelliteName, finalHex, sendTime: new Date().toISOString(), status: 'DEMO_SENT' })
    writeStore(DEMO_HISTORY_KEY, history.slice(0, 30))
    return jsonResp({ commandId: cmd.id, cmdCode: cmd.cmdCode, cmdName: cmd.cmdName, finalHex, ignitionEffect: effect })
  }
  if (path === '/api/commands') {
    return jsonResp({ records: SEED_COMMANDS, total: SEED_COMMANDS.length })
  }

  // AI Assistant (offline demo fallback)
  if (path === '/api/ai/status') {
    return jsonResp({ configured: false, model: 'AI助手小星（在线演示）', provider: 'AI助手小星（静态规则演示，完整版接入后端 API）' })
  }
  if (path === '/api/ai/recognize-satellite' && method === 'POST') {
    const gold = Number(body.goldRatio) || 0
    const blue = Number(body.solarBlueRatio) || 0
    const white = Number(body.whiteRadiatorRatio) || 0
    const matched = white > 0.25 ? ['communications.glb', '双天线通信卫星']
      : gold > 0.14 ? ['orbital-servicer.glb', '在轨服务卫星（6自由度机械臂）']
      : blue > 0.22 ? ['earth-observation.glb', '光学对地观测卫星']
      : ['cubesat.glb', '立方星']
    return jsonResp({
      matchedFile: matched[0], satelliteTypeName: matched[1],
      confidence: 0.86, wingAngle: 12, scale: 1.0,
      tint: typeof body.dominantTint === 'string' ? body.dominantTint : '#ffffff',
      reason: '在线演示模式基于图像金箔/太阳翼蓝/白散热面比例完成快速构型匹配。',
    })
  }
  if (path === '/api/ai/chat' && method === 'POST') {
    return jsonResp({
      reply: '您好！当前处于 GitHub Pages 在线演示模式（未连接后端 API）。您仍可体验 3D 卫星模型、内部透视、6 自由度机械臂、K99001–K99008 点火联动与双星 C-W 抵近演练；完整 AI 对话能力请在本地启动后端后使用。',
    })
  }
  if (path === '/api/ai/fill-config' && method === 'POST') {
    return jsonResp({
      message: '已生成示范轨道配置',
      scene: { name: 'AI 示范三星编队', mode: 'formation', count: 3, domainId: 108 },
    })
  }

  // Containers (read-only showcase)
  if (path === '/api/containers/images') return jsonResp([])
  if (path.startsWith('/api/containers/runtime')) {
    return jsonResp({ available: false, demoMode: true, containers: DEMO_CONTAINERS, message: '在线演示模式为只读容器清单；真实 Docker Shell 调试需本地启动后端与 WSL。' })
  }

  // Graceful empty fallback for any other GET endpoint
  if (method === 'GET') return jsonResp([])
  return jsonResp({ message: '当前为 GitHub Pages 静态演示模式，此写操作需连接完整后端。' }, 501)
}
