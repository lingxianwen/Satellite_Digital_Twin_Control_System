import { createRouter, createWebHashHistory, createWebHistory } from 'vue-router'
import { readSession } from '../utils/platformApi'
import { isDemoMode } from '../utils/assetUrl'

import LoginView from '../views/LoginView.vue'
import HomeView from '../views/HomeView.vue'
import MissionPage from '../views/MissionPage.vue'
import TelemetryPage from '../views/TelemetryPage.vue'
import CommandPage from '../views/CommandPage.vue'
import SatellitePage from '../views/SatellitePage.vue'
import BusVoltagePage from "../views/BusVoltagePage.vue";
import Missiontest from '../views/Missiontest.vue'
import ImagePlaybackTest from '../views/ImagePlaybackTest.vue'
import FaultInjectionPage from '../views/FaultInjectionPage.vue'

const router = createRouter({
    history: isDemoMode ? createWebHashHistory(import.meta.env.BASE_URL) : createWebHistory(),
    routes: [
        { path: '/', redirect: '/login' },
        { path: '/login', name: 'login', component: LoginView },
        { path: '/home', name: 'home', component: HomeView, meta: { requiresAuth: true } },
        { path: '/simulation', name: 'simulation', component: () => import('../views/SimulationPage.vue'), meta: { requiresAuth: true } },
        { path: '/mission', name: 'mission', component: () => import('../views/MissionSceneView.vue'),
            props: route => ({ sceneView: ['scene', 'demo'].includes(String(route.query.view)) }),
            meta: { requiresAuth: true } },
        { path: '/telemetry', name: 'telemetry', component: TelemetryPage, meta: { requiresAuth: true } },
        {
            path: '/command',
            name: 'command',
            component: CommandPage,
            meta: { requiresAuth: true, requiresCommandAuth: true }
        },
        { path: '/satellite', name: 'satellite', component: SatellitePage, meta: { requiresAuth: true } },
        { path: '/containers', name: 'containers', component: () => import('../views/ContainerManagementPage.vue'), meta: { requiresAuth: true } },
        { path: '/test', name: 'test', component: BusVoltagePage, meta: { requiresAuth: true } },
        { path: '/test2', name: 'test2', component: Missiontest, meta: { requiresAuth: true } },
        { path: '/image-playback-test', name: 'image-playback-test', component: ImagePlaybackTest },
        { path: '/fault-injection', name: 'fault-injection', component: FaultInjectionPage, meta: { requiresAuth: true, requiresCommandAuth: true } }
    ]
})

router.beforeEach(async (to) => {
    if (!to.meta.requiresAuth && to.path !== '/login') return
    const session = await readSession().catch(() => null)

    if (to.meta.requiresAuth && !session) {
        return { name: 'login', query: { next: to.fullPath } }
    }

    if (to.meta.requiresCommandAuth && session?.role !== 'commander' && session?.role !== 'admin') {
        return '/home'
    }

    if (to.path === '/login' && session) {
        return '/home'
    }
})

export default router
