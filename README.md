# 卫星数字孪生测控系统（Satellite Digital Twin Control System）

> 在线静态演示地址：<https://lingxianwen.github.io/Satellite_Digital_Twin_Control_System/>
>
> - 默认进入 **GitHub Pages 在线演示模式**（免后端）：登录页点击「一键进入在线演示」或输入任意账号即可体验三维视景、模型内部透视、6 自由度机械臂、点火特效、双星 C-W 抵近演练与星载对拍相机。
> - 完整功能（真实 H2 持久读写、Docker/WSL 容器终端、Grafana 实时看板、AI助手小星在线调用）需在本地启动 `backend/` 后端服务。

## 目录结构

```text
.
├── frontend/        # Vue 3 + Vite + Cesium 三维前端（支持标准模式与 VITE_DEMO_MODE 在线演示）
├── backend/         # Spring Boot 3 + H2/MySQL + SSE 后端服务（敏感配置已改为环境变量占位符）
├── satellite-pic/   # 卫星 GLB 模型与无水印样例图片素材包
└── .github/workflows/pages.yml  # GitHub Pages 自动构建与部署工作流
```

## 核心特性

1. **高精度 3D 卫星模型与内部透视**：内置光学对地观测、双天线通信、立方星、在轨服务星（6 自由度机械臂）等多款模型；支持外壳透视查看贮箱、飞轮、OBC、四级推进剂流道与燃烧室辉光，支持主推羽流与 8 喷管 RCS 点火特效。
2. **图片识星与自定义 GLB**：支持上传卫星图片提取颜色/比例特征并匹配相似构型，本地完整版支持上传并加载自定义 `.glb` 模型。
3. **任务联动与 C-W 双星抵近演练**：支持多场景并行运行与展示；`K99001`–`K99008` 遥控指令与三维视景实时联动；双星抵近演练基于 Clohessy-Wiltshire (C-W) + RK4 动力学，内置真实 Cesium WebGL 星载对拍相机。
4. **AI 助手小星与 Grafana 依赖判读**：支持自然语言辅助配置、遥测依赖链查询与自动判读（完整版通过后端环境变量/本地文件读取 API Key，**仓库不包含任何真实密钥**）。
5. **高吞吐本地时序库**：本地演示内置 H2 嵌入时序库（JDBC Batch、内联 `VARCHAR`、2 小时保留与分批清理），支持独立临时库压测。

## 本地快速启动

### 前端

```bash
cd frontend
npm install
npm run dev
```

如需构建 GitHub Pages 静态演示版：

```bash
cd frontend
VITE_DEMO_MODE=true VITE_BASE=/Satellite_Digital_Twin_Control_System/ npx vite build
```

### 后端

通过环境变量提供数据库、InfluxDB、RabbitMQ 与 AI 密钥等配置（勿将真实令牌提交到代码仓库），然后启动：

```bash
cd backend
./mvnw spring-boot:run -Dspring-boot.run.arguments=--server.port=8081
```

## 安全说明

本公开仓库已排除 `platform-data/`、`Database/`、`*.local`、`*.log`、`target/`、`out/` 等运行数据与本地凭据文件；`backend/src/main/resources/application.yml` 中的所有连接参数与令牌已替换为环境变量占位符。
