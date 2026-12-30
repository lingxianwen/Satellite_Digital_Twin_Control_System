import * as Cesium from 'cesium'

/**
 * 将 J2000 (ICRF) 地心惯性坐标系下的位置/速度转换到 Cesium 使用的 ECEF 地心地固坐标系。
 *
 * 原理：
 * - 卫星遥测数据中的位置向量是 J2000 平赤道平春分点坐标系（等价于 ICRF）
 * - Cesium 内部使用 ECEF（ITRF，随地球自转的固连坐标系）
 * - 两者之间的转换是地球自转 + 岁差章动的旋转矩阵
 * - Cesium 提供 computeIcrfToFixedMatrix() 直接计算此矩阵
 *
 * @param {Cesium.Cartesian3} j2000Position - J2000 坐标系下的位置 (米)
 * @param {Cesium.Cartesian3|null} j2000Velocity - J2000 坐标系下的速度 (米/秒)，可为 null
 * @param {Cesium.JulianDate} time - 观测时刻 (用于计算地球自转角度)
 * @returns {{ position: Cesium.Cartesian3, velocity: Cesium.Cartesian3|null }}
 */
export function j2000ToEcef(j2000Position, j2000Velocity, time) {
  const matrix = new Cesium.Matrix3()
  const icrfToFixed = Cesium.Transforms.computeIcrfToFixedMatrix(time, matrix)
    ?? Cesium.Transforms.computeTemeToPseudoFixedMatrix(time, matrix)
  const ecefPosition = Cesium.Matrix3.multiplyByVector(icrfToFixed, j2000Position, new Cesium.Cartesian3())

  let ecefVelocity = null
  if (j2000Velocity) {
    ecefVelocity = Cesium.Matrix3.multiplyByVector(icrfToFixed, j2000Velocity, new Cesium.Cartesian3())
  }

  return { position: ecefPosition, velocity: ecefVelocity }
}

/**
 * 将 ISO 8601 格式的时间字符串转换为 Cesium.JulianDate。
 *
 * @param {string} iso8601Str - 如 "2026-06-01T10:30:00" 或 "2026-06-01T10:30:00.000Z"
 * @returns {Cesium.JulianDate|null} 转换失败时返回 null
 */
export function parseTimeToJulian(iso8601Str) {
  if (!iso8601Str || typeof iso8601Str !== 'string') return null

  try {
    // 确保有时区信息，缺少 Z 时补充
    const normalized = iso8601Str.trim()
    const withTz = normalized.includes('Z') || normalized.includes('+') || normalized.includes('-', 10)
      ? normalized
      : normalized + 'Z'

    const julianDate = Cesium.JulianDate.fromIso8601(withTz)

    if (!julianDate || Cesium.JulianDate.equals(julianDate, Cesium.JulianDate.fromIso8601('0000-01-01T00:00:00Z'))) {
      console.warn('时间解析返回无效值:', iso8601Str)
      return null
    }

    return julianDate
  } catch (e) {
    console.warn('ISO 8601 时间解析失败:', iso8601Str, e)
    return null
  }
}

/**
 * 从遥测包的 _TIME 字段中提取时间字符串。
 * 支持 packet._TIME 或 packet.time 两种字段名。
 *
 * @param {Object} packet - 遥测数据包
 * @returns {string|null}
 */
export function extractPacketTime(packet) {
  if (!packet) return null
  return packet._TIME || packet.time || null
}
