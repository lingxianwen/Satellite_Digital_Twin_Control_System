# 本地平台配置

首次部署时向项目的 MySQL 数据库执行 `docs/sql/20261130_group_tables.sql`
和 `docs/sql/20261130_platform_tables.sql`。脚本只含
`CREATE TABLE IF NOT EXISTS`，保留已有表及数据。

先创建管理员，再按需创建其他账号。脚本在终端提示输入密码，只把密码哈希写入新账号表。

```powershell
python tools/setup_platform_account.py admin admin
python tools/setup_platform_account.py scene001 scene_operator
python tools/setup_platform_account.py operator001 commander
python tools/setup_platform_account.py observer001 viewer
```

使用 JDK 17 运行后端 `.mvnw.cmd spring-boot:run`。
前端用 `npm run dev` 启动。Vite 会把同源的 `/api` 和 `/ws`
转发到本机 8080，可通过 `SATELLITE_BACKEND_URL` 配置为另一个后端。
正式部署时，在前端站点配置同样的 HTTP 和 WebSocket 路由及 HTTPS。

卫星附件和镜像文件保存在后端的 `platform-data/` 目录，路径可由
`PLATFORM_STORAGE_DIRECTORY` 指定。部署时应同时备份 MySQL 和文件目录。
场景可从原有浏览器数据导入。旧预览记录只含文件名，原始附件需重新选取。
切换场景前，为需要联动的卫星选择实际遥控与遥测数据源。打开视景、遥控或遥测时会读取当前场景。

指令组 Excel 使用第一张工作表，首列标题为 `指令代号`，从第二行起按组内顺序填写。
导入只填充编辑器，需确认保存。绝对时间发送由当前页面执行，关闭页面会停止后续发送。

DDS、Docker/K3s、真实容器调试、正式阈值和轨迹规划数据仍需环境或协议。
当前的仿真运行、故障注入和轨迹规划页面保留预览。

## 本地遥测与吞吐量

本地场景使用嵌入式 H2 时序库。默认文件为 `platform-data/telemetry/local.mv.db`，
可用 `PLATFORM_LOCAL_TELEMETRY_DIRECTORY` 指定目录。MySQL 继续保存账号、场景、
参数定义和指令等业务信息。已接入的星地遥测仍使用 InfluxDB、历史查询接口
和 WebSocket。

本地进程每秒为四颗仿真星各写一条采样记录。每条记录包含综电、GNSS、
姿轨控、热控、电源和星间通信参数包。一批记录通过 JDBC 批处理在同一事务提交。
`(satellite, sample_ms)` 复合主键支持按卫星查找时间段和最近记录，
时间索引用于清理超过 24 小时的记录。仿真数据与星地实测分别展示。

前端经登录会话调用 Spring Boot 的 `/api/telemetry/local/snapshot`。
首次只取最近记录，之后按服务器返回的采样时间游标增量读取。
Vue 更新参数表，ECharts 更新趋势，Cesium 按观测时间把 J2000 坐标转换
为地固坐标，用于更新卫星模型、地面位置和轨迹。实时轮询每秒发起一次，
前一次请求完成后再读取。历史和 Excel 导出每次按单颗卫星查询最多一小时。
备份本地遥测时，在后端正常关闭后复制其数据库文件。

「仿真控制 → 运行状态」中，运行步进来自当前场景的时钟记录，
轨道、热控等遥测分类由所选本地仿真星的数据库记录提供。

视景展示中的「本批写入」「累计写入」和「单星索引读取」来自后端实测。
曲线显示最近批次条数除以实际提交耗时，表示该批次的写入速率。
常驻的仿真任务按配置每秒生成四条记录，两者是不同的计量口径。

可用 `mvnw.cmd -Dtest=LocalTelemetryStoreTest test` 在临时数据库复测批量写入
和重启后的索引读取。2026 年 12 月 9 日本机一次测试写入 16,384 条记录，
每批 256 条，耗时 1.27 秒，约 12,916 条/秒。重开库后首次读取并解析
120 条记录耗时约 271 ms。结果取决于硬盘、进程负载、记录大小和缓存状态。

温度报警显示在「视景展示 → 查看遥测数据」的左下区域。
默认阈值为 0～40 °C，可在前端的 `public/config/paramConfig.json`
中通过 `temperatureAlarms` 配置。未收到数据时保留等待状态。

## 本机 Grafana 看板

遥测页面的「Grafana 看板」使用独立的 Grafana OSS 进程。Grafana Infinity
数据源从 Spring Boot 读取 H2 的历史记录。看板包含电压、温度、载荷、电源、
轨道、星间通信等趋势和工程值表格。卫星与查询时间范围可在看板中切换。
遥测表、事件日志、参数组和 Excel 导出仍可从系统遥测页使用。

本机联调使用前端 `5173`、后端 `8081`、Grafana `3000`。
前端 `.env.local` 用 `SATELLITE_BACKEND_URL` 指定 Spring Boot 地址。
Grafana 按 `tools/grafana` 中的配置启动，Infinity 需安装在 Grafana 的插件目录。
启动 Grafana 前设置 `GF_PATHS_PROVISIONING` 为该目录的 `provisioning`，
`SATELLITE_GRAFANA_DASHBOARDS` 为 `dashboards`，并将
`SATELLITE_GRAFANA_DATA_URL` 设为 Spring Boot 的同一地址。
`PLATFORM_GRAFANA_TOKEN` 必须在 Spring Boot 和 Grafana 中一致。
本机令牌保存在忽略提交的 `platform-data/grafana-token`，
读取时用环境变量传入，浏览器无需接触令牌。Grafana 仅监听回环地址，
经前端代理打开时需要有效的平台会话。

## 本地容器调试

容器运行页读取 Docker 引擎的版本、CPU、内存、容器计数和运行状态。
总体信息支持手动刷新及每 20 分钟更新，选中容器后每 10 秒更新详情。
从仿真控制跳转时按容器携带的 `org.satellite.scene` 和
`org.satellite.satellite` 标签筛选。已登记镜像及配置文件可独立更新或删除。

本机使用 WSL Ubuntu 中的 Docker。Spring Boot 启动前可通过
`PLATFORM_CONTAINER_WSL_DISTRO=Ubuntu` 指定发行版，使用可直接调用
`docker` 的环境时可省略该值。演示期间保持 Ubuntu 会话运行，
可用 `wsl.exe -d Ubuntu --exec sleep infinity` 保持后台引擎在线。已构建的镜像为
`satellite/telemetry-console:1.0`，Dockerfile 和配置在
`tools/container-demo`。新容器使用独立网络命名空间、只读文件系统和非 root 用户。

在「容器调试」中选择 `satellite-telemetry-console`，可手动输入命令，
或点击 `pwd`、`ls -la`、`whoami`、`cat /opt/satellite/config.json`、
`ps` 等按钮。页面从 Docker 读取命令执行结果。项目调试容器可由管理员
启动、暂停、恢复、停止或删除。镜像登记和本地 Docker 运行是独立步骤。

