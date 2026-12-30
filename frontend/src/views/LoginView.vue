<template>
  <div class="login-shell">
    <!-- Left cinematic orbital satellite hero canvas (70%+) -->
    <section class="hero-pane" aria-label="系统概览展示">
      <LoginHeroStage />

      <header class="hero-brand">
        <span class="brand-mark" aria-hidden="true">
          <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.1" stroke-linecap="round" stroke-linejoin="round">
            <polyline points="2 12 6.5 12 9.5 5 14.5 19 17.5 12 22 12" />
          </svg>
        </span>
        <span class="brand-name">卫星数字孪生测控系统</span>
      </header>

      <div class="hero-copy">
        <h2 class="hero-headline">
          <span class="accent">智驭苍穹，</span>
          <span>精准掌控在轨态势</span>
        </h2>
        <p class="hero-desc">
          深度融合高精度三维轨道视景、高吞吐实时遥测监测、遥控指令下发与多星抵近仿真，构建“感知—分析—测控”一体化的卫星数字孪生平台。
        </p>

        <div class="hero-stats" aria-label="平台核心能力">
          <div class="stat-item">
            <strong>10,000+</strong>
            <span>条/秒 遥测吞吐</span>
          </div>
          <div class="stat-item">
            <strong>24/7</strong>
            <span>实时在轨监测</span>
          </div>
          <div class="stat-item">
            <strong>多星协同</strong>
            <span>抵近与编队仿真</span>
          </div>
        </div>
      </div>
    </section>

    <!-- Right docked authentication panel -->
    <aside class="auth-pane" aria-label="用户登录">
      <div class="login-card">
        <div class="card-header">
          <div class="card-logo" aria-hidden="true">
            <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round">
              <polyline points="2 12 6.5 12 9.5 5 14.5 19 17.5 12 22 12" />
            </svg>
          </div>
          <h1>卫星数字孪生测控系统</h1>
          <p>Satellite Digital Twin Control System</p>
        </div>

        <form class="login-form" @submit.prevent="handleLogin">
          <label class="field">
            <span>用户名</span>
            <div class="input-wrap">
              <svg class="field-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" aria-hidden="true">
                <circle cx="12" cy="8" r="4" />
                <path d="M4 20c0-4 3.6-6.5 8-6.5s8 2.5 8 6.5" />
              </svg>
              <input
                v-model="username"
                type="text"
                placeholder="请输入用户名"
                autocomplete="username"
              />
            </div>
          </label>

          <label class="field">
            <span>密码</span>
            <div class="input-wrap">
              <svg class="field-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" aria-hidden="true">
                <rect x="4" y="11" width="16" height="10" rx="2" />
                <path d="M8 11V7a4 4 0 0 1 8 0v4" />
              </svg>
              <input
                v-model="password"
                :type="showPassword ? 'text' : 'password'"
                placeholder="请输入登录密码"
                autocomplete="current-password"
              />
              <button
                type="button"
                class="toggle-pwd"
                :aria-label="showPassword ? '隐藏密码' : '显示密码'"
                @click="showPassword = !showPassword"
              >
                <svg v-if="!showPassword" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8">
                  <path d="M2 12s3.5-6.5 10-6.5S22 12 22 12s-3.5 6.5-10 6.5S2 12 2 12Z" />
                  <circle cx="12" cy="12" r="2.8" />
                </svg>
                <svg v-else viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8">
                  <path d="M3 3l18 18" />
                  <path d="M10.6 10.6a2.8 2.8 0 0 0 3.8 3.8" />
                  <path d="M9.5 5.6A10.7 10.7 0 0 1 12 5.5c6.5 0 10 6.5 10 6.5a18 18 0 0 1-3.3 4.2" />
                  <path d="M6.2 7.5A18.3 18.3 0 0 0 2 12s3.5 6.5 10 6.5c1.5 0 2.9-.3 4.1-.9" />
                </svg>
              </button>
            </div>
          </label>

          <div class="form-meta">
            <label class="remember-check">
              <input v-model="rememberMe" type="checkbox" />
              <span>记住我</span>
            </label>
            <span class="role-hint">多角色分级鉴权</span>
          </div>

          <p v-if="isDemoMode" class="demo-banner" role="note">
            🌐 GitHub Pages 在线演示模式（免后端 · 任意账号或点击下方按钮即可体验 3D 视景、内部透视、机械臂与双星抵近）
          </p>
          <button type="submit" class="submit-btn" :disabled="loggingIn">
            <span v-if="loggingIn" class="btn-spinner" aria-hidden="true"></span>
            <span>{{ loggingIn ? '正在验证身份…' : '登录系统' }}</span>
          </button>
          <button v-if="isDemoMode" type="button" class="demo-enter-btn" :disabled="loggingIn" @click="enterDemo">
            一键进入在线演示
          </button>

          <p v-if="errorMsg" class="error-banner" role="alert">{{ errorMsg }}</p>
        </form>

        <div class="role-strip" aria-label="支持的角色体系">
          <span>管理员</span>
          <span>场景操作人员</span>
          <span>遥控操作员</span>
          <span>观察人员</span>
        </div>

        <footer class="card-footer" aria-hidden="true">
          <span>
            <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8">
              <path d="M12 3l7 3v5c0 4.5-3 8.2-7 10-4-1.8-7-5.5-7-10V6l7-3Z" />
            </svg>
            安全加密传输
          </span>
          <span>
            <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8">
              <circle cx="12" cy="12" r="9" />
              <path d="M3 12h18M12 3a14 14 0 0 1 0 18M12 3a14 14 0 0 0 0 18" />
            </svg>
            本地实时数据同步
          </span>
        </footer>
      </div>
    </aside>
  </div>
</template>

<script setup>
import { onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { login } from '../utils/platformApi'
import { isDemoMode } from '../utils/assetUrl'
import LoginHeroStage from '../components/LoginHeroStage.vue'

const REMEMBER_KEY = 'satellite_remembered_username'
const router = useRouter()
const route = useRoute()

const username = ref('')
const password = ref('')
const showPassword = ref(false)
const rememberMe = ref(true)
const errorMsg = ref('')
const loggingIn = ref(false)

onMounted(() => {
  try {
    const saved = localStorage.getItem(REMEMBER_KEY)
    if (saved) {
      username.value = saved
      rememberMe.value = true
    }
  } catch {
    // Ignore storage restriction
  }
})

async function enterDemo() {
  if (loggingIn.value) return
  username.value = 'admin'
  password.value = 'demo'
  await handleLogin()
}

async function handleLogin() {
  if (loggingIn.value) return
  const name = username.value.trim()

  if (!name || !password.value) {
    errorMsg.value = '请输入用户名和密码'
    return
  }

  loggingIn.value = true
  errorMsg.value = ''
  try {
    await login(name, password.value)
    try {
      if (rememberMe.value) localStorage.setItem(REMEMBER_KEY, name)
      else localStorage.removeItem(REMEMBER_KEY)
    } catch {
      // Ignore storage restriction
    }
    const next = route.query.next
    await router.replace(typeof next === 'string' && /^\/(?![\\/])/.test(next) ? next : '/home')
  } catch (error) {
    const hasEdgeSpace = password.value !== password.value.trim()
    if (hasEdgeSpace) {
      errorMsg.value = '用户名或密码不正确（检测到密码首尾包含多余空格，请删除空格或点击眼睛图标核对）'
    } else if (error?.message === '登录未通过或已过期。') {
      errorMsg.value = '用户名或密码不正确，请核对后重试'
    } else {
      errorMsg.value = error?.message || '登录失败，请稍后重试'
    }
  } finally {
    loggingIn.value = false
  }
}
</script>

<style scoped>
.login-shell {
  width: 100%;
  height: 100dvh;
  min-height: 600px;
  display: flex;
  background: #060d1f;
  color: #e8f1ff;
  overflow: hidden;
  font-family: "Microsoft YaHei", "PingFang SC", "Inter", system-ui, sans-serif;
}

/* Left cinematic showcase (~71%) */
.hero-pane {
  position: relative;
  flex: 1;
  min-width: 0;
  height: 100%;
  overflow: hidden;
}

.hero-brand {
  position: absolute;
  top: 28px;
  left: 34px;
  z-index: 4;
  display: inline-flex;
  align-items: center;
  gap: 11px;
  pointer-events: none;
}

.brand-mark {
  width: 34px;
  height: 34px;
  border-radius: 9px;
  display: grid;
  place-items: center;
  color: #ffffff;
  background: linear-gradient(135deg, #3b8bff 0%, #1d57d8 100%);
  box-shadow: 0 6px 20px rgba(37, 112, 245, 0.45);
}

.brand-mark svg {
  width: 19px;
  height: 19px;
}

.brand-name {
  font-size: 16px;
  font-weight: 600;
  letter-spacing: 0.04em;
  color: #f0f6ff;
  text-shadow: 0 2px 10px rgba(0, 0, 0, 0.65);
}

.hero-copy {
  position: absolute;
  left: clamp(32px, 4vw, 60px);
  top: 52%;
  transform: translateY(-50%);
  z-index: 4;
  max-width: 440px;
  pointer-events: none;
}

.hero-headline {
  margin: 0;
  display: flex;
  flex-direction: column;
  gap: 6px;
  font-size: clamp(30px, 2.75vw, 44px);
  font-weight: 700;
  line-height: 1.2;
  letter-spacing: 0.02em;
  color: #ffffff;
  text-shadow: 0 4px 24px rgba(0, 0, 0, 0.78);
}

.hero-headline .accent {
  color: #4aa3ff;
}

.hero-desc {
  margin: 18px 0 0;
  font-size: 14.5px;
  line-height: 1.75;
  color: #bdd1e8;
  text-shadow: 0 2px 14px rgba(2, 6, 16, 0.92);
}

.hero-stats {
  margin-top: 30px;
  display: flex;
  flex-wrap: wrap;
  gap: 32px;
}

.stat-item {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.stat-item strong {
  font-size: 22px;
  font-weight: 700;
  color: #ffffff;
  letter-spacing: 0.02em;
  font-variant-numeric: tabular-nums;
  text-shadow: 0 2px 12px rgba(2, 6, 16, 0.85);
}

.stat-item span {
  font-size: 12.5px;
  color: #93acc9;
  text-shadow: 0 2px 10px rgba(2, 6, 16, 0.85);
}

/* Right docked login panel (~29%) */
.auth-pane {
  position: relative;
  width: clamp(390px, 29vw, 468px);
  flex: none;
  height: 100%;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 32px 28px;
  background:
    radial-gradient(circle at 50% 18%, rgba(37, 99, 235, 0.14), transparent 55%),
    #060d1f;
  border-left: 1px solid rgba(68, 118, 194, 0.16);
  z-index: 5;
}

.login-card {
  width: 100%;
  max-width: 368px;
  padding: 36px 30px 26px;
  border-radius: 18px;
  background: rgba(12, 23, 44, 0.84);
  border: 1px solid rgba(76, 128, 208, 0.24);
  box-shadow:
    0 24px 70px rgba(0, 0, 0, 0.56),
    inset 0 1px 0 rgba(138, 192, 255, 0.12);
  backdrop-filter: blur(18px);
}

.card-header {
  text-align: center;
  margin-bottom: 28px;
}

.card-logo {
  width: 50px;
  height: 50px;
  margin: 0 auto 14px;
  border-radius: 13px;
  display: grid;
  place-items: center;
  color: #ffffff;
  background: linear-gradient(140deg, #3b8bff 0%, #1d57d8 100%);
  box-shadow: 0 10px 26px rgba(37, 112, 245, 0.42);
}

.card-logo svg {
  width: 26px;
  height: 26px;
}

.card-header h1 {
  margin: 0;
  font-size: 20px;
  font-weight: 700;
  letter-spacing: 0.03em;
  color: #f3f8ff;
}

.card-header p {
  margin: 7px 0 0;
  font-size: 12.5px;
  color: #7d95b5;
}

.login-form {
  display: flex;
  flex-direction: column;
  gap: 18px;
}

.field {
  display: flex;
  flex-direction: column;
  gap: 7px;
  font-size: 13px;
  color: #a9bfd9;
}

.input-wrap {
  position: relative;
  display: flex;
  align-items: center;
}

.field-icon {
  position: absolute;
  left: 13px;
  width: 17px;
  height: 17px;
  color: #6b84a6;
  pointer-events: none;
}

.input-wrap input {
  width: 100%;
  height: 44px;
  padding: 0 40px 0 40px;
  border-radius: 10px;
  border: 1px solid rgba(72, 114, 174, 0.34);
  background: rgba(10, 19, 38, 0.92);
  color: #edf5ff;
  font-size: 14px;
  outline: none;
  transition: border-color 0.18s ease, box-shadow 0.18s ease, background 0.18s ease;
}

.input-wrap input::placeholder {
  color: #546b8b;
}

.input-wrap input:focus {
  border-color: #3b8bff;
  background: rgba(13, 25, 49, 0.98);
  box-shadow: 0 0 0 3px rgba(59, 139, 255, 0.18);
}

.toggle-pwd {
  position: absolute;
  right: 8px;
  width: 30px;
  height: 30px;
  border: 0;
  border-radius: 6px;
  background: transparent;
  color: #6d86a8;
  display: grid;
  place-items: center;
  cursor: pointer;
}

.toggle-pwd:hover {
  color: #b5d2f5;
}

.toggle-pwd svg {
  width: 17px;
  height: 17px;
}

.form-meta {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-size: 13px;
  color: #8ba3c2;
  margin-top: -2px;
}

.remember-check {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  cursor: pointer;
  user-select: none;
}

.remember-check input {
  width: 15px;
  height: 15px;
  accent-color: #2f7df6;
  cursor: pointer;
}

.role-hint {
  font-size: 12px;
  color: #5e789b;
}

.submit-btn {
  height: 44px;
  margin-top: 4px;
  border: 0;
  border-radius: 10px;
  background: linear-gradient(90deg, #2568eb 0%, #3a86ff 100%);
  color: #ffffff;
  font-size: 15px;
  font-weight: 600;
  letter-spacing: 0.08em;
  cursor: pointer;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  box-shadow: 0 10px 24px rgba(37, 104, 235, 0.36);
  transition: filter 0.16s ease, transform 0.12s ease;
}

.submit-btn:hover:not(:disabled) {
  filter: brightness(1.08);
}

.submit-btn:active:not(:disabled) {
  transform: translateY(1px);
}

.submit-btn:disabled {
  opacity: 0.72;
  cursor: wait;
}

.btn-spinner {
  width: 16px;
  height: 16px;
  border-radius: 50%;
  border: 2px solid rgba(255, 255, 255, 0.35);
  border-top-color: #ffffff;
  animation: spin 0.75s linear infinite;
}

@keyframes spin {
  to { transform: rotate(360deg); }
}

.demo-banner {
  margin: 0;
  padding: 8px 10px;
  border-radius: 6px;
  font-size: 12px;
  line-height: 1.45;
  color: #bae6fd;
  background: rgba(14, 116, 144, 0.25);
  border: 1px solid rgba(56, 189, 248, 0.45);
}

.demo-enter-btn {
  width: 100%;
  padding: 10px 14px;
  border-radius: 8px;
  border: 1px solid rgba(56, 189, 248, 0.65);
  background: rgba(14, 74, 110, 0.48);
  color: #e0f2fe;
  font: inherit;
  font-size: 14px;
  font-weight: 600;
  cursor: pointer;
}

.demo-enter-btn:hover {
  background: rgba(14, 116, 144, 0.62);
}

.error-banner {
  margin: 0;
  padding: 9px 12px;
  border-radius: 8px;
  border: 1px solid rgba(248, 113, 113, 0.38);
  background: rgba(127, 29, 29, 0.34);
  color: #fecaca;
  font-size: 13px;
  text-align: center;
}

.role-strip {
  margin-top: 18px;
  display: flex;
  flex-wrap: wrap;
  justify-content: center;
  gap: 6px;
}

.role-strip span {
  padding: 3px 9px;
  border-radius: 999px;
  font-size: 11px;
  color: #8eb3d9;
  background: rgba(20, 40, 74, 0.72);
  border: 1px solid rgba(74, 126, 206, 0.24);
}

.card-footer {
  margin-top: 24px;
  padding-top: 16px;
  border-top: 1px solid rgba(68, 114, 178, 0.16);
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 20px;
  font-size: 12px;
  color: #6b83a4;
}

.card-footer span {
  display: inline-flex;
  align-items: center;
  gap: 5px;
}

.card-footer svg {
  width: 14px;
  height: 14px;
  color: #4f79b0;
}

@media (max-width: 960px) {
  .login-shell {
    position: relative;
    display: block;
  }

  .hero-pane {
    position: absolute;
    inset: 0;
  }

  .hero-copy {
    display: none;
  }

  .auth-pane {
    position: relative;
    width: 100%;
    background: rgba(6, 13, 31, 0.55);
    border-left: 0;
  }
}
</style>
