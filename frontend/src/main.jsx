import React from 'react'
import { createRoot } from 'react-dom/client'
import App from './App.jsx'
import BetaBanner from './BetaBanner.jsx'
import './styles.css'
import './product.css'
createRoot(document.getElementById('root')).render(<React.StrictMode><BetaBanner /><App /></React.StrictMode>)
