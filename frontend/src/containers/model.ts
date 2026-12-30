export const imageCategories = {
  obc: { label: '星务与姿轨控容器', types: ['GNC 姿轨控算法', 'CCSDS 遥测解包', '推进点火控制'] },
  payload_ai: { label: '星载智能载荷容器', types: ['光学目标识别', 'SAR 在轨成像', '星载边缘推理'] },
  comm_isl: { label: '星间链路与路由容器', types: ['激光星间链路', 'DTN 空间路由', '星地数传协议栈'] },
  fdir: { label: '自主健康与FDIR容器', types: ['异常判读与自愈', '热控与能源自治'] },
  twin_node: { label: '数字孪生仿真节点', types: ['动力学仿真节点', '轨道预报与环境'] },
} as const

export const legacyCategoryLabels: Record<string, string> = {
  sensor: '传感器载荷镜像',
  satellite: '卫星平台镜像',
  subsystem: '卫星分系统镜像',
  simulation: '仿真节点镜像',
}

export type Category = keyof typeof imageCategories

export function categoryLabel(category: string): string {
  return (imageCategories as Record<string, { label: string }>)[category]?.label
    || legacyCategoryLabels[category]
    || category
}

export interface ImageRecord {
  name: string
  category: string
  subtype: string
  description: string
  fileName: string
  fileSize: number
  configName?: string
  uploadedBy: string
  uploadedAt: number
  updatedBy: string
  updatedAt: number
}
