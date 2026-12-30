import type { PlatformRole } from './platformApi'

export interface RoleMeta {
  role: PlatformRole
  label: string
  shortLabel: string
  summary: string
  permissions: {
    mission: string
    simulation: string
    containers: string
    command: string
    telemetry: string
    accounts: string
  }
}

export const ROLE_LIST: RoleMeta[] = [
  {
    role: 'admin',
    label: '管理员',
    shortLabel: '管理员',
    summary: '拥有系统全部功能权限、容器调试及账号权限管理能力',
    permissions: {
      mission: '完全控制（模型编辑 / 压测）',
      simulation: '场景配置 / 启停 / 工作控制',
      containers: '镜像管理 / 启停 / 终端调试',
      command: '指令下发 / 故障注入 / 审计',
      telemetry: '实时监测 / 导出 / 分组管理',
      accounts: '查看 / 新增 / 改角色 / 删号',
    },
  },
  {
    role: 'scene_operator',
    label: '场景操作人员',
    shortLabel: '场景操作',
    summary: '负责仿真场景与卫星配置、三维模型编辑及轨道态势运行控制',
    permissions: {
      mission: '态势控制 / 模型编辑 / 压测',
      simulation: '场景配置 / 启停 / 工作控制',
      containers: '仅查看镜像与运行状态',
      command: '无操作权限',
      telemetry: '实时监测 / 导出 / 分组管理',
      accounts: '无权限',
    },
  },
  {
    role: 'commander',
    label: '遥控操作员',
    shortLabel: '遥控操作',
    summary: '负责卫星遥控指令编排下发、故障注入控制台及遥测响应监测',
    permissions: {
      mission: '实时监测 / 历史回放 / 压测',
      simulation: '仅查看场景与运行状态',
      containers: '仅查看镜像与运行状态',
      command: '指令下发 / 故障注入 / 审计',
      telemetry: '实时监测 / 导出 / 分组管理',
      accounts: '无权限',
    },
  },
  {
    role: 'viewer',
    label: '观察人员',
    shortLabel: '观察人员',
    summary: '具备全局只读观察权限，可查看三维视景、遥测趋势与导出报表',
    permissions: {
      mission: '只读查看（态势与回放）',
      simulation: '仅查看场景与运行状态',
      containers: '仅查看镜像与运行状态',
      command: '无操作权限',
      telemetry: '仅查看实时遥测与导出',
      accounts: '无权限',
    },
  },
]

const ROLE_MAP: Record<string, RoleMeta> = Object.fromEntries(ROLE_LIST.map(item => [item.role, item]))

export function normalizeRole(role?: string | null): PlatformRole {
  return role === 'admin' || role === 'scene_operator' || role === 'commander' || role === 'viewer'
    ? role
    : 'viewer'
}

export function getStoredRole(): PlatformRole {
  return normalizeRole(localStorage.getItem('satellite_role'))
}

export function getRoleMeta(role?: string | null): RoleMeta {
  return ROLE_MAP[normalizeRole(role)]!
}

export function getRoleLabel(role?: string | null): string {
  return getRoleMeta(role).label
}

export function isAdminRole(role?: string | null): boolean {
  return normalizeRole(role) === 'admin'
}

export function canOperateSceneRole(role?: string | null): boolean {
  const r = normalizeRole(role)
  return r === 'admin' || r === 'scene_operator'
}

export function canCommandRole(role?: string | null): boolean {
  const r = normalizeRole(role)
  return r === 'admin' || r === 'commander'
}

export function canWriteTelemetryRole(role?: string | null): boolean {
  return normalizeRole(role) !== 'viewer'
}
