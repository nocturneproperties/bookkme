# Record an App Store purchase

`POST /api/billing/app-store/purchases` → `RecordAppStorePurchase` → `RecordPurchase`

The iOS app sends the transaction as StoreKit 2 signed it, and finishes it only
after a 200. It sends unfinished ones again after a start or a sign-in, so the
route is safe to repeat: every call reads the current state from the App Store
and answers what the owner has now, like `GET /api/billing/subscription`.

Apple's signature proves that the app really has the purchase; the transaction
id alone proves nothing. The signature, the certificate chain up to Apple's
root, the bundle id and the environment are checked without a network call.
Sandbox purchases are accepted in production too: only TestFlight testers, our
sandbox testers and App Review can make one. Their stored id starts with
`sandbox:`, since Apple keeps them on a separate server.

What is stored comes from Apple's Get All Subscription Statuses and never from
the transaction, so an ended or refunded subscription is recorded as `EXPIRED`
and the answer is a 200 without an entitlement.

A purchase belongs to the account whose `purchaseAccountId` the app passed to
the App Store as `appAccountToken`, or to the first account that sends it when
it names none or one that was erased. Two accounts that send one purchase
together are decided by the unique index on `source, source_id_index`.

Without the App Store settings the route answers 503
`BILLING_STORE_UNAVAILABLE`.

```mermaid
flowchart TD
    Start([POST /api/billing/app-store/purchases]) --> Auth{JWT valid?}
    Auth -- No --> R401([401 Unauthorized])
    Auth -- Yes --> Connected{App Store settings given?}
    Connected -- No --> R503([503 BILLING_STORE_UNAVAILABLE 500004])
    Connected -- Yes --> Signed{"AppStoreServers.verifyPurchase - signed by Apple for this bundle id?"}
    Signed -- No --> R422a([422 BILLING_PURCHASE_INVALID 500005])
    Signed -- Yes --> Product{SubscriptionTiers.findAppStoreProduct productId?}
    Product -- none --> R422b([422 BILLING_PRODUCT_UNKNOWN 500006])
    Product -- found --> Demo{Demo account?}
    Demo -- Yes --> R422c([422 BILLING_DEMO_RESTRICTED 500001])
    Demo -- No --> Read["AppStoreSubscriptionStore.read - GET Apple's current state, outside any transaction"]
    Read -- failed or timed out --> R503
    Read -- Apple doesn't know it --> R422d([422 BILLING_PURCHASE_NOT_FOUND 500003])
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
    Save --> Changed{Entitlement differs from the last announced one?}
    Changed -- No --> Commit
    Changed -- Yes --> Announce["saveAnnounced and eventProducer.send BillingEvent.EntitlementChanged - INSERT outbox_event"]
    Announce --> Commit
    Commit --> Answer["GetSubscription userId - in its own transaction"]
    Answer --> R200([200 SubscriptionOverview])
```

**Consumed by:** `BillingEvent.EntitlementChanged` has no consumer yet.
