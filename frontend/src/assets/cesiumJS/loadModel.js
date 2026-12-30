import * as Cesium from 'cesium'
import { presetSatelliteModel } from '../../simulation/satelliteModels'
import { liveModelMinimumPixels, satelliteModelGraphics } from '../../simulation/satelliteModelGraphics'

/**
 * 实时 / 历史遥测驱动的卫星模型管理器
 *
 * 处理规则：
 * 1. 卫星模型使用 CallbackProperty 读取当前位置，不再使用 SampledPositionProperty。
 * 2. 历史回放和实时运动不再依赖 Cesium Clock 与遥测时间完全匹配。
 * 3. 收到新的有效位置后，模型平滑移动到目标位置。
 * 4. 收到不包含位置的数据包时，调用方不应调用 updateRealtimeModelPosition()，
 *    页面显示值和模型位置均保持上一次有效值。
 * 5. 经纬度、高度只有在真实遥测位置成功写入后才作为页面显示值返回；
 *    初始化占位位置不会被当作遥测数据显示。
 * 6. 多颗卫星分别维护位置、轨迹和移动动画，可同时运动。
 */

const MAX_REALTIME_TRAIL_POINTS = 2000
const DEFAULT_MOVE_DURATION_MS = 800

const DEFAULT_COLORS = [
    '#FF0000', '#00FF00', '#FFAA00', '#00AAFF', '#FF00FF',
    '#FF6600', '#00FFFF', '#FF0066', '#FFFF00', '#FF6600',
    '#AA00FF', '#00FFAA', '#FF5555', '#55FF55', '#5555FF',
    '#FFAA55', '#55AAFF', '#AAFF55', '#FF55AA', '#AA55FF'
]

/**
 * 根据索引获取轨迹颜色（循环使用调色板）。
 */
function getColorByIndex(index) {
    return DEFAULT_COLORS[index % DEFAULT_COLORS.length]
}

/**
 * 根据卫星列表动态生成模型初始化配置。
 *
 * lon / lat / height 仅用于模型首次创建时能显示在场景中；
 * 它们不是实时遥测值，也不会返回给页面的卫星详情显示区域。
 *
 * @param {Array} satelliteList - [{id, satelliteName, bucket}]
 * @returns {Array} 模型配置数组
 */
function buildModelConfigsFromSatelliteList(satelliteList) {
    if (!Array.isArray(satelliteList) || satelliteList.length === 0) return []

    const overviewCenter = Cesium.Cartesian3.fromDegrees(116, 39)
    const overviewFrame = Cesium.Transforms.eastNorthUpToFixedFrame(overviewCenter)
    const overviewRadius = Cesium.Cartesian3.magnitude(overviewCenter)
    const axialOffset = 8_350_000 / Math.sqrt(2)

    return satelliteList.map((sat, index) => {
        const satelliteModel = sat.satelliteModel || presetSatelliteModel(index)
        const angle = Math.PI / 10 + index / satelliteList.length * Math.PI * 2
        const previewPosition = Cesium.Matrix4.multiplyByPoint(overviewFrame, new Cesium.Cartesian3(
            axialOffset * Math.cos(angle), axialOffset * Math.sin(angle), axialOffset - overviewRadius
        ), new Cesium.Cartesian3())
        return {
            id: sat.id,
            name: sat.satelliteName || sat.id,
            previewPosition,
            satelliteModel,
            url: satelliteModel.url,
            type: 'realtime',
            useDatabasePosition: true,
            color: getColorByIndex(index)
        }
    })
}

/**
 * 当前使用的模型配置（由 batchLoadModelsFromList 填充）。
 * @type {Array}
 */
let currentModelConfigs = []

/**
 * @deprecated 请使用 currentModelConfigs 和 batchLoadModelsFromList()。
 * 保留此字段仅用于兼容可能的外部引用。
 */
const batchModelConfig = { models: [] }
const satelliteNames = {}
const trajectoryColors = {}

/**
 * 已创建的卫星模型实体。
 * key: satelliteId
 * value: Cesium.Entity
 */
const loadedModels = new Map()

/**
 * 可由实时 / 历史遥测驱动的模型实体。
 */
const animatedModels = new Map()

/**
 * 每颗卫星对应的轨迹线实体。
 */
const trajectoryLines = new Map()

/**
 * 每颗卫星累计的轨迹点。
 *
 * key: satelliteId
 * value: Array<{
 *   time: Cesium.JulianDate,
 *   position: Cesium.Cartesian3
 * }>
 */
const realtimeTrails = new Map()

/**
 * 每颗卫星最后一次成功写入的真实遥测位置信息。
 *
 * 这里只保存真实遥测位置，不保存初始化占位位置。
 */
const lastTelemetryPositionInfo = new Map()

/**
 * 每颗卫星当前实际显示在 Cesium 场景中的位置。
 *
 * 模型的 position CallbackProperty 持续读取这里的数据。
 */
const currentDisplayPositions = new Map()

/**
 * 每颗卫星当前实际显示在 Cesium 场景中的朝向（四元数）。
 *
 * 模型的 orientation CallbackProperty 持续读取这里的数据。
 */
const currentDisplayOrientations = new Map()

/**
 * 每颗卫星当前执行中的 requestAnimationFrame 句柄。
 */
const activeMoveAnimations = new Map()

/**
 * 兼容旧页面可能存在的外部位置获取回调。
 */
let externalGetPositionCallback = null

/**
 * 判断数据是否可以安全转换为有限数字。
 */
function isFiniteNumber(value) {
    return value !== undefined &&
        value !== null &&
        value !== '' &&
        Number.isFinite(Number(value))
}

/**
 * 判断 Cartesian3 是否为可接受的有效卫星位置。
 *
 * 说明：
 * - 位置单位应为米；
 * - 小于 1 km 的向量通常是解码异常；
 * - 大于 100000 km 的向量通常也是异常值。
 */
function isValidPosition(position) {
    if (!position) {
        return false
    }

    if (
        !Number.isFinite(position.x) ||
        !Number.isFinite(position.y) ||
        !Number.isFinite(position.z)
    ) {
        return false
    }

    return true
}

/**
 * 克隆位置显示信息，避免页面直接修改缓存对象。
 */
function clonePositionInfo(info) {
    if (!info) {
        return null
    }

    return {
        ...info,
        position: info.position
            ? Cesium.Cartesian3.clone(info.position)
            : undefined,
        sampleTime: info.sampleTime
            ? Cesium.JulianDate.clone(info.sampleTime)
            : undefined
    }
}

/**
 * 将 Cartesian3 转换为页面可显示的经纬高信息。
 */
function toPositionInfo(position, source = '后端遥测位置', sampleTime = null) {
    if (!isValidPosition(position)) {
        return null
    }

    const cartographic = Cesium.Cartographic.fromCartesian(position)

    if (!cartographic) {
        return null
    }

    const longitude = Cesium.Math.toDegrees(cartographic.longitude)
    const latitude = Cesium.Math.toDegrees(cartographic.latitude)
    const height = cartographic.height

    if (
        !Number.isFinite(longitude) ||
        !Number.isFinite(latitude) ||
        !Number.isFinite(height)
    ) {
        return null
    }

    return {
        longitude,
        latitude,
        height,
        lonStr: `${longitude.toFixed(6)}°`,
        latStr: `${latitude.toFixed(6)}°`,
        heightStr: `${height.toFixed(2)}m`,
        source,
        updated: true,
        position: Cesium.Cartesian3.clone(position),
        sampleTime: sampleTime
            ? Cesium.JulianDate.clone(sampleTime)
            : null
    }
}

/**
 * 获取模型初始化占位位置。
 *
 * 此位置仅用于在尚未收到遥测数据前显示 glb 模型，
 * 不会被作为页面的真实遥测值返回。
 */
function initialPosition(model) {
    if (model.previewPosition) return Cesium.Cartesian3.clone(model.previewPosition)
    return Cesium.Cartesian3.fromDegrees(
        Number(model.lon || 0),
        Number(model.lat || 0),
        Number(model.height || 0)
    )
}

/**
 * 根据卫星编号获取配置。
 */
function getModelConfigById(modelId) {
    return batchModelConfig.models.find(model => model.id === modelId) || null
}

/**
 * 创建卫星悬浮标签。
 *
 * 未收到真实遥测时，只提示等待数据，不显示初始化占位位置。
 */
function buildLabel(entityName, modelId) {
    return {
        text: '',
        show: false
    }
}

/**
 * 为卫星创建动态轨迹线。
 */
function createRealtimeTrail(viewer, model) {
    const trail = []
    let lastSample
    let positions = []

    realtimeTrails.set(model.id, trail)

    const trajectoryEntity = viewer.entities.add({
        id: `${model.id}_trajectory`,
        name: `${model.name} 运动轨迹`,

        polyline: {
            positions: new Cesium.CallbackProperty(() => {
                const newest = trail.at(-1)
                if (newest !== lastSample) {
                    lastSample = newest
                    positions = trail.map(sample => sample.position)
                }
                return positions
            }, false),

            material: new Cesium.ColorMaterialProperty(
                Cesium.Color.fromCssColorString(model.color || '#66F4FF').withAlpha(0.78)
            ),
            arcType: Cesium.ArcType.NONE,
            width: 1.8,
            show: true
        }
    })

    trajectoryLines.set(model.id, trajectoryEntity)

    return trajectoryEntity
}

/**
 * 创建由遥测位置直接驱动的模型实体。
 *
 * 这里使用 CallbackProperty，而不是 SampledPositionProperty：
 * - 实时遥测收到新位置即可直接移动；
 * - 历史滑动条跳转时可以直接定位；
 * - 历史回放无需同步 viewer.clock；
 * - 不会再出现轨迹有数据但 glb 模型 position 取不到值的情况。
 */
function createRealtimeModelEntity(viewer, model, options = {}) {
    const {
        showPoint = true,
        enableLabel = false,
        enableTrail = Boolean(model.useDatabasePosition || model.type === 'realtime')
    } = options

    const initial = initialPosition(model)

    currentDisplayPositions.set(
        model.id,
        Cesium.Cartesian3.clone(initial)
    )

    const positionProperty = new Cesium.CallbackProperty(() => {
        const current = currentDisplayPositions.get(model.id)

        return current
            ? Cesium.Cartesian3.clone(current)
            : Cesium.Cartesian3.clone(initial)
    }, false)

    const orientationProperty = new Cesium.CallbackProperty(() => {
        const orientation = currentDisplayOrientations.get(model.id)

        return orientation
            ? Cesium.Quaternion.clone(orientation)
            : undefined
    }, false)

    const entity = viewer.entities.add({
        id: model.id,
        name: model.name,
        position: positionProperty,
        orientation: orientationProperty,

        model: model.satelliteModel ? satelliteModelGraphics(model.satelliteModel, liveModelMinimumPixels) : {
            uri: model.url,
            scale: model.scale || 10.0,
            minimumPixelSize: model.type === 'realtime' ? 100 : 32,
            maximumScale: model.type === 'realtime' ? 1000 : 200,
            runAnimations: true,
            show: true
        },

        point: showPoint
            ? {
                pixelSize: model.type === 'realtime' ? 10 : 8,
                color: Cesium.Color
                    .fromCssColorString(model.color || '#00FFFF')
                    .withAlpha(0.9),
                outlineColor: Cesium.Color.WHITE.withAlpha(0.95),
                outlineWidth: 1,
                show: true
            }
            : undefined,

        label: enableLabel
            ? buildLabel(model.name, model.id)
            : undefined
    })

    /**
     * 保留此字段名称以兼容旧页面逻辑。
     * 注意：该属性当前为 CallbackProperty，不允许再调用 addSample()。
     */
    entity._realtimePositionProperty = positionProperty
    entity._modelConfig = model

    loadedModels.set(model.id, entity)

    if (model.useDatabasePosition || model.type === 'realtime') {
        animatedModels.set(model.id, entity)
    }

    if (enableTrail && (model.useDatabasePosition || model.type === 'realtime')) {
        createRealtimeTrail(viewer, model)
    }

    console.log(`✅ 已创建卫星模型实体: ${model.id}, glb=${model.url}`)

    return entity
}

/**
 * 停止指定卫星当前的平滑移动动画。
 */
function stopMoveAnimation(modelId) {
    const frameId = activeMoveAnimations.get(modelId)

    if (frameId !== undefined) {
        cancelAnimationFrame(frameId)
        activeMoveAnimations.delete(modelId)
    }
}

/**
 * 将卫星模型从当前位置平滑移动到新的目标位置。
 *
 * 动画只更新 currentDisplayPositions，不操作 Cesium Clock。
 */
function moveModelSmoothly(
    modelId,
    targetPosition,
    durationMs = DEFAULT_MOVE_DURATION_MS
) {
    stopMoveAnimation(modelId)

    const current = currentDisplayPositions.get(modelId)

    if (!current || !Number.isFinite(durationMs) || durationMs <= 0) {
        currentDisplayPositions.set(
            modelId,
            Cesium.Cartesian3.clone(targetPosition)
        )
        return
    }

    const startPosition = Cesium.Cartesian3.clone(current)
    const endPosition = Cesium.Cartesian3.clone(targetPosition)
    const startedAt = performance.now()

    const animate = (timestamp) => {
        const progress = Math.min(
            1,
            (timestamp - startedAt) / durationMs
        )

        /**
         * 缓入缓出，避免每个遥测点之间直接瞬移。
         */
        const easedProgress = progress < 0.5
            ? 2 * progress * progress
            : 1 - Math.pow(-2 * progress + 2, 2) / 2

        const displayedPosition = Cesium.Cartesian3.lerp(
            startPosition,
            endPosition,
            easedProgress,
            new Cesium.Cartesian3()
        )

        currentDisplayPositions.set(modelId, displayedPosition)

        if (progress < 1) {
            const nextFrameId = requestAnimationFrame(animate)
            activeMoveAnimations.set(modelId, nextFrameId)
        } else {
            currentDisplayPositions.set(
                modelId,
                Cesium.Cartesian3.clone(endPosition)
            )

            activeMoveAnimations.delete(modelId)
        }
    }

    const frameId = requestAnimationFrame(animate)
    activeMoveAnimations.set(modelId, frameId)
}

/**
 * 使用有效遥测位置更新指定卫星模型。
 *
 * 重要：
 * - 本方法中不存在 positionProperty.addSample()；
 * - CallbackProperty 不能调用 addSample()；
 * - 新包没有坐标时不要调用本方法；
 * - 页面拖动历史滑动条时可将 animate 设置为 false 直接定位；
 * - 历史播放和实时播放时可将 animate 设置为 true 显示移动动画。
 *
 * @param {string} modelId 卫星编号
 * @param {Cesium.Cartesian3} position 有效目标位置，单位米
 * @param {Cesium.JulianDate} time 数据时间，仅用于轨迹记录
 * @param {string} source 位置来源
 * @param {Object} options 控制选项
 * @param {boolean} options.animate 是否播放平滑移动动画
 * @param {number} options.durationMs 单次移动动画持续时间
 * @param {boolean} options.appendTrail 是否追加轨迹点
 * @returns {boolean}
 */
export function updateRealtimeModelPosition(
    modelId,
    position,
    time = Cesium.JulianDate.now(),
    source = '后端遥测位置',
    options = {}
) {
    const entity = loadedModels.get(modelId)

    if (!entity) {
        console.warn(`⚠️ 模型 ${modelId} 尚未加载，无法写入位置`)
        return false
    }

    if (!isValidPosition(position)) {
        console.warn(`⚠️ 模型 ${modelId} 收到无效坐标，忽略本次更新`, position)
        return false
    }

    const {
        animate = true,
        durationMs = DEFAULT_MOVE_DURATION_MS,
        appendTrail = true
    } = options

    const sampleTime = time || Cesium.JulianDate.now()
    const positionInfo = toPositionInfo(position, source, sampleTime)

    if (!positionInfo) {
        console.warn(`⚠️ 模型 ${modelId} 位置转换失败，忽略本次更新`)
        return false
    }

    /**
     * 只在新位置合法时更新真实遥测缓存。
     * 后续不含坐标字段的数据包不会将其覆盖为 0。
     */
    lastTelemetryPositionInfo.set(modelId, positionInfo)

    if (animate) {
        moveModelSmoothly(modelId, position, Number(durationMs))
    } else {
        stopMoveAnimation(modelId)

        currentDisplayPositions.set(
            modelId,
            Cesium.Cartesian3.clone(position)
        )
    }

    if (appendTrail) {
        let trail = realtimeTrails.get(modelId)

        /**
         * 防止调用方为某颗动态更新卫星未提前创建轨迹线时无法积累轨迹。
         */
        if (!trail) {
            trail = []
            realtimeTrails.set(modelId, trail)
        }

        trail.push({
            time: Cesium.JulianDate.clone(sampleTime),
            position: Cesium.Cartesian3.clone(position)
        })

        if (trail.length > MAX_REALTIME_TRAIL_POINTS) {
            trail.splice(0, trail.length - MAX_REALTIME_TRAIL_POINTS)
        }
    }

    entity.show = true

    if (entity.model) {
        entity.model.show = true
    }

    return true
}

/**
 * 使用四元数更新指定卫星模型的朝向（姿态）。
 *
 * @param {string} modelId 卫星编号
 * @param {Cesium.Quaternion} quaternion Cesium 四元数 (x, y, z, w)
 * @returns {boolean}
 */
export function updateModelOrientation(modelId, quaternion) {
    const entity = loadedModels.get(modelId)

    if (!entity) {
        return false
    }

    if (
        !quaternion ||
        !Number.isFinite(quaternion.x) ||
        !Number.isFinite(quaternion.y) ||
        !Number.isFinite(quaternion.z) ||
        !Number.isFinite(quaternion.w)
    ) {
        return false
    }

    currentDisplayOrientations.set(modelId, Cesium.Quaternion.clone(quaternion))

    return true
}

/**
 * 使用经纬高形式的位置更新卫星模型。
 *
 * 高度字段缺失时：
 * - 若此前已收到真实高度，则继续沿用该高度；
 * - 若此前从未接收高度，则本次不更新；
 * - 不允许把缺失高度自动填成 0。
 */
export function updateModelByLongitudeLatitudeHeight(
    modelId,
    longitude,
    latitude,
    height,
    time = Cesium.JulianDate.now(),
    source = '经纬高遥测位置',
    options = {}
) {
    if (!isFiniteNumber(longitude) || !isFiniteNumber(latitude)) {
        return false
    }

    let actualHeight = height

    if (!isFiniteNumber(actualHeight)) {
        const previous = lastTelemetryPositionInfo.get(modelId)

        if (!previous || !isFiniteNumber(previous.height)) {
            return false
        }

        actualHeight = previous.height
    }

    const position = Cesium.Cartesian3.fromDegrees(
        Number(longitude),
        Number(latitude),
        Number(actualHeight)
    )

    return updateRealtimeModelPosition(
        modelId,
        position,
        time,
        source,
        options
    )
}

/**
 * 清空指定卫星轨迹点。
 */
export function clearRealtimeTrail(modelId) {
    const trail = realtimeTrails.get(modelId)

    if (trail) {
        trail.length = 0
    }
}

/**
 * 清空全部卫星轨迹点。
 */
export function clearAllRealtimeTrails() {
    realtimeTrails.forEach(trail => {
        trail.length = 0
    })
}

/**
 * 重置指定卫星遥测状态。
 *
 * 历史滑动条向前回退时可调用此方法，
 * 然后由页面从历史起点重新累计数据。
 */
export function resetModelTelemetryState(modelId = null) {
    if (modelId) {
        stopMoveAnimation(modelId)
        clearRealtimeTrail(modelId)
        lastTelemetryPositionInfo.delete(modelId)
        return
    }

    activeMoveAnimations.forEach(frameId => {
        cancelAnimationFrame(frameId)
    })

    activeMoveAnimations.clear()
    clearAllRealtimeTrails()
    lastTelemetryPositionInfo.clear()
}

/**
 * 设置外部位置查询回调。
 */
export function setGetPositionCallback(callback) {
    externalGetPositionCallback = callback
}

/**
 * 通过外部回调获取经纬高位置。
 *
 * 缺失高度时保持 undefined，由后续更新逻辑决定是否沿用历史有效高度。
 */
async function getSatellitePosition() {
    if (!externalGetPositionCallback) {
        return null
    }

    try {
        const position = await externalGetPositionCallback()

        if (!position) {
            return null
        }

        const longitude = position.lon ?? position.longitude
        const latitude = position.lat ?? position.latitude
        const height = position.height ?? position.altitude

        if (!isFiniteNumber(longitude) || !isFiniteNumber(latitude)) {
            return null
        }

        return {
            longitude: Number(longitude),
            latitude: Number(latitude),
            height: isFiniteNumber(height)
                ? Number(height)
                : undefined
        }
    } catch (error) {
        console.warn('获取外部实时位置失败:', error)
        return null
    }
}

/**
 * 兼容旧版页面调用：通过外部回调更新指定卫星位置。
 */
export async function updateModelPositionFromDatabase(modelId) {
    const position = await getSatellitePosition()

    if (!position) {
        return false
    }

    return updateModelByLongitudeLatitudeHeight(
        modelId,
        position.longitude,
        position.latitude,
        position.height,
        Cesium.JulianDate.now(),
        '外部数据库位置'
    )
}

/**
 * 根据 API 返回的卫星列表批量加载全部模型。
 *
 * 这是推荐的新入口，替代旧的 batchLoadAllModels()。
 *
 * @param {Cesium.Viewer} viewer
 * @param {Array} satelliteList - [{id, satelliteName, bucket}]
 * @param {Object} options
 * @returns {Promise<Object>} { models: Map, total: number }
 */
export async function batchLoadModelsFromList(viewer, satelliteList, options = {}) {
    if (!Array.isArray(satelliteList) || satelliteList.length === 0) {
        console.warn('卫星列表为空，跳过模型加载')
        return { models: new Map(), total: 0 }
    }

    const configs = buildModelConfigsFromSatelliteList(satelliteList)
    currentModelConfigs = configs
    // 同步到兼容字段
    batchModelConfig.models = configs
    // 填充轨迹颜色映射，供外部通过 trajectoryColors[id] 查询
    configs.forEach(cfg => { trajectoryColors[cfg.id] = cfg.color })

    const {
        onProgress = null
    } = options

    configs.forEach((model, index) => {
        createRealtimeModelEntity(viewer, model, {
            showPoint: false,
            enableLabel: true,
            enableTrail: Boolean(
                model.useDatabasePosition || model.type === 'realtime'
            )
        })

        if (typeof onProgress === 'function') {
            onProgress(model.type, index + 1, configs.length, model)
        }
    })

    console.log(
        `✅ 卫星模型加载完成，共 ${configs.length} 个；等待有效遥测位置驱动运动`
    )

    return {
        models: loadedModels,
        total: configs.length
    }
}

/**
 * 批量加载静态模型。
 */
export function batchLoadStaticModels(viewer, models = null, options = {}) {
    const sourceList = models || currentModelConfigs
    const list = (Array.isArray(sourceList) ? sourceList : [])
        .filter(model => model.type === 'static')

    list.forEach((model, index) => {
        createRealtimeModelEntity(viewer, model, {
            ...options,
            enableTrail: Boolean(model.useDatabasePosition)
        })

        if (typeof options.onProgress === 'function') {
            options.onProgress('static', index + 1, list.length, model)
        }
    })

    if (typeof options.onComplete === 'function') {
        options.onComplete(loadedModels)
    }

    return loadedModels
}

/**
 * 批量加载全部卫星模型。
 *
 * @deprecated 请使用 batchLoadModelsFromList(viewer, satelliteList)。
 */
export async function batchLoadAllModels(viewer, options = {}) {
    const {
        showStatic = true,
        showAnimated = true,
        onProgress = null
    } = options

    const models = currentModelConfigs.filter(model => {
        if (model.type === 'static') {
            return showStatic
        }

        if (model.type === 'realtime') {
            return showAnimated
        }

        return false
    })

    models.forEach((model, index) => {
        const entity = createRealtimeModelEntity(viewer, model, {
            showPoint: true,
            enableLabel: true,
            enableTrail: Boolean(
                model.useDatabasePosition || model.type === 'realtime'
            )
        })

        if (typeof onProgress === 'function') {
            onProgress(model.type, index + 1, models.length, model)
        }

        if (!entity) {
            console.warn(`⚠️ ${model.id} 加载失败`)
        }
    })

    console.log(
        `✅ 卫星模型加载完成，共 ${models.length} 个；等待有效遥测位置驱动运动`
    )

    return {
        staticModels: loadedModels,
        animatedModels: Array.from(animatedModels.values()),
        total: models.length
    }
}

/**
 * 设置指定卫星轨迹线是否显示。
 */
export function setTrajectoryVisible(satelliteId, visible) {
    const trajectoryEntity = trajectoryLines.get(satelliteId)

    if (trajectoryEntity && trajectoryEntity.polyline) {
        trajectoryEntity.polyline.show = Boolean(visible)
    }
}

/**
 * 获取指定卫星轨迹线显示状态。
 */
export function getTrajectoryVisible(satelliteId) {
    const trajectoryEntity = trajectoryLines.get(satelliteId)

    if (trajectoryEntity && trajectoryEntity.polyline) {
        return Boolean(trajectoryEntity.polyline.show)
    }

    return null
}

/**
 * 设置全部轨迹线显示状态。
 */
export function setAllTrajectoriesVisible(visible) {
    trajectoryLines.forEach(trajectoryEntity => {
        if (trajectoryEntity && trajectoryEntity.polyline) {
            trajectoryEntity.polyline.show = Boolean(visible)
        }
    })
}

/**
 * 切换指定卫星轨迹线显示状态。
 */
export function toggleTrajectory(satelliteId) {
    const currentVisible = getTrajectoryVisible(satelliteId)

    if (currentVisible === null) {
        return false
    }

    const nextVisible = !currentVisible

    setTrajectoryVisible(satelliteId, nextVisible)

    return nextVisible
}

/**
 * 切换全部卫星轨迹线显示状态。
 */
export function toggleAllTrajectories() {
    const firstTrajectory = trajectoryLines.values().next().value

    if (!firstTrajectory || !firstTrajectory.polyline) {
        return false
    }

    const nextVisible = !firstTrajectory.polyline.show

    setAllTrajectoriesVisible(nextVisible)

    return nextVisible
}

/**
 * 清除全部轨迹线实体。
 */
export function clearAllTrajectories(viewer) {
    trajectoryLines.forEach(trajectoryEntity => {
        if (viewer && viewer.entities) {
            viewer.entities.remove(trajectoryEntity)
        }
    })

    trajectoryLines.clear()
    realtimeTrails.clear()
}

/**
 * 清理上一场景遗留的模块级模型缓存、动画句柄与轨迹，避免切换场景后残余旧卫星。
 */
export function clearAllLoadedModels(viewer = null) {
    activeMoveAnimations.forEach(frameId => cancelAnimationFrame(frameId))
    activeMoveAnimations.clear()
    if (viewer && !viewer.isDestroyed() && viewer.entities) {
        loadedModels.forEach(entity => {
            try { viewer.entities.remove(entity) } catch { /* ignore */ }
        })
        trajectoryLines.forEach(entity => {
            try { viewer.entities.remove(entity) } catch { /* ignore */ }
        })
    }
    loadedModels.clear()
    animatedModels.clear()
    trajectoryLines.clear()
    realtimeTrails.clear()
    currentDisplayPositions.clear()
    currentDisplayOrientations.clear()
    lastTelemetryPositionInfo.clear()
    currentModelConfigs = []
    batchModelConfig.models = []
}

/**
 * 根据卫星编号获取模型实体。
 */
export function getModelById(modelId) {
    return loadedModels.get(modelId) || null
}

/**
 * 获取全部模型实体。
 */
export function getAllModels() {
    return loadedModels
}

/**
 * 设置指定卫星模型与轨迹线可见状态。
 */
export function setModelVisibility(modelId, visible) {
    const modelEntity = loadedModels.get(modelId)

    if (modelEntity) {
        modelEntity.show = Boolean(visible)
    }

    const trajectoryEntity = trajectoryLines.get(modelId)

    if (trajectoryEntity) {
        trajectoryEntity.show = Boolean(visible)
    }
}

/**
 * 批量设置卫星模型显示状态。
 */
export function batchSetVisibility(modelIds, visible) {
    if (!Array.isArray(modelIds)) {
        return
    }

    modelIds.forEach(modelId => {
        setModelVisibility(modelId, visible)
    })
}

/**
 * 设置全部卫星模型与轨迹显示状态。
 */
export function setAllModelsVisibility(visible) {
    loadedModels.forEach((_, modelId) => {
        setModelVisibility(modelId, visible)
    })
}

/**
 * 使用经纬高更新静态卫星位置。
 */
export function updateStaticModelPosition(
    modelId,
    longitude,
    latitude,
    height,
    time = Cesium.JulianDate.now()
) {
    return updateModelByLongitudeLatitudeHeight(
        modelId,
        longitude,
        latitude,
        height,
        time,
        '静态卫星数据库位置'
    )
}

/**
 * 从 Viewer 中清除全部模型与轨迹。
 */
export function clearAllModels(viewer) {
    activeMoveAnimations.forEach(frameId => {
        cancelAnimationFrame(frameId)
    })

    activeMoveAnimations.clear()
    currentDisplayPositions.clear()
    currentDisplayOrientations.clear()
    lastTelemetryPositionInfo.clear()

    loadedModels.forEach(modelEntity => {
        if (viewer && viewer.entities) {
            viewer.entities.remove(modelEntity)
        }
    })

    loadedModels.clear()
    animatedModels.clear()

    clearAllTrajectories(viewer)
}

/**
 * 加载一个简化测试模型。
 */
export function loadSimpleModel(
    viewer,
    lon = 116.391,
    lat = 39.916,
    height = 100
) {
    return createRealtimeModelEntity(viewer, {
        id: 'simple-realtime-satellite',
        name: '实时卫星',
        lon,
        lat,
        height,
        url: './models/satellite.glb',
        scale: 10.0,
        type: 'realtime',
        useDatabasePosition: true,
        color: '#00FFFF'
    })
}

/**
 * 获取指定实体当前应显示的真实遥测经纬高信息。
 *
 * 注意：
 * - 从未收到真实遥测位置时返回 null；
 * - 不返回初始化占位坐标；
 * - 不返回默认 0；
 * - 页面收到 null 时应保持原有显示值或显示 "--"。
 */
export function getModelPositionInfo(entity) {
    const modelId = entity && entity.id

    if (!modelId) {
        return null
    }

    return clonePositionInfo(lastTelemetryPositionInfo.get(modelId))
}

/**
 * 获取指定卫星最后一次真实遥测位置信息。
 */
export function getLastTelemetryPositionInfo(modelId) {
    return clonePositionInfo(lastTelemetryPositionInfo.get(modelId))
}

/**
 * 获取静态卫星真实遥测位置。
 */
export function getStaticModelPositionInfo(entity) {
    return getModelPositionInfo(entity)
}

/**
 * 获取指定卫星累计轨迹点。
 */
export function getCesiumTrajectoryData(satelliteId = 'DN-002') {
    return realtimeTrails.get(satelliteId) || []
}

/**
 * 获取全部卫星轨迹点。
 */
export function getAllTrajectoriesData() {
    const result = {}

    realtimeTrails.forEach((trail, satelliteId) => {
        result[satelliteId] = trail
    })

    return result
}

/**
 * 获取指定卫星轨迹包围范围。
 */
export function getTrajectoryBounds(satelliteId = 'DN-002') {
    const trail = realtimeTrails.get(satelliteId) || []

    if (trail.length === 0) {
        return {
            min: Cesium.Cartesian3.ZERO,
            max: Cesium.Cartesian3.ZERO,
            center: Cesium.Cartesian3.ZERO
        }
    }

    const positions = trail.map(item => item.position)

    let minX = Infinity
    let minY = Infinity
    let minZ = Infinity
    let maxX = -Infinity
    let maxY = -Infinity
    let maxZ = -Infinity

    positions.forEach(position => {
        minX = Math.min(minX, position.x)
        minY = Math.min(minY, position.y)
        minZ = Math.min(minZ, position.z)

        maxX = Math.max(maxX, position.x)
        maxY = Math.max(maxY, position.y)
        maxZ = Math.max(maxZ, position.z)
    })

    return {
        min: new Cesium.Cartesian3(minX, minY, minZ),
        max: new Cesium.Cartesian3(maxX, maxY, maxZ),
        center: new Cesium.Cartesian3(
            (minX + maxX) / 2,
            (minY + maxY) / 2,
            (minZ + maxZ) / 2
        )
    }
}

/**
 * 保留兼容接口：启动 Cesium Clock。
 *
 * 当前模型移动并不依赖该时钟，
 * 但保留方法避免原页面导入失败。
 */
export function setupAnimation(viewer) {
    if (viewer && viewer.clock) {
        viewer.clock.shouldAnimate = true
    }

    console.log('遥测驱动运动模式：模型位置由实时 / 历史遥测直接控制')
}

/**
 * 设置 Cesium 时钟倍率。
 *
 * 历史播放实际速度仍应由 Missiontest.vue 中的回放间隔控制。
 */
export function setAnimationSpeed(viewer, multiplier) {
    if (viewer && viewer.clock) {
        viewer.clock.multiplier = Number(multiplier) || 1
    }
}

/**
 * 暂停 Cesium 时钟。
 */
export function pauseAnimation(viewer) {
    if (viewer && viewer.clock) {
        viewer.clock.shouldAnimate = false
    }
}

/**
 * 恢复 Cesium 时钟。
 */
export function resumeAnimation(viewer) {
    if (viewer && viewer.clock) {
        viewer.clock.shouldAnimate = true
    }
}

/**
 * 清空全部运动轨迹。
 */
export function resetAnimation() {
    clearAllRealtimeTrails()
}

/**
 * 获取单颗卫星位置来源说明。
 */
export function getConversionMethodForSatellite(modelId = null) {
    if (modelId) {
        const info = lastTelemetryPositionInfo.get(modelId)

        if (info && info.source) {
            return info.source
        }
    }

    return '后端遥测位置驱动，缺失字段时保持上一次有效值'
}

/**
 * 获取全部卫星位置来源说明。
 */
export function getAllConversionMethods() {
    const result = {}

    currentModelConfigs.forEach(model => {
        const info = lastTelemetryPositionInfo.get(model.id)

        result[model.id] = info && info.source
            ? info.source
            : model.useDatabasePosition
                ? '后端遥测位置驱动，缺失字段时保持上一次有效值'
                : '初始固定位置'
    })

    return result
}

export {
    batchModelConfig,
    animatedModels,
    trajectoryColors,
    trajectoryLines,
    loadedModels,
    realtimeTrails,
    lastTelemetryPositionInfo,
    currentDisplayPositions,
    currentDisplayOrientations
}
