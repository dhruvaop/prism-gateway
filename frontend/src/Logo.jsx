import { useId } from 'react'

/**
 * Prism mark: a refracting glass triangle with a clean spectrum.
 * The public wordmark is shared by the marketing site, auth, and console.
 */
export default function Logo({ size = 36, wordmark = true, subtitle = 'AI GATEWAY', className = '' }) {
  const uid = useId().replace(/[^a-zA-Z0-9]/g, '')
  const glass = `prism-glass-${uid}`
  const beam = `prism-beam-${uid}`

  return (
    <span className={`prism-logo ${className}`.trim()}>
      <span className="prism-logo-mark" style={{ width: size, height: size }}>
        <svg viewBox="0 0 48 48" role="img" aria-label="Prism" className="h-full w-full overflow-visible">
          <defs>
            <linearGradient id={glass} x1="8" y1="44" x2="42" y2="4" gradientUnits="userSpaceOnUse">
              <stop stopColor="#5eead4" />
              <stop offset=".55" stopColor="#7dd3fc" />
              <stop offset="1" stopColor="#c4b5fd" />
            </linearGradient>
            <linearGradient id={beam} x1="2" y1="24" x2="20" y2="24" gradientUnits="userSpaceOnUse">
              <stop stopColor="#f8fafc" stopOpacity="0" />
              <stop offset="1" stopColor="#f8fafc" />
            </linearGradient>
          </defs>
          <path d="M24 4.8 44.2 41H3.8L24 4.8Z" fill="#0f1a2b" stroke={`url(#${glass})`} strokeWidth="2.2" strokeLinejoin="round" />
          <path d="M24 10.5 37.5 35.5H10.5L24 10.5Z" fill={`url(#${glass})`} fillOpacity=".14" />
          <path d="M2 24h18" stroke={`url(#${beam})`} strokeWidth="2" strokeLinecap="round" />
          <g strokeLinecap="round" strokeWidth="2">
            <path d="M27.5 25.5 43 16.5" stroke="#5eead4" />
            <path d="M27.5 26.5 44.5 26.5" stroke="#7dd3fc" />
            <path d="M27.5 27.5 43 36.5" stroke="#c4b5fd" />
          </g>
          <circle cx="25.5" cy="26.5" r="2.1" fill="#f8fafc" />
        </svg>
      </span>
      {wordmark && (
        <span className="prism-logo-copy">
          <b className="prism-logo-word">prism</b>
          <small className="prism-logo-sub">{subtitle}</small>
        </span>
      )}
    </span>
  )
}
