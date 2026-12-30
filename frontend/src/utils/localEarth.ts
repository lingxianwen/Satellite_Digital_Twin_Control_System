import {
  Cartesian3, Color, DirectionalLight, ImageryLayer, SingleTileImageryProvider,
  SkyBox, Viewer,
} from 'cesium'
import { assetUrl } from './assetUrl'

/**
 * Create a photorealistic offline-first Earth viewer with full 360° uniform daylight illumination:
 * - 4K NASA Blue Marble surface (deep sapphire ocean + sharp natural continents across the entire globe)
 * - True-alpha 2K swirling NASA cloud cover layer
 * - Seamless 3D spherical Milky Way + pinpoint starfield SkyBox & uniform icy-cyan atmospheric limb glow
 */
export function createLocalEarthViewer(container: Element | string, options: Viewer.ConstructorOptions = {}) {
  const skyBox = options.skyBox === false ? false : new SkyBox({
    sources: {
      positiveX: assetUrl('/imagery/skybox/px.jpg?v=2'),
      negativeX: assetUrl('/imagery/skybox/nx.jpg?v=2'),
      positiveY: assetUrl('/imagery/skybox/py.jpg?v=2'),
      negativeY: assetUrl('/imagery/skybox/ny.jpg?v=2'),
      positiveZ: assetUrl('/imagery/skybox/pz.jpg?v=2'),
      negativeZ: assetUrl('/imagery/skybox/nz.jpg?v=2'),
    },
  })

  const viewer = new Viewer(container, { ...options, imageryProvider: false, skyBox })
  const { scene } = viewer
  const { globe } = scene

  scene.backgroundColor = Color.fromCssColorString('#03060e')
  scene.highDynamicRange = false
  if (scene.sun) scene.sun.show = false
  if (scene.moon) scene.moon.show = false

  // Crisp orbital studio key light for 3D glTF satellite models (globe uses uniform daylight, no dark side).
  scene.light = new DirectionalLight({
    direction: Cartesian3.normalize(new Cartesian3(-0.55, -0.72, -0.42), new Cartesian3()),
    color: new Color(1.0, 0.985, 0.96, 1.0),
    intensity: 2.1,
  })

  globe.baseColor = Color.fromCssColorString('#0a1d38')
  globe.enableLighting = false
  globe.showGroundAtmosphere = true
  globe.dynamicAtmosphereLighting = false
  globe.dynamicAtmosphereLightingFromSun = false
  globe.showWaterEffect = true

  // Balanced uniform ground atmosphere so deep-sapphire oceans stay vivid and full 360° rim glows icy-cyan.
  globe.atmosphereLightIntensity = 9.0
  globe.atmosphereHueShift = -0.02
  globe.atmosphereSaturationShift = 0.14
  globe.atmosphereBrightnessShift = -0.04
  if (scene.skyAtmosphere) {
    scene.skyAtmosphere.hueShift = -0.02
    scene.skyAtmosphere.saturationShift = 0.24
    scene.skyAtmosphere.brightnessShift = 0.14
  }

  const layers = viewer.imageryLayers

  // Layer 1: High-res 4K NASA Blue Marble (uniformly bright across entire globe, no night shadow)
  const dayProvider = new SingleTileImageryProvider({ url: assetUrl('/imagery/earth_day_hd.jpg') })
  const dayLayer = new ImageryLayer(dayProvider, {
    alpha: 1.0,
    brightness: 1.06,
    contrast: 1.12,
    saturation: 1.14,
  })
  layers.add(dayLayer)

  // Layer 2: True-alpha 2K swirling NASA cloud cover over the full sunlit globe
  const cloudProvider = new SingleTileImageryProvider({ url: assetUrl('/imagery/earth_clouds_hd.png') })
  const cloudLayer = new ImageryLayer(cloudProvider, {
    alpha: 0.96,
    brightness: 1.12,
    contrast: 1.05,
  })
  layers.add(cloudLayer)

  // Graceful fallback to legacy world.jpg only if primary day texture fails.
  let fallbackLoaded = false
  dayProvider.errorEvent.addEventListener(() => {
    if (fallbackLoaded || viewer.isDestroyed()) return
    fallbackLoaded = true
    const fallback = new SingleTileImageryProvider({ url: assetUrl('/imagery/world.jpg') })
    void fallback.readyPromise.then(() => {
      if (viewer.isDestroyed()) return
      layers.addImageryProvider(fallback, 0)
      if (layers.contains(dayLayer)) layers.remove(dayLayer)
      viewer.scene.requestRender()
    }).catch(() => {})
  })

  return viewer
}
