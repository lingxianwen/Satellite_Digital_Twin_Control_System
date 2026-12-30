<template>
  <div id="cesiumContainer" class="full-screen"></div>

  <div class="dashboard-panel left-panel">
    <div class="panel-header">🛰️ 卫星遥测状态</div>
    <div class="data-row">
      <label>经度 (Lon):</label>
      <span>{{ telemetry.lon.toFixed(4) }}°</span>
    </div>
    <div class="data-row">
      <label>纬度 (Lat):</label>
      <span>{{ telemetry.lat.toFixed(4) }}°</span>
    </div>
    <div class="data-row">
      <label>高度 (Alt):</label>
      <span>{{ (telemetry.height / 1000).toFixed(2) }} km</span>
    </div>
    <div class="data-row">
      <label>速度 (Spd):</label>
      <span>7.6 km/s</span>
    </div>
    <div class="data-row">
      <label>电池 (Bat):</label>
      <div class="battery-bar">
        <div class="level" style="width: 85%"></div>
      </div>
    </div>
  </div>

  <div class="dashboard-panel right-panel">
    <div class="panel-header">🎮 姿态控制指令</div>

    <div class="control-group">
      <label>偏航角 (Yaw): {{ attitude.yaw }}°</label>
      <input type="range" v-model.number="attitude.yaw" min="0" max="360" step="1" />
    </div>

    <div class="control-group">
      <label>俯仰角 (Pitch): {{ attitude.pitch }}°</label>
      <input type="range" v-model.number="attitude.pitch" min="-90" max="90" step="1" />
    </div>

    <div class="control-group">
      <label>滚转角 (Roll): {{ attitude.roll }}°</label>
      <input type="range" v-model.number="attitude.roll" min="-180" max="180" step="1" />
    </div>

    <div class="button-group">
      <button @click="toggleTrack">{{ isTracking ? '🔓 解锁视角' : '🔒 锁定卫星' }}</button>

      <button @click="resetAttitude">重置姿态</button>
      <button class="danger" @click="toggleSolarPanel">故障注入</button>
    </div>
  </div>
</template>

<script setup lang="ts">
import { onMounted, onUnmounted, reactive, ref } from 'vue';
import * as Cesium from 'cesium';

// --- 新增响应式变量 ---
const isTracking = ref(true); // 默认开启锁定

// --- 新增：切换视角的函数 ---
const toggleTrack = () => {
  if (!viewer) return;

  if (isTracking.value) {
    // 如果当前是锁定状态，点击则解锁
    viewer.trackedEntity = undefined; // 取消跟踪
    isTracking.value = false;
  } else {
    // 如果当前是解锁状态，点击则锁定
    // 注意：这里需要根据 ID 找到那个实体
    const entity = viewer.entities.getById('Sat-001');
    if (entity) {
      viewer.trackedEntity = entity; // 开始跟踪
      isTracking.value = true;
    }
  }
};

// --- 1. 响应式数据 ---
const telemetry = reactive({
  lon: 0,
  lat: 0,
  height: 0,
});

const attitude = reactive({
  yaw: 0,   // 偏航 (0-360)
  pitch: 0, // 俯仰 (-90 ~ 90)
  roll: 0   // 滚转 (-180 ~ 180)
});

let viewer: Cesium.Viewer | null = null;

// 重置姿态
const resetAttitude = () => {
  attitude.yaw = 0;
  attitude.pitch = 0;
  attitude.roll = 0;
};

// 模拟故障注入
const toggleSolarPanel = () => {
  alert("指令发送成功：模拟太阳帆板卡死故障！");
};

onMounted(async () => {
  // --- 2. 初始化地球 ---
  try {
    viewer = new Cesium.Viewer('cesiumContainer', {
      terrainProvider: await Cesium.createWorldTerrainAsync(),
      animation: false,
      timeline: false,
      baseLayerPicker: false,
      fullscreenButton: false,
      infoBox: false,
      selectionIndicator: false, // 关闭绿色选择框
    });
  } catch (e) {
    // 降级处理
    viewer = new Cesium.Viewer('cesiumContainer', {
      terrainProvider: undefined,
      animation: false, timeline: false, baseLayerPicker: false, fullscreenButton: false, infoBox: false,
    });
  }

  // 隐藏版权信息
  (viewer.cesiumWidget.creditContainer as HTMLElement).style.display = 'none';

  // --- 3. 添加卫星 (3D模型) ---
  const satelliteEntity = viewer.entities.add({
    id: 'Sat-001',
    label: {
      text: 'Sim-Sat-01',
      font: '16px Monospace',
      style: Cesium.LabelStyle.FILL_AND_OUTLINE,
      outlineWidth: 2,
      verticalOrigin: Cesium.VerticalOrigin.BOTTOM,
      pixelOffset: new Cesium.Cartesian2(0, -50), // 标签向上偏移
      distanceDisplayCondition: new Cesium.DistanceDisplayCondition(0, 10000000), // 太远就不显示标签
    },
    // ===============================================
    // 这里配置 3D 模型
    // ===============================================
    model: {
      // 请确保 public/models/satellite.glb 文件存在
      // 如果没有模型，Cesium 会报错但不会崩溃
      uri: '/models/satellite.glb',
      minimumPixelSize: 128, // 保证缩小时也能看到模型
      maximumScale: 20000,
      runAnimations: true, // 如果模型有动画（如帆板展开），自动播放
    },
    // 备用：如果模型加载失败，或者想看清楚位置，可以保留这个 Point
    point: {
      pixelSize: 10,
      color: Cesium.Color.YELLOW,
    },
    // 轨迹线
    path: {
      resolution: 1,
      material: new Cesium.PolylineGlowMaterialProperty({
        glowPower: 0.2,
        color: Cesium.Color.CYAN,
      }),
      width: 4,
      leadTime: 0,
      trailTime: 120,
    },
  });

  // 4. 默认锁定视角 (原代码最后一行)
  viewer.trackedEntity = satelliteEntity;
  isTracking.value = true;

  // --- 4. 实时驱动逻辑 (关键) ---
  const startLon = 110.0;
  let timeStep = 0;

  viewer.clock.onTick.addEventListener((clock) => {
    timeStep += 0.02; // 仿真步长

    // A. 计算位置 (模拟轨道)
    const lon = startLon + timeStep * 0.05;
    const lat = Math.sin(timeStep * 0.05) * 45.0;
    const height = 1000000; // 1000km 高度

    // 更新 Vue 状态 -> UI
    telemetry.lon = lon;
    telemetry.lat = lat;
    telemetry.height = height;

    // 将经纬度转为笛卡尔坐标
    const position = Cesium.Cartesian3.fromDegrees(lon, lat, height);

    // B. 计算姿态 (Attitude / Orientation)
    // 核心逻辑：Heading(偏航), Pitch(俯仰), Roll(滚转)
    const hpRoll = new Cesium.HeadingPitchRoll(
        Cesium.Math.toRadians(attitude.yaw),
        Cesium.Math.toRadians(attitude.pitch),
        Cesium.Math.toRadians(attitude.roll)
    );

    // 计算四元数：基于当前位置的切面坐标系 (East-North-Up) 加上我们的旋转角度
    const orientation = Cesium.Transforms.headingPitchRollQuaternion(
        position,
        hpRoll
    );

    // C. 应用到实体
    satelliteEntity.position = new Cesium.ConstantPositionProperty(position);
    satelliteEntity.orientation = new Cesium.ConstantProperty(orientation);
  });

  // 摄像机默认跟随卫星，并保持一定距离
  viewer.trackedEntity = satelliteEntity;
});

onUnmounted(() => {
  viewer?.destroy();
});
</script>

<style scoped>
/* 容器全屏 */
.full-screen {
  width: 100%;
  height: 100%;
}

/* 仪表盘通用样式 */
.dashboard-panel {
  position: absolute;
  top: 60px; /* 留出顶部导航栏空间 */
  width: 280px;
  background: rgba(12, 28, 44, 0.85); /* 深蓝半透明科技感背景 */
  border: 1px solid #00f0ff;
  border-radius: 8px;
  padding: 15px;
  color: #a6d9ff;
  font-family: 'Consolas', 'Courier New', monospace;
  box-shadow: 0 0 15px rgba(0, 240, 255, 0.2);
  backdrop-filter: blur(4px); /* 毛玻璃效果 */
  z-index: 10;
}

.left-panel { left: 20px; }
.right-panel { right: 20px; }

.panel-header {
  font-size: 16px;
  font-weight: bold;
  color: #fff;
  border-bottom: 1px solid rgba(255, 255, 255, 0.3);
  padding-bottom: 8px;
  margin-bottom: 12px;
  text-align: center;
}

/* 左侧数据行样式 */
.data-row {
  display: flex;
  justify-content: space-between;
  margin-bottom: 8px;
  font-size: 14px;
}
.data-row label { color: #8cb6d8; }
.data-row span { color: #00f0ff; font-weight: bold; }

/* 电池条 */
.battery-bar {
  width: 100px;
  height: 12px;
  background: #333;
  border-radius: 6px;
  overflow: hidden;
}
.level {
  height: 100%;
  background: linear-gradient(90deg, #00ff00, #adff2f);
}

/* 右侧控制样式 */
.control-group {
  margin-bottom: 15px;
}
.control-group label {
  display: block;
  font-size: 12px;
  margin-bottom: 5px;
  color: #ccc;
}
input[type=range] {
  width: 100%;
  cursor: pointer;
}

.button-group {
  display: flex;
  justify-content: space-between;
  margin-top: 20px;
}

button {
  background: #0077aa;
  border: none;
  color: white;
  padding: 8px 12px;
  border-radius: 4px;
  cursor: pointer;
  transition: 0.2s;
}
button:hover { background: #0099cc; }

button.danger {
  background: #aa3333;
}
button.danger:hover { background: #cc4444; }
</style>