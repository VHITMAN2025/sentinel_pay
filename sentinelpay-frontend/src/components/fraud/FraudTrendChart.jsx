/**
 * FraudTrendChart.jsx — Recharts area chart of user's real fraud vs safe trend over time
 *
 * Driven dynamically by txHistory in AppStateContext (hydrated from backend history
 * plus live Dashboard submissions). Automatically chooses 5-minute slots when activity
 * is recent (ideal for live demos) or hourly slots across 12 hours.
 */

import React, { useMemo } from 'react';
import {
  ResponsiveContainer, AreaChart, Area,
  XAxis, YAxis, CartesianGrid, Tooltip, Legend,
} from 'recharts';
import { Box, Card, CardContent, Typography, Chip, useTheme } from '@mui/material';
import TrendingUpIcon from '@mui/icons-material/TrendingUp';
import { format, subHours } from 'date-fns';
import { useAppState } from '../../context/AppStateContext';

function parseTxDate(tx) {
  const raw = tx?.timestamp || tx?.analyzedAt || tx?.submittedAt;
  if (!raw) return null;
  const d = new Date(String(raw).replace(' ', 'T'));
  return Number.isNaN(d.getTime()) ? null : d;
}

function buildChartData(txHistory) {
  if (!txHistory || txHistory.length === 0) return { points: [], subtitle: 'Your transaction activity over time' };

  const now = new Date();
  const parsedDates = txHistory.map(parseTxDate).filter(Boolean);
  const allWithinLastHour = parsedDates.length > 0
    && parsedDates.every((d) => (now.getTime() - d.getTime()) <= 60 * 60 * 1000);

  if (allWithinLastHour) {
    // 12 x 5-minute buckets covering the last 60 minutes
    const slotCount = 12;
    const bucketMs = 5 * 60 * 1000;
    const startMs = now.getTime() - (slotCount - 1) * bucketMs;
    const slots = Array.from({ length: slotCount }, (_, i) => {
      const slotTime = new Date(startMs + i * bucketMs);
      return {
        time: format(slotTime, 'HH:mm'),
        start: slotTime.getTime() - bucketMs / 2,
        end: slotTime.getTime() + bucketMs / 2,
        safe: 0,
        blocked: 0,
        review: 0,
      };
    });

    txHistory.forEach((tx) => {
      const d = parseTxDate(tx) || now;
      const tMs = d.getTime();
      let idx = slots.findIndex((s) => tMs >= s.start && tMs < s.end);
      if (idx === -1) idx = slots.length - 1;
      const fs = tx.fraudStatus || tx.status;
      if (fs === 'SAFE') slots[idx].safe += 1;
      else if (fs === 'FRAUD') slots[idx].blocked += 1;
      else if (fs === 'REVIEW') slots[idx].review += 1;
    });

    return { points: slots, subtitle: 'Live 5-minute intervals (last 60 min)' };
  }

  // 13 hourly slots covering the last 12 hours
  const slots = Array.from({ length: 13 }, (_, i) => {
    const h = subHours(now, 12 - i);
    const start = new Date(h);
    start.setMinutes(0, 0, 0);
    return {
      time: format(start, 'HH:00'),
      hourStart: start.getTime(),
      hourEnd: start.getTime() + 60 * 60 * 1000,
      safe: 0,
      blocked: 0,
      review: 0,
    };
  });

  txHistory.forEach((tx) => {
    const d = parseTxDate(tx);
    if (!d) return;
    const tMs = d.getTime();
    let idx = slots.findIndex((s) => tMs >= s.hourStart && tMs < s.hourEnd);
    if (idx === -1) {
      if (tMs >= slots[slots.length - 1].hourEnd) idx = slots.length - 1;
      else return;
    }
    const fs = tx.fraudStatus || tx.status;
    if (fs === 'SAFE') slots[idx].safe += 1;
    else if (fs === 'FRAUD') slots[idx].blocked += 1;
    else if (fs === 'REVIEW') slots[idx].review += 1;
  });

  return { points: slots, subtitle: 'Hourly trend (last 12 hours)' };
}

const CustomTooltip = ({ active, payload, label }) => {
  if (!active || !payload?.length) return null;
  return (
    <Box sx={{ bgcolor: 'background.paper', border: '1px solid', borderColor: 'divider', borderRadius: 2, p: 1.5, minWidth: 140 }}>
      <Typography variant="caption" fontWeight={700} display="block" mb={0.5}>{label}</Typography>
      {payload.map((p) => (
        <Box key={p.dataKey} sx={{ display: 'flex', justifyContent: 'space-between', gap: 2 }}>
          <Typography variant="caption" color={p.color}>{p.name}</Typography>
          <Typography variant="caption" fontWeight={700}>{p.value}</Typography>
        </Box>
      ))}
    </Box>
  );
};

export default function FraudTrendChart() {
  const theme     = useTheme();
  const { txHistory, stats } = useAppState();
  const { points: data, subtitle } = useMemo(() => buildChartData(txHistory), [txHistory]);

  const fraudRate = stats.total > 0
    ? Math.round((stats.blocked / stats.total) * 100)
    : 0;

  return (
    <Card sx={{ height: '100%' }}>
      <CardContent sx={{ p: 3 }}>
        <Box sx={{ display: 'flex', justifyContent: 'space-between', alignItems: 'flex-start', mb: 2 }}>
          <Box sx={{ display: 'flex', alignItems: 'center', gap: 1 }}>
            <TrendingUpIcon color="primary" />
            <Box>
              <Typography variant="h6" fontWeight={700} lineHeight={1}>Fraud Trend</Typography>
              <Typography variant="caption" color="text.secondary">{subtitle}</Typography>
            </Box>
          </Box>
          <Box sx={{ display: 'flex', gap: 1, alignItems: 'center' }}>
            {stats.total > 0 && (
              <Chip label="Live history" size="small" variant="outlined" color="primary" />
            )}
            <Chip
              label={`${fraudRate}% fraud rate`}
              size="small"
              color={fraudRate > 20 ? 'error' : fraudRate > 10 ? 'warning' : 'success'}
            />
          </Box>
        </Box>

        {data.length === 0 ? (
          <Box sx={{ display: 'flex', flexDirection: 'column', alignItems: 'center', justifyContent: 'center', height: 240, textAlign: 'center', px: 2 }}>
            <Typography variant="body2" fontWeight={600} color="text.secondary">
              No trend points yet
            </Typography>
            <Typography variant="caption" color="text.disabled" sx={{ mt: 0.5 }}>
              Your live Safe, Blocked, and Review trends will plot here as soon as transactions exist.
            </Typography>
          </Box>
        ) : (
          <ResponsiveContainer width="100%" height={240}>
            <AreaChart data={data} margin={{ top: 4, right: 8, left: -20, bottom: 0 }}>
              <defs>
                <linearGradient id="safe_grad" x1="0" y1="0" x2="0" y2="1">
                  <stop offset="5%"  stopColor={theme.palette.success.main} stopOpacity={0.25} />
                  <stop offset="95%" stopColor={theme.palette.success.main} stopOpacity={0.02} />
                </linearGradient>
                <linearGradient id="fraud_grad" x1="0" y1="0" x2="0" y2="1">
                  <stop offset="5%"  stopColor={theme.palette.error.main} stopOpacity={0.3} />
                  <stop offset="95%" stopColor={theme.palette.error.main} stopOpacity={0.02} />
                </linearGradient>
                <linearGradient id="review_grad" x1="0" y1="0" x2="0" y2="1">
                  <stop offset="5%"  stopColor={theme.palette.warning.main} stopOpacity={0.25} />
                  <stop offset="95%" stopColor={theme.palette.warning.main} stopOpacity={0.02} />
                </linearGradient>
              </defs>
              <CartesianGrid strokeDasharray="3 3" stroke={theme.palette.grey[200]} />
              <XAxis dataKey="time" tick={{ fontSize: 11 }} />
              <YAxis tick={{ fontSize: 11 }} allowDecimals={false} />
              <Tooltip content={<CustomTooltip />} />
              <Legend
                wrapperStyle={{ fontSize: '0.8rem', paddingTop: 8 }}
                formatter={(value) => value.charAt(0).toUpperCase() + value.slice(1)}
              />
              <Area
                type="monotone"
                dataKey="safe"
                name="Safe"
                stroke={theme.palette.success.main}
                fill="url(#safe_grad)"
                strokeWidth={2}
                dot={data.length <= 15}
              />
              <Area
                type="monotone"
                dataKey="blocked"
                name="Blocked"
                stroke={theme.palette.error.main}
                fill="url(#fraud_grad)"
                strokeWidth={2}
                dot={data.length <= 15}
              />
              <Area
                type="monotone"
                dataKey="review"
                name="Review"
                stroke={theme.palette.warning.main}
                fill="url(#review_grad)"
                strokeWidth={2}
                dot={data.length <= 15}
              />
            </AreaChart>
          </ResponsiveContainer>
        )}
      </CardContent>
    </Card>
  );
}
