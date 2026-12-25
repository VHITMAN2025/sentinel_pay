/**
 * AuthContext.jsx — Production-Grade Auth State (V3)
 *
 * V3 upgrades over V2:
 *  - Stores refreshToken (from login/register API) in sessionStorage via storeRefreshToken()
 *  - clearRefreshToken() called on logout to wipe session
 *  - Token expiry checked on every app hydration (stale sessions cleared immediately)
 *  - Listens for 'sentinelpay:auth:expired' DOM event fired by axiosConfig (clean logout)
 *  - globalLoading and globalError exposed for app-wide UI
 *  - DOMPurify sanitises all stored user fields before rendering
 */

import React, {
  createContext, useContext, useState,
  useCallback, useEffect, useRef,
} from 'react';
import DOMPurify                        from 'dompurify';
import toast                            from 'react-hot-toast';
import {
  login as apiLogin,
  register as apiRegister,
  googleLogin as apiGoogleLogin,
} from '../api/authApi';
import { getMyAccountBlockStatus }      from '../api/fraudApi';
import { storeRefreshToken, clearRefreshToken }       from '../api/axiosConfig';

const DEFAULT_ADMIN_EMAILS = ['karthik@gmail.com', 'thoranika@gmail.com', 'deepika@gmail.com'];
export const ADMIN_EMAILS = (
  process.env.REACT_APP_ADMIN_EMAILS
    ? process.env.REACT_APP_ADMIN_EMAILS.split(',').map((e) => e.trim().toLowerCase()).filter(Boolean)
    : DEFAULT_ADMIN_EMAILS
);

// ── Storage keys ──────────────────────────────────────────────────────────────
const TOKEN_KEY = process.env.REACT_APP_TOKEN_KEY || 'sentinelpay_token';
const USER_KEY  = process.env.REACT_APP_USER_KEY  || 'sentinelpay_user';

// ── JWT helpers ───────────────────────────────────────────────────────────────

/**
 * Decode a JWT payload without crypto verification.
 * Server re-validates signature on every API call — this is CLIENT-SIDE only
 * for expiry detection and role-based UI branching.
 */
function decodeJwtPayload(token) {
  try {
    const base64Url = token.split('.')[1];
    const base64    = base64Url.replace(/-/g, '+').replace(/_/g, '/');
    const json      = decodeURIComponent(
      atob(base64)
        .split('')
        .map((c) => '%' + c.charCodeAt(0).toString(16).padStart(2, '0'))
        .join('')
    );
    return JSON.parse(json);
  } catch {
    return null;
  }
}

/** Returns true only if the JWT exp claim is > 30 seconds in the future. */
function isTokenValid(token) {
  if (!token) return false;
  const payload = decodeJwtPayload(token);
  if (!payload?.exp) return false;
  // 30-second grace window prevents "just expired" edge cases
  return payload.exp * 1000 > Date.now() - 30_000;
}

/** Extract ADMIN / USER role from the JWT payload. */
function extractRole(token) {
  const payload = decodeJwtPayload(token);
  if (!payload) return 'USER';
  const roles = payload.roles || payload.role || [];
  const arr   = Array.isArray(roles) ? roles : [roles];
  return arr.some((r) => r === 'ROLE_ADMIN' || r === 'ADMIN') ? 'ADMIN' : 'USER';
}

/** Sanitise user object fields to prevent stored-XSS. */
function sanitiseUser(raw) {
  if (!raw) return null;
  return {
    email: DOMPurify.sanitize(String(raw.email || '')),
    name:  DOMPurify.sanitize(String(raw.name  || '')),
    upiId: DOMPurify.sanitize(String(raw.upiId || '')),
    role:  raw.role || 'USER',
  };
}

// ── Context ───────────────────────────────────────────────────────────────────
const AuthContext = createContext(null);

const EMPTY_BLOCK_STATUS = {
  blocked: false,
  reason: '',
  blockedAt: '',
  blockedItem: '',
  linkedItem: '',
  message: '',
};

export function AuthProvider({ children }) {
  const [user,          setUser]          = useState(null);
  const [loading,       setLoading]       = useState(true);
  const [globalLoading, setGlobalLoading] = useState(false);
  const [globalError,   setGlobalError]   = useState(null);
  const [blockStatus,   setBlockStatus]   = useState(EMPTY_BLOCK_STATUS);

  // Ref so the expired-token listener always calls the latest logout function
  const logoutRef     = useRef(null);
  const wasBlockedRef = useRef(false);

  const checkAdminUser = (u) =>
    u?.role === 'ADMIN' && ADMIN_EMAILS.includes((u?.email || '').toLowerCase());

  const refreshBlockStatus = useCallback(async (targetUser) => {
    const activeUser = targetUser || user;
    if (!activeUser || checkAdminUser(activeUser)) {
      wasBlockedRef.current = false;
      setBlockStatus(EMPTY_BLOCK_STATUS);
      return EMPTY_BLOCK_STATUS;
    }

    try {
      const data = await getMyAccountBlockStatus(activeUser.upiId);
      if (data?.blocked) {
        const next = {
          blocked: true,
          reason: data.reason || 'Restricted by administrator',
          blockedAt: data.blockedAt || '',
          blockedItem: data.blockedItem || activeUser.email,
          linkedItem: data.linkedItem || activeUser.upiId || '',
          message: data.message || 'Your account has been restricted by an administrator.',
        };
        if (!wasBlockedRef.current) {
          toast.error(`Account Restricted: ${next.reason}. Only Contact Admin is allowed.`, { duration: 6000 });
        }
        wasBlockedRef.current = true;
        setBlockStatus(next);
        return next;
      }

      if (wasBlockedRef.current) {
        toast.success('Account restriction lifted by administrator. Full access restored!');
      }
      wasBlockedRef.current = false;
      setBlockStatus(EMPTY_BLOCK_STATUS);
      return EMPTY_BLOCK_STATUS;
    } catch {
      return null;
    }
  }, [user]);

  // ── Hydrate on mount ───────────────────────────────────────────────────────
  useEffect(() => {
    const token      = localStorage.getItem(TOKEN_KEY);
    const storedUser = localStorage.getItem(USER_KEY);

    if (token && storedUser && isTokenValid(token)) {
      try {
        const raw = JSON.parse(storedUser);
        raw.role  = extractRole(token);
        setUser(sanitiseUser(raw));
      } catch {
        clearStorage();
      }
    } else if (token) {
      // Token present but expired — wipe silently before first render
      clearStorage();
      clearRefreshToken();
    }

    setLoading(false);
  // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  // ── Listen for auth:expired event fired by axiosConfig ────────────────────
  useEffect(() => {
    const handleExpiry = () => {
      if (logoutRef.current) logoutRef.current();
    };
    window.addEventListener('sentinelpay:auth:expired', handleExpiry);
    return () => window.removeEventListener('sentinelpay:auth:expired', handleExpiry);
  }, []);

  // ── Storage helpers ────────────────────────────────────────────────────────
  function clearStorage() {
    localStorage.removeItem(TOKEN_KEY);
    localStorage.removeItem(USER_KEY);
  }

  /**
   * Persist a successful auth response.
   * Stores both access token (localStorage) and refresh token (sessionStorage).
   */
  const persistSession = (data) => {
    const role     = extractRole(data.token);
    const userData = sanitiseUser({
      email: data.email,
      name:  data.name,
      upiId: data.upiId,
      role,
    });
    localStorage.setItem(TOKEN_KEY, data.token);
    localStorage.setItem(USER_KEY,  JSON.stringify(userData));

    // Store refresh token if the backend returns one
    if (data.refreshToken) storeRefreshToken(data.refreshToken);

    setUser(userData);
    return userData;
  };

  // ── Login ──────────────────────────────────────────────────────────────────
  const login = useCallback(async (email, password) => {
    setGlobalLoading(true);
    setGlobalError(null);
    try {
      const data = await apiLogin({ email, password });
      return persistSession(data);
    } catch (err) {
      setGlobalError(err.message);
      throw err;
    } finally {
      setGlobalLoading(false);
    }
  // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  // ── Google Login ───────────────────────────────────────────────────────────
  const loginWithGoogle = useCallback(async (idToken) => {
    setGlobalLoading(true);
    setGlobalError(null);
    try {
      const data = await apiGoogleLogin(idToken);
      return persistSession(data);
    } catch (err) {
      setGlobalError(err.message);
      throw err;
    } finally {
      setGlobalLoading(false);
    }
  // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  // ── Register ───────────────────────────────────────────────────────────────
  const registerUser = useCallback(async (name, email, password) => {
    setGlobalLoading(true);
    setGlobalError(null);
    try {
      const data = await apiRegister({ name, email, password });
      return persistSession(data);
    } catch (err) {
      setGlobalError(err.message);
      throw err;
    } finally {
      setGlobalLoading(false);
    }
  // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  // ── Listen for account:blocked event fired by axiosConfig ─────────────────
  useEffect(() => {
    const handleAccountBlocked = (event) => {
      const detail = event?.detail || {};
      const reason = detail.reason || 'Restricted by administrator';
      if (!wasBlockedRef.current) {
        toast.error(`Account Restricted: ${reason}. Only Contact Admin is allowed.`, { duration: 6000 });
      }
      wasBlockedRef.current = true;
      setBlockStatus((prev) => ({
        ...prev,
        blocked: true,
        reason,
        message: detail.message || prev.message || `Your account has been restricted (${reason}).`,
      }));
    };
    window.addEventListener('sentinelpay:account:blocked', handleAccountBlocked);
    return () => window.removeEventListener('sentinelpay:account:blocked', handleAccountBlocked);
  }, []);

  // ── Hydrate / Poll account block status while logged in ────────────────────
  useEffect(() => {
    if (!user || checkAdminUser(user)) {
      wasBlockedRef.current = false;
      setBlockStatus(EMPTY_BLOCK_STATUS);
      return undefined;
    }

    refreshBlockStatus(user);
    const interval = setInterval(() => {
      refreshBlockStatus(user);
    }, 15_000);
    return () => clearInterval(interval);
  }, [user, refreshBlockStatus]);

  // ── Logout ─────────────────────────────────────────────────────────────────
  const logout = useCallback(() => {
    clearStorage();
    clearRefreshToken();
    wasBlockedRef.current = false;
    setBlockStatus(EMPTY_BLOCK_STATUS);
    setUser(null);
    setGlobalError(null);
  }, []);

  // Keep ref in sync with the latest logout closure
  useEffect(() => { logoutRef.current = logout; }, [logout]);

  // ── Update cached user (e.g. profile edits) ────────────────────────────────
  const updateUser = useCallback((updates) => {
    setUser((prev) => {
      const updated = sanitiseUser({ ...prev, ...updates });
      localStorage.setItem(USER_KEY, JSON.stringify(updated));
      return updated;
    });
  }, []);

  const clearGlobalError = useCallback(() => setGlobalError(null), []);

  const isAuthenticated = !!user;
  const isAdmin         = user?.role === 'ADMIN' && ADMIN_EMAILS.includes((user?.email || '').toLowerCase());
  const isBlocked       = Boolean(blockStatus?.blocked && !isAdmin);

  return (
    <AuthContext.Provider value={{
      user, isAuthenticated, isAdmin, isBlocked, blockStatus, loading,
      globalLoading, globalError, clearGlobalError,
      login, loginWithGoogle, registerUser, logout, updateUser, refreshBlockStatus,
    }}>
      {children}
    </AuthContext.Provider>
  );
}

export function useAuth() {
  const ctx = useContext(AuthContext);
  if (!ctx) throw new Error('useAuth must be used inside <AuthProvider>');
  return ctx;
}

export function useOptionalAuth() {
  return useContext(AuthContext);
}
