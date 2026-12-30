import { defineConfig, loadEnv } from 'vite'
import vue from '@vitejs/plugin-vue'
import cesium from 'vite-plugin-cesium'
import { resolve } from 'path'
import os from 'os'

function protectGrafana(backend) {
    const attach = server => { server.middlewares.use(async (req, res, next) => {
        if (!/^\/grafana(\/|\?|$)/.test(req.url || '')) return next()
        const loopback = ['127.0.0.1', '::1', '::ffff:127.0.0.1'].includes(req.socket.remoteAddress)
        if (loopback && req.headers.cookie) {
            try {
                const session = await fetch(new URL('/api/auth/session', backend), {
                    headers: { cookie: req.headers.cookie }, redirect: 'manual', signal: AbortSignal.timeout(3500),
                })
                if (session.ok) {
                    delete req.headers.cookie
                    return next()
                }
            } catch {
                // The platform session must be validated before proxying a request.
            }
        }
        res.statusCode = loopback ? 401 : 403
        res.setHeader('Content-Type', 'text/plain; charset=utf-8')
        res.end('请通过本机入口登录后打开 Grafana 遥测看板。')
    }) }
    return { name: 'satellite-grafana-session', configureServer: attach, configurePreviewServer: attach }
}

// 获取本机真实局域网 IPv4 地址（过滤虚拟网卡）
function getLocalIP() {
    const interfaces = os.networkInterfaces()
    for (const name of Object.keys(interfaces)) {
        // 跳过常见的虚拟网卡
        const lowerName = name.toLowerCase()
        if (
            lowerName.includes('vmware') ||
            lowerName.includes('vpn') ||
            lowerName.includes('virtualbox') ||
            lowerName.includes('hyper-v') ||
            lowerName.includes('docker') ||
            lowerName.includes('wsl') ||
            lowerName.includes('loopback') ||
            lowerName.includes('bluetooth') ||
            lowerName.includes('tailscale') ||
            lowerName.includes('zerotier')
        ) {
            continue
        }
        for (const iface of interfaces[name]) {
            // 只取 IPv4，跳过回环地址
            if (iface.family === 'IPv4' && !iface.internal) {
                return iface.address
            }
        }
    }
    return '127.0.0.1'
}

const localIP = getLocalIP()
export default defineConfig(({ mode }) => {
    const local = loadEnv(mode, process.cwd(), 'SATELLITE_')
    const backend = process.env.SATELLITE_BACKEND_URL || local.SATELLITE_BACKEND_URL || 'http://127.0.0.1:8080'
    const grafana = process.env.SATELLITE_GRAFANA_URL || local.SATELLITE_GRAFANA_URL || 'http://127.0.0.1:3000'
    const proxy = {
        '/api': { target: backend },
        '/ws': { target: backend, ws: true },
        '/grafana': { target: grafana, ws: false },
    }
    return {
    base: process.env.VITE_BASE || '/',
    plugins: [
        vue(),
        cesium(),
        protectGrafana(backend),
        // 自定义插件：启动时打印筛选后的 IP
        {
            name: 'print-local-ip',
            configureServer(server) {
                server.httpServer?.once('listening', () => {
                    const addr = server.httpServer.address()
                    const port = addr ? addr.port : '???'
                    console.log('\n========================================')
                    console.log('  卫星监控系统 - 开发服务器已启动')
                    console.log(`  Network:  http://${localIP}:${port}`)
                    console.log(`  Local:    http://localhost:${port}`)
                    console.log('========================================\n')
                })
            }
        }
    ],
    server: {
        host: '0.0.0.0',
        proxy,
    },
    preview: { proxy },
    build: {
        rollupOptions: {
            input: {
                main: resolve(__dirname, 'index.html'),
                float: resolve(__dirname, 'float.html')
            }
        }
    }
    }
})
