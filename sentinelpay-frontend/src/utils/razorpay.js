/**
 * razorpay.js — Razorpay Checkout SDK loader and modal launcher for React.
 */

const RAZORPAY_CHECKOUT_URL = 'https://checkout.razorpay.com/v1/checkout.js';

let scriptLoadPromise = null;

/**
 * Dynamically load Razorpay's Checkout script if not already available on window.
 * @returns {Promise<boolean>}
 */
export function loadRazorpayScript() {
  if (typeof window === 'undefined') return Promise.resolve(false);
  if (typeof window.Razorpay === 'function') return Promise.resolve(true);

  if (scriptLoadPromise) return scriptLoadPromise;

  scriptLoadPromise = new Promise((resolve) => {
    const existing = document.querySelector(`script[src="${RAZORPAY_CHECKOUT_URL}"]`);
    if (existing) {
      existing.addEventListener('load', () => resolve(typeof window.Razorpay === 'function'), { once: true });
      existing.addEventListener('error', () => {
        scriptLoadPromise = null;
        resolve(false);
      }, { once: true });
      return;
    }

    const script = document.createElement('script');
    script.src = RAZORPAY_CHECKOUT_URL;
    script.async = true;
    script.onload = () => resolve(typeof window.Razorpay === 'function');
    script.onerror = () => {
      scriptLoadPromise = null;
      resolve(false);
    };
    document.body.appendChild(script);
  });

  return scriptLoadPromise;
}

/**
 * Open the Razorpay Checkout modal for a verified SAFE order.
 *
 * @param {{
 *   keyId: string,
 *   orderId: string,
 *   amount: number,
 *   currency?: string,
 *   transactionId: string,
 *   payerName?: string,
 *   payerEmail?: string,
 *   payeeUpiId?: string,
 *   onSuccess: (response: object) => void,
 *   onFailure?: (error: object) => void,
 *   onDismiss?: () => void,
 * }} params
 */
export async function openRazorpayCheckout({
  keyId,
  orderId,
  amount,
  currency = 'INR',
  transactionId,
  payerName,
  payerEmail,
  payeeUpiId,
  onSuccess,
  onFailure,
  onDismiss,
}) {
  if (!keyId) {
    throw new Error('Razorpay key ID is not configured.');
  }
  if (!orderId) {
    throw new Error('Razorpay order ID is missing.');
  }

  const loaded = await loadRazorpayScript();
  if (!loaded || typeof window.Razorpay !== 'function') {
    throw new Error('Unable to load Razorpay Checkout SDK. Check your internet connection.');
  }

  const amountInPaise = Math.round(Number(amount || 0) * 100);

  const options = {
    key: keyId,
    amount: amountInPaise,
    currency,
    name: 'SentinelPay',
    description: payeeUpiId ? `UPI Payment to ${payeeUpiId}` : 'SentinelPay UPI Payment',
    order_id: orderId,
    prefill: {
      name: payerName || undefined,
      email: payerEmail || undefined,
    },
    notes: {
      transactionId,
      payeeUpiId: payeeUpiId || '',
    },
    theme: {
      color: '#2563eb',
    },
    handler: (response) => {
      onSuccess?.(response);
    },
    modal: {
      ondismiss: () => {
        onDismiss?.();
      },
    },
  };

  const rzp = new window.Razorpay(options);
  if (typeof rzp.on === 'function') {
    rzp.on('payment.failed', (failureEvent) => {
      onFailure?.(failureEvent);
    });
  }
  rzp.open();
  return rzp;
}
