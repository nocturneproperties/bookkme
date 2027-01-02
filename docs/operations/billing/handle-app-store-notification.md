# Handle an App Store notification

`POST /api/billing/app-store/notifications` → `HandleAppStoreNotification` → `RefreshSubscription`

Apple calls this route (App Store Server Notifications, version 2) when a
subscription renews, fails to renew, enters or leaves its grace period, changes
its tier or period, has its renewal turned off or on, ends, or is refunded or
revoked. It needs no sign-in: Apple's signature, the certificate chain, the
bundle id and, in production, the app id are checked instead.

The notification only says which subscription to look at. Its type is logged
and never decides anything: the state is read from the App Store each time, and
a read that started before the stored one is ignored. Repeated, late and
reordered notifications therefore change nothing.

Apple takes 200 to 206 as done and sends anything else again after 1, 12, 24,
48 and 72 hours in production; in the sandbox it sends each notification once.
A notification that is lost for good is made up for by the daily
[`billing-checkOverdueSubscriptions`](../scheduled-jobs.md#billing-service) and
by the app, which sends unfinished transactions again. That includes a failed
payment that goes through later: while Apple retries it, the subscription is
stored as `EXPIRED` and `recoverable`, and the job keeps asking about it.

A notification can come before the app's own
[purchase](record-app-store-purchase.md). The subscription is then recorded for
the owner whose `purchaseAccountId` it carries. When nobody here owns it, for
example after the account was erased, nothing is stored and the answer is still
204, since sending it again wouldn't help.

```mermaid
flowchart TD
    Start([POST /api/billing/app-store/notifications]) --> Body{JSON with a signedPayload?}
    Body -- No --> R400a([400 Invalid request])
    Body -- Yes --> Connected{App Store settings given?}
    Connected -- No --> R503([503 BILLING_STORE_UNAVAILABLE 500004 - Apple sends it again])
    Connected -- Yes --> Signed{"AppStoreServers.verifyNotification - signed by Apple for this app?"}
    Signed -- No --> R400b([400 BILLING_NOTIFICATION_INVALID 500007])
    Signed -- Yes --> Named{Names a subscription?}
    Named -- "No, such as TEST" --> R204([204 No Content])
    Named -- Yes --> Read["AppStoreSubscriptionStore.read - GET Apple's current state, outside any transaction"]
    Read -- failed or timed out --> R503
    Read -- Apple doesn't know it --> R204
    Read -- found --> Find["Find its owner - stored subscription, or purchaseAccountId"]
    Find -- nobody --> R204
    Find -- owner --> Tx[[Begin transaction]]
    Tx --> Lock["SubscriptionOwnerDataSource.getForUpdate userId - locks subscription_owner"]
    Lock -- erased meanwhile --> Commit[[Commit transaction]]
    Lock --> Outdated{Stored state read later than this one?}
    Outdated -- Yes --> Commit
    Outdated -- No --> Save["SubscriptionDataSource.create or update - subscription"]
    Save --> Changed{Entitlement differs from the last announced one?}
    Changed -- No --> Commit
    Changed -- Yes --> Announce["saveAnnounced and eventProducer.send BillingEvent.EntitlementChanged - INSERT outbox_event"]
    Announce --> Commit
    Commit --> R204
```

**Consumed by:** `BillingEvent.EntitlementChanged` has no consumer yet.
