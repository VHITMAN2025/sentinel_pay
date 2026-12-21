/**
 * SupportRequests.jsx — User-to-Admin Action Request & Status Portal
 *
 * Lets any authenticated user send structured requests (with all required details)
 * for any administrative action: unfreeze/freeze account, unlock UPI PIN,
 * credit/debit balance adjustment, REVIEW tx decision, blocklist add/remove,
 * fraud rule adjustment, or general support.
 */

import React, { useEffect, useState, useCallback } from 'react';
import {
  Box, Typography, Grid, Card, CardContent, TextField, Button,
  FormControl, InputLabel, Select, MenuItem, Chip, Alert,
  Table, TableBody, TableCell, TableContainer, TableHead, TableRow,
  Paper, LinearProgress, Stack,
} from '@mui/material';
import SupportAgentIcon from '@mui/icons-material/SupportAgent';
import SendIcon         from '@mui/icons-material/Send';
import RefreshIcon      from '@mui/icons-material/Refresh';
import toast            from 'react-hot-toast';
import { useAuth }      from '../context/AuthContext';
import { getAccountByUpiId } from '../api/bankApi';
import { submitAdminRequest, getMyAdminRequests } from '../api/requestApi';
import { ADMIN_ACTION_CATALOG, ACTION_META_MAP } from '../utils/adminActionCatalog';

const fmtDate = (d) => {
  if (!d) return '—';
  try {
    return new Date(d).toLocaleString('en-IN', {
      day: '2-digit', month: 'short', year: 'numeric',
      hour: '2-digit', minute: '2-digit',
    });
  } catch { return String(d); }
};

function StatusPill({ status }) {
  const map = {
    PENDING:  { color: 'warning', label: 'PENDING' },
    APPROVED: { color: 'success', label: 'APPROVED & EXECUTED' },
    REJECTED: { color: 'error',   label: 'REJECTED' },
  };
  const cfg = map[status] || { color: 'default', label: status || 'UNKNOWN' };
  return <Chip label={cfg.label} color={cfg.color} size="small" sx={{ fontWeight: 700 }} />;
}

export default function SupportRequests() {
  const { user } = useAuth();
  const [requests, setRequests] = useState([]);
  const [loading, setLoading] = useState(true);
  const [submitting, setSubmitting] = useState(false);

  const [form, setForm] = useState({
    actionType: 'UNFREEZE_ACCOUNT',
    subject: '',
    reason: '',
    accountNumber: '',
    amount: '',
    transactionId: '',
    targetItem: '',
    targetType: 'UPI_ID',
    highAmountThreshold: '15000',
    dailyAmountLimit: '100000',
    maxTransactionsPerDay: '15',
  });

  const activeMeta = ACTION_META_MAP[form.actionType] || ADMIN_ACTION_CATALOG[0];
  const needsField = (fieldName) => activeMeta.fields.includes(fieldName);

  const loadMyRequests = useCallback(async () => {
    setLoading(true);
    try {
      const data = await getMyAdminRequests();
      setRequests(Array.isArray(data) ? data : []);
    } catch {
      toast.error('Failed to load your admin requests');
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    loadMyRequests();
    if (user?.upiId) {
      getAccountByUpiId(user.upiId)
        .then((acc) => {
          if (acc?.accountNumber) {
            setForm((f) => ({ ...f, accountNumber: f.accountNumber || acc.accountNumber }));
          }
        })
        .catch(() => {});
    }
  }, [loadMyRequests, user?.upiId]);

  const handleSubmit = async (e) => {
    e.preventDefault();
    if (!form.subject.trim() || !form.reason.trim()) {
      toast.error('Please enter both a subject and detailed reason');
      return;
    }

    if (needsField('accountNumber') && !form.accountNumber.trim()) {
      toast.error('Account Number is required for this request');
      return;
    }
    if (needsField('amount') && (!form.amount || Number(form.amount) <= 0)) {
      toast.error('Please enter a valid positive amount');
      return;
    }
    if (needsField('transactionId') && !form.transactionId.trim()) {
      toast.error('Transaction ID is required for this request');
      return;
    }
    if (needsField('targetItem') && !form.targetItem.trim()) {
      toast.error('Target UPI ID / device / location is required');
      return;
    }

    const payload = {
      actionType: form.actionType,
      requesterName: user?.name || user?.email,
      requesterUpiId: user?.upiId || '',
      subject: form.subject.trim(),
      reason: form.reason.trim(),
    };

    if (needsField('accountNumber')) payload.accountNumber = form.accountNumber.trim();
    if (needsField('amount')) payload.amount = Number(form.amount);
    if (needsField('transactionId')) payload.transactionId = form.transactionId.trim();
    if (needsField('targetItem')) {
      payload.targetItem = form.targetItem.trim();
      payload.targetType = form.targetType;
    }
    if (needsField('ruleUpdates')) {
      payload.ruleUpdates = {
        highAmountThreshold: Number(form.highAmountThreshold),
        dailyAmountLimit: Number(form.dailyAmountLimit),
        maxTransactionsPerDay: Number(form.maxTransactionsPerDay),
      };
    }

    setSubmitting(true);
    try {
      await submitAdminRequest(payload);
      toast.success('Request sent! Admins alerted in Admin Portal & Gmail.');
      setForm((f) => ({ ...f, subject: '', reason: '', amount: '', transactionId: '', targetItem: '' }));
      loadMyRequests();
    } catch (err) {
      toast.error(err?.message || 'Failed to submit request');
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <Box>
      <Box sx={{ mb: 3, display: 'flex', alignItems: 'center', gap: 1.5 }}>
        <Box
          sx={{
            width: 44, height: 44, borderRadius: 2.5,
            background: 'linear-gradient(135deg, #6366f1 0%, #3b82f6 100%)',
            color: '#fff', display: 'flex', alignItems: 'center', justifyContent: 'center',
          }}
        >
          <SupportAgentIcon />
        </Box>
        <Box>
          <Typography variant="h4" fontWeight={900} color="text.primary">
            Request Admin Action
          </Typography>
          <Typography variant="body2" color="text.secondary">
            Submit structured requests to SentinelPay administrators (Karthik, Thoranika, Deepika) with instant alert &amp; Gmail notifications.
          </Typography>
        </Box>
      </Box>

      <Grid container spacing={3}>
        <Grid item xs={12} md={5}>
          <Card elevation={0} sx={{ border: '1px solid', borderColor: 'divider', borderRadius: 3 }}>
            <CardContent sx={{ p: 3 }}>
              <Typography variant="h6" fontWeight={800} mb={1}>
                New Admin Request
              </Typography>
              <Alert severity="info" sx={{ mb: 2.5, borderRadius: 2 }}>
                {activeMeta.description}
              </Alert>

              <Box component="form" onSubmit={handleSubmit} sx={{ display: 'flex', flexDirection: 'column', gap: 2 }}>
                <FormControl fullWidth size="small">
                  <InputLabel id="request-action-type-label">Action Category</InputLabel>
                  <Select
                    labelId="request-action-type-label"
                    value={form.actionType}
                    label="Action Category"
                    onChange={(e) => setForm((f) => ({ ...f, actionType: e.target.value }))}
                  >
                    {ADMIN_ACTION_CATALOG.map((item) => (
                      <MenuItem key={item.type} value={item.type}>
                        [{item.category}] {item.label}
                      </MenuItem>
                    ))}
                  </Select>
                </FormControl>

                <TextField
                  size="small"
                  label="Request Subject"
                  placeholder="e.g. Please unfreeze my account after verification"
                  value={form.subject}
                  onChange={(e) => setForm((f) => ({ ...f, subject: e.target.value }))}
                  required
                />

                {needsField('accountNumber') && (
                  <TextField
                    size="small"
                    label="Bank Account Number"
                    placeholder="e.g. SP8374629104"
                    value={form.accountNumber}
                    onChange={(e) => setForm((f) => ({ ...f, accountNumber: e.target.value }))}
                    required
                  />
                )}

                {needsField('amount') && (
                  <TextField
                    size="small"
                    label="Amount (INR)"
                    type="number"
                    placeholder="e.g. 5000"
                    value={form.amount}
                    onChange={(e) => setForm((f) => ({ ...f, amount: e.target.value }))}
                    inputProps={{ min: 1 }}
                    required
                  />
                )}

                {needsField('transactionId') && (
                  <TextField
                    size="small"
                    label="Transaction ID"
                    placeholder="e.g. TXN-..."
                    value={form.transactionId}
                    onChange={(e) => setForm((f) => ({ ...f, transactionId: e.target.value }))}
                    required
                  />
                )}

                {needsField('targetItem') && (
                  <Stack direction="row" spacing={1.5}>
                    <FormControl size="small" sx={{ minWidth: 130 }}>
                      <InputLabel>Entity Type</InputLabel>
                      <Select
                        value={form.targetType}
                        label="Entity Type"
                        onChange={(e) => setForm((f) => ({ ...f, targetType: e.target.value }))}
                      >
                        <MenuItem value="UPI_ID">UPI ID</MenuItem>
                        <MenuItem value="DEVICE">Device</MenuItem>
                        <MenuItem value="LOCATION">Location</MenuItem>
                        <MenuItem value="USER_EMAIL">User Email</MenuItem>
                      </Select>
                    </FormControl>
                    <TextField
                      size="small"
                      fullWidth
                      label="Target Identifier"
                      placeholder="e.g. scammer@upi or device-id"
                      value={form.targetItem}
                      onChange={(e) => setForm((f) => ({ ...f, targetItem: e.target.value }))}
                      required
                    />
                  </Stack>
                )}

                {needsField('ruleUpdates') && (
                  <Stack spacing={1.5}>
                    <TextField
                      size="small"
                      label="Requested High Amount Threshold (INR)"
                      type="number"
                      value={form.highAmountThreshold}
                      onChange={(e) => setForm((f) => ({ ...f, highAmountThreshold: e.target.value }))}
                    />
                    <TextField
                      size="small"
                      label="Requested Daily Amount Limit (INR)"
                      type="number"
                      value={form.dailyAmountLimit}
                      onChange={(e) => setForm((f) => ({ ...f, dailyAmountLimit: e.target.value }))}
                    />
                    <TextField
                      size="small"
                      label="Requested Max Transactions / Day"
                      type="number"
                      value={form.maxTransactionsPerDay}
                      onChange={(e) => setForm((f) => ({ ...f, maxTransactionsPerDay: e.target.value }))}
                    />
                  </Stack>
                )}

                <TextField
                  size="small"
                  label="Detailed Explanation / Evidence"
                  multiline
                  rows={3}
                  placeholder="Provide transaction context, reference IDs, or reason for this admin request..."
                  value={form.reason}
                  onChange={(e) => setForm((f) => ({ ...f, reason: e.target.value }))}
                  required
                />

                <Button
                  type="submit"
                  variant="contained"
                  size="large"
                  disabled={submitting}
                  startIcon={<SendIcon />}
                >
                  {submitting ? 'Sending to Admins...' : 'Send Request to Admin'}
                </Button>
              </Box>
            </CardContent>
          </Card>
        </Grid>

        <Grid item xs={12} md={7}>
          <Card elevation={0} sx={{ border: '1px solid', borderColor: 'divider', borderRadius: 3 }}>
            <CardContent sx={{ p: 3 }}>
              <Box sx={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', mb: 2 }}>
                <Typography variant="h6" fontWeight={800}>
                  My Submitted Requests ({requests.length})
                </Typography>
                <Button size="small" variant="outlined" startIcon={<RefreshIcon />} onClick={loadMyRequests}>
                  Refresh
                </Button>
              </Box>

              {loading ? <LinearProgress /> : requests.length === 0 ? (
                <Alert severity="info" sx={{ borderRadius: 2 }}>
                  You haven't submitted any admin requests yet. Use the form on the left if you need account, PIN, transaction, or rule assistance.
                </Alert>
              ) : (
                <TableContainer component={Paper} elevation={0} sx={{ border: '1px solid', borderColor: 'divider', borderRadius: 2 }}>
                  <Table size="small">
                    <TableHead>
                      <TableRow>
                        <TableCell>ID</TableCell>
                        <TableCell>Action &amp; Subject</TableCell>
                        <TableCell>Status</TableCell>
                        <TableCell>Admin Response</TableCell>
                        <TableCell>Created</TableCell>
                      </TableRow>
                    </TableHead>
                    <TableBody>
                      {requests.map((r) => (
                        <TableRow key={r.id} hover>
                          <TableCell sx={{ fontFamily: 'monospace', fontWeight: 700 }}>{r.id}</TableCell>
                          <TableCell>
                            <Typography variant="caption" color="primary.main" fontWeight={700} display="block">
                              {ACTION_META_MAP[r.actionType]?.label || r.actionType}
                            </Typography>
                            <Typography variant="body2" fontWeight={600}>{r.subject}</Typography>
                            <Typography variant="caption" color="text.secondary">{r.reason}</Typography>
                          </TableCell>
                          <TableCell><StatusPill status={r.status} /></TableCell>
                          <TableCell>
                            {r.adminNote ? (
                              <>
                                <Typography variant="body2" fontWeight={600}>{r.adminNote}</Typography>
                                {r.executionResult && (
                                  <Typography variant="caption" color="text.secondary" display="block">
                                    {r.executionResult}
                                  </Typography>
                                )}
                                {r.handledBy && (
                                  <Typography variant="caption" color="text.secondary" display="block">
                                    By: {r.handledBy}
                                  </Typography>
                                )}
                              </>
                            ) : (
                              <Typography variant="caption" color="text.secondary">Awaiting admin review</Typography>
                            )}
                          </TableCell>
                          <TableCell sx={{ fontSize: '0.78rem', color: 'text.secondary' }}>
                            {fmtDate(r.createdAt)}
                          </TableCell>
                        </TableRow>
                      ))}
                    </TableBody>
                  </Table>
                </TableContainer>
              )}
            </CardContent>
          </Card>
        </Grid>
      </Grid>
    </Box>
  );
}
