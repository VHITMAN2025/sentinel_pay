import React from 'react';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import Dashboard from '../../pages/Dashboard';
import { fetchFraudResultWithRetry } from '../../api/fraudApi';
import {
  sendUpiPayment,
  pollTransactionStatus,
  getTransactionStatus,
  verifyRazorpayPayment,
} from '../../api/transactionApi';

jest.mock('../../api/fraudApi', () => ({
  fetchFraudResultWithRetry: jest.fn(),
  getReviewDecision: jest.fn(),
  submitReviewDecision: jest.fn(),
}));

jest.mock('../../api/transactionApi', () => ({
  sendUpiPayment: jest.fn(),
  pollTransactionStatus: jest.fn(),
  getTransactionStatus: jest.fn(),
  getRazorpayConfig: jest.fn(),
  verifyRazorpayPayment: jest.fn(),
  failRazorpayPayment: jest.fn(),
}));

jest.mock('../../api/bankApi', () => ({
  getAccountByUpiId: jest.fn().mockResolvedValue({ userId: 'receiver@example.com' }),
}));

jest.mock('../../context/AuthContext', () => ({
  useAuth: () => ({ user: { name: 'Payer', email: 'payer@example.com' } }),
}));

const mockRecordTransaction = jest.fn();
jest.mock('../../context/AppStateContext', () => ({
  useAppState: () => ({
    stats: { safe: 0, blocked: 0, review: 0, total: 0 },
    recordTransaction: mockRecordTransaction,
    refreshBalance: jest.fn(),
  }),
}));

jest.mock('../../components/dashboard/BalanceCard', () => () => null);
jest.mock('../../components/dashboard/StatsCard', () => () => null);
jest.mock('../../components/dashboard/TransactionChart', () => () => null);
jest.mock('../../components/dashboard/ActivityFeed', () => () => null);
jest.mock('../../components/fraud/RiskGauge', () => () => null);
jest.mock('../../components/fraud/FraudExplanation', () => () => null);
jest.mock('../../components/fraud/TransactionTimeline', () => () => null);

describe('Dashboard Razorpay integration', () => {
  beforeEach(() => {
    jest.clearAllMocks();
    delete window.Razorpay;
  });

  test('opens Razorpay checkout modal after SAFE verdict and verifies payment', async () => {
    let capturedOptions = null;
    const mockOpen = jest.fn(() => {
      capturedOptions.handler({
        razorpay_payment_id: 'pay_test_999',
        razorpay_order_id: 'order_test_123',
        razorpay_signature: 'sig_test_abc',
      });
    });

    window.Razorpay = jest.fn((options) => {
      capturedOptions = options;
      return { open: mockOpen, on: jest.fn() };
    });

    sendUpiPayment.mockResolvedValue({ transactionId: 'rzp-tx-1' });
    pollTransactionStatus.mockResolvedValue({
      transactionId: 'rzp-tx-1',
      fraudStatus: 'SAFE',
      overallStatus: 'RAZORPAY_PENDING',
      paymentStatus: 'RAZORPAY_ORDER_CREATED',
      paymentMode: 'RAZORPAY',
      razorpayOrderId: 'order_test_123',
      razorpayKeyId: 'rzp_test_key_1',
      amount: 250,
      payeeUpiId: 'receiver@upi',
    });
    fetchFraudResultWithRetry.mockResolvedValue({
      transactionId: 'rzp-tx-1',
      userId: 'payer@example.com',
      status: 'SAFE',
      confidenceScore: 0.1,
      detectionLayer: 'RULE_BASED',
      reason: 'Low risk',
    });
    verifyRazorpayPayment.mockResolvedValue({
      verified: true,
      status: 'SUCCESS',
    });
    getTransactionStatus.mockResolvedValue({
      transactionId: 'rzp-tx-1',
      fraudStatus: 'SAFE',
      overallStatus: 'COMPLETE',
      paymentStatus: 'SUCCESS',
      paymentMode: 'RAZORPAY',
      razorpayOrderId: 'order_test_123',
      razorpayPaymentId: 'pay_test_999',
      amount: 250,
      payeeUpiId: 'receiver@upi',
    });

    render(<Dashboard />);

    fireEvent.change(screen.getByLabelText('Payee UPI ID'), {
      target: { value: 'receiver@upi' },
    });
    fireEvent.change(screen.getByLabelText('Amount (₹)'), {
      target: { value: '250' },
    });
    fireEvent.mouseDown(screen.getByText('BANK (Simulated Bank Transfer)'));
    const razorpayOption = await screen.findByText('RAZORPAY (Razorpay Checkout Gateway)');
    fireEvent.click(razorpayOption);

    fireEvent.click(screen.getByRole('button', { name: 'Send Payment' }));

    await waitFor(() => {
      expect(window.Razorpay).toHaveBeenCalledTimes(1);
    });

    expect(capturedOptions).toEqual(expect.objectContaining({
      key: 'rzp_test_key_1',
      order_id: 'order_test_123',
      amount: 25000,
      currency: 'INR',
    }));
    expect(mockOpen).toHaveBeenCalledTimes(1);

    await waitFor(() => {
      expect(verifyRazorpayPayment).toHaveBeenCalledWith({
        transactionId: 'rzp-tx-1',
        razorpay_payment_id: 'pay_test_999',
        razorpay_order_id: 'order_test_123',
        razorpay_signature: 'sig_test_abc',
      });
    });

    expect(await screen.findByText('pay_test_999')).toBeInTheDocument();
    expect(mockRecordTransaction).toHaveBeenLastCalledWith(expect.objectContaining({
      transactionId: 'rzp-tx-1',
      overallStatus: 'COMPLETE',
      paymentStatus: 'SUCCESS',
      razorpayPaymentId: 'pay_test_999',
    }));
  });

  test('blocks FRAUD transactions before opening Razorpay modal', async () => {
    window.Razorpay = jest.fn();

    sendUpiPayment.mockResolvedValue({ transactionId: 'rzp-fraud-1' });
    pollTransactionStatus.mockResolvedValue({
      transactionId: 'rzp-fraud-1',
      fraudStatus: 'FRAUD',
      overallStatus: 'BLOCKED',
      amount: 25000,
      payeeUpiId: 'scammer@upi',
    });
    fetchFraudResultWithRetry.mockResolvedValue({
      transactionId: 'rzp-fraud-1',
      userId: 'payer@example.com',
      status: 'FRAUD',
      confidenceScore: 0.95,
      detectionLayer: 'RULE_BASED',
      reason: 'High amount threshold exceeded',
    });

    render(<Dashboard />);

    fireEvent.change(screen.getByLabelText('Payee UPI ID'), {
      target: { value: 'scammer@upi' },
    });
    fireEvent.change(screen.getByLabelText('Amount (₹)'), {
      target: { value: '25000' },
    });
    fireEvent.click(screen.getByRole('button', { name: 'Send Payment' }));

    expect(await screen.findByText('BLOCKED')).toBeInTheDocument();
    expect(window.Razorpay).not.toHaveBeenCalled();
  });

  test('enforces NPCI ₹1,00,000 per-transaction cap on the Dashboard form', async () => {
    render(<Dashboard />);

    fireEvent.change(screen.getByLabelText('Payee UPI ID'), {
      target: { value: 'receiver@upi' },
    });
    fireEvent.change(screen.getByLabelText('Amount (₹)'), {
      target: { value: '150000' },
    });
    fireEvent.click(screen.getByRole('button', { name: 'Send Payment' }));

    expect(await screen.findByText('NPCI UPI limit is ₹1,00,000 per transaction')).toBeInTheDocument();
    expect(sendUpiPayment).not.toHaveBeenCalled();
  });
});
