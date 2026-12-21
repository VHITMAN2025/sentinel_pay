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
});
