import test from 'node:test'
import assert from 'node:assert/strict'

import {
  resolveAuthEntry,
  authSearchFor,
  getStartedTarget,
  authModeCopy,
} from '../src/authFlow.js'

test('signed-out visitors land on the marketing page by default', () => {
  assert.deepEqual(resolveAuthEntry(''), { view: 'landing', mode: 'signin' })
  assert.deepEqual(resolveAuthEntry('?utm_source=producthunt'), { view: 'landing', mode: 'signin' })
})

test('a reset link goes straight to the recovery flow', () => {
  assert.deepEqual(resolveAuthEntry('?reset=abc123'), { view: 'auth', mode: 'recovery' })
})

test('explicit auth links open the matching mode', () => {
  assert.deepEqual(resolveAuthEntry('?signin=1'), { view: 'auth', mode: 'signin' })
  assert.deepEqual(resolveAuthEntry('?signup=1'), { view: 'auth', mode: 'signup' })
})

test('auth URLs are shareable and do not carry a reset token', () => {
  assert.equal(authSearchFor('signin'), '?signin=1')
  assert.equal(authSearchFor('signup'), '?signup=1')
  assert.equal(authSearchFor('recovery'), '')
})

test('get started prefers workspace signup only when it is open', () => {
  assert.deepEqual(getStartedTarget({ signupOpen: true }), { kind: 'auth', mode: 'signup' })
  assert.deepEqual(getStartedTarget({ signupOpen: false }), { kind: 'link', href: '/chat.html' })
  assert.deepEqual(getStartedTarget({}), { kind: 'link', href: '/chat.html' })
})

test('sign in and create account are visibly different choices', () => {
  const signin = authModeCopy('signin')
  const signup = authModeCopy('signup')

  assert.match(signin.title, /welcome back/i)
  assert.match(signin.submit, /sign in/i)
  assert.match(signup.title, /create/i)
  assert.match(signup.submit, /create/i)
  assert.notEqual(signin.title, signup.title)
  assert.notEqual(signin.submit, signup.submit)
})

test('customer copy never exposes build-time setup instructions', () => {
  const copy = ['signin', 'signup', 'recovery']
    .map(mode => authModeCopy(mode))
    .flatMap(item => Object.values(item))
    .join(' ')
    .toLowerCase()

  assert.doesNotMatch(copy, /vite_|not configured|set .*client|environment variable/)
})
