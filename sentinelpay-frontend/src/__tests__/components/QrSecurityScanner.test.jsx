import React from 'react';
import { render, screen, fireEvent, waitFor } from '@testing-library/react';
import QrSecurityScanner from '../../components/fraud/QrSecurityScanner';

describe('QrSecurityScanner', () => {
  test('blocks malware .apk payment link in real time and keeps auto-fill locked', async () => {
    const onApplySafeQr = jest.fn();
    render(<QrSecurityScanner onApplySafeQr={onApplySafeQr} />);

    fireEvent.click(screen.getByText('Malware .APK Link'));

    await waitFor(() => {
      expect(screen.getByText(/Security Verdict: BLOCKED/i)).toBeInTheDocument();
    });

    expect(screen.getByText('MALWARE_DOWNLOAD')).toBeInTheDocument();
    const lockedBtn = screen.getByRole('button', { name: /Auto-Fill Locked/i });
    expect(lockedBtn).toBeDisabled();
    expect(onApplySafeQr).not.toHaveBeenCalled();
  });

  test('verifies safe UPI QR in real time and populates form only when user clicks Fill Safe UPI Form', async () => {
    const onApplySafeQr = jest.fn();
    render(<QrSecurityScanner onApplySafeQr={onApplySafeQr} />);

    fireEvent.click(screen.getByText('Safe Shop QR'));

    await waitFor(() => {
      expect(screen.getByText(/Security Verdict: SAFE/i)).toBeInTheDocument();
    });

    const fillBtn = screen.getByRole('button', { name: /Fill Safe UPI Form/i });
    expect(fillBtn).toBeEnabled();

    fireEvent.click(fillBtn);
    expect(onApplySafeQr).toHaveBeenCalledTimes(1);
    expect(onApplySafeQr).toHaveBeenCalledWith({
      payeeUpiId: 'sharma.groceries@okhdfcbank',
      amount: 250,
      payeeName: 'Sharma Groceries',
    });
  });
});
