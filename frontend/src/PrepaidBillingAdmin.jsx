import { useCallback, useEffect, useMemo, useState } from 'react'
import { Check, CreditCard, LoaderCircle, Plus, RefreshCw, Search, Settings2, ShieldCheck, UsersRound, X, Zap } from 'lucide-react'
import './billing-admin.css'

const PAYMENT_FILTERS = [
  { key: 'all', label: 'All' },
  { key: 'open', label: 'Open' },
  { key: 'paid', label: 'Paid' },
  { key: 'rejected', label: 'Rejected' },
  { key: 'cancelled', label: 'Cancelled' },
  { key: 'refunded', label: 'Refunded' },
]
const STATUS_LABELS = { open: 'Open', paid: 'Paid', rejected: 'Rejected', cancelled: 'Cancelled', refunded: 'Refunded' }

const formatMoney = paise => {
  const amount = Number(paise || 0) / 100
  return new Intl.NumberFormat('en-IN', { style: 'currency', currency: 'INR', minimumFractionDigits: Number.isInteger(amount) ? 0 : 2, maximumFractionDigits: 2 }).format(amount)
}
const formatExact = paise => new Intl.NumberFormat('en-IN', { style: 'currency', currency: 'INR', minimumFractionDigits: 2, maximumFractionDigits: 2 }).format(Number(paise || 0) / 100)
const formatCount = value => new Intl.NumberFormat('en-IN').format(Math.round(Number(value) || 0))
const fmtDateTime = value => {
  if (!value) return '—'
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return String(value)
  return date.toLocaleString('en-IN', { day: 'numeric', month: 'short', year: 'numeric', hour: '2-digit', minute: '2-digit' })
}
const fmtDate = value => {
  if (!value) return '—'
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return String(value)
  return date.toLocaleDateString('en-IN', { day: 'numeric', month: 'short', year: 'numeric' })
}
const blankPlan = () => ({ id: null, code: '', name: '', description: '', included_requests: '0', active: true, sort_order: '0', options: [{ days: '30', price: '', regular: '', regularEdited: false }] })

function PaymentBadge({ status }) {
  return <span className={`billing-admin-badge ${status || 'open'}`}><i/>{STATUS_LABELS[status] || status || 'Open'}</span>
}
function PassBadge({ state }) {
  const labels = { active: 'Active', scheduled: 'Scheduled', ended: 'Ended', refunded: 'Refunded', revoked: 'Revoked', pending: 'Pending' }
  return <span className={`billing-admin-badge pass ${state || ''}`}>{labels[state] || state || '—'}</span>
}

export default function PrepaidBillingAdmin({ API = '', authToken = '', onRefresh }) {
  const [tab, setTab] = useState('payments')
  const [notice, setNotice] = useState('')

  // Payments list
  const [filter, setFilter] = useState('open')
  const [searchInput, setSearchInput] = useState('')
  const [search, setSearch] = useState('')
  const [page, setPage] = useState(1)
  const [payments, setPayments] = useState({ items: [], pagination: null, counts: {} })
  const [paymentsLoading, setPaymentsLoading] = useState(false)
  const [paymentsError, setPaymentsError] = useState('')
  const [selectedPayment, setSelectedPayment] = useState(null)
  const [actionBusy, setActionBusy] = useState('')
  const [note, setNote] = useState('')
  const [modalError, setModalError] = useState('')

  // Plans
  const [plans, setPlans] = useState([])
  const [plansLoading, setPlansLoading] = useState(false)
  const [plansError, setPlansError] = useState('')
  const [planEditor, setPlanEditor] = useState(null)
  const [planBusy, setPlanBusy] = useState('')
  const [planFormError, setPlanFormError] = useState('')

  // UPI settings
  const [settings, setSettings] = useState(null)
  const [settingsForm, setSettingsForm] = useState({ upi_id: '', payee_name: '' })
  const [settingsLoading, setSettingsLoading] = useState(false)
  const [settingsBusy, setSettingsBusy] = useState('')
  const [settingsError, setSettingsError] = useState('')

  // Customer pass lookup / grant / revoke
  const [customerId, setCustomerId] = useState('')
  const [customer, setCustomer] = useState(null)
  const [customerLoading, setCustomerLoading] = useState(false)
  const [customerError, setCustomerError] = useState('')
  const [customerNotice, setCustomerNotice] = useState('')
  const [grantPlanCode, setGrantPlanCode] = useState('')
  const [grantDays, setGrantDays] = useState('')
  const [grantBusy, setGrantBusy] = useState('')
  const [revokeBusy, setRevokeBusy] = useState('')

  const apiFetch = useCallback(async (path, options = {}) => {
    const response = await fetch(`${API}${path}`, {
      ...options,
      headers: { ...(options.headers || {}), Authorization: `Bearer ${authToken}` },
    })
    const body = await response.json().catch(() => ({}))
    if (!response.ok) {
      const error = new Error(body.error?.message || `Request failed (${response.status})`)
      error.status = response.status
      error.code = body.error?.code
      throw error
    }
    return body
  }, [API, authToken])

  const callRefresh = useCallback(() => {
    try {
      const pending = onRefresh?.()
      if (pending && typeof pending.catch === 'function') pending.catch(() => {})
    } catch { /* parent metrics refresh is best effort */ }
  }, [onRefresh])

  useEffect(() => {
    if (!notice) return
    const timer = setTimeout(() => setNotice(''), 6500)
    return () => clearTimeout(timer)
  }, [notice])

  async function fetchPayments(targetPage = page, statusFilter = filter, queryText = search) {
    setPaymentsLoading(true)
    setPaymentsError('')
    try {
      const params = new URLSearchParams({ page: String(targetPage), limit: '20' })
      if (statusFilter && statusFilter !== 'all') params.set('status', statusFilter)
      if (queryText.trim()) params.set('q', queryText.trim())
      const data = await apiFetch(`/admin/payments?${params.toString()}`)
      setPayments({ items: data.items || [], pagination: data.pagination || null, counts: data.counts || {} })
    } catch (e) {
      setPaymentsError(e.message)
    } finally {
      setPaymentsLoading(false)
    }
  }

  async function fetchPlans() {
    setPlansLoading(true)
    setPlansError('')
    try {
      const data = await apiFetch('/admin/billing/plans')
      setPlans(data.plans || [])
    } catch (e) {
      setPlansError(e.message)
    } finally {
      setPlansLoading(false)
    }
  }

  async function fetchSettings() {
    setSettingsLoading(true)
    setSettingsError('')
    try {
      const data = await apiFetch('/admin/billing/settings')
      setSettings(data)
      setSettingsForm({ upi_id: data.upi_id || '', payee_name: data.payee_name || '' })
    } catch (e) {
      setSettingsError(e.message)
    } finally {
      setSettingsLoading(false)
    }
  }

  useEffect(() => { if (authToken) fetchPayments(page, filter, search) }, [authToken, filter, search, page])
  useEffect(() => { if (authToken) { fetchPlans(); fetchSettings() } }, [authToken])

  function applySearch(event) {
    event?.preventDefault()
    const next = searchInput.trim()
    setPage(1)
    if (next === search) fetchPayments(1, filter, next)
    else setSearch(next)
  }

  function changeFilter(next) {
    setFilter(next)
    setPage(1)
  }

  function openPayment(payment) {
    setSelectedPayment(payment)
    setNote('')
    setModalError('')
  }

  function closePayment() {
    setSelectedPayment(null)
    setNote('')
    setModalError('')
  }

  async function refreshAfterAction(message) {
    setNotice(message)
    await fetchPayments(page, filter, search)
    callRefresh()
  }

  async function approvePayment(payment) {
    if (!payment) return
    if (!window.confirm(`Approve ${formatExact(payment.amount_paise)} from ${payment.user_name || `user #${payment.user_id}`} for ${payment.plan_name} (${payment.days} days)?\n\nThis activates the pass and credits the plan's included requests.`)) return
    setActionBusy('approve'); setModalError('')
    try {
      const updated = await apiFetch(`/admin/payments/${payment.id}/approve`, { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({}) })
      setSelectedPayment(updated)
      setNote('')
      await refreshAfterAction(`Payment ${updated.ref} approved — pass activated.`)
    } catch (e) {
      setModalError(e.message)
    } finally {
      setActionBusy('')
    }
  }

  async function rejectPayment(payment) {
    if (!payment) return
    if (!window.confirm(`Reject payment ${payment.ref}?\n\nThe customer will see this as rejected and no pass is created.`)) return
    setActionBusy('reject'); setModalError('')
    try {
      const updated = await apiFetch(`/admin/payments/${payment.id}/reject`, { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ note: note.trim() }) })
      setSelectedPayment(updated)
      setNote('')
      await refreshAfterAction(`Payment ${updated.ref} rejected.`)
    } catch (e) {
      setModalError(e.message)
    } finally {
      setActionBusy('')
    }
  }

  async function refundPayment(payment) {
    if (!payment) return
    if (!window.confirm(`Refund payment ${payment.ref} for ${formatExact(payment.amount_paise)}?\n\nThe pass created by this payment will be marked refunded and is no longer active. Refund the money back to the customer's UPI separately.`)) return
    setActionBusy('refund'); setModalError('')
    try {
      const updated = await apiFetch(`/admin/payments/${payment.id}/refund`, { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ note: note.trim() }) })
      setSelectedPayment(updated)
      setNote('')
      await refreshAfterAction(`Payment ${updated.ref} marked refunded.`)
    } catch (e) {
      setModalError(e.message)
    } finally {
      setActionBusy('')
    }
  }

  // ---- Plans ----

  function startNewPlan() {
    setPlanFormError('')
    setPlanEditor(blankPlan())
  }

  function startEditPlan(plan) {
    setPlanFormError('')
    setPlanEditor({
      id: plan.id,
      code: plan.code || '',
      name: plan.name || '',
      description: plan.description || '',
      included_requests: String(plan.included_requests ?? 0),
      active: plan.active !== false,
      sort_order: String(plan.sort_order ?? 0),
      options: (plan.options || []).map(option => ({
        days: String(option.days ?? 30),
        price: String(Number(option.price_paise || 0) / 100),
        regular: Number(option.regular_price_paise || 0) > Number(option.price_paise || 0) ? String(Number(option.regular_price_paise) / 100) : '',
        regularEdited: Number(option.regular_price_paise || 0) > Number(option.price_paise || 0),
      })),
    })
  }

  function updateOption(index, patch) {
    setPlanEditor(current => current ? { ...current, options: current.options.map((option, i) => i === index ? { ...option, ...patch } : option) } : current)
  }

  function addOption() {
    setPlanEditor(current => current ? { ...current, options: [...current.options, { days: '30', price: '', regular: '', regularEdited: false }] } : current)
  }

  function removeOption(index) {
    setPlanEditor(current => current ? { ...current, options: current.options.filter((_, i) => i !== index) } : current)
  }

  async function savePlan(event) {
    event.preventDefault()
    if (!planEditor) return
    setPlanFormError('')
    const options = []
    for (let index = 0; index < planEditor.options.length; index++) {
      const option = planEditor.options[index]
      const days = Number(option.days)
      const price = Number(option.price)
      const regularRaw = option.regular === '' || option.regular == null ? null : Number(option.regular)
      if (!Number.isInteger(days) || days < 1 || days > 3650) { setPlanFormError(`Option ${index + 1}: days must be a whole number between 1 and 3650.`); return }
      if (!Number.isFinite(price) || price < 1 || price > 1_000_000) { setPlanFormError(`Option ${index + 1}: enter a price between ₹1 and ₹10,00,000.`); return }
      if (regularRaw != null && (!Number.isFinite(regularRaw) || regularRaw < price)) { setPlanFormError(`Option ${index + 1}: regular price must be at least the selling price, or leave it blank.`); return }
      const out = { days, price_paise: Math.round(price * 100) }
      if (regularRaw != null) out.regular_price_paise = Math.round(regularRaw * 100)
      options.push(out)
    }
    if (!options.length) { setPlanFormError('Add at least one price option.'); return }
    const body = {
      code: planEditor.code.trim().toLowerCase(),
      name: planEditor.name.trim(),
      description: planEditor.description.trim(),
      included_requests: Math.round(Number(planEditor.included_requests) || 0),
      active: Boolean(planEditor.active),
      sort_order: Math.round(Number(planEditor.sort_order) || 0),
      options,
    }
    setPlanBusy(planEditor.id ? 'update' : 'create')
    try {
      if (planEditor.id) {
        const data = await apiFetch(`/admin/billing/plans/${planEditor.id}`, { method: 'PUT', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body) })
        setPlans(current => current.map(plan => plan.id === data.plan.id ? data.plan : plan))
        setNotice(`Plan "${data.plan.name}" updated.`)
      } else {
        const data = await apiFetch('/admin/billing/plans', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body) })
        setPlans(current => [...current, data.plan].sort((a, b) => Number(a.sort_order || 0) - Number(b.sort_order || 0) || Number(a.id) - Number(b.id)))
        setNotice(`Plan "${data.plan.name}" created.`)
      }
      setPlanEditor(null)
      callRefresh()
    } catch (e) {
      setPlanFormError(e.message)
    } finally {
      setPlanBusy('')
    }
  }

  async function togglePlan(plan, active) {
    if (!active && !window.confirm(`Deactivate "${plan.name}"?\n\nExisting passes and payments stay intact, but customers will no longer see this plan.`)) return
    setPlanBusy(`toggle-${plan.id}`); setPlansError('')
    try {
      const data = await apiFetch(`/admin/billing/plans/${plan.id}`, { method: 'PUT', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ active }) })
      setPlans(current => current.map(item => item.id === data.plan.id ? data.plan : item))
      setNotice(active ? `Plan "${data.plan.name}" reactivated.` : `Plan "${data.plan.name}" deactivated.`)
      callRefresh()
    } catch (e) {
      setPlansError(e.message)
    } finally {
      setPlanBusy('')
    }
  }

  // ---- Settings ----

  async function saveSettings(event) {
    event?.preventDefault()
    setSettingsError(''); setSettingsBusy('save')
    try {
      const data = await apiFetch('/admin/billing/settings', {
        method: 'PUT',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ upi_id: settingsForm.upi_id.trim(), payee_name: settingsForm.payee_name.trim() }),
      })
      setSettings(data)
      setSettingsForm({ upi_id: data.upi_id || '', payee_name: data.payee_name || '' })
      setNotice(data.enabled ? 'UPI settings saved. Customers can now pay for passes by direct UPI.' : 'Saved. UPI ID is empty or not valid, so UPI checkout is disabled.')
      callRefresh()
    } catch (e) {
      setSettingsError(e.message)
    } finally {
      setSettingsBusy('')
    }
  }

  // ---- Customer lookup / grant / revoke ----

  async function fetchCustomer(rawId = customerId) {
    const id = String(rawId || '').trim()
    if (!/^\d+$/.test(id)) { setCustomerError('Enter the numeric user ID shown on the Customers page.'); return }
    setCustomerLoading(true); setCustomerError(''); setCustomerNotice('')
    try {
      const data = await apiFetch(`/admin/billing/users/${id}`)
      setCustomer(data)
      const grantable = (data && plans.filter(plan => plan.active)) || []
      if (!grantPlanCode && grantable.length) {
        setGrantPlanCode(grantable[0].code)
        setGrantDays(String(grantable[0].options?.[0]?.days || 30))
      }
    } catch (e) {
      setCustomer(null)
      setCustomerError(e.message)
    } finally {
      setCustomerLoading(false)
    }
  }

  const activePlans = useMemo(() => plans.filter(plan => plan.active), [plans])

  function pickGrantPlan(code) {
    setGrantPlanCode(code)
    const plan = plans.find(item => item.code === code)
    const firstDays = plan?.options?.[0]?.days
    if (firstDays) setGrantDays(String(firstDays))
  }

  async function grantPass(event) {
    event?.preventDefault()
    const id = String(customerId || '').trim()
    if (!/^\d+$/.test(id) || !grantPlanCode) { setCustomerError('Load a customer and choose an active plan first.'); return }
    const days = Number(grantDays)
    if (!Number.isInteger(days) || days < 1 || days > 3650) { setCustomerError('Enter grant days between 1 and 3650.'); return }
    setGrantBusy('grant'); setCustomerError(''); setCustomerNotice('')
    try {
      const data = await apiFetch(`/admin/billing/users/${id}/grant`, { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ plan_code: grantPlanCode, days }) })
      if (data.billing) setCustomer(data.billing)
      setCustomerNotice(`Granted ${data.pass.plan_name} pass for ${data.pass.days} days. Included requests were credited.`)
      callRefresh()
    } catch (e) {
      setCustomerError(e.message)
    } finally {
      setGrantBusy('')
    }
  }

  async function revokePass(pass) {
    if (!window.confirm(`Revoke this ${pass.plan_name || pass.plan} pass?\n\nThe customer loses this pass's remaining days immediately.`)) return
    setRevokeBusy(String(pass.id)); setCustomerError(''); setCustomerNotice('')
    try {
      await apiFetch(`/admin/billing/subscriptions/${pass.id}/revoke`, { method: 'POST' })
      setCustomerNotice('Pass revoked.')
      await fetchCustomer()
      callRefresh()
    } catch (e) {
      setCustomerError(e.message)
    } finally {
      setRevokeBusy('')
    }
  }

  const counts = payments.counts || {}
  const allCount = Object.values(counts).reduce((sum, value) => sum + Number(value || 0), 0)
  const pagination = payments.pagination
  const totalPages = Math.max(1, Number(pagination?.total_pages || 1))

  return <section className="panel billing-admin">
    <div className="panel-head billing-admin-head">
      <div>
        <h2>Prepaid UPI billing</h2>
        <p>Direct UPI passes paid once (no auto-renewal), plus Razorpay subscriptions in the ledger above.</p>
      </div>
      <div className="billing-admin-tabs" role="tablist" aria-label="Prepaid UPI admin sections">
        <button type="button" role="tab" aria-selected={tab === 'payments'} className={tab === 'payments' ? 'selected' : ''} onClick={() => setTab('payments')}><CreditCard size={13}/> Payments</button>
        <button type="button" role="tab" aria-selected={tab === 'plans'} className={tab === 'plans' ? 'selected' : ''} onClick={() => setTab('plans')}><Zap size={13}/> Plans</button>
        <button type="button" role="tab" aria-selected={tab === 'settings'} className={tab === 'settings' ? 'selected' : ''} onClick={() => setTab('settings')}><Settings2 size={13}/> UPI settings</button>
        <button type="button" role="tab" aria-selected={tab === 'customer'} className={tab === 'customer' ? 'selected' : ''} onClick={() => setTab('customer')}><UsersRound size={13}/> Customer passes</button>
      </div>
    </div>

    {notice && <div className="billing-admin-notice" role="status"><Check size={14}/> {notice}</div>}

    {tab === 'payments' && <div className="billing-admin-section">
      {paymentsError && <div className="billing-admin-error" role="alert">{paymentsError}</div>}
      <div className="billing-admin-pay-toolbar">
        <div className="billing-admin-filters" role="group" aria-label="Filter payments by status">
          {PAYMENT_FILTERS.map(item => <button type="button" key={item.key} className={filter === item.key ? 'selected' : ''} onClick={() => changeFilter(item.key)}>
            {item.label} <span>{item.key === 'all' ? allCount : Number(counts[item.key] || 0)}</span>
          </button>)}
        </div>
        <div className="billing-admin-pay-tools">
          <form className="billing-admin-search" onSubmit={applySearch}>
            <Search size={13}/>
            <input value={searchInput} onChange={event => setSearchInput(event.target.value)} placeholder="Search name, email, ref, UTR…" aria-label="Search payments"/>
            <button type="submit">Search</button>
          </form>
          <button type="button" className="billing-admin-btn ghost" onClick={() => fetchPayments(page, filter, search)} disabled={paymentsLoading} title="Refresh payments"><RefreshCw size={13} className={paymentsLoading ? 'billing-admin-spin' : ''}/> Refresh</button>
        </div>
      </div>

      <div className="billing-admin-table">
        <div className="billing-admin-row head"><span>CUSTOMER</span><span>PLAN</span><span>AMOUNT</span><span>UTR</span><span>STATUS</span><span>CREATED</span><span></span></div>
        {payments.items.map(payment => <div className="billing-admin-row" key={payment.id}>
          <span className="billing-admin-customer"><b>{payment.user_name || `User #${payment.user_id}`}</b><small>{payment.user_email || payment.user_username || `user_id ${payment.user_id}`}</small></span>
          <span><b className="billing-admin-plan-name">{payment.plan_name}</b><small>{payment.days} day{payment.days === 1 ? '' : 's'} · {payment.ref}</small></span>
          <span><b className="billing-admin-money">{formatExact(payment.amount_paise)}</b><small>base {formatMoney(payment.base_paise)}</small></span>
          <span>{payment.upi_ref ? <b className="billing-admin-utr">{payment.upi_ref}</b> : <small>Not submitted</small>}{payment.customer_reported_at && <small>Marked paid {fmtDateTime(payment.customer_reported_at)}</small>}</span>
          <span><PaymentBadge status={payment.status}/></span>
          <span className="billing-admin-muted">{fmtDateTime(payment.created_at)}</span>
          <span className="billing-admin-row-actions"><button type="button" className="billing-admin-row-btn" onClick={() => openPayment(payment)}>{payment.status === 'open' ? 'Review' : 'View'}</button></span>
        </div>)}
        {!payments.items.length && <div className="billing-admin-empty">{paymentsLoading ? <><LoaderCircle size={14} className="billing-admin-spin"/> Loading payments…</> : 'No payments match this filter.'}</div>}
      </div>
      {pagination && Number(pagination.total || 0) > 0 && <div className="billing-admin-pager">
        <small>Page {pagination.page} of {totalPages} · {Number(pagination.total).toLocaleString('en-IN')} payments</small>
        <div>
          <button type="button" className="billing-admin-btn ghost" disabled={paymentsLoading || Number(pagination.page) <= 1} onClick={() => setPage(p => Math.max(1, p - 1))}>Previous</button>
          <button type="button" className="billing-admin-btn ghost" disabled={paymentsLoading || Number(pagination.page) >= totalPages} onClick={() => setPage(p => p + 1)}>Next</button>
        </div>
      </div>}
    </div>}

    {tab === 'plans' && <div className="billing-admin-section">
      {plansError && <div className="billing-admin-error" role="alert">{plansError}</div>}
      <div className="billing-admin-section-head">
        <div><b>Plans customers can buy</b><small>Each option is a fixed number of days and a one-time base price in rupees. Checkout adds a unique 1–99 paise suffix.</small></div>
        <div className="billing-admin-inline-actions">
          <button type="button" className="billing-admin-btn ghost" onClick={fetchPlans} disabled={plansLoading}><RefreshCw size={13} className={plansLoading ? 'billing-admin-spin' : ''}/> Refresh</button>
          <button type="button" className="billing-admin-btn primary" onClick={startNewPlan}><Plus size={13}/> New plan</button>
        </div>
      </div>

      {planEditor && <form className="billing-admin-editor" onSubmit={savePlan}>
        <div className="billing-admin-editor-head"><b>{planEditor.id ? 'Edit plan' : 'New plan'}</b><button type="button" className="billing-admin-icon-btn" aria-label="Close plan editor" onClick={() => setPlanEditor(null)}><X size={14}/></button></div>
        {planFormError && <div className="billing-admin-error" role="alert">{planFormError}</div>}
        <div className="billing-admin-form-grid">
          <label>Plan code<input value={planEditor.code} onChange={event => setPlanEditor({ ...planEditor, code: event.target.value })} placeholder="pro" required pattern="[a-z0-9][a-z0-9_-]{1,31}"/><small>Lowercase letters, numbers, dashes, underscores. Unique.</small></label>
          <label>Display name<input value={planEditor.name} onChange={event => setPlanEditor({ ...planEditor, name: event.target.value })} placeholder="Pro" required/></label>
          <label className="wide">Description<input value={planEditor.description} onChange={event => setPlanEditor({ ...planEditor, description: event.target.value })} placeholder="Shown on the customer pass card" maxLength={500}/></label>
          <label>Included requests<input type="number" min="0" step="1" value={planEditor.included_requests} onChange={event => setPlanEditor({ ...planEditor, included_requests: event.target.value })}/><small>Credited once per approved payment or granted pass.</small></label>
          <label>Sort order<input type="number" step="1" value={planEditor.sort_order} onChange={event => setPlanEditor({ ...planEditor, sort_order: event.target.value })}/><small>Lower numbers appear first.</small></label>
          <label className="billing-admin-check"><input type="checkbox" checked={Boolean(planEditor.active)} onChange={event => setPlanEditor({ ...planEditor, active: event.target.checked })}/> Active (visible to customers)</label>
        </div>
        <div className="billing-admin-options">
          <div className="billing-admin-options-head"><b>Day &amp; price options</b><small>Base price in ₹. Leave regular price blank unless showing a discount.</small></div>
          {planEditor.options.map((option, index) => <div className="billing-admin-option-row" key={index}>
            <label>Days<input type="number" min="1" max="3650" step="1" value={option.days} onChange={event => updateOption(index, { days: event.target.value })} required/></label>
            <label>Price (₹)<input type="number" min="1" step="0.01" value={option.price} onChange={event => updateOption(index, { price: event.target.value })} placeholder="499" required/></label>
            <label>Regular price (₹)<input type="number" min="1" step="0.01" value={option.regular} onChange={event => updateOption(index, { regular: event.target.value })} placeholder="optional"/></label>
            <button type="button" className="billing-admin-btn danger-ghost" onClick={() => removeOption(index)} disabled={planEditor.options.length <= 1}>Remove</button>
          </div>)}
          <button type="button" className="billing-admin-btn ghost" onClick={addOption}><Plus size={12}/> Add option</button>
        </div>
        <div className="billing-admin-editor-actions">
          <button type="button" className="billing-admin-btn ghost" onClick={() => setPlanEditor(null)}>Cancel</button>
          <button type="submit" className="billing-admin-btn primary" disabled={Boolean(planBusy)}>{planBusy ? <LoaderCircle size={13} className="billing-admin-spin"/> : null}{planEditor.id ? 'Save plan' : 'Create plan'}</button>
        </div>
      </form>}

      <div className="billing-admin-plan-list">
        {plans.map(plan => <article className={`billing-admin-plan ${plan.active ? '' : 'inactive'}`} key={plan.id}>
          <div className="billing-admin-plan-top">
            <div><b>{plan.name}</b> <code>{plan.code}</code> {plan.active ? <span className="billing-admin-badge pass active">Active</span> : <span className="billing-admin-badge pass ended">Inactive</span>}</div>
            <div className="billing-admin-inline-actions">
              <button type="button" className="billing-admin-btn ghost" onClick={() => startEditPlan(plan)}>Edit</button>
              {plan.active
                ? <button type="button" className="billing-admin-btn danger-ghost" onClick={() => togglePlan(plan, false)} disabled={Boolean(planBusy)}>Deactivate</button>
                : <button type="button" className="billing-admin-btn ghost" onClick={() => togglePlan(plan, true)} disabled={Boolean(planBusy)}>Reactivate</button>}
            </div>
          </div>
          {plan.description && <p className="billing-admin-plan-desc">{plan.description}</p>}
          <div className="billing-admin-plan-options">{(plan.options || []).slice().sort((a, b) => a.days - b.days).map(option => <span key={option.days}><b>{formatMoney(option.price_paise)}</b> / {option.days}d{Number(option.regular_price_paise || 0) > Number(option.price_paise || 0) && <s>{formatMoney(option.regular_price_paise)}</s>}</span>)}</div>
          <small className="billing-admin-plan-meta">{formatCount(plan.included_requests)} included requests · sort order {plan.sort_order ?? 0} · id {plan.id}</small>
        </article>)}
        {!plans.length && <div className="billing-admin-empty">{plansLoading ? <><LoaderCircle size={14} className="billing-admin-spin"/> Loading plans…</> : 'No plans yet. Create one to show prepaid passes to customers.'}</div>}
      </div>
    </div>}

    {tab === 'settings' && <div className="billing-admin-section">
      {settingsError && <div className="billing-admin-error" role="alert">{settingsError}</div>}
      <div className="billing-admin-section-head">
        <div><b>UPI collection settings</b><small>Customers pay the exact amount (including unique paise) to this UPI ID. After payment they mark “I&apos;ve paid” and submit the 12-digit UTR for you to verify here.</small></div>
        <button type="button" className="billing-admin-btn ghost" onClick={fetchSettings} disabled={settingsLoading}><RefreshCw size={13} className={settingsLoading ? 'billing-admin-spin' : ''}/> Refresh</button>
      </div>
      {settings && <div className="billing-admin-settings-status">
        <span className={settings.enabled ? 'on' : 'off'}>{settings.enabled ? <><ShieldCheck size={14}/> UPI checkout enabled</> : <>UPI checkout disabled</>}</span>
        <small>Source: {settings.source === 'database' ? 'saved here (database)' : settings.source === 'property' ? 'server property / env fallback' : 'not configured'}{settings.enabled ? ` · collecting to ${settings.upi_id}` : ''}</small>
      </div>}
      {settingsLoading && !settings ? <div className="billing-admin-empty"><LoaderCircle size={14} className="billing-admin-spin"/> Loading settings…</div> : <form className="billing-admin-settings-form" onSubmit={saveSettings}>
        <label>UPI ID
          <input value={settingsForm.upi_id} onChange={event => setSettingsForm({ ...settingsForm, upi_id: event.target.value })} placeholder="yourname@okaxis" autoComplete="off" spellCheck="false"/>
          <small>Example: business@okaxis, name@ybl, 9876543210@paytm. Leave empty and save to turn UPI checkout off — customers won&apos;t be able to buy passes until a valid UPI ID is set.</small>
        </label>
        <label>Payee name shown in the UPI app
          <input value={settingsForm.payee_name} onChange={event => setSettingsForm({ ...settingsForm, payee_name: event.target.value })} placeholder="Prism Gateway" maxLength={80} autoComplete="off"/>
          <small>Customers see this name in their UPI app before paying.</small>
        </label>
        <div className="billing-admin-editor-actions">
          <button type="button" className="billing-admin-btn ghost" onClick={() => setSettingsForm({ upi_id: settings?.upi_id || '', payee_name: settings?.payee_name || '' })} disabled={Boolean(settingsBusy)}>Reset</button>
          <button type="submit" className="billing-admin-btn primary" disabled={Boolean(settingsBusy) || settingsLoading}>{settingsBusy ? <LoaderCircle size={13} className="billing-admin-spin"/> : null}Save UPI settings</button>
        </div>
      </form>}
    </div>}

    {tab === 'customer' && <div className="billing-admin-section">
      <div className="billing-admin-section-head">
        <div><b>Customer passes &amp; UPI history</b><small>Look up a customer by numeric user ID (from Customers), grant a pass, or revoke an active pass.</small></div>
      </div>
      <form className="billing-admin-customer-form" onSubmit={event => { event.preventDefault(); fetchCustomer() }}>
        <label>Customer user ID<input value={customerId} onChange={event => setCustomerId(event.target.value.replace(/\D/g, ''))} placeholder="e.g. 12" inputMode="numeric" aria-label="Customer user ID"/></label>
        <button type="submit" className="billing-admin-btn primary" disabled={customerLoading || !customerId}>{customerLoading ? <LoaderCircle size={13} className="billing-admin-spin"/> : <Search size={13}/>} Load customer</button>
      </form>
      {customerError && <div className="billing-admin-error" role="alert">{customerError}</div>}
      {customerNotice && <div className="billing-admin-notice" role="status"><Check size={14}/> {customerNotice}</div>}
      {!customer && !customerLoading && <div className="billing-admin-empty">Enter a user ID to see their standing, passes, and UPI payments.</div>}
      {customer && <>
        <div className="billing-admin-customer-card">
          <div><b>{customer.user?.name || customer.user?.username || `User #${customer.user?.id}`}</b><small>{customer.user?.email || '—'} · username {customer.user?.username || '—'} · id {customer.user?.id}</small></div>
          <div className="billing-admin-standing">
            <span className={`billing-admin-badge pass ${customer.standing?.state === 'active' ? 'active' : customer.standing?.state === 'trial' ? 'scheduled' : 'ended'}`}>{customer.standing?.state || 'unknown'}</span>
            <small>{customer.standing?.state === 'active' ? `${customer.standing.plan_name || customer.standing.plan} · ${Number(customer.standing.active_passes || 1)} active pass(es) · covered until ${fmtDate(customer.standing.covered_until || customer.standing.ends_at)}` : customer.standing?.state === 'trial' ? `${customer.standing.trial?.remaining ?? 0} of ${customer.standing.trial?.limit ?? 0} trial requests left` : 'No active pass'}</small>
          </div>
        </div>
        <form className="billing-admin-grant" onSubmit={grantPass}>
          <b>Grant a pass</b>
          <div className="billing-admin-grant-row">
            <label>Plan<select value={grantPlanCode} onChange={event => pickGrantPlan(event.target.value)}>{(activePlans.length ? activePlans : plans).map(plan => <option key={plan.code} value={plan.code}>{plan.name} ({plan.code})</option>)}</select></label>
            <label>Days<input type="number" min="1" max="3650" step="1" value={grantDays} onChange={event => setGrantDays(event.target.value)} required/></label>
            <button type="submit" className="billing-admin-btn primary" disabled={Boolean(grantBusy) || !grantPlanCode}>{grantBusy ? <LoaderCircle size={13} className="billing-admin-spin"/> : <Plus size={13}/>} Grant pass</button>
          </div>
          <small>Granted passes cost ₹0 and credit the plan&apos;s included requests immediately.</small>
        </form>
        <div className="billing-admin-subsection">
          <b>Passes</b>
          <div className="billing-admin-table compact">
            <div className="billing-admin-row passes head"><span>PASS</span><span>SOURCE</span><span>VALIDITY</span><span>STATE</span><span></span></div>
            {(customer.passes || []).map(pass => <div className="billing-admin-row passes" key={pass.id}>
              <span><b className="billing-admin-plan-name">{pass.plan_name || pass.plan}</b><small>{pass.days} day{pass.days === 1 ? '' : 's'} · id {pass.id}</small></span>
              <span><b className="billing-admin-source">{pass.source === 'upi' ? 'UPI' : pass.source === 'grant' ? 'Grant' : pass.source === 'razorpay' ? 'Razorpay' : pass.source}</b><small>{Number(pass.amount_paise || 0) > 0 ? formatMoney(pass.amount_paise) : 'Free'}</small></span>
              <span className="billing-admin-muted">{fmtDate(pass.starts_at)} → {fmtDate(pass.ends_at)}</span>
              <span><PassBadge state={pass.state}/></span>
              <span className="billing-admin-row-actions">{pass.state === 'active' && <button type="button" className="billing-admin-btn danger-ghost" onClick={() => revokePass(pass)} disabled={revokeBusy === String(pass.id)}>{revokeBusy === String(pass.id) ? 'Revoking…' : 'Revoke'}</button>}</span>
            </div>)}
            {!(customer.passes || []).length && <div className="billing-admin-empty">No passes yet.</div>}
          </div>
        </div>
        <div className="billing-admin-subsection">
          <b>UPI payments</b>
          <div className="billing-admin-table compact">
            <div className="billing-admin-row passes head"><span>PLAN</span><span>AMOUNT</span><span>UTR</span><span>STATUS</span><span>CREATED</span></div>
            {(customer.payments || []).map(payment => <div className="billing-admin-row passes" key={payment.id}>
              <span><b className="billing-admin-plan-name">{payment.plan_name}</b><small>{payment.days}d · {payment.ref}</small></span>
              <span><b className="billing-admin-money">{formatExact(payment.amount_paise)}</b></span>
              <span>{payment.upi_ref ? <b className="billing-admin-utr">{payment.upi_ref}</b> : <small>—</small>}</span>
              <span><PaymentBadge status={payment.status}/></span>
              <span className="billing-admin-muted">{fmtDateTime(payment.created_at)}</span>
            </div>)}
            {!(customer.payments || []).length && <div className="billing-admin-empty">No UPI payments yet.</div>}
          </div>
        </div>
      </>}
    </div>}

    {selectedPayment && <div className="billing-admin-modal-backdrop" role="dialog" aria-modal="true" aria-labelledby="billing-admin-modal-title" onClick={closePayment}>
      <section className="billing-admin-modal" onClick={event => event.stopPropagation()}>
        <button type="button" className="billing-admin-icon-btn modal-close" aria-label="Close payment details" onClick={closePayment}><X size={15}/></button>
        <div className="billing-admin-modal-head">
          <div><h3 id="billing-admin-modal-title">{selectedPayment.plan_name} payment · {selectedPayment.ref}</h3><p>{selectedPayment.user_name || `User #${selectedPayment.user_id}`} · {selectedPayment.user_email || selectedPayment.user_username || `user_id ${selectedPayment.user_id}`}</p></div>
          <PaymentBadge status={selectedPayment.status}/>
        </div>
        {modalError && <div className="billing-admin-error" role="alert">{modalError}</div>}
        <div className="billing-admin-modal-grid">
          <div><small>Amount to verify</small><b className="billing-admin-modal-amount">{formatExact(selectedPayment.amount_paise)}</b><span>Base price {formatMoney(selectedPayment.base_paise)} + unique paise {Number(selectedPayment.amount_paise || 0) - Number(selectedPayment.base_paise || 0)}</span></div>
          <div><small>Plan</small><b>{selectedPayment.plan_name} · {selectedPayment.days} day{selectedPayment.days === 1 ? '' : 's'}</b><span>Currency {selectedPayment.currency || 'INR'}</span></div>
          <div><small>UPI reference (UTR)</small><b className="billing-admin-utr">{selectedPayment.upi_ref || 'Not submitted'}</b><span>{selectedPayment.customer_reported_at ? `Customer marked paid ${fmtDateTime(selectedPayment.customer_reported_at)}` : 'Customer has not marked “I’ve paid” yet'}</span></div>
          <div><small>Collecting UPI ID</small><b>{selectedPayment.upi_id || '—'}</b><span>Payee: {selectedPayment.payee_name || '—'}</span></div>
          <div><small>Created</small><b>{fmtDateTime(selectedPayment.created_at)}</b><span>Updated {fmtDateTime(selectedPayment.updated_at)}</span></div>
          <div><small>Linked subscription</small><b>{selectedPayment.subscription_id ? `#${selectedPayment.subscription_id}` : 'Not created yet'}</b><span>{selectedPayment.verified_at ? `Verified ${fmtDateTime(selectedPayment.verified_at)}` : selectedPayment.rejected_at ? `Rejected ${fmtDateTime(selectedPayment.rejected_at)}` : selectedPayment.refunded_at ? `Refunded ${fmtDateTime(selectedPayment.refunded_at)}` : 'No admin action yet'}</span></div>
        </div>
        {selectedPayment.customer_note && <div className="billing-admin-modal-note"><small>Customer note</small><span>{selectedPayment.customer_note}</span></div>}
        {selectedPayment.rejection_note && <div className="billing-admin-modal-note bad"><small>Rejection note</small><span>{selectedPayment.rejection_note}</span></div>}
        {selectedPayment.refund_note && <div className="billing-admin-modal-note warn"><small>Refund note</small><span>{selectedPayment.refund_note}</span></div>}

        {selectedPayment.status === 'open' && <div className="billing-admin-modal-actions">
          <div className="billing-admin-modal-hint"><ShieldCheck size={14}/> Verify the UPI credit for exactly <b>{formatExact(selectedPayment.amount_paise)}</b> and the UTR <b>{selectedPayment.upi_ref || '—'}</b> in your UPI app before approving. Approval activates the pass and credits included requests once.</div>
          <label>Rejection note (optional, shown to the customer)<textarea rows="2" value={note} onChange={event => setNote(event.target.value)} placeholder="e.g. No UPI credit found for this UTR/amount" maxLength={500}/></label>
          <div className="billing-admin-modal-buttons">
            <button type="button" className="billing-admin-btn primary" onClick={() => approvePayment(selectedPayment)} disabled={Boolean(actionBusy)}>{actionBusy === 'approve' ? <LoaderCircle size={13} className="billing-admin-spin"/> : <Check size={14}/>} Approve payment</button>
            <button type="button" className="billing-admin-btn danger" onClick={() => rejectPayment(selectedPayment)} disabled={Boolean(actionBusy)}>{actionBusy === 'reject' ? <LoaderCircle size={13} className="billing-admin-spin"/> : <X size={14}/>} Reject payment</button>
          </div>
        </div>}
        {selectedPayment.status === 'paid' && <div className="billing-admin-modal-actions">
          <div className="billing-admin-modal-hint">This payment is approved and its pass is active. To reverse it, mark it refunded and send the money back to the customer&apos;s UPI separately.</div>
          <label>Refund note (optional, shown to the customer)<textarea rows="2" value={note} onChange={event => setNote(event.target.value)} placeholder="e.g. Refunded to UPI on 20 Dec" maxLength={500}/></label>
          <div className="billing-admin-modal-buttons">
            <button type="button" className="billing-admin-btn danger" onClick={() => refundPayment(selectedPayment)} disabled={Boolean(actionBusy)}>{actionBusy === 'refund' ? <LoaderCircle size={13} className="billing-admin-spin"/> : <RefreshCw size={13}/>} Refund payment</button>
          </div>
        </div>}
        {selectedPayment.status !== 'open' && selectedPayment.status !== 'paid' && <div className="billing-admin-modal-actions"><div className="billing-admin-modal-hint">No further actions are available for a {STATUS_LABELS[selectedPayment.status]?.toLowerCase() || selectedPayment.status} payment.</div></div>}
      </section>
    </div>}
  </section>
}
