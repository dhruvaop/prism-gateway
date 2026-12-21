import { useEffect, useMemo, useRef, useState } from 'react'
import { ArrowLeft, ArrowRight, Check, CheckCircle2, Clock, Copy, CreditCard, LoaderCircle, RefreshCw, ShieldCheck, Smartphone, Sparkles, Ticket, X, XCircle, Zap } from 'lucide-react'
import qrcode from 'qrcode-generator'
import './prepaid-billing.css'

const inrExact = paise => new Intl.NumberFormat('en-IN', { style: 'currency', currency: 'INR', minimumFractionDigits: 2, maximumFractionDigits: 2 }).format(Number(paise || 0) / 100)
const formatPrice = paise => {
  const amount = Number(paise || 0) / 100
  return new Intl.NumberFormat('en-IN', { style: 'currency', currency: 'INR', minimumFractionDigits: Number.isInteger(amount) ? 0 : 2, maximumFractionDigits: 2 }).format(amount)
}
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
const optionLabel = option => `${option.days} day${Number(option.days) === 1 ? '' : 's'}`
const safeUpiUri = value => {
  const text = String(value || '').trim()
  return /^upi:\/\//i.test(text) ? text : ''
}

const STATUS_LABELS = { open: 'Awaiting payment', paid: 'Paid', rejected: 'Rejected', cancelled: 'Cancelled', refunded: 'Refunded' }
const PASS_STATE_LABELS = { active: 'Active', scheduled: 'Scheduled', ended: 'Ended', refunded: 'Refunded', revoked: 'Revoked', pending: 'Pending' }

function StatusBadge({ status }) {
  return <span className={`prepaid-status ${status || 'open'}`}><i/>{STATUS_LABELS[status] || status}</span>
}

function QrImage({ value, label }) {
  const src = useMemo(() => {
    if (!value) return ''
    try {
      const qr = qrcode(0, 'M')
      qr.addData(String(value))
      qr.make()
      return qr.createDataURL(7, 2)
    } catch {
      return ''
    }
  }, [value])
  if (!src) return null
  return <div className="prepaid-qr"><img src={src} alt={`UPI QR code for ${label || 'payment'}`} width="196" height="196"/><small>Scan with any UPI app</small></div>
}

export default function PrepaidBilling({ api, billing, initialTab = 'plans', initialNotice = '', onClose, onRefresh }) {
  const [tab, setTab] = useState(initialTab === 'payments' ? 'payments' : 'plans')
  const [view, setView] = useState(null)
  const [returnTab, setReturnTab] = useState('plans')
  const [cycle, setCycle] = useState('short')
  const [choice, setChoice] = useState({})
  const [busy, setBusy] = useState('')
  const [error, setError] = useState('')
  const [notice, setNotice] = useState(initialNotice || '')
  const [history, setHistory] = useState({ items: [], pagination: null, loading: false })
  const [page, setPage] = useState(1)
  const [copied, setCopied] = useState('')
  const [utr, setUtr] = useState('')
  const apiRef = useRef(api)
  apiRef.current = api
  const refreshRef = useRef(onRefresh)
  refreshRef.current = onRefresh

  const plans = billing?.prepaid_plans || []
  const openPayments = billing?.open_payments || []
  const passes = billing?.passes || []
  const standing = billing?.standing || {}
  const upiEnabled = Boolean(billing?.upi_payments?.enabled)

  useEffect(() => {
    const onKey = event => { if (event.key === 'Escape') onClose?.() }
    window.addEventListener('keydown', onKey)
    return () => window.removeEventListener('keydown', onKey)
  }, [onClose])

  function refreshParent() {
    try {
      const pending = refreshRef.current?.()
      if (pending && typeof pending.catch === 'function') pending.catch(() => {})
    } catch { /* parent refresh is best effort */ }
  }

  function openPayment(payment) {
    setView(payment)
    setError('')
    setNotice('')
    setUtr('')
    setCopied('')
  }

  function goTab(nextTab) {
    setView(null)
    setTab(nextTab)
    setReturnTab(nextTab)
    setError('')
    setNotice('')
  }

  async function loadHistory(targetPage = 1, append = false) {
    setHistory(current => ({ ...current, loading: true }))
    try {
      const data = await apiRef.current(`/app/billing/payments?page=${targetPage}&limit=20`)
      setHistory(current => ({
        items: append ? [...current.items, ...(data.items || [])] : (data.items || []),
        pagination: data.pagination || null,
        loading: false,
      }))
      setPage(targetPage)
    } catch (e) {
      setHistory(current => ({ ...current, loading: false }))
      setError(e.message)
    }
  }

  useEffect(() => {
    if (tab === 'payments' && !view) loadHistory(1)
  }, [tab])

  useEffect(() => {
    if (!view || view.status !== 'open') return
    const paymentId = view.id
    let cancelled = false
    const timer = setInterval(async () => {
      try {
        const next = await apiRef.current(`/app/billing/payments/${paymentId}`)
        if (cancelled) return
        setView(current => current && current.id === next.id ? next : current)
        if (next.status !== 'open') {
          clearInterval(timer)
          refreshParent()
          loadHistory(1)
          if (next.status === 'paid') setNotice('Payment approved. Your pass has been added to your account.')
          else if (next.status === 'rejected') setNotice(`Payment rejected. ${next.rejection_note || 'Check the payment details and try again.'}`)
          else if (next.status === 'refunded') setNotice('Payment refunded.')
          else if (next.status === 'cancelled') setNotice('Payment cancelled.')
        }
      } catch { /* transient polling errors are ignored */ }
    }, 5000)
    return () => { cancelled = true; clearInterval(timer) }
  }, [view?.id, view?.status])

  async function purchase(plan, option) {
    if (!upiEnabled) {
      setError('UPI payments are not switched on yet. Please ask the admin to set the collection UPI ID in Billing → UPI settings.')
      return
    }
    setBusy(`buy-${plan.code}-${option.days}`)
    setError(''); setNotice('')
    try {
      const payment = await apiRef.current('/app/billing/purchase', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ plan_code: plan.code, days: option.days }),
      })
      setReturnTab('plans')
      openPayment(payment)
      refreshParent()
      loadHistory(1)
    } catch (e) {
      setError(e.message)
    } finally {
      setBusy('')
    }
  }

  async function resumePayment(payment) {
    setBusy(`open-${payment.id}`)
    setError(''); setNotice('')
    try {
      const fresh = await apiRef.current(`/app/billing/payments/${payment.id}`)
      setReturnTab('plans')
      openPayment(fresh)
    } catch (e) {
      setError(e.message)
    } finally {
      setBusy('')
    }
  }

  async function markReported() {
    if (!view) return
    setBusy('reported'); setError(''); setNotice('')
    try {
      const next = await apiRef.current(`/app/billing/payments/${view.id}/reported`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ reported: true }),
      })
      setView(next)
      setNotice("Thanks — we've marked this payment as paid. Add your 12-digit UTR to help the admin verify it.")
      refreshParent()
    } catch (e) {
      setError(e.message)
    } finally {
      setBusy('')
    }
  }

  async function submitUtr(event) {
    event?.preventDefault()
    if (!view) return
    const clean = utr.replace(/\D/g, '')
    if (!/^\d{12}$/.test(clean)) {
      setError('Enter the 12-digit UPI reference (UTR) from your UPI app.')
      return
    }
    setBusy('utr'); setError(''); setNotice('')
    try {
      const next = await apiRef.current(`/app/billing/payments/${view.id}/utr`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ utr: clean }),
      })
      setView(next)
      setUtr('')
      setNotice('UTR saved. An admin will verify your payment and activate your pass.')
      refreshParent()
      loadHistory(1)
    } catch (e) {
      setError(e.message)
    } finally {
      setBusy('')
    }
  }

  async function cancelPayment() {
    if (!view) return
    if (!window.confirm('Cancel this payment request?')) return
    setBusy('cancel'); setError(''); setNotice('')
    try {
      const next = await apiRef.current(`/app/billing/payments/${view.id}/cancel`, { method: 'POST' })
      setView(next)
      setNotice('Payment cancelled.')
      refreshParent()
      loadHistory(1)
    } catch (e) {
      setError(e.message)
    } finally {
      setBusy('')
    }
  }

  async function copyText(text, key) {
    try {
      await navigator.clipboard.writeText(String(text || ''))
      setCopied(key)
      setTimeout(() => setCopied(current => current === key ? '' : current), 1800)
    } catch {
      setError('Copy failed. Select the text and copy it manually.')
    }
  }

  const hasShort = plans.some(plan => (plan.options || []).some(option => option.days <= 60))
  const hasLong = plans.some(plan => (plan.options || []).some(option => option.days > 60))
  const activeCycle = cycle === 'long' && hasLong ? 'long' : hasShort ? 'short' : hasLong ? 'long' : 'short'

  function optionFor(plan) {
    const options = plan.options || []
    const chosen = options.find(option => option.days === choice[plan.code])
    if (chosen) return chosen
    const byCycle = options.find(option => (option.days <= 60) === (activeCycle === 'short'))
    return byCycle || options[0]
  }

  return <div className="prepaid-backdrop" role="dialog" aria-modal="true" aria-labelledby="prepaid-title" onClick={() => onClose?.()}>
    <section className="prepaid-dialog" onClick={event => event.stopPropagation()}>
      <button type="button" className="prepaid-close" aria-label="Close plans and payments" onClick={() => onClose?.()}><X size={16}/></button>
      {view ? <PaymentDetail
        payment={view}
        error={error}
        notice={notice}
        busy={busy}
        copied={copied}
        utr={utr}
        backLabel={returnTab === 'payments' ? 'Back to payments' : 'Back to plans'}
        onBack={() => { setView(null); setError(''); setNotice('') }}
        onShowPlans={() => goTab('plans')}
        onShowPayments={() => goTab('payments')}
        onUtrChange={value => setUtr(value.replace(/\D/g, '').slice(0, 12))}
        onReport={markReported}
        onSubmitUtr={submitUtr}
        onCancel={cancelPayment}
        onCopy={copyText}
      /> : <>
        <header className="prepaid-head">
          <div className="prepaid-icon"><CreditCard size={20}/></div>
          <div>
            <h2 id="prepaid-title">Prepaid passes</h2>
            <p>Pay once by UPI for a fixed number of days. No auto-renewal, no saved card.</p>
          </div>
        </header>
        <div className="prepaid-tabs" role="tablist" aria-label="Billing views">
          <button type="button" role="tab" aria-selected={tab === 'plans'} className={tab === 'plans' ? 'selected' : ''} onClick={() => goTab('plans')}>Plans &amp; passes</button>
          <button type="button" role="tab" aria-selected={tab === 'payments'} className={tab === 'payments' ? 'selected' : ''} onClick={() => goTab('payments')}>Payments{openPayments.length > 0 && <span className="prepaid-tab-dot">{openPayments.length}</span>}</button>
        </div>
        {error && <div className="chat-error" role="alert">{error}</div>}
        {notice && <div className="chat-notice" role="status">{notice}</div>}
        {tab === 'plans' ? <>
          <StandingBanner standing={standing} />
          {!upiEnabled && <div className="prepaid-standing warn"><CreditCard size={16}/><div>
            <b>UPI payments aren&apos;t switched on yet</b>
            <span>An admin needs to add the collection UPI ID in the Billing page → UPI settings. Until then new passes can&apos;t be purchased.</span>
          </div></div>}
          {openPayments.length > 0 && <section className="prepaid-open-list" aria-label="Open payments">
            <div className="prepaid-open-head"><b>Payments waiting for completion</b><small>Resume an open payment to see its UPI QR and submit your UTR.</small></div>
            {openPayments.map(payment => <button type="button" key={payment.id} className="prepaid-open-row" onClick={() => resumePayment(payment)} disabled={Boolean(busy)}>
              <span><b>{payment.plan_name} · {payment.days} day{payment.days === 1 ? '' : 's'}</b><small>{payment.ref} · started {fmtDateTime(payment.created_at)}</small></span>
              <span className="prepaid-open-amount">{inrExact(payment.amount_paise)}</span>
              <span className="prepaid-open-cta">{busy === `open-${payment.id}` ? <LoaderCircle className="chat-spin" size={14}/> : <>Resume <ArrowRight size={14}/></>}</span>
            </button>)}
          </section>}
          {(hasShort && hasLong) && <div className="prepaid-cycle" role="group" aria-label="Pass duration">
            <button type="button" className={activeCycle === 'short' ? 'selected' : ''} onClick={() => { setCycle('short'); setChoice({}) }}>Monthly</button>
            <button type="button" className={activeCycle === 'long' ? 'selected' : ''} onClick={() => { setCycle('long'); setChoice({}) }}>Yearly <em>save more</em></button>
          </div>}
          {plans.length ? <div className="prepaid-plans">{plans.map(plan => {
            const options = plan.options || []
            const selected = optionFor(plan)
            if (!selected) return null
            const discount = selected.regular_price_paise > selected.price_paise
            const saving = discount ? Math.round((1 - selected.price_paise / selected.regular_price_paise) * 100) : 0
            return <article className={`prepaid-plan ${plan.code === 'enterprise' ? 'enterprise' : ''}`} key={plan.code}>
              <div className="prepaid-plan-head"><span>{plan.name}</span>{plan.code === 'pro' ? <em>POPULAR</em> : discount && saving > 0 ? <em>{saving}% OFF</em> : null}</div>
              <div className="prepaid-plan-price">
                <b>{formatPrice(selected.price_paise)}</b>
                {discount && <s>{formatPrice(selected.regular_price_paise)}</s>}
                <small>for {optionLabel(selected)}</small>
              </div>
              <div className="prepaid-plan-meta">
                {Number(plan.included_requests || 0) > 0 && <span><Zap size={12}/> {formatCount(plan.included_requests)} included requests added on approval</span>}
                <span><Ticket size={12}/> One-time UPI payment · no auto-renewal</span>
              </div>
              {plan.description && <p>{plan.description}</p>}
              {options.length > 1 && <div className="prepaid-option-pills" role="group" aria-label={`${plan.name} durations`}>
                {options.slice().sort((a, b) => a.days - b.days).map(option => <button type="button" key={option.days} className={option.days === selected.days ? 'selected' : ''} onClick={() => setChoice(current => ({ ...current, [plan.code]: option.days }))}>
                  {optionLabel(option)} · {formatPrice(option.price_paise)}
                </button>)}
              </div>}
              <button type="button" className="prepaid-buy" onClick={() => purchase(plan, selected)} disabled={Boolean(busy) || !upiEnabled}>
                {!upiEnabled ? 'UPI setup pending' : busy === `buy-${plan.code}-${selected.days}` ? <><LoaderCircle className="chat-spin" size={15}/> Starting payment…</> : <>Pay {formatPrice(selected.price_paise)} by UPI <ArrowRight size={14}/></>}
              </button>
            </article>
          })}</div> : <div className="prepaid-empty">UPI passes aren&apos;t available right now. Please check back soon or use card checkout.</div>}
          <section className="prepaid-passes" aria-label="Your passes">
            <div className="prepaid-section-head"><h3>Your passes</h3><small>Every pass you&apos;ve paid for or been given, newest first.</small></div>
            {passes.length ? <div className="prepaid-pass-list">{passes.map(pass => <div className="prepaid-pass-row" key={pass.id}>
              <div className="prepaid-pass-main">
                <b>{pass.plan_name || pass.plan} <small>· {pass.days} day{pass.days === 1 ? '' : 's'}</small></b>
                <small>{pass.source === 'grant' ? 'Granted by admin' : pass.source === 'upi' ? (pass.amount_paise > 0 ? `Paid by UPI · ${formatPrice(pass.amount_paise)}` : 'UPI pass') : pass.source === 'razorpay' ? `Razorpay · ${formatPrice(pass.amount_paise)}` : pass.source} · {pass.state === 'scheduled' ? `Starts ${fmtDate(pass.starts_at)}` : pass.state === 'active' ? `Ends ${fmtDate(pass.ends_at)}` : `${fmtDate(pass.starts_at)} → ${fmtDate(pass.ends_at)}`}</small>
              </div>
              <span className={`prepaid-pass-state ${pass.state}`}>{PASS_STATE_LABELS[pass.state] || pass.state}</span>
            </div>)}</div> : <div className="prepaid-empty">No passes yet. Your paid and granted passes will appear here.</div>}
          </section>
          <footer className="prepaid-foot"><ShieldCheck size={12}/> Pay by direct UPI. An admin verifies each payment before the pass activates.</footer>
        </> : <PaymentsTab
          history={history}
          page={page}
          onOpen={payment => { setReturnTab('payments'); openPayment(payment) }}
          onRefresh={() => loadHistory(1)}
          onMore={() => loadHistory(page + 1, true)}
        />}
      </>}
    </section>
  </div>
}

function StandingBanner({ standing }) {
  if (!standing?.state) return null
  if (standing.state === 'active') {
    const passesCount = Number(standing.active_passes || 1)
    return <div className="prepaid-standing active"><ShieldCheck size={16}/><div>
      <b>{standing.plan_name || standing.plan || 'Pass'} pass active</b>
      <span>{passesCount > 1 ? `${passesCount} active passes · covered until ${fmtDate(standing.covered_until || standing.ends_at)}` : `Valid until ${fmtDate(standing.ends_at)}`}</span>
    </div></div>
  }
  if (standing.state === 'trial') {
    const trial = standing.trial || {}
    return <div className="prepaid-standing"><Sparkles size={16}/><div>
      <b>Free trial · {Number(trial.remaining ?? 0)} of {Number(trial.limit ?? 0)} requests left</b>
      <span>Choose a pass below when you&apos;re ready to keep going.</span>
    </div></div>
  }
  if (standing.state === 'expired') {
    return <div className="prepaid-standing warn"><Clock size={16}/><div>
      <b>Your free requests are used up</b>
      <span>Buy a prepaid pass below to continue chatting.</span>
    </div></div>
  }
  return null
}

function PaymentsTab({ history, page, onOpen, onRefresh, onMore }) {
  const pagination = history.pagination
  return <div className="prepaid-payments">
    <div className="prepaid-section-head"><div><h3>Payment history</h3><small>Newest first. Open a payment to check its status or finish the UPI steps.</small></div><button type="button" className="prepaid-refresh" onClick={onRefresh} disabled={history.loading} title="Refresh payments"><RefreshCw size={13} className={history.loading ? 'chat-spin' : ''}/> Refresh</button></div>
    {history.items.length ? <div className="prepaid-history">
      {history.items.map(payment => <button type="button" className="prepaid-history-row" key={payment.id} onClick={() => onOpen(payment)}>
        <span><b>{payment.plan_name} · {payment.days} day{payment.days === 1 ? '' : 's'}</b><small>{payment.ref} · {fmtDateTime(payment.created_at)}{payment.upi_ref ? ` · UTR ${payment.upi_ref}` : ''}</small></span>
        <span className="prepaid-history-amt">{inrExact(payment.amount_paise)}</span>
        <StatusBadge status={payment.status}/>
      </button>)}
    </div> : (history.loading ? <div className="prepaid-empty"><LoaderCircle className="chat-spin" size={14}/> Loading payments…</div> : <div className="prepaid-empty">No UPI payments yet. Choose a pass to start one.</div>)}
    {history.loading && history.items.length > 0 && <div className="prepaid-loading"><LoaderCircle className="chat-spin" size={13}/> Loading…</div>}
    {pagination && history.items.length < Number(pagination.total || 0) && <button type="button" className="prepaid-btn ghost prepaid-load-more" onClick={onMore} disabled={history.loading}>Load more payments{page > 1 ? '' : ''}</button>}
  </div>
}

function PaymentDetail({ payment, error, notice, busy, copied, utr, backLabel, onBack, onShowPlans, onShowPayments, onUtrChange, onReport, onSubmitUtr, onCancel, onCopy }) {
  const p = payment
  const checkout = p.checkout || {}
  const upiId = checkout.upi_id || p.upi_id || ''
  const payee = checkout.payee_name || p.payee_name || ''
  const amountPaise = checkout.amount_paise ?? p.amount_paise ?? 0
  const uri = safeUpiUri(checkout.upi_uri || p.upi_uri)
  const basePaise = Number(p.base_paise || 0)
  const isOpen = p.status === 'open'
  const hasUniquePaise = isOpen && basePaise > 0 && Number(amountPaise) > basePaise

  return <div className="prepaid-payment">
    <div className="prepaid-payment-top">
      <button type="button" className="prepaid-back" onClick={onBack}><ArrowLeft size={14}/> {backLabel}</button>
      <StatusBadge status={p.status}/>
    </div>
    <div className="prepaid-payment-title">
      <div><h2 id="prepaid-title">{p.plan_name} pass</h2><p>{p.days} day{p.days === 1 ? '' : 's'} · Reference {p.ref}</p></div>
    </div>
    {error && <div className="chat-error" role="alert">{error}</div>}
    {notice && <div className="chat-notice" role="status">{notice}</div>}

    {isOpen && <>
      <div className="prepaid-amount-box">
        <small>PAY THIS EXACT AMOUNT</small>
        <b>{inrExact(amountPaise)}</b>
        <span>{hasUniquePaise ? `Includes ${Number(amountPaise) - basePaise} extra paise on top of the ${formatPrice(basePaise)} plan price — that unique amount identifies your payment.` : 'Pay the exact amount shown including any paise.'} Do not round it up or down.</span>
      </div>
      <div className="prepaid-pay-grid">
        <QrImage value={uri} label={p.ref}/>
        <div className="prepaid-pay-info">
          <div className="prepaid-copy-row">
            <span><small>UPI ID</small><b>{upiId || 'Not configured'}</b></span>
            {upiId && <button type="button" onClick={() => onCopy(upiId, 'upi')}>{copied === 'upi' ? <><Check size={13}/> Copied</> : <><Copy size={13}/> Copy</>}</button>}
          </div>
          <div className="prepaid-payee"><small>PAYEE NAME</small><b>{payee || '—'}</b></div>
          <div className="prepaid-copy-row">
            <span><small>PAYMENT REFERENCE</small><b className="mono">{p.ref}</b></span>
            <button type="button" onClick={() => onCopy(p.ref, 'ref')}>{copied === 'ref' ? <><Check size={13}/> Copied</> : <><Copy size={13}/> Copy</>}</button>
          </div>
          {uri && <a className="prepaid-upi-link" href={uri}><Smartphone size={14}/> Open UPI app to pay {inrExact(amountPaise)}</a>}
          <small className="prepaid-pay-hint">On mobile, this button opens GPay, PhonePe, Paytm or any installed UPI app. On desktop, scan the QR with your phone.</small>
        </div>
      </div>
      <ol className="prepaid-steps">
        <li><i>1</i><span>Scan the QR or open your UPI app and pay <b>{inrExact(amountPaise)}</b> exactly.</span></li>
        <li><i>2</i><span>Come back here and tap <b>I&apos;ve paid</b>.</span></li>
        <li><i>3</i><span>Enter the <b>12-digit UTR</b> from your UPI app and submit it.</span></li>
        <li><i>4</i><span>An admin verifies the payment and your pass activates automatically. This page checks every 5 seconds.</span></li>
      </ol>
      <div className="prepaid-actions">
        {!p.customer_reported_at
          ? <button type="button" className="prepaid-btn primary" onClick={onReport} disabled={Boolean(busy)}>{busy === 'reported' ? <><LoaderCircle className="chat-spin" size={14}/> Saving…</> : <><CheckCircle2 size={15}/> I&apos;ve paid</>}</button>
          : <div className="prepaid-reported"><CheckCircle2 size={15}/><span>Marked as paid {fmtDateTime(p.customer_reported_at)}. Waiting for admin verification.</span></div>}
        <button type="button" className="prepaid-btn ghost" onClick={onCancel} disabled={Boolean(busy)}>{busy === 'cancel' ? <><LoaderCircle className="chat-spin" size={14}/> Cancelling…</> : 'Cancel payment'}</button>
      </div>
      <form className="prepaid-utr" onSubmit={onSubmitUtr}>
        <label htmlFor="prepaid-utr-input">12-digit UTR / UPI reference</label>
        <div className="prepaid-utr-row">
          <input id="prepaid-utr-input" name="utr" inputMode="numeric" autoComplete="off" placeholder="e.g. 412345678901" maxLength={12} value={utr} onChange={event => onUtrChange(event.target.value)}/>
          <button type="submit" className="prepaid-btn primary" disabled={Boolean(busy) || utr.length !== 12}>{busy === 'utr' ? <><LoaderCircle className="chat-spin" size={14}/> Saving…</> : p.upi_ref ? 'Update UTR' : 'Submit UTR'}</button>
        </div>
        {p.upi_ref && <small className="prepaid-utr-saved">Saved UTR: <b>{p.upi_ref}</b></small>}
        {!p.customer_reported_at && <small className="prepaid-utr-hint">Tip: tap &quot;I&apos;ve paid&quot; first, then paste the UTR shown in your UPI app.</small>}
      </form>
      <div className="prepaid-poll"><LoaderCircle className="chat-spin" size={12}/> Payment status updates automatically every 5 seconds.</div>
    </>}

    {p.status === 'paid' && <div className="prepaid-result good">
      <CheckCircle2 size={22}/>
      <div>
        <b>Payment approved</b>
        <span>{p.verified_at ? `Verified ${fmtDateTime(p.verified_at)}. ` : ''}Your {p.plan_name} pass has been added — it starts now, or right after your current same-plan pass. Included requests are credited automatically.</span>
        <div className="prepaid-result-actions"><button type="button" className="prepaid-btn primary" onClick={onShowPlans}>View your passes <ArrowRight size={14}/></button></div>
      </div>
    </div>}
    {p.status === 'rejected' && <div className="prepaid-result bad">
      <XCircle size={22}/>
      <div>
        <b>Payment could not be verified</b>
        <span>{p.rejection_note ? p.rejection_note : 'The admin could not find this payment in the UPI account.'}{p.rejected_at ? ` (${fmtDateTime(p.rejected_at)})` : ''} If money left your account, contact support with the reference and UTR.</span>
        <div className="prepaid-result-actions"><button type="button" className="prepaid-btn primary" onClick={onShowPlans}>Choose a plan again <ArrowRight size={14}/></button><button type="button" className="prepaid-btn ghost" onClick={onShowPayments}>Payment history</button></div>
      </div>
    </div>}
    {p.status === 'cancelled' && <div className="prepaid-result neutral">
      <XCircle size={22}/>
      <div>
        <b>Payment cancelled</b>
        <span>This payment request was cancelled. If you already sent money, start a new payment and use the new reference — don&apos;t reuse this one.</span>
        <div className="prepaid-result-actions"><button type="button" className="prepaid-btn primary" onClick={onShowPlans}>Choose a plan <ArrowRight size={14}/></button></div>
      </div>
    </div>}
    {p.status === 'refunded' && <div className="prepaid-result warn">
      <RefreshCw size={22}/>
      <div>
        <b>Payment refunded</b>
        <span>{p.refund_note || 'The admin marked this payment as refunded.'}{p.refunded_at ? ` (${fmtDateTime(p.refunded_at)})` : ''} The pass from this payment is no longer active.</span>
        <div className="prepaid-result-actions"><button type="button" className="prepaid-btn primary" onClick={onShowPlans}>Start a new pass <ArrowRight size={14}/></button></div>
      </div>
    </div>}

    <dl className="prepaid-summary">
      <div><dt>Amount</dt><dd>{inrExact(amountPaise)}</dd></div>
      <div><dt>Plan</dt><dd>{p.plan_name} · {p.days} day{p.days === 1 ? '' : 's'}</dd></div>
      <div><dt>Status</dt><dd>{STATUS_LABELS[p.status] || p.status}</dd></div>
      <div><dt>Reference</dt><dd className="mono">{p.ref}</dd></div>
      <div><dt>UPI ID</dt><dd>{upiId || '—'}</dd></div>
      <div><dt>UTR</dt><dd className="mono">{p.upi_ref || '—'}</dd></div>
      <div><dt>Created</dt><dd>{fmtDateTime(p.created_at)}</dd></div>
      {p.customer_reported_at && <div><dt>Marked paid</dt><dd>{fmtDateTime(p.customer_reported_at)}</dd></div>}
      {p.verified_at && <div><dt>Verified</dt><dd>{fmtDateTime(p.verified_at)}</dd></div>}
      {p.rejected_at && <div><dt>Rejected</dt><dd>{fmtDateTime(p.rejected_at)}</dd></div>}
      {p.refunded_at && <div><dt>Refunded</dt><dd>{fmtDateTime(p.refunded_at)}</dd></div>}
      {p.customer_note && <div className="wide"><dt>Your note</dt><dd>{p.customer_note}</dd></div>}
    </dl>
  </div>
}
