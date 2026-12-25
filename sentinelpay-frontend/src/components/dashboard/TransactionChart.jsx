/**
 * TransactionChart.jsx — Dashboard donut chart (live user verdict breakdown)
 *
 * Uses Recharts PieChart driven by real user transaction history in AppStateContext.
 */

import React, { useMemo } from 'react';
import {
  PieChart, Pie, Cell, ResponsiveContainer,
  Tooltip, Legend,
} from 'recharts';
import { Box, Card, CardContent, Typography, Chip, useTheme } from '@mui/material';
import DonutLargeIcon from '@mui/icons-material/DonutLarge';
import { useAppState } from '../../context/AppStateContext';

const CustomTooltip = ({ active, payload }) => {
  if (!active || !payload?.length) return null;
  const { name, value } = payload[0].payload;
  return (
    <Box sx={{ bgcolor: 'background.paper', border: '1px solid', borderColor: 'divider', borderRadius: 2, p: 1.5 }}>
      <Typography variant="caption" fontWeight={700}>{name}: {value}</Typography>
    </Box>
  );
};

const RADIAN = Math.PI / 180;
const renderCustomLabel = ({ cx, cy, midAngle, innerRadius, outerRadius, percent }) => {
  if (percent < 0.05) return null;
  const radius = innerRadius + (outerRadius - innerRadius) * 0.5;
  const x = cx + radius * Math.cos(-midAngle * RADIAN);
  const y = cy + radius * Math.sin(-midAngle * RADIAN);
  return (
    <text x={x} y={y} fill="white" textAnchor="middle" dominantBaseline="central"
      fontWeight="700" fontSize={12}>
      {`${(percent * 100).toFixed(0)}%`}
    </text>
  );
};

export default function TransactionChart() {
  const theme  = useTheme();
  const { stats } = useAppState();

  const data = useMemo(() => {
    if (stats.total === 0) return [];
    return [
      { name: 'Safe',    value: stats.safe,    color: theme.palette.success.main },
      { name: 'Blocked', value: stats.blocked, color: theme.palette.error.main },
      { name: 'Review',  value: stats.review,  color: theme.palette.warning.main },
    ].filter((d) => d.value > 0);
  }, [stats, theme]);

  return (
    <Card sx={{ height: '100%' }}>
      <CardContent sx={{ p: 3 }}>
        <Box sx={{ display: 'flex', justifyContent: 'space-between', alignItems: 'flex-start', mb: 1 }}>
          <Box sx={{ display: 'flex', alignItems: 'center', gap: 1 }}>
            <DonutLargeIcon color="primary" />
            <Box>
              <Typography variant="h6" fontWeight={700} lineHeight={1}>Verdict Distribution</Typography>
              <Typography variant="caption" color="text.secondary">Based on your transaction history</Typography>
            </Box>
          </Box>
          <Chip
            label={`${stats.total} txns`}
            size="small"
            variant="outlined"
            color={stats.total > 0 ? 'primary' : 'default'}
          />
        </Box>

        {data.length === 0 ? (
          <Box sx={{ display: 'flex', flexDirection: 'column', alignItems: 'center', justifyContent: 'center', height: 240, textAlign: 'center', px: 2 }}>
            <Typography variant="body2" fontWeight={600} color="text.secondary">
              No analysed transactions yet
            </Typography>
            <Typography variant="caption" color="text.disabled" sx={{ mt: 0.5 }}>
              Submit a payment to see live Safe, Review, and Fraud ratios from your history.
            </Typography>
          </Box>
        ) : (
          <>
            <ResponsiveContainer width="100%" height={240}>
              <PieChart>
                <Pie
                  data={data}
                  cx="50%"
                  cy="50%"
                  innerRadius={55}
                  outerRadius={90}
                  paddingAngle={3}
                  dataKey="value"
                  labelLine={false}
                  label={renderCustomLabel}
                >
                  {data.map((entry, index) => (
                    <Cell key={`cell-${index}`} fill={entry.color} />
                  ))}
                </Pie>
                <Tooltip content={<CustomTooltip />} />
                <Legend
                  wrapperStyle={{ fontSize: '0.8rem', paddingTop: 8 }}
                  formatter={(value, entry) => (
                    <span style={{ color: entry.color, fontWeight: 600 }}>{value}</span>
                  )}
                />
              </PieChart>
            </ResponsiveContainer>

            <Box sx={{ display: 'flex', justifyContent: 'center', gap: 2, mt: 0.5 }}>
              <Typography variant="caption" color="text.secondary">
                Safe: <strong>{stats.safe}</strong> · Review: <strong>{stats.review}</strong> · Blocked: <strong>{stats.blocked}</strong>
              </Typography>
            </Box>
          </>
        )}
      </CardContent>
    </Card>
  );
}
