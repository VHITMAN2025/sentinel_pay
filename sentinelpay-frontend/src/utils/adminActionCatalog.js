/**
 * adminActionCatalog.js — Canonical definitions for every admin action
 * a user can request and an admin can execute from Notification Alerts.
 */

export const ADMIN_ACTION_CATALOG = [
  {
    type: 'UNFREEZE_ACCOUNT',
    label: 'Unfreeze Bank Account',
    category: 'Bank Account',
    description: 'Request reactivation of a frozen or suspended SentinelPay bank account.',
    fields: ['accountNumber'],
  },
  {
    type: 'FREEZE_ACCOUNT',
    label: 'Emergency Freeze Account',
    category: 'Bank Account',
    description: 'Immediately freeze a compromised or suspicious bank account.',
    fields: ['accountNumber'],
  },
  {
    type: 'UNLOCK_UPI_PIN',
    label: 'Unlock Locked UPI PIN',
    category: 'Security / PIN',
    description: 'Clear the 6-hour security lockout triggered after 3 incorrect UPI PIN attempts.',
    fields: ['accountNumber'],
  },
  {
    type: 'BALANCE_CREDIT',
    label: 'Credit Balance / Refund Adjustment',
    category: 'Bank Balance',
    description: 'Request an administrative credit or refund adjustment to your bank account.',
    fields: ['accountNumber', 'amount'],
  },
  {
    type: 'BALANCE_DEBIT',
    label: 'Debit Balance / Charge Reversal',
    category: 'Bank Balance',
    description: 'Request an administrative debit adjustment or disputed settlement correction.',
    fields: ['accountNumber', 'amount'],
  },
  {
    type: 'APPROVE_REVIEW_TX',
    label: 'Approve Held REVIEW Transaction',
    category: 'Fraud Review',
    description: 'Ask an admin to manually approve and settle a transaction stuck in REVIEW.',
    fields: ['transactionId'],
  },
  {
    type: 'CANCEL_REVIEW_TX',
    label: 'Cancel Held REVIEW Transaction',
    category: 'Fraud Review',
    description: 'Ask an admin to cancel a pending REVIEW transaction so funds remain safe.',
    fields: ['transactionId'],
  },
  {
    type: 'REMOVE_BLOCKLIST',
    label: 'Whitelist / Remove from Blocklist',
    category: 'Blocklist',
    description: 'Request removal of a falsely blocked UPI ID, device, or location from Redis blocklist.',
    fields: ['targetItem', 'targetType'],
  },
  {
    type: 'ADD_BLOCKLIST',
    label: 'Report & Blocklist Scammer / Entity',
    category: 'Blocklist',
    description: 'Report a phishing UPI ID, device, or location to be immediately blocklisted.',
    fields: ['targetItem', 'targetType'],
  },
  {
    type: 'UPDATE_FRAUD_RULES',
    label: 'Adjust Fraud Thresholds / Limits',
    category: 'Fraud Rules',
    description: 'Request temporary or updated high-amount, daily amount, or daily velocity limits.',
    fields: ['ruleUpdates'],
  },
  {
    type: 'GENERAL_SUPPORT',
    label: 'General / Other Admin Request',
    category: 'Support',
    description: 'Send any custom support request, dispute, or compliance inquiry to administrators.',
    fields: [],
  },
];

export const ACTION_META_MAP = ADMIN_ACTION_CATALOG.reduce((acc, item) => {
  acc[item.type] = item;
  return acc;
}, {});
