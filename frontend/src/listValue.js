/**
 * Normalise the list-shaped fields the API returns.
 *
 * Some endpoints (password login, /app/me) return JSON-encoded strings while
 * others (Google sign-in) return real arrays. Screens must accept both without
 * throwing, otherwise a valid sign-in can blank the whole app.
 */
export function toStringList(value) {
  if (Array.isArray(value)) return value.filter(item => typeof item === 'string')
  if (typeof value !== 'string') return []
  const text = value.trim()
  if (!text) return []
  try {
    const parsed = JSON.parse(text)
    return Array.isArray(parsed) ? parsed.filter(item => typeof item === 'string') : []
  } catch {
    return []
  }
}
