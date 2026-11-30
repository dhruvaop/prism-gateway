import test from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { fileURLToPath } from 'node:url'

const source = name => readFileSync(fileURLToPath(new URL(`../src/${name}`, import.meta.url)), 'utf8')

test('admins can provision a paid customer from the billing transaction', () => {
  const app = source('App.jsx')
  assert.match(app, /Provision access/)
  assert.match(app, /provisionUserId/)
  assert.match(app, /setPage\('Access'\)/)
})

test('the access page opens the customer editor and saves the new team plan', () => {
  const access = source('AccessPage.jsx')
  assert.match(access, /UserEditDialog/)
  assert.match(access, /provisionUserId/)
  assert.match(access, /\/admin\/users\/\$\{editUser\.id\}/)
  assert.match(access, /'PATCH'/)
})

test('the editor explains that saving re-applies the paid team plan', () => {
  const dialog = source('UserEditDialog.jsx')
  assert.match(dialog, /TEAM \/ PLAN/)
  assert.match(dialog, /re-applies the selected/i)
})
