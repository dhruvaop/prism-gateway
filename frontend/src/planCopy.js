// Single source for plan numbers shown in customer-facing copy. The pricing
// test compares these values with backend/src/main/resources/application.properties
// so the landing page and the amounts Razorpay actually charges cannot drift.

export const PLAN_FEES_PAISE = {
  pro: 49900,
  enterprise: 199900,
}

export const PLAN_INCLUDED_REQUESTS = {
  pro: 5000,
  enterprise: 50000,
}

export const OVERAGE_PRICING = {
  amountPaise: 4900,
  requests: 1000,
}

const inrFormatter = new Intl.NumberFormat('en-IN', { maximumFractionDigits: 0 })
const countFormatter = new Intl.NumberFormat('en-IN')

export function formatRupees(amount) {
  return `₹${inrFormatter.format(Math.round(Number(amount) || 0))}`
}

export function formatInr(paise) {
  return formatRupees((Number(paise) || 0) / 100)
}

export function formatCount(value) {
  return countFormatter.format(Math.round(Number(value) || 0))
}
