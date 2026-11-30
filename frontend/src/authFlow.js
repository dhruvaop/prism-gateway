export const AUTH_VIEW = Object.freeze({ landing: 'landing', auth: 'auth' })

/**
 * Decide what a signed-out visitor should see from the URL alone.
 * Reset links must always reach the recovery form, even though the
 * marketing page is the default entry point.
 */
export function resolveAuthEntry(search = '') {
  const params = new URLSearchParams(search)
  if (params.has('reset')) return { view: AUTH_VIEW.auth, mode: 'recovery' }
  if (params.get('signup') === '1') return { view: AUTH_VIEW.auth, mode: 'signup' }
  if (params.get('signin') === '1') return { view: AUTH_VIEW.auth, mode: 'signin' }
  return { view: AUTH_VIEW.landing, mode: 'signin' }
}

/** Shareable query string for an auth screen. Recovery links keep their token out of this path. */
export function authSearchFor(mode) {
  if (mode === 'signup') return '?signup=1'
  if (mode === 'signin') return '?signin=1'
  return ''
}

/**
 * Where the primary "Get started" CTA should go.
 * Workspace signup is invite/bootstrap-only, so public customers start in Prism Chat.
 */
export function getStartedTarget({ signupOpen = false, chatHref = '/chat.html' } = {}) {
  return signupOpen ? { kind: 'auth', mode: 'signup' } : { kind: 'link', href: chatHref }
}

const COPY = Object.freeze({
  signin: {
    title: 'Welcome back.',
    subtitle: 'Sign in to manage your AI gateway, keys, and usage.',
    submit: 'Sign in to Prism',
    switchPrompt: 'New to Prism?',
    switchAction: 'Create an account',
  },
  signup: {
    title: 'Create your workspace.',
    subtitle: 'Set up your Prism account and start routing AI traffic in minutes.',
    submit: 'Create my account',
    switchPrompt: 'Already have an account?',
    switchAction: 'Sign in',
  },
  recovery: {
    title: 'Reset your password.',
    subtitle: 'We will help you get back into your workspace safely.',
    submit: 'Continue',
    switchPrompt: 'Remembered your password?',
    switchAction: 'Back to sign in',
  },
})

export function authModeCopy(mode = 'signin') {
  return COPY[mode] || COPY.signin
}
