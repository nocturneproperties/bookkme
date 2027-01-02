# Handle a Google Play notification

`POST /api/billing/google-play/notifications` → `HandleGooglePlayNotification` → `RefreshSubscription`

Google calls this route when a subscription is bought, renews, fails to renew,
enters its grace period or account hold, recovers, is paused, cancelled,
restarted or revoked, changes its plan, ends, or has a payment refunded or
charged back. Google Play publishes these real-time developer notifications to a
Cloud Pub/Sub topic, and a push subscription sends them here.

**Who sent it.** Pub/Sub puts a token signed by Google in the `Authorization`
header. Its signature, issuer and expiry are checked, its audience must be the
Android package name, and it must be issued to the service account that also
reads Google Play. The last check matters most, since anyone with a Google
account can get a token signed by Google.

The notification only says which subscription to look at. Its type is logged
and never decides anything: the state is read from Google Play each time, and a
read that started before the stored one is ignored. Repeated, late and reordered
notifications therefore change nothing.

Pub/Sub takes any 2xx as done and sends everything else again, for 7 days
by default. A notification that is lost for good is made up for by the daily
[`billing-checkOverdueSubscriptions`](../scheduled-jobs.md#billing-service).

A notification can come before the app's own
[purchase](record-google-play-purchase.md). The subscription is then recorded
for the owner whose `purchaseAccountId` it carries, and acknowledged. When nobody
here owns it, for example after the account was erased, nothing is stored or
acknowledged and the answer is still 204, since sending it again wouldn't help.
A failed acknowledgement answers 503, so the next delivery tries it again.

```mermaid
flowchart TD
    Start([POST /api/billing/google-play/notifications]) --> Body{JSON with message.data?}
    Body -- No --> R400a([400 Invalid request])
    Body -- Yes --> Connected{Google Play settings given?}
    Connected -- No --> R503([503 BILLING_STORE_UNAVAILABLE 500004 - Google sends it again])
    Connected -- Yes --> Signed{"GooglePlayNotifications.verify - token signed by Google for the service account and the package name?"}
    Signed -- "Google's keys can't be fetched" --> R503
    Signed -- "No, or the data is not a notification" --> R400b([400 BILLING_NOTIFICATION_INVALID 500007])
    Signed -- Yes --> Named{Names a subscription of this app?}
    Named -- "No, such as a test or another app" --> R204([204 No Content])
    Named -- Yes --> Read["GooglePlaySubscriptionStore.read - GET purchases.subscriptionsv2, outside any transaction"]
    Read -- failed, timed out, or no tier is sold as the product --> R503
    Read -- unknown token, or the payment is pending or cancelled --> R204
    Read -- found --> Find["Find its owner - stored subscription, purchaseAccountId, or the plan it replaced"]
    Find -- nobody --> R204
    Find -- owner --> Tx[[Begin transaction]]
    Tx --> Lock["SubscriptionOwnerDataSource.getForUpdate userId - locks subscription_owner"]
    Lock -- erased meanwhile --> Erased[[Commit transaction]]
    Erased --> R204
    Lock --> Outdated{Stored state read later than this one?}
    Outdated -- Yes --> Commit[[Commit transaction]]
    Outdated -- No --> Save["SubscriptionDataSource.create or update - subscription, and the plan it replaced becomes EXPIRED"]
    Save --> Changed{Entitlement differs from the last announced one?}
    Changed -- No --> Commit
    Changed -- Yes --> Announce["saveAnnounced and eventProducer.send BillingEvent.EntitlementChanged - INSERT outbox_event"]
    Announce --> Commit
    Commit --> Awaits{Google Play awaits the acknowledgement?}
    Awaits -- No --> R204
    Awaits -- Yes --> Ack["SubscriptionStore.acknowledge - POST purchases.subscriptions acknowledge, outside any transaction"]
    Ack -- failed, logged --> R503
    Ack -- accepted --> Mark["SubscriptionDataSource.markAcknowledged - in its own transaction"]
    Mark --> R204
```

**Consumed by:** `BillingEvent.EntitlementChanged` has no consumer yet.
