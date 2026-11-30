import { useEffect, useState } from 'react'
import { Save, UsersRound, X } from 'lucide-react'
import './userEdit.css'

const isEnabled = user => !(user?.enabled === false || user?.enabled === 0 || user?.enabled === '0')

function formFor(user) {
  return {
    name: user?.name || '',
    username: user?.username || '',
    email: user?.email || '',
    team: user?.team || '',
    access_mode: user?.access_mode || 'both',
    enabled: isEnabled(user),
    password: '',
  }
}

/**
 * Post-payment provisioning: an administrator assigns a paying customer to the
 * team whose plan should govern their key. The existing PATCH endpoint re-applies
 * model access, limits, and routing to that key.
 */
export default function UserEditDialog({ user, teams = [], busy = false, onClose, onSave }) {
  const [form, setForm] = useState(() => formFor(user))

  useEffect(() => { setForm(formFor(user)) }, [user])

  if (!user) return null

  const update = (field, value) => setForm(current => ({ ...current, [field]: value }))
  const needsEmail = form.access_mode !== 'api'

  function submit(event) {
    event.preventDefault()
    onSave?.({
      name: form.name.trim(),
      username: form.username.trim().toLowerCase(),
      email: form.email.trim(),
      team: form.team,
      access_mode: form.access_mode,
      enabled: form.enabled,
      password: form.password,
    })
  }

  return (
    <div
      className="reset-backdrop"
      role="dialog"
      aria-modal="true"
      aria-labelledby="edit-user-title"
      onClick={() => { if (!busy) onClose?.() }}
    >
      <section className="reset-user-modal user-edit-modal" onClick={event => event.stopPropagation()}>
        <button className="reset-close" type="button" aria-label="Close user editor" onClick={onClose} disabled={busy}>
          <X size={17} />
        </button>
        <div className="access-icon"><UsersRound size={18} /></div>
        <h2 id="edit-user-title">Provision {user.name || user.username}</h2>
        <p>
          Assign the plan this customer should use after payment. Saving re-applies the selected
          team’s model access, limits, and routing to their existing key.
        </p>

        <form className="user-edit-form" onSubmit={submit}>
          <div className="user-edit-grid">
            <label>
              FULL NAME
              <input required minLength={2} maxLength={100} value={form.name} onChange={event => update('name', event.target.value)} />
            </label>
            <label>
              USERNAME
              <input required minLength={3} maxLength={32} pattern="[a-z0-9._-]{3,32}" value={form.username} onChange={event => update('username', event.target.value)} />
            </label>
          </div>

          <label>
            EMAIL ADDRESS
            <input type="email" required={needsEmail} value={form.email} onChange={event => update('email', event.target.value)} />
          </label>

          <div className="user-edit-grid">
            <label>
              TEAM / PLAN
              <select required value={form.team} onChange={event => update('team', event.target.value)}>
                {!teams.some(item => item.name === form.team) && <option value={form.team}>{form.team || 'Select a team'}</option>}
                {teams.map(item => <option key={item.id} value={item.name}>{item.name}{item.plan_name ? ` · ${item.plan_name}` : ''}</option>)}
              </select>
            </label>
            <label>
              ACCESS MODE
              <select value={form.access_mode} onChange={event => update('access_mode', event.target.value)}>
                <option value="both">Chat and API</option>
                <option value="chat">Chat only</option>
                <option value="api">API only</option>
              </select>
            </label>
          </div>

          <div className="user-edit-grid">
            <label>
              ACCOUNT STATUS
              <select value={form.enabled ? 'active' : 'disabled'} onChange={event => update('enabled', event.target.value === 'active')}>
                <option value="active">Active</option>
                <option value="disabled">Disabled</option>
              </select>
            </label>
            <label>
              NEW PASSWORD <span className="user-edit-optional">(optional)</span>
              <input
                type="password"
                autoComplete="new-password"
                minLength={8}
                maxLength={72}
                value={form.password}
                onChange={event => update('password', event.target.value)}
                placeholder="Leave blank to keep current"
              />
            </label>
          </div>

          <div className="user-edit-actions">
            <button type="button" className="range-btn" onClick={onClose} disabled={busy}>Cancel</button>
            <button type="submit" className="primary-btn" disabled={busy}>
              <Save size={14} /> {busy ? 'Saving…' : 'Save access'}
            </button>
          </div>
        </form>
      </section>
    </div>
  )
}
