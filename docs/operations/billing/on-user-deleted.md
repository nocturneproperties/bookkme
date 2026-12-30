# React to user deletion

Kafka topic `AuthEvent.UserDeleted` → `BillingEventHandler` → `DeleteUserBillingData`

Produced by [Delete account](../authorization/delete-account.md) and every other
path that erases an account ([event map](../README.md#cross-service-event-map)).
Deletes the user's subscriptions and their purchase account id. The user is
remembered in `deleted_user` for 60 days, so an access token that still works
can't create them again: `GET /api/billing/subscription` and recording a
purchase answer 404 for them.

Deleting an account doesn't cancel the subscription in the store, which keeps
charging until the person cancels it there; the app has to say so before the
deletion. Someone who signs up again can restore it: once the old account is
erased, the purchase belongs to nobody and `RecordPurchase` gives it to the new
one. During the 7 days before the erasure it still belongs to the old account
and is refused with `BILLING_PURCHASE_USED_BY_ANOTHER_ACCOUNT`.

No `BillingEvent.EntitlementChanged` is sent: the other services erase the user
on the same `AuthEvent.UserDeleted`.

```mermaid
flowchart TD
    Start([Consume AuthEvent.UserDeleted]) --> Dedup{idempotencyKey already processed?}
    Dedup -- Yes --> Skip([Skip - already handled])
    Dedup -- No --> Tx[[Begin transaction]]
    Tx --> Mark["DeletedUserDataSource.markDeleted userId - INSERT IGNORE deleted_user"]
    Mark --> Owner{"SubscriptionOwnerDataSource.getForUpdate userId - SELECT FOR UPDATE"}
    Owner -- no row --> Commit[[Commit transaction]]
    Owner -- found --> Subs["SubscriptionDataSource.deleteAll userId - DELETE subscription"]
    Subs --> Delete["SubscriptionOwnerDataSource.delete userId - DELETE subscription_owner"]
    Delete --> Commit
    Commit --> Ack([Marked processed])
    Tx -- any step throws, rolled back --> Dlt["Retried through the DLT topic, then parked in exhausted_event and retried later"]
```
