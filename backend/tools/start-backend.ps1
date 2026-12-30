# 一键启动卫星数字孪生后端（端口 8081 + Grafana 令牌 + WSL Ubuntu Docker）
$ErrorActionPreference = "Stop"

$repoRoot = (Resolve-Path "$PSScriptRoot\..").Path
Set-Location $repoRoot

$tokenFile = Join-Path $repoRoot "platform-data\grafana-token"
if (Test-Path $tokenFile) {
    $env:PLATFORM_GRAFANA_TOKEN = (Get-Content -Raw -Encoding UTF8 $tokenFile).Trim()
} else {
    Write-Warning "未找到 Grafana 令牌文件: $tokenFile（Grafana 看板接口将返回 403）"
}

if (-not $env:PLATFORM_CONTAINER_WSL_DISTRO) {
    $env:PLATFORM_CONTAINER_WSL_DISTRO = "Ubuntu"
}

Write-Host "Starting backend on http://127.0.0.1:8081 (WSL Docker: $env:PLATFORM_CONTAINER_WSL_DISTRO)..."
.\mvnw.cmd spring-boot:run "-Dspring-boot.run.arguments=--server.port=8081"
