import { toStringList } from '../listValue.js'

/** Models a chat account may pick. Handles both API payload shapes. */
export function chatAllowlist(user) {
  return toStringList(user?.model_allowlist)
}

/** Verification is only offered when the account's plan enables it. */
export function chatCanVerify(user) {
  return toStringList(user?.verify_models).length > 0
}
