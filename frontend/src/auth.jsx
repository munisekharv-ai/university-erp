import { createContext, useCallback, useContext, useEffect, useState } from 'react'
import { api, setUnauthorizedHandler, tokenStore } from './api'

const AuthContext = createContext(null)

export function AuthProvider({ children }) {
  const [user, setUser] = useState(null)
  const [loading, setLoading] = useState(!!tokenStore.get())

  const logout = useCallback(() => {
    tokenStore.clear()
    setUser(null)
  }, [])

  useEffect(() => {
    setUnauthorizedHandler(logout)
    if (!tokenStore.get()) return
    api('/auth/me').then(setUser).catch(logout).finally(() => setLoading(false))
  }, [logout])

  // Stores the token and user from a login or password-change response.
  const applySession = useCallback((res) => {
    tokenStore.set(res.accessToken)
    setUser(res.user)
  }, [])

  const login = async (username, password) => {
    applySession(await api('/auth/login', { method: 'POST', body: { username, password } }))
  }

  const roles = new Set((user?.roles ?? []).map((r) => r.code))
  const hasRole = (...codes) => codes.some((c) => roles.has(c))

  return <AuthContext.Provider value={{ user, loading, login, logout, hasRole, applySession }}>{children}</AuthContext.Provider>
}

// eslint-disable-next-line react-refresh/only-export-components
export const useAuth = () => useContext(AuthContext)
