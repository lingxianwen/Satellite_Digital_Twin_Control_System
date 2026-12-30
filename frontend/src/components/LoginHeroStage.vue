<template>
  <div class="hero-stage" @pointermove="onPointerMove" @pointerleave="onPointerLeave">
    <!-- Instant zero-flash deep-space orbital horizon fallback while WebGL mounts -->
    <div class="hero-fallback" aria-hidden="true">
      <div class="hero-stars"></div>
      <div class="hero-earth-limb"></div>
    </div>
    <div ref="canvasEl" class="hero-cesium" :class="{ ready }" aria-hidden="true"></div>
    <!-- Subtle dark readability vignettes matching flagship split-login framing -->
    <div class="hero-vignette" aria-hidden="true"></div>
  </div>
</template>

<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref } from 'vue'
import * as Cesium from 'cesium'
import { createLocalEarthViewer } from '../utils/localEarth'
import { builtinSatelliteModel } from '../simulation/satelliteModels'
import { satelliteModelGraphics } from '../simulation/satelliteModelGraphics'

const canvasEl = ref<HTMLElement>()
const ready = ref(false)

let viewer: Cesium.Viewer | undefined
let rafId: number | undefined
let resizeObserver: ResizeObserver | undefined
let targetParallaxX = 0
let targetParallaxY = 0
let smoothX = 0
let smoothY = 0

function onPointerMove(event: PointerEvent) {
  const el = canvasEl.value
  if (!el) return
  const rect = el.getBoundingClientRect()
  targetParallaxX = ((event.clientX - rect.left) / Math.max(rect.width, 1) - 0.5) * 2
  targetParallaxY = ((event.clientY - rect.top) / Math.max(rect.height, 1) - 0.5) * 2
}

function onPointerLeave() {
  targetParallaxX = 0
  targetParallaxY = 0
}

onMounted(() => {
  if (!canvasEl.value) return
  try {
    viewer = createLocalEarthViewer(canvasEl.value, {
      animation: false,
      timeline: false,
      baseLayerPicker: false,
      geocoder: false,
      sceneModePicker: false,
      navigationHelpButton: false,
      fullscreenButton: false,
      selectionIndicator: false,
      infoBox: false,
      homeButton: false,
      requestRenderMode: false,
      contextOptions: { webgl: { antialias: true, alpha: false } },
    })
    viewer.cesiumWidget.creditContainer.style.display = 'none'

    // Disable interactive drag/zoom so the login hero stays gracefully composed
    const ctrl = viewer.scene.screenSpaceCameraController
    ctrl.enableInputs = false

    // Place a hero high-detail optical satellite in LEO above the luminous sunlit Earth limb
    const satLon = 96.0
    const satLat = 16.0
    const satAlt = 920_000
    const satPos = Cesium.Cartesian3.fromDegrees(satLon, satLat, satAlt)

    // Illuminate both the satellite's gold MLI / solar wings AND the Earth limb right below it
    const satUp = Cesium.Cartesian3.normalize(satPos, new Cesium.Cartesian3())
    const enu = Cesium.Transforms.eastNorthUpToFixedFrame(satPos)
    const east = Cesium.Matrix4.multiplyByPointAsVector(enu, Cesium.Cartesian3.UNIT_X, new Cesium.Cartesian3())
    const north = Cesium.Matrix4.multiplyByPointAsVector(enu, Cesium.Cartesian3.UNIT_Y, new Cesium.Cartesian3())

    // Key orbital sun from upper-left-front so Earth limb glows vibrantly & solar cells gleam
    const sunFrom = new Cesium.Cartesian3()
    Cesium.Cartesian3.add(
      Cesium.Cartesian3.multiplyByScalar(satUp, 0.72, new Cesium.Cartesian3()),
      Cesium.Cartesian3.multiplyByScalar(east, -0.52, new Cesium.Cartesian3()),
      sunFrom,
    )
    Cesium.Cartesian3.add(sunFrom, Cesium.Cartesian3.multiplyByScalar(north, -0.46, new Cesium.Cartesian3()), sunFrom)
    Cesium.Cartesian3.normalize(sunFrom, sunFrom)

    viewer.scene.light = new Cesium.DirectionalLight({
      direction: Cesium.Cartesian3.negate(sunFrom, new Cesium.Cartesian3()),
      color: new Cesium.Color(1.0, 0.985, 0.96, 1.0),
      intensity: 2.5,
    })

    // Enhance luminous icy-blue horizon glow like Reference Image 1
    viewer.scene.globe.atmosphereLightIntensity = 22.0
    if (viewer.scene.skyAtmosphere) {
      viewer.scene.skyAtmosphere.brightnessShift = 0.14
      viewer.scene.skyAtmosphere.saturationShift = 0.22
    }

    const heroModel = builtinSatelliteModel('earth-observation.glb', { scale: 1.0, tint: '#ffffff', wingAngle: 14 })!
    const orientProp = new Cesium.ConstantProperty(
      Cesium.Transforms.headingPitchRollQuaternion(satPos, new Cesium.HeadingPitchRoll(0.55, -0.18, 0.12)),
    )

    viewer.entities.add({
      id: 'login-hero-satellite',
      position: satPos,
      orientation: orientProp,
      model: satelliteModelGraphics(heroModel, 0),
    })

    // Frame camera so the satellite floats slightly right-of-center (leaving left cosmos open for copy)
    // while looking slightly downward across the glowing curved Earth limb along the bottom ~25% of frame!
    const updateCamera = (tSec: number) => {
      if (!viewer || viewer.isDestroyed()) return
      smoothX += (targetParallaxX - smoothX) * 0.05
      smoothY += (targetParallaxY - smoothY) * 0.05

      // Gently breathe satellite attitude for lifelike zero-G orbital float
      const yaw = 0.56 + Math.sin(tSec * 0.24) * 0.14 + smoothX * 0.08
      const pitch = -0.16 + Math.cos(tSec * 0.31) * 0.06 - smoothY * 0.05
      const roll = 0.12 + Math.sin(tSec * 0.19) * 0.05
      orientProp.setValue(
        Cesium.Transforms.headingPitchRollQuaternion(satPos, new Cesium.HeadingPitchRoll(yaw, pitch, roll)),
      )

      // Camera offset in local ENU around satellite: pitched ~12.5 deg downward so Earth's glowing limb
      // sits cleanly along the bottom ~22-24% (below the mid-left hero headline & stats, matching Reference Image 1)
      const range = 8.4
      const eyeOffset = new Cesium.Cartesian3()
      Cesium.Cartesian3.add(
        Cesium.Cartesian3.multiplyByScalar(north, -range * 0.96, new Cesium.Cartesian3()),
        Cesium.Cartesian3.multiplyByScalar(east, -range * 0.20 + smoothX * 0.35, new Cesium.Cartesian3()),
        eyeOffset,
      )
      Cesium.Cartesian3.add(
        eyeOffset,
        Cesium.Cartesian3.multiplyByScalar(satUp, range * 0.165 - smoothY * 0.20, new Cesium.Cartesian3()),
        eyeOffset,
      )
      const eye = Cesium.Cartesian3.add(satPos, eyeOffset, new Cesium.Cartesian3())

      // Aim left of satellite center so the spacecraft floats right-of-center (~58% X) with wide cosmos on left
      const lookTarget = Cesium.Cartesian3.clone(satPos, new Cesium.Cartesian3())
      Cesium.Cartesian3.add(lookTarget, Cesium.Cartesian3.multiplyByScalar(east, -1.28, new Cesium.Cartesian3()), lookTarget)
      Cesium.Cartesian3.add(lookTarget, Cesium.Cartesian3.multiplyByScalar(satUp, -0.26, new Cesium.Cartesian3()), lookTarget)

      const dir = Cesium.Cartesian3.normalize(Cesium.Cartesian3.subtract(lookTarget, eye, new Cesium.Cartesian3()), new Cesium.Cartesian3())
      const rightVec = Cesium.Cartesian3.normalize(Cesium.Cartesian3.cross(dir, satUp, new Cesium.Cartesian3()), new Cesium.Cartesian3())
      const upVec = Cesium.Cartesian3.normalize(Cesium.Cartesian3.cross(rightVec, dir, new Cesium.Cartesian3()), new Cesium.Cartesian3())

      viewer.camera.setView({
        destination: eye,
        orientation: { direction: dir, up: upVec },
      })
    }

    const startMs = performance.now()
    updateCamera(0)
    const tick = (now: number) => {
      updateCamera((now - startMs) / 1000)
      rafId = window.requestAnimationFrame(tick)
    }
    rafId = window.requestAnimationFrame(tick)

    window.setTimeout(() => { ready.value = true }, 180)

    resizeObserver = new ResizeObserver(() => {
      viewer?.resize()
    })
    resizeObserver.observe(canvasEl.value)
  } catch (cause) {
    console.warn('登录页 3D 轨道背景初始化降级为静态深空背景', cause)
  }
})

onBeforeUnmount(() => {
  if (rafId !== undefined) window.cancelAnimationFrame(rafId)
  resizeObserver?.disconnect()
  viewer?.destroy()
  viewer = undefined
})
</script>

<style scoped>
.hero-stage {
  position: relative;
  width: 100%;
  height: 100%;
  overflow: hidden;
  background: #030816;
}

.hero-fallback {
  position: absolute;
  inset: 0;
  background:
    radial-gradient(ellipse 95% 42% at 54% 106%, rgba(84, 174, 255, 0.55) 0%, rgba(28, 86, 178, 0.34) 36%, rgba(7, 17, 40, 0.0) 74%),
    radial-gradient(circle at 60% 42%, rgba(34, 92, 184, 0.16), transparent 48%),
    linear-gradient(180deg, #020612 0%, #050d20 68%, #0c2344 100%);
}

.hero-stars {
  position: absolute;
  inset: 0;
  background-image:
    radial-gradient(1px 1px at 14% 22%, rgba(255, 255, 255, 0.8), transparent),
    radial-gradient(1.5px 1.5px at 31% 14%, rgba(190, 224, 255, 0.75), transparent),
    radial-gradient(1px 1px at 66% 18%, rgba(255, 255, 255, 0.7), transparent),
    radial-gradient(1.5px 1.5px at 82% 28%, rgba(210, 232, 255, 0.7), transparent),
    radial-gradient(1px 1px at 48% 32%, rgba(255, 235, 200, 0.65), transparent),
    radial-gradient(1px 1px at 22% 52%, rgba(255, 255, 255, 0.55), transparent);
}

.hero-earth-limb {
  position: absolute;
  left: -18%;
  right: -18%;
  bottom: -66%;
  height: 92%;
  border-radius: 50%;
  background: radial-gradient(ellipse at 50% 8%, #6ec5ff 0%, #24579b 16%, #0b1c3c 44%, #040914 78%);
  box-shadow: 0 -16px 65px rgba(84, 182, 255, 0.45), 0 -4px 18px rgba(178, 229, 255, 0.55);
}

.hero-cesium {
  position: absolute;
  inset: 0;
  opacity: 0;
  transition: opacity 0.65s ease;
}

.hero-cesium.ready {
  opacity: 1;
}

.hero-vignette {
  position: absolute;
  inset: 0;
  pointer-events: none;
  background:
    radial-gradient(ellipse 52% 48% at 14% 52%, rgba(3, 8, 22, 0.72) 0%, rgba(3, 8, 22, 0.34) 52%, transparent 100%),
    linear-gradient(90deg, rgba(3, 8, 20, 0.86) 0%, rgba(3, 8, 20, 0.48) 26%, rgba(3, 8, 20, 0.03) 56%, rgba(6, 13, 31, 0.40) 88%, #060d1f 100%),
    linear-gradient(180deg, rgba(3, 8, 20, 0.46) 0%, transparent 24%, transparent 76%, rgba(3, 8, 20, 0.42) 100%);
}
</style>
