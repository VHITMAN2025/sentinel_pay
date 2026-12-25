/**
 * Analytics.jsx — Live User Fraud Intelligence Analytics
 *
 * Syncs with the authenticated user's persisted fraud analysis history
 * from GET /api/fraud/my-results and updates dynamically with new payments.
 *
 * Sections:
 *  1. KPI Summary Cards        — Total, Safe, Blocked, Review, Fraud Rate, Avg Risk
 *  2. Transactions Over Time   — AreaChart (5-min Live 60m OR Hourly 12h)
 *  3. Verdict Distribution     — PieChart donut
 *  4. Risk Score Distribution  — BarChart histogram (0–9% … 90–100%)
 *  5. Detection Layer Breakdown — Horizontal BarChart (all detection layers)
 */

import React, { useEffect, useMemo, useState } from 'react';
import {
  Box, Typography, Grid, Card, CardContent, Chip, Alert,
  Button, ToggleButton, ToggleButtonGroup,
} from '@mui/material';
import BarChartIcon from '@mui/icons-material/BarChart';
import RefreshIcon  from '@mui/icons-material/Refresh';
import {
  AreaChart, Area, BarChart, Bar, PieChart, Pie, Cell,
  XAxis, YAxis, CartesianGrid, Tooltip as RTooltip,
  Legend, ResponsiveContainer,
} from 'recharts';
import { format, subHours } from 'date-fns';
import { useAppState } from '../context/AppStateContext';

const COLORS = {
  safe:    '#4caf50',
  blocked: '#f44336',
  review:  '#ff9800',
  ai:      '#1a237e',
  rule:    '#00acc1',
};

function KpiCard({ label, value, color = 'primary', sub }) {
  return (
    <Card elevation={0} sx={{ border: '1px solid', borderColor: 'divider', borderRadius: 2, height: '100%' }}>
      <CardContent sx={{ p: 2 }}>
        <Typography variant="caption" color="text.secondary" fontWeight={600} sx={{ textTransform: 'uppercase', letterSpacing: 0.5 }}>
          {label}
        </Typography>
        <Typography variant="h4" fontWeight={900} color={`${color}.main`} lineHeight={1.1} mt={0.5}>
          {value}
        </Typography>
        {sub && (
          <Typography variant="caption" color="text.secondary" mt={0.5} display="block">{sub}</Typography>
        )}
      </CardContent>
    </Card>
  );
}

function CustomTooltip({ active, payload, label }) {
  if (!active || !payload?.length) return null;
  return (
    <Box sx={{ bgcolor: 'background.paper', border: '1px solid', borderColor: 'divider', borderRadius: 1, p: 1.5, minWidth: 140 }}>
      {label && <Typography variant="caption" fontWeight={700} display="block" mb={0.5}>{label}</Typography>}
      {payload.map((p, i) => (
        <Box key={i} sx={{ display: 'flex', alignItems: 'center', gap: 0.5 }}>
          <Box sx={{ width: 8, height: 8, borderRadius: '50%', bgcolor: p.color }} />
          <Typography variant="caption">{p.name}: <strong>{p.value}</strong></Typography>
        </Box>
      ))}
    </Box>
  );
}

function resolveTxTimestamp(tx) {
  const raw = tx.timestamp || tx.submittedAt || tx.analyzedAt;
  if (!raw) return null;
  const d = new Date(String(raw).replace(' ', 'T'));
  return Number.isNaN(d.getTime()) ? null : d;
}

function buildTimelineData(txHistory, windowMode) {
  const now = new Date();

  if (windowMode === '60m') {
    const bucketMs = 5 * 60 * 1000;
    const slotCount = 12;
    const startMs = now.getTime() - (slotCount - 1) * bucketMs;
    const slots = Array.from({ length: slotCount }, (_, i) => {
      const slotDate = new Date(startMs + i * bucketMs);
      return {
        hour: format(slotDate, 'HH:mm'),
        start: slotDate.getTime() - bucketMs / 2,
        end: slotDate.getTime() + bucketMs / 2,
        safe: 0,
        blocked: 0,
        review: 0,
        total: 0,
      };
    });

    txHistory.forEach((tx) => {
      const d = resolveTxTimestamp(tx);
      if (!d) return;
      const tMs = d.getTime();
      if (tMs < slots[0].start) return;
      let idx = slots.findIndex((s) => tMs >= s.start && tMs < s.end);
      if (idx === -1) idx = slots.length - 1;
      const fs = tx.fraudStatus || tx.status;
      slots[idx].total += 1;
      if (fs === 'SAFE') slots[idx].safe += 1;
      if (fs === 'FRAUD') slots[idx].blocked += 1;
      if (fs === 'REVIEW') slots[idx].review += 1;
    });
    return slots;
  }

  const slots = Array.from({ length: 13 }, (_, i) => {
    const h = subHours(now, 12 - i);
    const start = new Date(h);
    start.setMinutes(0, 0, 0);
    return {
      hour: format(start, 'HH:00'),
      start: start.getTime(),
      end: start.getTime() + 60 * 60 * 1000,
      safe: 0,
      blocked: 0,
      review: 0,
      total: 0,
    };
  });

  txHistory.forEach((tx) => {
    const d = resolveTxTimestamp(tx);
    if (!d) return;
    const tMs = d.getTime();
    let idx = slots.findIndex((s) => tMs >= s.start && tMs < s.end);
    if (idx === -1) {
      if (tMs >= slots[slots.length - 1].end) idx = slots.length - 1;
      else return;
    }
    const fs = tx.fraudStatus || tx.status;
    slots[idx].total += 1;
    if (fs === 'SAFE') slots[idx].safe += 1;
    if (fs === 'FRAUD') slots[idx].blocked += 1;
    if (fs === 'REVIEW') slots[idx].review += 1;
  });

  return slots;
}

function buildPieData(stats) {
  return [
    { name: 'Safe',    value: stats.safe,    color: COLORS.safe },
    { name: 'Blocked', value: stats.blocked, color: COLORS.blocked },
    { name: 'Review',  value: stats.review,  color: COLORS.review },
  ].filter((d) => d.value > 0);
}

function buildRiskHistogram(txHistory) {
  const buckets = Array.from({ length: 10 }, (_, i) => ({
    range: `${i * 10}–${i * 10 + 9}%`,
    count: 0,
    color: i >= 6 ? COLORS.blocked : i >= 4 ? COLORS.review : COLORS.safe,
  }));
  txHistory.forEach((tx) => {
    const score = tx.confidenceScore;
    if (typeof score !== 'number' || !Number.isFinite(score)) return;
    const idx = Math.min(Math.max(Math.floor(score * 10), 0), 9);
    buckets[idx].count += 1;
  });
  return buckets;
}

const LAYER_META = [
  { key: 'RULE_BASED',            name: 'Rule Engine',     fill: COLORS.rule },
  { key: 'UPI_PHISHING_DETECTOR', name: 'Phishing Guard',  fill: '#e91e63' },
  { key: 'MULE_SURGE_DETECTOR',   name: 'Mule Surge',      fill: '#d84315' },
  { key: 'COLD_START_DETECTOR',   name: 'Cold-Start',      fill: '#fb8c00' },
  { key: 'ADMIN_BLOCKLIST',       name: 'Blocklist',       fill: '#b71c1c' },
  { key: 'REDIS_HISTORY',         name: 'Behaviour Hist.', fill: '#7c4dff' },
  { key: 'AI',                    name: 'AI (Gemini)',     fill: COLORS.ai },
  { key: 'AI_FALLBACK',           name: 'AI Fallback',     fill: '#546e7a' },
  { key: 'LOCAL_FALLBACK',        name: 'Local Risk',      fill: '#00838f' },
];

function buildLayerData(txHistory) {
  const counts = {};
  txHistory.forEach((tx) => {
    const layer = tx.detectionLayer;
    if (layer) counts[layer] = (counts[layer] || 0) + 1;
  });

  const knownKeys = new Set(LAYER_META.map((m) => m.key));
  const rows = LAYER_META
    .map((meta) => ({ name: meta.name, value: counts[meta.key] || 0, fill: meta.fill }))
    .filter((d) => d.value > 0);

  Object.entries(counts).forEach(([key, value]) => {
    if (!knownKeys.has(key) && value > 0) {
      rows.push({ name: key, value, fill: '#607d8b' });
    }
  });

  return rows;
}

function PieLabel({ cx, cy, midAngle, innerRadius, outerRadius, percent }) {
  if (percent < 0.05) return null;
  const RADIAN = Math.PI / 180;
  const radius = innerRadius + (outerRadius - innerRadius) * 0.5;
  const x = cx + radius * Math.cos(-midAngle * RADIAN);
  const y = cy + radius * Math.sin(-midAngle * RADIAN);
  return (
    <text x={x} y={y} fill="white" textAnchor="middle" dominantBaseline="central" fontSize={11} fontWeight={700}>
      {(percent * 100).toFixed(0)}%
    </text>
  );
}

export default function Analytics() {
  const { stats, txHistory, syncHistory, historyLoading } = useAppState();
  const [windowMode, setWindowMode] = useState('auto');

  useEffect(() => {
    if (syncHistory) syncHistory();
  }, [syncHistory]);

  const effectiveMode = useMemo(() => {
    if (windowMode !== 'auto') return windowMode;
    const now = Date.now();
    const dates = txHistory.map(resolveTxTimestamp).filter(Boolean);
    if (dates.length > 0 && dates.every((d) => (now - d.getTime()) <= 60 * 60 * 1000)) {
      return '60m';
    }
    return '12h';
  }, [windowMode, txHistory]);

  const fraudRate = stats.total > 0 ? ((stats.blocked / stats.total) * 100).toFixed(1) : 0;
  const averageRisk = useMemo(() => {
    const scores = txHistory
      .map((tx) => tx.confidenceScore)
      .filter((s) => typeof s === 'number' && Number.isFinite(s));
    if (!scores.length) return '—';
    return ((scores.reduce((a, b) => a + b, 0) / scores.length) * 100).toFixed(0) + '%';
  }, [txHistory]);

  const timelineData = useMemo(() => buildTimelineData(txHistory, effectiveMode), [txHistory, effectiveMode]);
  const pieData      = useMemo(() => buildPieData(stats),          [stats]);
  const histogram    = useMemo(() => buildRiskHistogram(txHistory), [txHistory]);
  const layerData    = useMemo(() => buildLayerData(txHistory),     [txHistory]);

  return (
    <Box>
      <Box sx={{ display: 'flex', alignItems: 'center', gap: 1.5, mb: 3, flexWrap: 'wrap' }}>
        <BarChartIcon color="primary" sx={{ fontSize: 32 }} />
        <Box>
          <Typography variant="h5" fontWeight={700} lineHeight={1}>Analytics</Typography>
          <Typography variant="caption" color="text.secondary">
            Live fraud intelligence overview synced from your transaction history
          </Typography>
        </Box>
        <Box sx={{ ml: 'auto', display: 'flex', alignItems: 'center', gap: 1 }}>
          <Chip label={`${stats.total} transactions`} size="small" color={stats.total > 0 ? 'primary' : 'default'} />
          <Button
            size="small"
            variant="outlined"
            startIcon={<RefreshIcon />}
            disabled={historyLoading}
            onClick={() => syncHistory && syncHistory()}
          >
            {historyLoading ? 'Syncing...' : 'Sync History'}
          </Button>
        </Box>
      </Box>

      {stats.total === 0 && (
        <Alert severity="info" sx={{ mb: 3, borderRadius: 2 }}>
          No transactions found in your recent history yet. Submit a payment via the Dashboard to populate all charts live.
        </Alert>
      )}

      <Grid container spacing={2} mb={3}>
        <Grid item xs={6} sm={4} md={2}>
          <KpiCard label="Total" value={stats.total} color="primary" />
        </Grid>
        <Grid item xs={6} sm={4} md={2}>
          <KpiCard label="Safe" value={stats.safe} color="success" />
        </Grid>
        <Grid item xs={6} sm={4} md={2}>
          <KpiCard label="Blocked" value={stats.blocked} color="error" />
        </Grid>
        <Grid item xs={6} sm={4} md={2}>
          <KpiCard label="Under Review" value={stats.review} color="warning" />
        </Grid>
        <Grid item xs={6} sm={4} md={2}>
          <KpiCard label="Fraud Rate" value={`${fraudRate}%`} color={Number(fraudRate) > 20 ? 'error' : 'success'} sub="of total analysed" />
        </Grid>
        <Grid item xs={6} sm={4} md={2}>
          <KpiCard label="Avg Risk Estimate" value={averageRisk} color="info" sub="mean estimated fraud risk" />
        </Grid>
      </Grid>

      <Grid container spacing={3} mb={3}>
        <Grid item xs={12} md={8}>
          <Card elevation={0} sx={{ border: '1px solid', borderColor: 'divider', borderRadius: 2, p: 2, height: '100%' }}>
            <Box sx={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', mb: 1, flexWrap: 'wrap', gap: 1 }}>
              <Box>
                <Typography variant="subtitle1" fontWeight={700}>Transactions Over Time</Typography>
                <Typography variant="caption" color="text.secondary">
                  {effectiveMode === '60m' ? 'Last 60 minutes (5-minute intervals)' : 'Last 12 hours, bucketed by hour'}
                </Typography>
              </Box>
              <ToggleButtonGroup
                size="small"
                exclusive
                value={effectiveMode}
                onChange={(_, val) => val && setWindowMode(val)}
              >
                <ToggleButton value="60m">Last 60m</ToggleButton>
                <ToggleButton value="12h">Last 12h</ToggleButton>
              </ToggleButtonGroup>
            </Box>
            <ResponsiveContainer width="100%" height={240}>
              <AreaChart data={timelineData} margin={{ top: 16, right: 8, left: -20, bottom: 0 }}>
                <defs>
                  <linearGradient id="gradSafe" x1="0" y1="0" x2="0" y2="1">
                    <stop offset="5%"  stopColor={COLORS.safe}    stopOpacity={0.3} />
                    <stop offset="95%" stopColor={COLORS.safe}    stopOpacity={0}   />
                  </linearGradient>
                  <linearGradient id="gradBlocked" x1="0" y1="0" x2="0" y2="1">
                    <stop offset="5%"  stopColor={COLORS.blocked} stopOpacity={0.3} />
                    <stop offset="95%" stopColor={COLORS.blocked} stopOpacity={0}   />
                  </linearGradient>
                  <linearGradient id="gradReview" x1="0" y1="0" x2="0" y2="1">
                    <stop offset="5%"  stopColor={COLORS.review}  stopOpacity={0.3} />
                    <stop offset="95%" stopColor={COLORS.review}  stopOpacity={0}   />
                  </linearGradient>
                </defs>
                <CartesianGrid strokeDasharray="3 3" stroke="rgba(0,0,0,0.06)" />
                <XAxis dataKey="hour" tick={{ fontSize: 11 }} />
                <YAxis tick={{ fontSize: 11 }} allowDecimals={false} />
                <RTooltip content={<CustomTooltip />} />
                <Legend />
                <Area type="monotone" dataKey="safe"    name="Safe"    stroke={COLORS.safe}    fill="url(#gradSafe)"    strokeWidth={2} />
                <Area type="monotone" dataKey="blocked" name="Blocked" stroke={COLORS.blocked} fill="url(#gradBlocked)" strokeWidth={2} />
                <Area type="monotone" dataKey="review"  name="Review"  stroke={COLORS.review}  fill="url(#gradReview)"  strokeWidth={2} />
              </AreaChart>
            </ResponsiveContainer>
          </Card>
        </Grid>

        <Grid item xs={12} md={4}>
          <Card elevation={0} sx={{ border: '1px solid', borderColor: 'divider', borderRadius: 2, p: 2, height: '100%' }}>
            <Typography variant="subtitle1" fontWeight={700} mb={0.5}>Verdict Distribution</Typography>
            <Typography variant="caption" color="text.secondary">User history totals</Typography>
            {pieData.length === 0 ? (
              <Box sx={{ display: 'flex', alignItems: 'center', justifyContent: 'center', height: 200 }}>
                <Typography variant="body2" color="text.disabled">No data yet</Typography>
              </Box>
            ) : (
              <ResponsiveContainer width="100%" height={220}>
                <PieChart>
                  <Pie
                    data={pieData}
                    cx="50%"
                    cy="50%"
                    innerRadius={55}
                    outerRadius={90}
                    dataKey="value"
                    labelLine={false}
                    label={PieLabel}
                  >
                    {pieData.map((d, i) => (
                      <Cell key={i} fill={d.color} />
                    ))}
                  </Pie>
                  <RTooltip content={<CustomTooltip />} />
                  <Legend />
                </PieChart>
              </ResponsiveContainer>
            )}
          </Card>
        </Grid>
      </Grid>

      <Grid container spacing={3}>
        <Grid item xs={12} md={7}>
          <Card elevation={0} sx={{ border: '1px solid', borderColor: 'divider', borderRadius: 2, p: 2 }}>
            <Typography variant="subtitle1" fontWeight={700} mb={0.5}>Risk Score Distribution</Typography>
            <Typography variant="caption" color="text.secondary">Estimated fraud risk (0–100%)</Typography>
            <ResponsiveContainer width="100%" height={220}>
              <BarChart data={histogram} margin={{ top: 16, right: 8, left: -20, bottom: 0 }}>
                <CartesianGrid strokeDasharray="3 3" stroke="rgba(0,0,0,0.06)" />
                <XAxis dataKey="range" tick={{ fontSize: 10 }} />
                <YAxis tick={{ fontSize: 11 }} allowDecimals={false} />
                <RTooltip content={<CustomTooltip />} />
                <Bar dataKey="count" name="Transactions" radius={[4, 4, 0, 0]}>
                  {histogram.map((d, i) => (
                    <Cell key={i} fill={d.color} />
                  ))}
                </Bar>
              </BarChart>
            </ResponsiveContainer>
          </Card>
        </Grid>

        <Grid item xs={12} md={5}>
          <Card elevation={0} sx={{ border: '1px solid', borderColor: 'divider', borderRadius: 2, p: 2 }}>
            <Typography variant="subtitle1" fontWeight={700} mb={0.5}>Detection Layer Breakdown</Typography>
            <Typography variant="caption" color="text.secondary">Which layer evaluated each transaction</Typography>
            {layerData.length === 0 ? (
              <Box sx={{ display: 'flex', alignItems: 'center', justifyContent: 'center', height: 180 }}>
                <Typography variant="body2" color="text.disabled">No analysed transactions yet</Typography>
              </Box>
            ) : (
              <ResponsiveContainer width="100%" height={200}>
                <BarChart data={layerData} layout="vertical" margin={{ top: 8, right: 16, left: 0, bottom: 0 }}>
                  <CartesianGrid strokeDasharray="3 3" horizontal={false} />
                  <XAxis type="number" tick={{ fontSize: 11 }} allowDecimals={false} />
                  <YAxis type="category" dataKey="name" tick={{ fontSize: 11 }} width={110} />
                  <RTooltip content={<CustomTooltip />} />
                  <Bar dataKey="value" name="Count" radius={[0, 4, 4, 0]}>
                    {layerData.map((d, i) => (
                      <Cell key={i} fill={d.fill} />
                    ))}
                  </Bar>
                </BarChart>
              </ResponsiveContainer>
            )}
          </Card>
        </Grid>
      </Grid>
    </Box>
  );
}
