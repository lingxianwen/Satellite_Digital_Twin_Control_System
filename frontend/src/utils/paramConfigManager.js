// src/utils/paramConfigManager.js

/**
 * 参数配置管理器 - 简化版
 * 
 * 核心功能：
 * 1. 只从 paramConfig.json 加载配置
 * 2. 不再包含硬编码的默认配置
 * 3. 所有参数代号配置都集中在 JSON 文件中管理
 * 4. 修改 JSON 文件后刷新页面即可生效
 */

import { assetUrl } from './assetUrl'

class ParamConfigManager {
    constructor() {
        this.config = null
        this.isLoaded = false
        this.loadPromise = null
        this.configPath = assetUrl('/config/paramConfig.json')
        this.fallbackPath = assetUrl('/paramConfig.json')
        this.listeners = []
    }

    /**
     * 加载配置文件。
     */
    async loadConfig() {
        if (this.isLoaded && this.config) {
            return this.config
        }

        if (this.loadPromise) {
            return this.loadPromise
        }

        this.loadPromise = this._fetchConfig()
        return this.loadPromise
    }

    /**
     * 尝试加载外部 JSON 配置。
     */
    async _fetchConfig() {
        try {
            let response = await fetch(this.configPath, {
                cache: 'no-cache',
                headers: {
                    'Cache-Control': 'no-cache'
                }
            })

            if (!response.ok) {
                console.warn(`⚠️ 主路径加载失败: ${this.configPath}，尝试备用路径...`)

                response = await fetch(this.fallbackPath, {
                    cache: 'no-cache',
                    headers: {
                        'Cache-Control': 'no-cache'
                    }
                })
            }

            if (!response.ok) {
                throw new Error(`Failed to load config: ${response.status}`)
            }

            this.config = await response.json()
            this.isLoaded = true

            console.log('✅ 参数配置文件加载成功')
            console.log('📍 姿态角速度参数 (orbitParams.params):', this.config.orbitParams?.params)
            console.log('📊 UI1折线图参数:', this.config.ui1LineChart?.param)
            console.log('📊 UI2折线图参数:', this.config.lineChart?.param1, this.config.lineChart?.param2)

            this._notifyListeners()

            return this.config
        } catch (error) {
            console.error('❌ 加载参数配置文件失败:', error)
            console.error('请确保 public/config/paramConfig.json 文件存在且格式正确')
            
            // 配置加载失败时抛出错误，不再使用默认配置
            throw new Error('参数配置文件加载失败，请检查配置文件')
        }
    }

    /**
     * 添加配置变更监听器。
     */
    addListener(callback) {
        if (typeof callback === 'function' && !this.listeners.includes(callback)) {
            this.listeners.push(callback)
        }
    }

    /**
     * 移除配置变更监听器。
     */
    removeListener(callback) {
        const index = this.listeners.indexOf(callback)

        if (index > -1) {
            this.listeners.splice(index, 1)
        }
    }

    /**
     * 通知监听器。
     */
    _notifyListeners() {
        this.listeners.forEach(callback => {
            try {
                callback(this.config)
            } catch (error) {
                console.error('参数配置监听器执行失败:', error)
            }
        })
    }

    /**
     * 获取完整配置。
     */
    getConfig() {
        return this.config
    }

    /**
     * 获取 UI1 折线图配置。
     */
    getUI1LineChartConfig() {
        return this.config?.ui1LineChart || null
    }

    /**
     * 获取 UI2 折线图配置。
     */
    getUI2LineChartConfig() {
        return this.config?.lineChart || null
    }

    /**
     * 获取轨道参数配置（姿态角速度）。
     */
    getOrbitParamsConfig() {
        return this.config?.orbitParams || null
    }

    /**
     * 获取位置驱动参数配置。
     */
    getPositionParamsConfig() {
        return this.config?.positionParams || null
    }

    /**
     * 获取相机角度参数配置。
     */
    getVisualAngleParamsConfig() {
        return this.config?.visualAngleParams || null
    }

    /**
     * 获取 GNSS 定轨面板参数配置。
     */
    getGnssOrbitPanelConfig() {
        return this.config?.gnssOrbitPanel || null
    }

    /**
     * 获取详情面板参数配置。
     */
    getDetailPanelConfig() {
        return this.config?.detailPanel || null
    }

    /**
     * 根据参数编号获取显示范围及单位。
     */
    getParamRange(paramCode) {
        if (!this.config) {
            console.warn('配置未加载，无法获取参数范围')
            return { min: undefined, max: undefined, unit: '' }
        }

        const paramRanges = this.config.paramRanges || {}

        // 定义范围检查顺序
        const rangeKeys = [
            'lineChartParams',
            'engineeringValueParams', 
            'orbitPositionParams',
            'orbitVelocityParams',
            'angleParams',
            'quaternionParams'
        ]

        // 检查各个参数范围配置
        for (const key of rangeKeys) {
            const rangeDef = paramRanges[key]
            if (rangeDef?.params?.includes(paramCode)) {
                return {
                    min: rangeDef.min,
                    max: rangeDef.max,
                    unit: rangeDef.unit || ''
                }
            }
        }

        // 检查 UI1 折线图参数
        if (this.config.ui1LineChart?.param === paramCode) {
            return {
                min: this.config.ui1LineChart.minValue ?? 0,
                max: this.config.ui1LineChart.maxValue ?? null,
                unit: this.config.ui1LineChart.unit || '工程值'
            }
        }

        // 检查 UI2 折线图参数
        if (this.config.lineChart?.param1 === paramCode || this.config.lineChart?.param2 === paramCode) {
            return {
                min: this.config.lineChart.yAxisMin ?? 0,
                max: this.config.lineChart.yAxisMax ?? 1,
                unit: this.config.lineChart.yAxisName || '工程值'
            }
        }

        // 检查温度表盘参数
        const tempGauges = this.config.temperatureGauges
        if (tempGauges) {
            const gaugeParams = [tempGauges.gauge1, tempGauges.gauge2, tempGauges.gauge3]
            if (gaugeParams.includes(paramCode)) {
                return {
                    min: tempGauges.minValue ?? 0,
                    max: tempGauges.maxValue ?? 100,
                    unit: '°C'
                }
            }
        }

        // 检查卫星视角面板参数
        if (this.config.satelliteViewPanel?.params?.includes(paramCode)) {
            return {
                min: this.config.satelliteViewPanel.minValue ?? 0,
                max: this.config.satelliteViewPanel.maxValue ?? 100,
                unit: ''
            }
        }

        // 检查推进系统参数
        const propulsion = this.config.propulsionSystem
        if (propulsion) {
            const propulsionParams = [
                propulsion.propellantCapacity,
                propulsion.propellantTemperature,
                ...(propulsion.pressure || [])
            ]
            if (propulsionParams.includes(paramCode)) {
                return {
                    min: propulsion.minValue ?? 0,
                    max: propulsion.maxValue ?? 100,
                    unit: paramCode === propulsion.propellantTemperature ? '°C' : ''
                }
            }
        }

        // 检查四元数参数
        const quaternion = this.config.attitudeParams?.quaternion
        if (quaternion) {
            const quatValues = Object.values(quaternion)
            if (quatValues.includes(paramCode)) {
                return {
                    min: -1,
                    max: 1,
                    unit: ''
                }
            }
        }

        // 检查视觉角度参数
        if (this.config.visualAngleParams?.params?.includes(paramCode)) {
            return {
                min: this.config.visualAngleParams.minValue ?? 0,
                max: this.config.visualAngleParams.maxValue ?? 360,
                unit: this.config.visualAngleParams.unit || '°'
            }
        }

        // 默认返回空范围
        return {
            min: undefined,
            max: undefined,
            unit: ''
        }
    }

    /**
     * 获取参数最小值。
     */
    getParamMin(paramCode) {
        return this.getParamRange(paramCode).min
    }

    /**
     * 获取参数最大值。
     */
    getParamMax(paramCode) {
        return this.getParamRange(paramCode).max
    }

    /**
     * 获取参数单位。
     */
    getParamUnit(paramCode) {
        return this.getParamRange(paramCode).unit
    }

    /**
     * 获取所有需要预加载的参数。
     */
    getAllPreloadParams() {
        if (!this.config) {
            return []
        }

        const allParams = new Set()

        // 从各个配置中收集参数
        this.config.detailPanel?.params?.forEach(p => allParams.add(p))
        this.config.gnssOrbitPanel?.params?.forEach(p => allParams.add(p))
        
        if (this.config.lineChart) {
            if (this.config.lineChart.param1) allParams.add(this.config.lineChart.param1)
            if (this.config.lineChart.param2) allParams.add(this.config.lineChart.param2)
        }
        
        if (this.config.ui1LineChart?.param) {
            allParams.add(this.config.ui1LineChart.param)
        }
        
        if (this.config.temperatureGauges) {
            Object.values(this.config.temperatureGauges).forEach(v => {
                if (typeof v === 'string') allParams.add(v)
            })
        }
        
        this.config.satelliteViewPanel?.params?.forEach(p => allParams.add(p))
        
        if (this.config.propulsionSystem) {
            if (this.config.propulsionSystem.propellantCapacity) {
                allParams.add(this.config.propulsionSystem.propellantCapacity)
            }
            if (this.config.propulsionSystem.propellantTemperature) {
                allParams.add(this.config.propulsionSystem.propellantTemperature)
            }
            this.config.propulsionSystem.pressure?.forEach(p => allParams.add(p))
        }
        
        if (this.config.attitudeParams?.quaternion) {
            Object.values(this.config.attitudeParams.quaternion).forEach(v => {
                if (typeof v === 'string') allParams.add(v)
            })
        }
        
        this.config.orbitParams?.params?.forEach(p => allParams.add(p))
        
        if (this.config.positionParams) {
            Object.values(this.config.positionParams).forEach(v => {
                if (typeof v === 'string' && v.startsWith('TME')) {
                    allParams.add(v)
                }
            })
        }
        
        this.config.visualAngleParams?.params?.forEach(p => allParams.add(p))
        this.config.additionalPreloadParams?.params?.forEach(p => allParams.add(p))

        return Array.from(allParams)
    }

    /**
     * 判断是否为角度类型参数。
     */
    isAngleParam(paramCode) {
        if (!this.config) return false
        
        const angleParams = new Set([
            ...(this.config.visualAngleParams?.params || []),
            ...(this.config.paramRanges?.angleParams?.params || [])
        ])
        
        return angleParams.has(paramCode)
    }

    /**
     * 判断是否为轨道位置参数。
     */
    isOrbitPositionParam(paramCode) {
        return this.config?.paramRanges?.orbitPositionParams?.params?.includes(paramCode) || false
    }

    /**
     * 判断是否为轨道速度参数。
     */
    isOrbitVelocityParam(paramCode) {
        return this.config?.paramRanges?.orbitVelocityParams?.params?.includes(paramCode) || false
    }

    /**
     * 判断是否为工程值参数。
     */
    isEngineeringParam(paramCode) {
        if (!this.config) return false
        
        const engineeringParams = new Set()
        
        this.config.paramRanges?.engineeringValueParams?.params?.forEach(p => engineeringParams.add(p))
        this.config.detailPanel?.params?.forEach(p => engineeringParams.add(p))
        this.config.satelliteViewPanel?.params?.forEach(p => engineeringParams.add(p))
        
        if (this.config.propulsionSystem?.propellantCapacity) {
            engineeringParams.add(this.config.propulsionSystem.propellantCapacity)
        }
        if (this.config.propulsionSystem?.propellantTemperature) {
            engineeringParams.add(this.config.propulsionSystem.propellantTemperature)
        }
        
        if (this.config.temperatureGauges) {
            Object.values(this.config.temperatureGauges).forEach(v => {
                if (typeof v === 'string') engineeringParams.add(v)
            })
        }
        
        if (this.config.attitudeParams?.quaternion) {
            Object.values(this.config.attitudeParams.quaternion).forEach(v => {
                if (typeof v === 'string') engineeringParams.add(v)
            })
        }
        
        return engineeringParams.has(paramCode)
    }

    /**
     * 重新加载配置。
     */
    async reloadConfig() {
        console.log('🔄 重新加载参数配置文件...')

        this.isLoaded = false
        this.config = null
        this.loadPromise = null

        const newConfig = await this.loadConfig()

        console.log('✅ 参数配置重新加载完成')

        return newConfig
    }
}

const paramConfigManager = new ParamConfigManager()

export default paramConfigManager