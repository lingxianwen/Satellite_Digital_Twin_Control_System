# 启动本地 Grafana OSS 遥测看板（绑定 127.0.0.1:3000）
$ErrorActionPreference = "Stop"

$repoRoot = (Resolve-Path "$PSScriptRoot\..\..").Path
$runtime = Join-Path $repoRoot "platform-data\grafana-runtime"
$grafanaExe = Get-ChildItem -Path $runtime -Filter "grafana-server.exe" -Recurse | Select-Object -First 1 -ExpandProperty FullName
if (-not $grafanaExe) {
    throw "未找到 grafana-server.exe，请先将 Grafana OSS 解压到 $runtime"
}

$grafanaHome = Split-Path (Split-Path $grafanaExe -Parent) -Parent
$tokenFile = Join-Path $repoRoot "platform-data\grafana-token"
if (-not (Test-Path $tokenFile)) {
    throw "未找到 Grafana 数据源令牌文件: $tokenFile"
}

$env:GF_PATHS_HOME = $grafanaHome
$env:GF_PATHS_DATA = Join-Path $runtime "data"
$env:GF_PATHS_LOGS = Join-Path $runtime "logs"
$env:GF_PATHS_PLUGINS = Join-Path $runtime "plugins"
$env:GF_PATHS_PROVISIONING = Join-Path $PSScriptRoot "provisioning"
$env:SATELLITE_GRAFANA_DASHBOARDS = Join-Path $PSScriptRoot "dashboards"
$env:SATELLITE_GRAFANA_DATA_URL = if ($env:SATELLITE_GRAFANA_DATA_URL) { $env:SATELLITE_GRAFANA_DATA_URL } else { "http://127.0.0.1:8081" }
$env:PLATFORM_GRAFANA_TOKEN = (Get-Content -Raw -Encoding UTF8 $tokenFile).Trim()

$configFile = Join-Path $PSScriptRoot "local.ini"
Write-Host "Starting Grafana OSS on http://127.0.0.1:3000 (data -> $env:SATELLITE_GRAFANA_DATA_URL)..."
& $grafanaExe --homepath "$grafanaHome" --config "$configFile"
