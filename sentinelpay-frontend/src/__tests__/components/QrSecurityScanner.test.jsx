import React from 'react';
import { render, screen, fireEvent, waitFor } from '@testing-library/react';
import jsQR from 'jsqr';
import QrSecurityScanner from '../../components/fraud/QrSecurityScanner';

jest.mock('jsqr', () => jest.fn());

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

  test('decodes uploaded QR image using jsQR without requiring BarcodeDetector', async () => {
    delete window.BarcodeDetector;
    jsQR.mockReturnValue({
      data: 'upi://pay?pa=sharma.groceries@okhdfcbank&pn=Sharma%20Groceries&am=250',
    });

    const origCreateElement = document.createElement.bind(document);
    const createSpy = jest.spyOn(document, 'createElement').mockImplementation((tag) => {
      if (tag === 'canvas') {
        return {
          width: 0,
          height: 0,
          getContext: () => ({
            fillStyle: '#fff',
            fillRect: () => {},
            drawImage: () => {},
            getImageData: () => ({ data: new Uint8ClampedArray(16), width: 2, height: 2 }),
          }),
        };
      }
      return origCreateElement(tag);
    });

    const origImage = global.Image;
    global.Image = class MockImage {
      set src(_val) {
        this.width = 200;
        this.height = 200;
        setTimeout(() => this.onload && this.onload(), 0);
      }
    };

    try {
      const { container } = render(<QrSecurityScanner onApplySafeQr={jest.fn()} />);
      const fileInput = container.querySelector('input[type="file"]');
      const file = new File(['dummy-png'], 'shop-qr.png', { type: 'image/png' });

      fireEvent.change(fileInput, { target: { files: [file] } });

      expect(await screen.findByText(/Security Verdict: SAFE/i, {}, { timeout: 4000 })).toBeInTheDocument();
      expect(screen.queryByText(/Chromium BarcodeDetector/i)).not.toBeInTheDocument();
    } finally {
      createSpy.mockRestore();
      global.Image = origImage;
    }
  });
});
