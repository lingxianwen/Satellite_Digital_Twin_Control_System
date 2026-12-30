import * as Cesium from 'cesium';

export interface TelemetryData {
    time: Cesium.JulianDate;
    position: Cesium.Cartesian3;
    orientation: Cesium.Quaternion;
    solarPanelAngle: number;
}

export class SatelliteActor {
    private viewer: Cesium.Viewer;
    public entity: Cesium.Entity;

    private positionProperty: Cesium.SampledPositionProperty;
    private orientationProperty: Cesium.SampledProperty;

    constructor(viewer: Cesium.Viewer, id: string, modelUrl: string) {
        this.viewer = viewer;

        this.positionProperty = new Cesium.SampledPositionProperty();
        this.positionProperty.forwardExtrapolationType = Cesium.ExtrapolationType.HOLD;

        this.orientationProperty = new Cesium.SampledProperty(Cesium.Quaternion);
        this.orientationProperty.forwardExtrapolationType = Cesium.ExtrapolationType.HOLD;

        this.entity = this.viewer.entities.add({
            id: id,
            name: `Sat-${id}`,
            position: this.positionProperty,
            orientation: this.orientationProperty,

            // =========================================================
            // 1. Billboard (图标)：默认显示
            // =========================================================
            billboard: {
                show: true,
                image: '/images/sat-icon.png',

                // 【关键修改 1】强制限制基础尺寸
                // 无论原始图片多大，我们在逻辑上认为它是 64x64 像素
                width: 64,
                height: 64,

                color: Cesium.Color.CYAN,
                verticalOrigin: Cesium.VerticalOrigin.CENTER,

                // 【关键修改 2】随距离的缩放策略 (Magic Numbers)
                // Cesium.NearFarScalar(近距离, 近缩放值, 远距离, 远缩放值)
                scaleByDistance: new Cesium.NearFarScalar(
                    1.0e6, 1.0,  // 近处 (距离1000公里): 原大显示 (1.0倍 = 32px)
                    8.0e7, 0.1   // 远处 (距离8万公里/缩小地球): 缩小到 0.1倍 (3.2px，像个小点)
                ),

                // 可选：添加透明度随距离变化，离远了稍微透明一点，融合感更好
                translucencyByDistance: new Cesium.NearFarScalar(
                    1.0e6, 1.0,  // 近处：不透明
                    8.0e7, 0.8   // 远处：80% 透明度
                ),
            },

            // =========================================================
            // 2. Model (模型)：默认隐藏
            // =========================================================
            model: {
                show: false, // <--- 关键：默认不加载模型，只显示图标
                uri: modelUrl,
                minimumPixelSize: 128, // 选中后，保证模型足够大
                maximumScale: 20000,
                runAnimations: false,
                nodeTransformations: {
                    "Solar_Panel_Main": new Cesium.NodeTransformationProperty({
                        rotation: new Cesium.CallbackProperty(this.updateSolarPanelRotation, false)
                    })
                } as any,
            },

            // =========================================================
            // 3. Path (轨道线)：参考图片，默认显示
            // =========================================================
            path: {
                show: true, // 全局显示轨道
                resolution: 1,
                material: new Cesium.PolylineGlowMaterialProperty({
                    glowPower: 0.1,
                    color: Cesium.Color.fromCssColorString('#00f0ff').withAlpha(0.5), // 淡蓝色
                }),
                width: 1, // 线条细一点，参考您的图片
                leadTime: 0,
                trailTime: 5400, // 显示过去的轨迹
            },

            // 标签
            label: {
                show: true, // 全局显示名字
                text: id,
                font: '12px monospace',
                pixelOffset: new Cesium.Cartesian2(0, 20), // 文字在图标下方
                fillColor: Cesium.Color.WHITE,
                outlineColor: Cesium.Color.BLACK,
                style: Cesium.LabelStyle.FILL_AND_OUTLINE,
                // 只有当距离比较近时才显示文字，避免密密麻麻
                distanceDisplayCondition: new Cesium.DistanceDisplayCondition(0, 10000000),
            }
        });

        this.currentSolarAngle = 0;
    }

    private currentSolarAngle: number;
    private updateSolarPanelRotation = (time: Cesium.JulianDate) => {
        const radians = Cesium.Math.toRadians(this.currentSolarAngle);
        return Cesium.Quaternion.fromAxisAngle(Cesium.Cartesian3.UNIT_Y, radians);
    }

    public updateTelemetry(data: TelemetryData) {
        this.positionProperty.addSample(data.time, data.position);
        this.orientationProperty.addSample(data.time, data.orientation);
        this.currentSolarAngle = data.solarPanelAngle;

        // --- 性能优化：清理旧数据 ---

        // 1. 获取当前时间
        const now = data.time;

        // 2. 计算过期时间点 (例如保留最近 3600秒)
        const expireTime = Cesium.JulianDate.addSeconds(now, -60, new Cesium.JulianDate());

        // 3. 构造一个要删除的时间区间
        const removeInterval = new Cesium.TimeInterval({
            start: Cesium.JulianDate.fromIso8601('1970-01-01T00:00:00Z'),
            stop: expireTime,
            isStartIncluded: true,
            isStopIncluded: false // 不包含结束时间点，防止把刚过期的一帧删错了
        });

        // 4. 调用正确的 API 删除区间内的数据
        this.positionProperty.removeSamples(removeInterval);
        this.orientationProperty.removeSamples(removeInterval);
    }

    /**
     * 状态切换：图标 <-> 模型
     */
    public setSelected(isSelected: boolean) {
        if (isSelected) {
            // 选中状态：
            // 1. 隐藏图标
            this.entity.billboard!.show = new Cesium.ConstantProperty(false);
            // 2. 显示模型
            this.entity.model!.show = new Cesium.ConstantProperty(true);
            // 3. 轨迹加粗高亮
            this.entity.path!.width = new Cesium.ConstantProperty(3);
            this.entity.path!.material = new Cesium.PolylineGlowMaterialProperty({
                glowPower: 0.3, color: Cesium.Color.YELLOW,
            });

        } else {
            // 未选中状态：
            // 1. 显示图标
            this.entity.billboard!.show = new Cesium.ConstantProperty(true);
            // 2. 隐藏模型
            this.entity.model!.show = new Cesium.ConstantProperty(false);
            // 3. 轨迹恢复
            this.entity.path!.width = new Cesium.ConstantProperty(1);
            this.entity.path!.material = new Cesium.PolylineGlowMaterialProperty({
                glowPower: 0.1, color: Cesium.Color.fromCssColorString('#00f0ff').withAlpha(0.5),
            });

            this.setTracking(false);
        }
    }

    public setTracking(enable: boolean) {
        if (enable) {
            this.viewer.trackedEntity = this.entity;
        } else {
            if (this.viewer.trackedEntity === this.entity) {
                this.viewer.trackedEntity = undefined;
            }
        }
    }
}