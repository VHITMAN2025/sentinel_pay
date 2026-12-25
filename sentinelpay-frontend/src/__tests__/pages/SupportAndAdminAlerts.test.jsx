import React from 'react';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { rest } from 'msw';
import { AuthProvider } from '../../context/AuthContext';
import Login from '../../pages/Login';
import SupportRequests from '../../pages/SupportRequests';
import AdminPanel from '../../pages/admin/AdminPanel';
import { server } from '../../mocks/server';

const BASE = 'http://localhost:8085';

function seedSession(email, role = 'USER') {
  const payload = btoa(JSON.stringify({ sub: email, exp: 9999999999, roles: [role === 'ADMIN' ? 'ROLE_ADMIN' : 'ROLE_USER'] }));
  localStorage.setItem('sentinelpay_token', `header.${payload}.sig`);
  localStorage.setItem('sentinelpay_user', JSON.stringify({
    name: email.split('@')[0],
    email,
    upiId: `${email.split('@')[0]}@upi`,
    role,
  }));
}

describe('Google Login UI, User Support Requests, and Admin Alerts Execution', () => {
  test('Login page renders Continue with Google button', async () => {
    render(
      <MemoryRouter>
        <AuthProvider>
          <Login />
        </AuthProvider>
      </MemoryRouter>
    );

    expect(await screen.findByRole('button', { name: /continue with google/i })).toBeInTheDocument();
  });

  test('User can submit a UNLOCK_UPI_PIN request on SupportRequests page', async () => {
    seedSession('alice@gmail.com', 'USER');
    let capturedPayload = null;

    server.use(
      rest.get(`${BASE}/bank/account/by-upi/:upiId`, (req, res, ctx) =>
        res(ctx.status(200), ctx.json({ accountNumber: 'SP1000200030', upiId: 'alice@upi' }))
      ),
      rest.post(`${BASE}/api/fraud/requests`, async (req, res, ctx) => {
        capturedPayload = await req.json();
        return res(ctx.status(201), ctx.json({
          id: 'REQ-UNLOCK99',
          ...capturedPayload,
          requesterEmail: 'alice@gmail.com',
          status: 'PENDING',
          createdAt: new Date().toISOString(),
        }));
      }),
      rest.get(`${BASE}/api/fraud/requests/my`, (req, res, ctx) =>
        res(ctx.status(200), ctx.json(capturedPayload ? [{
          id: 'REQ-UNLOCK99',
          ...capturedPayload,
          requesterEmail: 'alice@gmail.com',
          status: 'PENDING',
          createdAt: new Date().toISOString(),
        }] : []))
      )
    );

    render(
      <MemoryRouter>
        <AuthProvider>
          <SupportRequests />
        </AuthProvider>
      </MemoryRouter>
    );

    const subjectInput = await screen.findByLabelText(/request subject/i);
    const reasonInput = screen.getByLabelText(/detailed explanation/i);

    await userEvent.type(subjectInput, 'Please unfreeze my account');
    await userEvent.type(reasonInput, 'Completed KYC verification');

    await waitFor(() => {
      expect(screen.getByLabelText(/bank account number/i)).toHaveValue('SP1000200030');
    });

    await userEvent.click(screen.getByRole('button', { name: /send request to admin/i }));

    await waitFor(() => {
      expect(capturedPayload).toBeTruthy();
    });
    expect(capturedPayload.actionType).toBe('UNFREEZE_ACCOUNT');
    expect(capturedPayload.accountNumber).toBe('SP1000200030');
    expect(await screen.findByText('REQ-UNLOCK99')).toBeInTheDocument();
  });

  test('Admin (thoranika@gmail.com) sees pending request alert and can execute action', async () => {
    seedSession('thoranika@gmail.com', 'ADMIN');
    let statusUpdated = null;
    let resolvedPayload = null;

    const pendingRequest = {
      id: 'REQ-77889900',
      requesterEmail: 'bob@gmail.com',
      requesterName: 'Bob',
      requesterUpiId: 'bob@upi',
      actionType: 'UNFREEZE_ACCOUNT',
      status: 'PENDING',
      subject: 'Unfreeze SP99887766',
      reason: 'False alarm lock',
      accountNumber: 'SP99887766',
      createdAt: new Date().toISOString(),
    };

    server.use(
      rest.get(`${BASE}/api/admin/fraud/requests`, (req, res, ctx) =>
        res(ctx.status(200), ctx.json({ requests: [pendingRequest], pendingCount: 1 }))
      ),
      rest.put(`${BASE}/api/admin/bank/accounts/SP99887766/status`, async (req, res, ctx) => {
        statusUpdated = await req.json();
        return res(ctx.status(200), ctx.json({ accountNumber: 'SP99887766', accountStatus: statusUpdated.status }));
      }),
      rest.post(`${BASE}/api/admin/fraud/requests/REQ-77889900/resolve`, async (req, res, ctx) => {
        resolvedPayload = await req.json();
        return res(ctx.status(200), ctx.json({ ...pendingRequest, status: 'APPROVED', ...resolvedPayload }));
      })
    );

    render(
      <MemoryRouter initialEntries={['/admin?tab=requests']}>
        <AuthProvider>
          <AdminPanel />
        </AuthProvider>
      </MemoryRouter>
    );

    expect(await screen.findByText('Unfreeze SP99887766')).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: /execute/i }));

    const confirmBtn = await screen.findByRole('button', { name: /execute action & approve/i });
    await userEvent.click(confirmBtn);

    await waitFor(() => {
      expect(statusUpdated).toEqual({ status: 'ACTIVE' });
      expect(resolvedPayload).toBeTruthy();
    });
    expect(resolvedPayload.executionResult).toMatch(/Unfroze bank account SP99887766/i);
  });

  test('Admin can view live performance telemetry and run 10-scenario detection benchmark', async () => {
    seedSession('karthik@gmail.com', 'ADMIN');

    server.use(
      rest.get(`${BASE}/api/admin/fraud/requests`, (req, res, ctx) =>
        res(ctx.status(200), ctx.json({ requests: [], pendingCount: 0 }))
      ),
      rest.get(`${BASE}/api/admin/fraud/performance`, (req, res, ctx) =>
        res(ctx.status(200), ctx.json({
          sampleCount: 12,
          avgLatencyMs: 28.5,
          p50LatencyMs: 14,
          p95LatencyMs: 110,
          minLatencyMs: 3,
          maxLatencyMs: 125,
          meterSafeCount: 8,
          meterFlaggedCount: 4,
          layerLatencies: [{ layer: 'RULE_BASED', count: 6, avgMs: 6.5 }],
        }))
      ),
      rest.post(`${BASE}/api/admin/fraud/benchmark`, (req, res, ctx) =>
        res(ctx.status(200), ctx.json({
          runId: 'abc123',
          totalCases: 10,
          exactMatches: 10,
          exactAccuracyPct: 100,
          precisionPct: 100,
          recallPct: 100,
          f1ScorePct: 100,
          confusionMatrix: { tp: 7, fp: 0, tn: 3, fn: 0 },
          performance: { totalDurationMs: 145, avgLatencyMs: 14.5, p95LatencyMs: 42, throughputTxPerSec: 68.9 },
          cases: [
            {
              name: 'Brand Typosquatting (Paytm Lookalike)',
              category: 'UPI Phishing Guard',
              expected: 'FRAUD',
              actual: 'FRAUD',
              match: true,
              layer: 'UPI_PHISHING_DETECTOR',
              reason: 'Lookalike brand match',
              latencyMs: 4,
            },
          ],
        }))
      )
    );

    render(
      <MemoryRouter initialEntries={['/admin?tab=benchmarks']}>
        <AuthProvider>
          <AdminPanel />
        </AuthProvider>
      </MemoryRouter>
    );

    expect(await screen.findByText('28.5 ms')).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: /run 10-scenario live benchmark/i }));

    expect(await screen.findByText('True Positive (TP): 7')).toBeInTheDocument();
    expect(screen.getByText('Brand Typosquatting (Paytm Lookalike)')).toBeInTheDocument();
    expect(screen.getByText('68.9 tx/s')).toBeInTheDocument();
  });

  test('Admin can block a user by both Gmail and UPI ID from Users tab and search transactions by Gmail', async () => {
    seedSession('karthik@gmail.com', 'ADMIN');
    let blockPayload = null;
    let lastEmailParam = null;

    server.use(
      rest.get(`${BASE}/api/admin/fraud/requests`, (req, res, ctx) =>
        res(ctx.status(200), ctx.json({ requests: [], pendingCount: 0 }))
      ),
      rest.get(`${BASE}/api/admin/users`, (req, res, ctx) =>
        res(ctx.status(200), ctx.json([
          { id: 10, name: 'Alice', email: 'alice@gmail.com', upiId: 'alice@upi', role: 'ROLE_USER' },
        ]))
      ),
      rest.get(`${BASE}/api/admin/fraud/blocklist`, (req, res, ctx) =>
        res(ctx.status(200), ctx.json(blockPayload ? [
          { item: 'alice@gmail.com', type: 'USER_EMAIL', linkedItem: 'alice@upi', reason: 'Blocked' },
          { item: 'alice@upi', type: 'UPI_ID', linkedItem: 'alice@gmail.com', reason: 'Blocked' },
        ] : []))
      ),
      rest.post(`${BASE}/api/admin/fraud/blocklist`, async (req, res, ctx) => {
        blockPayload = await req.json();
        return res(ctx.status(200), ctx.json({ message: 'User blocked across both Email/Gmail and UPI ID' }));
      }),
      rest.get(`${BASE}/api/admin/bank/transactions`, (req, res, ctx) => {
        lastEmailParam = req.url.searchParams.get('email') || '';
        return res(ctx.status(200), ctx.json([
          { transactionId: 'TX-ALICE-1', userId: 'alice@gmail.com', type: 'DEBIT', amount: 500, balanceAfter: 9500, appliedAt: new Date().toISOString() },
          { transactionId: 'TX-ALICE-2', userId: 'alice@gmail.com', type: 'CREDIT', amount: 1200, balanceAfter: 10700, appliedAt: new Date().toISOString() },
        ]));
      })
    );

    render(
      <MemoryRouter initialEntries={['/admin?tab=users']}>
        <AuthProvider>
          <AdminPanel />
        </AuthProvider>
      </MemoryRouter>
    );

    expect(await screen.findByText('alice@gmail.com')).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: /block user/i }));

    await waitFor(() => {
      expect(blockPayload).toBeTruthy();
    });
    expect(blockPayload.item).toBe('alice@gmail.com');
    expect(blockPayload.linkedItem).toBe('alice@upi');
    expect(await screen.findByText('BLOCKED (Gmail + UPI)')).toBeInTheDocument();

    await userEvent.click(screen.getByRole('button', { name: /view txns/i }));

    expect(await screen.findByText('TX-ALICE-1')).toBeInTheDocument();
    expect(screen.getByText('TX-ALICE-2')).toBeInTheDocument();
    expect(lastEmailParam).toBe('alice@gmail.com');
  });

  test('Admin can view persisted FRAUD-only records from MySQL fraud_transactions table', async () => {
    seedSession('deepika@gmail.com', 'ADMIN');

    server.use(
      rest.get(`${BASE}/api/admin/fraud/requests`, (req, res, ctx) =>
        res(ctx.status(200), ctx.json({ requests: [], pendingCount: 0 }))
      ),
      rest.get(`${BASE}/api/admin/fraud/transactions`, (req, res, ctx) =>
        res(ctx.status(200), ctx.json([]))
      ),
      rest.get(`${BASE}/api/admin/bank/fraud-transactions`, (req, res, ctx) =>
        res(ctx.status(200), ctx.json([
          {
            id: 1,
            transactionId: 'TX-MYSQL-FRAUD-99',
            userId: 'scammer@gmail.com',
            payeeUpiId: 'paytm.verfiy@upi',
            amount: 4500,
            fraudStatus: 'FRAUD',
            confidenceScore: 0.96,
            detectionLayer: 'UPI_PHISHING_DETECTOR',
            reason: 'Blocked typosquatting attempt stored in MySQL',
            detectedAt: new Date().toISOString(),
          },
        ]))
      )
    );

    render(
      <MemoryRouter initialEntries={['/admin?tab=fraud']}>
        <AuthProvider>
          <AdminPanel />
        </AuthProvider>
      </MemoryRouter>
    );

    const mysqlChip = await screen.findByText(/MySQL \(fraud_transactions\)/i);
    await userEvent.click(mysqlChip);

    expect(await screen.findByText('TX-MYSQL-FRAUD-99')).toBeInTheDocument();
    expect(screen.getByText('Blocked typosquatting attempt stored in MySQL')).toBeInTheDocument();
  });
});
