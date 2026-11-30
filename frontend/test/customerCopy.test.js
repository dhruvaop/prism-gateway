import test from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { fileURLToPath } from 'node:url'

const srcFile = name => fileURLToPath(new URL(`../src/${name}`, import.meta.url))

const CUSTOMER_FACING_FILES = [
  'AuthScreen.jsx',
  'LandingPage.jsx',
  'PasswordReset.jsx',
  'googleAuth.js',
  'authFlow.js',
  'chat/ChatApp.jsx',
]

const FORBIDDEN = /local development|not configured for this build|Set VITE_[A-Z_]+|environment variable/i

test('customer-facing screens never ship developer setup copy', () => {
  for (const file of CUSTOMER_FACING_FILES) {
    const source = readFileSync(srcFile(file), 'utf8')
    assert.doesNotMatch(source, FORBIDDEN, `${file} exposes developer setup copy`)
  }
})
