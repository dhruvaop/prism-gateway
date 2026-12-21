import {
  OVERAGE_PRICING,
  PLAN_FEES_PAISE,
  PLAN_INCLUDED_REQUESTS,
  formatCount,
  formatInr,
} from './planCopy.js'

export const LANDING_NAV = [
  { href: '#what', label: 'What is Prism' },
  { href: '#how-it-works', label: 'How it works' },
  { href: '#features', label: 'Features' },
  { href: '#pricing', label: 'Pricing' },
  { href: '#calculator', label: 'Savings calculator' },
]

export const LANDING_ASSURANCES = [
  'OpenAI-compatible API',
  'Per-key budgets and quotas',
  'No provider lock-in',
]

export const WHAT_CARDS = [
  {
    key: 'route',
    title: 'Route to the right model',
    body:
      'Send one OpenAI-compatible request. Prism reads the task, picks fast or smart, and fails over automatically when a provider slows down.',
  },
  {
    key: 'save',
    title: 'Cut AI spend automatically',
    body:
      'Semantic caching serves repeats and paraphrases with zero provider cost. Per-key budgets and monthly quotas stop runaway spend before it happens.',
  },
  {
    key: 'observe',
    title: 'See every request',
    body:
      'Traffic, spend, latency, provider health, and cache hit rate live in one dashboard, so every team knows exactly what it costs to ship.',
  },
]

export const HOW_IT_WORKS = [
  {
    step: '01',
    title: 'Create your account',
    body:
      'Start free with Prism Chat in seconds. Teams that need the control plane sign in, create a virtual key, and invite the rest of the workspace.',
  },
  {
    step: '02',
    title: 'Point your app at one endpoint',
    body:
      'Use the OpenAI-compatible chat completions endpoint with model auto, fast, or smart. No provider SDK rewrites and no keys spread across services.',
  },
  {
    step: '03',
    title: 'Let Prism route, cache, and meter',
    body:
      'Each request is classified, sent to the healthiest provider, cached when it can be, and recorded with cost, latency, and a clear audit trail.',
  },
]

export const LANDING_FEATURES = [
  {
    key: 'routing',
    title: 'Task-aware routing',
    body: 'Auto understands whether a prompt needs search, research, reasoning, code, or a simple lookup, then chooses the right tier.',
  },
  {
    key: 'failover',
    title: 'Reliable provider failover',
    body: 'Retries, ordered fallbacks, and health checks keep answers flowing when one upstream is slow or degraded.',
  },
  {
    key: 'cache',
    title: 'Tenant-safe semantic cache',
    body: 'Memory and database caching serve repeats without calling a provider, and responses never cross virtual keys.',
  },
  {
    key: 'budgets',
    title: 'Budgets that hold the line',
    body: 'Per-key monthly budgets, request limits, and concurrency caps stop one runaway service from burning the whole bill.',
  },
  {
    key: 'observability',
    title: 'Full observability',
    body: 'Request logs, cost, latency, cache hit rate, and provider health in one calm dashboard your team will actually use.',
  },
  {
    key: 'billing',
    title: 'Billing built in',
    body: 'Prepaid UPI passes and overage top-ups are handled in-app, with a clear path from free trial to paid plan.',
  },
]

const overagePoint = `Extra requests ${formatInr(OVERAGE_PRICING.amountPaise)} per ${formatCount(OVERAGE_PRICING.requests)}`

export const PRICING_PLANS = [
  {
    key: 'free',
    name: 'Free demo',
    price: '₹0',
    cadence: 'to start',
    description: 'Try Prism Chat with 5 free requests. No card required.',
    points: ['5 demo requests', 'Private chat workspace', 'Upgrade any time'],
    cta: 'Start free',
    featured: false,
  },
  {
    key: 'pro',
    name: 'Pro',
    price: formatInr(PLAN_FEES_PAISE.pro),
    cadence: '/ month',
    description: 'For individuals and small teams shipping AI features every week.',
    points: [
      `${formatCount(PLAN_INCLUDED_REQUESTS.pro)} included requests / month`,
      'Prism Chat and gateway access',
      'Priority routing and semantic cache',
      overagePoint,
    ],
    cta: 'Choose Pro',
    featured: true,
  },
  {
    key: 'enterprise',
    name: 'Enterprise',
    price: formatInr(PLAN_FEES_PAISE.enterprise),
    cadence: '/ month',
    description: 'For teams that need custom routing, pooled volume, and support.',
    points: [
      `${formatCount(PLAN_INCLUDED_REQUESTS.enterprise)} included requests / month`,
      'Everything in Pro',
      'Custom provider policy',
      'Dedicated support',
    ],
    cta: 'Talk to us',
    featured: false,
  },
]

export const LANDING_PROVIDERS = ['OpenAI-compatible', 'OpenRouter', 'Gemini', 'Local models']
