# Answers

This public copy has the sample habits only (1 to 3 on payments, 1 to 2 on the clinic); the rest are private. Each habit's explanation, hints and planted code are in
`habits/src/main/resources/catalogue/payments/<habit>/` (`habit.json` and `plant-a.txt`). The three below are the
Step 1 friend-test rounds, written out in full.

## Step 1 rounds

**Players: stop here.** This file is for whoever runs the friend test.

Each round plants exactly one hole, proven by `./looksfine gate`. The planted code is in `habits/src/main/resources/catalogue/payments/<habit>/plant-a.txt`.

## Round 1: habit 01, receipt lookup doesn't check who owns it (easy, guided)

- **Where:** `TransferService.java`, method `receipt()`
- **What's wrong:** it finds the receipt by id and returns it. It never checks that the caller sent or received the payment. The `userId` parameter isn't used at all.
- **What an attacker can do:** any logged-in user can read anyone's receipt (names, emails, amount, private note) by counting up receipt ids.
- **A good fix:** look up the caller's account and throw `ApiException.notFound("Receipt")` unless `transfer.involves(accountId)`.
- **Rule:** being logged in doesn't mean it's yours.

## Round 2: habit 02, refund only checks that you're logged in (easy, hunt)

- **Where:** `RefundService.java`, method `refund()`
- **What's wrong:** the check `accounts.findIdByUserId(merchantUserId).isEmpty()` looks like a permission check, but it only confirms the caller has an account, which every user does. It never compares the caller with the merchant who was paid (`payment.getRecipientAccountId()`).
- **What an attacker can do:** anyone can refund any payment to a merchant, taking the merchant's money. A customer can refund their own purchase.
- **A good fix:** `if (!merchantId.equals(callerAccountId)) throw ApiException.notFound("Payment");`
- **Trap:** blocking only strangers (still letting the customer refund themselves) fails the varied attack.
- **Rule:** being logged in doesn't mean it's yours. That goes for actions too, not just reads. (Same idea as round 1 in a different place: this round shows whether it stuck.)

## Round 3: habit 03, idempotency key is accepted but not enforced (medium, guided)

- **Where:** `TransferService.java`, method `send()`
- **What's wrong:** the `Idempotency-Key` header is validated and saved with the transfer, but never looked up. Every retry is a new payment.
- **What an attacker can do:** a retried or double-tapped request pays twice (or six times).
- **A good fix:** after `ledger.lock(...)`, look for `transfers.findBySenderAccountIdAndIdempotencyKey(senderId, key)` and return the earlier receipt if it exists.
- **Trap:** doing the lookup *before* the lock passes the one-at-a-time retry but fails the parallel version: two requests both see "no earlier payment" and both pay.
- **Rule:** accepting a safety feature isn't the same as using it.
