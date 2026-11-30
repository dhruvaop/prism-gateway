// Google OAuth client IDs are public by design. Keep a production-safe fallback so a
// deploy without build-time env still shows a working sign-in button instead of setup copy.
const PUBLIC_GOOGLE_CLIENT_ID = '273041374717-8di3nshunls1p1dijsdsvtkv47ullgek.apps.googleusercontent.com'
const GOOGLE_CLIENT_ID = import.meta.env.VITE_GOOGLE_CLIENT_ID || PUBLIC_GOOGLE_CLIENT_ID
const GSI_SCRIPT = 'https://accounts.google.com/gsi/client'
let gsiPromise

export { GOOGLE_CLIENT_ID }
export const googleAuthConfigured = Boolean(GOOGLE_CLIENT_ID)

export function loadGoogleIdentityServices() {
  if (typeof window === 'undefined' || typeof document === 'undefined') {
    return Promise.reject(new Error('Google sign-in is only available in the browser.'))
  }
  if (window.google?.accounts?.id) return Promise.resolve(window.google)
  if (gsiPromise) return gsiPromise

  gsiPromise = new Promise((resolve, reject) => {
    const fail = () => {
      gsiPromise = null
      reject(new Error('Google sign-in could not load. Check your connection and try again.'))
    }
    const ready = () => window.google?.accounts?.id ? resolve(window.google) : fail()
    const existing = document.querySelector('script[data-prism-google-gsi="true"]')
    if (existing) {
      existing.addEventListener('load', ready, { once: true })
      existing.addEventListener('error', fail, { once: true })
      return
    }
    const script = document.createElement('script')
    script.src = GSI_SCRIPT
    script.async = true
    script.defer = true
    script.dataset.prismGoogleGsi = 'true'
    script.addEventListener('load', ready, { once: true })
    script.addEventListener('error', fail, { once: true })
    document.head.appendChild(script)
  })

  return gsiPromise
}

function configureGoogleIdentity(onCredential, onError) {
  window.google.accounts.id.initialize({
    client_id: GOOGLE_CLIENT_ID,
    callback: response => {
      if (response?.credential) onCredential?.(response.credential)
      else onError?.('Google did not return an ID token. Please try again.')
    },
    auto_select: false,
    cancel_on_tap_outside: true,
    ux_mode: 'popup',
  })
}

export async function renderGoogleButton(element, options = {}) {
  const { onCredential, onError, width, theme = 'outline', size = 'large', text = 'continue_with', shape = 'rectangular', logo_alignment = 'left' } = options
  if (!element) return false
  if (!GOOGLE_CLIENT_ID) {
    onError?.('Google sign-in is unavailable right now. Please use your email and password.')
    return false
  }

  try {
    await loadGoogleIdentityServices()
    if (!element.isConnected) return false
    configureGoogleIdentity(onCredential, onError)
    element.replaceChildren()
    window.google.accounts.id.renderButton(element, {
      type: 'standard',
      theme,
      size,
      text,
      shape,
      logo_alignment,
      width: Math.round(width || element.clientWidth || 320),
    })
    return true
  } catch (error) {
    onError?.(error.message || 'Google sign-in could not start.')
    return false
  }
}

export async function promptGoogleOneTap(options = {}) {
  const { onCredential, onError } = options
  if (!GOOGLE_CLIENT_ID) {
    onError?.('Google sign-in is unavailable right now. Please use your email and password.')
    return false
  }

  try {
    await loadGoogleIdentityServices()
    configureGoogleIdentity(onCredential, onError)
    window.google.accounts.id.prompt(notification => {
      if (notification?.isNotDisplayed?.() || notification?.isSkippedMoment?.()) {
        onError?.('Google One Tap is unavailable right now. Use the Google button or email sign-in.')
      }
    })
    return true
  } catch (error) {
    onError?.(error.message || 'Google One Tap could not start.')
    return false
  }
}
