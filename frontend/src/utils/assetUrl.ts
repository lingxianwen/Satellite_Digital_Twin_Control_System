export const isDemoMode = import.meta.env.VITE_DEMO_MODE === 'true'

/** Resolve a root-relative public asset path against Vite's configured base URL. */
export function assetUrl(path: string): string {
  if (!path || /^(https?:|data:|blob:)/i.test(path)) return path
  const base = import.meta.env.BASE_URL || '/'
  const normalizedBase = base.endsWith('/') ? base : `${base}/`
  const cleanPath = path.startsWith('/') ? path.slice(1) : path
  return `${normalizedBase}${cleanPath}`
}

/** Resolve an app route link so standalone float pages return cleanly in both server and hash-demo modes. */
export function appRouteUrl(path: string): string {
  const clean = path.startsWith('/') ? path : `/${path}`
  return isDemoMode ? `${assetUrl('/')}#${clean}` : clean
}
