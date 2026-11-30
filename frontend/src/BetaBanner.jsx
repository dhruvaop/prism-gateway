import { APP_VERSION } from './version.js'
import './beta.css'

export default function BetaBanner() {
  return <div className="beta-banner" role="status" aria-label="Beta version information">
    <span className="beta-tag">BETA</span>
    <span className="beta-text">This product is in BETA</span>
    <span className="beta-dot" aria-hidden="true">·</span>
    <span className="beta-version">Version {APP_VERSION}</span>
  </div>
}
