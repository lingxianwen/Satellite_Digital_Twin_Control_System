import * as Cesium from 'cesium'
import type { ThrusterState } from './digitalTwinBus'

/**
 * Real-Time Cesium Propulsion & Internal Ignition Particle + Optical Flare VFX System.
 * Synchronizes high-velocity luminous exhaust particle streams, incandescent combustion sparks,
 * and glowing optical nozzle/chamber flare billboards directly to each preset satellite's
 * exact glTF nozzle coordinates, scale, and live attitude quaternion.
 */

interface NozzleSpec {
  pos: [number, number, number]
  dir: [number, number, number]
}

interface SatelliteNozzleLayout {
  main: NozzleSpec
  chamber: [number, number, number]
  scale: number
  rcs: {
    yawPos: [NozzleSpec, NozzleSpec]
    yawNeg: [NozzleSpec, NozzleSpec]
    pitchPos: [NozzleSpec, NozzleSpec]
    pitchNeg: [NozzleSpec, NozzleSpec]
  }
}

function makeLayout(aftZ: number, chZ: number, rx: number, ry: number, rz: number, scale: number): SatelliteNozzleLayout {
  return {
    main: { pos: [0, 0, aftZ], dir: [0, 0, -1] },
    chamber: [0, 0, chZ],
    scale,
    rcs: {
      yawPos: [
        { pos: [-rx - 0.05 * scale, 0, -rz], dir: [-1, 0, -0.14] },
        { pos: [rx + 0.05 * scale, 0, rz], dir: [1, 0, 0.14] },
      ],
      yawNeg: [
        { pos: [rx + 0.05 * scale, 0, -rz], dir: [1, 0, -0.14] },
        { pos: [-rx - 0.05 * scale, 0, rz], dir: [-1, 0, 0.14] },
      ],
      pitchPos: [
        { pos: [0, ry + 0.05 * scale, rz], dir: [0, 1, 0.14] },
        { pos: [0, -ry - 0.05 * scale, -rz], dir: [0, -1, -0.14] },
      ],
      pitchNeg: [
        { pos: [0, -ry - 0.05 * scale, rz], dir: [0, -1, 0.14] },
        { pos: [0, ry + 0.05 * scale, -rz], dir: [0, 1, -0.14] },
      ],
    },
  }
}

const NOZZLE_LAYOUTS: Record<string, SatelliteNozzleLayout> = {
  'earth-observation.glb': makeLayout(-0.96, -0.62, 0.66, 0.60, 0.56, 1.0),
  'communications.glb': makeLayout(-1.16, -0.72, 0.63, 0.71, 0.64, 1.15),
  'cubesat.glb': makeLayout(-0.42, -0.34, 0.40, 0.58, 0.36, 0.65),
  'orbital-servicer.glb': makeLayout(-0.96, -0.52, 0.72, 0.72, 0.48, 1.12),
}

// Cesium 1.95 Model axis conversion: computedModelMatrix = entityMatrix * Y_UP_TO_Z_UP * Z_UP_TO_X_UP
// Maps glTF (x, y, z) -> Cesium model-local (z, x, y).
const GLTF_TO_CESIUM = Cesium.Matrix4.multiply(
  Cesium.Axis.Y_UP_TO_Z_UP,
  Cesium.Axis.Z_UP_TO_X_UP,
  new Cesium.Matrix4(),
)

let cachedSprites: { plasma: string; spark: string; flareWarm: string; flareCyan: string } | null = null

function createSprites() {
  if (cachedSprites) return cachedSprites

  const makeCanvas = (size: number, draw: (ctx: CanvasRenderingContext2D, s: number) => void) => {
    const c = document.createElement('canvas')
    c.width = size
    c.height = size
    const ctx = c.getContext('2d')!
    draw(ctx, size)
    return c.toDataURL('image/png')
  }

  // 1) Pure-white soft volumetric Gaussian plasma puff (lets ParticleSystem startColor->endColor shine with 100% saturation!)
  const plasma = makeCanvas(96, (ctx, s) => {
    const h = s / 2
    const g = ctx.createRadialGradient(h, h, 0, h, h, h)
    g.addColorStop(0.0, 'rgba(255, 255, 255, 0.98)')
    g.addColorStop(0.22, 'rgba(255, 255, 255, 0.74)')
    g.addColorStop(0.52, 'rgba(255, 255, 255, 0.28)')
    g.addColorStop(0.80, 'rgba(255, 255, 255, 0.07)')
    g.addColorStop(1.0, 'rgba(255, 255, 255, 0.0)')
    ctx.fillStyle = g
    ctx.fillRect(0, 0, s, s)
  })

  // 2) Pure-white pinpoint incandescent ember / spark
  const spark = makeCanvas(48, (ctx, s) => {
    const h = s / 2
    const g = ctx.createRadialGradient(h, h, 0, h, h, h)
    g.addColorStop(0.0, 'rgba(255, 255, 255, 1.0)')
    g.addColorStop(0.26, 'rgba(255, 255, 255, 0.88)')
    g.addColorStop(0.60, 'rgba(255, 255, 255, 0.24)')
    g.addColorStop(1.0, 'rgba(255, 255, 255, 0.0)')
    ctx.fillStyle = g
    ctx.fillRect(0, 0, s, s)
  })

  // 3) Warm optical ignition flare with subtle 4-point aerospace star diffraction spikes
  const flareWarm = makeCanvas(160, (ctx, s) => {
    const h = s / 2
    const g = ctx.createRadialGradient(h, h, 0, h, h, h)
    g.addColorStop(0.0, 'rgba(255, 254, 242, 0.96)')
    g.addColorStop(0.14, 'rgba(255, 212, 122, 0.72)')
    g.addColorStop(0.38, 'rgba(255, 118, 32, 0.28)')
    g.addColorStop(0.72, 'rgba(255, 72, 18, 0.07)')
    g.addColorStop(1.0, 'rgba(255, 60, 0, 0.0)')
    ctx.fillStyle = g
    ctx.fillRect(0, 0, s, s)

    // Subtle horizontal & vertical diffraction flare streaks
    ctx.save()
    ctx.translate(h, h)
    for (const [rx, ry, a] of [[h * 0.92, 3.2, 0.52], [3.2, h * 0.72, 0.38]] as const) {
      const sg = ctx.createRadialGradient(0, 0, 0, 0, 0, Math.max(rx, ry))
      sg.addColorStop(0, `rgba(255, 248, 220, ${a})`)
      sg.addColorStop(0.5, `rgba(255, 168, 70, ${a * 0.35})`)
      sg.addColorStop(1, 'rgba(255, 120, 30, 0)')
      ctx.fillStyle = sg
      ctx.beginPath()
      ctx.ellipse(0, 0, rx, ry, 0, 0, Math.PI * 2)
      ctx.fill()
    }
    ctx.restore()
  })

  // 4) Ice-cyan vacuum RCS nozzle flash halo
  const flareCyan = makeCanvas(112, (ctx, s) => {
    const h = s / 2
    const g = ctx.createRadialGradient(h, h, 0, h, h, h)
    g.addColorStop(0.0, 'rgba(248, 254, 255, 0.96)')
    g.addColorStop(0.22, 'rgba(170, 234, 255, 0.68)')
    g.addColorStop(0.54, 'rgba(64, 184, 255, 0.22)')
    g.addColorStop(1.0, 'rgba(40, 140, 255, 0.0)')
    ctx.fillStyle = g
    ctx.fillRect(0, 0, s, s)
  })

  cachedSprites = { plasma, spark, flareWarm, flareCyan }
  return cachedSprites
}

/** Build an emitterModelMatrix in glTF space whose origin is `pos` and whose local +Z points along `dir`. */
function gltfEmitterMatrix(pos: [number, number, number], dir: [number, number, number]): Cesium.Matrix4 {
  const zAxis = Cesium.Cartesian3.normalize(new Cesium.Cartesian3(dir[0], dir[1], dir[2]), new Cesium.Cartesian3())
  const ref = Math.abs(zAxis.z) < 0.9 ? Cesium.Cartesian3.UNIT_Z : Cesium.Cartesian3.UNIT_X
  const xAxis = Cesium.Cartesian3.normalize(Cesium.Cartesian3.cross(ref, zAxis, new Cesium.Cartesian3()), new Cesium.Cartesian3())
  const yAxis = Cesium.Cartesian3.cross(zAxis, xAxis, new Cesium.Cartesian3())
  const rot = new Cesium.Matrix3(
    xAxis.x, yAxis.x, zAxis.x,
    xAxis.y, yAxis.y, zAxis.y,
    xAxis.z, yAxis.z, zAxis.z,
  )
  return Cesium.Matrix4.fromRotationTranslation(rot, new Cesium.Cartesian3(pos[0], pos[1], pos[2]))
}

export class ThrusterVfxController {
  private viewer: Cesium.Viewer
  private billboards: Cesium.BillboardCollection
  private mainPlasma: Cesium.ParticleSystem
  private mainSparks: Cesium.ParticleSystem
  private rcsSystems: Record<'yawPos' | 'yawNeg' | 'pitchPos' | 'pitchNeg', [Cesium.ParticleSystem, Cesium.ParticleSystem]>
  private mainFlare: Cesium.Billboard
  private chamberFlare: Cesium.Billboard
  private rcsFlares: Record<'yawPos' | 'yawNeg' | 'pitchPos' | 'pitchNeg', [Cesium.Billboard, Cesium.Billboard]>
  private layout: SatelliteNozzleLayout
  private gltfToWorld = new Cesium.Matrix4()
  private scratchPos = new Cesium.Cartesian3()
  private destroyed = false

  constructor(viewer: Cesium.Viewer, modelFile: string) {
    this.viewer = viewer
    this.layout = NOZZLE_LAYOUTS[modelFile] ?? NOZZLE_LAYOUTS['earth-observation.glb']!
    const sprites = createSprites()

    // 1) Main engine plasma exhaust stream (keep show=true & control via emissionRate so particles dissipate smoothly in vacuum!)
    this.mainPlasma = viewer.scene.primitives.add(new Cesium.ParticleSystem({
      image: sprites.plasma,
      startColor: Cesium.Color.fromCssColorString('#fff7d6').withAlpha(0.92),
      endColor: Cesium.Color.fromCssColorString('#ff4d00').withAlpha(0.0),
      startScale: 0.55,
      endScale: 2.45,
      minimumParticleLife: 0.24,
      maximumParticleLife: 0.50,
      minimumSpeed: 2.8,
      maximumSpeed: 5.0,
      imageSize: new Cesium.Cartesian2(0.46, 0.46),
      sizeInMeters: true,
      emissionRate: 0,
      emitter: new Cesium.ConeEmitter(Cesium.Math.toRadians(14)),
      modelMatrix: Cesium.Matrix4.IDENTITY,
      emitterModelMatrix: Cesium.Matrix4.IDENTITY,
      show: true,
    }))

    // 2) High-velocity incandescent combustion sparks shooting from main nozzle
    this.mainSparks = viewer.scene.primitives.add(new Cesium.ParticleSystem({
      image: sprites.spark,
      startColor: Cesium.Color.fromCssColorString('#fffde7').withAlpha(1.0),
      endColor: Cesium.Color.fromCssColorString('#ff6b00').withAlpha(0.0),
      startScale: 0.42,
      endScale: 0.08,
      minimumParticleLife: 0.18,
      maximumParticleLife: 0.42,
      minimumSpeed: 4.8,
      maximumSpeed: 8.2,
      imageSize: new Cesium.Cartesian2(0.18, 0.18),
      sizeInMeters: true,
      emissionRate: 0,
      emitter: new Cesium.ConeEmitter(Cesium.Math.toRadians(18)),
      modelMatrix: Cesium.Matrix4.IDENTITY,
      emitterModelMatrix: Cesium.Matrix4.IDENTITY,
      show: true,
    }))

    // 3) 8 RCS vacuum gas particle jets (4 opposing torque couples)
    const makeRcsPair = (): [Cesium.ParticleSystem, Cesium.ParticleSystem] => [0, 1].map(() =>
      viewer.scene.primitives.add(new Cesium.ParticleSystem({
        image: sprites.plasma,
        startColor: Cesium.Color.fromCssColorString('#e8fbff').withAlpha(0.86),
        endColor: Cesium.Color.fromCssColorString('#38bdf8').withAlpha(0.0),
        startScale: 0.25,
        endScale: 1.45,
        minimumParticleLife: 0.16,
        maximumParticleLife: 0.34,
        minimumSpeed: 2.0,
        maximumSpeed: 3.6,
        imageSize: new Cesium.Cartesian2(0.24, 0.24),
        sizeInMeters: true,
        emissionRate: 0,
        emitter: new Cesium.ConeEmitter(Cesium.Math.toRadians(18)),
        modelMatrix: Cesium.Matrix4.IDENTITY,
        emitterModelMatrix: Cesium.Matrix4.IDENTITY,
        show: true,
      })),
    ) as [Cesium.ParticleSystem, Cesium.ParticleSystem]

    this.rcsSystems = {
      yawPos: makeRcsPair(),
      yawNeg: makeRcsPair(),
      pitchPos: makeRcsPair(),
      pitchNeg: makeRcsPair(),
    }

    // 4) Soft optical glow flare billboards (nozzle exit + internal combustion chamber + active RCS mouths)
    this.billboards = viewer.scene.primitives.add(new Cesium.BillboardCollection({ scene: viewer.scene }))
    this.mainFlare = this.billboards.add({
      show: false,
      image: sprites.flareWarm,
      width: 0.95,
      height: 0.95,
      sizeInMeters: true,
      disableDepthTestDistance: 0,
    })
    this.chamberFlare = this.billboards.add({
      show: false,
      image: sprites.flareWarm,
      width: 0.72,
      height: 0.72,
      sizeInMeters: true,
      disableDepthTestDistance: 0,
    })
    const makeRcsFlarePair = (): [Cesium.Billboard, Cesium.Billboard] => [0, 1].map(() =>
      this.billboards.add({
        show: false,
        image: sprites.flareCyan,
        width: 0.38,
        height: 0.38,
        sizeInMeters: true,
      }),
    ) as [Cesium.Billboard, Cesium.Billboard]

    this.rcsFlares = {
      yawPos: makeRcsFlarePair(),
      yawNeg: makeRcsFlarePair(),
      pitchPos: makeRcsFlarePair(),
      pitchNeg: makeRcsFlarePair(),
    }

    this.applyLayoutEmitters()
  }

  setModelFile(modelFile: string) {
    this.layout = NOZZLE_LAYOUTS[modelFile] ?? NOZZLE_LAYOUTS['earth-observation.glb']!
    this.applyLayoutEmitters()
  }

  private applyLayoutEmitters() {
    const s = this.layout.scale
    const mainEmit = gltfEmitterMatrix(this.layout.main.pos, this.layout.main.dir)
    this.mainPlasma.emitterModelMatrix = mainEmit
    this.mainSparks.emitterModelMatrix = mainEmit
    this.mainPlasma.minimumImageSize = new Cesium.Cartesian2(0.32 * s, 0.32 * s)
    this.mainPlasma.maximumImageSize = new Cesium.Cartesian2(0.54 * s, 0.54 * s)
    this.mainSparks.minimumImageSize = new Cesium.Cartesian2(0.11 * s, 0.11 * s)
    this.mainSparks.maximumImageSize = new Cesium.Cartesian2(0.20 * s, 0.20 * s)

    for (const key of ['yawPos', 'yawNeg', 'pitchPos', 'pitchNeg'] as const) {
      for (let i = 0; i < 2; i++) {
        const spec = this.layout.rcs[key][i]!
        const sys = this.rcsSystems[key][i]!
        sys.emitterModelMatrix = gltfEmitterMatrix(spec.pos, spec.dir)
        sys.minimumImageSize = new Cesium.Cartesian2(0.18 * s, 0.18 * s)
        sys.maximumImageSize = new Cesium.Cartesian2(0.30 * s, 0.30 * s)
      }
    }
  }

  update(
    center: Cesium.Cartesian3,
    orientation: Cesium.Quaternion,
    modelScale: number,
    thrusters: ThrusterState,
    cutaway: boolean,
    phase: number,
    throttles?: Record<'main' | 'yawPos' | 'yawNeg' | 'pitchPos' | 'pitchNeg', number>,
  ) {
    if (this.destroyed) return

    const scaleVec = new Cesium.Cartesian3(modelScale, modelScale, modelScale)
    const entityMat = Cesium.Matrix4.fromTranslationQuaternionRotationScale(center, orientation, scaleVec, new Cesium.Matrix4())
    Cesium.Matrix4.multiply(entityMat, GLTF_TO_CESIUM, this.gltfToWorld)

    const mPow = throttles ? throttles.main : (thrusters.main ? 1 : 0)
    const maxRcs = throttles
      ? Math.max(throttles.yawPos, throttles.yawNeg, throttles.pitchPos, throttles.pitchNeg)
      : (thrusters.yawPos || thrusters.yawNeg || thrusters.pitchPos || thrusters.pitchNeg ? 1 : 0)
    const anyPow = Math.max(mPow, maxRcs)
    const s = this.layout.scale * modelScale

    // Update main engine particles (emissionRate scales smoothly; existing particles dissipate naturally!)
    this.mainPlasma.modelMatrix = this.gltfToWorld
    this.mainSparks.modelMatrix = this.gltfToWorld
    this.mainPlasma.emissionRate = mPow > 0.08 ? Math.round(115 * mPow) : 0
    this.mainSparks.emissionRate = mPow > 0.12 ? Math.round(58 * mPow) : 0

    const flickerMain = 0.88 + 0.18 * Math.sin(phase * 31) + 0.08 * Math.cos(phase * 47)
    this.mainFlare.show = mPow > 0.04
    if (mPow > 0.04) {
      const p = this.layout.main.pos
      this.mainFlare.position = Cesium.Matrix4.multiplyByPoint(
        this.gltfToWorld,
        new Cesium.Cartesian3(p[0], p[1], p[2] - 0.04),
        this.scratchPos,
      ).clone()
      this.mainFlare.width = 1.15 * s * flickerMain * (0.45 + 0.65 * mPow)
      this.mainFlare.height = 1.15 * s * flickerMain * (0.45 + 0.65 * mPow)
      this.mainFlare.color = Cesium.Color.WHITE.withAlpha(Math.min(0.96, 0.96 * mPow))
    }

    // Internal combustion chamber flare (visible inside cutaway whenever ANY thruster ignites!)
    this.chamberFlare.show = anyPow > 0.04 && cutaway
    if (anyPow > 0.04 && cutaway) {
      const c = this.layout.chamber
      const chFlicker = 0.86 + 0.20 * Math.sin(phase * 25 + 0.6)
      const chSize = (mPow > 0.1 ? 0.94 : 0.60) * s * chFlicker * (0.4 + 0.65 * anyPow)
      this.chamberFlare.position = Cesium.Matrix4.multiplyByPoint(
        this.gltfToWorld,
        new Cesium.Cartesian3(c[0], c[1], c[2]),
        this.scratchPos,
      ).clone()
      this.chamberFlare.width = chSize
      this.chamberFlare.height = chSize
      this.chamberFlare.color = Cesium.Color.fromCssColorString('#ffe7b8').withAlpha(Math.min(0.95, (mPow > 0.1 ? 0.95 : 0.78) * anyPow))
    }

    // Update 4 opposing RCS particle pairs & cyan nozzle mouth flashes
    const rcsFlicker = 0.84 + 0.22 * Math.sin(phase * 37)
    for (const key of ['yawPos', 'yawNeg', 'pitchPos', 'pitchNeg'] as const) {
      const pow = throttles ? throttles[key] : (thrusters[key] ? 1 : 0)
      for (let i = 0; i < 2; i++) {
        const sys = this.rcsSystems[key][i]!
        sys.modelMatrix = this.gltfToWorld
        sys.emissionRate = pow > 0.08 ? Math.round(50 * pow) : 0

        const flare = this.rcsFlares[key][i]!
        flare.show = pow > 0.05
        if (pow > 0.05) {
          const p = this.layout.rcs[key][i]!.pos
          flare.position = Cesium.Matrix4.multiplyByPoint(
            this.gltfToWorld,
            new Cesium.Cartesian3(p[0], p[1], p[2]),
            this.scratchPos,
          ).clone()
          flare.width = 0.40 * s * rcsFlicker * (0.45 + 0.60 * pow)
          flare.height = 0.40 * s * rcsFlicker * (0.45 + 0.60 * pow)
          flare.color = Cesium.Color.WHITE.withAlpha(Math.min(0.92, 0.92 * pow))
        }
      }
    }
  }

  destroy() {
    if (this.destroyed) return
    this.destroyed = true
    const prims = this.viewer.scene.primitives
    if (!prims.isDestroyed()) {
      prims.remove(this.mainPlasma)
      prims.remove(this.mainSparks)
      for (const key of ['yawPos', 'yawNeg', 'pitchPos', 'pitchNeg'] as const) {
        prims.remove(this.rcsSystems[key][0])
        prims.remove(this.rcsSystems[key][1])
      }
      prims.remove(this.billboards)
    }
  }
}
