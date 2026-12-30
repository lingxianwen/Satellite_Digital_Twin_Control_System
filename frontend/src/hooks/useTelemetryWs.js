import { ref, shallowRef, onUnmounted, triggerRef } from 'vue'
import { telemetrySocketUrl } from '../utils/platformApi'

export function useTelemetryWs(options = {}) {
    const wsUrl = options.wsUrl || telemetrySocketUrl()

    const isConnected = ref(false)
    const totalPackets = ref(0)
    const lastPacketTime = ref('')
    const latestPacket = ref(null)

    /**
     * 按 APID 分类保存最新数据
     * 结构：
     * {
     *   "01B0": {
     *      _APID: "01B0",
     *      _TIME: "...",
     *      _PARAMS: {...}
     *   }
     * }
     */
    const systemStore = shallowRef({})

    let ws = null
    let reconnectTimer = null
    let manualClose = false

    const formatTimeLabel = (timeStr) => {
        if (!timeStr) {
            return new Date().toLocaleTimeString()
        }

        try {
            const d = new Date(timeStr)

            if (!Number.isNaN(d.getTime())) {
                const pad = (n) => String(n).padStart(2, '0')
                return `${pad(d.getHours())}:${pad(d.getMinutes())}:${pad(d.getSeconds())}`
            }

            return String(timeStr).substring(11, 19)
        } catch (e) {
            return String(timeStr).substring(11, 19)
        }
    }

    const normalizePackets = (data) => {
        if (Array.isArray(data)) {
            return data
        }

        return [data]
    }

    const handlePacket = (packet) => {
        if (!packet) return

        // 忽略指令类消息
        if (packet.type === 'CMD') return

        const apid = packet._APID
        if (!apid) return

        totalPackets.value++
        latestPacket.value = packet

        if (packet._TIME) {
            lastPacketTime.value = formatTimeLabel(packet._TIME)
        }

        systemStore.value[apid] = {
            ...packet,
            _PARAMS: packet._PARAMS ? { ...packet._PARAMS } : {}
        }

        triggerRef(systemStore)

        if (typeof options.onPacket === 'function') {
            options.onPacket(packet)
        }
    }

    const connect = () => {
        close()
        manualClose = false
        const socket = new WebSocket(wsUrl)
        ws = socket

        socket.onopen = () => {
            if (ws !== socket) return
            if (options.buckets) socket.send(JSON.stringify({ type: 'subscribe', buckets: options.buckets() }))
            isConnected.value = true
            options.onConnected?.()
            console.log('[Telemetry WS] connected:', wsUrl)
        }

        socket.onmessage = (event) => {
            if (ws !== socket) return
            try {
                const raw = JSON.parse(event.data)

                const packets = normalizePackets(raw)

                packets.forEach(packet => {
                    handlePacket(packet)
                })
            } catch (e) {
                console.error('[Telemetry WS] message parse error:', e)
            }
        }

        socket.onerror = (err) => {
            if (ws !== socket) return
            options.onError?.(err)
            console.error('[Telemetry WS] error:', err)
        }

        socket.onclose = () => {
            if (ws !== socket) return
            ws = null
            isConnected.value = false
            options.onDisconnected?.()
            console.warn('[Telemetry WS] disconnected')

            if (!manualClose && options.autoReconnect !== false) {
                reconnectTimer = setTimeout(() => {
                    connect()
                }, options.reconnectInterval || 3000)
            }
        }
    }

    const close = () => {
        manualClose = true

        if (reconnectTimer) {
            clearTimeout(reconnectTimer)
            reconnectTimer = null
        }

        if (ws) {
            ws.close()
            ws = null
        }

        isConnected.value = false
    }

    const clearData = () => {
        systemStore.value = {}
        latestPacket.value = null
        totalPackets.value = 0
        lastPacketTime.value = ''
        triggerRef(systemStore)
    }

    const getPacketByApid = (apid) => {
        return systemStore.value[apid] || null
    }

    const getParam = (apid, paramCode) => {
        const packet = getPacketByApid(apid)

        if (!packet || !packet._PARAMS) {
            return null
        }

        return packet._PARAMS[paramCode] || null
    }

    const getEngineeringValue = (apid, paramCode) => {
        const item = getParam(apid, paramCode)

        if (!item) {
            return null
        }

        return item.value
    }

    const getRawValue = (apid, paramCode) => {
        const item = getParam(apid, paramCode)

        if (!item) {
            return null
        }

        return item.rawValue
    }

    onUnmounted(() => {
        close()
    })

    return {
        isConnected,
        totalPackets,
        lastPacketTime,
        latestPacket,
        systemStore,

        connect,
        close,
        clearData,

        getPacketByApid,
        getParam,
        getEngineeringValue,
        getRawValue
    }
}
