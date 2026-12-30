import * as Cesium from 'cesium'

/**
 * 地球场景管理器
 * 目标：
 * 1. 保证地球一定显示
 * 2. 不依赖 Cesium ion
 * 3. 不加载 WorldTerrain
 * 4. 不加载自定义 SVG 贴图，避免地球消失
 */
export class EarthManager {
    public viewer: Cesium.Viewer

    constructor(containerId: string) {
        this.viewer = new Cesium.Viewer(containerId, {
            animation: false,
            timeline: false,
            baseLayerPicker: false,
            fullscreenButton: false,
            infoBox: false,
            selectionIndicator: false,
            geocoder: false,
            homeButton: false,
            sceneModePicker: false,
            navigationHelpButton: false,

            // 不使用默认 ion 影像
            imageryProvider: false as any,

            // 不使用在线地形
            terrainProvider: undefined as any
        } as Cesium.Viewer.ConstructorOptions)

        this.initScene()
        this.initGlobe()
        this.addEarthGrid()

        this.viewer.camera.setView({
            destination: Cesium.Cartesian3.fromDegrees(105, 25, 18_000_000),
            orientation: {
                heading: 0,
                pitch: Cesium.Math.toRadians(-90),
                roll: 0
            }
        })

        this.viewer.scene.requestRender()
    }

    private initScene(): void {
        const scene = this.viewer.scene

        // 深色宇宙背景
        scene.backgroundColor = Cesium.Color.fromCssColorString('#020617')

        // 不开启 HDR，避免地球发白
        scene.highDynamicRange = false

        // 降低渲染压力
        this.viewer.resolutionScale = Math.min(window.devicePixelRatio || 1, 1.25)

        // 按需渲染，降低卡顿
        scene.requestRenderMode = true
        scene.maximumRenderTimeChange = 0.5

        // 隐藏版权
        const creditDisplay = this.viewer.cesiumWidget.creditContainer as HTMLElement
        if (creditDisplay) {
            creditDisplay.style.display = 'none'
        }

        // 星空、太阳、月亮可以保留，但不要太亮
        scene.sun.show = false
        scene.moon.show = false
        scene.skyBox.show = true
    }

    private initGlobe(): void {
        const globe = this.viewer.scene.globe

        // 关键：强制显示地球
        globe.show = true

        // 深蓝地球基础色，避免白球
        globe.baseColor = Cesium.Color.fromCssColorString('#0b1f3a')

        // 不使用地形遮挡，否则卫星可能被异常遮挡
        globe.depthTestAgainstTerrain = false

        // 大气层效果
        globe.showGroundAtmosphere = true
        this.viewer.scene.skyAtmosphere.show = true

        // 关闭光照，避免地球一半太黑、一半太白
        globe.enableLighting = false

        // 部分 Cesium 版本有这个属性，类型声明不一定有，所以用 any
        ;(globe as any).atmosphereBrightnessShift = -0.15
        ;(globe as any).atmosphereHueShift = 0.0
        ;(globe as any).atmosphereSaturationShift = 0.2
    }

    /**
     * 增加地球经纬网，让没有影像贴图的地球也有科技感
     */
    private addEarthGrid(): void {
        const gridColor = Cesium.Color.fromCssColorString('#38bdf8').withAlpha(0.18)
        const equatorColor = Cesium.Color.fromCssColorString('#60a5fa').withAlpha(0.28)

        // 经线
        for (let lon = -180; lon <= 180; lon += 30) {
            const positions: Cesium.Cartesian3[] = []

            for (let lat = -80; lat <= 80; lat += 2) {
                positions.push(Cesium.Cartesian3.fromDegrees(lon, lat, 15_000))
            }

            this.viewer.entities.add({
                name: `经线 ${lon}`,
                polyline: {
                    positions,
                    width: 1,
                    material: gridColor,
                    arcType: Cesium.ArcType.GEODESIC
                }
            })
        }

        // 纬线
        for (let lat = -60; lat <= 60; lat += 20) {
            const positions: Cesium.Cartesian3[] = []

            for (let lon = -180; lon <= 180; lon += 2) {
                positions.push(Cesium.Cartesian3.fromDegrees(lon, lat, 15_000))
            }

            this.viewer.entities.add({
                name: `纬线 ${lat}`,
                polyline: {
                    positions,
                    width: lat === 0 ? 1.8 : 1,
                    material: lat === 0 ? equatorColor : gridColor,
                    arcType: Cesium.ArcType.GEODESIC
                }
            })
        }
    }

    public loadResources(): void {
        // 当前不加载 Cesium ion 地形和在线影像
        this.viewer.scene.requestRender()
    }

    public setEnvironmentMode(mode: 'scifi' | 'realistic'): void {
        const scene = this.viewer.scene

        if (mode === 'realistic') {
            scene.globe.enableLighting = true
            scene.highDynamicRange = false
            scene.backgroundColor = Cesium.Color.BLACK
        } else {
            scene.globe.enableLighting = false
            scene.highDynamicRange = false
            scene.backgroundColor = Cesium.Color.fromCssColorString('#020617')
            scene.globe.baseColor = Cesium.Color.fromCssColorString('#0b1f3a')
        }

        scene.requestRender()
    }

    public getViewer(): Cesium.Viewer {
        return this.viewer
    }

    public destroy(): void {
        if (this.viewer && !this.viewer.isDestroyed()) {
            this.viewer.destroy()
        }
    }
}