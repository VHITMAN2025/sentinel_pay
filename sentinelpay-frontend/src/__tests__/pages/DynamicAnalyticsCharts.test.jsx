import React from 'react';
import { render, screen, waitFor } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import { rest } from 'msw';
import { AuthProvider } from '../../context/AuthContext';
import { AppStateProvider } from '../../context/AppStateContext';
import TransactionChart from '../../components/dashboard/TransactionChart';
import FraudTrendChart from '../../components/fraud/FraudTrendChart';
import Analytics from '../../pages/Analytics';
import { server } from '../../mocks/server';

const BASE = 'http://localhost:8085';

jest.mock('recharts', () => {
  const Original = jest.requireActual('recharts');
  return {
    ...Original,
    ResponsiveContainer: ({ children }) => <div data-testid="recharts-container">{children}</div>,
  };
});

function seedUserSession(email = 'alice@gmail.com') {
  const payload = btoa(JSON.stringify({ sub: email, exp: 9999999999, roles: ['ROLE_USER'] }));
  localStorage.setItem('sentinelpay_token', `header.${payload}.sig`);
  localStorage.setItem('sentinelpay_user', JSON.stringify({
    name: 'Alice',
    email,
    upiId: 'alice@upi',
    role: 'USER',
  }));
}

describe('Dynamic Analytics & Dashboard Charts from User History', () => {
  test('hydrates TransactionChart, FraudTrendChart, and Analytics from GET /api/fraud/my-results', async () => {
    seedUserSession('alice@gmail.com');
    const now = new Date();
    const tenMinAgo = new Date(now.getTime() - 10 * 60 * 1000).toISOString();
    const twentyMinAgo = new Date(now.getTime() - 20 * 60 * 1000).toISOString();

    server.use(
      rest.get(`${BASE}/api/fraud/my-results`, (req, res, ctx) =>
        res(ctx.status(200), ctx.json([
          {
            transactionId: 'tx-1',
            userId: 'alice@gmail.com',
            status: 'SAFE',
            fraudStatus: 'SAFE',
            confidenceScore: 0.12,
            detectionLayer: 'AI',
            reason: 'Clean transaction',
            amount: 500,
            analyzedAt: now.toISOString(),
            timestamp: now.toISOString(),
          },
          {
            transactionId: 'tx-2',
            userId: 'alice@gmail.com',
            status: 'REVIEW',
            fraudStatus: 'REVIEW',
            confidenceScore: 0.50,
            detectionLayer: 'REDIS_HISTORY',
            reason: 'Device changed',
            amount: 3500,
            analyzedAt: tenMinAgo,
            timestamp: tenMinAgo,
          },
          {
            transactionId: 'tx-3',
            userId: 'alice@gmail.com',
            status: 'FRAUD',
            fraudStatus: 'FRAUD',
            confidenceScore: 0.94,
            detectionLayer: 'UPI_PHISHING_DETECTOR',
            reason: 'Typosquatting UPI detected',
            amount: 9000,
            analyzedAt: twentyMinAgo,
            timestamp: twentyMinAgo,
          },
        ]))
      )
    );

    render(
      <MemoryRouter>
        <AuthProvider>
          <AppStateProvider>
            <TransactionChart />
            <FraudTrendChart />
            <Analytics />
          </AppStateProvider>
        </AuthProvider>
      </MemoryRouter>
    );

    await waitFor(() => {
      expect(screen.getByText('3 txns')).toBeInTheDocument();
    });

    expect(screen.getByText('Live history')).toBeInTheDocument();
    expect(screen.getByText('33% fraud rate')).toBeInTheDocument();
    expect(screen.getByText('3 transactions')).toBeInTheDocument();
    expect(screen.getByText('33.3%')).toBeInTheDocument();
    expect(screen.queryByText(/Demo data/i)).not.toBeInTheDocument();
  });

  test('shows honest empty state instead of fake demo counts when user has no history', async () => {
    seedUserSession('freshuser@gmail.com');

    render(
      <MemoryRouter>
        <AuthProvider>
          <AppStateProvider>
            <TransactionChart />
            <FraudTrendChart />
          </AppStateProvider>
        </AuthProvider>
      </MemoryRouter>
    );

    expect(await screen.findByText(/No analysed transactions yet/i)).toBeInTheDocument();
    expect(screen.getByText(/No trend points yet/i)).toBeInTheDocument();
    expect(screen.queryByText(/Demo data/i)).not.toBeInTheDocument();
  });
});
