/**
 * AppStateContext.jsx — Global application state (non-auth)
 *
 * Hydrates the logged-in user's persisted fraud analysis history from
 * GET /api/fraud/my-results on login/mount and keeps stats, alerts, and
 * charts synchronized dynamically in real time.
 */

import React, {
  createContext, useContext, useState,
  useCallback, useEffect, useMemo,
} from 'react';
import { normalizeTxRecord } from '../utils/formatters';
import { getMyFraudResults } from '../api/fraudApi';
import { useOptionalAuth } from './AuthContext';

const AppStateContext = createContext(null);

const MAX_HISTORY = 100;
const MAX_ALERTS  = 30;

function deriveStats(list) {
  let safe = 0;
  let blocked = 0;
  let review = 0;
  list.forEach((t) => {
    const fs = t?.fraudStatus;
    if (fs === 'SAFE') safe += 1;
    else if (fs === 'FRAUD') blocked += 1;
    else if (fs === 'REVIEW') review += 1;
  });
  return { safe, blocked, review, total: list.length };
}

function mergeTxRecords(existing, incoming) {
  const byId = new Map();
  incoming.forEach((item) => {
    if (item?.transactionId) byId.set(item.transactionId, item);
  });
  existing.forEach((item) => {
    if (!item?.transactionId) return;
    const backendItem = byId.get(item.transactionId);
    if (backendItem) {
      byId.set(item.transactionId, {
        ...item,
        ...backendItem,
        amount: backendItem.amount || item.amount || 0,
        payeeUpiId: backendItem.payeeUpiId || item.payeeUpiId || null,
        submittedAt: item.submittedAt || backendItem.submittedAt,
        timestamp: item.timestamp || backendItem.timestamp,
      });
    } else {
      byId.set(item.transactionId, item);
    }
  });
  return Array.from(byId.values())
    .sort((a, b) => new Date(b.timestamp || b.analyzedAt || 0) - new Date(a.timestamp || a.analyzedAt || 0))
    .slice(0, MAX_HISTORY);
}

export function AppStateProvider({ children }) {
  const auth = useOptionalAuth();
  const userEmail = auth?.user?.email || null;

  const [txHistory,    setTxHistory]    = useState([]);
  const [alerts,       setAlerts]       = useState([]);
  const [unreadAlerts, setUnreadAlerts] = useState(0);
  const [balanceRefreshKey, setBalanceRefreshKey] = useState(0);
  const [historyLoading, setHistoryLoading]       = useState(false);

  const stats = useMemo(() => deriveStats(txHistory), [txHistory]);

  const syncHistory = useCallback(async () => {
    if (!userEmail) return [];
    setHistoryLoading(true);
    try {
      const results = await getMyFraudResults();
      const normalized = Array.isArray(results)
        ? results.map((r) => normalizeTxRecord(r, r)).filter((r) => r.transactionId)
        : [];
      setTxHistory((prev) => mergeTxRecords(prev, normalized));
      setAlerts((prev) => {
        const next = [...prev];
        normalized.forEach((item) => {
          if ((item.fraudStatus === 'FRAUD' || item.fraudStatus === 'REVIEW')
              && !next.some((a) => a.transactionId === item.transactionId)) {
            next.push({
              id: item.transactionId,
              transactionId: item.transactionId,
              fraudStatus: item.fraudStatus,
              amount: item.amount,
              payeeUpiId: item.payeeUpiId,
              reason: item.reason || (item.fraudStatus === 'FRAUD' ? 'Fraud detected' : 'Flagged for review'),
              detectionLayer: item.detectionLayer || 'RULE_BASED',
              confidenceScore: item.confidenceScore ?? null,
              timestamp: item.timestamp || item.analyzedAt || new Date().toISOString(),
              read: true,
            });
          }
        });
        return next
          .sort((a, b) => new Date(b.timestamp || 0) - new Date(a.timestamp || 0))
          .slice(0, MAX_ALERTS);
      });
      return normalized;
    } catch {
      return [];
    } finally {
      setHistoryLoading(false);
    }
  }, [userEmail]);

  useEffect(() => {
    if (userEmail) {
      syncHistory();
    } else {
      setTxHistory([]);
      setAlerts([]);
      setUnreadAlerts(0);
    }
  }, [userEmail, syncHistory]);

  const recordTransaction = useCallback((txRecord) => {
    const normalized = normalizeTxRecord(txRecord, txRecord);

    setTxHistory((prev) => {
      const idx = prev.findIndex((t) => t.transactionId === normalized.transactionId);
      if (idx >= 0) {
        const updated = [...prev];
        updated[idx] = {
          ...prev[idx],
          ...normalized,
          amount: normalized.amount || prev[idx].amount || 0,
          payeeUpiId: normalized.payeeUpiId || prev[idx].payeeUpiId || null,
          timestamp: prev[idx].timestamp || normalized.timestamp,
        };
        return updated;
      }
      return [normalized, ...prev].slice(0, MAX_HISTORY);
    });

    if (normalized.fraudStatus === 'FRAUD' || normalized.fraudStatus === 'REVIEW') {
      const alert = {
        id:              crypto.randomUUID ? crypto.randomUUID() : Date.now().toString(),
        transactionId:   normalized.transactionId,
        fraudStatus:     normalized.fraudStatus,
        amount:          normalized.amount,
        payeeUpiId:      normalized.payeeUpiId,
        reason:          normalized.reason || (normalized.fraudStatus === 'FRAUD' ? 'Fraud detected' : 'Flagged for review'),
        detectionLayer:  normalized.detectionLayer || 'RULE_BASED',
        confidenceScore: normalized.confidenceScore ?? null,
        timestamp:       normalized.timestamp || new Date().toISOString(),
        read:            false,
      };
      setAlerts((prev) => {
        if (prev.some((a) => a.transactionId === normalized.transactionId)) return prev;
        setUnreadAlerts((n) => n + 1);
        return [alert, ...prev].slice(0, MAX_ALERTS);
      });
    }
  }, []);

  const markAlertsRead = useCallback(() => {
    setAlerts((prev) => prev.map((a) => ({ ...a, read: true })));
    setUnreadAlerts(0);
  }, []);

  const refreshBalance = useCallback(() => {
    setBalanceRefreshKey((key) => key + 1);
  }, []);

  const pushAlert = useCallback((alert) => {
    setAlerts((prev) => {
      if (prev.some((a) => a.transactionId === alert.transactionId)) return prev;
      setUnreadAlerts((n) => n + 1);
      return [alert, ...prev].slice(0, MAX_ALERTS);
    });
  }, []);

  const pushSimulatedAlert = useCallback((override = {}) => {
    const scenarios = [
      { fraudStatus: 'FRAUD',  reason: 'Amount exceeds ₹10,000 threshold', detectionLayer: 'RULE_BASED', confidenceScore: 0.92, amount: 15000 },
      { fraudStatus: 'FRAUD',  reason: 'Transaction from unknown location: Antarctica', detectionLayer: 'RULE_BASED', confidenceScore: 0.88, amount: 7500 },
      { fraudStatus: 'REVIEW', reason: 'New device detected — Samsung-Galaxy-A54', detectionLayer: 'AI', confidenceScore: 0.52, amount: 4200 },
      { fraudStatus: 'FRAUD',  reason: 'Impossible travel: Delhi → London within 3 minutes', detectionLayer: 'REDIS_HISTORY', confidenceScore: 0.97, amount: 9999 },
      { fraudStatus: 'REVIEW', reason: 'AI confidence borderline (0.48): unusual spending pattern', detectionLayer: 'AI', confidenceScore: 0.48, amount: 3300 },
    ];
    const base = scenarios[Math.floor(Math.random() * scenarios.length)];
    const alert = {
      id:            crypto.randomUUID ? crypto.randomUUID() : Date.now().toString(),
      transactionId: 'SIM-' + Math.random().toString(36).slice(2, 8).toUpperCase(),
      timestamp:     new Date().toISOString(),
      read:          false,
      payeeUpiId:    'merchant@upi',
      ...base,
      ...override,
    };
    setAlerts((prev) => [alert, ...prev].slice(0, MAX_ALERTS));
    setUnreadAlerts((n) => n + 1);
    return alert;
  }, []);

  const clearAppState = useCallback(() => {
    setTxHistory([]);
    setAlerts([]);
    setUnreadAlerts(0);
  }, []);

  return (
    <AppStateContext.Provider value={{
      txHistory, stats, historyLoading, syncHistory,
      balanceRefreshKey,
      alerts, unreadAlerts,
      recordTransaction, markAlertsRead, refreshBalance,
      pushAlert, pushSimulatedAlert, clearAppState,
    }}>
      {children}
    </AppStateContext.Provider>
  );
}

export function useAppState() {
  const ctx = useContext(AppStateContext);
  if (!ctx) throw new Error('useAppState must be used inside <AppStateProvider>');
  return ctx;
}
