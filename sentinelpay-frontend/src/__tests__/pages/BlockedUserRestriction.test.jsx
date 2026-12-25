import React from 'react';
import { render, screen, waitFor, act, within, fireEvent } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { ThemeProvider as MuiThemeProvider, CssBaseline } from '@mui/material';
import { rest } from 'msw';
import App from '../../App';
import { AuthProvider } from '../../context/AuthContext';
import { AppStateProvider } from '../../context/AppStateContext';
import { ThemeProvider, useTheme } from '../../context/ThemeContext';
import { server } from '../../mocks/server';

const BASE = 'http://localhost:8085';

function MuiThemeBridge({ children }) {
  const { muiTheme } = useTheme();
  return (
    <MuiThemeProvider theme={muiTheme}>
      <CssBaseline />
      {children}
    </MuiThemeProvider>
  );
}

function seedSession(email, role = 'USER') {
  const payload = btoa(
    JSON.stringify({
      sub: email,
      exp: 9999999999,
      roles: [role === 'ADMIN' ? 'ROLE_ADMIN' : 'ROLE_USER'],
    }),
  );
  localStorage.setItem('sentinelpay_token', `header.${payload}.sig`);
  localStorage.setItem(
    'sentinelpay_user',
    JSON.stringify({
      name: email.split('@')[0],
      email,
      upiId: `${email.split('@')[0]}@upi`,
      role,
    }),
  );
}

function renderAppAt(initialRoute = '/dashboard') {
  return render(
    <MemoryRouter initialEntries={[initialRoute]}>
      <ThemeProvider>
        <MuiThemeBridge>
          <AuthProvider>
            <AppStateProvider>
              <App />
            </AppStateProvider>
          </AuthProvider>
        </MuiThemeBridge>
      </ThemeProvider>
    </MemoryRouter>,
  );
}

jest.setTimeout(15000);

describe('Blocked user notification, restriction, and Contact-Admin-only mode', () => {
  beforeEach(() => {
    localStorage.clear();
    Object.defineProperty(window, 'matchMedia', {
      writable: true,
      value: (query) => ({
        matches: false,
        media: query,
        onchange: null,
        addListener: () => {},
        removeListener: () => {},
        addEventListener: () => {},
        removeEventListener: () => {},
        dispatchEvent: () => false,
      }),
    });
  });

  test('redirects blocked user from /dashboard to /support, shows notification banner, hides other nav links, and allows contacting admin', async () => {
    seedSession('blockeduser@gmail.com', 'USER');
    let submittedAppeal = null;

    server.use(
      rest.get(`${BASE}/api/fraud/account-status`, (req, res, ctx) =>
        res(
          ctx.status(200),
          ctx.json({
            blocked: true,
            reason: 'Admin blocked for mule surge',
            blockedAt: '2026-12-25T10:15:00',
            blockedItem: 'blockeduser@gmail.com',
            linkedItem: 'blockeduser@upi',
            message: 'Your account has been restricted by an administrator.',
          }),
        ),
      ),
      rest.post(`${BASE}/api/fraud/requests`, async (req, res, ctx) => {
        submittedAppeal = await req.json();
        return res(
          ctx.status(201),
          ctx.json({
            id: 'REQ-UNBLK1',
            ...submittedAppeal,
            requesterEmail: 'blockeduser@gmail.com',
            status: 'PENDING',
            createdAt: new Date().toISOString(),
          }),
        );
      }),
      rest.get(`${BASE}/api/fraud/requests/my`, (req, res, ctx) =>
        res(
          ctx.status(200),
          ctx.json(
            submittedAppeal
              ? [
                  {
                    id: 'REQ-UNBLK1',
                    ...submittedAppeal,
                    requesterEmail: 'blockeduser@gmail.com',
                    status: 'PENDING',
                    createdAt: new Date().toISOString(),
                  },
                ]
              : [],
          ),
        ),
      ),
    );

    renderAppAt('/dashboard');

    expect(
      await screen.findByText(/Your SentinelPay Account Is Blocked by Administrator/i, {}, { timeout: 6000 }),
    ).toBeInTheDocument();
    expect(screen.getAllByText(/Admin blocked for mule surge/i).length).toBeGreaterThan(0);
    expect(screen.getByText(/Account Restricted — Contact Admin/i)).toBeInTheDocument();

    // Other operational pages/links are hidden from Sidebar (nav)
    const nav = screen.getByRole('navigation');
    expect(within(nav).queryByText('Dashboard')).not.toBeInTheDocument();
    expect(within(nav).queryByText('Transactions')).not.toBeInTheDocument();
    expect(within(nav).queryByText('Analytics')).not.toBeInTheDocument();
    expect(within(nav).queryByText('Profile')).not.toBeInTheDocument();
    expect(within(nav).getAllByText('Contact Admin').length).toBeGreaterThan(0);

    // Blocked user can still submit appeal to Admin
    const reasonField = screen.getByLabelText(/Detailed Explanation \/ Evidence/i);
    fireEvent.change(reasonField, { target: { value: 'Please verify my KYC and unblock my account.' } });
    await userEvent.click(screen.getByRole('button', { name: /Send Request to Admin/i }));

    await waitFor(() => {
      expect(submittedAppeal).not.toBeNull();
    });
    expect(submittedAppeal.actionType).toBe('REMOVE_BLOCKLIST');
    expect(await screen.findByText('REQ-UNBLK1', {}, { timeout: 4000 })).toBeInTheDocument();
  });

  test('immediately restricts user and redirects to /support when sentinelpay:account:blocked fires', async () => {
    seedSession('liveuser@gmail.com', 'USER');

    server.use(
      rest.get(`${BASE}/api/fraud/account-status`, (req, res, ctx) =>
        res(ctx.status(200), ctx.json({ blocked: false })),
      ),
      rest.get(`${BASE}/bank/balance`, (req, res, ctx) =>
        res(ctx.status(200), ctx.json({ balance: 12000, currency: 'INR' })),
      ),
      rest.get(`${BASE}/api/fraud/my-results`, (req, res, ctx) =>
        res(ctx.status(200), ctx.json([])),
      ),
    );

    renderAppAt('/dashboard');

    await waitFor(
      () => {
        expect(screen.getByText(/Welcome back/i)).toBeInTheDocument();
      },
      { timeout: 6000 },
    );

    act(() => {
      window.dispatchEvent(
        new CustomEvent('sentinelpay:account:blocked', {
          detail: { reason: 'Real-time admin lock triggered' },
        }),
      );
    });

    expect(
      await screen.findByText(/Your SentinelPay Account Is Blocked by Administrator/i, {}, { timeout: 6000 }),
    ).toBeInTheDocument();
    expect(screen.getAllByText(/Real-time admin lock triggered/i).length).toBeGreaterThan(0);
  });
});
