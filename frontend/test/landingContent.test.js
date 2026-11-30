import test from 'node:test'
import assert from 'node:assert/strict'

import {
  LANDING_NAV,
  WHAT_CARDS,
  HOW_IT_WORKS,
  LANDING_FEATURES,
  PRICING_PLANS,
  LANDING_ASSURANCES,
} from '../src/landingContent.js'

test('the landing page explains what Prism is and how it works', () => {
  const labels = LANDING_NAV.map(item => item.label.toLowerCase())
  assert.ok(labels.some(label => label.includes('what')))
  assert.ok(labels.some(label => label.includes('how')))

  const hrefs = LANDING_NAV.map(item => item.href)
  assert.ok(hrefs.includes('#what'))
  assert.ok(hrefs.includes('#how-it-works'))
})

test('the what section gives three concrete customer outcomes', () => {
  assert.equal(WHAT_CARDS.length, 3)
  for (const card of WHAT_CARDS) {
    assert.ok(card.title.length > 4)
    assert.ok(card.body.length > 30)
  }
})

test('the how-it-works flow has three ordered, actionable steps', () => {
  assert.equal(HOW_IT_WORKS.length, 3)
  HOW_IT_WORKS.forEach((step, index) => {
    assert.equal(step.step, String(index + 1).padStart(2, '0'))
    assert.ok(step.title.length > 4)
    assert.ok(step.body.length > 30)
  })
})

test('features cover routing, savings, reliability, and control', () => {
  assert.ok(LANDING_FEATURES.length >= 6)
  const keys = LANDING_FEATURES.map(item => item.key)
  assert.equal(new Set(keys).size, keys.length)
  const text = LANDING_FEATURES.map(item => `${item.title} ${item.body}`).join(' ').toLowerCase()
  assert.match(text, /rout/)
  assert.match(text, /cache/)
  assert.match(text, /failover|reliab/)
  assert.match(text, /budget|quota|spend/)
})

test('pricing is honest and has one highlighted recommendation', () => {
  assert.equal(PRICING_PLANS.length, 3)
  assert.equal(PRICING_PLANS.filter(plan => plan.featured).length, 1)
  for (const plan of PRICING_PLANS) {
    assert.ok(plan.name)
    assert.ok(plan.price)
    assert.ok(plan.points.length >= 2)
  }
})

test('assurances are short enough to scan in the hero', () => {
  assert.ok(LANDING_ASSURANCES.length >= 3)
  for (const item of LANDING_ASSURANCES) {
    assert.ok(item.length <= 40, `${item} is too long`)
  }
})

test('public copy contains no engineering setup jargon', () => {
  const copy = JSON.stringify([
    LANDING_NAV,
    WHAT_CARDS,
    HOW_IT_WORKS,
    LANDING_FEATURES,
    PRICING_PLANS,
    LANDING_ASSURANCES,
  ]).toLowerCase()

  assert.doesNotMatch(copy, /vite_|not configured|environment variable|set .*api key|mock provider/)
})
