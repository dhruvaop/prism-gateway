import {
  Activity,
  ArrowRight,
  ArrowUpRight,
  Check,
  CreditCard,
  Database,
  Gauge,
  KeyRound,
  LockKeyhole,
  ShieldCheck,
  Sparkles,
  TerminalSquare,
  WandSparkles,
  Zap,
} from 'lucide-react'
import Logo from './Logo.jsx'
import {
  HOW_IT_WORKS,
  LANDING_ASSURANCES,
  LANDING_FEATURES,
  LANDING_NAV,
  LANDING_PROVIDERS,
  PRICING_PLANS,
  WHAT_CARDS,
} from './landingContent.js'

const WHAT_ICONS = { route: WandSparkles, save: Database, observe: Activity }
const FEATURE_ICONS = {
  routing: WandSparkles,
  failover: ShieldCheck,
  cache: Database,
  budgets: CreditCard,
  observability: Activity,
  billing: Zap,
}

function NavLink({ item }) {
  return (
    <a
      href={item.href}
      className="rounded-full px-3 py-2 text-sm text-slate-400 transition hover:bg-white/5 hover:text-white"
    >
      {item.label}
    </a>
  )
}

export default function LandingPage({ signupOpen = false, onSignIn, onCreateAccount, onGetStarted }) {
  return (
    <div className="experience-shell relative min-h-screen overflow-x-hidden text-slate-200">
      <div className="pointer-events-none absolute inset-0 experience-grid" aria-hidden="true" />

      <header
        className="sticky top-[var(--beta-banner-height)] z-40 border-b border-white/5 bg-[#090d18]/80 backdrop-blur-xl"
      >
        <div className="mx-auto flex h-16 w-full max-w-7xl items-center justify-between gap-4 px-5 sm:px-8">
          <a href="#top" className="shrink-0" aria-label="Prism home">
            <Logo size={32} subtitle="AI GATEWAY" />
          </a>

          <nav className="hidden items-center gap-1 md:flex" aria-label="Product">
            {LANDING_NAV.map(item => <NavLink key={item.href} item={item} />)}
          </nav>

          <div className="flex items-center gap-2">
            <button
              type="button"
              onClick={onSignIn}
              className="hidden rounded-full px-4 py-2 text-sm font-medium text-slate-300 transition hover:text-white sm:block"
            >
              Sign in
            </button>
            <button
              type="button"
              onClick={onGetStarted}
              className="group inline-flex items-center gap-1.5 rounded-full bg-mint px-4 py-2 text-sm font-semibold text-[#052018] shadow-[0_10px_30px_-10px_rgba(95,224,176,0.7)] transition hover:brightness-110"
            >
              Get started
              <ArrowRight size={15} className="transition group-hover:translate-x-0.5" />
            </button>
          </div>
        </div>
      </header>

      <main id="top">
        {/* Hero */}
        <section className="relative mx-auto w-full max-w-7xl px-5 pb-16 pt-14 sm:px-8 sm:pt-20 lg:pb-24">
          <div className="grid grid-cols-1 items-center gap-12 lg:grid-cols-[1.05fr_0.95fr] lg:gap-10">
            <div className="min-w-0">
              <div className="inline-flex items-center gap-2 rounded-full border border-white/10 bg-white/[0.04] px-3 py-1.5 text-[11px] font-medium tracking-wide text-slate-300">
                <span className="relative flex h-1.5 w-1.5">
                  <span className="absolute inline-flex h-full w-full animate-ping rounded-full bg-mint opacity-70" />
                  <span className="relative inline-flex h-1.5 w-1.5 rounded-full bg-mint" />
                </span>
                Live in BETA
                <span className="text-slate-600">/</span>
                <span className="text-slate-400">OpenAI-compatible</span>
              </div>

              <h1 className="mt-6 text-balance font-display text-4xl font-extrabold leading-[1.06] tracking-tight text-white sm:text-5xl lg:text-6xl">
                One endpoint.
                <br />
                Every model.
                <span className="bg-gradient-to-r from-mint via-sky-300 to-violet-300 bg-clip-text text-transparent">
                  {' '}Less spend.
                </span>
              </h1>

              <p className="mt-6 max-w-xl text-pretty text-base leading-relaxed text-slate-400 sm:text-lg">
                Prism is the control plane for your AI traffic. Point your app at a single
                OpenAI-compatible endpoint and Prism routes each request to the right model,
                caches what it can, and meters every rupee — so you ship faster and pay less.
              </p>

              <div className="mt-8 flex flex-col gap-3 sm:flex-row sm:items-center">
                <button
                  type="button"
                  onClick={onGetStarted}
                  className="group inline-flex h-12 items-center justify-center gap-2 rounded-xl bg-gradient-to-r from-mint to-emerald-300 px-6 text-sm font-bold text-[#042018] shadow-[0_18px_40px_-16px_rgba(95,224,176,0.8)] transition hover:brightness-110"
                >
                  Get started free
                  <ArrowRight size={17} className="transition group-hover:translate-x-0.5" />
                </button>
                <button
                  type="button"
                  onClick={onSignIn}
                  className="inline-flex h-12 items-center justify-center gap-2 rounded-xl border border-white/[0.12] bg-white/[0.03] px-6 text-sm font-semibold text-slate-200 transition hover:border-white/25 hover:bg-white/[0.06]"
                >
                  <LockKeyhole size={16} />
                  Sign in to console
                </button>
              </div>

              <p className="mt-3 text-xs text-slate-500">
                {signupOpen
                  ? 'Create a workspace account in under a minute. No card required.'
                  : 'Start free in Prism Chat. No card required.'}
              </p>

              <ul className="mt-8 flex flex-wrap gap-x-6 gap-y-3">
                {LANDING_ASSURANCES.map(item => (
                  <li key={item} className="flex items-center gap-2 text-sm text-slate-400">
                    <span className="grid h-5 w-5 place-items-center rounded-full border border-mint/25 bg-mint/10 text-mint">
                      <Check size={12} strokeWidth={3} />
                    </span>
                    {item}
                  </li>
                ))}
              </ul>
            </div>

            {/* Product visual */}
            <div className="relative min-w-0">
              <div
                className="pointer-events-none absolute -inset-8 rounded-[2rem] bg-[radial-gradient(ellipse_at_top_right,rgba(94,234,212,0.18),transparent_60%)] blur-2xl"
                aria-hidden="true"
              />
              <div className="hero-card relative overflow-hidden rounded-2xl border border-white/10 shadow-[0_40px_120px_-40px_rgba(0,0,0,0.9)]">
                <div className="hero-card-grid absolute inset-0 opacity-60" aria-hidden="true" />
                <div className="relative">
                  <div className="flex items-center justify-between gap-3 border-b border-white/[0.07] px-4 py-3">
                    <div className="flex items-center gap-1.5" aria-hidden="true">
                      <span className="h-2.5 w-2.5 rounded-full bg-rose-400/70" />
                      <span className="h-2.5 w-2.5 rounded-full bg-amber-300/70" />
                      <span className="h-2.5 w-2.5 rounded-full bg-mint/70" />
                    </div>
                    <span className="truncate font-mono text-[10px] tracking-[0.16em] text-slate-500">
                      POST /v1/chat/completions
                    </span>
                    <span className="rounded-full border border-mint/25 bg-mint/10 px-2 py-0.5 font-mono text-[10px] text-mint">
                      200
                    </span>
                  </div>

                  <pre className="code-scroll overflow-x-auto px-4 py-4 font-mono text-[11.5px] leading-relaxed text-slate-300">
                    <code>{`{
  "model": "auto",
  "messages": [
    { "role": "user",
      "content": "Refactor this checkout flow" }
  ]
}`}</code>
                  </pre>

                  <div className="grid grid-cols-2 gap-px border-t border-white/[0.07] bg-white/[0.04] sm:grid-cols-4">
                    {[
                      ['task', 'code'],
                      ['route', 'smart'],
                      ['cache', 'miss'],
                      ['latency', '812 ms'],
                    ].map(([label, value]) => (
                      <div key={label} className="bg-[#0b1220] px-4 py-3">
                        <div className="font-mono text-[9px] uppercase tracking-[0.18em] text-slate-500">{label}</div>
                        <div className="mt-1 font-mono text-xs font-medium text-mint">{value}</div>
                      </div>
                    ))}
                  </div>

                  <div className="flex items-center justify-between gap-3 border-t border-white/[0.07] px-4 py-3">
                    <span className="flex items-center gap-2 text-xs text-slate-500">
                      <ShieldCheck size={14} className="text-sky-300" />
                      Budget guardrails active
                    </span>
                    <span className="font-mono text-[11px] text-slate-400">
                      cost <b className="text-slate-200">₹0.14</b>
                    </span>
                  </div>
                </div>
              </div>

              <div className="float-slow absolute -bottom-7 -left-3 w-44 rounded-xl border border-white/10 bg-[#0c1421]/95 p-3 shadow-2xl backdrop-blur sm:-left-8">
                <div className="flex items-center gap-2 text-[10px] uppercase tracking-[0.16em] text-slate-500">
                  <Database size={12} className="text-violet-300" />
                  Cache hit rate
                </div>
                <div className="mt-1 font-display text-xl font-bold text-white">38.4%</div>
                <div className="mt-2 h-1 overflow-hidden rounded-full bg-white/10">
                  <div className="h-full w-[38%] rounded-full bg-gradient-to-r from-violet-400 to-mint" />
                </div>
              </div>

              <div className="float-slower absolute -right-2 top-8 hidden w-40 rounded-xl border border-white/10 bg-[#0c1421]/95 p-3 shadow-2xl backdrop-blur sm:block">
                <div className="flex items-center gap-2 text-[10px] uppercase tracking-[0.16em] text-slate-500">
                  <ShieldCheck size={12} className="text-mint" />
                  Providers
                </div>
                <div className="mt-1.5 flex items-center gap-2 text-xs font-medium text-slate-200">
                  <span className="h-1.5 w-1.5 rounded-full bg-mint" />
                  4 healthy
                </div>
                <div className="mt-1 text-[10px] text-slate-500">auto failover on</div>
              </div>
            </div>
          </div>
        </section>

        {/* Provider strip */}
        <section className="border-y border-white/5 bg-white/[0.015]">
          <div className="mx-auto flex w-full max-w-7xl flex-wrap items-center justify-center gap-x-8 gap-y-3 px-5 py-5 sm:px-8">
            <span className="font-mono text-[10px] uppercase tracking-[0.22em] text-slate-600">
              Works with
            </span>
            {LANDING_PROVIDERS.map(name => (
              <span key={name} className="text-sm font-medium text-slate-500">
                {name}
              </span>
            ))}
          </div>
        </section>

        {/* What is Prism */}
        <section id="what" className="mx-auto w-full max-w-7xl px-5 py-20 sm:px-8">
          <div className="max-w-2xl">
            <p className="font-mono text-[11px] uppercase tracking-[0.22em] text-mint">What is Prism</p>
            <h2 className="mt-4 text-balance font-display text-3xl font-bold tracking-tight text-white sm:text-4xl">
              A single gateway between your product and every AI provider.
            </h2>
            <p className="mt-4 text-base leading-relaxed text-slate-400">
              Instead of wiring provider SDKs, keys, retries, and budgets into every service, you
              call one clean endpoint. Prism handles the messy middle and shows you exactly what
              every request costs.
            </p>
          </div>

          <div className="mt-10 grid gap-4 md:grid-cols-3">
            {WHAT_CARDS.map(card => {
              const Icon = WHAT_ICONS[card.key] || Sparkles
              return (
                <article
                  key={card.key}
                  className="group relative overflow-hidden rounded-2xl border border-white/[0.08] bg-white/[0.025] p-6 transition hover:-translate-y-1 hover:border-mint/25 hover:bg-white/[0.045]"
                >
                  <div
                    className="pointer-events-none absolute -right-10 -top-10 h-32 w-32 rounded-full bg-mint/10 blur-2xl transition group-hover:bg-mint/20"
                    aria-hidden="true"
                  />
                  <span className="relative grid h-11 w-11 place-items-center rounded-xl border border-white/10 bg-[#0d1626] text-mint">
                    <Icon size={19} />
                  </span>
                  <h3 className="relative mt-5 text-lg font-semibold text-white">{card.title}</h3>
                  <p className="relative mt-2 text-sm leading-relaxed text-slate-400">{card.body}</p>
                </article>
              )
            })}
          </div>
        </section>

        {/* How it works */}
        <section id="how-it-works" className="relative border-y border-white/5 bg-[#0a101c]">
          <div className="mx-auto grid w-full max-w-7xl grid-cols-1 gap-12 px-5 py-20 sm:px-8 lg:grid-cols-[0.9fr_1.1fr] lg:items-center">
            <div className="min-w-0">
              <p className="font-mono text-[11px] uppercase tracking-[0.22em] text-mint">How it works</p>
              <h2 className="mt-4 text-balance font-display text-3xl font-bold tracking-tight text-white sm:text-4xl">
                Live in three steps. No rewrite required.
              </h2>
              <p className="mt-4 text-base leading-relaxed text-slate-400">
                If your app already speaks the OpenAI API, you already know how to use Prism.
                Change the base URL, add your key, and route.
              </p>

              <div className="mt-8 space-y-5">
                {HOW_IT_WORKS.map(step => (
                  <div key={step.step} className="flex gap-4">
                    <span className="mt-0.5 grid h-9 w-9 shrink-0 place-items-center rounded-lg border border-mint/25 bg-mint/10 font-mono text-xs font-bold text-mint">
                      {step.step}
                    </span>
                    <div>
                      <h3 className="text-sm font-semibold text-white">{step.title}</h3>
                      <p className="mt-1 text-sm leading-relaxed text-slate-400">{step.body}</p>
                    </div>
                  </div>
                ))}
              </div>

              <button
                type="button"
                onClick={onGetStarted}
                className="group mt-8 inline-flex items-center gap-2 text-sm font-semibold text-mint transition hover:text-emerald-200"
              >
                Start building now
                <ArrowUpRight size={15} className="transition group-hover:-translate-y-0.5 group-hover:translate-x-0.5" />
              </button>
            </div>

            <div className="relative min-w-0">
              <div
                className="pointer-events-none absolute -inset-6 rounded-[2rem] bg-[radial-gradient(ellipse_at_center,rgba(167,139,250,0.14),transparent_65%)] blur-2xl"
                aria-hidden="true"
              />
              <div className="code-window relative overflow-hidden rounded-2xl">
                <div className="flex items-center justify-between border-b border-white/[0.07] px-4 py-3">
                  <span className="flex items-center gap-2 font-mono text-[10px] uppercase tracking-[0.18em] text-slate-500">
                    <TerminalSquare size={13} className="text-violet-300" />
                    quickstart.sh
                  </span>
                  <span className="rounded-md border border-white/10 bg-white/[0.04] px-2 py-0.5 font-mono text-[10px] text-slate-400">
                    copy
                  </span>
                </div>
                <pre className="code-scroll overflow-x-auto px-4 py-4 font-mono text-[11.5px] leading-[1.9] text-slate-300">
                  <code>{`curl https://your-prism-gateway/v1/chat/completions \\
  -H "Authorization: Bearer $PRISM_KEY" \\
  -H "Content-Type: application/json" \\
  -d '{
    "model": "auto",
    "messages": [
      { "role": "user",
        "content": "Summarise this ticket" }
    ]
  }'`}</code>
                </pre>
                <div className="border-t border-white/[0.07] px-4 py-3">
                  <div className="flex flex-wrap items-center gap-2">
                    {['Task detected', 'Provider selected', 'Cost recorded'].map(label => (
                      <span
                        key={label}
                        className="inline-flex items-center gap-1.5 rounded-full border border-mint/20 bg-mint/[0.07] px-2.5 py-1 text-[10px] font-medium text-mint"
                      >
                        <Check size={10} strokeWidth={3} />
                        {label}
                      </span>
                    ))}
                  </div>
                </div>
              </div>

              <div className="mt-4 grid grid-cols-3 gap-3">
                {[
                  { icon: KeyRound, label: 'One virtual key' },
                  { icon: Gauge, label: 'Per-key limits' },
                  { icon: Activity, label: 'Full request log' },
                ].map(item => (
                  <div
                    key={item.label}
                    className="flex items-center gap-2 rounded-xl border border-white/[0.08] bg-white/[0.025] px-3 py-2.5 text-[11px] text-slate-400"
                  >
                    <item.icon size={14} className="shrink-0 text-slate-500" />
                    {item.label}
                  </div>
                ))}
              </div>
            </div>
          </div>
        </section>

        {/* Features */}
        <section id="features" className="mx-auto w-full max-w-7xl px-5 py-20 sm:px-8">
          <div className="flex flex-col gap-4 sm:flex-row sm:items-end sm:justify-between">
            <div className="max-w-2xl">
              <p className="font-mono text-[11px] uppercase tracking-[0.22em] text-mint">Platform</p>
              <h2 className="mt-4 text-balance font-display text-3xl font-bold tracking-tight text-white sm:text-4xl">
                Everything a production AI feature needs.
              </h2>
            </div>
            <p className="max-w-sm text-sm leading-relaxed text-slate-400">
              Routing, caching, budgets, and observability are not add-ons. They are how Prism
              works on day one.
            </p>
          </div>

          <div className="mt-10 grid gap-4 sm:grid-cols-2 lg:grid-cols-3">
            {LANDING_FEATURES.map(feature => {
              const Icon = FEATURE_ICONS[feature.key] || Sparkles
              return (
                <article
                  key={feature.key}
                  className="group rounded-2xl border border-white/[0.08] bg-gradient-to-b from-white/[0.035] to-white/[0.01] p-6 transition hover:border-sky-300/25"
                >
                  <div className="flex items-center justify-between">
                    <span className="grid h-10 w-10 place-items-center rounded-xl border border-white/10 bg-[#0d1626] text-sky-300 transition group-hover:text-mint">
                      <Icon size={18} />
                    </span>
                    <ArrowUpRight size={15} className="text-slate-700 transition group-hover:text-slate-400" />
                  </div>
                  <h3 className="mt-4 text-base font-semibold text-white">{feature.title}</h3>
                  <p className="mt-2 text-sm leading-relaxed text-slate-400">{feature.body}</p>
                </article>
              )
            })}
          </div>
        </section>

        {/* Pricing */}
        <section id="pricing" className="border-y border-white/5 bg-[#0a101c]">
          <div className="mx-auto w-full max-w-7xl px-5 py-20 sm:px-8">
            <div className="mx-auto max-w-2xl text-center">
              <p className="font-mono text-[11px] uppercase tracking-[0.22em] text-mint">Pricing</p>
              <h2 className="mt-4 text-balance font-display text-3xl font-bold tracking-tight text-white sm:text-4xl">
                Start free. Scale when it pays for itself.
              </h2>
              <p className="mt-4 text-base leading-relaxed text-slate-400">
                Transparent plans with no surprise platform fees. Overage top-ups are handled
                in-app whenever you need more headroom.
              </p>
            </div>

            <div className="mt-10 grid items-start gap-4 lg:grid-cols-3">
              {PRICING_PLANS.map(plan => (
                <article
                  key={plan.key}
                  className={`relative flex h-full flex-col rounded-2xl border p-6 ${
                    plan.featured
                      ? 'border-mint/35 bg-gradient-to-b from-mint/[0.09] to-white/[0.02] shadow-[0_30px_80px_-40px_rgba(94,234,212,0.5)]'
                      : 'border-white/[0.08] bg-white/[0.025]'
                  }`}
                >
                  {plan.featured && (
                    <span className="absolute -top-3 left-1/2 -translate-x-1/2 rounded-full bg-mint px-3 py-1 text-[10px] font-bold uppercase tracking-wide text-[#042018]">
                      Most popular
                    </span>
                  )}
                  <h3 className="text-sm font-semibold uppercase tracking-[0.14em] text-slate-400">
                    {plan.name}
                  </h3>
                  <div className="mt-3 flex items-end gap-1.5">
                    <span className="font-display text-4xl font-extrabold tracking-tight text-white">
                      {plan.price}
                    </span>
                    <span className="pb-1 text-sm text-slate-500">{plan.cadence}</span>
                  </div>
                  <p className="mt-3 min-h-[40px] text-sm leading-relaxed text-slate-400">
                    {plan.description}
                  </p>
                  <ul className="mt-5 flex-1 space-y-2.5">
                    {plan.points.map(point => (
                      <li key={point} className="flex items-start gap-2 text-sm text-slate-300">
                        <Check size={15} className="mt-0.5 shrink-0 text-mint" strokeWidth={3} />
                        {point}
                      </li>
                    ))}
                  </ul>
                  <button
                    type="button"
                    onClick={onGetStarted}
                    className={`mt-6 inline-flex h-11 items-center justify-center gap-2 rounded-xl text-sm font-semibold transition ${
                      plan.featured
                        ? 'bg-mint text-[#042018] hover:brightness-110'
                        : 'border border-white/[0.12] bg-white/[0.03] text-slate-200 hover:border-white/25 hover:bg-white/[0.06]'
                    }`}
                  >
                    {plan.cta}
                    <ArrowRight size={15} />
                  </button>
                </article>
              ))}
            </div>

            <p className="mt-8 text-center text-xs text-slate-500">
              Prices exclude applicable taxes. Enterprise plans can be tailored to your volume.
            </p>
          </div>
        </section>

        {/* Final CTA */}
        <section className="mx-auto w-full max-w-7xl px-5 py-20 sm:px-8">
          <div className="relative overflow-hidden rounded-3xl border border-white/10 bg-gradient-to-br from-[#0f1c2a] via-[#0c1421] to-[#151226] p-8 text-center sm:p-14">
            <div
              className="pointer-events-none absolute inset-0 bg-[radial-gradient(ellipse_at_top,rgba(94,234,212,0.14),transparent_55%)]"
              aria-hidden="true"
            />
            <div className="relative">
              <h2 className="mx-auto max-w-2xl text-balance font-display text-3xl font-bold tracking-tight text-white sm:text-4xl">
                Give your AI bill a raise. Not your cloud bill.
              </h2>
              <p className="mx-auto mt-4 max-w-xl text-base leading-relaxed text-slate-400">
                Try Prism free, then move your production traffic over one endpoint at a time.
                You will see the difference in latency and spend within a week.
              </p>
              <div className="mt-8 flex flex-col justify-center gap-3 sm:flex-row">
                <button
                  type="button"
                  onClick={onGetStarted}
                  className="group inline-flex h-12 items-center justify-center gap-2 rounded-xl bg-mint px-6 text-sm font-bold text-[#042018] transition hover:brightness-110"
                >
                  Get started free
                  <ArrowRight size={17} className="transition group-hover:translate-x-0.5" />
                </button>
                <button
                  type="button"
                  onClick={onSignIn}
                  className="inline-flex h-12 items-center justify-center gap-2 rounded-xl border border-white/[0.12] px-6 text-sm font-semibold text-slate-200 transition hover:bg-white/[0.06]"
                >
                  Sign in
                </button>
                {signupOpen && (
                  <button
                    type="button"
                    onClick={onCreateAccount}
                    className="inline-flex h-12 items-center justify-center gap-2 rounded-xl border border-white/[0.12] px-6 text-sm font-semibold text-slate-200 transition hover:bg-white/[0.06]"
                  >
                    Create workspace
                  </button>
                )}
              </div>
              <p className="mt-4 text-xs text-slate-500">
                BETA release · No card required · Cancel anytime
              </p>
            </div>
          </div>
        </section>
      </main>

      <footer className="border-t border-white/5">
        <div className="mx-auto flex w-full max-w-7xl flex-col gap-6 px-5 py-10 sm:px-8 md:flex-row md:items-center md:justify-between">
          <div>
            <Logo size={28} subtitle="AI GATEWAY" />
            <p className="mt-3 max-w-xs text-xs leading-relaxed text-slate-500">
              The control plane for reliable, affordable AI traffic. Built for teams that ship.
            </p>
          </div>
          <div className="flex flex-wrap gap-x-8 gap-y-3 text-sm text-slate-400">
            {LANDING_NAV.map(item => (
              <a key={item.href} href={item.href} className="transition hover:text-white">
                {item.label}
              </a>
            ))}
            <button type="button" onClick={onSignIn} className="transition hover:text-white">
              Sign in
            </button>
          </div>
          <div className="flex items-center gap-3 text-xs text-slate-600">
            <span className="inline-flex items-center gap-1.5 rounded-full border border-white/10 px-2.5 py-1 font-mono text-[10px] uppercase tracking-wide text-slate-400">
              BETA
            </span>
            <span>© {new Date().getFullYear()} Prism</span>
          </div>
        </div>
      </footer>
    </div>
  )
}
