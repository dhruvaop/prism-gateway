import test from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { fileURLToPath } from 'node:url'

import { toStringList } from '../src/listValue.js'
import { chatAllowlist, chatCanVerify } from '../src/chat/chatUser.js'

test('list fields accept real arrays from Google sign-in', () => {
  const googleUser = { model_allowlist: ['auto', 'fast'], verify_models: ['smart'] }
  assert.deepEqual(chatAllowlist(googleUser), ['auto', 'fast'])
  assert.equal(chatCanVerify(googleUser), true)
})

test('list fields accept JSON strings from password sign-in and /app/me', () => {
  const passwordUser = { model_allowlist: '["auto","smart"]', verify_models: '["smart"]' }
  assert.deepEqual(chatAllowlist(passwordUser), ['auto', 'smart'])
  assert.equal(chatCanVerify(passwordUser), true)
})

test('empty arrays and empty strings are safe during first paint', () => {
  assert.deepEqual(chatAllowlist({ model_allowlist: [] }), [])
  assert.deepEqual(chatAllowlist({ model_allowlist: '[]' }), [])
  assert.equal(chatCanVerify({ verify_models: [] }), false)
  assert.equal(chatCanVerify({ verify_models: '' }), false)
  assert.equal(chatCanVerify({}), false)
  assert.equal(chatCanVerify(null), false)
})

test('malformed values degrade to an empty list instead of throwing', () => {
  assert.deepEqual(toStringList('not json'), [])
  assert.deepEqual(toStringList({ nope: true }), [])
  assert.deepEqual(toStringList(42), [])
})

test('the chat composer never JSON.parses user list fields directly', () => {
  const source = readFileSync(fileURLToPath(new URL('../src/chat/ChatApp.jsx', import.meta.url)), 'utf8')
  assert.doesNotMatch(source, /JSON\.parse\(user\??\.(verify_models|model_allowlist)/)
})
