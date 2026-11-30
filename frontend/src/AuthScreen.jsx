import { useEffect, useRef, useState } from 'react'
import {
  ArrowLeft,
  ArrowRight,
  Check,
  Eye,
  EyeOff,
  LoaderCircle,
  LockKeyhole,
  Mail,
  ShieldCheck,
  Sparkles,
  UserRound,
} from 'lucide-react'
import Logo from './Logo.jsx'
import PasswordReset from './PasswordReset.jsx'
import { authModeCopy } from './authFlow.js'
import { GOOGLE_CLIENT_ID, renderGoogleButton } from './googleAuth.js'

const HIGHLIGHTS = [
  'One OpenAI-compatible endpoint for every provider',
  'Per-key budgets, quotas, and automatic failover',
  'Request-level cost and latency you can actually read',
]

export default function AuthScreen({
  api,
  onAuthenticated,
  initialMode = 'signin',
  signupOpen = false,
  onBack,
  onModeChange,
}) {
  const [mode, setMode] = useState(initialMode)
  const [notice, setNotice] = useState('')
  const [name, setName] = useState('')
  const [email, setEmail] = useState('')
  const [username, setUsername] = useState('')
  const [password, setPassword] = useState('')
  const [showPassword, setShowPassword] = useState(false)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [googleBusy, setGoogleBusy] = useState(false)
  const googleSlotRef = useRef(null)

  useEffect(() => { setMode(initialMode) }, [initialMode])

  const signingUp = mode === 'signup' && signupOpen
  const copy = authModeCopy(signingUp ? 'signup' : 'signin')

  function switchMode(next) {
    setMode(next)
    setError('')
    setNotice('')
    onModeChange?.(next)
  }

  async function signInWithGoogle(credential) {
    setGoogleBusy(true)
    setError('')
    try {
      const response = await fetch(`${api}/auth/google`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ credential }),
      })
      const data = await response.json().catch(() => ({}))
      if (!response.ok) throw new Error(data.error?.message || 'We could not sign you in with Google. Please try again.')
      onAuthenticated(data)
    } catch (e) {
      setError(e.message || 'We could not sign you in with Google. Please try again.')
    } finally {
      setGoogleBusy(false)
    }
  }

  useEffect(() => {
    const slot = googleSlotRef.current
    if (!slot || !GOOGLE_CLIENT_ID) return
    let cancelled = false
    renderGoogleButton(slot, {
      theme: 'filled_black',
      text: 'continue_with',
      shape: 'pill',
      onCredential: credential => { if (!cancelled) signInWithGoogle(credential) },
      onError: message => { if (!cancelled) setError(message) },
    })
    return () => { cancelled = true; slot.replaceChildren() }
  }, [api, mode])

  async function submit(event) {
    event.preventDefault()
    setBusy(true)
    setError('')
    try {
      const response = await fetch(`${api}/auth/${signingUp ? 'signup' : 'signin'}`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ name, email, username, password }),
      })
      const data = await response.json().catch(() => ({}))
      if (!response.ok) throw new Error(data.error?.message || 'Those details did not work. Please try again.')
      onAuthenticated(data)
    } catch (e) {
      setError(e.message || 'We could not reach Prism. Please try again.')
    } finally {
      setBusy(false)
    }
  }

  return (
    <div className="experience-shell relative flex min-h-screen flex-col overflow-hidden text-slate-200">
      <div className="pointer-events-none absolute inset-0 experience-grid" aria-hidden="true" />
      <div className="auth-side-glow pointer-events-none absolute -left-32 top-1/4 h-96 w-96 rounded-full opacity-70" aria-hidden="true" />
      <div className="auth-side-glow pointer-events-none absolute -right-24 bottom-0 h-80 w-80 rounded-full opacity-60" aria-hidden="true" />

      <div className="relative z-10 flex items-center justify-between px-5 pb-5 pt-9 sm:px-8">
        <button
          type="button"
          onClick={onBack}
          className="inline-flex items-center gap-2 rounded-full border border-white/10 bg-white/[0.03] px-3.5 py-2 text-xs font-medium text-slate-300 transition hover:border-white/20 hover:text-white"
        >
          <ArrowLeft size={14} />
          Back to home
        </button>
        <a href="#top" onClick={e => { e.preventDefault(); onBack?.() }} aria-label="Prism home">
          <Logo size={30} subtitle="AI GATEWAY" />
        </a>
      </div>

      <main className="relative z-10 mx-auto grid w-full max-w-6xl flex-1 grid-cols-1 items-center gap-10 px-5 pb-12 pt-2 sm:px-8 lg:grid-cols-[1fr_0.95fr] lg:gap-16">
        <section className="hidden lg:block">
          <div className="inline-flex items-center gap-2 rounded-full border border-mint/20 bg-mint/[0.06] px-3 py-1.5 font-mono text-[10px] uppercase tracking-[0.18em] text-mint">
            <Sparkles size={12} />
            The AI gateway control plane
          </div>
          <h1 className="mt-6 font-display text-balance text-4xl font-extrabold leading-[1.1] tracking-tight text-white xl:text-5xl">
            Every model.
            <br />
            One calm
            <span className="bg-gradient-to-r from-mint via-sky-300 to-violet-300 bg-clip-text text-transparent"> console.</span>
          </h1>
          <p className="mt-5 max-w-md text-base leading-relaxed text-slate-400">
            Sign in to see your traffic, tune routing, manage keys, and keep spend under control —
            all in one place.
          </p>

          <ul className="mt-8 space-y-3.5">
            {HIGHLIGHTS.map(item => (
              <li key={item} className="flex items-start gap-3 text-sm text-slate-300">
                <span className="mt-0.5 grid h-5 w-5 shrink-0 place-items-center rounded-full border border-mint/25 bg-mint/10 text-mint">
                  <Check size={12} strokeWidth={3} />
                </span>
                {item}
              </li>
            ))}
          </ul>

          <div className="mt-10 grid max-w-md grid-cols-3 gap-3">
            {[
              ['1', 'endpoint'],
              ['4', 'providers'],
              ['100%', 'request log'],
            ].map(([value, label]) => (
              <div key={label} className="rounded-xl border border-white/[0.08] bg-white/[0.025] px-3 py-3">
                <div className="font-display text-lg font-bold text-white">{value}</div>
                <div className="mt-0.5 text-[10px] uppercase tracking-[0.12em] text-slate-500">{label}</div>
              </div>
            ))}
          </div>
        </section>

        <section className="glass-panel mx-auto w-full min-w-0 max-w-[430px] rounded-2xl p-6 sm:p-8">
          <div className="flex items-center justify-between lg:hidden">
            <Logo size={30} subtitle="AI GATEWAY" />
          </div>

          <div className="mt-1 hidden items-center gap-2 font-mono text-[10px] uppercase tracking-[0.18em] text-mint lg:flex">
            <ShieldCheck size={13} />
            Secure workspace access
          </div>

          <h2 className="font-display text-2xl font-bold tracking-tight text-white sm:text-[28px]">
            {mode === 'recovery' ? 'Reset your password.' : copy.title}
          </h2>
          <p className="mt-2 text-sm leading-relaxed text-slate-400">
            {mode === 'recovery'
              ? 'We will help you get back into your workspace safely.'
              : signingUp
                ? 'Set up your Prism workspace and start routing traffic in minutes.'
                : 'Sign in to manage your AI gateway, keys, and usage.'}
          </p>

          {mode === 'recovery' ? (
            <PasswordReset
              api={api}
              basePath="/auth"
              onCancel={message => {
                switchMode('signin')
                setNotice(message || '')
                setPassword('')
              }}
            />
          ) : (
            <>
              {signupOpen && (
                <div className="mt-6 grid grid-cols-2 gap-1 rounded-xl border border-white/[0.08] bg-black/20 p-1">
                  <button
                    type="button"
                    onClick={() => switchMode('signin')}
                    className={`rounded-lg py-2 text-sm font-medium transition ${
                      !signingUp ? 'bg-white/[0.08] text-white shadow-sm' : 'text-slate-400 hover:text-slate-200'
                    }`}
                  >
                    Sign in
                  </button>
                  <button
                    type="button"
                    onClick={() => switchMode('signup')}
                    className={`rounded-lg py-2 text-sm font-medium transition ${
                      signingUp ? 'bg-white/[0.08] text-white shadow-sm' : 'text-slate-400 hover:text-slate-200'
                    }`}
                  >
                    Create account
                  </button>
                </div>
              )}

              <div className="mt-6">
                <div ref={googleSlotRef} className="flex min-h-[44px] justify-center" aria-label="Continue with Google" />
                {googleBusy && (
                  <div className="mt-2 flex items-center justify-center gap-2 text-xs text-slate-400">
                    <LoaderCircle className="spin" size={13} />
                    Signing you in with Google…
                  </div>
                )}
                <div className="mt-5 flex items-center gap-3">
                  <span className="h-px flex-1 bg-white/[0.08]" />
                  <span className="font-mono text-[10px] uppercase tracking-[0.14em] text-slate-500">
                    or use email
                  </span>
                  <span className="h-px flex-1 bg-white/[0.08]" />
                </div>
              </div>

              <form onSubmit={submit} className="mt-5 grid gap-4">
                {signingUp && (
                  <label className="block">
                    <span className="mb-1.5 block font-mono text-[10px] uppercase tracking-[0.14em] text-slate-500">
                      Full name
                    </span>
                    <div className="flex h-11 items-center gap-2.5 rounded-xl border border-white/10 bg-[#0a1220] px-3 text-slate-500 transition focus-within:border-mint/45 focus-within:ring-2 focus-within:ring-mint/10">
                      <UserRound size={15} />
                      <input
                        autoComplete="name"
                        value={name}
                        onChange={e => setName(e.target.value)}
                        placeholder="Your name"
                        required
                        minLength={2}
                        maxLength={100}
                        className="min-w-0 flex-1 bg-transparent text-sm text-white outline-none placeholder:text-slate-600"
                      />
                    </div>
                  </label>
                )}

                {signingUp && (
                  <label className="block">
                    <span className="mb-1.5 block font-mono text-[10px] uppercase tracking-[0.14em] text-slate-500">
                      Username <span className="normal-case text-slate-600">(optional)</span>
                    </span>
                    <div className="flex h-11 items-center gap-2.5 rounded-xl border border-white/10 bg-[#0a1220] px-3 text-slate-500 transition focus-within:border-mint/45 focus-within:ring-2 focus-within:ring-mint/10">
                      <UserRound size={15} />
                      <input
                        autoComplete="username"
                        value={username}
                        onChange={e => setUsername(e.target.value)}
                        placeholder="3-32 letters, numbers, . _ -"
                        maxLength={32}
                        className="min-w-0 flex-1 bg-transparent text-sm text-white outline-none placeholder:text-slate-600"
                      />
                    </div>
                  </label>
                )}

                <label className="block">
                  <span className="mb-1.5 block font-mono text-[10px] uppercase tracking-[0.14em] text-slate-500">
                    {signingUp ? 'Email address' : 'Email or username'}
                  </span>
                  <div className="flex h-11 items-center gap-2.5 rounded-xl border border-white/10 bg-[#0a1220] px-3 text-slate-500 transition focus-within:border-mint/45 focus-within:ring-2 focus-within:ring-mint/10">
                    <Mail size={15} />
                    <input
                      type={signingUp ? 'email' : 'text'}
                      autoComplete={signingUp ? 'email' : 'username'}
                      value={email}
                      onChange={e => setEmail(e.target.value)}
                      placeholder={signingUp ? 'you@company.com' : 'Email or username'}
                      required
                      className="min-w-0 flex-1 bg-transparent text-sm text-white outline-none placeholder:text-slate-600"
                    />
                  </div>
                </label>

                <label className="block">
                  <span className="mb-1.5 block font-mono text-[10px] uppercase tracking-[0.14em] text-slate-500">
                    Password
                  </span>
                  <div className="flex h-11 items-center gap-2.5 rounded-xl border border-white/10 bg-[#0a1220] px-3 text-slate-500 transition focus-within:border-mint/45 focus-within:ring-2 focus-within:ring-mint/10">
                    <LockKeyhole size={15} />
                    <input
                      type={showPassword ? 'text' : 'password'}
                      autoComplete={signingUp ? 'new-password' : 'current-password'}
                      value={password}
                      onChange={e => setPassword(e.target.value)}
                      placeholder={signingUp ? 'At least 8 characters' : 'Enter your password'}
                      required
                      minLength={signingUp ? 8 : 1}
                      maxLength={72}
                      className="min-w-0 flex-1 bg-transparent text-sm text-white outline-none placeholder:text-slate-600"
                    />
                    <button
                      type="button"
                      className="grid place-items-center rounded p-1 text-slate-500 transition hover:text-slate-300"
                      onClick={() => setShowPassword(!showPassword)}
                      aria-label={showPassword ? 'Hide password' : 'Show password'}
                    >
                      {showPassword ? <EyeOff size={15} /> : <Eye size={15} />}
                    </button>
                  </div>
                </label>

                {!signingUp && (
                  <button
                    type="button"
                    className="-mt-1 justify-self-start text-xs font-medium text-mint/90 transition hover:text-mint"
                    onClick={() => { switchMode('recovery'); setNotice('') }}
                  >
                    Forgot your password?
                  </button>
                )}

                {notice && (
                  <div className="rounded-lg border border-mint/25 bg-mint/[0.07] px-3 py-2.5 text-xs leading-relaxed text-mint" role="status">
                    {notice}
                  </div>
                )}
                {error && (
                  <div className="rounded-lg border border-rose-400/25 bg-rose-500/[0.08] px-3 py-2.5 text-xs leading-relaxed text-rose-200" role="alert">
                    {error}
                  </div>
                )}

                <button
                  type="submit"
                  disabled={busy}
                  className="mt-1 inline-flex h-11 items-center justify-center gap-2 rounded-xl bg-gradient-to-r from-mint to-emerald-300 text-sm font-bold text-[#042018] transition hover:brightness-110 disabled:cursor-wait disabled:opacity-70"
                >
                  {busy ? (
                    <><LoaderCircle className="spin" size={16} /> Please wait</>
                  ) : (
                    <>{copy.submit} <ArrowRight size={16} /></>
                  )}
                </button>
              </form>

              {!signupOpen && (
                <div className="mt-5 rounded-xl border border-white/[0.08] bg-white/[0.025] p-3 text-center">
                  <p className="text-xs text-slate-400">
                    Workspace accounts are invite-only.
                  </p>
                  <a
                    href="/chat.html"
                    className="mt-1 inline-flex items-center gap-1.5 text-xs font-semibold text-mint transition hover:text-emerald-200"
                  >
                    Create a free Prism Chat account
                    <ArrowRight size={12} />
                  </a>
                </div>
              )}

              <div className="mt-5 flex items-center justify-center gap-1.5 text-[11px] text-slate-500">
                <LockKeyhole size={12} />
                Encrypted in transit. Sessions expire after 24 hours.
              </div>
            </>
          )}
        </section>
      </main>

      <footer className="relative z-10 flex items-center justify-center gap-2 px-5 pb-6 font-mono text-[10px] uppercase tracking-[0.18em] text-slate-600">
        <span>Prism Gateway</span>
        <span className="h-1 w-1 rounded-full bg-mint/60" />
        <span>BETA</span>
      </footer>
    </div>
  )
}
