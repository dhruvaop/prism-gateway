import React from 'react'
import { createRoot } from 'react-dom/client'
import ChatApp from './ChatApp.jsx'
import BetaBanner from '../BetaBanner.jsx'
import './chat.css'
import './chat-extra.css'
import './chat-auth.css'
import '../product.css'

createRoot(document.getElementById('root')).render(<React.StrictMode><BetaBanner /><ChatApp /></React.StrictMode>)
