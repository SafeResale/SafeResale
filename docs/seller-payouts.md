# Seller payouts in test mode

The marketplace uses Razorpay test checkout and a simulated seller ledger. It does not verify account ownership, hold real funds or send bank transfers. Use fictional details only.

## Walkthrough

1. Open `android-app` from the same checkout as this file. Run the **app** configuration on Android. The diagnosis app is separate.
2. Sign in as a verified test seller. In **Profile → Account & Verification → Bank Account & Payouts**, choose **Add bank account**. For example, use Demo Seller, Demo Bank, 1234567890 twice, TEST0001234 and Savings.
3. Check that the saved account ends in 7890. The app sends the holder, bank, account type, IFSC, last four digits and a fingerprint. It never sends the whole account number. A replacement applies to new orders only.
4. As a different buyer, pay through test checkout. The seller can refresh **All transactions** and expand the order to see the payment and escrow stages.
5. After inspecting the item, the buyer shows the handover code in person. The seller enters it in Chat. The amount remains in escrow.
6. In Chat, the buyer selects **Review item**, rates the product from 1 to 5, optionally comments and selects **Submit & release**. Any rating qualifies. To withhold acceptance, choose **Later** or **Report a problem**.
7. Refresh the seller's payout page. The reviewed sale should move from **In escrow** to **Paid out** once. Expand it to check the bank suffix, timestamps, rating and comment.

## History and version compatibility

Version 1.1.0 (code 2) sends app_version_code with new checkout requests. Older clients receive HTTP 426 on order creation. Payment verification stays available for existing orders. Older APKs may show a generic checkout error until updated.

Completed sales include previously paid and released orders. Previous system sales are a subset of that figure. Only successful simulated payouts count toward Paid out. In escrow appears separately. Historical handover evidence is shown only when recorded.

Unpaid checkout attempts are hidden from sellers. A buyer retry with unchanged price and bank details reuses the pending checkout for up to 30 minutes. Stale attempts expire on the next relevant read or checkout and remain in the audit trail. A delayed signed payment can still be reconciled.

Unpaid orders, refunds and historical orders with unconfirmed payouts do not count as paid. Disputed orders stay on hold. There is no timed release. The seller cannot release an order by entering the code alone.
