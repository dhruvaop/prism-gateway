import test from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { fileURLToPath } from 'node:url'

import { PRICING_PLANS } from '../src/landingContent.js'

const propertiesPath = fileURLToPath(
  new URL('../../backend/src/main/resources/application.properties', import.meta.url),
)

function backendDefault(property) {
  const source = readFileSync(propertiesPath, 'utf8')
  const match = source.match(new RegExp(`${property}=\\$\\{[A-Z_]+:(\\d+)\\}`))
  assert.ok(match, `${property} is missing from application.properties`)
  return Number(match[1])
}

function inr(paise) {
  return `₹${new Intl.NumberFormat('en-IN', { maximumFractionDigits: 0 }).format(paise / 100)}`
}

test('landing prices match the amounts Razorpay actually charges', () => {
  const pro = PRICING_PLANS.find(plan => plan.key === 'pro')
  const enterprise = PRICING_PLANS.find(plan => plan.key === 'enterprise')

  assert.equal(pro.price, inr(backendDefault('prism.billing.pro-amount-paise')))
  assert.equal(enterprise.price, inr(backendDefault('prism.billing.enterprise-amount-paise')))
})
