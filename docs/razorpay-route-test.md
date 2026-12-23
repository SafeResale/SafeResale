# Archived Razorpay Route test integration

The Route endpoints are disabled. Follow the [current seller payout walkthrough](seller-payouts.md) for the active app. The remaining notes describe the previous experiment.

## Prerequisites

Use a Razorpay merchant with Route enabled for test linked accounts, composite onboarding and transfers from captured payments. The server uses RAZORPAY_KEY_ID and RAZORPAY_KEY_SECRET. Configure them only in the backend environment. The integration rejects live keys. No real seller details are required or accepted by this flow.

## Seller walkthrough

1. Sign in to the marketplace app, complete the seller identity demo, and open Profile → Bank Account & Payouts.
2. Choose Link Razorpay test bank, select a sample IFSC and review the terms. Submission sends a generated fictional individual and bank account to Razorpay using a stable idempotency key. The app does not submit your profile name, phone or real account number.
3. Use Check provider status to request the latest product configuration. Route activation alone does not qualify the account. SafeResale requires a matching active default settlement account with an explicit verified result. Missing confirmation leaves setup pending.
4. Once verified, resume a draft and rerun checks. Use a different buyer and a test payment. Inspect the item and complete handover. A dispute keeps the order on hold.
5. Refresh the seller's payout history to reconcile transfers. Check the transfer ID against Razorpay's test dashboard. A processed transfer is outstanding until settlement is reported as settled. The fee is zero. No funds move.

## Troubleshooting

- Access denied during onboarding means the provider rejected the request. Check merchant test key permissions and ask Razorpay to confirm Route and composite onboarding availability. Do not replace a test key with a live key.
- After access is enabled, retry with the original IFSC. The retry cooldown is 30 seconds. No automatic simulator fallback exists.
- For a transfer with an uncertain POST response, refresh to look up the existing transfer. Never manually resubmit without reconciling the provider record. If the provider returns no transfer, the order remains under reconciliation for manual investigation.
- Historical local simulations are separate from Route. A previous demo account cannot authorize a new Route checkout.
- API routes require a signed-in user. POST /route-test/account sends the fictional onboarding request, POST /route-test/sync refreshes account and transfer status, and GET /route-test/earnings reads the seller's scoped history. The public deployment adds /api to these paths.
- There is no live settlement, identity proof, webhook dependency or automatic provider activation. Reconciliation runs at release and on explicit refresh.

## Provider references

- [Composite linked accounts](https://razorpay.com/docs/api/payments/route/create-linked-account-composite)
- [Create transfers from captured payments](https://razorpay.com/docs/api/payments/route/create-transfers-payments)
- [Fetch payment transfers](https://razorpay.com/docs/api/payments/route/fetch-transfers-payment)
