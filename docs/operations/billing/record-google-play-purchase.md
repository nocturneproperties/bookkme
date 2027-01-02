# Record a Google Play purchase

`POST /api/billing/google-play/purchases` → `RecordGooglePlayPurchase` → `RecordPurchase`

The Android app sends the purchase token it got from Play Billing. It sends
unfinished purchases again after a start or a sign-in, so the route is safe to
repeat: every call reads the current state from Google Play and answers what the
owner has now, like `GET /api/billing/subscription`.

The token is looked up in the configured app only, so a token of another app is
unknown. What is stored comes from Google Play's answer and never from the app.

**Pending payment.** Nothing is stored and the app gets
`BILLING_PURCHASE_PENDING`. Once it is paid, sending the token again records it.

**Plan change.** Google gives the new plan a new token that names the old one.
Both are changed in one transaction under the owner's lock, so an owner never has
two active plans. A change scheduled for the next period keeps the current plan
until then, and one whose payment is pending leaves the old plan as it is. An old
plan stored for another BookkMe account ends when that account's subscription is
read again.

**Acknowledgement.** Google refunds a new purchase nobody acknowledged within
three days. The server does it after the subscription is stored, so a refused
purchase is refunded by itself. When it fails, the app still gets a 200: the
subscription works, `awaits_acknowledgement` stays true, and Google's
[notification](handle-google-play-notification.md) or the daily
`billing-checkOverdueSubscriptions` tries again.

A purchase belongs to the account whose `purchaseAccountId` the app passed to
Google Play as the obfuscated account id. When it names none, it belongs to the
owner of the plan it replaced, or else to the first account that sends it. Two
accounts that send one purchase together are decided by the unique index on
`source, source_id_index`.

Without the Google Play settings the route answers 503
`BILLING_STORE_UNAVAILABLE`.

```mermaid
flowchart TD
    Start([POST /api/billing/google-play/purchases]) --> Auth{JWT valid?}
    Auth -- No --> R401([401 Unauthorized])
    Auth -- Yes --> Demo{Demo account?}
    Demo -- Yes --> R422c([422 BILLING_DEMO_RESTRICTED 500001])
    Demo -- No --> Connected{Google Play settings given?}
    Connected -- No --> R503([503 BILLING_STORE_UNAVAILABLE 500004])
    Connected -- Yes --> Read["GooglePlaySubscriptionStore.read - GET purchases.subscriptionsv2, outside any transaction"]
    Read -- failed or timed out --> R503
    Read -- unknown token, or the payment was cancelled --> R422a([422 BILLING_PURCHASE_NOT_FOUND 500003])
    Read -- payment pending --> R422b([422 BILLING_PURCHASE_PENDING 500008])
    Read -- no tier is sold as the product --> R422d([422 BILLING_PRODUCT_UNKNOWN 500006])
    Read -- found --> Tx[[Begin transaction]]
    Tx --> Deleted{"DeletedUserDataSource.isDeletedForShare userId?"}
    Deleted -- Yes --> R404([404 Not Found, rolled back])
    Deleted -- No --> Owner["SubscriptionOwnerDataSource.getOrCreateForUpdate userId - locks subscription_owner"]
    Owner --> Other{Stored for, or bought by, another account?}
    Other -- Yes --> R422e([422 BILLING_PURCHASE_USED_BY_ANOTHER_ACCOUNT 500002, rolled back])
    Other -- No --> Outdated{Stored state read later than this one?}
    Outdated -- Yes --> Commit[[Commit transaction]]
    Outdated -- No --> Save["SubscriptionDataSource.create or update - subscription"]
    Save -- unique index, another account was faster --> R422e
    Save --> Replaced{Plan change, and the caller's old plan isn't EXPIRED yet?}
    Replaced -- Yes --> End["SubscriptionDataSource.update - the old subscription becomes EXPIRED"]
    Replaced -- No --> Changed
    End --> Changed{Entitlement differs from the last announced one?}
    Changed -- No --> Commit
    Changed -- Yes --> Announce["saveAnnounced and eventProducer.send BillingEvent.EntitlementChanged - INSERT outbox_event"]
    Announce --> Commit
    Commit --> Awaits{Google Play awaits the acknowledgement?}
    Awaits -- No --> Answer
    Awaits -- Yes --> Ack["SubscriptionStore.acknowledge - POST purchases.subscriptions acknowledge, outside any transaction"]
    Ack -- failed, logged --> Answer
    Ack -- accepted --> Mark["SubscriptionDataSource.markAcknowledged - in its own transaction"]
    Mark --> Answer["GetSubscription userId - in its own transaction"]
    Answer --> R200([200 SubscriptionOverview])
```

**Consumed by:** `BillingEvent.EntitlementChanged` has no consumer yet.
